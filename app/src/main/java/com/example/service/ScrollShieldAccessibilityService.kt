package com.example.service

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import com.example.data.local.PlatformCategory
import com.example.data.local.ScheduleSource
import com.example.data.local.ScheduleStatus
import com.example.data.local.ScrollScheduleEntity
import com.example.domain.AccessRepository
import com.example.ui.theme.AccessThemeMode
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

class ScrollShieldAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastInterceptionMs: Long = 0L

    // Active Reels/Shorts or Strict-Day stopwatch state
    private val sessionLock = Any()
    private var activePkg: String? = null
    private var activeScheduleId: String? = null
    private var activeIsStrictDayMode: Boolean = false
    private var lastTickMs: Long = 0L
    private var tickerJob: Job? = null

    // Accessibility Overlay Pop-up Tab state (TYPE_ACCESSIBILITY_OVERLAY — zero extra permissions needed!)
    private var overlayView: View? = null
    @Volatile
    private var isOverlayShowing: Boolean = false

    private enum class SurfaceDetection {
        NONE,
        SHORT_FORM_TAB,
        SHORT_FORM_PLAYER
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        ensureNotificationChannel()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventPkg = event?.packageName?.toString() ?: return
        // Ignore events originating from our own Access overlay / app
        if (eventPkg == applicationContext.packageName) return

        val normalizedPkg = normalizePackage(eventPkg)

        // If user left monitored apps completely, stop timers & dismiss any open pop-up overlay
        if (normalizedPkg !in SUPPORTED_PACKAGES) {
            stopAndFlushTimer()
            dismissOverlayOnMain()
            return
        }

        val root = rootInActiveWindow ?: return
        val rootPkg = root.packageName?.toString()?.let(::normalizePackage) ?: return
        if (rootPkg != normalizedPkg) return

        val now = System.currentTimeMillis()
        serviceScope.launch {
            val repo = AccessRepository(applicationContext)
            val dao = AccessDatabase.getInstance(applicationContext).accessDao()
            val rule = dao.getAppRule(normalizedPkg) ?: return@launch
            val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))

            // 1. Check if today is a Calendar-integrated STRICT LOCK-IN DAY
            val strictPeriods = dao.getStrictPeriodsSnapshot()
            val activeStrictPeriod = strictPeriods.firstOrNull { todayKey in it.startDateKey..it.endDateKey }
            if (activeStrictPeriod != null) {
                repo.evaluateStrictDayRewards()
                val dayRecord = dao.getDailyRecord(todayKey)
                val usedStrictSec = dayRecord?.strictDayUsedSeconds ?: 0
                if (usedStrictSec < AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS) {
                    // Within shared 15m unscheduled pool across all 7 distracting apps
                    startOrContinueStrictDayTimer(normalizedPkg)
                    return@launch
                }

                // 15m shared Strict Day pool exhausted -> Full-app hard block + calm Lock-In popup (no Vault borrow!)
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

            // 2. Normal Mode: ONLY detect Reels / Shorts / Spotlight / Infinite video surfaces
            // Instagram DMs / Home / Stories & standard YouTube videos remain 100% untouched!
            val detection = detectShortFormSurface(normalizedPkg, root)
            if (detection == SurfaceDetection.NONE) {
                stopAndFlushTimer()
                dismissOverlayOnMain()
                return@launch
            }

            if (!rule.shieldEnabled) {
                stopAndFlushTimer()
                return@launch
            }

            repo.purgeExpiredVaultLots(now)
            repo.settleExpiredWindows()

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

            // 3. Window Closed / Budget Exhausted -> Show tactile Impulse Borrow Pop-up Tab (2x Vault Interest!)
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
        }
    }

    override fun onInterrupt() {
        stopAndFlushTimer()
        dismissOverlayOnMain()
    }

    override fun onDestroy() {
        stopAndFlushTimer()
        dismissOverlayOnMain()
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
        dao.upsertAppRule(
            rule.copy(
                blockedCount = rule.blockedCount + 1,
                updatedAtMs = nowMs
            )
        )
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
    }

    /**
     * Calm floating Pop-up Tab overlay rendered right over Reels/Shorts when scheduled time is over.
     * Offers 2m (-4m), 5m (-10m), 10m (-20m), and 15m (-30m) at 2x Vault interest, or Stay Focused.
     */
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

            // Monospace badge
            val badgeView = TextView(this).apply {
                text = if (dialLockdownActive) "FOCUS LOCKDOWN ACTIVE" else "2× VAULT INTEREST • WINDOW CLOSED"
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.MONOSPACE
            }
            card.addView(badgeView)

            // Title
            val titleView = TextView(this).apply {
                text = "$platformName Paused"
                setTextColor(primaryText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, dp(6), 0, dp(4))
            }
            card.addView(titleView)

            // Subtitle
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

            // Primary escape CTA: Stay Focused (Go Back)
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

    /**
     * Strict Lock-In Day hard-block overlay shown once the shared 15m unscheduled daily pool runs out.
     * Vault borrowing is completely disabled on Strict Days.
     */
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
        } catch (_: Exception) {
            // Fallback cleanly to Back navigation if system refuses overlay
            isOverlayShowing = false
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    private fun dismissOverlayOnMain() {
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
        val scheduleToFlush: String?
        val wasStrictMode: Boolean
        val deltaSec: Int
        synchronized(sessionLock) {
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

    companion object {
        private const val CHANNEL_ID = "access_scroll_shield"
        private const val NOTIFICATION_ID = 4091
        private const val INTERCEPTION_COOLDOWN_MS = 1_500L
        private const val TIMER_FLUSH_INTERVAL_MS = 10_000L
        private const val STRICT_TIMER_FLUSH_INTERVAL_MS = 5_000L
        private const val MAX_TRAVERSAL_DEPTH = 24
        private const val MAX_TRAVERSAL_NODES = 350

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
