package com.example.service

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.AccessDatabase
import com.example.data.local.AccessPreferences
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.PlatformCategory
import com.example.data.local.ScheduleSource
import com.example.data.local.ScheduleStatus
import com.example.data.local.ScrollScheduleEntity
import com.example.domain.AccessRepository
import com.example.domain.NeuralRepository
import com.example.neural.DeviceContextClassifier
import com.example.ui.theme.AccessThemeMode
import com.example.widget.WidgetSyncCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class ScrollShieldAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val accessRepo: AccessRepository by lazy { AccessRepository(applicationContext) }
    private val neuralRepo: NeuralRepository by lazy { NeuralRepository(applicationContext) }

    private val isEvaluatingEvent = AtomicBoolean(false)
    private val neuralRiskCache = ConcurrentHashMap<String, Pair<Float, Long>>()

    @Volatile
    private var lastContentEvalMs: Long = 0L

    @Volatile
    private var lastMaintenanceMs: Long = 0L

    @Volatile
    private var lastInterceptionMs: Long = 0L

    @Volatile
    private var lastNeuralAdvisoryMs: Long = 0L

    @Volatile
    private var lastCleanHourCheckMs: Long = 0L

    @Volatile
    private var neuralOverrideUntilMs: Long = 0L

    private val sessionLock = Any()
    private var activePkg: String? = null
    private var activeScheduleId: String? = null
    private var activeIsStrictDayMode: Boolean = false
    private var lastTickMs: Long = 0L
    private var tickerJob: Job? = null

    private var overlayView: View? = null
    @Volatile
    private var isOverlayShowing: Boolean = false
    private var overlayWatchdogJob: Job? = null

    private var receiverRegistered: Boolean = false
    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    stopAndFlushTimer()
                    dismissOverlayOnMain()
                }
                ACTION_PAYMENT_PAUSE -> {
                    stopAndFlushTimer()
                    dismissOverlayOnMain()
                    sendPaymentPausedResumeNotification()
                    disableSelf()
                    ShieldPaymentPauseTileService.requestTileRefresh(applicationContext)
                    WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
                }
            }
        }
    }

    private enum class SurfaceDetection {
        NONE,
        SHORT_FORM_TAB,
        SHORT_FORM_PLAYER
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        ensureNotificationChannel()
        cancelPaymentPausedNotification()
        if (!receiverRegistered) {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(ACTION_PAYMENT_PAUSE)
            }
            ContextCompat.registerReceiver(
                this,
                systemReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
        ShieldPaymentPauseTileService.requestTileRefresh(applicationContext)
        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventPkg = event?.packageName?.toString() ?: return
        if (eventPkg == applicationContext.packageName) return

        val normalizedPkg = normalizePackage(eventPkg)
        val eventNow = System.currentTimeMillis()
        DeviceContextClassifier.recordAppSwitch(normalizedPkg, eventNow)

        if (normalizedPkg !in SUPPORTED_PACKAGES) {
            stopAndFlushTimer()
            dismissOverlayOnMain()
            if (eventNow - lastCleanHourCheckMs >= CLEAN_CHECK_INTERVAL_MS) {
                lastCleanHourCheckMs = eventNow
                serviceScope.launch {
                    val dao = AccessDatabase.getInstance(applicationContext).accessDao()
                    val strictNow = dao.getUserStateSnapshot()?.strictModeEnabled == true
                    neuralRepo.maybeRecordCleanActiveHour(strictNow)
                }
            }
            return
        }

        val root = rootInActiveWindow ?: return
        val rootPkg = root.packageName?.toString()?.let(::normalizePackage) ?: return
        if (rootPkg != normalizedPkg) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val timerAlreadyTracking = synchronized(sessionLock) {
                activePkg == normalizedPkg && tickerJob?.isActive == true
            }
            if (timerAlreadyTracking) return
            if (eventNow - lastContentEvalMs < CONTENT_EVENT_THROTTLE_MS) return
            lastContentEvalMs = eventNow
        }

        if (!isEvaluatingEvent.compareAndSet(false, true)) return

        // Inspect AccessibilityNodeInfo synchronously on the callback thread so the node tree
        // cannot become stale or recycled before background evaluation runs.
        val detection = try {
            detectShortFormSurface(normalizedPkg, root)
        } catch (_: Exception) {
            SurfaceDetection.NONE
        }

        val now = System.currentTimeMillis()
        serviceScope.launch {
            try {
                val repo = accessRepo
                val dao = AccessDatabase.getInstance(applicationContext).accessDao()

                // Auto-complete expired Focus Lockdowns even if the user never reopens Access,
                // so all 7 apps do not remain stuck in strictLockdown = true after a widget lock ends.
                val preState = dao.getUserStateSnapshot()
                if ((preState?.focusLockdownUntilMs ?: 0L) in 1..now) {
                    val completion = repo.checkAndCompleteExpiredFocusLockdown()
                    if (completion.completed) {
                        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
                    }
                }

                val rule = dao.getAppRule(normalizedPkg) ?: return@launch
                val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))

                val strictPeriods = dao.getStrictPeriodsSnapshot()
                val activeStrictPeriod = strictPeriods.firstOrNull { todayKey in it.startDateKey..it.endDateKey }
                if (activeStrictPeriod != null) {
                    repo.evaluateStrictDayRewards()
                    val dayRecord = dao.getDailyRecord(todayKey)
                    val usedStrictSec = dayRecord?.strictDayUsedSeconds ?: 0
                    if (usedStrictSec < AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS) {
                        startOrContinueStrictDayTimer(normalizedPkg)
                        return@launch
                    }

                    stopAndFlushTimer()
                    if (isOverlayShowing) return@launch
                    val currentNow = System.currentTimeMillis()
                    if (currentNow - lastInterceptionMs < INTERCEPTION_COOLDOWN_MS) return@launch
                    lastInterceptionMs = currentNow

                    recordBlockedAttempt(dao, rule, todayKey, currentNow)
                    val isDark = resolveDarkTheme()
                    showStrictDayBlockedOverlayOnMain(
                        platformName = rule.displayName,
                        periodLabel = activeStrictPeriod.label,
                        isDark = isDark
                    )
                    return@launch
                }

                if (detection == SurfaceDetection.NONE) {
                    stopAndFlushTimer()
                    dismissOverlayOnMain()
                    return@launch
                }

                if (!rule.shieldEnabled) {
                    stopAndFlushTimer()
                    return@launch
                }

                if (now - lastMaintenanceMs >= MAINTENANCE_INTERVAL_MS) {
                    lastMaintenanceMs = now
                    repo.purgeExpiredVaultLots(now)
                    repo.settleExpiredWindows()
                }

                val userState = dao.getUserStateSnapshot()
                val dialLockdownActive = (userState?.focusLockdownUntilMs ?: 0L) > now
                val schedules = dao.getSchedulesSnapshot()
                val matchingSchedule = findActiveScheduledWindow(
                    schedules = schedules,
                    normalizedPkg = normalizedPkg,
                    nowMs = now,
                    todayKey = todayKey
                )

                val allowedByLockState = !dialLockdownActive &&
                    (!rule.strictLockdown || matchingSchedule?.source == ScheduleSource.TIME_VAULT.name)

                val neuralSnap = AccessDatabase.getInstance(applicationContext).neuralDao().getModelSnapshot()
                if (neuralSnap != null &&
                    neuralSnap.maturityStage == NeuralMaturityStage.READY.name &&
                    !neuralSnap.autoGuardPausedByUser &&
                    now >= neuralOverrideUntilMs
                ) {
                    val cachedRisk = neuralRiskCache[normalizedPkg]
                    val risk = if (cachedRisk != null && (now - cachedRisk.second) < NEURAL_RISK_CACHE_TTL_MS) {
                        cachedRisk.first
                    } else {
                        neuralRepo.predictCurrentRisk(normalizedPkg).also { fresh ->
                            neuralRiskCache[normalizedPkg] = fresh to now
                        }
                    }
                    if (risk >= neuralSnap.effectiveThreshold) {
                        val isStrictPosture = (userState?.strictModeEnabled == true) || rule.strictLockdown
                        val riskPct = (risk * 100f).toInt().coerceIn(0, 99)
                        if (isStrictPosture) {
                            stopAndFlushTimer()
                            if (!isOverlayShowing && (now - lastInterceptionMs) >= INTERCEPTION_COOLDOWN_MS) {
                                lastInterceptionMs = now
                                recordBlockedAttempt(dao, rule, todayKey, now)
                                val topAttr = neuralRepo.getFeatureAttributions(1).firstOrNull()?.featureName ?: "learned pattern"
                                val isDark = resolveDarkTheme()
                                showNeuralGuardOverlayOnMain(
                                    packageName = normalizedPkg,
                                    platformName = rule.displayName,
                                    detection = detection,
                                    riskPercent = riskPct,
                                    topDriver = topAttr,
                                    isDark = isDark
                                )
                            }
                            return@launch
                        } else if ((now - lastNeuralAdvisoryMs) >= NEURAL_ADVISORY_COOLDOWN_MS) {
                            lastNeuralAdvisoryMs = now
                            sendNeuralAdvisoryNotification(rule.displayName, riskPct)
                        }
                    }
                }

                if (matchingSchedule != null && allowedByLockState) {
                    val effectiveUsedSeconds = if (matchingSchedule.daysOfWeekMask != 0 &&
                        matchingSchedule.lastActiveDateKey != todayKey
                    ) {
                        0
                    } else {
                        matchingSchedule.usedShortFormSeconds
                    }
                    val budgetSeconds = matchingSchedule.durationMinutes * 60
                    if (effectiveUsedSeconds < budgetSeconds) {
                        dismissOverlayOnMain()
                        startOrContinueShortFormTimer(normalizedPkg, matchingSchedule.id)
                        return@launch
                    }
                }

                stopAndFlushTimer()
                if (isOverlayShowing) return@launch
                val currentNow = System.currentTimeMillis()
                if (currentNow - lastInterceptionMs < INTERCEPTION_COOLDOWN_MS) return@launch
                lastInterceptionMs = currentNow

                recordBlockedAttempt(dao, rule, todayKey, currentNow)
                val vaultBalance = userState?.vaultBalanceMinutes ?: 0
                val isDark = resolveDarkTheme()

                showImpulseBorrowOverlayOnMain(
                    packageName = normalizedPkg,
                    platformName = rule.displayName,
                    detection = detection,
                    vaultBalance = vaultBalance,
                    dialLockdownActive = dialLockdownActive,
                    isDark = isDark
                )
                sendCalmInterventionNotification(rule.displayName)
            } finally {
                isEvaluatingEvent.set(false)
            }
        }
    }

    override fun onInterrupt() {
        stopAndFlushTimer()
        dismissOverlayOnMain()
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            try {
                unregisterReceiver(systemReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        stopAndFlushTimer()
        dismissOverlayOnMain()
        ShieldPaymentPauseTileService.requestTileRefresh(applicationContext)
        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun resolveDarkTheme(): Boolean {
        val mode = AccessPreferences(applicationContext).getThemeModeSnapshot()
        return when (mode) {
            AccessThemeMode.DARK -> true
            AccessThemeMode.LIGHT -> false
            AccessThemeMode.SYSTEM -> {
                val uiMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                uiMode == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    private suspend fun recordBlockedAttempt(
        dao: com.example.data.local.AccessDao,
        rule: com.example.data.local.MonitoredAppRuleEntity,
        todayKey: String,
        nowMs: Long
    ) {
        neuralRiskCache.remove(rule.packageName)
        dao.upsertAppRule(
            rule.copy(
                blockedCount = rule.blockedCount + 1,
                updatedAtMs = nowMs
            )
        )
        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
        val existingDay = dao.getDailyRecord(todayKey)
        val limit = AccessRepository.computeScheduledMinutesForDate(
            schedules = dao.getSchedulesSnapshot(),
            strictPeriods = dao.getStrictPeriodsSnapshot(),
            dateKey = todayKey
        )
        val isShortForm = rule.category == PlatformCategory.SHORT_FORM.name
        val nextDay = if (existingDay != null) {
            existingDay.copy(
                dailyLimitMinutes = limit,
                shortFormBlocked = existingDay.shortFormBlocked + if (isShortForm) 1 else 0,
                feedsBlocked = existingDay.feedsBlocked + if (!isShortForm) 1 else 0,
                reclaimedMinutes = existingDay.reclaimedMinutes + 3,
                urgeSpikes = existingDay.urgeSpikes + 1,
                recoveryScore = (existingDay.recoveryScore + 1).coerceAtMost(100)
            )
        } else {
            DailyWellbeingEntity(
                dateKey = todayKey,
                dailyLimitMinutes = limit,
                scrolledMinutes = 0,
                reclaimedMinutes = 3,
                shortFormBlocked = if (isShortForm) 1 else 0,
                feedsBlocked = if (!isShortForm) 1 else 0,
                urgeSpikes = 1,
                recoveryScore = 92,
                settled = false,
                shortFormSecondsTracked = 0
            )
        }
        dao.upsertDailyRecord(nextDay)
        neuralRepo.recordBackgroundVisit(
            packageName = rule.packageName,
            displayName = rule.displayName,
            durationSeconds = 0,
            wasBlocked = true,
            strictModeActive = rule.strictLockdown || (dao.getUserStateSnapshot()?.strictModeEnabled == true)
        )
    }

    private fun showImpulseBorrowOverlayOnMain(
        packageName: String,
        platformName: String,
        detection: SurfaceDetection,
        vaultBalance: Int,
        dialLockdownActive: Boolean,
        isDark: Boolean
    ) {
        mainHandler.post {
            if (isOverlayShowing) return@post
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            val bgScrim = if (isDark) Color.parseColor("#CC12100E") else Color.parseColor("#992B1B16")
            val cardBg = if (isDark) Color.parseColor("#1C1917") else Color.parseColor("#FFFFFF")
            val cardStroke = if (isDark) Color.parseColor("#2A2522") else Color.parseColor("#E6E6E5")
            val softBg = if (isDark) Color.parseColor("#262220") else Color.parseColor("#F3F2F0")
            val primaryText = if (isDark) Color.parseColor("#F3EFEA") else Color.parseColor("#2B1B16")
            val secondaryText = if (isDark) Color.parseColor("#9C8F88") else Color.parseColor("#6B5B53")
            val accentColor = if (isDark) Color.parseColor("#C86D5B") else Color.parseColor("#AC5F4F")
            val pillBg = if (isDark) Color.parseColor("#F3EFEA") else Color.parseColor("#020202")
            val pillFg = if (isDark) Color.parseColor("#12100E") else Color.parseColor("#FFFFFF")

            val rootFrame = FrameLayout(this).apply {
                setBackgroundColor(bgScrim)
                setPadding(dp(20), dp(24), dp(20), dp(24))
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(22), dp(22), dp(22))
                background = GradientDrawable().apply {
                    setColor(cardBg)
                    cornerRadius = dp(28).toFloat()
                    setStroke(dp(1), cardStroke)
                }
            }

            val badgeView = TextView(this).apply {
                text = if (dialLockdownActive) "FOCUS LOCKDOWN ACTIVE" else "2× VAULT INTEREST • WINDOW CLOSED"
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.MONOSPACE
            }
            card.addView(badgeView)

            val titleView = TextView(this).apply {
                text = "$platformName Paused"
                setTextColor(primaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, dp(6), 0, dp(4))
            }
            card.addView(titleView)

            val subView = TextView(this).apply {
                text = if (dialLockdownActive) {
                    "Your Radial Dial Focus Lockdown is active. Time Vault borrowing is unavailable until the timer finishes."
                } else {
                    "Need a quick pass? Borrowing from your Time Vault right now costs double (like credit card interest). Available: ${vaultBalance}m."
                }
                setTextColor(secondaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPadding(0, 0, 0, dp(16))
            }
            card.addView(subView)

            if (!dialLockdownActive) {
                val options = listOf(2, 5, 10, 15)
                val gridRow1 = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(8))
                }
                val gridRow2 = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(16))
                }

                options.forEachIndexed { idx, mins ->
                    val cost = mins * AccessRepository.IMPULSE_INTEREST_MULTIPLIER
                    val affordable = vaultBalance >= cost
                    val btn = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(10), dp(12), dp(10), dp(12))
                        background = GradientDrawable().apply {
                            setColor(softBg)
                            cornerRadius = dp(18).toFloat()
                            if (affordable) setStroke(dp(1), accentColor)
                        }
                        alpha = if (affordable) 1f else 0.42f
                        isClickable = affordable
                        isEnabled = affordable
                        if (affordable) {
                            setOnClickListener {
                                dismissOverlayOnMain()
                                serviceScope.launch {
                                    val res = AccessRepository(applicationContext).borrowImpulseMinutes(
                                        targetPackage = packageName,
                                        targetName = platformName,
                                        grantedMinutes = mins
                                    )
                                    if (res.isSuccess) {
                                        AccessSoundEngine.playVaultDeposit()
                                        neuralRepo.recordBackgroundVisit(
                                            packageName = packageName,
                                            displayName = platformName,
                                            durationSeconds = mins * 60,
                                            wasBlocked = false,
                                            strictModeActive = false,
                                            wasImpulseBorrow = true
                                        )
                                        res.getOrNull()?.let { sched ->
                                            startOrContinueShortFormTimer(packageName, sched.id)
                                        }
                                    } else {
                                        mainHandler.post { navigateBackFromShortForm(packageName, detection) }
                                    }
                                }
                            }
                        }
                    }

                    val minsTv = TextView(this).apply {
                        text = "+${mins} min"
                        setTextColor(primaryText)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        gravity = Gravity.CENTER
                    }
                    val costTv = TextView(this).apply {
                        text = "COSTS ${cost}m VAULT"
                        setTextColor(if (affordable) accentColor else secondaryText)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                        typeface = Typeface.MONOSPACE
                        gravity = Gravity.CENTER
                        setPadding(0, dp(3), 0, 0)
                    }
                    btn.addView(minsTv)
                    btn.addView(costTv)

                    val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx % 2 == 0) rightMargin = dp(8)
                    }
                    if (idx < 2) gridRow1.addView(btn, lp) else gridRow2.addView(btn, lp)
                }
                card.addView(gridRow1)
                card.addView(gridRow2)
            }

            val stayBtn = TextView(this).apply {
                text = "Stay Focused (Go Back)"
                setTextColor(pillFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = GradientDrawable().apply {
                    setColor(pillBg)
                    cornerRadius = dp(999).toFloat()
                }
                setOnClickListener {
                    AccessSoundEngine.playShieldSnap(locked = true)
                    dismissOverlayOnMain()
                    navigateBackFromShortForm(packageName, detection)
                }
            }
            card.addView(
                stayBtn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )

            val cardParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
            rootFrame.addView(card, cardParams)

            attachOverlayView(wm, rootFrame)
        }
    }

    private fun showStrictDayBlockedOverlayOnMain(
        platformName: String,
        periodLabel: String,
        isDark: Boolean
    ) {
        mainHandler.post {
            if (isOverlayShowing) return@post
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            val bgScrim = if (isDark) Color.parseColor("#E012100E") else Color.parseColor("#B32B1B16")
            val cardBg = if (isDark) Color.parseColor("#1C1917") else Color.parseColor("#FFFFFF")
            val cardStroke = if (isDark) Color.parseColor("#2A2522") else Color.parseColor("#E6E6E5")
            val primaryText = if (isDark) Color.parseColor("#F3EFEA") else Color.parseColor("#2B1B16")
            val secondaryText = if (isDark) Color.parseColor("#9C8F88") else Color.parseColor("#6B5B53")
            val accentColor = if (isDark) Color.parseColor("#C86D5B") else Color.parseColor("#AC5F4F")
            val pillBg = if (isDark) Color.parseColor("#F3EFEA") else Color.parseColor("#020202")
            val pillFg = if (isDark) Color.parseColor("#12100E") else Color.parseColor("#FFFFFF")

            val rootFrame = FrameLayout(this).apply {
                setBackgroundColor(bgScrim)
                setPadding(dp(20), dp(24), dp(20), dp(24))
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(24), dp(24), dp(24))
                background = GradientDrawable().apply {
                    setColor(cardBg)
                    cornerRadius = dp(28).toFloat()
                    setStroke(dp(1), cardStroke)
                }
            }

            card.addView(TextView(this).apply {
                text = "STRICT LOCK-IN DAY • $periodLabel".uppercase(Locale.US)
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.MONOSPACE
            })
            card.addView(TextView(this).apply {
                text = "$platformName Locked"
                setTextColor(primaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, dp(8), 0, dp(6))
            })
            card.addView(TextView(this).apply {
                text = "Your 15m shared daily allowance across distracting apps is complete for today. Time Vault withdrawals are disabled during Strict Lock-In Days — enjoy your +20m permanent Vault reward."
                setTextColor(secondaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPadding(0, 0, 0, dp(18))
            })

            val exitBtn = TextView(this).apply {
                text = "Return Home"
                setTextColor(pillFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = GradientDrawable().apply {
                    setColor(pillBg)
                    cornerRadius = dp(999).toFloat()
                }
                setOnClickListener {
                    AccessSoundEngine.playShieldSnap(locked = true)
                    dismissOverlayOnMain()
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }
            card.addView(exitBtn)

            rootFrame.addView(
                card,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
            attachOverlayView(wm, rootFrame)
        }
    }

    private fun attachOverlayView(wm: WindowManager, view: View) {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm.addView(view, params)
            overlayView = view
            isOverlayShowing = true
            startOverlayEscapeWatchdog()
        } catch (_: Exception) {
            isOverlayShowing = false
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    /**
     * Because accessibility_service_config.xml scopes packageNames strictly to the 7 social apps
     * (never observing launchers or payment apps), this lightweight watchdog runs ONLY while an
     * intervention overlay is on-screen so pressing Home or switching away dismisses it cleanly.
     */
    private fun startOverlayEscapeWatchdog() {
        overlayWatchdogJob?.cancel()
        overlayWatchdogJob = serviceScope.launch {
            while (isActive && isOverlayShowing) {
                delay(1_500L)
                if (!isOverlayShowing) break
                val livePkg = rootInActiveWindow?.packageName?.toString()?.let(::normalizePackage)
                if (livePkg != null && livePkg !in SUPPORTED_PACKAGES) {
                    stopAndFlushTimer()
                    dismissOverlayOnMain()
                    break
                }
            }
        }
    }

    private fun dismissOverlayOnMain() {
        overlayWatchdogJob?.cancel()
        overlayWatchdogJob = null
        mainHandler.post {
            val view = overlayView ?: return@post
            overlayView = null
            isOverlayShowing = false
            try {
                val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.removeView(view)
            } catch (_: Exception) {
            }
        }
    }

    private fun navigateBackFromShortForm(normalizedPkg: String, detection: SurfaceDetection) {
        val latestRoot = rootInActiveWindow
        val redirected = if (detection == SurfaceDetection.SHORT_FORM_TAB && latestRoot != null) {
            tryNavigateToSafeHomeTab(normalizedPkg, latestRoot)
        } else {
            false
        }
        if (!redirected) {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun startOrContinueStrictDayTimer(pkg: String) {
        val now = System.currentTimeMillis()
        synchronized(sessionLock) {
            if (activePkg == pkg && activeIsStrictDayMode && tickerJob?.isActive == true) {
                return
            }
            activePkg = pkg
            activeScheduleId = null
            activeIsStrictDayMode = true
            lastTickMs = now
            tickerJob?.cancel()
            tickerJob = serviceScope.launch {
                while (isActive) {
                    delay(STRICT_TIMER_FLUSH_INTERVAL_MS)
                    val liveRoot = rootInActiveWindow
                    val livePkg = liveRoot?.packageName?.toString()?.let(::normalizePackage)
                    if (livePkg !in SUPPORTED_PACKAGES) {
                        stopAndFlushTimer()
                        break
                    }
                    val deltaSec = consumeElapsedSeconds()
                    if (deltaSec > 0) {
                        val exhausted = persistStrictDaySeconds(deltaSec)
                        if (exhausted) {
                            stopAndFlushTimer()
                            val dao = AccessDatabase.getInstance(applicationContext).accessDao()
                            val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            val periodLabel = dao.getStrictPeriodsSnapshot()
                                .firstOrNull { todayKey in it.startDateKey..it.endDateKey }?.label ?: "Lock-In"
                            val ruleName = dao.getAppRule(pkg)?.displayName ?: "Distracting App"
                            val isDark = resolveDarkTheme()
                            showStrictDayBlockedOverlayOnMain(ruleName, periodLabel, isDark)
                            break
                        }
                    }
                }
            }
        }
    }

    private fun startOrContinueShortFormTimer(pkg: String, scheduleId: String) {
        val now = System.currentTimeMillis()
        synchronized(sessionLock) {
            if (activePkg == pkg && !activeIsStrictDayMode && activeScheduleId == scheduleId && tickerJob?.isActive == true) {
                return
            }
            activePkg = pkg
            activeScheduleId = scheduleId
            activeIsStrictDayMode = false
            lastTickMs = now
            tickerJob?.cancel()
            tickerJob = serviceScope.launch {
                while (isActive) {
                    delay(TIMER_FLUSH_INTERVAL_MS)
                    val liveRoot = rootInActiveWindow
                    val livePkg = liveRoot?.packageName?.toString()?.let(::normalizePackage)
                    val stillInShortForm = liveRoot != null &&
                        livePkg == pkg &&
                        detectShortFormSurface(pkg, liveRoot) != SurfaceDetection.NONE

                    if (!stillInShortForm) {
                        stopAndFlushTimer()
                        break
                    }

                    val deltaSec = consumeElapsedSeconds()
                    if (deltaSec > 0) {
                        val reachedCapOrExpired = persistShortFormSeconds(scheduleId, deltaSec)
                        if (reachedCapOrExpired) {
                            stopAndFlushTimer()
                            val repo = AccessRepository(applicationContext)
                            repo.settleExpiredWindows()
                            val dao = AccessDatabase.getInstance(applicationContext).accessDao()
                            val userState = dao.getUserStateSnapshot()
                            val rule = dao.getAppRule(pkg)
                            val isDark = resolveDarkTheme()
                            showImpulseBorrowOverlayOnMain(
                                packageName = pkg,
                                platformName = rule?.displayName ?: "Reels & Shorts",
                                detection = SurfaceDetection.SHORT_FORM_PLAYER,
                                vaultBalance = userState?.vaultBalanceMinutes ?: 0,
                                dialLockdownActive = (userState?.focusLockdownUntilMs ?: 0L) > System.currentTimeMillis(),
                                isDark = isDark
                            )
                            break
                        }
                    }
                }
            }
        }
    }

    private fun stopAndFlushTimer() {
        val flushedPkg: String?
        val scheduleToFlush: String?
        val wasStrictMode: Boolean
        val deltaSec: Int
        synchronized(sessionLock) {
            flushedPkg = activePkg
            scheduleToFlush = activeScheduleId
            wasStrictMode = activeIsStrictDayMode
            deltaSec = if (lastTickMs > 0L) {
                ((System.currentTimeMillis() - lastTickMs) / 1000L).toInt().coerceIn(0, 600)
            } else {
                0
            }
            activePkg = null
            activeScheduleId = null
            activeIsStrictDayMode = false
            lastTickMs = 0L
            tickerJob?.cancel()
            tickerJob = null
        }
        if (deltaSec > 0) {
            serviceScope.launch {
                if (wasStrictMode) {
                    persistStrictDaySeconds(deltaSec)
                } else if (scheduleToFlush != null) {
                    persistShortFormSeconds(scheduleToFlush, deltaSec)
                }
                if (deltaSec >= 3 && flushedPkg != null) {
                    val dao = AccessDatabase.getInstance(applicationContext).accessDao()
                    val rule = dao.getAppRule(flushedPkg)
                    val userState = dao.getUserStateSnapshot()
                    neuralRepo.recordBackgroundVisit(
                        packageName = flushedPkg,
                        displayName = rule?.displayName ?: flushedPkg,
                        durationSeconds = deltaSec,
                        wasBlocked = false,
                        strictModeActive = wasStrictMode || (userState?.strictModeEnabled == true)
                    )
                }
            }
        }
    }

    private fun consumeElapsedSeconds(): Int {
        synchronized(sessionLock) {
            if (lastTickMs <= 0L) return 0
            val now = System.currentTimeMillis()
            val sec = ((now - lastTickMs) / 1000L).toInt().coerceIn(0, 600)
            if (sec > 0) lastTickMs = now
            return sec
        }
    }

    private suspend fun persistStrictDaySeconds(deltaSeconds: Int): Boolean {
        val dao = AccessDatabase.getInstance(applicationContext).accessDao()
        val now = System.currentTimeMillis()
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val limit = AccessRepository.STRICT_DAY_ALLOWANCE_MINUTES
        val existingDay = dao.getDailyRecord(todayKey)
        val nextStrictSec = (existingDay?.strictDayUsedSeconds ?: 0) + deltaSeconds
        val nextScrolledMins = maxOf(existingDay?.scrolledMinutes ?: 0, (nextStrictSec + 30) / 60)

        val nextDay = (existingDay ?: DailyWellbeingEntity(
            dateKey = todayKey,
            dailyLimitMinutes = limit,
            scrolledMinutes = 0,
            reclaimedMinutes = 0,
            shortFormBlocked = 0,
            feedsBlocked = 0,
            urgeSpikes = 0,
            recoveryScore = 95,
            settled = false,
            shortFormSecondsTracked = 0,
            strictDayUsedSeconds = 0,
            strictRewardCredited = false
        )).copy(
            dailyLimitMinutes = limit,
            strictDayUsedSeconds = nextStrictSec.coerceAtMost(AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS),
            scrolledMinutes = nextScrolledMins
        )
        dao.upsertDailyRecord(nextDay)
        return nextStrictSec >= AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS
    }

    private suspend fun persistShortFormSeconds(scheduleId: String, deltaSeconds: Int): Boolean {
        val dao = AccessDatabase.getInstance(applicationContext).accessDao()
        val now = System.currentTimeMillis()
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val sched = dao.getScheduleById(scheduleId) ?: return true

        val baseUsed = if (sched.daysOfWeekMask != 0 && sched.lastActiveDateKey != todayKey) {
            0
        } else {
            sched.usedShortFormSeconds
        }
        val nextUsed = baseUsed + deltaSeconds
        val budgetSec = sched.durationMinutes * 60
        val budgetExhausted = nextUsed >= budgetSec

        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val nowMinuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val clockExpired = if (sched.daysOfWeekMask != 0) {
            nowMinuteOfDay >= sched.endMinuteOfDay || sched.lastSettledDateKey == todayKey
        } else {
            now >= sched.startEpochMs + sched.durationMinutes * 60_000L
        }

        dao.upsertSchedule(
            sched.copy(
                usedShortFormSeconds = nextUsed.coerceAtMost(budgetSec),
                lastActiveDateKey = todayKey,
                status = when {
                    budgetExhausted && sched.daysOfWeekMask == 0 -> ScheduleStatus.COMPLETED.name
                    sched.daysOfWeekMask == 0 -> ScheduleStatus.ACTIVE.name
                    else -> sched.status
                }
            )
        )

        val userState = dao.getUserStateSnapshot()
        val dialLockdownActive = (userState?.focusLockdownUntilMs ?: 0L) > now
        val limit = AccessRepository.computeScheduledMinutesForDate(
            schedules = dao.getSchedulesSnapshot(),
            strictPeriods = dao.getStrictPeriodsSnapshot(),
            dateKey = todayKey
        )
        val existingDay = dao.getDailyRecord(todayKey)
        val totalShortSec = (existingDay?.shortFormSecondsTracked ?: 0) + deltaSeconds
        val totalShortMins = (totalShortSec + 30) / 60
        val nextDay = (existingDay ?: DailyWellbeingEntity(
            dateKey = todayKey,
            dailyLimitMinutes = limit,
            scrolledMinutes = 0,
            reclaimedMinutes = 0,
            shortFormBlocked = 0,
            feedsBlocked = 0,
            urgeSpikes = 0,
            recoveryScore = 95,
            settled = false,
            shortFormSecondsTracked = 0
        )).copy(
            dailyLimitMinutes = limit,
            shortFormSecondsTracked = totalShortSec,
            scrolledMinutes = maxOf(existingDay?.scrolledMinutes ?: 0, totalShortMins)
        )
        dao.upsertDailyRecord(nextDay)

        return budgetExhausted || clockExpired || dialLockdownActive
    }

    private fun findActiveScheduledWindow(
        schedules: List<ScrollScheduleEntity>,
        normalizedPkg: String,
        nowMs: Long,
        todayKey: String
    ): ScrollScheduleEntity? {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val nowMinuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

        return schedules.firstOrNull { sched ->
            val targetMatch = sched.targetPackage == normalizedPkg || sched.targetPackage == "ALL"
            if (!targetMatch) return@firstOrNull false

            if (sched.daysOfWeekMask != 0) {
                val todayIncluded = CalendarScheduleBridge.isTodayIncludedInMask(sched.daysOfWeekMask, nowMs)
                val notSettledToday = sched.lastSettledDateKey != todayKey
                val insideTimeOfDay = nowMinuteOfDay in sched.startMinuteOfDay until sched.endMinuteOfDay
                todayIncluded && notSettledToday && insideTimeOfDay
            } else {
                val endMs = sched.startEpochMs + sched.durationMinutes * 60_000L
                val insideSpan = nowMs in sched.startEpochMs..endMs
                val validStatus = sched.status == ScheduleStatus.ACTIVE.name ||
                    sched.status == ScheduleStatus.UPCOMING.name
                insideSpan && validStatus
            }
        }
    }

    private fun normalizePackage(pkg: String): String {
        return if (pkg == "com.ss.android.ugc.trill") "com.zhiliaoapp.musically" else pkg
    }

    private fun detectShortFormSurface(pkg: String, root: AccessibilityNodeInfo): SurfaceDetection {
        return when (pkg) {
            "com.instagram.android" -> detectInstagramReels(root)
            "com.google.android.youtube" -> detectYouTubeShorts(root)
            "com.facebook.katana" -> detectFacebookReels(root)
            "com.snapchat.android" -> detectSnapchatSpotlight(root)
            "com.zhiliaoapp.musically" -> detectTikTokFeed(root)
            "com.twitter.android" -> detectXImmersiveVideo(root)
            "com.reddit.frontpage" -> detectRedditVideoFeed(root)
            else -> SurfaceDetection.NONE
        }
    }

    private fun detectInstagramReels(root: AccessibilityNodeInfo): SurfaceDetection {
        if (hasSelectedViewByIds(root, listOf("com.instagram.android:id/clips_tab"))) {
            return SurfaceDetection.SHORT_FORM_TAB
        }
        if (hasSelectedTabWithLabel(root, setOf("reels"))) {
            return SurfaceDetection.SHORT_FORM_TAB
        }
        val exactPlayerIds = listOf(
            "com.instagram.android:id/clips_viewer_view_pager",
            "com.instagram.android:id/clips_viewer_video_layout",
            "com.instagram.android:id/clips_video_container",
            "com.instagram.android:id/clips_ufi_component",
            "com.instagram.android:id/clips_swipe_refresh_container",
            "com.instagram.android:id/clips_viewer_fragment"
        )
        if (hasVisibleViewByIds(root, exactPlayerIds)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        val playerIdTokens = listOf(
            "clips_viewer",
            "clips_video_container",
            "clips_ufi",
            "clips_media_info",
            "clips_author_info"
        )
        if (hasVisibleViewIdContaining(root, playerIdTokens)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        return SurfaceDetection.NONE
    }

    private fun detectYouTubeShorts(root: AccessibilityNodeInfo): SurfaceDetection {
        if (hasSelectedTabWithLabel(root, setOf("shorts"))) {
            return SurfaceDetection.SHORT_FORM_TAB
        }
        val exactPlayerIds = listOf(
            "com.google.android.youtube:id/reel_recycler",
            "com.google.android.youtube:id/reel_watch_fragment_root",
            "com.google.android.youtube:id/reel_watch_player",
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/reel_pivot_button",
            "com.google.android.youtube:id/reel_dyn_like",
            "com.google.android.youtube:id/reel_dyn_remix",
            "com.google.android.youtube:id/shorts_player_view"
        )
        if (hasVisibleViewByIds(root, exactPlayerIds)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        val playerIdTokens = listOf(
            "reel_recycler",
            "reel_watch_",
            "reel_player_page",
            "shorts_player"
        )
        if (hasVisibleViewIdContaining(root, playerIdTokens)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        return SurfaceDetection.NONE
    }

    private fun detectFacebookReels(root: AccessibilityNodeInfo): SurfaceDetection {
        if (hasSelectedTabWithLabel(root, setOf("reels", "video"))) {
            return SurfaceDetection.SHORT_FORM_TAB
        }
        val playerIdTokens = listOf(
            "fb_shorts_viewer",
            "fb_shorts_unified_player",
            "reels_viewer",
            "short_form_video_viewer"
        )
        if (hasVisibleViewIdContaining(root, playerIdTokens)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        return SurfaceDetection.NONE
    }

    private fun detectSnapchatSpotlight(root: AccessibilityNodeInfo): SurfaceDetection {
        if (hasSelectedTabWithLabel(root, setOf("spotlight"))) {
            return SurfaceDetection.SHORT_FORM_TAB
        }
        val playerIdTokens = listOf(
            "spotlight_view_pager",
            "spotlight_player",
            "spotlight_feed"
        )
        if (hasVisibleViewIdContaining(root, playerIdTokens)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        return SurfaceDetection.NONE
    }

    private fun detectTikTokFeed(root: AccessibilityNodeInfo): SurfaceDetection {
        if (hasSelectedTabWithLabel(root, setOf("home", "for you", "following", "friends"))) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        val playerIdTokens = listOf("vertical_view_pager", "feed_view_pager", "video_view")
        if (hasVisibleViewIdContaining(root, playerIdTokens)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        return SurfaceDetection.NONE
    }

    private fun detectXImmersiveVideo(root: AccessibilityNodeInfo): SurfaceDetection {
        val playerIdTokens = listOf("immersive_video", "explore_video_pager", "media_pager")
        if (hasVisibleViewIdContaining(root, playerIdTokens)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        return SurfaceDetection.NONE
    }

    private fun detectRedditVideoFeed(root: AccessibilityNodeInfo): SurfaceDetection {
        val playerIdTokens = listOf("watch_feed", "video_feed_pager", "immersive_video")
        if (hasVisibleViewIdContaining(root, playerIdTokens)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }
        return SurfaceDetection.NONE
    }

    private fun tryNavigateToSafeHomeTab(pkg: String, root: AccessibilityNodeInfo): Boolean {
        val safeIds = when (pkg) {
            "com.instagram.android" -> listOf("com.instagram.android:id/feed_tab")
            else -> emptyList()
        }
        for (id in safeIds) {
            val matches = root.findAccessibilityNodeInfosByViewId(id)
            val target = matches?.firstOrNull { it.isVisibleToUser && it.isClickable }
            if (target != null) {
                return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
        val safeLabels = when (pkg) {
            "com.instagram.android", "com.google.android.youtube", "com.facebook.katana" -> setOf("home")
            "com.snapchat.android" -> setOf("chat", "camera")
            else -> emptySet()
        }
        if (safeLabels.isEmpty()) return false
        val tabNode = findClickableNodeByExactLabel(root, safeLabels)
        return tabNode?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun hasVisibleViewByIds(root: AccessibilityNodeInfo, fullIds: List<String>): Boolean {
        for (id in fullIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            if (!nodes.isNullOrEmpty() && nodes.any { it.isVisibleToUser }) return true
        }
        return false
    }

    private fun hasSelectedViewByIds(root: AccessibilityNodeInfo, fullIds: List<String>): Boolean {
        for (id in fullIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            if (!nodes.isNullOrEmpty() && nodes.any { it.isVisibleToUser && it.isSelected }) return true
        }
        return false
    }

    private fun hasSelectedTabWithLabel(root: AccessibilityNodeInfo, labels: Set<String>): Boolean {
        return traverseTree(root) { node ->
            if (!node.isVisibleToUser || !node.isSelected) return@traverseTree false
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            desc in labels || text in labels
        }
    }

    private fun hasVisibleViewIdContaining(root: AccessibilityNodeInfo, tokens: List<String>): Boolean {
        return traverseTree(root) { node ->
            if (!node.isVisibleToUser) return@traverseTree false
            val id = node.viewIdResourceName?.lowercase(Locale.US) ?: return@traverseTree false
            tokens.any { token -> id.contains(token) }
        }
    }

    private fun findClickableNodeByExactLabel(
        root: AccessibilityNodeInfo,
        labels: Set<String>
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_TRAVERSAL_NODES) {
            val (node, depth) = queue.removeFirst()
            visited++
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            if (node.isVisibleToUser && !node.isSelected && (desc in labels || text in labels)) {
                var clickable: AccessibilityNodeInfo? = node
                while (clickable != null && !clickable.isClickable) {
                    clickable = clickable.parent
                }
                if (clickable != null && clickable.isClickable) return clickable
            }
            if (depth < MAX_TRAVERSAL_DEPTH) {
                val count = node.childCount.coerceAtMost(24)
                for (i in 0 until count) {
                    node.getChild(i)?.let { queue.add(it to depth + 1) }
                }
            }
        }
        return null
    }

    private fun traverseTree(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): Boolean {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_TRAVERSAL_NODES) {
            val (node, depth) = queue.removeFirst()
            visited++
            if (predicate(node)) return true
            if (depth < MAX_TRAVERSAL_DEPTH) {
                val count = node.childCount.coerceAtMost(24)
                for (i in 0 until count) {
                    node.getChild(i)?.let { queue.add(it to depth + 1) }
                }
            }
        }
        return false
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Access Scroll Shield",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Calm alerts when Access pauses Reels, Shorts, or Strict Lock-In apps."
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun showNeuralGuardOverlayOnMain(
        packageName: String,
        platformName: String,
        detection: SurfaceDetection,
        riskPercent: Int,
        topDriver: String,
        isDark: Boolean
    ) {
        mainHandler.post {
            if (isOverlayShowing) return@post
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            val bgScrim = if (isDark) Color.parseColor("#CC12100E") else Color.parseColor("#992B1B16")
            val cardBg = if (isDark) Color.parseColor("#1C1917") else Color.parseColor("#FFFFFF")
            val cardStroke = if (isDark) Color.parseColor("#2A2522") else Color.parseColor("#E6E6E5")
            val primaryText = if (isDark) Color.parseColor("#F3EFEA") else Color.parseColor("#2B1B16")
            val secondaryText = if (isDark) Color.parseColor("#9C8F88") else Color.parseColor("#6B5B53")
            val accentColor = if (isDark) Color.parseColor("#C86D5B") else Color.parseColor("#AC5F4F")
            val pillBg = if (isDark) Color.parseColor("#F3EFEA") else Color.parseColor("#020202")
            val pillFg = if (isDark) Color.parseColor("#12100E") else Color.parseColor("#FFFFFF")

            val rootFrame = FrameLayout(this).apply {
                setBackgroundColor(bgScrim)
                setPadding(dp(20), dp(24), dp(20), dp(24))
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(22), dp(22), dp(22))
                background = GradientDrawable().apply {
                    setColor(cardBg)
                    cornerRadius = dp(28).toFloat()
                    setStroke(dp(1), cardStroke)
                }
            }

            val badgeView = TextView(this).apply {
                text = "NEURAL AUTO-GUARD • ${riskPercent}% URGE RISK"
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.MONOSPACE
            }
            card.addView(badgeView)

            val titleView = TextView(this).apply {
                text = "$platformName Paused"
                setTextColor(primaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, dp(6), 0, dp(4))
            }
            card.addView(titleView)

            val subView = TextView(this).apply {
                text = "Your on-device neural model detected a high-urge window driven by: $topDriver."
                setTextColor(secondaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPadding(0, 0, 0, dp(18))
            }
            card.addView(subView)

            val closeBtn = TextView(this).apply {
                text = "Return to Calm"
                setTextColor(pillFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = GradientDrawable().apply {
                    setColor(pillBg)
                    cornerRadius = dp(999).toFloat()
                }
                setOnClickListener {
                    neuralRiskCache.remove(packageName)
                    dismissOverlayOnMain()
                    serviceScope.launch {
                        neuralRepo.recordProtectionFeedback(
                            packageName = packageName,
                            displayName = platformName,
                            dismissedAsFalseAlarm = false,
                            strictModeActive = true
                        )
                    }
                    navigateBackFromShortForm(packageName, detection)
                }
            }
            card.addView(closeBtn)

            val falseAlarmBtn = TextView(this).apply {
                text = "Not an urge • Continue"
                setTextColor(secondaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(12), dp(12), dp(4))
                setOnClickListener {
                    neuralRiskCache.remove(packageName)
                    neuralOverrideUntilMs = System.currentTimeMillis() + NEURAL_OVERRIDE_COOLDOWN_MS
                    dismissOverlayOnMain()
                    serviceScope.launch {
                        neuralRepo.recordProtectionFeedback(
                            packageName = packageName,
                            displayName = platformName,
                            dismissedAsFalseAlarm = true,
                            strictModeActive = true
                        )
                    }
                }
            }
            card.addView(falseAlarmBtn)

            val cardParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
            rootFrame.addView(card, cardParams)
            attachOverlayView(wm, rootFrame)
        }
    }

    private fun sendNeuralAdvisoryNotification(platformName: String, riskPercent: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            102,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Not the best time for $platformName")
            .setContentText("Neural Engine detects a ${riskPercent}% urge window right now.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NEURAL_NOTIFICATION_ID, notification)
    }

    private fun sendCalmInterventionNotification(platformName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$platformName paused by Access")
            .setContentText("Outside your scroll window — borrow at 2× Vault interest or stay focused.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun sendPaymentPausedResumeNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            103,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_tile)
            .setContentTitle("Scroll Shield Paused for Payment")
            .setContentText("Your payment app can run freely. Tap here to re-enable Access when done.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(PAYMENT_PAUSED_NOTIFICATION_ID, notification)
    }

    private fun cancelPaymentPausedNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.cancel(PAYMENT_PAUSED_NOTIFICATION_ID)
    }

    companion object {
        const val ACTION_PAYMENT_PAUSE = "com.example.action.PAYMENT_PAUSE_SHIELD"

        private const val CHANNEL_ID = "access_scroll_shield"
        private const val NOTIFICATION_ID = 4091
        private const val NEURAL_NOTIFICATION_ID = 4092
        private const val PAYMENT_PAUSED_NOTIFICATION_ID = 4093
        private const val INTERCEPTION_COOLDOWN_MS = 1_500L
        private const val CONTENT_EVENT_THROTTLE_MS = 750L
        private const val MAINTENANCE_INTERVAL_MS = 60_000L
        private const val NEURAL_RISK_CACHE_TTL_MS = 2L * 60_000L
        private const val NEURAL_ADVISORY_COOLDOWN_MS = 15L * 60_000L
        private const val NEURAL_OVERRIDE_COOLDOWN_MS = 15L * 60_000L
        private const val CLEAN_CHECK_INTERVAL_MS = 10L * 60_000L
        private const val TIMER_FLUSH_INTERVAL_MS = 10_000L
        private const val STRICT_TIMER_FLUSH_INTERVAL_MS = 5_000L
        private const val MAX_TRAVERSAL_DEPTH = 24
        private const val MAX_TRAVERSAL_NODES = 350

        fun requestPaymentPause(context: Context) {
            val intent = Intent(ACTION_PAYMENT_PAUSE).setPackage(context.packageName)
            context.sendBroadcast(intent)
        }

        private val SUPPORTED_PACKAGES = setOf(
            "com.instagram.android",
            "com.google.android.youtube",
            "com.zhiliaoapp.musically",
            "com.facebook.katana",
            "com.snapchat.android",
            "com.twitter.android",
            "com.reddit.frontpage"
        )
    }
}
