package com.example.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AccessAchievement
import com.example.data.local.AccessPrefsSnapshot
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.data.local.PlatformCategory
import com.example.data.local.ScheduleSource
import com.example.data.local.ScheduleStatus
import com.example.data.local.ScrollScheduleEntity
import com.example.data.local.StrictPeriodEntity
import com.example.data.local.StrictPeriodPreset
import com.example.data.local.TimeVaultEntryEntity
import com.example.data.local.UserWellbeingStateEntity
import com.example.data.local.VaultLotEntity
import com.example.domain.AccessRepository
import com.example.domain.NeuralRepository
import com.example.domain.ScheduleCreationResult
import com.example.neural.CurrentHourSnapshot
import com.example.neural.EmergingSurgeItem
import com.example.neural.HourlyCurvePoint
import com.example.neural.LiveDeviceContext
import com.example.neural.NeuralUiState
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.service.CalendarScheduleBridge
import com.example.service.ScrollShieldAccessibilityService
import com.example.service.UsageStatsTracker
import com.example.ui.theme.AccessThemeMode
import com.example.widget.AccessWidgetKind
import com.example.widget.WidgetSyncCoordinator
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil

enum class AccessDestination(val route: String, val label: String) {
    TODAY("today", "Today"),
    SHIELD("shield", "Shield"),
    NEURAL("neural", "Neural"),
    VAULT("vault", "Vault"),
    INSIGHTS("insights", "Insights")
}

data class DayStripItem(
    val dateKey: String,
    val dayShort: String,
    val dayNumber: String,
    val offsetFromToday: Int
)

data class AchievementUiItem(
    val achievement: AccessAchievement,
    val progress: Float,
    val progressLabel: String,
    val isUnlocked: Boolean,
    val isClaimed: Boolean
)

sealed class SyncStatus {
    data object Idle : SyncStatus()
    data object Syncing : SyncStatus()
    data class Synced(val timestampMs: Long) : SyncStatus()
    data class Error(val message: String) : SyncStatus()
}

data class AccessUiState(
    val selectedDateKey: String = AccessRepository.dateKeyForOffset(0),
    val dateStrip: List<DayStripItem> = emptyList(),
    val selectedCategory: PlatformCategory = PlatformCategory.SHORT_FORM,
    val userState: UserWellbeingStateEntity = UserWellbeingStateEntity(),
    val appRules: List<MonitoredAppRuleEntity> = emptyList(),
    val schedules: List<ScrollScheduleEntity> = emptyList(),
    val dailyRecords: List<DailyWellbeingEntity> = emptyList(),
    val vaultEntries: List<TimeVaultEntryEntity> = emptyList(),
    val vaultLots: List<VaultLotEntity> = emptyList(),
    val strictPeriods: List<StrictPeriodEntity> = emptyList(),
    val prefs: AccessPrefsSnapshot = AccessPrefsSnapshot(),
    val accessibilityEnabled: Boolean = false,
    val usageAccessEnabled: Boolean = false,
    val calendarPermissionGranted: Boolean = false,
    val nowClockMs: Long = System.currentTimeMillis(),
    val cloudUserEmail: String? = null,
    val cloudUserName: String? = null,
    val cloudUid: String? = null,
    val syncStatus: SyncStatus = SyncStatus.Idle,
    val feedbackMessage: String? = null,
    val neuralState: NeuralUiState = NeuralUiState()
) {
    val todayScheduledAllowanceMinutes: Int
        get() = AccessRepository.computeScheduledMinutesForDate(
            schedules = schedules,
            strictPeriods = strictPeriods,
            dateKey = AccessRepository.dateKeyForOffset(0)
        )

    val selectedDateScheduledAllowanceMinutes: Int
        get() = AccessRepository.computeScheduledMinutesForDate(
            schedules = schedules,
            strictPeriods = strictPeriods,
            dateKey = selectedDateKey
        )

    val todayVaultBonusMinutes: Int
        get() = AccessRepository.computeVaultBonusMinutesForDate(
            schedules = schedules,
            dateKey = AccessRepository.dateKeyForOffset(0)
        )

    val activeDayRecord: DailyWellbeingEntity
        get() = dailyRecords.firstOrNull { it.dateKey == selectedDateKey }
            ?: DailyWellbeingEntity(
                dateKey = selectedDateKey,
                dailyLimitMinutes = selectedDateScheduledAllowanceMinutes,
                scrolledMinutes = 0,
                reclaimedMinutes = 0,
                shortFormBlocked = 0,
                feedsBlocked = 0,
                urgeSpikes = 0,
                recoveryScore = 100,
                settled = false,
                shortFormSecondsTracked = 0,
                strictDayUsedSeconds = 0,
                strictRewardCredited = false
            )

    val todayRecord: DailyWellbeingEntity
        get() {
            val todayKey = AccessRepository.dateKeyForOffset(0)
            return dailyRecords.firstOrNull { it.dateKey == todayKey }
                ?: DailyWellbeingEntity(
                    dateKey = todayKey,
                    dailyLimitMinutes = todayScheduledAllowanceMinutes,
                    scrolledMinutes = 0,
                    reclaimedMinutes = 0,
                    shortFormBlocked = 0,
                    feedsBlocked = 0,
                    urgeSpikes = 0,
                    recoveryScore = 100,
                    settled = false,
                    shortFormSecondsTracked = 0,
                    strictDayUsedSeconds = 0,
                    strictRewardCredited = false
                )
        }

    val todayShortFormSeconds: Int
        get() = todayRecord.shortFormSecondsTracked

    val scrolledTodaySeconds: Int
        get() = maxOf(
            todayRecord.shortFormSecondsTracked,
            todayRecord.strictDayUsedSeconds,
            todayRecord.scrolledMinutes * 60
        )

    val activeStrictPeriodToday: StrictPeriodEntity?
        get() {
            val todayKey = AccessRepository.dateKeyForOffset(0)
            return strictPeriods.firstOrNull { todayKey in it.startDateKey..it.endDateKey }
        }

    val isStrictDayToday: Boolean
        get() = activeStrictPeriodToday != null

    val strictDayRemainingSeconds: Int
        get() = (AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS - todayRecord.strictDayUsedSeconds)
            .coerceIn(0, AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS)

    val expiringSavedVaultMinutes: Int
        get() = vaultLots
            .filter { !it.isReward && it.expiresAtMs != null && it.expiresAtMs > nowClockMs && it.remainingMinutes > 0 }
            .sumOf { it.remainingMinutes }

    val permanentRewardVaultMinutes: Int
        get() = vaultLots
            .filter { it.isReward && it.remainingMinutes > 0 }
            .sumOf { it.remainingMinutes }

    val nextExpiringLot: VaultLotEntity?
        get() = vaultLots
            .filter { !it.isReward && it.expiresAtMs != null && it.expiresAtMs > nowClockMs && it.remainingMinutes > 0 }
            .minByOrNull { it.expiresAtMs ?: Long.MAX_VALUE }

    val nextExpiryHoursLeft: Int
        get() {
            val exp = nextExpiringLot?.expiresAtMs ?: return 0
            val diffMs = (exp - nowClockMs).coerceAtLeast(0L)
            return ceil(diffMs / 3_600_000.0).toInt()
        }

    val focusLockdownRemainingSeconds: Long
        get() {
            val diff = userState.focusLockdownUntilMs - nowClockMs
            return if (diff > 0L) (diff + 999L) / 1000L else 0L
        }

    val isFocusLockdownActive: Boolean
        get() = focusLockdownRemainingSeconds > 0L

    val activeWindowNow: ScrollScheduleEntity?
        get() {
            if (isFocusLockdownActive || isStrictDayToday) return null
            val todayKey = AccessRepository.dateKeyForEpoch(nowClockMs)
            return AccessRepository.selectPrioritizedActiveWindow(
                schedules = schedules,
                normalizedPkg = null,
                nowMs = nowClockMs,
                todayKey = todayKey
            )
        }

    val todayBankedFromSchedulesMinutes: Int
        get() {
            val todayKey = AccessRepository.dateKeyForOffset(0)
            return schedules
                .filter {
                    it.source == ScheduleSource.DAILY_ALLOWANCE.name &&
                        it.lastSettledDateKey == todayKey
                }
                .sumOf { it.bankedMinutes }
        }

    val todayPendingScheduleBankableMinutes: Int
        get() {
            if (isStrictDayToday) return 0
            val todayKey = AccessRepository.dateKeyForOffset(0)
            val nowCal = Calendar.getInstance().apply { timeInMillis = nowClockMs }
            val nowMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
            val usedTodayMins = maxOf(
                todayRecord.scrolledMinutes,
                ceil(todayRecord.shortFormSecondsTracked / 60.0).toInt()
            )
            val dailyCapRemaining = (
                todayScheduledAllowanceMinutes - usedTodayMins - todayBankedFromSchedulesMinutes
                ).coerceAtLeast(0)
            if (dailyCapRemaining <= 0) return 0

            val eligibleRaw = schedules
                .filter { sched ->
                    if (sched.source != ScheduleSource.DAILY_ALLOWANCE.name) return@filter false
                    if (!AccessRepository.isScheduleApplicableToDate(sched, todayKey)) return@filter false
                    if (sched.daysOfWeekMask != 0) {
                        sched.lastSettledDateKey != todayKey && nowMin >= sched.startMinuteOfDay
                    } else {
                        sched.status != ScheduleStatus.COMPLETED.name &&
                            sched.status != ScheduleStatus.ENDED_EARLY.name &&
                            nowClockMs >= sched.startEpochMs
                    }
                }
                .sumOf { sched ->
                    val effectiveBudget = AccessRepository.effectiveBankableMinutesForScheduleOnDate(sched, todayKey)
                    val usedSec = if (sched.daysOfWeekMask != 0 && sched.lastActiveDateKey != todayKey) {
                        0
                    } else {
                        sched.usedShortFormSeconds
                    }
                    val usedMins = ceil(usedSec / 60.0).toInt().coerceIn(0, effectiveBudget)
                    (effectiveBudget - usedMins).coerceAtLeast(0)
                }
            return minOf(eligibleRaw, dailyCapRemaining)
        }

    val remainingDailyAllowanceMinutes: Int
        get() {
            val totalAllowance = todayScheduledAllowanceMinutes + todayVaultBonusMinutes
            if (totalAllowance <= 0) return 0
            val usedShortMins = maxOf(
                todayRecord.scrolledMinutes,
                ceil(todayRecord.shortFormSecondsTracked / 60.0).toInt()
            )
            return (totalAllowance - usedShortMins).coerceAtLeast(0)
        }

    val claimedAchievementIds: Set<String>
        get() = userState.claimedAchievementsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    val achievements: List<AchievementUiItem>
        get() {
            val totalBlocked = appRules.sumOf { it.blockedCount }
            val totalSavedMins = maxOf(
                userState.vaultBalanceMinutes,
                vaultEntries.filter { it.deltaMinutes > 0 }.sumOf { it.deltaMinutes }
            )
            val claimed = claimedAchievementIds
            return AccessAchievement.entries.map { ach ->
                val unlocked = AccessRepository.isAchievementUnlocked(
                    achievement = ach,
                    state = userState,
                    rules = appRules,
                    schedules = schedules,
                    vaultEntries = vaultEntries
                )
                val (prog, label) = when (ach) {
                    AccessAchievement.FIRST_GUARD -> {
                        val guarded = appRules.count { it.shieldEnabled }
                        (if (guarded > 0) 1f else 0f) to "$guarded platform(s) guarded"
                    }
                    AccessAchievement.CALENDAR_ARCHITECT -> {
                        val cnt = schedules.size
                        (if (cnt > 0) 1f else 0f) to "$cnt / 1 schedule"
                    }
                    AccessAchievement.URGE_BREAKER -> {
                        (totalBlocked / 5f).coerceIn(0f, 1f) to "${totalBlocked.coerceAtMost(5)} / 5 blocks"
                    }
                    AccessAchievement.DEEP_STILLNESS -> {
                        val done = if (userState.completedFocusSessions >= 1 || userState.focusLockdownUntilMs > 0L) 1 else 0
                        done.toFloat() to "$done / 1 dial lockdown"
                    }
                    AccessAchievement.VAULT_KEEPER -> {
                        (totalSavedMins / 60f).coerceIn(0f, 1f) to "${totalSavedMins.coerceAtMost(60)}m / 60m saved"
                    }
                    AccessAchievement.THREE_DAY_RHYTHM -> {
                        (userState.longestStreak / 3f).coerceIn(0f, 1f) to "${userState.longestStreak.coerceAtMost(3)} / 3 days"
                    }
                    AccessAchievement.WEEK_OF_CALM -> {
                        (userState.longestStreak / 7f).coerceIn(0f, 1f) to "${userState.longestStreak.coerceAtMost(7)} / 7 days"
                    }
                    AccessAchievement.OBSIDIAN_DISCIPLINE -> {
                        val pStreak = (userState.longestStreak / 14f).coerceIn(0f, 1f)
                        val pBlocks = (totalBlocked / 50f).coerceIn(0f, 1f)
                        maxOf(pStreak, pBlocks) to "${userState.longestStreak}d streak • $totalBlocked/50 blocks"
                    }
                }
                AchievementUiItem(
                    achievement = ach,
                    progress = if (unlocked) 1f else prog,
                    progressLabel = label,
                    isUnlocked = unlocked,
                    isClaimed = ach.id in claimed
                )
            }
        }

    val unclaimedAchievementCount: Int
        get() = achievements.count { it.isUnlocked && !it.isClaimed }

    val unclaimedVaultMinutes: Int
        get() = achievements.filter { it.isUnlocked && !it.isClaimed }.sumOf { it.achievement.vaultRewardMinutes }

    val nextFreezePointCost: Int
        get() = AccessRepository.freezePointCost(userState.streakFreezes)

    val nextFreezeVaultCost: Int
        get() = AccessRepository.freezeVaultCostMinutes(userState.streakFreezes)

    val maxStreakFreezes: Int
        get() = AccessRepository.MAX_STREAK_FREEZES
}

class AccessViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AccessRepository(application.applicationContext)
    private val neuralRepository = NeuralRepository(application.applicationContext)
    private val neuralIsTraining = MutableStateFlow(false)
    private val neuralIsBootstrapping = MutableStateFlow(false)
    private val neuralLiveContext = MutableStateFlow(LiveDeviceContext())
    private val neuralCurve = MutableStateFlow<List<Float>>(emptyList())
    private val neuralCurvePoints = MutableStateFlow<List<HourlyCurvePoint>>(emptyList())
    private val neuralCurrentHourSnapshot = MutableStateFlow<CurrentHourSnapshot?>(null)
    private val neuralEmergingSurges = MutableStateFlow<List<EmergingSurgeItem>>(emptyList())
    private val neuralAttributions = MutableStateFlow<List<com.example.neural.FeatureAttribution>>(emptyList())
    private val neuralInsights = MutableStateFlow<List<String>>(emptyList())
    private val neuralCurrentRisk = MutableStateFlow(6)

    private val selectedDateKey = MutableStateFlow(AccessRepository.dateKeyForOffset(0))
    private val selectedCategory = MutableStateFlow(PlatformCategory.SHORT_FORM)
    private val accessibilityEnabled = MutableStateFlow(false)
    private val usageAccessEnabled = MutableStateFlow(false)
    private val calendarPermissionGranted = MutableStateFlow(false)
    private val nowClockMs = MutableStateFlow(System.currentTimeMillis())
    private val isAppInForeground = MutableStateFlow(true)
    private val firebaseAuth: FirebaseAuth? = runCatching { Firebase.auth }.getOrNull()
    private val currentAuthUser = MutableStateFlow<FirebaseUser?>(firebaseAuth?.currentUser)
    private val syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    private val feedbackMessage = MutableStateFlow<String?>(null)

    @Volatile
    private var cachedStripDateKey: String = ""
    @Volatile
    private var cachedDateStrip: List<DayStripItem> = emptyList()

    private val authListener = FirebaseAuth.AuthStateListener { auth ->
        currentAuthUser.value = auth.currentUser
    }

    private val coreDataFlow = combine(
        repository.userStateFlow,
        repository.appRulesFlow,
        repository.schedulesFlow,
        repository.dailyRecordsFlow,
        repository.vaultEntriesFlow
    ) { userState, rules, schedules, daily, vault ->
        CoreDataBundle(userState, rules, schedules, daily, vault)
    }

    private val extraVaultFlow = combine(
        repository.vaultLotsFlow,
        repository.strictPeriodsFlow
    ) { lots, strictPeriods ->
        ExtraVaultBundle(lots, strictPeriods)
    }

    private val permissionsFlow = combine(
        accessibilityEnabled,
        usageAccessEnabled,
        calendarPermissionGranted,
        nowClockMs
    ) { acc, usage, cal, clock ->
        PermClockBundle(acc, usage, cal, clock)
    }

    private val uiSelectionFlow = combine(
        selectedDateKey,
        selectedCategory,
        permissionsFlow,
        repository.prefsFlow
    ) { dateKey, category, perms, prefs ->
        AccessSoundEngine.enabled = prefs.soundEffectsEnabled
        AccessHapticEngine.enabled = prefs.hapticsEnabled
        SelectionBundle(
            dateKey = dateKey,
            category = category,
            accEnabled = perms.acc,
            usageEnabled = perms.usage,
            calEnabled = perms.cal,
            nowClockMs = perms.clockMs,
            prefs = prefs
        )
    }

    private val cloudMetaFlow = combine(
        currentAuthUser,
        syncStatus,
        feedbackMessage
    ) { user, sync, feedback ->
        CloudMetaBundle(user, sync, feedback)
    }

    private val neuralStatusFlow = combine(
        neuralIsTraining,
        neuralIsBootstrapping,
        neuralLiveContext,
        neuralCurrentRisk
    ) { isTraining, isBootstrapping, liveCtx, risk ->
        NeuralStatusBundle(isTraining, isBootstrapping, liveCtx, risk)
    }

    private val neuralPatternDetailsFlow = combine(
        neuralCurvePoints,
        neuralCurrentHourSnapshot,
        neuralEmergingSurges
    ) { points, currentHourSnap, surges ->
        NeuralPatternDetailsBundle(points, currentHourSnap, surges)
    }

    private val neuralMetaFlow = combine(
        neuralStatusFlow,
        neuralCurve,
        neuralAttributions,
        neuralInsights,
        neuralPatternDetailsFlow
    ) { status, curve, attrs, insights, details ->
        NeuralMetaBundle(
            isTraining = status.isTraining,
            isBootstrapping = status.isBootstrapping,
            liveContext = status.liveContext,
            riskPercent = status.riskPercent,
            curve = curve,
            curvePoints = details.curvePoints,
            currentHourSnapshot = details.currentHourSnapshot,
            emergingSurges = details.emergingSurges,
            attributions = attrs,
            insights = insights
        )
    }

    private val neuralStateFlow = combine(
        neuralRepository.modelSnapshotFlow,
        neuralRepository.recentEventsFlow,
        neuralMetaFlow
    ) { snap, events, meta ->
        val stage = NeuralMaturityStage.entries.firstOrNull { it.name == snap?.maturityStage }
            ?: NeuralMaturityStage.OBSERVING
        val posCount = snap?.positiveCount ?: events.count {
            it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
        }
        val negCount = snap?.negativeCount ?: (events.size - posCount)
        val paused = snap?.autoGuardPausedByUser ?: false
        NeuralUiState(
            currentRiskPercent = meta.riskPercent,
            maturityStage = stage,
            eventCount = snap?.totalSamples ?: events.size,
            positiveCount = posCount,
            negativeCount = negCount,
            totalEpochs = snap?.totalEpochs ?: 0,
            latestLoss = snap?.latestLoss ?: 0f,
            valAccuracy = snap?.valAccuracy ?: 0f,
            validationPrecision = snap?.validationPrecision ?: 0f,
            validationRecall = snap?.validationRecall ?: 0f,
            validationF05 = snap?.validationF05 ?: 0f,
            neuralAutoGuardEnabled = stage == NeuralMaturityStage.READY && !paused,
            autoGuardPausedByUser = paused,
            bootstrapCompleted = snap?.bootstrapCompleted ?: false,
            isBootstrapping = meta.isBootstrapping,
            isTraining = meta.isTraining,
            lastTrainedMs = snap?.lastTrainedMs ?: 0L,
            sensitivityThreshold = snap?.effectiveThreshold ?: 0.60f,
            liveContext = meta.liveContext,
            hourlyRiskCurve = meta.curve,
            hourlyCurvePoints = meta.curvePoints,
            currentHourSnapshot = meta.currentHourSnapshot,
            emergingSurges = meta.emergingSurges,
            featureAttributions = meta.attributions,
            insights = meta.insights,
            recentEvents = events
        )
    }

    val uiState: StateFlow<AccessUiState> = combine(
        coreDataFlow,
        extraVaultFlow,
        uiSelectionFlow,
        cloudMetaFlow,
        neuralStateFlow
    ) { core, extra, sel, cloud, neural ->
        val strictNow = core.userState.strictModeEnabled ||
            extra.strictPeriods.any { AccessRepository.dateKeyForOffset(0) in it.startDateKey..it.endDateKey }
        AccessUiState(
            selectedDateKey = sel.dateKey,
            dateStrip = buildDateStrip(),
            selectedCategory = sel.category,
            userState = core.userState,
            appRules = core.rules,
            schedules = core.schedules,
            dailyRecords = core.daily,
            vaultEntries = core.vault,
            vaultLots = extra.lots,
            strictPeriods = extra.strictPeriods,
            prefs = sel.prefs,
            accessibilityEnabled = sel.accEnabled,
            usageAccessEnabled = sel.usageEnabled,
            calendarPermissionGranted = sel.calEnabled,
            nowClockMs = sel.nowClockMs,
            cloudUserEmail = cloud.user?.email,
            cloudUserName = cloud.user?.displayName,
            cloudUid = cloud.user?.uid,
            syncStatus = cloud.sync,
            feedbackMessage = cloud.feedback,
            neuralState = neural.copy(strictModeActive = strictNow)
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AccessUiState(dateStrip = buildDateStrip())
    )

    private val safeIoHandler = CoroutineExceptionHandler { _, _ -> }

    init {
        AccessHapticEngine.init(application.applicationContext)
        firebaseAuth?.addAuthStateListener(authListener)
        viewModelScope.launch(safeIoHandler) {
            repository.ensureInitialized()
            neuralRepository.ensureNetworkLoaded()
            runNeuralBootstrapIfNeeded()
            neuralRepository.syncNeuralTrainingDataToCloud()
            refreshSystemPermissions(getApplication(), runHousekeeping = false)
        }
        viewModelScope.launch(safeIoHandler) {
            var lastExpiryCheckMs = 0L
            var lastNeuralMaintenanceMs = 0L
            var lastObservedDateKey = AccessRepository.dateKeyForOffset(0)
            while (isActive) {
                if (!isAppInForeground.value) {
                    isAppInForeground.first { it }
                }
                val preSnapshot = uiState.value
                val needsSecondTick = preSnapshot.isFocusLockdownActive || preSnapshot.isStrictDayToday
                delay(if (needsSecondTick) 1_000L else 15_000L)
                if (!isAppInForeground.value) continue

                val now = System.currentTimeMillis()
                nowClockMs.value = now
                val snapshot = uiState.value

                val lockUntil = snapshot.userState.focusLockdownUntilMs
                if (lockUntil in 1..now) {
                    val completion = repository.checkAndCompleteExpiredFocusLockdown()
                    if (completion.completed) {
                        AccessSoundEngine.playAchievementClaim()
                        neuralRepository.recordCalmMilestone(
                            label = "Focus Lockdown (${completion.durationMinutes}m)",
                            durationSeconds = completion.durationMinutes * 60,
                            strictModeActive = true
                        )
                        refreshNeuralAnalytics()
                        val bonusText = if (completion.vaultBonusMinutes > 0) {
                            " • +${completion.vaultBonusMinutes}m permanent Vault!"
                        } else {
                            ""
                        }
                        WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                        feedbackMessage.value =
                            "${completion.durationMinutes}m Focus Lockdown complete (+${completion.pointsEarned} pts$bonusText)"
                    }
                }

                val todayKeyNow = AccessRepository.dateKeyForEpoch(now)
                val crossedMidnight = todayKeyNow != lastObservedDateKey
                val hasSettledVaultToAutoDelete = snapshot.schedules.any { sched ->
                    AccessRepository.shouldAutoDeleteSettledVaultSchedule(sched, now, todayKeyNow)
                }
                if (crossedMidnight || hasSettledVaultToAutoDelete) {
                    lastObservedDateKey = todayKeyNow
                    val bankedAfterMidnight = repository.settleExpiredWindows(now)
                    if (bankedAfterMidnight > 0) {
                        AccessSoundEngine.playVaultDeposit()
                        WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                        feedbackMessage.value = "After 12 AM Vault update • +${bankedAfterMidnight}m unused saved (7d)"
                    } else if (crossedMidnight) {
                        WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                    }
                }

                if (now - lastExpiryCheckMs >= 30_000L) {
                    lastExpiryCheckMs = now
                    val expired = repository.purgeExpiredVaultLots(now)
                    if (expired > 0) {
                        WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                        feedbackMessage.value = "${expired}m of saved Vault time expired after 7 days"
                    }
                }

                if (now - lastNeuralMaintenanceMs >= 60_000L) {
                    lastNeuralMaintenanceMs = now
                    neuralRepository.maybeRecordCleanActiveHour(
                        strictModeActive = snapshot.userState.strictModeEnabled || snapshot.isStrictDayToday
                    )
                    neuralRepository.runPeriodicMaintenanceIfDue()
                    refreshNeuralAnalytics()
                }
            }
        }
    }

    fun setAppForeground(inForeground: Boolean) {
        isAppInForeground.value = inForeground
        if (inForeground) {
            nowClockMs.value = System.currentTimeMillis()
        }
    }

    fun pauseShieldForPayment(context: Context) {
        ScrollShieldAccessibilityService.requestPaymentPause(context)
        AccessSoundEngine.playShieldSnap(locked = false)
        AccessHapticEngine.toggleSnap(engaged = false)
        feedbackMessage.value = "Scroll Shield paused for payment • tap notification to resume"
        viewModelScope.launch {
            delay(350L)
            accessibilityEnabled.value = UsageStatsTracker.isAccessibilityServiceEnabled(context)
            WidgetSyncCoordinator.refreshAllWidgets(context)
        }
    }

    fun requestPinWidget(context: Context, kind: AccessWidgetKind) {
        AccessSoundEngine.playDialTick(0.75f)
        AccessHapticEngine.tapLight()
        val pinned = WidgetSyncCoordinator.requestPinWidget(context, kind)
        feedbackMessage.value = if (pinned) {
            "Adding ${kind.title} to your home screen…"
        } else {
            "Long-press your home screen → Widgets → Access to add ${kind.title}"
        }
    }

    override fun onCleared() {
        firebaseAuth?.removeAuthStateListener(authListener)
        super.onCleared()
    }

    fun refreshSystemPermissions(context: Context, runHousekeeping: Boolean = true) {
        accessibilityEnabled.value = UsageStatsTracker.isAccessibilityServiceEnabled(context)
        usageAccessEnabled.value = UsageStatsTracker.hasUsageStatsPermission(context)
        calendarPermissionGranted.value = CalendarScheduleBridge.hasCalendarPermissions(context)
        nowClockMs.value = System.currentTimeMillis()
        viewModelScope.launch(safeIoHandler) {
            if (runHousekeeping) {
                val expired = repository.purgeExpiredVaultLots()
                val newlyBanked = repository.settleExpiredWindows()
                val strictBonus = repository.evaluateStrictDayRewards()
                val completion = repository.checkAndCompleteExpiredFocusLockdown()
                when {
                    completion.completed -> {
                        AccessSoundEngine.playAchievementClaim()
                        val bonusText = if (completion.vaultBonusMinutes > 0) " +${completion.vaultBonusMinutes}m permanent Vault" else ""
                        feedbackMessage.value = "Focus Lockdown finished! +${completion.pointsEarned} pts$bonusText"
                    }
                    strictBonus > 0 -> {
                        AccessSoundEngine.playAchievementClaim()
                        feedbackMessage.value = "Strict Lock-In Day credited +${strictBonus}m permanent Vault!"
                    }
                    newlyBanked > 0 -> {
                        AccessSoundEngine.playVaultDeposit()
                        feedbackMessage.value = "+${newlyBanked}m unused Reels/Shorts banked (7d life)"
                    }
                    expired > 0 -> {
                        feedbackMessage.value = "${expired}m of saved Vault time expired after 7 days"
                    }
                }
                if (completion.completed) {
                    neuralRepository.recordCalmMilestone(
                        label = "Focus Lockdown (${completion.durationMinutes}m)",
                        durationSeconds = completion.durationMinutes * 60,
                        strictModeActive = true
                    )
                }
            }
            if (CalendarScheduleBridge.hasReadCalendarPermission(context)) {
                try {
                    repository.syncFromDeviceCalendar()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            try {
                repository.syncRealDeviceUsage(runHousekeeping = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            if (runHousekeeping) {
                runNeuralBootstrapIfNeeded()
            }
            val strictNow = uiState.value.userState.strictModeEnabled || uiState.value.isStrictDayToday
            neuralRepository.maybeRecordCleanActiveHour(strictNow)
            neuralRepository.runPeriodicMaintenanceIfDue()
            refreshNeuralAnalytics()
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
        }
    }

    fun onCalendarPermissionResult(context: Context, granted: Boolean) {
        calendarPermissionGranted.value = CalendarScheduleBridge.hasCalendarPermissions(context)
        if (granted) {
            AccessSoundEngine.playVaultDeposit()
            syncFromDeviceCalendar(showEmptyFeedback = false)
            feedbackMessage.value = "Calendar connected — #AccessScroll & #AccessStrict sync both ways"
        } else {
            feedbackMessage.value = "Calendar access skipped — schedules still work inside Access"
        }
    }

    fun syncFromDeviceCalendar(showEmptyFeedback: Boolean = true) {
        viewModelScope.launch {
            val count = repository.syncFromDeviceCalendar()
            val banked = repository.settleExpiredWindows()
            when {
                banked > 0 -> {
                    AccessSoundEngine.playVaultDeposit()
                    feedbackMessage.value = "Synced Calendar • +${banked}m unused saved"
                }
                count > 0 -> {
                    AccessSoundEngine.playShieldSnap(locked = false)
                    feedbackMessage.value = "Synced $count event(s) from Calendar"
                }
                showEmptyFeedback -> feedbackMessage.value = "Calendar synced (#AccessScroll & #AccessStrict)"
            }
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
        }
    }

    fun selectDate(dateKey: String) {
        AccessSoundEngine.playDialTick(0.45f)
        AccessHapticEngine.tabSelect()
        selectedDateKey.value = dateKey
    }

    fun selectCategory(category: PlatformCategory) {
        AccessSoundEngine.playDialTick(0.6f)
        AccessHapticEngine.tabSelect()
        selectedCategory.value = category
    }

    fun setThemeMode(mode: AccessThemeMode) {
        AccessSoundEngine.playDialTick(0.7f)
        AccessHapticEngine.tabSelect()
        viewModelScope.launch {
            repository.setThemeMode(mode)
        }
    }

    fun toggleGlobalStrictMode() {
        val current = uiState.value
        if (current.appRules.none { it.shieldEnabled }) {
            AccessHapticEngine.softError()
            feedbackMessage.value = "Enable at least 1 app on Shield before activating Strict Mode"
            return
        }
        val nextLocked = !current.userState.strictModeEnabled
        AccessSoundEngine.playShieldSnap(locked = nextLocked)
        AccessHapticEngine.toggleSnap(engaged = nextLocked)
        viewModelScope.launch {
            repository.toggleGlobalStrictMode()
            ScrollShieldAccessibilityService.requestScopeSync(getApplication())
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
        }
    }

    fun togglePlatformShield(packageName: String) {
        val current = uiState.value.appRules.firstOrNull { it.packageName == packageName }
        val nextEnabled = !(current?.shieldEnabled ?: false)
        AccessSoundEngine.playShieldSnap(locked = nextEnabled)
        AccessHapticEngine.toggleSnap(engaged = nextEnabled)
        viewModelScope.launch {
            repository.togglePlatformShield(packageName)
            ScrollShieldAccessibilityService.requestScopeSync(getApplication())
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
            val label = current?.displayName ?: "App"
            feedbackMessage.value = if (nextEnabled) {
                "$label added to Accessibility Shield"
            } else {
                "$label excluded from Accessibility access"
            }
        }
    }

    fun togglePlatformStrictLockdown(packageName: String) {
        val current = uiState.value.appRules.firstOrNull { it.packageName == packageName }
        val nextLocked = !(current?.strictLockdown ?: false)
        AccessSoundEngine.playShieldSnap(locked = nextLocked)
        if (nextLocked) AccessHapticEngine.lockEngaged() else AccessHapticEngine.toggleSnap(engaged = false)
        viewModelScope.launch {
            repository.togglePlatformStrictLockdown(packageName)
            ScrollShieldAccessibilityService.requestScopeSync(getApplication())
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
        }
    }

    fun startFocusLockdownFromDial(durationMinutes: Int) {
        AccessSoundEngine.playLockdownEngaged()
        AccessHapticEngine.lockEngaged()
        viewModelScope.launch {
            repository.startFocusLockdown(durationMinutes)
            ScrollShieldAccessibilityService.requestScopeSync(getApplication())
            nowClockMs.value = System.currentTimeMillis()
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
            val vaultReward = com.example.domain.FocusRewardCurve.vaultRewardMinutes(durationMinutes)
            val sweetHit = com.example.domain.FocusRewardCurve.isSweetSpot(durationMinutes)
            val hype = neuralRepository.composeVoiceMessage(
                mode = com.example.neural.VoiceMode.FOCUS_LOCKDOWN,
                focusMinutes = durationMinutes,
                rewardMinutes = vaultReward,
                sweetSpotHit = sweetHit
            )
            feedbackMessage.value = "${hype.headline} • ${hype.body}"
        }
    }

    fun cancelFocusLockdownEarly() {
        AccessSoundEngine.playShieldSnap(locked = false)
        AccessHapticEngine.toggleSnap(engaged = false)
        viewModelScope.launch {
            repository.cancelFocusLockdownEarly()
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
            feedbackMessage.value = "Focus Lockdown ended early"
        }
    }

    fun borrowImpulseMinutes(
        targetPackage: String,
        targetName: String,
        grantedMinutes: Int,
        onDone: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val res = repository.borrowImpulseMinutes(targetPackage, targetName, grantedMinutes)
            res.onSuccess {
                AccessSoundEngine.playVaultDeposit()
                AccessHapticEngine.vaultDeposit()
                nowClockMs.value = System.currentTimeMillis()
                neuralRepository.recordBackgroundVisit(
                    packageName = targetPackage,
                    displayName = targetName,
                    durationSeconds = grantedMinutes * 60,
                    wasBlocked = false,
                    strictModeActive = uiState.value.userState.strictModeEnabled,
                    wasImpulseBorrow = true
                )
                refreshNeuralAnalytics()
                WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                val cost = grantedMinutes * AccessRepository.IMPULSE_INTEREST_MULTIPLIER
                feedbackMessage.value =
                    "Borrowed ${grantedMinutes}m on $targetName (-${cost}m Vault @ 2× interest)"
                onDone(true, null)
            }.onFailure { err ->
                AccessHapticEngine.softError()
                val msg = err.message ?: "Unable to borrow from Time Vault"
                feedbackMessage.value = msg
                onDone(false, msg)
            }
        }
    }

    fun createStrictPeriod(
        label: String,
        startDateKey: String,
        endDateKey: String,
        preset: StrictPeriodPreset,
        writeToCalendarApp: Boolean,
        onResult: (Result<StrictPeriodEntity>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = repository.createStrictPeriod(
                label = label,
                startDateKey = startDateKey,
                endDateKey = endDateKey,
                preset = preset,
                writeToCalendarApp = writeToCalendarApp
            )
            res.onSuccess { period ->
                AccessSoundEngine.playLockdownEngaged()
                AccessHapticEngine.lockEngaged()
                WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                val days = AccessRepository.daysBetweenInclusive(period.startDateKey, period.endDateKey)
                val calNote = if (period.calendarEventId > 0L) " & added to Calendar" else ""
                feedbackMessage.value =
                    "Lock-In scheduled: $days Strict Day(s) (+${days * AccessRepository.STRICT_DAY_VAULT_REWARD_MINS}m reward)$calNote"
            }.onFailure { err ->
                AccessHapticEngine.softError()
                feedbackMessage.value = err.message ?: "Unable to create Strict Lock-In period"
            }
            onResult(res)
        }
    }

    fun deleteStrictPeriod(periodId: String) {
        AccessSoundEngine.playShieldSnap(locked = false)
        AccessHapticEngine.tapLight()
        viewModelScope.launch {
            repository.deleteStrictPeriod(periodId)
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
            feedbackMessage.value = "Strict Lock-In period removed"
        }
    }

    fun claimAchievement(achievement: AccessAchievement) {
        viewModelScope.launch {
            val result = repository.claimAchievement(achievement)
            result.onSuccess { claimed ->
                AccessSoundEngine.playAchievementClaim()
                AccessHapticEngine.rewardClaim()
                WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                feedbackMessage.value =
                    "${claimed.title} claimed! +${claimed.vaultRewardMinutes}m permanent Vault & +${claimed.focusPointsReward} pts"
            }.onFailure { err ->
                AccessHapticEngine.softError()
                feedbackMessage.value = err.message ?: "Unable to claim achievement yet"
            }
        }
    }

    fun createCalendarSchedule(
        targetPackage: String,
        targetName: String,
        category: String,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        daysOfWeekMask: Int,
        spendFromVault: Boolean,
        writeToCalendarApp: Boolean,
        startNow: Boolean = false,
        onResult: (ScheduleCreationResult) -> Unit
    ) {
        viewModelScope.launch {
            val result = repository.createCalendarSchedule(
                targetPackage = targetPackage,
                targetName = targetName,
                category = category,
                startMinuteOfDay = startMinuteOfDay,
                endMinuteOfDay = endMinuteOfDay,
                daysOfWeekMask = daysOfWeekMask,
                spendFromVault = spendFromVault,
                writeToCalendarApp = writeToCalendarApp,
                startNow = startNow
            )
            when (result) {
                is ScheduleCreationResult.Success -> {
                    AccessSoundEngine.playVaultDeposit()
                    AccessHapticEngine.vaultDeposit()
                    nowClockMs.value = System.currentTimeMillis()
                    WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                    val calSuffix = if (result.syncedToCalendar) " & added to Calendar" else ""
                    val durLabel = formatDurationCompact(result.schedule.durationMinutes)
                    feedbackMessage.value = when {
                        result.usedVault && result.schedule.status == ScheduleStatus.ACTIVE.name ->
                            "Opened $durLabel from Time Vault — Reels & Shorts unlocked now!"
                        result.usedVault ->
                            "Scheduled $durLabel from Time Vault$calSuffix"
                        else -> {
                            val daysLabel = CalendarScheduleBridge.formatDaysSummary(result.schedule.daysOfWeekMask)
                            "Scheduled $daysLabel ($durLabel)$calSuffix"
                        }
                    }
                }
                is ScheduleCreationResult.Error -> {
                    AccessHapticEngine.softError()
                    feedbackMessage.value = result.message
                }
            }
            onResult(result)
        }
    }

    fun startVaultWindowNow(scheduleId: String) {
        viewModelScope.launch {
            val result = repository.startVaultWindowNow(scheduleId)
            result.onSuccess { sched ->
                AccessSoundEngine.playVaultDeposit()
                AccessHapticEngine.vaultDeposit()
                nowClockMs.value = System.currentTimeMillis()
                WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                feedbackMessage.value =
                    "${sched.targetName} Vault window open now (${formatDurationCompact(sched.durationMinutes)})"
            }.onFailure { err ->
                AccessHapticEngine.softError()
                feedbackMessage.value = err.message ?: "Unable to start window right now"
            }
        }
    }

    fun endWindowEarlyAndBank(scheduleId: String) {
        val target = uiState.value.schedules.firstOrNull { it.id == scheduleId }
        val isVault = target?.source == ScheduleSource.TIME_VAULT.name
        viewModelScope.launch {
            val saved = repository.endWindowEarlyAndBank(scheduleId)
            if (saved > 0) {
                AccessSoundEngine.playVaultDeposit()
                AccessHapticEngine.vaultDeposit()
                refreshNeuralAnalytics()
                feedbackMessage.value = "Vault pass ended & removed • +${saved}m refunded (7d)"
            } else if (isVault) {
                AccessSoundEngine.playShieldSnap(locked = false)
                AccessHapticEngine.tapLight()
                feedbackMessage.value = "Vault pass ended & removed"
            } else {
                AccessHapticEngine.tapLight()
                feedbackMessage.value = "Unused daily time auto-updates your Vault after 12:00 AM"
            }
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
        }
    }

    fun deleteSchedule(scheduleId: String) {
        viewModelScope.launch {
            val refunded = repository.deleteSchedule(scheduleId)
            if (refunded > 0) {
                AccessSoundEngine.playVaultDeposit()
                AccessHapticEngine.vaultDeposit()
                feedbackMessage.value = "Vault window cancelled • +${refunded}m refunded"
            } else {
                AccessSoundEngine.playShieldSnap(locked = false)
                AccessHapticEngine.tapLight()
                feedbackMessage.value = "Schedule removed"
            }
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
        }
    }

    fun redeemStreakFreeze() {
        viewModelScope.launch {
            val result = repository.redeemStreakFreeze()
            result.onSuccess { (ptsCost, vaultCost) ->
                AccessSoundEngine.playFreezeForged()
                AccessHapticEngine.rewardClaim()
                WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                feedbackMessage.value = "Forged 1 Streak Freeze (-$ptsCost pts, -${vaultCost}m Vault)"
            }.onFailure { err ->
                AccessHapticEngine.softError()
                feedbackMessage.value = err.message ?: "Cannot forge Streak Freeze"
            }
        }
    }

    fun toggleAutoFreeze(enabled: Boolean) {
        AccessSoundEngine.playDialTick(if (enabled) 0.8f else 0.25f)
        AccessHapticEngine.toggleSnap(engaged = enabled)
        viewModelScope.launch {
            repository.setAutoFreezeEnabled(enabled)
        }
    }

    fun toggleAutoPauseForPayments(enabled: Boolean) {
        AccessSoundEngine.playDialTick(if (enabled) 0.8f else 0.25f)
        AccessHapticEngine.toggleSnap(engaged = enabled)
        viewModelScope.launch {
            repository.setAutoPauseForPayments(enabled)
        }
    }

    fun toggleSoundEffects(enabled: Boolean) {
        AccessSoundEngine.enabled = enabled
        AccessHapticEngine.toggleSnap(engaged = enabled)
        if (enabled) AccessSoundEngine.playVaultDeposit()
        viewModelScope.launch {
            repository.setSoundEffectsEnabled(enabled)
        }
    }

    fun toggleHaptics(enabled: Boolean) {
        AccessHapticEngine.enabled = enabled
        if (enabled) AccessHapticEngine.rewardClaim()
        viewModelScope.launch {
            repository.setHapticsEnabled(enabled)
        }
    }

    fun triggerCloudSync() {
        viewModelScope.launch {
            syncStatus.value = SyncStatus.Syncing
            val result = repository.syncWithCloud()
            result.onSuccess { ts ->
                syncStatus.value = SyncStatus.Synced(ts)
                neuralRepository.ensureNetworkLoaded()
                refreshNeuralAnalytics()
                AccessSoundEngine.playVaultDeposit()
                AccessHapticEngine.vaultDeposit()
                WidgetSyncCoordinator.refreshAllWidgets(getApplication())
                feedbackMessage.value = "Cloud backup synced"
            }.onFailure { err ->
                AccessHapticEngine.softError()
                syncStatus.value = SyncStatus.Error(err.localizedMessage ?: "Cloud sync failed")
            }
        }
    }

    fun onGoogleSignedIn() {
        currentAuthUser.value = firebaseAuth?.currentUser
        triggerCloudSync()
    }

    fun onGoogleSignedOut() {
        currentAuthUser.value = null
        syncStatus.value = SyncStatus.Idle
        AccessHapticEngine.tapLight()
        feedbackMessage.value = "Signed out — local Room storage remains active"
    }

    fun clearFeedback() {
        feedbackMessage.value = null
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            repository.setOnboardingCompleted(true)
        }
    }

    val voicePreviewMessage = MutableStateFlow<com.example.neural.VoiceMessage?>(null)
    val voiceBanditSummary = MutableStateFlow("Learning what actually gets you off scrolling")

    fun setVoiceIntensity(intensity: com.example.neural.VoiceIntensity) {
        viewModelScope.launch {
            neuralRepository.setVoiceIntensity(intensity)
            AccessHapticEngine.tabSelect()
            val msg = neuralRepository.composeVoiceMessage(
                mode = com.example.neural.VoiceMode.HIGH_URGE_NON_SCHEDULED,
                appName = "Instagram Reels",
                riskPercent = 78
            )
            voicePreviewMessage.value = msg
            voiceBanditSummary.value = neuralRepository.getVoiceBanditSummary()
        }
    }

    fun previewNextFriendVoice(mode: com.example.neural.VoiceMode? = null) {
        viewModelScope.launch {
            val chosenMode = mode ?: listOf(
                com.example.neural.VoiceMode.HIGH_URGE_NON_SCHEDULED,
                com.example.neural.VoiceMode.EARNED_BREAK,
                com.example.neural.VoiceMode.FOCUS_LOCKDOWN,
                com.example.neural.VoiceMode.IMPULSE_BORROW,
                com.example.neural.VoiceMode.MINDFUL_OVERRIDE,
                com.example.neural.VoiceMode.PRE_SPIKE,
                com.example.neural.VoiceMode.STRICT_DAY
            ).random()
            val msg = neuralRepository.composeVoiceMessage(
                mode = chosenMode,
                appName = "Instagram Reels",
                riskPercent = if (chosenMode == com.example.neural.VoiceMode.EARNED_BREAK) 74 else 82,
                focusMinutes = if (chosenMode == com.example.neural.VoiceMode.FOCUS_LOCKDOWN) 135 else 72,
                rewardMinutes = 27,
                sweetSpotHit = chosenMode == com.example.neural.VoiceMode.FOCUS_LOCKDOWN
            )
            AccessHapticEngine.dialDetent(0.6f)
            voicePreviewMessage.value = msg
            voiceBanditSummary.value = neuralRepository.getVoiceBanditSummary()
        }
    }

    fun rateFriendVoice(liked: Boolean) {
        val current = voicePreviewMessage.value ?: return
        viewModelScope.launch {
            neuralRepository.recordVoiceFeedback(current.mode, current.tone, resisted = liked)
            voiceBanditSummary.value = neuralRepository.getVoiceBanditSummary()
            if (liked) AccessHapticEngine.vaultDeposit() else AccessHapticEngine.tapLight()
            previewNextFriendVoice()
        }
    }

    fun logQuickCheckIn(
        targetPackage: String,
        targetName: String,
        trigger: NeuralTrigger,
        outcome: NeuralOutcome,
        durationSeconds: Int,
        intensity: Int,
        note: String
    ) {
        viewModelScope.launch {
            neuralIsTraining.value = true
            val strictActive = uiState.value.userState.strictModeEnabled || uiState.value.isStrictDayToday
            neuralRepository.recordQuickCheckIn(
                targetPackage = targetPackage,
                targetDisplayName = targetName,
                trigger = trigger,
                outcome = outcome,
                sessionDurationSeconds = durationSeconds,
                urgeIntensity = intensity,
                strictModeActive = strictActive,
                note = note
            )
            refreshNeuralAnalytics()
            neuralIsTraining.value = false
            AccessSoundEngine.playDialTick(0.8f)
            AccessHapticEngine.vaultDeposit()
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
            feedbackMessage.value = "Check-in saved • model calibrated automatically"
        }
    }

    fun setNeuralAutoGuardPaused(paused: Boolean) {
        viewModelScope.launch {
            neuralRepository.setAutoGuardPaused(paused)
            AccessSoundEngine.playShieldSnap(locked = !paused)
            AccessHapticEngine.toggleSnap(engaged = !paused)
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
            feedbackMessage.value = if (paused) {
                "Neural Auto-Guard paused • passive learning continues"
            } else {
                "Neural Auto-Guard active"
            }
        }
    }

    fun resetNeuralModel() {
        viewModelScope.launch {
            neuralIsBootstrapping.value = true
            neuralRepository.resetLearnedModel()
            refreshNeuralAnalytics()
            neuralIsBootstrapping.value = false
            AccessSoundEngine.playShieldSnap(locked = false)
            AccessHapticEngine.toggleSnap(engaged = false)
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
            feedbackMessage.value = "Neural model reset • self-learning restarted"
        }
    }

    fun deleteNeuralEvent(eventId: String) {
        viewModelScope.launch {
            neuralIsTraining.value = true
            neuralRepository.deleteEvent(eventId)
            refreshNeuralAnalytics()
            neuralIsTraining.value = false
            AccessHapticEngine.tapLight()
            WidgetSyncCoordinator.refreshAllWidgets(getApplication())
            feedbackMessage.value = "Signal removed • model recalibrated"
        }
    }

    private suspend fun runNeuralBootstrapIfNeeded() {
        neuralIsBootstrapping.value = true
        try {
            val bootstrapped = neuralRepository.bootstrapFromHistoryIfNeeded()
            if (bootstrapped) {
                feedbackMessage.value = "Neural Engine bootstrapped from 7-day device history"
            }
        } finally {
            neuralIsBootstrapping.value = false
        }
    }

    private suspend fun refreshNeuralAnalytics() {
        neuralLiveContext.value = neuralRepository.getLiveDeviceContext()
        val currentSnap = neuralRepository.getCurrentHourSnapshot()
        val points = neuralRepository.get24HourPoints()
        neuralCurrentHourSnapshot.value = currentSnap
        neuralCurrentRisk.value = currentSnap.displayPercent.coerceIn(0, 95)
        neuralCurvePoints.value = points
        neuralCurve.value = points.map { it.displayPercent / 100f }
        neuralEmergingSurges.value = neuralRepository.getEmergingSurges()
        neuralAttributions.value = neuralRepository.getFeatureAttributions()
        neuralInsights.value = neuralRepository.generateInsights()
    }

    private fun buildDateStrip(): List<DayStripItem> {
        val todayKey = AccessRepository.dateKeyForOffset(0)
        if (cachedStripDateKey == todayKey && cachedDateStrip.isNotEmpty()) {
            return cachedDateStrip
        }
        val dayFmt = SimpleDateFormat("EEE", Locale.US)
        val numFmt = SimpleDateFormat("d", Locale.US)
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        // 17-day rotatable dial window: rewind up to 14 days back or peek 2 days ahead
        val built = (-14..2).map { offset ->
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, offset)
            val date = cal.time
            DayStripItem(
                dateKey = keyFmt.format(date),
                dayShort = dayFmt.format(date),
                dayNumber = numFmt.format(date),
                offsetFromToday = offset
            )
        }
        cachedStripDateKey = todayKey
        cachedDateStrip = built
        return built
    }

    private fun formatDurationCompact(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    private data class CoreDataBundle(
        val userState: UserWellbeingStateEntity,
        val rules: List<MonitoredAppRuleEntity>,
        val schedules: List<ScrollScheduleEntity>,
        val daily: List<DailyWellbeingEntity>,
        val vault: List<TimeVaultEntryEntity>
    )

    private data class ExtraVaultBundle(
        val lots: List<VaultLotEntity>,
        val strictPeriods: List<StrictPeriodEntity>
    )

    private data class PermClockBundle(
        val acc: Boolean,
        val usage: Boolean,
        val cal: Boolean,
        val clockMs: Long
    )

    private data class SelectionBundle(
        val dateKey: String,
        val category: PlatformCategory,
        val accEnabled: Boolean,
        val usageEnabled: Boolean,
        val calEnabled: Boolean,
        val nowClockMs: Long,
        val prefs: AccessPrefsSnapshot
    )

    private data class CloudMetaBundle(
        val user: FirebaseUser?,
        val sync: SyncStatus,
        val feedback: String?
    )

    private data class NeuralStatusBundle(
        val isTraining: Boolean,
        val isBootstrapping: Boolean,
        val liveContext: LiveDeviceContext,
        val riskPercent: Int
    )

    private data class NeuralPatternDetailsBundle(
        val curvePoints: List<HourlyCurvePoint>,
        val currentHourSnapshot: CurrentHourSnapshot?,
        val emergingSurges: List<EmergingSurgeItem>
    )

    private data class NeuralMetaBundle(
        val isTraining: Boolean,
        val isBootstrapping: Boolean,
        val liveContext: LiveDeviceContext,
        val riskPercent: Int,
        val curve: List<Float>,
        val curvePoints: List<HourlyCurvePoint>,
        val currentHourSnapshot: CurrentHourSnapshot?,
        val emergingSurges: List<EmergingSurgeItem>,
        val attributions: List<com.example.neural.FeatureAttribution>,
        val insights: List<String>
    )
}
