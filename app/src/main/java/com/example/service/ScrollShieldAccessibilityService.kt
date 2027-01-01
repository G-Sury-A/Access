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
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.AccessDao
import com.example.data.local.AccessDatabase
import com.example.data.local.AccessPreferences
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.PlatformCategory
import com.example.data.local.ScheduleSource
import com.example.data.local.ScheduleStatus
import com.example.data.local.ScrollScheduleEntity
import com.example.domain.AccessRepository
import com.example.domain.NeuralRepository
import com.example.neural.DeviceContextClassifier
import com.example.neural.VoiceMessage
import com.example.neural.VoiceMode
import com.example.ui.theme.AccessThemeMode
import com.example.widget.WidgetSyncCoordinator
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class ScrollShieldAccessibilityService : AccessibilityService() {

    private val serviceExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + serviceExceptionHandler)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val accessRepo: AccessRepository by lazy { AccessRepository(applicationContext) }
    private val neuralRepo: NeuralRepository by lazy { NeuralRepository(applicationContext) }
    private val overlayRenderer: ShieldOverlayRenderer by lazy { ShieldOverlayRenderer(this) }

    private val isEvaluatingEvent = AtomicBoolean(false)
    private val neuralRiskCache = ConcurrentHashMap<String, Pair<Float, Long>>()

    @Volatile
    private var cachedThemeMode: AccessThemeMode = AccessThemeMode.SYSTEM

    @Volatile
    private var lastContentEvalMs: Long = 0L

    @Volatile
    private var lastMaintenanceMs: Long = 0L

    @Volatile
    private var lastMaintenanceDateKey: String = ""

    @Volatile
    private var lastInterceptionMs: Long = 0L

    @Volatile
    private var lastNeuralAdvisoryMs: Long = 0L

    @Volatile
    private var lastCleanHourCheckMs: Long = 0L

    @Volatile
    private var neuralOverrideUntilMs: Long = 0L

    @Volatile
    private var earnedBreakUntilMs: Long = 0L

    @Volatile
    private var currentForegroundSupportedPkg: String? = null

    @Volatile
    private var pendingReevalPkg: String? = null

    /**
     * Exact normalized set of apps currently enabled by the user on the Shield screen.
     * Both Android's AccessibilityServiceInfo.packageNames and runtime event checks are
     * dynamically restricted to ONLY these packages.
     */
    @Volatile
    private var activeGuardedPackages: Set<String> = emptySet()

    private var settlingCheckRunnable: Runnable? = null
    private var foregroundMonitorJob: Job? = null

    @Volatile
    private var autoPauseForPaymentsEnabled: Boolean = true
    private var paymentWatcherJob: Job? = null
    private var lastPaymentPollMs: Long = 0L
    private val paymentPauseTriggered = AtomicBoolean(false)

    private val sessionLock = Any()
    private var activePkg: String? = null
    private var activeScheduleId: String? = null
    private var activeIsStrictDayMode: Boolean = false
    private var lastTickMs: Long = 0L
    private var tickerJob: Job? = null

    private var activeOverlayHandle: ShieldOverlayRenderer.ActiveOverlayHandle? = null
    @Volatile
    private var isOverlayShowing: Boolean = false
    private var overlayWatchdogJob: Job? = null

    private var receiverRegistered: Boolean = false
    private var timeTickRegistered: Boolean = false
    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_TIME_TICK && WidgetSyncCoordinator.hasAnyWidgets(applicationContext)) {
                WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
            }
        }
    }
    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    registerTimeTickIfNeeded()
                    startPaymentWatcherIfEligible()
                    if (WidgetSyncCoordinator.hasAnyWidgets(applicationContext)) {
                        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    if (WidgetSyncCoordinator.hasAnyWidgets(applicationContext)) {
                        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    unregisterTimeTickIfNeeded()
                    currentForegroundSupportedPkg = null
                    stopPaymentWatcher()
                    stopForegroundMonitor()
                    stopAndFlushTimer()
                    dismissOverlayOnMain(animate = false)
                }
                ACTION_PAYMENT_PAUSE -> {
                    triggerPaymentPause(reasonAppLabel = null)
                }
                ACTION_SYNC_APP_SCOPE -> {
                    serviceScope.launch {
                        val rules = AccessDatabase.getInstance(applicationContext).accessDao().getAppRulesSnapshot()
                        applyDynamicPackageScope(rules)
                    }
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
        AccessHapticEngine.init(applicationContext)
        ensureNotificationChannel()
        cancelPaymentPausedNotification()
        paymentPauseTriggered.set(false)

        // Keep theme, sound, haptic, and payment auto-pause preferences live-synced in memory.
        serviceScope.launch {
            AccessPreferences(applicationContext).prefsFlow.collect { prefs ->
                cachedThemeMode = prefs.themeMode
                AccessHapticEngine.enabled = prefs.hapticsEnabled
                AccessSoundEngine.enabled = prefs.soundEffectsEnabled
                autoPauseForPaymentsEnabled = prefs.autoPauseForPayments
                if (prefs.autoPauseForPayments) {
                    startPaymentWatcherIfEligible()
                } else {
                    stopPaymentWatcher()
                }
            }
        }

        // Dynamically restrict Android's AccessibilityServiceInfo.packageNames strictly to the apps
        // the user has enabled on the Shield page — updates live on every toggle.
        serviceScope.launch {
            val dao = AccessDatabase.getInstance(applicationContext).accessDao()
            if (dao.getAppRulesSnapshot().isEmpty()) {
                dao.upsertAppRules(AccessRepository.defaultMonitoredPlatforms())
            }
            dao.observeAppRules().collect { rules ->
                applyDynamicPackageScope(rules)
            }
        }

        if (!receiverRegistered) {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(ACTION_PAYMENT_PAUSE)
                addAction(ACTION_SYNC_APP_SCOPE)
            }
            ContextCompat.registerReceiver(
                this,
                systemReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (power == null || power.isInteractive) {
            registerTimeTickIfNeeded()
        }
        ShieldPaymentPauseTileService.requestTileRefresh(applicationContext)
        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
    }

    /**
     * Dynamically updates Android's AccessibilityServiceInfo.packageNames so the OS only dispatches
     * accessibility events for apps explicitly enabled by the user on the Shield page.
     * Uses a non-existent sentinel when 0 apps are selected (since Android treats null/empty as ALL apps).
     */
    private fun applyDynamicPackageScope(rules: List<MonitoredAppRuleEntity>) {
        val enabledNormalized = rules
            .filter { it.shieldEnabled }
            .map { normalizePackage(it.packageName) }
            .filter { it in SUPPORTED_PACKAGES }
            .toSet()

        activeGuardedPackages = enabledNormalized

        val rawPackagesForOs = buildList {
            for (pkg in enabledNormalized) {
                add(pkg)
                if (pkg == "com.zhiliaoapp.musically") {
                    add("com.ss.android.ugc.trill")
                }
            }
        }.distinct().sorted()

        mainHandler.post {
            try {
                val info = serviceInfo
                if (info != null) {
                    info.packageNames = if (rawPackagesForOs.isEmpty()) {
                        arrayOf(NO_GUARDED_APPS_SENTINEL)
                    } else {
                        rawPackagesForOs.toTypedArray()
                    }
                    serviceInfo = info
                }
            } catch (_: Exception) {
            }

            // If the user just turned off the currently foregrounded app, release immediately.
            val currentFg = currentForegroundSupportedPkg
            if (currentFg != null && currentFg !in enabledNormalized) {
                currentForegroundSupportedPkg = null
                stopForegroundMonitor()
                stopAndFlushTimer()
                dismissOverlayOnMain(animate = true)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventPkg = event?.packageName?.toString() ?: return
        if (eventPkg == applicationContext.packageName) return

        val normalizedPkg = normalizePackage(eventPkg)
        val eventNow = System.currentTimeMillis()
        DeviceContextClassifier.recordAppSwitch(normalizedPkg, eventNow)

        if (normalizedPkg !in activeGuardedPackages) {
            currentForegroundSupportedPkg = null
            stopForegroundMonitor()
            stopAndFlushTimer()
            dismissOverlayOnMain(animate = true)
            if (eventNow - lastCleanHourCheckMs >= CLEAN_CHECK_INTERVAL_MS) {
                lastCleanHourCheckMs = eventNow
                serviceScope.launch {
                    val dao = AccessDatabase.getInstance(applicationContext).accessDao()
                    val strictNow = dao.getUserStateSnapshot()?.strictModeEnabled == true
                    neuralRepo.maybeRecordCleanActiveHour(strictNow)
                    // Proactively notify 15–35 minutes before an upcoming predicted urge spike window
                    neuralRepo.checkUpcomingSpikeAlert(eventNow)?.let { alert ->
                        sendPreSpikeNotification(alert.title, alert.message)
                    }
                }
            }
            return
        }

        currentForegroundSupportedPkg = normalizedPkg
        ensureForegroundMonitorRunning(normalizedPkg)

        // While an intervention overlay is already guarding the screen, ignore noisy background
        // events from the social app underneath so it can never accidentally dismiss the shield.
        if (isOverlayShowing) return

        val eventType = event.eventType
        val isHighPriorityTransition = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            eventType == AccessibilityEvent.TYPE_VIEW_SELECTED ||
            eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED ||
            eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED

        if (isHighPriorityTransition) {
            scheduleSettlingCheck(normalizedPkg)
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val timerAlreadyTracking = synchronized(sessionLock) {
                activePkg == normalizedPkg && tickerJob?.isActive == true
            }
            if (timerAlreadyTracking) return
            if (eventNow - lastContentEvalMs < CONTENT_EVENT_THROTTLE_MS) {
                pendingReevalPkg = normalizedPkg
                return
            }
            lastContentEvalMs = eventNow
        }

        evaluateCurrentWindow(normalizedPkg, forceImmediate = isHighPriorityTransition)
    }

    /**
     * Schedules a fast post-transition check (220ms) so when Instagram or YouTube finishes
     * inflating the Reels/Shorts player right after a tap/scroll, Access catches it every time.
     */
    private fun scheduleSettlingCheck(normalizedPkg: String) {
        settlingCheckRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            if (!isOverlayShowing && currentForegroundSupportedPkg == normalizedPkg) {
                evaluateCurrentWindow(normalizedPkg, forceImmediate = true)
            }
        }
        settlingCheckRunnable = runnable
        mainHandler.postDelayed(runnable, SETTLING_CHECK_DELAY_MS)
    }

    /**
     * Lightweight active-session monitor that runs ONLY while one of the 7 supported social apps
     * is in the foreground (cancels the instant the user leaves the app or turns off the screen).
     * Guarantees 100% Reels/Shorts detection even when the host app emits zero accessibility events
     * while playing video.
     */
    private fun ensureForegroundMonitorRunning(pkg: String) {
        if (foregroundMonitorJob?.isActive == true && currentForegroundSupportedPkg == pkg) return
        foregroundMonitorJob?.cancel()
        foregroundMonitorJob = serviceScope.launch {
            while (isActive) {
                delay(FOREGROUND_POLL_INTERVAL_MS)
                val targetPkg = currentForegroundSupportedPkg ?: break
                if (isOverlayShowing) continue
                val timerRunning = synchronized(sessionLock) {
                    activePkg == targetPkg && tickerJob?.isActive == true
                }
                if (timerRunning) continue

                mainHandler.post {
                    val liveRoot = resolveAnySupportedRootNode()
                    if (liveRoot == null) {
                        currentForegroundSupportedPkg = null
                        stopForegroundMonitor()
                        stopAndFlushTimer()
                        return@post
                    }
                    val livePkg = liveRoot.packageName?.toString()?.let(::normalizePackage)
                    if (livePkg == null || livePkg !in activeGuardedPackages) {
                        currentForegroundSupportedPkg = null
                        stopForegroundMonitor()
                        stopAndFlushTimer()
                        return@post
                    }
                    currentForegroundSupportedPkg = livePkg
                    evaluateRootNode(livePkg, liveRoot, forceImmediate = false)
                }
            }
        }
    }

    private fun stopForegroundMonitor() {
        settlingCheckRunnable?.let { mainHandler.removeCallbacks(it) }
        settlingCheckRunnable = null
        foregroundMonitorJob?.cancel()
        foregroundMonitorJob = null
    }

    private fun evaluateCurrentWindow(normalizedPkg: String, forceImmediate: Boolean) {
        val root = resolveTargetRootNode(normalizedPkg) ?: return
        evaluateRootNode(normalizedPkg, root, forceImmediate)
    }

    private fun evaluateRootNode(
        normalizedPkg: String,
        root: AccessibilityNodeInfo,
        forceImmediate: Boolean
    ) {
        if (isOverlayShowing) return
        if (!isEvaluatingEvent.compareAndSet(false, true)) {
            pendingReevalPkg = normalizedPkg
            return
        }

        // Inspect AccessibilityNodeInfo synchronously on the callback/main thread so the node tree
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

                val preState = dao.getUserStateSnapshot()
                if ((preState?.focusLockdownUntilMs ?: 0L) in 1..now) {
                    val completion = repo.checkAndCompleteExpiredFocusLockdown()
                    if (completion.completed) {
                        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
                    }
                }

                val rule = dao.getAppRule(normalizedPkg) ?: return@launch
                if (!rule.shieldEnabled || normalizedPkg !in activeGuardedPackages) {
                    stopAndFlushTimer()
                    return@launch
                }

                // Strictly tie ALL blocking overlays (including Strict Days & Neural Guard)
                // to active short-form video surfaces (Reels, Shorts, Spotlight, etc.) ONLY.
                // Regular feeds, messages, profiles, search, stories, and long-form videos stay usable.
                if (detection == SurfaceDetection.NONE) {
                    stopAndFlushTimer()
                    return@launch
                }

                val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))

                if (now - lastMaintenanceMs >= MAINTENANCE_INTERVAL_MS || lastMaintenanceDateKey != todayKey) {
                    lastMaintenanceMs = now
                    lastMaintenanceDateKey = todayKey
                    repo.purgeExpiredVaultLots(now)
                    repo.settleExpiredWindows(now)
                }

                val schedules = dao.getSchedulesSnapshot()
                val matchingSchedule = findActiveScheduledWindow(
                    schedules = schedules,
                    normalizedPkg = normalizedPkg,
                    nowMs = now,
                    todayKey = todayKey
                )
                val vaultTimeRunning = matchingSchedule?.source == ScheduleSource.TIME_VAULT.name
                val strictPeriods = dao.getStrictPeriodsSnapshot()
                val activeStrictPeriod = strictPeriods.firstOrNull { todayKey in it.startDateKey..it.endDateKey }
                val userState = dao.getUserStateSnapshot()
                val dialLockdownActive = (userState?.focusLockdownUntilMs ?: 0L) > now

                val hasOpenDailyAllowance = matchingSchedule != null &&
                    matchingSchedule.source != ScheduleSource.TIME_VAULT.name &&
                    !dialLockdownActive &&
                    !rule.strictLockdown &&
                    run {
                        val effectiveUsed = if (matchingSchedule.daysOfWeekMask != 0 &&
                            matchingSchedule.lastActiveDateKey != todayKey
                        ) {
                            0
                        } else {
                            matchingSchedule.usedShortFormSeconds
                        }
                        effectiveUsed < matchingSchedule.durationMinutes * 60
                    }
                val hasOpenVaultAllowance = vaultTimeRunning && !dialLockdownActive
                val isNonScheduledTimeForNeural =
                    activeStrictPeriod == null && !hasOpenVaultAllowance && !hasOpenDailyAllowance

                // PRIORITY #1 (UNCONDITIONAL TOP PRIORITY): Neural Auto-Guard ALWAYS pops up
                // without fail on high-urge short-form sessions. During non-scheduled time it
                // merges with the 2× Vault Interest picker inside ONE two-stage Stark overlay.
                if (checkAndTriggerNeuralGuard(
                        dao = dao,
                        rule = rule,
                        normalizedPkg = normalizedPkg,
                        detection = detection,
                        todayKey = todayKey,
                        now = now,
                        vaultTimeRunning = vaultTimeRunning,
                        allowMergedVaultBorrow = isNonScheduledTimeForNeural,
                        vaultBalance = userState?.vaultBalanceMinutes ?: 0,
                        dialLockdownActive = dialLockdownActive
                    )
                ) {
                    return@launch
                }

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
                    if (!forceImmediate && currentNow - lastInterceptionMs < INTERCEPTION_COOLDOWN_MS) return@launch
                    lastInterceptionMs = currentNow

                    recordBlockedAttempt(dao, rule, todayKey, currentNow)
                    val strictVoiceMsg = neuralRepo.composeVoiceMessage(
                        mode = VoiceMode.STRICT_DAY,
                        appName = rule.displayName
                    )
                    showStrictDayBlockedOverlayOnMain(
                        packageName = normalizedPkg,
                        platformName = rule.displayName,
                        periodLabel = activeStrictPeriod.label,
                        isDark = resolveDarkTheme(),
                        voiceMsg = strictVoiceMsg
                    )
                    return@launch
                }

                // PRIORITY #2: Already-open TIME_VAULT time takes priority over regular Daily
                // schedules and Impulse Borrow popups — consume it first and only send the
                // Impulse Borrow popup once the open Vault time is used up.
                if (matchingSchedule != null &&
                    matchingSchedule.source == ScheduleSource.TIME_VAULT.name &&
                    !dialLockdownActive
                ) {
                    if (matchingSchedule.status != ScheduleStatus.ACTIVE.name) {
                        dao.upsertSchedule(matchingSchedule.copy(status = ScheduleStatus.ACTIVE.name))
                    }
                    startOrContinueShortFormTimer(normalizedPkg, matchingSchedule.id)
                    return@launch
                }

                val allowedByLockState = !dialLockdownActive && !rule.strictLockdown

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
                        startOrContinueShortFormTimer(normalizedPkg, matchingSchedule.id)
                        return@launch
                    }
                }

                stopAndFlushTimer()
                if (isOverlayShowing) return@launch
                val currentNow = System.currentTimeMillis()
                if (!forceImmediate && currentNow - lastInterceptionMs < INTERCEPTION_COOLDOWN_MS) return@launch
                lastInterceptionMs = currentNow

                recordBlockedAttempt(dao, rule, todayKey, currentNow)
                val vaultBalance = userState?.vaultBalanceMinutes ?: 0

                val voiceMsg = neuralRepo.composeVoiceMessage(
                    mode = VoiceMode.IMPULSE_BORROW,
                    appName = rule.displayName
                )
                showImpulseBorrowOverlayOnMain(
                    packageName = normalizedPkg,
                    platformName = rule.displayName,
                    detection = detection,
                    vaultBalance = vaultBalance,
                    dialLockdownActive = dialLockdownActive,
                    isDark = resolveDarkTheme(),
                    voiceMsg = voiceMsg
                )
                sendCalmInterventionNotification(rule.displayName, voiceMsg)
            } finally {
                isEvaluatingEvent.set(false)
                val queuedPkg = pendingReevalPkg
                pendingReevalPkg = null
                if (queuedPkg != null && !isOverlayShowing && currentForegroundSupportedPkg == queuedPkg) {
                    mainHandler.postDelayed({
                        if (!isOverlayShowing && currentForegroundSupportedPkg == queuedPkg) {
                            evaluateCurrentWindow(queuedPkg, forceImmediate = false)
                        }
                    }, 90L)
                }
            }
        }
    }

    /**
     * Resolves the AccessibilityNodeInfo root for [targetPkg], checking [rootInActiveWindow] first
     * and falling back to [windows] so floating keyboards, toasts, or system bars never blind detection.
     */
    private fun resolveTargetRootNode(targetPkg: String): AccessibilityNodeInfo? {
        val active = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        }
        val activePkgName = active?.packageName?.toString()?.let(::normalizePackage)
        if (active != null && activePkgName == targetPkg) return active

        val allWindows = try {
            windows
        } catch (_: Exception) {
            null
        } ?: return null

        var fallbackMatch: AccessibilityNodeInfo? = null
        for (win in allWindows) {
            if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = win.root ?: continue
            val winPkg = root.packageName?.toString()?.let(::normalizePackage)
            if (winPkg == targetPkg) {
                if (win.isActive || win.isFocused) return root
                fallbackMatch = root
            }
        }
        return fallbackMatch
    }

    private fun resolveAnySupportedRootNode(): AccessibilityNodeInfo? {
        val guarded = activeGuardedPackages
        if (guarded.isEmpty()) return null
        val active = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        }
        val activePkgName = active?.packageName?.toString()?.let(::normalizePackage)
        if (active != null && activePkgName != null && activePkgName in guarded) {
            return active
        }
        val allWindows = try {
            windows
        } catch (_: Exception) {
            null
        } ?: return null

        // Check if another non-guarded application window is actively focused (e.g., launcher/home)
        for (win in allWindows) {
            if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION && (win.isActive || win.isFocused)) {
                val root = win.root ?: continue
                val pkg = root.packageName?.toString()?.let(::normalizePackage)
                return if (pkg != null && pkg in guarded) root else null
            }
        }
        return null
    }

    override fun onInterrupt() {
        stopPaymentWatcher()
        stopForegroundMonitor()
        stopAndFlushTimer()
        dismissOverlayOnMain(animate = false)
    }

    override fun onDestroy() {
        unregisterTimeTickIfNeeded()
        stopPaymentWatcher()
        if (receiverRegistered) {
            try {
                unregisterReceiver(systemReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        stopForegroundMonitor()
        stopAndFlushTimer()
        overlayWatchdogJob?.cancel()
        overlayWatchdogJob = null
        mainHandler.removeCallbacksAndMessages(null)
        val danglingHandle = activeOverlayHandle
        activeOverlayHandle = null
        isOverlayShowing = false
        if (danglingHandle != null) {
            danglingHandle.playExit(animate = false) {
                runCatching {
                    val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    wm?.removeViewImmediate(danglingHandle.rootView)
                }
            }
        }
        ShieldPaymentPauseTileService.requestTileRefresh(applicationContext)
        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun resolveDarkTheme(): Boolean {
        return when (cachedThemeMode) {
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
        // Refresh AFTER both dailyRecord and neural event writes commit so widgets never read stale data
        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
    }

    /**
     * #1 Top-Priority Neural Guard evaluator.
     * Always triggers the full Neural Guard popup without fail whenever urge risk crosses
     * threshold — even if open Vault time or a daily schedule is actively running, and
     * regardless of strict mode or interception cooldowns.
     * Uses [NonCancellable] so interrupting an active timer coroutine via [stopAndFlushTimer]
     * can never cancel the overlay launch or telemetry persistence.
     */
    private suspend fun checkAndTriggerNeuralGuard(
        dao: AccessDao,
        rule: MonitoredAppRuleEntity,
        normalizedPkg: String,
        detection: SurfaceDetection,
        todayKey: String,
        now: Long,
        vaultTimeRunning: Boolean,
        allowMergedVaultBorrow: Boolean = false,
        vaultBalance: Int = 0,
        dialLockdownActive: Boolean = false
    ): Boolean {
        val neuralSnap = AccessDatabase.getInstance(applicationContext).neuralDao().getModelSnapshot()
            ?: return false
        if (neuralSnap.maturityStage != NeuralMaturityStage.READY.name ||
            neuralSnap.autoGuardPausedByUser ||
            now < neuralOverrideUntilMs ||
            now < earnedBreakUntilMs
        ) {
            return false
        }

        val cachedRisk = neuralRiskCache[normalizedPkg]
        val risk = if (cachedRisk != null && (now - cachedRisk.second) < NEURAL_RISK_CACHE_TTL_MS) {
            cachedRisk.first
        } else {
            neuralRepo.predictCurrentRisk(normalizedPkg).also { fresh ->
                neuralRiskCache[normalizedPkg] = fresh to now
            }
        }

        if (!shouldNeuralGuardOverrideActiveVault(
                maturityStage = neuralSnap.maturityStage,
                autoGuardPausedByUser = neuralSnap.autoGuardPausedByUser,
                currentRisk = risk,
                effectiveThreshold = neuralSnap.effectiveThreshold,
                nowMs = now,
                overrideUntilMs = neuralOverrideUntilMs
            )
        ) {
            return false
        }

        // Before blocking during a high-urge window, check if the user earned an intentional break
        // after sustained focus. If so, allow it without counting as an urge and show a calm pop-up.
        val earnedBreak = neuralRepo.evaluateEarnedBreak(currentUrgeRisk = risk, nowMs = now)
        if (earnedBreak.allowed) {
            withContext(NonCancellable) {
                earnedBreakUntilMs = now + com.example.neural.EarnedBreakModel.EARNED_BREAK_GRACE_MS
                neuralRiskCache.remove(normalizedPkg)
                if (!isOverlayShowing) {
                    lastInterceptionMs = now
                    showEarnedBreakOverlayOnMain(
                        packageName = normalizedPkg,
                        platformName = rule.displayName,
                        detection = detection,
                        badgeText = earnedBreak.badgeText,
                        titleText = earnedBreak.title,
                        messageText = earnedBreak.message,
                        focusMinutes = earnedBreak.focusMinutes,
                        isDark = resolveDarkTheme()
                    )
                }
            }
            return true
        }

        withContext(NonCancellable) {
            val riskPct = (risk * 100f).toInt().coerceIn(0, 99)
            stopAndFlushTimer()
            if (!isOverlayShowing) {
                lastInterceptionMs = now
                recordBlockedAttempt(dao, rule, todayKey, now)
                val topAttr = neuralRepo.getFeatureAttributions(1).firstOrNull()?.featureName
                    ?: "learned pattern"
                if (allowMergedVaultBorrow) {
                    val stage1Msg = neuralRepo.composeVoiceMessage(
                        mode = VoiceMode.HIGH_URGE_NON_SCHEDULED,
                        appName = rule.displayName,
                        riskPercent = riskPct,
                        topDriver = topAttr
                    )
                    val stage2Msg = neuralRepo.composeVoiceMessage(
                        mode = VoiceMode.MINDFUL_OVERRIDE,
                        appName = rule.displayName,
                        riskPercent = riskPct,
                        topDriver = topAttr
                    )
                    showMergedImpulseAndNeuralOverlayOnMain(
                        packageName = normalizedPkg,
                        platformName = rule.displayName,
                        detection = detection,
                        riskPercent = riskPct,
                        topDriver = topAttr,
                        vaultBalance = vaultBalance,
                        dialLockdownActive = dialLockdownActive,
                        isDark = resolveDarkTheme(),
                        stage1Voice = stage1Msg,
                        stage2Voice = stage2Msg
                    )
                } else {
                    val guardMsg = neuralRepo.composeVoiceMessage(
                        mode = if (vaultTimeRunning) VoiceMode.HIGH_URGE_VAULT_ACTIVE else VoiceMode.HIGH_URGE_NON_SCHEDULED,
                        appName = rule.displayName,
                        riskPercent = riskPct,
                        topDriver = topAttr
                    )
                    showNeuralGuardOverlayOnMain(
                        packageName = normalizedPkg,
                        platformName = rule.displayName,
                        detection = detection,
                        riskPercent = riskPct,
                        topDriver = topAttr,
                        vaultTimeRunning = vaultTimeRunning,
                        isDark = resolveDarkTheme(),
                        voiceMsg = guardMsg
                    )
                }
            }
        }
        return true
    }

    private fun showImpulseBorrowOverlayOnMain(
        packageName: String,
        platformName: String,
        detection: SurfaceDetection,
        vaultBalance: Int,
        dialLockdownActive: Boolean,
        isDark: Boolean,
        voiceMsg: VoiceMessage? = null
    ) {
        mainHandler.post {
            if (isOverlayShowing) return@post
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            val handle = overlayRenderer.buildImpulseBorrowOverlay(
                platformPackageName = packageName,
                platformName = platformName,
                vaultBalance = vaultBalance,
                dialLockdownActive = dialLockdownActive,
                isDark = isDark,
                customBadge = if (!dialLockdownActive) voiceMsg?.badgeTag else null,
                customSubtitle = if (!dialLockdownActive) voiceMsg?.body else null,
                onStayFocused = {
                    AccessHapticEngine.lockEngaged()
                    AccessSoundEngine.playShieldSnap(locked = true)
                    voiceMsg?.let { msg ->
                        serviceScope.launch {
                            neuralRepo.recordVoiceFeedback(msg.mode, msg.tone, resisted = true)
                        }
                    }
                    dismissOverlayOnMain(animate = true) {
                        navigateBackFromShortFormWithVerify(packageName, detection)
                    }
                },
                onBorrowMinutes = { mins ->
                    voiceMsg?.let { msg ->
                        serviceScope.launch {
                            neuralRepo.recordVoiceFeedback(msg.mode, msg.tone, resisted = false)
                        }
                    }
                    dismissOverlayOnMain(animate = true)
                    serviceScope.launch {
                        val res = accessRepo.borrowImpulseMinutes(
                            targetPackage = packageName,
                            targetName = platformName,
                            grantedMinutes = mins
                        )
                        if (res.isSuccess) {
                            AccessHapticEngine.vaultDeposit()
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
                            mainHandler.post {
                                navigateBackFromShortFormWithVerify(packageName, detection)
                            }
                        }
                    }
                }
            )
            attachOverlayHandle(wm, handle)
        }
    }

    private fun showStrictDayBlockedOverlayOnMain(
        packageName: String,
        platformName: String,
        periodLabel: String,
        isDark: Boolean,
        voiceMsg: VoiceMessage? = null
    ) {
        mainHandler.post {
            if (isOverlayShowing) return@post
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            val handle = overlayRenderer.buildStrictDayOverlay(
                platformPackageName = packageName,
                platformName = platformName,
                periodLabel = periodLabel,
                isDark = isDark,
                customSubtitle = voiceMsg?.body,
                onReturnHome = {
                    AccessHapticEngine.lockEngaged()
                    AccessSoundEngine.playShieldSnap(locked = true)
                    voiceMsg?.let { msg ->
                        serviceScope.launch {
                            neuralRepo.recordVoiceFeedback(msg.mode, msg.tone, resisted = true)
                        }
                    }
                    dismissOverlayOnMain(animate = true) {
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    }
                }
            )
            attachOverlayHandle(wm, handle)
        }
    }

    private fun showEarnedBreakOverlayOnMain(
        packageName: String,
        platformName: String,
        detection: SurfaceDetection,
        badgeText: String,
        titleText: String,
        messageText: String,
        focusMinutes: Int,
        isDark: Boolean
    ) {
        mainHandler.post {
            if (isOverlayShowing) return@post
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            val handle = overlayRenderer.buildEarnedBreakOverlay(
                platformPackageName = packageName,
                platformName = platformName,
                badgeText = badgeText,
                titleText = titleText,
                messageText = messageText,
                focusMinutes = focusMinutes,
                isDark = isDark,
                onTakeBreak = {
                    AccessHapticEngine.tapLight()
                    dismissOverlayOnMain(animate = true)
                },
                onStayFocused = {
                    AccessHapticEngine.lockEngaged()
                    AccessSoundEngine.playShieldSnap(locked = true)
                    earnedBreakUntilMs = 0L
                    dismissOverlayOnMain(animate = true) {
                        navigateBackFromShortFormWithVerify(packageName, detection)
                    }
                }
            )
            attachOverlayHandle(wm, handle)
        }
    }

    private fun showNeuralGuardOverlayOnMain(
        packageName: String,
        platformName: String,
        detection: SurfaceDetection,
        riskPercent: Int,
        topDriver: String,
        vaultTimeRunning: Boolean = false,
        isDark: Boolean,
        voiceMsg: VoiceMessage? = null
    ) {
        mainHandler.post {
            if (isOverlayShowing) return@post
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            val handle = overlayRenderer.buildNeuralGuardOverlay(
                platformPackageName = packageName,
                platformName = platformName,
                riskPercent = riskPercent,
                topDriver = topDriver,
                vaultTimeRunning = vaultTimeRunning,
                isDark = isDark,
                customBadge = voiceMsg?.badgeTag,
                customSubtitle = voiceMsg?.body,
                onReturnToCalm = {
                    AccessHapticEngine.lockEngaged()
                    AccessSoundEngine.playShieldSnap(locked = true)
                    neuralRiskCache.remove(packageName)
                    dismissOverlayOnMain(animate = true) {
                        navigateBackFromShortFormWithVerify(packageName, detection)
                    }
                    serviceScope.launch {
                        voiceMsg?.let { neuralRepo.recordVoiceFeedback(it.mode, it.tone, resisted = true) }
                        neuralRepo.recordProtectionFeedback(
                            packageName = packageName,
                            displayName = platformName,
                            dismissedAsFalseAlarm = false,
                            strictModeActive = true
                        )
                    }
                },
                onDismissFalseAlarm = {
                    neuralRiskCache.remove(packageName)
                    neuralOverrideUntilMs = System.currentTimeMillis() + NEURAL_OVERRIDE_COOLDOWN_MS
                    dismissOverlayOnMain(animate = true) {
                        // Resume evaluation cleanly so any open Vault time continues without extra popups
                        if (currentForegroundSupportedPkg == packageName) {
                            evaluateCurrentWindow(packageName, forceImmediate = false)
                        }
                    }
                    serviceScope.launch {
                        voiceMsg?.let { neuralRepo.recordVoiceFeedback(it.mode, it.tone, resisted = false) }
                        neuralRepo.recordProtectionFeedback(
                            packageName = packageName,
                            displayName = platformName,
                            dismissedAsFalseAlarm = true,
                            strictModeActive = true
                        )
                    }
                }
            )
            attachOverlayHandle(wm, handle)
        }
    }

    private fun showMergedImpulseAndNeuralOverlayOnMain(
        packageName: String,
        platformName: String,
        detection: SurfaceDetection,
        riskPercent: Int,
        topDriver: String,
        vaultBalance: Int,
        dialLockdownActive: Boolean,
        isDark: Boolean,
        stage1Voice: VoiceMessage? = null,
        stage2Voice: VoiceMessage? = null
    ) {
        mainHandler.post {
            if (isOverlayShowing) return@post
            val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post

            var unlockedInPlace = false
            val handle = overlayRenderer.buildMergedImpulseAndNeuralOverlay(
                platformPackageName = packageName,
                platformName = platformName,
                riskPercent = riskPercent,
                topDriver = topDriver,
                vaultBalance = vaultBalance,
                dialLockdownActive = dialLockdownActive,
                isDark = isDark,
                customBadge = stage1Voice?.badgeTag,
                customSubtitle = stage1Voice?.body,
                customMindfulWarning = stage2Voice?.overrideHint,
                onGoBack = {
                    AccessHapticEngine.lockEngaged()
                    AccessSoundEngine.playShieldSnap(locked = true)
                    neuralRiskCache.remove(packageName)
                    dismissOverlayOnMain(animate = true) {
                        navigateBackFromShortFormWithVerify(packageName, detection)
                    }
                    if (!unlockedInPlace) {
                        serviceScope.launch {
                            stage1Voice?.let { neuralRepo.recordVoiceFeedback(it.mode, it.tone, resisted = true) }
                            neuralRepo.recordProtectionFeedback(
                                packageName = packageName,
                                displayName = platformName,
                                dismissedAsFalseAlarm = false,
                                strictModeActive = true
                            )
                        }
                    }
                },
                onUnlockNotAnUrge = {
                    unlockedInPlace = true
                    // Record false-alarm override quietly while staying in the same overlay
                    neuralRiskCache.remove(packageName)
                    neuralOverrideUntilMs = System.currentTimeMillis() + NEURAL_OVERRIDE_COOLDOWN_MS
                    serviceScope.launch {
                        stage1Voice?.let { neuralRepo.recordVoiceFeedback(it.mode, it.tone, resisted = false) }
                        neuralRepo.recordProtectionFeedback(
                            packageName = packageName,
                            displayName = platformName,
                            dismissedAsFalseAlarm = true,
                            strictModeActive = true
                        )
                    }
                },
                onBorrowMinutes = { mins ->
                    dismissOverlayOnMain(animate = true)
                    serviceScope.launch {
                        val res = accessRepo.borrowImpulseMinutes(
                            targetPackage = packageName,
                            targetName = platformName,
                            grantedMinutes = mins
                        )
                        if (res.isSuccess) {
                            AccessHapticEngine.vaultDeposit()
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
                            mainHandler.post {
                                navigateBackFromShortFormWithVerify(packageName, detection)
                            }
                        }
                    }
                }
            )
            attachOverlayHandle(wm, handle)
        }
    }

    private fun attachOverlayHandle(
        wm: WindowManager,
        handle: ShieldOverlayRenderer.ActiveOverlayHandle
    ) {
        val params = overlayRenderer.buildWindowLayoutParams()
        try {
            wm.addView(handle.rootView, params)
            activeOverlayHandle = handle
            isOverlayShowing = true
            AccessHapticEngine.lockEngaged()
            handle.playEntrance()
            startOverlayEscapeWatchdog()
        } catch (_: Exception) {
            // Fallback without blur flag in case a device ROM rejects FLAG_BLUR_BEHIND
            try {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                wm.addView(handle.rootView, params)
                activeOverlayHandle = handle
                isOverlayShowing = true
                AccessHapticEngine.lockEngaged()
                handle.playEntrance()
                startOverlayEscapeWatchdog()
            } catch (_: Exception) {
                activeOverlayHandle = null
                isOverlayShowing = false
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }
    }

    /**
     * Monitors while the intervention overlay is visible so pressing Home or switching away
     * dismisses it cleanly even when the launcher is outside packageNames.
     */
    private fun startOverlayEscapeWatchdog() {
        overlayWatchdogJob?.cancel()
        overlayWatchdogJob = serviceScope.launch {
            while (isActive && isOverlayShowing) {
                delay(900L)
                if (!isOverlayShowing) break
                val liveRoot = resolveAnySupportedRootNode()
                if (liveRoot == null) {
                    val activePkg = try {
                        rootInActiveWindow?.packageName?.toString()?.let(::normalizePackage)
                    } catch (_: Exception) {
                        null
                    }
                    if (activePkg != null && activePkg != applicationContext.packageName && activePkg !in activeGuardedPackages) {
                        currentForegroundSupportedPkg = null
                        stopForegroundMonitor()
                        stopAndFlushTimer()
                        dismissOverlayOnMain(animate = true)
                        break
                    }
                }
            }
        }
    }

    private fun dismissOverlayOnMain(
        animate: Boolean = true,
        onAfterRemoved: (() -> Unit)? = null
    ) {
        overlayWatchdogJob?.cancel()
        overlayWatchdogJob = null
        mainHandler.post {
            val handle = activeOverlayHandle
            if (handle == null) {
                isOverlayShowing = false
                onAfterRemoved?.invoke()
                return@post
            }
            activeOverlayHandle = null
            isOverlayShowing = false
            handle.playExit(animate = animate) {
                try {
                    val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    wm?.removeViewImmediate(handle.rootView)
                } catch (_: Exception) {
                    try {
                        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                        wm?.removeView(handle.rootView)
                    } catch (_: Exception) {
                    }
                }
                onAfterRemoved?.invoke()
            }
        }
    }

    /**
     * Exits Reels/Shorts reliably and verifies 420ms later that the user actually left the
     * short-form feed (handles cases where Back only closes a caption drawer or is ignored).
     */
    private fun navigateBackFromShortFormWithVerify(
        normalizedPkg: String,
        detection: SurfaceDetection
    ) {
        performSafeEscapeStep(normalizedPkg, detection, allowHomeFallback = false)

        mainHandler.postDelayed({
            if (isOverlayShowing) return@postDelayed
            val root = resolveTargetRootNode(normalizedPkg) ?: return@postDelayed
            val stillShortForm = try {
                detectShortFormSurface(normalizedPkg, root)
            } catch (_: Exception) {
                SurfaceDetection.NONE
            }
            if (stillShortForm != SurfaceDetection.NONE) {
                val escaped = performSafeEscapeStep(
                    normalizedPkg = normalizedPkg,
                    detection = stillShortForm,
                    allowHomeFallback = true
                )
                if (!escaped) {
                    // Re-evaluate immediately so the user can never bypass the shield
                    lastInterceptionMs = 0L
                    evaluateRootNode(normalizedPkg, root, forceImmediate = true)
                }
            }
        }, 420L)
    }

    private fun performSafeEscapeStep(
        normalizedPkg: String,
        detection: SurfaceDetection,
        allowHomeFallback: Boolean
    ): Boolean {
        val latestRoot = resolveTargetRootNode(normalizedPkg)
        // Always try clicking the safe Home/Feed tab first when present (even if detection was SHORT_FORM_PLAYER)
        if (latestRoot != null && tryNavigateToSafeHomeTab(normalizedPkg, latestRoot)) {
            return true
        }
        if (normalizedPkg == "com.zhiliaoapp.musically" && allowHomeFallback) {
            return performGlobalAction(GLOBAL_ACTION_HOME)
        }
        val backed = performGlobalAction(GLOBAL_ACTION_BACK)
        if (!backed && allowHomeFallback) {
            return performGlobalAction(GLOBAL_ACTION_HOME)
        }
        return backed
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
                    val liveRoot = resolveTargetRootNode(pkg)
                    val stillInShortForm = liveRoot != null &&
                        pkg in activeGuardedPackages &&
                        detectShortFormSurface(pkg, liveRoot) != SurfaceDetection.NONE
                    if (!stillInShortForm) {
                        stopAndFlushTimer()
                        break
                    }
                    val tickDao = AccessDatabase.getInstance(applicationContext).accessDao()
                    val tickNow = System.currentTimeMillis()
                    val tickTodayKey = AccessRepository.dateKeyForEpoch(tickNow)
                    val tickRule = tickDao.getAppRule(pkg)
                    if (tickRule != null && checkAndTriggerNeuralGuard(
                            dao = tickDao,
                            rule = tickRule,
                            normalizedPkg = pkg,
                            detection = SurfaceDetection.SHORT_FORM_PLAYER,
                            todayKey = tickTodayKey,
                            now = tickNow,
                            vaultTimeRunning = false
                        )
                    ) {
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
                            showStrictDayBlockedOverlayOnMain(pkg, ruleName, periodLabel, resolveDarkTheme())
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
                    val liveRoot = resolveTargetRootNode(pkg)
                    val stillInShortForm = liveRoot != null &&
                        pkg in activeGuardedPackages &&
                        detectShortFormSurface(pkg, liveRoot) != SurfaceDetection.NONE

                    if (!stillInShortForm) {
                        stopAndFlushTimer()
                        break
                    }

                    // TOP PRIORITY CHECK ON EVERY TICK: Even while open Vault time or scheduled
                    // time is actively running, Neural Guard interrupts & pops up without fail!
                    val tickDao = AccessDatabase.getInstance(applicationContext).accessDao()
                    val tickNow = System.currentTimeMillis()
                    val tickTodayKey = AccessRepository.dateKeyForEpoch(tickNow)
                    val tickRule = tickDao.getAppRule(pkg)
                    val tickSchedule = tickDao.getScheduleById(scheduleId)
                    val isVaultSession = tickSchedule?.source == ScheduleSource.TIME_VAULT.name
                    if (tickRule != null && checkAndTriggerNeuralGuard(
                            dao = tickDao,
                            rule = tickRule,
                            normalizedPkg = pkg,
                            detection = SurfaceDetection.SHORT_FORM_PLAYER,
                            todayKey = tickTodayKey,
                            now = tickNow,
                            vaultTimeRunning = isVaultSession
                        )
                    ) {
                        break
                    }

                    val deltaSec = consumeElapsedSeconds()
                    if (deltaSec > 0) {
                        val reachedCapOrExpired = persistShortFormSeconds(scheduleId, deltaSec)
                        if (reachedCapOrExpired) {
                            stopAndFlushTimer()
                            val checkNow = System.currentTimeMillis()
                            accessRepo.settleExpiredWindows(checkNow)
                            val dao = AccessDatabase.getInstance(applicationContext).accessDao()
                            val userState = dao.getUserStateSnapshot()
                            val rule = dao.getAppRule(pkg)
                            val dialLockdownActive = (userState?.focusLockdownUntilMs ?: 0L) > checkNow
                            val checkTodayKey = AccessRepository.dateKeyForEpoch(checkNow)
                            val nextOpenWindow = findActiveScheduledWindow(
                                schedules = dao.getSchedulesSnapshot(),
                                normalizedPkg = pkg,
                                nowMs = checkNow,
                                todayKey = checkTodayKey
                            )
                            if (nextOpenWindow != null &&
                                !dialLockdownActive &&
                                (nextOpenWindow.source == ScheduleSource.TIME_VAULT.name || rule?.strictLockdown != true)
                            ) {
                                if (nextOpenWindow.source == ScheduleSource.TIME_VAULT.name &&
                                    nextOpenWindow.status != ScheduleStatus.ACTIVE.name
                                ) {
                                    dao.upsertSchedule(nextOpenWindow.copy(status = ScheduleStatus.ACTIVE.name))
                                }
                                startOrContinueShortFormTimer(pkg, nextOpenWindow.id)
                                break
                            }

                            showImpulseBorrowOverlayOnMain(
                                packageName = pkg,
                                platformName = rule?.displayName ?: "Reels & Shorts",
                                detection = SurfaceDetection.SHORT_FORM_PLAYER,
                                vaultBalance = userState?.vaultBalanceMinutes ?: 0,
                                dialLockdownActive = dialLockdownActive,
                                isDark = resolveDarkTheme()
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
                    val finished = persistShortFormSeconds(scheduleToFlush, deltaSec)
                    if (finished) {
                        accessRepo.settleExpiredWindows()
                    }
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
        val prevStrictSec = existingDay?.strictDayUsedSeconds ?: 0
        dao.upsertDailyRecord(nextDay)
        val exhausted = nextStrictSec >= AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS
        if (exhausted || (nextStrictSec / 60) != (prevStrictSec / 60)) {
            WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
        }
        return exhausted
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
        val isVaultPass = sched.source == ScheduleSource.TIME_VAULT.name
        val clockExpired = when {
            isVaultPass -> {
                // Already-open Vault time stays usable until its seconds are used up (or 12:00 AM rollover).
                val schedDateKey = AccessRepository.dateKeyForEpoch(sched.startEpochMs)
                AccessRepository.isDayOverForMidnightSettlement(schedDateKey, todayKey)
            }
            sched.daysOfWeekMask != 0 -> nowMinuteOfDay >= sched.endMinuteOfDay || sched.lastSettledDateKey == todayKey
            else -> now >= sched.startEpochMs + sched.durationMinutes * 60_000L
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
        val prevShortSec = existingDay?.shortFormSecondsTracked ?: 0
        dao.upsertDailyRecord(nextDay)
        val shouldStop = budgetExhausted || clockExpired || dialLockdownActive
        if (shouldStop || (totalShortSec / 60) != (prevShortSec / 60)) {
            WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
        }
        return shouldStop
    }

    private fun findActiveScheduledWindow(
        schedules: List<ScrollScheduleEntity>,
        normalizedPkg: String,
        nowMs: Long,
        todayKey: String
    ): ScrollScheduleEntity? = AccessRepository.selectPrioritizedActiveWindow(
        schedules = schedules,
        normalizedPkg = normalizedPkg,
        nowMs = nowMs,
        todayKey = todayKey
    )

    private fun normalizePackage(pkg: String): String {
        return if (pkg == "com.ss.android.ugc.trill") "com.zhiliaoapp.musically" else pkg
    }

    // -------------------------------------------------------------------------
    // Strict Viewport-Verified Short-Form-Only Detection Engine
    // Guarantees zero false positives on Home Feed, Stories, DMs, Profiles,
    // Search, Settings, and Regular Long-Form YouTube Videos.
    // -------------------------------------------------------------------------

    private fun getViewportBounds(root: AccessibilityNodeInfo): Rect {
        val rect = Rect()
        root.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) {
            val dm = resources.displayMetrics
            rect.set(0, 0, dm.widthPixels.coerceAtLeast(1), dm.heightPixels.coerceAtLeast(1))
        }
        return rect
    }

    private fun isFullScreenInViewport(
        node: AccessibilityNodeInfo,
        viewport: Rect,
        minHeightFrac: Float = 0.55f,
        minWidthFrac: Float = 0.78f
    ): Boolean {
        if (!node.isVisibleToUser) return false
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.intersect(viewport)) return false
        val minH = viewport.height() * minHeightFrac
        val minW = viewport.width() * minWidthFrac
        return rect.height() >= minH && rect.width() >= minW
    }

    private fun isOnRightActionRail(node: AccessibilityNodeInfo, viewport: Rect): Boolean {
        if (!node.isVisibleToUser) return false
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.intersect(viewport)) return false
        return rect.width() > 0 &&
            rect.height() > 0 &&
            rect.left >= viewport.left + (viewport.width() * 0.62f) &&
            rect.top >= viewport.top + (viewport.height() * 0.25f) &&
            rect.bottom <= viewport.bottom - (viewport.height() * 0.04f)
    }

    private fun isInBottomNavBar(node: AccessibilityNodeInfo, viewport: Rect): Boolean {
        if (!node.isVisibleToUser) return false
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.intersect(viewport)) return false
        return rect.top >= viewport.top + (viewport.height() * 0.80f)
    }

    private fun hasFullScreenViewByIds(
        root: AccessibilityNodeInfo,
        viewport: Rect,
        fullIds: List<String>,
        minHeightFrac: Float = 0.55f,
        minWidthFrac: Float = 0.78f
    ): Boolean {
        for (id in fullIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            if (!nodes.isNullOrEmpty() && nodes.any { isFullScreenInViewport(it, viewport, minHeightFrac, minWidthFrac) }) {
                return true
            }
        }
        return false
    }

    private fun hasRightRailViewByIds(
        root: AccessibilityNodeInfo,
        viewport: Rect,
        fullIds: List<String>
    ): Boolean {
        for (id in fullIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            if (!nodes.isNullOrEmpty() && nodes.any { isOnRightActionRail(it, viewport) }) {
                return true
            }
        }
        return false
    }

    private fun detectShortFormSurface(pkg: String, root: AccessibilityNodeInfo): SurfaceDetection {
        val viewport = getViewportBounds(root)
        return when (pkg) {
            "com.instagram.android" -> detectInstagramReels(root, viewport)
            "com.google.android.youtube" -> detectYouTubeShorts(root, viewport)
            "com.facebook.katana" -> detectFacebookReels(root, viewport)
            "com.snapchat.android" -> detectSnapchatSpotlight(root, viewport)
            "com.zhiliaoapp.musically" -> detectTikTokFeed(root, viewport)
            "com.twitter.android" -> detectXImmersiveVideo(root, viewport)
            "com.reddit.frontpage" -> detectRedditVideoFeed(root, viewport)
            else -> SurfaceDetection.NONE
        }
    }

    /**
     * Strict Instagram Reels detector.
     * - Triggers ONLY when the Reels tab is selected OR a full-screen Reels viewer pager/right-rail is on-screen.
     * - Explicitly excludes Home Feed (including inline Reel preview cards), Stories (`reel_viewer_*`),
     *   Direct Messages / Inbox, Explore Grid, Profile, Search input, and Camera/Composer.
     */
    private fun detectInstagramReels(root: AccessibilityNodeInfo, viewport: Rect): SurfaceDetection {
        // 1. Definitive Reels bottom tab selected
        if (hasSelectedViewByIds(root, INSTAGRAM_REELS_TAB_IDS)) {
            return SurfaceDetection.SHORT_FORM_TAB
        }

        // 2. Check if user is on a confirmed safe bottom tab (Home / Search / Profile / DMs / Create)
        val safeTabSelected = hasSelectedViewByIds(root, INSTAGRAM_SAFE_TAB_IDS)

        // 3. Full-screen Reels pager check (covers Reels opened from Home, Explore, DMs, or Profile)
        val fullScreenPager = hasFullScreenViewByIds(
            root = root,
            viewport = viewport,
            fullIds = INSTAGRAM_REELS_FULLSCREEN_IDS,
            minHeightFrac = if (safeTabSelected) 0.65f else 0.55f,
            minWidthFrac = 0.82f
        )
        if (fullScreenPager) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }

        // If Home/Explore/Profile tab is selected and no full-screen Reels pager covers the viewport,
        // never trigger on inline feed Reel cards!
        if (safeTabSelected) return SurfaceDetection.NONE

        // 4. Single-pass inspection with explicit safe-surface exclusions (Stories, DMs, Camera, Search)
        var hasSelectedReelsBottomTab = false
        var hasSafeSurfaceExclusion = false
        var hasStrictFullScreenClipsPager = false
        var hasRightRailReelsControls = false
        var hasRemixThisReel = false
        var hasTopReelsTitle = false
        var hasCreateReel = false

        traverseAllNodes(root) { node ->
            if (!node.isVisibleToUser) return@traverseAllNodes false
            val id = node.viewIdResourceName?.lowercase(Locale.US) ?: ""
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US) ?: ""

            if (isInBottomNavBar(node, viewport)) {
                if (node.isSelected && (matchesTabLabel(desc, "reels") || matchesTabLabel(text, "reels"))) {
                    hasSelectedReelsBottomTab = true
                    return@traverseAllNodes true
                }
                if (node.isSelected && (
                        matchesTabLabel(desc, "home") || matchesTabLabel(text, "home") ||
                            matchesTabLabel(desc, "search") || matchesTabLabel(text, "search") ||
                            matchesTabLabel(desc, "explore") || matchesTabLabel(text, "explore") ||
                            matchesTabLabel(desc, "profile") || matchesTabLabel(text, "profile")
                        )
                ) {
                    hasSafeSurfaceExclusion = true
                }
            }

            if (id.isNotEmpty()) {
                if (INSTAGRAM_SAFE_SURFACE_ID_TOKENS.any { id.contains(it) }) {
                    hasSafeSurfaceExclusion = true
                }
                if (INSTAGRAM_REELS_FULLSCREEN_TOKENS.any { id.contains(it) } &&
                    isFullScreenInViewport(node, viewport, 0.55f, 0.82f)
                ) {
                    hasStrictFullScreenClipsPager = true
                    return@traverseAllNodes true
                }
                if (INSTAGRAM_REELS_RIGHT_RAIL_TOKENS.any { id.contains(it) } &&
                    isOnRightActionRail(node, viewport)
                ) {
                    hasRightRailReelsControls = true
                }
            }

            if (desc.contains("remix this reel")) hasRemixThisReel = true
            if (desc == "create a reel") hasCreateReel = true
            if (text == "reels" || desc == "reels") {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.top < viewport.top + viewport.height() * 0.16f && rect.height() > 0) {
                    hasTopReelsTitle = true
                }
            }
            false
        }

        if (hasSelectedReelsBottomTab) return SurfaceDetection.SHORT_FORM_TAB
        if (hasStrictFullScreenClipsPager) return SurfaceDetection.SHORT_FORM_PLAYER
        if (hasSafeSurfaceExclusion) return SurfaceDetection.NONE
        if (hasRightRailReelsControls) return SurfaceDetection.SHORT_FORM_PLAYER
        if (hasRemixThisReel || (hasCreateReel && hasTopReelsTitle)) return SurfaceDetection.SHORT_FORM_PLAYER
        return SurfaceDetection.NONE
    }

    /**
     * Strict YouTube Shorts detector.
     * - Triggers ONLY when the Shorts tab is selected OR a full-screen Shorts player / vertical Shorts action rail is visible.
     * - Explicitly excludes normal long-form YouTube videos (which also have Like/Dislike/Remix buttons!),
     *   Home feed Shorts shelves, Search results, Subscriptions, and Library/You.
     */
    private fun detectYouTubeShorts(root: AccessibilityNodeInfo, viewport: Rect): SurfaceDetection {
        // 1. Definitive full-screen Shorts player container covering viewport
        if (hasFullScreenViewByIds(root, viewport, YOUTUBE_SHORTS_FULLSCREEN_IDS, 0.55f, 0.78f)) {
            return SurfaceDetection.SHORT_FORM_PLAYER
        }

        // 2. Single-pass inspection: bottom tab + strict Shorts player/rail vs safe long-form player
        var hasSelectedShortsTab = false
        var hasSafeBottomTabSelected = false
        var hasRegularWatchPlayer = false
        var hasFullScreenShortsToken = false
        var hasShortsRightRailId = false
        var hasStrictShortsSemantic = false

        traverseAllNodes(root) { node ->
            if (!node.isVisibleToUser) return@traverseAllNodes false
            val id = node.viewIdResourceName?.lowercase(Locale.US) ?: ""
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US) ?: ""

            if (isInBottomNavBar(node, viewport) && node.isSelected) {
                if (matchesTabLabel(desc, "shorts") || matchesTabLabel(text, "shorts")) {
                    hasSelectedShortsTab = true
                    return@traverseAllNodes true
                }
                if (matchesTabLabel(desc, "home") || matchesTabLabel(text, "home") ||
                    matchesTabLabel(desc, "subscriptions") || matchesTabLabel(text, "subscriptions") ||
                    matchesTabLabel(desc, "you") || matchesTabLabel(text, "you") ||
                    matchesTabLabel(desc, "library") || matchesTabLabel(text, "library")
                ) {
                    hasSafeBottomTabSelected = true
                }
            }

            if (id.isNotEmpty()) {
                if (YOUTUBE_REGULAR_WATCH_TOKENS.any { id.contains(it) }) {
                    hasRegularWatchPlayer = true
                }
                if (YOUTUBE_SHORTS_FULLSCREEN_TOKENS.any { id.contains(it) } &&
                    isFullScreenInViewport(node, viewport, 0.55f, 0.78f)
                ) {
                    hasFullScreenShortsToken = true
                    return@traverseAllNodes true
                }
                if (YOUTUBE_SHORTS_RIGHT_RAIL_TOKENS.any { id.contains(it) } &&
                    isOnRightActionRail(node, viewport)
                ) {
                    hasShortsRightRailId = true
                }
            }

            // Strictly Shorts-only semantic phrases (never plain "remix" or "like this video")
            if (desc.contains("remix this short") ||
                ((desc.contains("like this short") || desc.contains("dislike this short")) && isOnRightActionRail(node, viewport))
            ) {
                hasStrictShortsSemantic = true
            }
            false
        }

        if (hasSelectedShortsTab) return SurfaceDetection.SHORT_FORM_TAB
        if (hasFullScreenShortsToken) return SurfaceDetection.SHORT_FORM_PLAYER
        if (hasSafeBottomTabSelected || hasRegularWatchPlayer) return SurfaceDetection.NONE
        if (hasShortsRightRailId || hasStrictShortsSemantic) return SurfaceDetection.SHORT_FORM_PLAYER
        return SurfaceDetection.NONE
    }

    private fun detectFacebookReels(root: AccessibilityNodeInfo, viewport: Rect): SurfaceDetection {
        var selectedReelsTab = false
        var fullScreenPlayer = false
        traverseAllNodes(root) { node ->
            if (!node.isVisibleToUser) return@traverseAllNodes false
            val id = node.viewIdResourceName?.lowercase(Locale.US) ?: ""
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US) ?: ""

            if (node.isSelected && (matchesTabLabel(desc, "reels") || matchesTabLabel(text, "reels"))) {
                selectedReelsTab = true
                return@traverseAllNodes true
            }
            if (id.isNotEmpty() && FACEBOOK_REELS_FULLSCREEN_TOKENS.any { id.contains(it) } &&
                isFullScreenInViewport(node, viewport, 0.55f, 0.80f)
            ) {
                fullScreenPlayer = true
                return@traverseAllNodes true
            }
            false
        }
        return when {
            selectedReelsTab -> SurfaceDetection.SHORT_FORM_TAB
            fullScreenPlayer -> SurfaceDetection.SHORT_FORM_PLAYER
            else -> SurfaceDetection.NONE
        }
    }

    private fun detectSnapchatSpotlight(root: AccessibilityNodeInfo, viewport: Rect): SurfaceDetection {
        var selectedTab = false
        var playerFound = false
        traverseAllNodes(root) { node ->
            if (!node.isVisibleToUser) return@traverseAllNodes false
            val id = node.viewIdResourceName?.lowercase(Locale.US) ?: ""
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US) ?: ""

            if (isInBottomNavBar(node, viewport) && node.isSelected &&
                (matchesTabLabel(desc, "spotlight") || matchesTabLabel(text, "spotlight"))
            ) {
                selectedTab = true
                return@traverseAllNodes true
            }
            if (id.isNotEmpty() && SNAPCHAT_SPOTLIGHT_TOKENS.any { id.contains(it) } &&
                isFullScreenInViewport(node, viewport, 0.55f, 0.80f)
            ) {
                playerFound = true
                return@traverseAllNodes true
            }
            false
        }
        return when {
            selectedTab -> SurfaceDetection.SHORT_FORM_TAB
            playerFound -> SurfaceDetection.SHORT_FORM_PLAYER
            else -> SurfaceDetection.NONE
        }
    }

    private fun detectTikTokFeed(root: AccessibilityNodeInfo, viewport: Rect): SurfaceDetection {
        var safeTabSelected = false
        var feedTabSelected = false
        var fullScreenPager = false
        traverseAllNodes(root) { node ->
            if (!node.isVisibleToUser) return@traverseAllNodes false
            val id = node.viewIdResourceName?.lowercase(Locale.US) ?: ""
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US) ?: ""
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US) ?: ""

            if (isInBottomNavBar(node, viewport) && node.isSelected) {
                if (matchesTabLabel(desc, "inbox") || matchesTabLabel(text, "inbox") ||
                    matchesTabLabel(desc, "profile") || matchesTabLabel(text, "profile") ||
                    matchesTabLabel(desc, "shop") || matchesTabLabel(text, "shop")
                ) {
                    safeTabSelected = true
                }
                if (matchesTabLabel(desc, "home") || matchesTabLabel(text, "home") ||
                    matchesTabLabel(desc, "friends") || matchesTabLabel(text, "friends")
                ) {
                    feedTabSelected = true
                }
            }
            if (node.isSelected && (matchesTabLabel(desc, "for you") || matchesTabLabel(text, "for you") ||
                    matchesTabLabel(desc, "following") || matchesTabLabel(text, "following"))
            ) {
                feedTabSelected = true
            }
            if (id.isNotEmpty() && TIKTOK_FULLSCREEN_TOKENS.any { id.contains(it) } &&
                isFullScreenInViewport(node, viewport, 0.60f, 0.82f)
            ) {
                fullScreenPager = true
            }
            false
        }
        if (safeTabSelected && !fullScreenPager) return SurfaceDetection.NONE
        return if (feedTabSelected || fullScreenPager) SurfaceDetection.SHORT_FORM_PLAYER else SurfaceDetection.NONE
    }

    private fun detectXImmersiveVideo(root: AccessibilityNodeInfo, viewport: Rect): SurfaceDetection {
        val found = traverseAllNodes(root) { node ->
            if (!node.isVisibleToUser) return@traverseAllNodes false
            val id = node.viewIdResourceName?.lowercase(Locale.US) ?: return@traverseAllNodes false
            X_VIDEO_TOKENS.any { id.contains(it) } && isFullScreenInViewport(node, viewport, 0.60f, 0.82f)
        }
        return if (found) SurfaceDetection.SHORT_FORM_PLAYER else SurfaceDetection.NONE
    }

    private fun detectRedditVideoFeed(root: AccessibilityNodeInfo, viewport: Rect): SurfaceDetection {
        val found = traverseAllNodes(root) { node ->
            if (!node.isVisibleToUser) return@traverseAllNodes false
            val id = node.viewIdResourceName?.lowercase(Locale.US) ?: return@traverseAllNodes false
            REDDIT_VIDEO_TOKENS.any { id.contains(it) } && isFullScreenInViewport(node, viewport, 0.60f, 0.82f)
        }
        return if (found) SurfaceDetection.SHORT_FORM_PLAYER else SurfaceDetection.NONE
    }

    /**
     * Resilient tab label matcher that handles Android/Meta/YouTube accessibility suffixes like
     * "Reels", "Reels, tab 4 of 5", "Reels tab", "Shorts, selected", etc.
     */
    private fun matchesTabLabel(raw: String, keyword: String): Boolean {
        if (raw.isEmpty()) return false
        return raw == keyword ||
            raw.startsWith("$keyword,") ||
            raw.startsWith("$keyword ") ||
            raw.endsWith(" $keyword")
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
        val tabNode = findClickableNodeByTabLabels(root, safeLabels)
        return tabNode?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun hasSelectedViewByIds(root: AccessibilityNodeInfo, fullIds: List<String>): Boolean {
        for (id in fullIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            if (!nodes.isNullOrEmpty() && nodes.any { it.isVisibleToUser && it.isSelected }) return true
        }
        return false
    }

    private fun findClickableNodeByTabLabels(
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
            val labelMatched = labels.any { kw -> matchesTabLabel(desc, kw) || matchesTabLabel(text, kw) }
            if (node.isVisibleToUser && !node.isSelected && labelMatched) {
                var clickable: AccessibilityNodeInfo? = node
                while (clickable != null && !clickable.isClickable) {
                    clickable = clickable.parent
                }
                if (clickable != null && clickable.isClickable) return clickable
            }
            if (depth < MAX_TRAVERSAL_DEPTH) {
                val count = node.childCount.coerceAtMost(MAX_CHILDREN_PER_NODE)
                for (i in 0 until count) {
                    node.getChild(i)?.let { queue.add(it to depth + 1) }
                }
            }
        }
        return null
    }

    /**
     * Breadth-first single-pass node tree traversal.
     * Returns true early if [visitor] returns true.
     */
    private fun traverseAllNodes(
        root: AccessibilityNodeInfo,
        visitor: (AccessibilityNodeInfo) -> Boolean
    ): Boolean {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_TRAVERSAL_NODES) {
            val (node, depth) = queue.removeFirst()
            visited++
            if (visitor(node)) return true
            if (depth < MAX_TRAVERSAL_DEPTH) {
                val count = node.childCount.coerceAtMost(MAX_CHILDREN_PER_NODE)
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

    private fun sendPreSpikeNotification(title: String, message: String) {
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
            104,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(PRESPIKE_NOTIFICATION_ID, notification) }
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
        runCatching { manager.notify(NEURAL_NOTIFICATION_ID, notification) }
    }

    private fun sendCalmInterventionNotification(platformName: String, voiceMsg: VoiceMessage? = null) {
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
            .setContentTitle(voiceMsg?.headline ?: "$platformName paused by Access")
            .setContentText(voiceMsg?.body ?: "Outside your scroll window — borrow at 2× Vault interest or stay focused.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun registerTimeTickIfNeeded() {
        if (timeTickRegistered) return
        try {
            ContextCompat.registerReceiver(
                this,
                timeTickReceiver,
                IntentFilter(Intent.ACTION_TIME_TICK),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            timeTickRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterTimeTickIfNeeded() {
        if (!timeTickRegistered) return
        try {
            unregisterReceiver(timeTickReceiver)
        } catch (_: Exception) {
        }
        timeTickRegistered = false
    }

    private fun startPaymentWatcherIfEligible() {
        if (!autoPauseForPaymentsEnabled || paymentPauseTriggered.get()) return
        if (!UsageStatsTracker.hasUsageStatsPermission(applicationContext)) return
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (power != null && !power.isInteractive) return
        if (paymentWatcherJob?.isActive == true) return

        val watcherStartMs = System.currentTimeMillis()
        lastPaymentPollMs = watcherStartMs
        paymentWatcherJob = serviceScope.launch {
            val usageManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return@launch
            val reusableEvent = UsageEvents.Event()
            while (isActive && autoPauseForPaymentsEnabled && !paymentPauseTriggered.get()) {
                delay(PAYMENT_POLL_INTERVAL_MS)
                val now = System.currentTimeMillis()
                val windowStart = (lastPaymentPollMs - 150L).coerceAtLeast(watcherStartMs)
                lastPaymentPollMs = now

                val events = try {
                    usageManager.queryEvents(windowStart, now)
                } catch (_: Exception) {
                    null
                } ?: continue

                while (events.hasNextEvent()) {
                    events.getNextEvent(reusableEvent)
                    val isResumed = reusableEvent.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                        @Suppress("DEPRECATION") (reusableEvent.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
                    if (!isResumed || reusableEvent.timeStamp <= watcherStartMs) continue
                    val pkg = reusableEvent.packageName ?: continue
                    if (PaymentAppDetector.isPaymentOrBankApp(pkg)) {
                        val label = PaymentAppDetector.friendlyNameFor(pkg)
                        mainHandler.post { triggerPaymentPause(reasonAppLabel = label) }
                        return@launch
                    }
                }
            }
        }
    }

    private fun stopPaymentWatcher() {
        paymentWatcherJob?.cancel()
        paymentWatcherJob = null
    }

    private fun triggerPaymentPause(reasonAppLabel: String?) {
        if (!paymentPauseTriggered.compareAndSet(false, true)) return
        currentForegroundSupportedPkg = null
        stopPaymentWatcher()
        stopForegroundMonitor()
        stopAndFlushTimer()
        dismissOverlayOnMain(animate = false)
        sendPaymentPausedResumeNotification(reasonAppLabel)
        disableSelf()
        ShieldPaymentPauseTileService.requestTileRefresh(applicationContext)
        WidgetSyncCoordinator.refreshAllWidgets(applicationContext)
    }

    private fun sendPaymentPausedResumeNotification(reasonAppLabel: String? = null) {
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
        val title = if (!reasonAppLabel.isNullOrBlank()) {
            "Paused for $reasonAppLabel"
        } else {
            "Scroll Shield Paused for Payment"
        }
        val body = if (!reasonAppLabel.isNullOrBlank()) {
            "Scroll Shield turned off automatically. Tap here to re-enable Access after paying."
        } else {
            "Your payment app can run freely. Tap here to re-enable Access when done."
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_tile)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(PAYMENT_PAUSED_NOTIFICATION_ID, notification) }
    }

    private fun cancelPaymentPausedNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.cancel(PAYMENT_PAUSED_NOTIFICATION_ID) }
    }

    companion object {
        const val ACTION_PAYMENT_PAUSE = "com.example.action.PAYMENT_PAUSE_SHIELD"
        const val ACTION_SYNC_APP_SCOPE = "com.example.action.SYNC_SHIELD_APP_SCOPE"

        // Sentinel package used when 0 apps are selected so Android does NOT treat empty array as ALL apps.
        private const val NO_GUARDED_APPS_SENTINEL = "com.aistudio.access.no_guarded_apps"

        private const val CHANNEL_ID = "access_scroll_shield"
        private const val NOTIFICATION_ID = 4091
        private const val NEURAL_NOTIFICATION_ID = 4092
        private const val PAYMENT_PAUSED_NOTIFICATION_ID = 4093
        private const val PRESPIKE_NOTIFICATION_ID = 4094
        private const val INTERCEPTION_COOLDOWN_MS = 350L
        private const val CONTENT_EVENT_THROTTLE_MS = 150L
        private const val SETTLING_CHECK_DELAY_MS = 220L
        private const val FOREGROUND_POLL_INTERVAL_MS = 450L
        private const val PAYMENT_POLL_INTERVAL_MS = 350L
        private const val MAINTENANCE_INTERVAL_MS = 60_000L
        private const val NEURAL_RISK_CACHE_TTL_MS = 2L * 60_000L
        private const val NEURAL_ADVISORY_COOLDOWN_MS = 15L * 60_000L
        private const val NEURAL_OVERRIDE_COOLDOWN_MS = 15L * 60_000L
        private const val CLEAN_CHECK_INTERVAL_MS = 10L * 60_000L
        private const val TIMER_FLUSH_INTERVAL_MS = 3_000L
        private const val STRICT_TIMER_FLUSH_INTERVAL_MS = 5_000L
        private const val MAX_TRAVERSAL_DEPTH = 36
        private const val MAX_TRAVERSAL_NODES = 900
        private const val MAX_CHILDREN_PER_NODE = 48

        fun requestPaymentPause(context: Context) {
            val intent = Intent(ACTION_PAYMENT_PAUSE).setPackage(context.packageName)
            context.sendBroadcast(intent)
        }

        fun requestScopeSync(context: Context) {
            val intent = Intent(ACTION_SYNC_APP_SCOPE).setPackage(context.packageName)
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

        // Instagram strict Reels vs safe surfaces
        private val INSTAGRAM_REELS_TAB_IDS = listOf(
            "com.instagram.android:id/clips_tab"
        )

        private val INSTAGRAM_SAFE_TAB_IDS = listOf(
            "com.instagram.android:id/feed_tab",
            "com.instagram.android:id/search_tab",
            "com.instagram.android:id/profile_tab",
            "com.instagram.android:id/creation_tab",
            "com.instagram.android:id/direct_tab"
        )

        private val INSTAGRAM_REELS_FULLSCREEN_IDS = listOf(
            "com.instagram.android:id/clips_viewer_view_pager",
            "com.instagram.android:id/clips_viewer_video_layout",
            "com.instagram.android:id/clips_viewer_fragment",
            "com.instagram.android:id/clips_swipe_refresh_container"
        )

        private val INSTAGRAM_REELS_FULLSCREEN_TOKENS = listOf(
            "clips_viewer_view_pager",
            "clips_viewer_video_layout",
            "clips_viewer_fragment",
            "clips_swipe_refresh_container"
        )

        private val INSTAGRAM_REELS_RIGHT_RAIL_TOKENS = listOf(
            "clips_ufi_component",
            "clips_right_action_column",
            "clips_scrubber"
        )

        private val INSTAGRAM_SAFE_SURFACE_ID_TOKENS = listOf(
            "reel_viewer_root",
            "reel_viewer_image_view",
            "reel_viewer_progress_bar",
            "story_viewer",
            "direct_inbox",
            "direct_thread",
            "message_list",
            "row_thread_composer",
            "direct_visual_message",
            "action_bar_search_edit_text",
            "search_edit_text",
            "camera_preview"
        )

        // YouTube strict Shorts vs regular watch/feed surfaces
        private val YOUTUBE_SHORTS_FULLSCREEN_IDS = listOf(
            "com.google.android.youtube:id/reel_recycler",
            "com.google.android.youtube:id/reel_watch_fragment_root",
            "com.google.android.youtube:id/reel_watch_player",
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/shorts_player_view"
        )

        private val YOUTUBE_SHORTS_FULLSCREEN_TOKENS = listOf(
            "reel_recycler",
            "reel_watch_fragment_root",
            "reel_watch_player",
            "reel_player_page_container",
            "shorts_player_view"
        )

        private val YOUTUBE_SHORTS_RIGHT_RAIL_TOKENS = listOf(
            "reel_dyn_like",
            "reel_dyn_remix",
            "reel_pivot_button",
            "shorts_pivot_button"
        )

        private val YOUTUBE_REGULAR_WATCH_TOKENS = listOf(
            "watch_player",
            "next_gen_watch_layout",
            "player_view"
        )

        private val FACEBOOK_REELS_FULLSCREEN_TOKENS = listOf(
            "fb_shorts_viewer",
            "fb_shorts_unified_player",
            "reels_viewer",
            "short_form_video_viewer"
        )

        private val SNAPCHAT_SPOTLIGHT_TOKENS = listOf(
            "spotlight_view_pager",
            "spotlight_player",
            "spotlight_opera"
        )

        private val TIKTOK_FULLSCREEN_TOKENS = listOf(
            "vertical_view_pager",
            "feed_view_pager"
        )

        private val X_VIDEO_TOKENS = listOf(
            "immersive_video",
            "explore_video_pager"
        )

        private val REDDIT_VIDEO_TOKENS = listOf(
            "watch_feed",
            "video_feed_pager",
            "immersive_video"
        )

        /**
         * Pure #1 top-priority Neural Guard gate.
         * Returns true whenever Neural Guard is armed and current urge risk meets or exceeds
         * the effective threshold — unconditionally overriding active Vault time, Daily schedules,
         * and non-strict posture.
         */
        internal fun shouldNeuralGuardOverrideActiveVault(
            maturityStage: String?,
            autoGuardPausedByUser: Boolean,
            currentRisk: Float,
            effectiveThreshold: Float,
            nowMs: Long,
            overrideUntilMs: Long
        ): Boolean {
            if (maturityStage != NeuralMaturityStage.READY.name) return false
            if (autoGuardPausedByUser) return false
            if (nowMs < overrideUntilMs) return false
            return currentRisk >= effectiveThreshold
        }
    }
}
