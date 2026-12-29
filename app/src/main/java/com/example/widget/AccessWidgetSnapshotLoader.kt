package com.example.widget

import android.content.Context
import com.example.data.local.AccessDatabase
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.ScheduleStatus
import com.example.data.local.UserWellbeingStateEntity
import com.example.domain.AccessRepository
import com.example.domain.NeuralRepository
import com.example.service.CalendarScheduleBridge
import com.example.service.UsageStatsTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.ceil

object AccessWidgetSnapshotLoader {

    suspend fun loadSnapshot(context: Context): AccessWidgetSnapshot = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val db = AccessDatabase.getInstance(appContext)
        val accessDao = db.accessDao()
        val neuralDao = db.neuralDao()
        val neuralRepo = NeuralRepository(appContext, db)

        val now = System.currentTimeMillis()
        val todayKey = AccessRepository.dateKeyForOffset(0)
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val currentHour = cal.get(Calendar.HOUR_OF_DAY)
        val nowMinuteOfDay = currentHour * 60 + cal.get(Calendar.MINUTE)

        val initialState = accessDao.getUserStateSnapshot()
        if ((initialState?.focusLockdownUntilMs ?: 0L) in 1..now) {
            AccessRepository(appContext, db).checkAndCompleteExpiredFocusLockdown()
        }
        val userState = accessDao.getUserStateSnapshot() ?: UserWellbeingStateEntity()
        val schedules = accessDao.getSchedulesSnapshot()
        val strictPeriods = accessDao.getStrictPeriodsSnapshot()
        val vaultLots = accessDao.getAllVaultLotsSnapshot()
        val todayRecord = accessDao.getDailyRecord(todayKey)

        val isStrictDayToday = strictPeriods.any { todayKey in it.startDateKey..it.endDateKey }
        val scheduledMinutes = AccessRepository.computeScheduledMinutesForDate(schedules, strictPeriods, todayKey)
        val vaultBonusMinutes = AccessRepository.computeVaultBonusMinutesForDate(schedules, todayKey)
        val totalAllowance = scheduledMinutes + vaultBonusMinutes

        val strictRemainingSec = (AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS - (todayRecord?.strictDayUsedSeconds ?: 0))
            .coerceIn(0, AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS)
        val strictRemainingMins = ceil(strictRemainingSec / 60.0).toInt()

        val usedShortMins = if (isStrictDayToday) {
            ceil((todayRecord?.strictDayUsedSeconds ?: 0) / 60.0).toInt()
        } else {
            maxOf(
                todayRecord?.scrolledMinutes ?: 0,
                ceil((todayRecord?.shortFormSecondsTracked ?: 0) / 60.0).toInt()
            )
        }
        val effectiveTotalAllowance = if (isStrictDayToday) 15 else totalAllowance
        val remainingAllowance = if (isStrictDayToday) {
            strictRemainingMins
        } else {
            (totalAllowance - usedShortMins).coerceAtLeast(0)
        }

        val focusRemainingMs = (userState.focusLockdownUntilMs - now).coerceAtLeast(0L)
        val isFocusLockdownActive = focusRemainingMs > 0L
        val focusRemainingMins = ceil(focusRemainingMs / 60_000.0).toInt()

        val activePermanentMins = vaultLots
            .filter { it.isReward && it.remainingMinutes > 0 }
            .sumOf { it.remainingMinutes }
        val activeExpiringLots = vaultLots
            .filter { !it.isReward && it.expiresAtMs != null && it.expiresAtMs > now && it.remainingMinutes > 0 }
        val activeExpiringMins = activeExpiringLots.sumOf { it.remainingMinutes }
        val nextExpMs = activeExpiringLots.minByOrNull { it.expiresAtMs ?: Long.MAX_VALUE }?.expiresAtMs
        val nextExpiryHours = if (nextExpMs != null) {
            ceil((nextExpMs - now).coerceAtLeast(0L) / 3_600_000.0).toInt()
        } else {
            0
        }

        // Strict Days pause regular Calendar windows, so never advertise a paused window as active
        val activeWindow = if (isStrictDayToday) null else schedules.firstOrNull { sched ->
            if (sched.daysOfWeekMask != 0) {
                val todayInMask = CalendarScheduleBridge.isTodayIncludedInMask(sched.daysOfWeekMask, now)
                val notSettled = sched.lastSettledDateKey != todayKey
                val insideClock = nowMinuteOfDay in sched.startMinuteOfDay until sched.endMinuteOfDay
                val usedSec = if (sched.lastActiveDateKey == todayKey) sched.usedShortFormSeconds else 0
                todayInMask && notSettled && insideClock && usedSec < sched.durationMinutes * 60
            } else {
                val endMs = sched.startEpochMs + sched.durationMinutes * 60_000L
                val openStatus = sched.status == ScheduleStatus.ACTIVE.name ||
                    sched.status == ScheduleStatus.UPCOMING.name
                now in sched.startEpochMs..endMs && openStatus && sched.usedShortFormSeconds < sched.durationMinutes * 60
            }
        }

        val blockedToday = (todayRecord?.shortFormBlocked ?: 0) + (todayRecord?.feedsBlocked ?: 0)
        val accessibilityEnabled = UsageStatsTracker.isAccessibilityServiceEnabled(appContext)

        val neuralSnap = neuralDao.getModelSnapshot()
        val stage = NeuralMaturityStage.entries.firstOrNull { it.name == neuralSnap?.maturityStage }
            ?: NeuralMaturityStage.OBSERVING
        val thresholdPct = ((neuralSnap?.effectiveThreshold ?: 0.72f) * 100f).toInt().coerceIn(25, 95)

        val (riskPct, curve, topDriver) = try {
            neuralRepo.ensureNetworkLoaded()
            val liveRisk = (neuralRepo.predictCurrentRisk() * 100f).toInt().coerceIn(6, 95)
            val curve24 = neuralRepo.get24HourRiskCurve()
            val topAttr = neuralRepo.getFeatureAttributions(1).firstOrNull()?.featureName ?: "Building baseline"
            Triple(liveRisk, curve24, topAttr)
        } catch (_: Exception) {
            Triple(6, List(24) { 0.06f }, "Building baseline")
        }

        AccessWidgetSnapshot(
            remainingAllowanceMinutes = remainingAllowance,
            totalAllowanceMinutes = effectiveTotalAllowance,
            scrolledMinutes = usedShortMins,
            vaultBalanceMinutes = userState.vaultBalanceMinutes.coerceAtLeast(activePermanentMins + activeExpiringMins),
            permanentVaultMinutes = activePermanentMins,
            expiringVaultMinutes = activeExpiringMins,
            nextExpiryHoursLeft = nextExpiryHours,
            currentStreak = userState.currentStreak,
            blockedToday = blockedToday,
            strictModeEnabled = userState.strictModeEnabled,
            isStrictDayToday = isStrictDayToday,
            strictDayRemainingMinutes = strictRemainingMins,
            isFocusLockdownActive = isFocusLockdownActive,
            focusLockdownRemainingMinutes = focusRemainingMins,
            accessibilityEnabled = accessibilityEnabled,
            activeWindowLabel = activeWindow?.let { "${it.targetName} active" },
            neuralRiskPercent = riskPct,
            neuralThresholdPercent = thresholdPct,
            neuralStage = stage,
            neuralAutoGuardActive = stage == NeuralMaturityStage.READY && neuralSnap?.autoGuardPausedByUser != true,
            neuralTopDriver = topDriver,
            hourlyRiskCurve = curve,
            currentHourOfDay = currentHour
        )
    }
}
