package com.example.domain

import android.content.Context
import com.example.data.cloud.CloudSyncRepository
import com.example.data.local.AccessAchievement
import com.example.data.local.AccessDatabase
import com.example.data.local.AccessPreferences
import com.example.data.local.AccessPrefsSnapshot
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MaterialBadgeTier
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.NeuralPlaceTag
import com.example.data.local.PlatformCategory
import com.example.data.local.ScheduleSource
import com.example.data.local.ScheduleStatus
import com.example.data.local.ScrollScheduleEntity
import com.example.data.local.SculpturalFinish
import com.example.data.local.StrictPeriodEntity
import com.example.data.local.StrictPeriodPreset
import com.example.data.local.TimeVaultEntryEntity
import com.example.data.local.UrgeTelemetryEvent
import com.example.data.local.UserWellbeingStateEntity
import com.example.data.local.VaultEntryType
import com.example.data.local.VaultLotEntity
import com.example.neural.UrgeNeuralNetwork
import com.example.service.CalendarScheduleBridge
import com.example.service.UsageStatsTracker
import com.example.ui.theme.AccessThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.ceil

sealed class ScheduleCreationResult {
    data class Success(
        val schedule: ScrollScheduleEntity,
        val usedVault: Boolean,
        val syncedToCalendar: Boolean
    ) : ScheduleCreationResult()

    data class Error(val message: String) : ScheduleCreationResult()
}

data class FocusLockdownCompletion(
    val completed: Boolean,
    val durationMinutes: Int = 0,
    val vaultBonusMinutes: Int = 0,
    val pointsEarned: Int = 0
)

class AccessRepository(
    private val context: Context,
    private val database: AccessDatabase = AccessDatabase.getInstance(context),
    private val preferences: AccessPreferences = AccessPreferences(context),
    private val cloudSync: CloudSyncRepository = CloudSyncRepository(context)
) {
    private val dao = database.accessDao()
    private val neuralDao = database.neuralDao()

    val appRulesFlow: Flow<List<MonitoredAppRuleEntity>> = dao.observeAppRules()
    val schedulesFlow: Flow<List<ScrollScheduleEntity>> = dao.observeSchedules()
    val dailyRecordsFlow: Flow<List<DailyWellbeingEntity>> = dao.observeDailyRecords()
    val vaultEntriesFlow: Flow<List<TimeVaultEntryEntity>> = dao.observeVaultEntries()
    val vaultLotsFlow: Flow<List<VaultLotEntity>> = dao.observeActiveVaultLots()
    val strictPeriodsFlow: Flow<List<StrictPeriodEntity>> = dao.observeStrictPeriods()
    val userStateFlow: Flow<UserWellbeingStateEntity> = dao.observeUserState().map {
        it ?: UserWellbeingStateEntity()
    }
    val prefsFlow: Flow<AccessPrefsSnapshot> = preferences.prefsFlow

    suspend fun ensureInitialized() {
        val todayKey = dateKeyForOffset(0)
        val existingState = dao.getUserStateSnapshot()
        if (existingState == null) {
            dao.upsertUserState(
                UserWellbeingStateEntity(
                    id = 1,
                    dailyLimitMinutes = 0,
                    vaultBalanceMinutes = 0,
                    currentStreak = 1,
                    longestStreak = 1,
                    streakFreezes = 0,
                    focusPoints = 50,
                    strictModeEnabled = false,
                    unlockedBadgesCsv = MaterialBadgeTier.RAW_STONE.id,
                    lastEvaluatedDateKey = todayKey,
                    claimedAchievementsCsv = "",
                    focusLockdownUntilMs = 0L,
                    focusLockdownDurationMins = 0,
                    completedFocusSessions = 0
                )
            )
        } else if (existingState.lastEvaluatedDateKey != todayKey) {
            evaluateDailyRollover(existingState, todayKey)
        }

        if (dao.getAppRulesSnapshot().isEmpty()) {
            dao.upsertAppRules(defaultMonitoredPlatforms())
        }

        val scheduledToday = computeScheduledMinutesForDate(
            schedules = dao.getSchedulesSnapshot(),
            strictPeriods = dao.getStrictPeriodsSnapshot(),
            dateKey = todayKey
        )

        if (dao.getDailyRecord(todayKey) == null) {
            dao.upsertDailyRecord(
                DailyWellbeingEntity(
                    dateKey = todayKey,
                    dailyLimitMinutes = scheduledToday,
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
            )
        }
        syncDailyAllowanceWithSchedules(todayKey)
        reconcileDuplicateVaultLots()
        purgeExpiredVaultLots()
        settleExpiredWindows()
        checkAndCompleteExpiredFocusLockdown()
        evaluateStrictDayRewards()
    }

    /**
     * Synchronizes stored `dailyLimitMinutes` on both UserWellbeingState and today's DailyWellbeingEntity
     * directly from the active Schedule (or 15m on Strict Lock-In Days).
     * Eliminates the old dual-layer mismatch where Daily Allowance diverged from scheduled time.
     */
    suspend fun syncDailyAllowanceWithSchedules(todayKey: String = dateKeyForOffset(0)): Int {
        val schedules = dao.getSchedulesSnapshot()
        val strictPeriods = dao.getStrictPeriodsSnapshot()
        val scheduledToday = computeScheduledMinutesForDate(schedules, strictPeriods, todayKey)

        val state = dao.getUserStateSnapshot()
        if (state != null && state.dailyLimitMinutes != scheduledToday) {
            dao.upsertUserState(state.copy(dailyLimitMinutes = scheduledToday))
        }
        val todayRecord = dao.getDailyRecord(todayKey)
        if (todayRecord != null && todayRecord.dailyLimitMinutes != scheduledToday) {
            dao.upsertDailyRecord(
                todayRecord.copy(
                    dailyLimitMinutes = scheduledToday,
                    recoveryScore = calculateRecoveryScore(
                        scrolledMinutes = todayRecord.scrolledMinutes,
                        limitMinutes = scheduledToday,
                        blocked = todayRecord.shortFormBlocked + todayRecord.feedsBlocked
                    )
                )
            )
        }
        return scheduledToday
    }

    /**
     * Safe one-pass deduplication that removes any duplicate Vault lots created by earlier concurrent
     * settlement races or double-layer (daily + schedule) banking on the same day.
     */
    private suspend fun reconcileDuplicateVaultLots() {
        settlementMutex.withLock {
            val allLots = dao.getAllVaultLotsSnapshot()
            if (allLots.isEmpty()) return

            val seenLogicalKeys = mutableSetOf<String>()
            val calSettledDates = mutableSetOf<String>()
            val dateRegex = Regex("(\\d{4}-\\d{2}-\\d{2})")

            // Identify dates that already settled through a scheduled window (`lot_cal_...`)
            for (lot in allLots) {
                if (lot.id.startsWith("lot_cal_")) {
                    dateRegex.find(lot.id)?.groupValues?.get(1)?.let { calSettledDates.add(it) }
                }
            }

            var removedAny = false
            for (lot in allLots) {
                // Logical key strips trailing random 5-char UUID suffix from legacy `lot_<entryId>_<5chars>`
                val logicalKey = if (lot.id.startsWith("lot_") && lot.id.length > 10 && lot.id[lot.id.length - 6] == '_') {
                    lot.id.substring(0, lot.id.length - 6)
                } else {
                    lot.id
                }

                val isDoubleLayerDailyLot = (lot.id.startsWith("lot_settle_") || lot.id.startsWith("lot_daily_")) &&
                    dateRegex.find(lot.id)?.groupValues?.get(1)?.let { it in calSettledDates } == true

                if (isDoubleLayerDailyLot || !seenLogicalKeys.add(logicalKey)) {
                    dao.deleteVaultLotById(lot.id)
                    removedAny = true
                }
            }

            if (removedAny) {
                val activeSum = dao.getAllVaultLotsSnapshot().sumOf { it.remainingMinutes.coerceAtLeast(0) }
                val state = dao.getUserStateSnapshot()
                if (state != null && state.vaultBalanceMinutes != activeSum) {
                    dao.upsertUserState(state.copy(vaultBalanceMinutes = activeSum))
                }
            }
        }
    }

    /**
     * Purges any saved Time Vault lots whose 7-day life has elapsed.
     * Permanent reward lots (`expiresAtMs == null`, from achievements / Focus Dial / Strict Days) NEVER expire.
     * Returns total expired minutes removed.
     */
    suspend fun purgeExpiredVaultLots(nowMs: Long = System.currentTimeMillis()): Int {
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val lots = dao.getAllVaultLotsSnapshot()

        // Seamless upgrade migration: if pre-v4 balance existed with no lots yet, seed as a 7-day saved lot
        if (lots.isEmpty() && state.vaultBalanceMinutes > 0) {
            dao.upsertVaultLot(
                VaultLotEntity(
                    id = "migrated_${UUID.randomUUID().toString().take(8)}",
                    originalMinutes = state.vaultBalanceMinutes,
                    remainingMinutes = state.vaultBalanceMinutes,
                    createdAtMs = nowMs,
                    expiresAtMs = nowMs + VAULT_SAVINGS_LIFETIME_MS,
                    isReward = false,
                    sourceLabel = "Carried over saved minutes"
                )
            )
            return 0
        }

        var expiredTotal = 0
        val updatedLots = mutableListOf<VaultLotEntity>()
        for (lot in lots) {
            if (!lot.isReward && lot.expiresAtMs != null && lot.expiresAtMs <= nowMs && lot.remainingMinutes > 0) {
                expiredTotal += lot.remainingMinutes
                updatedLots.add(lot.copy(remainingMinutes = 0))
            }
        }
        if (updatedLots.isNotEmpty()) {
            dao.upsertVaultLots(updatedLots)
            dao.deleteEmptyVaultLots()
        }

        val activeSum = dao.getAllVaultLotsSnapshot().sumOf { it.remainingMinutes.coerceAtLeast(0) }
        if (expiredTotal > 0) {
            dao.upsertVaultEntry(
                TimeVaultEntryEntity(
                    id = "exp_${UUID.randomUUID().toString().take(8)}",
                    entryType = VaultEntryType.EXPIRED_SAVINGS.name,
                    deltaMinutes = -expiredTotal,
                    note = "${expiredTotal}m of saved scroll time expired after 7 days",
                    eventEpochMs = nowMs
                )
            )
        }
        if (state.vaultBalanceMinutes != activeSum) {
            dao.upsertUserState(state.copy(vaultBalanceMinutes = activeSum))
        }
        return expiredTotal
    }

    /**
     * Deposits minutes into the Time Vault as a discrete, strictly idempotent FIFO lot.
     * - Deterministic lot ID (`lot_$entryId`) + `getVaultEntryById(entryId)` check guarantees
     *   the same schedule window, Strict Day, or achievement can NEVER be double-credited.
     * - `isReward = false` -> Saved scroll minutes with strict 7-day expiry (`nowMs + 7d`).
     * - `isReward = true`  -> Permanent reward (achievements, Strict Days +20m, Dial 60m+ bonus) with `expiresAtMs = null`.
     */
    private suspend fun depositVaultLot(
        minutes: Int,
        isReward: Boolean,
        entryId: String,
        entryType: VaultEntryType,
        note: String,
        nowMs: Long,
        bonusPoints: Int = 0,
        alsoAddReclaimedToday: Boolean = false
    ): Int {
        if (minutes <= 0) return 0
        // Strict idempotency: never double-deposit the same ledger event
        if (dao.getVaultEntryById(entryId) != null) {
            return dao.getUserStateSnapshot()?.vaultBalanceMinutes ?: 0
        }
        purgeExpiredVaultLots(nowMs)

        val lot = VaultLotEntity(
            id = "lot_$entryId",
            originalMinutes = minutes,
            remainingMinutes = minutes,
            createdAtMs = nowMs,
            expiresAtMs = if (isReward) null else nowMs + VAULT_SAVINGS_LIFETIME_MS,
            isReward = isReward,
            sourceLabel = note.take(90)
        )
        dao.upsertVaultLot(lot)

        val activeSum = dao.getAllVaultLotsSnapshot().sumOf { it.remainingMinutes.coerceAtLeast(0) }
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val nextPoints = state.focusPoints + bonusPoints
        val badges = computeUnlockedBadges(state.currentStreak, activeSum)

        dao.upsertUserState(
            state.copy(
                vaultBalanceMinutes = activeSum,
                focusPoints = nextPoints,
                unlockedBadgesCsv = badges
            )
        )
        dao.upsertVaultEntry(
            TimeVaultEntryEntity(
                id = entryId,
                entryType = entryType.name,
                deltaMinutes = minutes,
                note = note.take(195),
                eventEpochMs = nowMs
            )
        )
        if (alsoAddReclaimedToday) {
            val todayKey = dateKeyForOffset(0)
            dao.getDailyRecord(todayKey)?.let { today ->
                dao.upsertDailyRecord(
                    today.copy(reclaimedMinutes = today.reclaimedMinutes + minutes)
                )
            }
        }
        return activeSum
    }

    /**
     * Deducts Vault minutes strictly FIFO:
     * 1) Expiring saved lots FIRST (soonest `expiresAtMs` first)
     * 2) Permanent reward lots LAST (oldest `createdAtMs` first)
     */
    private suspend fun deductVaultMinutesFifo(minutesToDeduct: Int, nowMs: Long): Boolean {
        if (minutesToDeduct <= 0) return true
        purgeExpiredVaultLots(nowMs)

        val activeLots = dao.getAllVaultLotsSnapshot()
            .filter { it.remainingMinutes > 0 }
            .sortedWith(
                compareBy<VaultLotEntity>(
                    { if (it.expiresAtMs != null) 0 else 1 },
                    { it.expiresAtMs ?: Long.MAX_VALUE },
                    { it.createdAtMs }
                )
            )
        val totalAvailable = activeLots.sumOf { it.remainingMinutes }
        if (totalAvailable < minutesToDeduct) return false

        var remaining = minutesToDeduct
        val modified = mutableListOf<VaultLotEntity>()
        for (lot in activeLots) {
            if (remaining <= 0) break
            val take = minOf(lot.remainingMinutes, remaining)
            modified.add(lot.copy(remainingMinutes = lot.remainingMinutes - take))
            remaining -= take
        }
        if (modified.isNotEmpty()) {
            dao.upsertVaultLots(modified)
            dao.deleteEmptyVaultLots()
        }

        val newBalance = dao.getAllVaultLotsSnapshot().sumOf { it.remainingMinutes.coerceAtLeast(0) }
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        dao.upsertUserState(state.copy(vaultBalanceMinutes = newBalance))
        return true
    }

    /**
     * Evaluates yesterday's Focus Streak cleanly without double-banking Vault minutes.
     * Unused scroll minutes are exclusively banked when each scheduled window settles.
     */
    private suspend fun evaluateDailyRollover(
        state: UserWellbeingStateEntity,
        todayKey: String
    ) {
        val now = System.currentTimeMillis()
        purgeExpiredVaultLots(now)

        val yesterdayKey = dateKeyForOffset(-1)
        val yesterday = dao.getDailyRecord(yesterdayKey)
        val yesterdayScheduled = computeScheduledMinutesForDate(
            schedules = dao.getSchedulesSnapshot(),
            strictPeriods = dao.getStrictPeriodsSnapshot(),
            dateKey = yesterdayKey
        )
        var nextStreak = state.currentStreak
        var nextLongest = state.longestStreak
        var nextFreezes = state.streakFreezes
        var nextPoints = state.focusPoints

        val autoFreezeEnabled = preferences.prefsFlow.first().autoFreezeEnabled

        if (yesterday != null && !yesterday.settled) {
            val effectiveLimit = if (yesterdayScheduled > 0) yesterdayScheduled else yesterday.dailyLimitMinutes
            val exceeded = effectiveLimit > 0 && yesterday.scrolledMinutes > effectiveLimit
            if (exceeded) {
                if (autoFreezeEnabled && nextFreezes > 0) {
                    nextFreezes -= 1
                    dao.upsertVaultEntry(
                        TimeVaultEntryEntity(
                            id = "freeze_used_$yesterdayKey",
                            entryType = VaultEntryType.REDEEM_STREAK_FREEZE.name,
                            deltaMinutes = 0,
                            note = "Streak Freeze shielded your $nextStreak-day streak",
                            eventEpochMs = now
                        )
                    )
                } else {
                    nextStreak = 1
                }
            } else {
                nextStreak += 1
                nextLongest = maxOf(nextLongest, nextStreak)
                nextPoints += 25
            }
            dao.upsertDailyRecord(yesterday.copy(settled = true, dailyLimitMinutes = effectiveLimit))
        }

        val freshState = dao.getUserStateSnapshot() ?: state
        val badges = computeUnlockedBadges(nextStreak, freshState.vaultBalanceMinutes)
        dao.upsertUserState(
            freshState.copy(
                currentStreak = nextStreak,
                longestStreak = nextLongest,
                streakFreezes = nextFreezes,
                focusPoints = maxOf(freshState.focusPoints, nextPoints),
                unlockedBadgesCsv = badges,
                lastEvaluatedDateKey = todayKey
            )
        )
    }

    /**
     * Checks active Strict Lock-In Days (only on or after the day the period was created!)
     * and credits +20m PERMANENT Vault bonus once per Strict Day.
     */
    suspend fun evaluateStrictDayRewards(): Int = settlementMutex.withLock {
        val periods = dao.getStrictPeriodsSnapshot()
        if (periods.isEmpty()) return@withLock 0
        val now = System.currentTimeMillis()
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        var creditedTotal = 0

        for (offset in -6..0) {
            val key = dateKeyForOffset(offset)
            val matching = periods.firstOrNull { period ->
                val createdKey = dateFmt.format(Date(period.createdAtMs))
                key in period.startDateKey..period.endDateKey && key >= createdKey
            } ?: continue
            val existingDay = dao.getDailyRecord(key)
            if (existingDay?.strictRewardCredited == true) continue

            val dayRecord = existingDay ?: DailyWellbeingEntity(
                dateKey = key,
                dailyLimitMinutes = STRICT_DAY_ALLOWANCE_MINUTES,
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
            dao.upsertDailyRecord(
                dayRecord.copy(
                    dailyLimitMinutes = STRICT_DAY_ALLOWANCE_MINUTES,
                    strictRewardCredited = true,
                    reclaimedMinutes = dayRecord.reclaimedMinutes + STRICT_DAY_VAULT_REWARD_MINS
                )
            )
            depositVaultLot(
                minutes = STRICT_DAY_VAULT_REWARD_MINS,
                isReward = true,
                entryId = "strict_day_$key",
                entryType = VaultEntryType.DEPOSIT_STRICT_DAY,
                note = "Strict Lock-In Day (${matching.label} • $key): +${STRICT_DAY_VAULT_REWARD_MINS}m permanent",
                nowMs = now,
                bonusPoints = 50
            )
            creditedTotal += STRICT_DAY_VAULT_REWARD_MINS
        }
        return@withLock creditedTotal
    }

    suspend fun isStrictDayActiveToday(): Boolean {
        val todayKey = dateKeyForOffset(0)
        return dao.getStrictPeriodsSnapshot().any { todayKey in it.startDateKey..it.endDateKey }
    }

    suspend fun createStrictPeriod(
        label: String,
        startDateKey: String,
        endDateKey: String,
        preset: StrictPeriodPreset,
        writeToCalendarApp: Boolean
    ): Result<StrictPeriodEntity> {
        if (endDateKey < startDateKey) {
            return Result.failure(IllegalArgumentException("End date must be on or after start date."))
        }
        val cleanLabel = label.trim().ifBlank { preset.label }.take(40)
        val calEventId = if (writeToCalendarApp && CalendarScheduleBridge.hasCalendarPermissions(context)) {
            CalendarScheduleBridge.insertStrictPeriodEvent(
                context = context,
                label = cleanLabel,
                startDateKey = startDateKey,
                endDateKey = endDateKey
            )
        } else {
            -1L
        }
        val period = StrictPeriodEntity(
            id = "strict_${UUID.randomUUID().toString().take(8)}",
            label = cleanLabel,
            startDateKey = startDateKey,
            endDateKey = endDateKey,
            presetType = preset.name,
            calendarEventId = calEventId,
            createdAtMs = System.currentTimeMillis()
        )
        dao.upsertStrictPeriod(period)
        syncDailyAllowanceWithSchedules()
        evaluateStrictDayRewards()
        return Result.success(period)
    }

    suspend fun deleteStrictPeriod(periodId: String) {
        val existing = dao.getStrictPeriodById(periodId)
        if (existing != null && existing.calendarEventId > 0L) {
            CalendarScheduleBridge.deleteScheduleEvent(context, existing.calendarEventId)
        }
        dao.deleteStrictPeriod(periodId)
        syncDailyAllowanceWithSchedules()
    }

    /**
     * Impulse Borrow Pop-up Engine (2× Credit-Card Interest):
     * Allows borrowing 2m, 5m, 10m, or 15m immediately when a scheduled window is closed,
     * deducting DOUBLE (`4m`, `10m`, `20m`, `30m`) FIFO from the Time Vault!
     * Blocked completely on Strict Lock-In Days or during Focus Lockdown.
     */
    suspend fun borrowImpulseMinutes(
        targetPackage: String,
        targetName: String,
        grantedMinutes: Int
    ): Result<ScrollScheduleEntity> {
        val clamped = grantedMinutes.coerceIn(2, 15)
        val vaultCost = clamped * IMPULSE_INTEREST_MULTIPLIER
        val now = System.currentTimeMillis()

        purgeExpiredVaultLots(now)
        if (isStrictDayActiveToday()) {
            return Result.failure(
                IllegalStateException("Time Vault is locked on Strict Lock-In Days — only your 15m shared allowance is available.")
            )
        }
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        if (state.focusLockdownUntilMs > now) {
            return Result.failure(
                IllegalStateException("Focus Lockdown is active — end it on Shield before borrowing Vault time.")
            )
        }
        if (state.vaultBalanceMinutes < vaultCost) {
            return Result.failure(
                IllegalStateException("Need ${vaultCost}m in Vault (2× interest for ${clamped}m pass; ${state.vaultBalanceMinutes}m saved).")
            )
        }

        val deducted = deductVaultMinutesFifo(vaultCost, now)
        if (!deducted) {
            return Result.failure(IllegalStateException("Insufficient Vault balance for 2× borrow."))
        }

        val calNow = Calendar.getInstance().apply { timeInMillis = now }
        val nowMin = calNow.get(Calendar.HOUR_OF_DAY) * 60 + calNow.get(Calendar.MINUTE)
        val endMin = (nowMin + clamped) % 1440

        val schedule = ScrollScheduleEntity(
            id = "imp_${UUID.randomUUID().toString().take(8)}",
            targetPackage = targetPackage,
            targetName = targetName,
            category = PlatformCategory.SHORT_FORM.name,
            startEpochMs = now,
            durationMinutes = clamped,
            source = ScheduleSource.TIME_VAULT.name,
            status = ScheduleStatus.ACTIVE.name,
            bankedMinutes = 0,
            createdAtMs = now,
            startMinuteOfDay = nowMin,
            endMinuteOfDay = endMin,
            daysOfWeekMask = 0,
            usedShortFormSeconds = 0,
            calendarEventId = -1L,
            lastSettledDateKey = ""
        )
        dao.upsertSchedule(schedule)
        dao.upsertVaultEntry(
            TimeVaultEntryEntity(
                id = "imp_wd_${UUID.randomUUID().toString().take(8)}",
                entryType = VaultEntryType.WITHDRAW_IMPULSE_2X.name,
                deltaMinutes = -vaultCost,
                note = "Impulse borrow: ${clamped}m on $targetName (2× interest = -${vaultCost}m Vault)",
                eventEpochMs = now
            )
        )
        clearStalePlatformLockdownForTarget(targetPackage, now)
        return Result.success(schedule)
    }

    /**
     * Single-layer, mutex-guarded schedule window settlement.
     * Invariant: total DAILY_ALLOWANCE savings banked on `todayKey` can NEVER exceed
     * `(mergedScheduledMinutesToday - usedShortFormTodayMins)`, and Strict Lock-In Days
     * never bank regular scheduled windows (they already award +20m permanent Vault).
     */
    suspend fun settleExpiredWindows(): Int = settlementMutex.withLock {
        val now = System.currentTimeMillis()
        purgeExpiredVaultLots(now)
        val todayKey = dateKeyForOffset(0)
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val nowMinuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val schedules = dao.getSchedulesSnapshot()
        val strictPeriods = dao.getStrictPeriodsSnapshot()
        val isStrictToday = strictPeriods.any { todayKey in it.startDateKey..it.endDateKey }
        val scheduledUnionToday = if (isStrictToday) 0 else computeScheduledMinutesForDate(schedules, emptyList(), todayKey)
        val todayRec = dao.getDailyRecord(todayKey)
        val todayUsedMins = maxOf(
            todayRec?.scrolledMinutes ?: 0,
            ceil((todayRec?.shortFormSecondsTracked ?: 0) / 60.0).toInt()
        )
        var alreadyBankedTodayFromSchedules = schedules
            .filter { it.source == ScheduleSource.DAILY_ALLOWANCE.name && it.lastSettledDateKey == todayKey }
            .sumOf { it.bankedMinutes.coerceAtLeast(0) }

        var totalNewlyBanked = 0

        for (sched in schedules) {
            if (sched.daysOfWeekMask != 0) {
                val activeToday = CalendarScheduleBridge.isTodayIncludedInMask(sched.daysOfWeekMask, now)
                val alreadySettledToday = sched.lastSettledDateKey == todayKey
                val windowEndedToday = nowMinuteOfDay >= sched.endMinuteOfDay
                if (activeToday && !alreadySettledToday && windowEndedToday) {
                    val savedMins = if (isStrictToday) {
                        0
                    } else {
                        val rawBankable = effectiveBankableMinutesForScheduleOnDate(sched, todayKey)
                        val remainingDailyCap = (scheduledUnionToday - todayUsedMins - alreadyBankedTodayFromSchedules)
                            .coerceAtLeast(0)
                        minOf(rawBankable, remainingDailyCap)
                    }

                    dao.upsertSchedule(
                        sched.copy(
                            lastSettledDateKey = todayKey,
                            bankedMinutes = savedMins
                        )
                    )
                    if (savedMins > 0) {
                        val usedSec = if (sched.lastActiveDateKey == todayKey) sched.usedShortFormSeconds else 0
                        val usedMins = ceil(usedSec / 60.0).toInt().coerceIn(0, sched.durationMinutes)
                        depositVaultLot(
                            minutes = savedMins,
                            isReward = false,
                            entryId = "cal_${sched.id}_$todayKey",
                            entryType = VaultEntryType.DEPOSIT_DAILY_SAVINGS,
                            note = "${sched.targetName} (${CalendarScheduleBridge.formatMinuteOfDay(sched.startMinuteOfDay)}–${CalendarScheduleBridge.formatMinuteOfDay(sched.endMinuteOfDay)}): used ${usedMins}m -> +${savedMins}m saved (7d)",
                            nowMs = now,
                            bonusPoints = savedMins * 2,
                            alsoAddReclaimedToday = true
                        )
                        alreadyBankedTodayFromSchedules += savedMins
                        totalNewlyBanked += savedMins
                    }
                }
            } else {
                if (sched.status == ScheduleStatus.COMPLETED.name || sched.status == ScheduleStatus.ENDED_EARLY.name) {
                    continue
                }
                val endMs = sched.startEpochMs + sched.durationMinutes * 60_000L
                if (now >= endMs) {
                    val usedMins = ceil(sched.usedShortFormSeconds / 60.0).toInt().coerceIn(0, sched.durationMinutes)
                    val isImpulseBorrow = sched.id.startsWith("imp_")
                    val isVaultSpend = sched.source == ScheduleSource.TIME_VAULT.name
                    val schedDateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(sched.startEpochMs))

                    val savedMins = when {
                        isImpulseBorrow -> 0
                        isVaultSpend -> (sched.durationMinutes - usedMins).coerceAtLeast(0)
                        isStrictToday || schedDateKey != todayKey -> 0
                        else -> {
                            val rawBankable = effectiveBankableMinutesForScheduleOnDate(sched, todayKey)
                            val remainingDailyCap = (scheduledUnionToday - todayUsedMins - alreadyBankedTodayFromSchedules)
                                .coerceAtLeast(0)
                            minOf(rawBankable, remainingDailyCap)
                        }
                    }

                    dao.upsertSchedule(
                        sched.copy(
                            status = if (savedMins > 0) ScheduleStatus.ENDED_EARLY.name else ScheduleStatus.COMPLETED.name,
                            bankedMinutes = savedMins,
                            lastSettledDateKey = todayKey
                        )
                    )
                    if (savedMins > 0) {
                        depositVaultLot(
                            minutes = savedMins,
                            isReward = false,
                            entryId = "win_${sched.id}",
                            entryType = VaultEntryType.DEPOSIT_EARLY_END,
                            note = if (isVaultSpend) {
                                "${sched.targetName} Vault pass ended: used ${usedMins}m -> +${savedMins}m refunded (7d)"
                            } else {
                                "${sched.targetName} window ended: used ${usedMins}m -> +${savedMins}m saved (7d)"
                            },
                            nowMs = now,
                            bonusPoints = if (isVaultSpend) 0 else savedMins * 2,
                            alsoAddReclaimedToday = !isVaultSpend
                        )
                        if (!isVaultSpend) {
                            alreadyBankedTodayFromSchedules += savedMins
                        }
                        totalNewlyBanked += savedMins
                    }
                }
            }
        }
        return@withLock totalNewlyBanked
    }

    suspend fun syncFromDeviceCalendar(): Int {
        var syncedCount = 0
        val now = System.currentTimeMillis()
        val todayKey = dateKeyForOffset(0)
        val calNow = Calendar.getInstance().apply { timeInMillis = now }
        val nowMinuteOfDay = calNow.get(Calendar.HOUR_OF_DAY) * 60 + calNow.get(Calendar.MINUTE)

        // 1. Sync #AccessScroll windows (never retroactively bank past Calendar events!)
        val imported = CalendarScheduleBridge.queryAccessEventsFromCalendar(context)
        if (imported.isNotEmpty()) {
            val existingSchedules = dao.getSchedulesSnapshot()
            for (ev in imported) {
                val match = existingSchedules.firstOrNull { it.calendarEventId == ev.eventId }
                if (match != null) {
                    if (match.startMinuteOfDay != ev.startMinuteOfDay ||
                        match.endMinuteOfDay != ev.endMinuteOfDay ||
                        match.durationMinutes != ev.durationMinutes ||
                        match.daysOfWeekMask != ev.daysOfWeekMask
                    ) {
                        dao.upsertSchedule(
                            match.copy(
                                startEpochMs = ev.startEpochMs,
                                startMinuteOfDay = ev.startMinuteOfDay,
                                endMinuteOfDay = ev.endMinuteOfDay,
                                durationMinutes = ev.durationMinutes,
                                daysOfWeekMask = ev.daysOfWeekMask
                            )
                        )
                        syncedCount++
                    }
                } else {
                    val targetName = ev.title
                        .removePrefix("Access Scroll • ")
                        .removePrefix("Access Scroll - ")
                        .ifBlank { "All Reels & Shorts" }
                        .take(50)
                    val targetPkg = inferPackageFromTitle(targetName)
                    val isPastOneTime = ev.daysOfWeekMask == 0 && ev.endEpochMs <= now
                    val isEndedTodayRecurring = ev.daysOfWeekMask != 0 &&
                        CalendarScheduleBridge.isTodayIncludedInMask(ev.daysOfWeekMask, now) &&
                        nowMinuteOfDay >= ev.endMinuteOfDay

                    val schedule = ScrollScheduleEntity(
                        id = "cal_evt_${ev.eventId}",
                        targetPackage = targetPkg,
                        targetName = targetName,
                        category = PlatformCategory.SHORT_FORM.name,
                        startEpochMs = ev.startEpochMs,
                        durationMinutes = ev.durationMinutes,
                        source = ScheduleSource.DAILY_ALLOWANCE.name,
                        status = if (isPastOneTime) ScheduleStatus.COMPLETED.name else ScheduleStatus.UPCOMING.name,
                        bankedMinutes = 0,
                        createdAtMs = now,
                        startMinuteOfDay = ev.startMinuteOfDay,
                        endMinuteOfDay = ev.endMinuteOfDay,
                        daysOfWeekMask = ev.daysOfWeekMask,
                        usedShortFormSeconds = 0,
                        calendarEventId = ev.eventId,
                        lastSettledDateKey = if (isPastOneTime || isEndedTodayRecurring) todayKey else ""
                    )
                    dao.upsertSchedule(schedule)
                    syncedCount++
                }
            }
        }

        // 2. Sync #AccessStrict Lock-In periods
        val importedStrict = CalendarScheduleBridge.queryStrictPeriodsFromCalendar(context)
        if (importedStrict.isNotEmpty()) {
            val existingPeriods = dao.getStrictPeriodsSnapshot()
            for (sp in importedStrict) {
                val match = existingPeriods.firstOrNull { it.calendarEventId == sp.eventId }
                if (match != null) {
                    if (match.startDateKey != sp.startDateKey || match.endDateKey != sp.endDateKey || match.label != sp.label) {
                        dao.upsertStrictPeriod(
                            match.copy(
                                label = sp.label,
                                startDateKey = sp.startDateKey,
                                endDateKey = sp.endDateKey
                            )
                        )
                        syncedCount++
                    }
                } else {
                    dao.upsertStrictPeriod(
                        StrictPeriodEntity(
                            id = "cal_strict_${sp.eventId}",
                            label = sp.label,
                            startDateKey = sp.startDateKey,
                            endDateKey = sp.endDateKey,
                            presetType = StrictPeriodPreset.CUSTOM.name,
                            calendarEventId = sp.eventId,
                            createdAtMs = now
                        )
                    )
                    syncedCount++
                }
            }
            evaluateStrictDayRewards()
        }

        syncDailyAllowanceWithSchedules(todayKey)
        return syncedCount
    }

    suspend fun syncRealDeviceUsage() {
        val todayKey = dateKeyForOffset(0)
        syncDailyAllowanceWithSchedules(todayKey)
        purgeExpiredVaultLots()
        settleExpiredWindows()
        evaluateStrictDayRewards()
        val rules = dao.getAppRulesSnapshot()
        if (rules.isEmpty()) return
        val usageMap = UsageStatsTracker.queryTodayUsageMinutes(
            context = context,
            packages = rules.map { it.packageName }.toSet()
        )
        val totalDeviceAppMins = usageMap.values.sum()
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val existing = dao.getDailyRecord(todayKey)
        val trackedShortMins = ((existing?.shortFormSecondsTracked ?: 0) + 30) / 60
        val strictUsedMins = ((existing?.strictDayUsedSeconds ?: 0) + 30) / 60
        val bestScrolledMins = maxOf(trackedShortMins, strictUsedMins, totalDeviceAppMins)
        if (existing != null && bestScrolledMins > existing.scrolledMinutes) {
            dao.upsertDailyRecord(
                existing.copy(
                    dailyLimitMinutes = state.dailyLimitMinutes,
                    scrolledMinutes = bestScrolledMins,
                    recoveryScore = calculateRecoveryScore(
                        scrolledMinutes = bestScrolledMins,
                        limitMinutes = state.dailyLimitMinutes,
                        blocked = existing.shortFormBlocked + existing.feedsBlocked
                    )
                )
            )
        }
    }

    suspend fun togglePlatformShield(packageName: String) {
        val rule = dao.getAppRule(packageName) ?: return
        dao.upsertAppRule(
            rule.copy(
                shieldEnabled = !rule.shieldEnabled,
                strictLockdown = if (rule.shieldEnabled) false else rule.strictLockdown,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun togglePlatformStrictLockdown(packageName: String) {
        val rule = dao.getAppRule(packageName) ?: return
        val nextLockdown = !rule.strictLockdown
        dao.upsertAppRule(
            rule.copy(
                shieldEnabled = if (nextLockdown) true else rule.shieldEnabled,
                strictLockdown = nextLockdown,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun toggleGlobalStrictMode() {
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val nextStrict = !state.strictModeEnabled
        dao.upsertUserState(state.copy(strictModeEnabled = nextStrict))
        val rules = dao.getAppRulesSnapshot().map { rule ->
            rule.copy(
                strictLockdown = if (rule.shieldEnabled) nextStrict else false,
                updatedAtMs = System.currentTimeMillis()
            )
        }
        dao.upsertAppRules(rules)
    }

    suspend fun startFocusLockdown(durationMinutes: Int) {
        val clamped = durationMinutes.coerceIn(15, 240)
        val now = System.currentTimeMillis()
        val untilMs = now + clamped * 60_000L
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        dao.upsertUserState(
            state.copy(
                strictModeEnabled = true,
                focusLockdownUntilMs = untilMs,
                focusLockdownDurationMins = clamped
            )
        )
        val rules = dao.getAppRulesSnapshot().map { rule ->
            rule.copy(
                strictLockdown = if (rule.shieldEnabled) true else false,
                updatedAtMs = now
            )
        }
        dao.upsertAppRules(rules)
    }

    suspend fun checkAndCompleteExpiredFocusLockdown(): FocusLockdownCompletion = settlementMutex.withLock {
        val state = dao.getUserStateSnapshot() ?: return@withLock FocusLockdownCompletion(false)
        val now = System.currentTimeMillis()
        val lockdownUntil = state.focusLockdownUntilMs
        if (lockdownUntil <= 0L || now < lockdownUntil) {
            return@withLock FocusLockdownCompletion(false)
        }
        val dur = state.focusLockdownDurationMins.coerceAtLeast(15)
        val pointsEarned = dur * 3
        val vaultBonus = if (dur >= 60) 15 else 0

        dao.upsertUserState(
            state.copy(
                strictModeEnabled = false,
                focusLockdownUntilMs = 0L,
                focusLockdownDurationMins = 0,
                completedFocusSessions = state.completedFocusSessions + 1,
                focusPoints = state.focusPoints + pointsEarned
            )
        )
        val rules = dao.getAppRulesSnapshot().map {
            it.copy(strictLockdown = false, updatedAtMs = now)
        }
        dao.upsertAppRules(rules)

        if (vaultBonus > 0) {
            depositVaultLot(
                minutes = vaultBonus,
                isReward = true,
                entryId = "focus_$lockdownUntil",
                entryType = VaultEntryType.DEPOSIT_REWARD,
                note = "Focus Lockdown (${dur}m) complete: +${vaultBonus}m permanent reward",
                nowMs = now
            )
        }

        val todayKey = dateKeyForOffset(0)
        dao.getDailyRecord(todayKey)?.let { today ->
            dao.upsertDailyRecord(
                today.copy(reclaimedMinutes = today.reclaimedMinutes + dur)
            )
        }

        return@withLock FocusLockdownCompletion(
            completed = true,
            durationMinutes = dur,
            vaultBonusMinutes = vaultBonus,
            pointsEarned = pointsEarned
        )
    }

    suspend fun cancelFocusLockdownEarly() {
        val now = System.currentTimeMillis()
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        dao.upsertUserState(
            state.copy(
                strictModeEnabled = false,
                focusLockdownUntilMs = 0L,
                focusLockdownDurationMins = 0
            )
        )
        val rules = dao.getAppRulesSnapshot().map {
            it.copy(strictLockdown = false, updatedAtMs = now)
        }
        dao.upsertAppRules(rules)
    }

    suspend fun recordShieldInterception(packageName: String) {
        val now = System.currentTimeMillis()
        val rule = dao.getAppRule(packageName) ?: return
        dao.upsertAppRule(
            rule.copy(
                blockedCount = rule.blockedCount + 1,
                updatedAtMs = now
            )
        )
        val todayKey = dateKeyForOffset(0)
        val existing = dao.getDailyRecord(todayKey)
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val isShortForm = rule.category == PlatformCategory.SHORT_FORM.name
        val nextRecord = if (existing != null) {
            existing.copy(
                shortFormBlocked = existing.shortFormBlocked + if (isShortForm) 1 else 0,
                feedsBlocked = existing.feedsBlocked + if (!isShortForm) 1 else 0,
                reclaimedMinutes = existing.reclaimedMinutes + 4,
                urgeSpikes = existing.urgeSpikes + 1,
                recoveryScore = (existing.recoveryScore + 1).coerceAtMost(100)
            )
        } else {
            DailyWellbeingEntity(
                dateKey = todayKey,
                dailyLimitMinutes = state.dailyLimitMinutes,
                scrolledMinutes = 0,
                reclaimedMinutes = 4,
                shortFormBlocked = if (isShortForm) 1 else 0,
                feedsBlocked = if (!isShortForm) 1 else 0,
                urgeSpikes = 1,
                recoveryScore = 94,
                settled = false,
                shortFormSecondsTracked = 0
            )
        }
        dao.upsertDailyRecord(nextRecord)
        dao.upsertUserState(state.copy(focusPoints = state.focusPoints + 10))
    }

    suspend fun createCalendarSchedule(
        targetPackage: String,
        targetName: String,
        category: String,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        daysOfWeekMask: Int,
        spendFromVault: Boolean,
        writeToCalendarApp: Boolean,
        startNow: Boolean = false
    ): ScheduleCreationResult {
        val now = System.currentTimeMillis()
        purgeExpiredVaultLots(now)

        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val todayKey = dateKeyForOffset(0)
        val calNow = Calendar.getInstance().apply { timeInMillis = now }
        val nowMinuteOfDay = calNow.get(Calendar.HOUR_OF_DAY) * 60 + calNow.get(Calendar.MINUTE)

        val minDuration = if (spendFromVault) 1 else 5
        val rawDuration = endMinuteOfDay - startMinuteOfDay
        if (rawDuration < minDuration || rawDuration > 480) {
            return ScheduleCreationResult.Error(
                if (spendFromVault) "Choose between 1m and 8h from your Time Vault."
                else "End time must be at least 5 minutes after start time."
            )
        }
        val durationMinutes = rawDuration.coerceIn(minDuration, 480)

        if (spendFromVault) {
            if (isStrictDayActiveToday()) {
                return ScheduleCreationResult.Error(
                    "Time Vault is locked during Strict Lock-In Days — only your 15m unscheduled pool is allowed."
                )
            }
            if (state.vaultBalanceMinutes < durationMinutes) {
                return ScheduleCreationResult.Error(
                    "Need ${durationMinutes}m in Time Vault (${state.vaultBalanceMinutes}m saved)."
                )
            }
            if (state.focusLockdownUntilMs > now && startNow) {
                return ScheduleCreationResult.Error(
                    "Focus Lockdown is active right now — end it on Shield or schedule for later."
                )
            }
        }

        val effectiveMask = if (spendFromVault) 0 else daysOfWeekMask
        val effectiveStartMin = if (spendFromVault && startNow) nowMinuteOfDay else (startMinuteOfDay % 1440)
        val effectiveEndMin = if (spendFromVault) {
            (effectiveStartMin + durationMinutes) % 1440
        } else {
            endMinuteOfDay
        }
        val startEpochMs = if (spendFromVault && startNow) {
            now
        } else {
            computeStartEpochMs(effectiveStartMin, effectiveMask, now)
        }
        val isImmediateActive = spendFromVault && (startNow || startEpochMs <= now + 30_000L)

        val calTitle = "Access Scroll • $targetName"
        val calendarEventId = if (writeToCalendarApp && CalendarScheduleBridge.hasCalendarPermissions(context)) {
            CalendarScheduleBridge.insertScheduleEvent(
                context = context,
                title = calTitle,
                targetName = targetName,
                startEpochMs = startEpochMs,
                durationMinutes = durationMinutes,
                daysOfWeekMask = effectiveMask,
                isVaultFunded = spendFromVault
            )
        } else {
            -1L
        }

        val initialSettledDateKey = if (effectiveMask != 0 &&
            CalendarScheduleBridge.isTodayIncludedInMask(effectiveMask, now) &&
            nowMinuteOfDay >= effectiveEndMin
        ) {
            todayKey
        } else {
            ""
        }

        if (spendFromVault) {
            val ok = deductVaultMinutesFifo(durationMinutes, now)
            if (!ok) {
                return ScheduleCreationResult.Error("Insufficient Time Vault minutes.")
            }
        }

        val schedule = ScrollScheduleEntity(
            id = "sched_${UUID.randomUUID().toString().take(10)}",
            targetPackage = targetPackage,
            targetName = targetName,
            category = category,
            startEpochMs = startEpochMs,
            durationMinutes = durationMinutes,
            source = if (spendFromVault) ScheduleSource.TIME_VAULT.name else ScheduleSource.DAILY_ALLOWANCE.name,
            status = if (isImmediateActive) ScheduleStatus.ACTIVE.name else ScheduleStatus.UPCOMING.name,
            bankedMinutes = 0,
            createdAtMs = now,
            startMinuteOfDay = effectiveStartMin,
            endMinuteOfDay = effectiveEndMin,
            daysOfWeekMask = effectiveMask,
            usedShortFormSeconds = 0,
            calendarEventId = calendarEventId,
            lastSettledDateKey = initialSettledDateKey
        )
        dao.upsertSchedule(schedule)

        if (spendFromVault) {
            val timeRangeLabel = if (isImmediateActive) {
                "Active now • ${durationMinutes}m"
            } else {
                "${CalendarScheduleBridge.formatMinuteOfDay(effectiveStartMin)}–${CalendarScheduleBridge.formatMinuteOfDay(effectiveEndMin)}"
            }
            dao.upsertVaultEntry(
                TimeVaultEntryEntity(
                    id = "withdraw_${UUID.randomUUID().toString().take(8)}",
                    entryType = VaultEntryType.WITHDRAW_SCHEDULE.name,
                    deltaMinutes = -durationMinutes,
                    note = "Vault spend: $targetName ($timeRangeLabel)",
                    eventEpochMs = now
                )
            )
            if (isImmediateActive && state.focusLockdownUntilMs <= now) {
                clearStalePlatformLockdownForTarget(targetPackage, now)
            }
        } else {
            syncDailyAllowanceWithSchedules(todayKey)
        }

        return ScheduleCreationResult.Success(
            schedule = schedule,
            usedVault = spendFromVault,
            syncedToCalendar = calendarEventId > 0L
        )
    }

    suspend fun startVaultWindowNow(scheduleId: String): Result<ScrollScheduleEntity> {
        val schedule = dao.getScheduleById(scheduleId)
            ?: return Result.failure(IllegalStateException("Schedule not found."))
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val now = System.currentTimeMillis()
        if (isStrictDayActiveToday()) {
            return Result.failure(IllegalStateException("Time Vault is locked during Strict Lock-In Days."))
        }
        if (state.focusLockdownUntilMs > now) {
            return Result.failure(IllegalStateException("Focus Lockdown is active — end it on Shield first."))
        }
        val calNow = Calendar.getInstance().apply { timeInMillis = now }
        val nowMin = calNow.get(Calendar.HOUR_OF_DAY) * 60 + calNow.get(Calendar.MINUTE)
        val endMin = (nowMin + schedule.durationMinutes) % 1440
        val updated = schedule.copy(
            startEpochMs = now,
            startMinuteOfDay = nowMin,
            endMinuteOfDay = endMin,
            status = ScheduleStatus.ACTIVE.name
        )
        dao.upsertSchedule(updated)
        clearStalePlatformLockdownForTarget(schedule.targetPackage, now)
        return Result.success(updated)
    }

    private suspend fun clearStalePlatformLockdownForTarget(targetPackage: String, nowMs: Long) {
        val rules = dao.getAppRulesSnapshot()
        val updated = rules.map { rule ->
            if (targetPackage == "ALL" || rule.packageName == targetPackage) {
                rule.copy(strictLockdown = false, updatedAtMs = nowMs)
            } else {
                rule
            }
        }
        dao.upsertAppRules(updated)
    }

    suspend fun deleteSchedule(scheduleId: String): Int {
        val existing = dao.getScheduleById(scheduleId)
        var refundedMinutes = 0
        if (existing != null) {
            val isUnfinishedVault = existing.source == ScheduleSource.TIME_VAULT.name &&
                !existing.id.startsWith("imp_") &&
                existing.status != ScheduleStatus.COMPLETED.name &&
                existing.status != ScheduleStatus.ENDED_EARLY.name
            if (isUnfinishedVault) {
                val usedMins = ceil(existing.usedShortFormSeconds / 60.0).toInt().coerceIn(0, existing.durationMinutes)
                refundedMinutes = (existing.durationMinutes - usedMins).coerceAtLeast(0)
                if (refundedMinutes > 0) {
                    val now = System.currentTimeMillis()
                    depositVaultLot(
                        minutes = refundedMinutes,
                        isReward = false,
                        entryId = "refund_${UUID.randomUUID().toString().take(8)}",
                        entryType = VaultEntryType.DEPOSIT_EARLY_END,
                        note = "Refunded cancelled ${existing.targetName} Vault window (+${refundedMinutes}m • 7d)",
                        nowMs = now
                    )
                }
            }
            if (existing.calendarEventId > 0L) {
                CalendarScheduleBridge.deleteScheduleEvent(context, existing.calendarEventId)
            }
        }
        dao.deleteSchedule(scheduleId)
        syncDailyAllowanceWithSchedules()
        return refundedMinutes
    }

    suspend fun endWindowEarlyAndBank(scheduleId: String): Int = settlementMutex.withLock {
        val schedule = dao.getScheduleById(scheduleId) ?: return@withLock 0
        val todayKey = dateKeyForOffset(0)
        val now = System.currentTimeMillis()

        if (schedule.daysOfWeekMask != 0 && schedule.lastSettledDateKey == todayKey) {
            return@withLock 0
        }
        if (schedule.daysOfWeekMask == 0 &&
            (schedule.status == ScheduleStatus.COMPLETED.name || schedule.status == ScheduleStatus.ENDED_EARLY.name)
        ) {
            return@withLock 0
        }

        val usedSeconds = if (schedule.daysOfWeekMask != 0 && schedule.lastActiveDateKey != todayKey) {
            0
        } else {
            schedule.usedShortFormSeconds
        }
        val usedMins = ceil(usedSeconds / 60.0).toInt().coerceIn(0, schedule.durationMinutes)
        val isImpulseBorrow = schedule.id.startsWith("imp_")
        val isVaultSpend = schedule.source == ScheduleSource.TIME_VAULT.name
        val schedules = dao.getSchedulesSnapshot()
        val strictPeriods = dao.getStrictPeriodsSnapshot()
        val isStrictToday = strictPeriods.any { todayKey in it.startDateKey..it.endDateKey }

        val savedMins = when {
            isImpulseBorrow -> 0
            isVaultSpend -> (schedule.durationMinutes - usedMins).coerceAtLeast(0)
            isStrictToday -> 0
            else -> {
                val scheduledUnionToday = computeScheduledMinutesForDate(schedules, emptyList(), todayKey)
                val todayRec = dao.getDailyRecord(todayKey)
                val todayUsedMins = maxOf(
                    todayRec?.scrolledMinutes ?: 0,
                    ceil((todayRec?.shortFormSecondsTracked ?: 0) / 60.0).toInt()
                )
                val alreadyBankedToday = schedules
                    .filter { it.source == ScheduleSource.DAILY_ALLOWANCE.name && it.lastSettledDateKey == todayKey }
                    .sumOf { it.bankedMinutes.coerceAtLeast(0) }
                val rawBankable = effectiveBankableMinutesForScheduleOnDate(schedule, todayKey)
                val remainingDailyCap = (scheduledUnionToday - todayUsedMins - alreadyBankedToday).coerceAtLeast(0)
                minOf(rawBankable, remainingDailyCap)
            }
        }

        dao.upsertSchedule(
            schedule.copy(
                status = if (schedule.daysOfWeekMask == 0) {
                    if (savedMins > 0) ScheduleStatus.ENDED_EARLY.name else ScheduleStatus.COMPLETED.name
                } else {
                    schedule.status
                },
                bankedMinutes = savedMins,
                lastSettledDateKey = todayKey
            )
        )

        if (savedMins > 0) {
            depositVaultLot(
                minutes = savedMins,
                isReward = false,
                entryId = "early_${schedule.id}_$todayKey",
                entryType = VaultEntryType.DEPOSIT_EARLY_END,
                note = if (isVaultSpend) {
                    "Ended ${schedule.targetName} Vault pass early (${usedMins}m used -> +${savedMins}m refunded • 7d)"
                } else {
                    "Ended ${schedule.targetName} early (${usedMins}m used -> +${savedMins}m saved • 7d)"
                },
                nowMs = now,
                bonusPoints = if (isVaultSpend) 0 else savedMins * 2,
                alsoAddReclaimedToday = !isVaultSpend
            )
        }
        return@withLock savedMins
    }

    /**
     * Unified schedule-only settlement: settles today's active/eligible scheduled windows
     * into Time Vault without double-counting a separate daily-limit layer.
     */
    suspend fun bankTodaysUnusedAllowance(): Result<Int> {
        val todayKey = dateKeyForOffset(0)
        val now = System.currentTimeMillis()
        purgeExpiredVaultLots(now)

        if (isStrictDayActiveToday()) {
            return Result.failure(
                IllegalStateException("Strict Lock-In Day active — +20m permanent Vault reward is credited automatically.")
            )
        }

        val schedules = dao.getSchedulesSnapshot()
        val calNow = Calendar.getInstance().apply { timeInMillis = now }
        val nowMin = calNow.get(Calendar.HOUR_OF_DAY) * 60 + calNow.get(Calendar.MINUTE)

        val eligibleToday = schedules.filter { sched ->
            sched.source == ScheduleSource.DAILY_ALLOWANCE.name &&
                isScheduleApplicableToDate(sched, todayKey) &&
                sched.lastSettledDateKey != todayKey &&
                (sched.daysOfWeekMask != 0 || (sched.status != ScheduleStatus.COMPLETED.name && sched.status != ScheduleStatus.ENDED_EARLY.name)) &&
                nowMin >= sched.startMinuteOfDay
        }

        if (eligibleToday.isEmpty()) {
            val scheduledToday = computeScheduledMinutesForDate(schedules, emptyList(), todayKey)
            return Result.failure(
                IllegalStateException(
                    if (scheduledToday == 0) {
                        "No scroll window scheduled for today."
                    } else {
                        "Today's scheduled window hasn't started yet or is already settled."
                    }
                )
            )
        }

        var bankedTotal = 0
        for (sched in eligibleToday) {
            bankedTotal += endWindowEarlyAndBank(sched.id)
        }
        if (bankedTotal <= 0) {
            return Result.failure(IllegalStateException("No unused scheduled minutes left to bank today."))
        }
        return Result.success(bankedTotal)
    }

    /**
     * Claims an unlocked Achievement and deposits +15m or +20m as a PERMANENT (never-expiring) Vault reward!
     */
    suspend fun claimAchievement(achievement: AccessAchievement): Result<AccessAchievement> {
        val now = System.currentTimeMillis()
        purgeExpiredVaultLots(now)

        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val claimedSet = state.claimedAchievementsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableSet()

        if (achievement.id in claimedSet) {
            return Result.failure(IllegalStateException("Achievement already claimed."))
        }

        val rules = dao.getAppRulesSnapshot()
        val schedules = dao.getSchedulesSnapshot()
        val vaultEntries = dao.getVaultEntriesSnapshot()
        if (!isAchievementUnlocked(achievement, state, rules, schedules, vaultEntries)) {
            return Result.failure(IllegalStateException("Complete the milestone first to unlock this reward."))
        }

        claimedSet.add(achievement.id)
        dao.upsertUserState(
            state.copy(claimedAchievementsCsv = claimedSet.joinToString(","))
        )
        depositVaultLot(
            minutes = achievement.vaultRewardMinutes,
            isReward = true,
            entryId = "ach_${achievement.id}",
            entryType = VaultEntryType.DEPOSIT_REWARD,
            note = "Achievement: ${achievement.title} (+${achievement.vaultRewardMinutes}m permanent)",
            nowMs = now,
            bonusPoints = achievement.focusPointsReward
        )
        return Result.success(achievement)
    }

    suspend fun redeemStreakFreeze(): Result<Pair<Int, Int>> {
        val now = System.currentTimeMillis()
        purgeExpiredVaultLots(now)

        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        if (state.streakFreezes >= MAX_STREAK_FREEZES) {
            return Result.failure(
                IllegalStateException("Maximum of $MAX_STREAK_FREEZES Streak Freezes already stocked.")
            )
        }
        val ptsCost = freezePointCost(state.streakFreezes)
        val vaultCost = freezeVaultCostMinutes(state.streakFreezes)

        if (state.focusPoints < ptsCost || state.vaultBalanceMinutes < vaultCost) {
            val missingPts = (ptsCost - state.focusPoints).coerceAtLeast(0)
            val missingMins = (vaultCost - state.vaultBalanceMinutes).coerceAtLeast(0)
            val detail = buildList {
                if (missingPts > 0) add("$missingPts more Focus Pts")
                if (missingMins > 0) add("${missingMins}m more in Time Vault")
            }.joinToString(" & ")
            return Result.failure(
                IllegalStateException("Need $detail (costs $ptsCost pts + ${vaultCost}m Vault).")
            )
        }

        val deducted = deductVaultMinutesFifo(vaultCost, now)
        if (!deducted) {
            return Result.failure(IllegalStateException("Insufficient Vault balance to forge Streak Freeze."))
        }
        val refreshed = dao.getUserStateSnapshot() ?: state
        val nextOwned = refreshed.streakFreezes + 1
        dao.upsertUserState(
            refreshed.copy(
                focusPoints = (refreshed.focusPoints - ptsCost).coerceAtLeast(0),
                streakFreezes = nextOwned
            )
        )
        dao.upsertVaultEntry(
            TimeVaultEntryEntity(
                id = "freeze_${UUID.randomUUID().toString().take(8)}",
                entryType = VaultEntryType.REDEEM_STREAK_FREEZE.name,
                deltaMinutes = -vaultCost,
                note = "Forged Streak Freeze #$nextOwned (-$ptsCost pts, -${vaultCost}m Vault)",
                eventEpochMs = now
            )
        )
        return Result.success(ptsCost to vaultCost)
    }

    suspend fun updateDailyLimitMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(15, 240)
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        dao.upsertUserState(state.copy(dailyLimitMinutes = clamped))
        val todayKey = dateKeyForOffset(0)
        dao.getDailyRecord(todayKey)?.let { today ->
            dao.upsertDailyRecord(today.copy(dailyLimitMinutes = clamped))
        }
    }

    suspend fun setAutoFreezeEnabled(enabled: Boolean) {
        preferences.setAutoFreezeEnabled(enabled)
    }

    suspend fun setSoundEffectsEnabled(enabled: Boolean) {
        preferences.setSoundEffectsEnabled(enabled)
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        preferences.setHapticsEnabled(enabled)
    }

    suspend fun setThemeMode(mode: AccessThemeMode) {
        preferences.setThemeMode(mode)
    }

    suspend fun syncWithCloud(): Result<Long> {
        if (cloudSync.currentUserIdOrNull() == null) {
            return Result.failure(IllegalStateException("Sign in with Google to enable cloud sync."))
        }
        val pullResult = cloudSync.pullSnapshot()
        if (pullResult.isSuccess) {
            pullResult.getOrNull()?.let { mergeCloudIntoLocal(it) }
        }
        val state = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val rules = dao.getAppRulesSnapshot()
        val schedules = dao.getSchedulesSnapshot()
        val daily = dao.getDailyRecordsSnapshot()
        val vault = dao.getVaultEntriesSnapshot()
        val neuralEvents = neuralDao.getAllEventsSnapshot()
        val neuralModel = neuralDao.getModelSnapshot()
        val mlpWeightsJson = readLiveOrPretrainedMlpJson()

        return cloudSync.pushSnapshot(
            state = state,
            rules = rules,
            schedules = schedules,
            dailyRecords = daily,
            vaultEntries = vault,
            neuralEvents = neuralEvents,
            neuralModelSnapshot = neuralModel,
            mlpWeightsJson = mlpWeightsJson
        ).map {
            val syncTime = System.currentTimeMillis()
            preferences.setLastCloudSyncMs(syncTime)
            preferences.setLastNeuralCloudSyncMs(syncTime)
            syncTime
        }
    }

    private fun readLiveOrPretrainedMlpJson(): String {
        val liveFile = File(context.applicationContext.filesDir, "urge_neural_live.json")
        if (liveFile.exists()) {
            val raw = runCatching { liveFile.readText() }.getOrNull()
            if (!raw.isNullOrBlank()) return raw
        }
        return runCatching {
            context.applicationContext.assets
                .open(UrgeNeuralNetwork.PRETRAINED_ASSET_PATH)
                .bufferedReader()
                .use { it.readText() }
        }.getOrDefault("")
    }

    private fun computeStartEpochMs(startMinuteOfDay: Int, daysOfWeekMask: Int, nowMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, startMinuteOfDay / 60)
            set(Calendar.MINUTE, startMinuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (daysOfWeekMask == 0) {
            if (cal.timeInMillis < nowMs - 60_000L) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return cal.timeInMillis
        }
        for (i in 0..7) {
            if (CalendarScheduleBridge.isTodayIncludedInMask(daysOfWeekMask, cal.timeInMillis)) {
                return cal.timeInMillis
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun inferPackageFromTitle(title: String): String {
        val lower = title.lowercase(Locale.US)
        return when {
            lower.contains("instagram") -> "com.instagram.android"
            lower.contains("youtube") || lower.contains("shorts") && !lower.contains("all") -> "com.google.android.youtube"
            lower.contains("tiktok") -> "com.zhiliaoapp.musically"
            lower.contains("facebook") -> "com.facebook.katana"
            lower.contains("snapchat") -> "com.snapchat.android"
            lower.contains("reddit") -> "com.reddit.frontpage"
            lower.contains("x ") || lower == "x" -> "com.twitter.android"
            else -> "ALL"
        }
    }

    private suspend fun mergeCloudIntoLocal(bundle: com.example.data.cloud.CloudPullBundle) {
        val now = System.currentTimeMillis()

        // 1. Restore missing Vault Ledger entries idempotently first so reward split can be inferred accurately
        for (remoteEntry in bundle.vaultEntries) {
            val id = remoteEntry.id.ifBlank { continue }
            if (dao.getVaultEntryById(id) == null) {
                dao.upsertVaultEntry(
                    TimeVaultEntryEntity(
                        id = id,
                        entryType = remoteEntry.entryType,
                        deltaMinutes = remoteEntry.deltaMinutes.toInt(),
                        note = remoteEntry.note,
                        eventEpochMs = remoteEntry.eventEpochMs
                    )
                )
            }
        }

        // 2. Restore missing Scroll Schedules
        for (remoteSched in bundle.schedules) {
            val id = remoteSched.id.ifBlank { continue }
            if (dao.getScheduleById(id) == null) {
                val cal = Calendar.getInstance().apply { timeInMillis = remoteSched.startEpochMs }
                val startMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                val dur = remoteSched.durationMinutes.toInt().coerceIn(1, 480)
                val endMin = (startMin + dur).coerceAtMost(1440)
                dao.upsertSchedule(
                    ScrollScheduleEntity(
                        id = id,
                        targetPackage = remoteSched.targetPackage,
                        targetName = remoteSched.targetName,
                        category = remoteSched.category,
                        startEpochMs = remoteSched.startEpochMs,
                        durationMinutes = dur,
                        source = remoteSched.source,
                        status = remoteSched.status,
                        bankedMinutes = remoteSched.bankedMinutes.toInt().coerceAtLeast(0),
                        createdAtMs = remoteSched.createdAt?.toDate()?.time ?: now,
                        startMinuteOfDay = startMin,
                        endMinuteOfDay = endMin,
                        daysOfWeekMask = 0,
                        usedShortFormSeconds = 0,
                        calendarEventId = -1L,
                        lastActiveDateKey = "",
                        lastSettledDateKey = if (
                            remoteSched.status == ScheduleStatus.COMPLETED.name ||
                            remoteSched.status == ScheduleStatus.ENDED_EARLY.name
                        ) {
                            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(remoteSched.startEpochMs))
                        } else {
                            ""
                        }
                    )
                )
            }
        }

        val localState = dao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        bundle.profile?.let { remote ->
            val mergedBadges = (localState.unlockedBadgesCsv.split(",") + remote.unlockedBadges)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(",")
            val remoteVault = remote.vaultBalanceMinutes.toInt().coerceAtLeast(0)
            if (remoteVault > localState.vaultBalanceMinutes) {
                val delta = remoteVault - localState.vaultBalanceMinutes
                val remoteRewardPool = bundle.vaultEntries
                    .filter {
                        it.entryType == VaultEntryType.DEPOSIT_REWARD.name ||
                            it.entryType == VaultEntryType.DEPOSIT_STRICT_DAY.name
                    }
                    .sumOf { it.deltaMinutes.toInt().coerceAtLeast(0) }
                val permanentPortion = minOf(delta, remoteRewardPool)
                val savingsPortion = (delta - permanentPortion).coerceAtLeast(0)
                val syncTag = remote.updatedAt?.seconds ?: (now / 60_000L)

                if (permanentPortion > 0) {
                    depositVaultLot(
                        minutes = permanentPortion,
                        isReward = true,
                        entryId = "cloud_sync_perm_${syncTag}_$permanentPortion",
                        entryType = VaultEntryType.DEPOSIT_REWARD,
                        note = "Restored +${permanentPortion}m permanent reward from Cloud Backup",
                        nowMs = now
                    )
                }
                if (savingsPortion > 0) {
                    depositVaultLot(
                        minutes = savingsPortion,
                        isReward = false,
                        entryId = "cloud_sync_sav_${syncTag}_$savingsPortion",
                        entryType = VaultEntryType.DEPOSIT_DAILY_SAVINGS,
                        note = "Restored +${savingsPortion}m saved time from Cloud Backup (7d)",
                        nowMs = now
                    )
                }
            }
            val latest = dao.getUserStateSnapshot() ?: localState
            dao.upsertUserState(
                latest.copy(
                    currentStreak = maxOf(latest.currentStreak, remote.currentStreak.toInt()),
                    longestStreak = maxOf(latest.longestStreak, remote.longestStreak.toInt()),
                    streakFreezes = maxOf(latest.streakFreezes, remote.streakFreezes.toInt()),
                    focusPoints = maxOf(latest.focusPoints, remote.focusPoints.toInt()),
                    strictModeEnabled = latest.strictModeEnabled || remote.strictModeEnabled,
                    unlockedBadgesCsv = mergedBadges
                )
            )
            syncDailyAllowanceWithSchedules(dateKeyForOffset(0))
        }
        for (remoteRule in bundle.appRules) {
            val existing = dao.getAppRule(remoteRule.packageName)
            if (existing != null) {
                dao.upsertAppRule(
                    existing.copy(
                        blockedCount = maxOf(existing.blockedCount, remoteRule.blockedCount.toInt()),
                        shieldEnabled = remoteRule.shieldEnabled,
                        strictLockdown = remoteRule.strictLockdown
                    )
                )
            }
        }
        for (remoteDay in bundle.dailyRecords) {
            val existing = dao.getDailyRecord(remoteDay.dateKey)
            if (existing == null) {
                dao.upsertDailyRecord(
                    DailyWellbeingEntity(
                        dateKey = remoteDay.dateKey,
                        dailyLimitMinutes = remoteDay.dailyLimitMinutes.toInt(),
                        scrolledMinutes = remoteDay.scrolledMinutes.toInt(),
                        reclaimedMinutes = remoteDay.reclaimedMinutes.toInt(),
                        shortFormBlocked = remoteDay.shortFormBlocked.toInt(),
                        feedsBlocked = remoteDay.feedsBlocked.toInt(),
                        urgeSpikes = remoteDay.urgeSpikes.toInt(),
                        recoveryScore = remoteDay.recoveryScore.toInt(),
                        settled = remoteDay.settled
                    )
                )
            } else {
                dao.upsertDailyRecord(
                    existing.copy(
                        reclaimedMinutes = maxOf(existing.reclaimedMinutes, remoteDay.reclaimedMinutes.toInt()),
                        shortFormBlocked = maxOf(existing.shortFormBlocked, remoteDay.shortFormBlocked.toInt()),
                        feedsBlocked = maxOf(existing.feedsBlocked, remoteDay.feedsBlocked.toInt()),
                        urgeSpikes = maxOf(existing.urgeSpikes, remoteDay.urgeSpikes.toInt()),
                        settled = existing.settled || remoteDay.settled
                    )
                )
            }
        }

        // Restore missing neural telemetry events from cloud backup for cross-device continuity & training
        val restoredEvents = mutableListOf<UrgeTelemetryEvent>()
        for (remoteEv in bundle.neuralEvents) {
            val id = remoteEv.id.ifBlank { continue }
            if (neuralDao.getEventById(id) == null) {
                restoredEvents.add(
                    UrgeTelemetryEvent(
                        id = id,
                        timestampMs = remoteEv.timestampMs,
                        hourOfDay = remoteEv.hourOfDay.toInt().coerceIn(0, 23),
                        dayOfWeek = remoteEv.dayOfWeek.toInt().coerceIn(1, 7),
                        targetPackage = remoteEv.targetPackage,
                        targetDisplayName = remoteEv.targetDisplayName,
                        placeTag = NeuralPlaceTag.UNTAGGED.name,
                        coarseAreaLabel = "",
                        trigger = remoteEv.trigger,
                        sessionDurationSeconds = remoteEv.sessionDurationSeconds.toInt().coerceAtLeast(0),
                        gapMinutes = remoteEv.gapMinutes.toFloat().coerceAtLeast(0f),
                        burst60m = remoteEv.burst60m.toInt().coerceAtLeast(0),
                        urgeIntensity = remoteEv.urgeIntensity.toInt().coerceIn(1, 5),
                        outcome = remoteEv.outcome,
                        strictModeActive = remoteEv.strictModeActive,
                        source = remoteEv.source,
                        note = "",
                        contextState = remoteEv.contextState,
                        isCharging = remoteEv.isCharging,
                        appSwitchCount5m = remoteEv.appSwitchCount5m.toInt().coerceAtLeast(0),
                        patternStatus = remoteEv.patternStatus,
                        isOutOfPattern = remoteEv.isOutOfPattern
                    )
                )
            }
        }
        if (restoredEvents.isNotEmpty()) {
            neuralDao.upsertEvents(restoredEvents)
            neuralDao.pruneOldestBeyond(1000)
        }
        val remoteMlpJson = bundle.neuralModel?.mlpWeightsJson
        if (!remoteMlpJson.isNullOrBlank()) {
            val liveFile = File(context.applicationContext.filesDir, "urge_neural_live.json")
            if (!liveFile.exists()) {
                runCatching { liveFile.writeText(remoteMlpJson) }
            }
        }
    }

    private fun computeUnlockedBadges(streak: Int, vaultMinutes: Int): String {
        return MaterialBadgeTier.entries
            .filter { tier -> streak >= tier.requiredStreak || vaultMinutes >= tier.requiredSavedMinutes }
            .map { it.id }
            .ifEmpty { listOf(MaterialBadgeTier.RAW_STONE.id) }
            .joinToString(",")
    }

    private fun calculateRecoveryScore(scrolledMinutes: Int, limitMinutes: Int, blocked: Int): Int {
        val ratioPenalty = if (limitMinutes > 0) ((scrolledMinutes.toFloat() / limitMinutes) * 28f).toInt() else 0
        val blockBonus = (blocked * 2).coerceAtMost(14)
        return (94 - ratioPenalty + blockBonus).coerceIn(32, 100)
    }

    companion object {
        private val settlementMutex = Mutex()

        const val MAX_STREAK_FREEZES = 3
        const val VAULT_SAVINGS_LIFETIME_DAYS = 7
        const val VAULT_SAVINGS_LIFETIME_MS = 7L * 24L * 60L * 60L * 1000L
        const val IMPULSE_INTEREST_MULTIPLIER = 2
        const val STRICT_DAY_ALLOWANCE_MINUTES = 15
        const val STRICT_DAY_ALLOWANCE_SECONDS = STRICT_DAY_ALLOWANCE_MINUTES * 60
        const val STRICT_DAY_VAULT_REWARD_MINS = 20

        /**
         * Returns true if `schedule` applies to calendar date `dateKey` (`yyyy-MM-dd`).
         */
        fun isScheduleApplicableToDate(schedule: ScrollScheduleEntity, dateKey: String): Boolean {
            return if (schedule.daysOfWeekMask != 0) {
                try {
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateKey) ?: return false
                    CalendarScheduleBridge.isTodayIncludedInMask(schedule.daysOfWeekMask, date.time)
                } catch (_: Exception) {
                    false
                }
            } else {
                val startKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(schedule.startEpochMs))
                startKey == dateKey
            }
        }

        /**
         * Single Source of Truth for Daily Allowance on `dateKey`:
         * - Strict Lock-In Day -> 15m shared unscheduled pool.
         * - Normal Day -> Exact union (merging overlaps) of DAILY_ALLOWANCE scheduled minutes for `dateKey`.
         * - No schedules on `dateKey` -> 0m (shielded all day unless spending Vault).
         */
        fun computeScheduledMinutesForDate(
            schedules: List<ScrollScheduleEntity>,
            strictPeriods: List<StrictPeriodEntity>,
            dateKey: String
        ): Int {
            if (strictPeriods.any { dateKey in it.startDateKey..it.endDateKey }) {
                return STRICT_DAY_ALLOWANCE_MINUTES
            }
            val intervals = schedules
                .filter { it.source == ScheduleSource.DAILY_ALLOWANCE.name && isScheduleApplicableToDate(it, dateKey) }
                .map { sched ->
                    val start = sched.startMinuteOfDay.coerceIn(0, 1439)
                    val end = (start + sched.durationMinutes).coerceAtMost(1440)
                    start to end
                }
                .filter { it.second > it.first }
                .sortedBy { it.first }

            if (intervals.isEmpty()) return 0

            var total = 0
            var curStart = intervals[0].first
            var curEnd = intervals[0].second
            for (i in 1 until intervals.size) {
                val (s, e) = intervals[i]
                if (s <= curEnd) {
                    curEnd = maxOf(curEnd, e)
                } else {
                    total += (curEnd - curStart)
                    curStart = s
                    curEnd = e
                }
            }
            total += (curEnd - curStart)
            return total
        }

        /**
         * Returns extra minutes explicitly unlocked from Time Vault on `dateKey`.
         */
        fun computeVaultBonusMinutesForDate(
            schedules: List<ScrollScheduleEntity>,
            dateKey: String
        ): Int {
            return schedules
                .filter { it.source == ScheduleSource.TIME_VAULT.name && isScheduleApplicableToDate(it, dateKey) }
                .sumOf { it.durationMinutes.coerceAtLeast(0) }
        }

        /**
         * Caps bankable unused minutes for a DAILY_ALLOWANCE window on `dateKey` to the portion
         * of the window that actually existed AFTER `schedule.createdAtMs` (prevents creating a
         * 2.5h schedule 2 minutes before it ends and banking 148m out of thin air!).
         */
        fun effectiveBankableMinutesForScheduleOnDate(
            schedule: ScrollScheduleEntity,
            dateKey: String
        ): Int {
            val usedSec = if (schedule.daysOfWeekMask != 0 && schedule.lastActiveDateKey != dateKey) {
                0
            } else {
                schedule.usedShortFormSeconds
            }
            val usedMins = ceil(usedSec / 60.0).toInt().coerceIn(0, schedule.durationMinutes)

            val dayMidnightMs = try {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateKey)?.time ?: return 0
            } catch (_: Exception) {
                return 0
            }
            val winStartMs = if (schedule.daysOfWeekMask != 0) {
                dayMidnightMs + schedule.startMinuteOfDay * 60_000L
            } else {
                schedule.startEpochMs
            }
            val winEndMs = winStartMs + schedule.durationMinutes * 60_000L

            val eligibleDurationMins = when {
                schedule.createdAtMs >= winEndMs -> 0
                schedule.createdAtMs <= winStartMs -> schedule.durationMinutes
                else -> ((winEndMs - schedule.createdAtMs) / 60_000L).toInt().coerceIn(0, schedule.durationMinutes)
            }
            return (eligibleDurationMins - usedMins).coerceAtLeast(0)
        }

        fun freezePointCost(currentOwned: Int): Int = when (currentOwned) {
            0 -> 2_500
            1 -> 4_500
            else -> 7_500
        }

        fun freezeVaultCostMinutes(currentOwned: Int): Int = when (currentOwned) {
            0 -> 45
            1 -> 60
            else -> 90
        }

        fun isAchievementUnlocked(
            achievement: AccessAchievement,
            state: UserWellbeingStateEntity,
            rules: List<MonitoredAppRuleEntity>,
            schedules: List<ScrollScheduleEntity>,
            vaultEntries: List<TimeVaultEntryEntity>
        ): Boolean {
            val totalBlocked = rules.sumOf { it.blockedCount }
            val totalDepositedMins = maxOf(
                state.vaultBalanceMinutes,
                vaultEntries.filter { it.deltaMinutes > 0 }.sumOf { it.deltaMinutes }
            )
            return when (achievement) {
                AccessAchievement.FIRST_GUARD -> rules.any { it.shieldEnabled }
                AccessAchievement.CALENDAR_ARCHITECT -> schedules.isNotEmpty()
                AccessAchievement.URGE_BREAKER -> totalBlocked >= 5
                AccessAchievement.DEEP_STILLNESS -> state.completedFocusSessions >= 1 || state.focusLockdownUntilMs > 0L
                AccessAchievement.VAULT_KEEPER -> totalDepositedMins >= 60
                AccessAchievement.THREE_DAY_RHYTHM -> state.longestStreak >= 3
                AccessAchievement.WEEK_OF_CALM -> state.longestStreak >= 7
                AccessAchievement.OBSIDIAN_DISCIPLINE -> state.longestStreak >= 14 || totalBlocked >= 50
            }
        }

        fun dateKeyForOffset(daysOffset: Int): String {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, daysOffset)
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
        }

        fun daysBetweenInclusive(startDateKey: String, endDateKey: String): Int {
            return try {
                val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val s = fmt.parse(startDateKey)?.time ?: return 1
                val e = fmt.parse(endDateKey)?.time ?: return 1
                (((e - s) / 86_400_000L).toInt() + 1).coerceAtLeast(1)
            } catch (_: Exception) {
                1
            }
        }

        fun defaultMonitoredPlatforms(): List<MonitoredAppRuleEntity> = listOf(
            MonitoredAppRuleEntity(
                packageName = "com.instagram.android",
                displayName = "Instagram Reels",
                shortCode = "IG",
                category = PlatformCategory.SHORT_FORM.name,
                finish = SculpturalFinish.ROSE_GOLD.name,
                shieldEnabled = true,
                strictLockdown = false,
                dailyCapMinutes = 15,
                blockedCount = 0
            ),
            MonitoredAppRuleEntity(
                packageName = "com.google.android.youtube",
                displayName = "YouTube Shorts",
                shortCode = "YT",
                category = PlatformCategory.SHORT_FORM.name,
                finish = SculpturalFinish.BRUSHED_COPPER.name,
                shieldEnabled = true,
                strictLockdown = false,
                dailyCapMinutes = 15,
                blockedCount = 0
            ),
            MonitoredAppRuleEntity(
                packageName = "com.zhiliaoapp.musically",
                displayName = "TikTok",
                shortCode = "TT",
                category = PlatformCategory.SHORT_FORM.name,
                finish = SculpturalFinish.FROSTED_OBSIDIAN.name,
                shieldEnabled = true,
                strictLockdown = false,
                dailyCapMinutes = 10,
                blockedCount = 0
            ),
            MonitoredAppRuleEntity(
                packageName = "com.facebook.katana",
                displayName = "Facebook Reels",
                shortCode = "FB",
                category = PlatformCategory.SHORT_FORM.name,
                finish = SculpturalFinish.WARM_BRONZE.name,
                shieldEnabled = true,
                strictLockdown = false,
                dailyCapMinutes = 10,
                blockedCount = 0
            ),
            MonitoredAppRuleEntity(
                packageName = "com.snapchat.android",
                displayName = "Snapchat Spotlight",
                shortCode = "SC",
                category = PlatformCategory.SHORT_FORM.name,
                finish = SculpturalFinish.ROSE_GOLD.name,
                shieldEnabled = true,
                strictLockdown = false,
                dailyCapMinutes = 10,
                blockedCount = 0
            ),
            MonitoredAppRuleEntity(
                packageName = "com.twitter.android",
                displayName = "X Feed",
                shortCode = "X",
                category = PlatformCategory.FEEDS.name,
                finish = SculpturalFinish.FROSTED_OBSIDIAN.name,
                shieldEnabled = true,
                strictLockdown = false,
                dailyCapMinutes = 15,
                blockedCount = 0
            ),
            MonitoredAppRuleEntity(
                packageName = "com.reddit.frontpage",
                displayName = "Reddit Feed",
                shortCode = "RD",
                category = PlatformCategory.FEEDS.name,
                finish = SculpturalFinish.BRUSHED_COPPER.name,
                shieldEnabled = true,
                strictLockdown = false,
                dailyCapMinutes = 15,
                blockedCount = 0
            )
        )
    }
}
