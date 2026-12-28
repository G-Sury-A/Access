package com.example.domain

import com.example.data.local.PlatformCategory
import com.example.data.local.ScheduleSource
import com.example.data.local.ScheduleStatus
import com.example.data.local.ScrollScheduleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class VaultSettlementAndPriorityTest {

    private fun epochAt(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun vaultSchedule(
        id: String,
        targetPackage: String = "com.instagram.android",
        startEpochMs: Long,
        durationMinutes: Int = 10,
        usedSeconds: Int = 0,
        status: String = ScheduleStatus.ACTIVE.name
    ) = ScrollScheduleEntity(
        id = id,
        targetPackage = targetPackage,
        targetName = "Instagram Reels",
        category = PlatformCategory.SHORT_FORM.name,
        startEpochMs = startEpochMs,
        durationMinutes = durationMinutes,
        source = ScheduleSource.TIME_VAULT.name,
        status = status,
        bankedMinutes = 0,
        createdAtMs = startEpochMs,
        startMinuteOfDay = 600,
        endMinuteOfDay = 600 + durationMinutes,
        daysOfWeekMask = 0,
        usedShortFormSeconds = usedSeconds,
        calendarEventId = -1L,
        lastSettledDateKey = ""
    )

    private fun dailySchedule(
        id: String,
        targetPackage: String = "com.instagram.android",
        startEpochMs: Long,
        startMin: Int,
        durationMinutes: Int = 30,
        usedSeconds: Int = 0,
        daysMask: Int = 0
    ) = ScrollScheduleEntity(
        id = id,
        targetPackage = targetPackage,
        targetName = "Instagram Reels",
        category = PlatformCategory.SHORT_FORM.name,
        startEpochMs = startEpochMs,
        durationMinutes = durationMinutes,
        source = ScheduleSource.DAILY_ALLOWANCE.name,
        status = ScheduleStatus.ACTIVE.name,
        bankedMinutes = 0,
        createdAtMs = startEpochMs - 60_000L,
        startMinuteOfDay = startMin,
        endMinuteOfDay = startMin + durationMinutes,
        daysOfWeekMask = daysMask,
        usedShortFormSeconds = usedSeconds,
        calendarEventId = -1L,
        lastSettledDateKey = ""
    )

    @Test
    fun openVaultTimeAlwaysTakesPriorityOverDailyAllowance() {
        val startMs = epochAt(2026, Calendar.DECEMBER, 13, 14, 0)
        val nowMs = epochAt(2026, Calendar.DECEMBER, 13, 14, 5)
        val todayKey = AccessRepository.dateKeyForEpoch(nowMs)

        // Daily schedule appears FIRST in list; already-open Vault pass appears SECOND
        val daily = dailySchedule(
            id = "daily_1",
            startEpochMs = startMs,
            startMin = 14 * 60,
            durationMinutes = 30,
            usedSeconds = 0
        )
        val openVault = vaultSchedule(
            id = "vault_1",
            startEpochMs = startMs,
            durationMinutes = 10,
            usedSeconds = 120
        )

        val selected = AccessRepository.selectPrioritizedActiveWindow(
            schedules = listOf(daily, openVault),
            normalizedPkg = "com.instagram.android",
            nowMs = nowMs,
            todayKey = todayKey
        )

        assertEquals("vault_1", selected?.id)
    }

    @Test
    fun openVaultTimeStaysUsableSameDayUntilUsedUpThenReturnsNullForPopup() {
        val startMs = epochAt(2026, Calendar.DECEMBER, 13, 10, 0)
        // 2 hours later on the SAME day — user only used 4m out of 10m so far
        val laterSameDayMs = epochAt(2026, Calendar.DECEMBER, 13, 12, 0)
        val todayKey = AccessRepository.dateKeyForEpoch(laterSameDayMs)

        val stillHasTime = vaultSchedule(
            id = "vault_open",
            startEpochMs = startMs,
            durationMinutes = 10,
            usedSeconds = 240 // 4m used, 6m still left
        )
        val selectedBeforeExhausted = AccessRepository.selectPrioritizedActiveWindow(
            schedules = listOf(stillHasTime),
            normalizedPkg = "com.instagram.android",
            nowMs = laterSameDayMs,
            todayKey = todayKey
        )
        assertEquals("vault_open", selectedBeforeExhausted?.id)
        assertFalse(AccessRepository.shouldAutoDeleteSettledVaultSchedule(stillHasTime, laterSameDayMs, todayKey))

        // Now all 10m (600s) are used up -> returns null (popup can now fire!) and flags auto-delete
        val usedUp = stillHasTime.copy(usedShortFormSeconds = 600)
        val selectedAfterExhausted = AccessRepository.selectPrioritizedActiveWindow(
            schedules = listOf(usedUp),
            normalizedPkg = "com.instagram.android",
            nowMs = laterSameDayMs,
            todayKey = todayKey
        )
        assertNull(selectedAfterExhausted)
        assertTrue(AccessRepository.shouldAutoDeleteSettledVaultSchedule(usedUp, laterSameDayMs, todayKey))
    }

    @Test
    fun exhaustedVaultPassFallsBackToNextOpenVaultPassBeforePopup() {
        val startMs = epochAt(2026, Calendar.DECEMBER, 13, 15, 0)
        val nowMs = epochAt(2026, Calendar.DECEMBER, 13, 15, 10)
        val todayKey = AccessRepository.dateKeyForEpoch(nowMs)

        val exhausted = vaultSchedule(
            id = "vault_done",
            startEpochMs = startMs,
            durationMinutes = 5,
            usedSeconds = 300
        )
        val secondOpen = vaultSchedule(
            id = "vault_next",
            targetPackage = "ALL",
            startEpochMs = startMs + 60_000L,
            durationMinutes = 10,
            usedSeconds = 60
        )

        val selected = AccessRepository.selectPrioritizedActiveWindow(
            schedules = listOf(exhausted, secondOpen),
            normalizedPkg = "com.instagram.android",
            nowMs = nowMs,
            todayKey = todayKey
        )

        assertEquals("vault_next", selected?.id)
        assertTrue(AccessRepository.shouldAutoDeleteSettledVaultSchedule(exhausted, nowMs, todayKey))
        assertFalse(AccessRepository.shouldAutoDeleteSettledVaultSchedule(secondOpen, nowMs, todayKey))
    }

    @Test
    fun midnightSettlementGateOnlyAllowsTransferAfter12AM() {
        val beforeMidnight = epochAt(2026, Calendar.DECEMBER, 13, 23, 59)
        val afterMidnight = epochAt(2026, Calendar.DECEMBER, 14, 0, 1)

        val day13 = AccessRepository.dateKeyForEpoch(beforeMidnight)
        val day14 = AccessRepository.dateKeyForEpoch(afterMidnight)

        // At 11:59 PM on Dec 13, Dec 13 is NOT over -> never auto-update Vault mid-day
        assertFalse(AccessRepository.isDayOverForMidnightSettlement(day13, day13))

        // At 12:01 AM on Dec 14, Dec 13 IS over -> auto-update Vault now
        assertTrue(AccessRepository.isDayOverForMidnightSettlement(day13, day14))

        // Leftover open Vault pass from Dec 13 is kept at 11:59 PM, then flagged for midnight settle & auto-delete at 12:01 AM
        val openVault = vaultSchedule(
            id = "vault_leftover",
            startEpochMs = epochAt(2026, Calendar.DECEMBER, 13, 18, 0),
            durationMinutes = 15,
            usedSeconds = 180
        )
        assertFalse(AccessRepository.shouldAutoDeleteSettledVaultSchedule(openVault, beforeMidnight, day13))
        assertTrue(AccessRepository.shouldAutoDeleteSettledVaultSchedule(openVault, afterMidnight, day14))
    }

    @Test
    fun neuralGuardTopPriorityOverridesActiveVaultTime() {
        val nowMs = epochAt(2026, Calendar.DECEMBER, 13, 22, 15)

        // Armed Neural Guard with risk >= threshold MUST pop up even while open Vault time is running
        assertTrue(
            com.example.service.ScrollShieldAccessibilityService.shouldNeuralGuardOverrideActiveVault(
                maturityStage = com.example.data.local.NeuralMaturityStage.READY.name,
                autoGuardPausedByUser = false,
                currentRisk = 0.72f,
                effectiveThreshold = 0.65f,
                nowMs = nowMs,
                overrideUntilMs = 0L
            )
        )

        // Exact threshold match also triggers without fail
        assertTrue(
            com.example.service.ScrollShieldAccessibilityService.shouldNeuralGuardOverrideActiveVault(
                maturityStage = com.example.data.local.NeuralMaturityStage.READY.name,
                autoGuardPausedByUser = false,
                currentRisk = 0.65f,
                effectiveThreshold = 0.65f,
                nowMs = nowMs,
                overrideUntilMs = nowMs
            )
        )

        // Respects explicit user false-alarm cooldown or manual pause
        assertFalse(
            com.example.service.ScrollShieldAccessibilityService.shouldNeuralGuardOverrideActiveVault(
                maturityStage = com.example.data.local.NeuralMaturityStage.READY.name,
                autoGuardPausedByUser = false,
                currentRisk = 0.90f,
                effectiveThreshold = 0.65f,
                nowMs = nowMs,
                overrideUntilMs = nowMs + 60_000L
            )
        )
        assertFalse(
            com.example.service.ScrollShieldAccessibilityService.shouldNeuralGuardOverrideActiveVault(
                maturityStage = com.example.data.local.NeuralMaturityStage.READY.name,
                autoGuardPausedByUser = true,
                currentRisk = 0.90f,
                effectiveThreshold = 0.65f,
                nowMs = nowMs,
                overrideUntilMs = 0L
            )
        )
    }

    @Test
    fun globalStrictFlagMatchesAllShieldedRulesWithoutDrift() {
        val baseRules = AccessRepository.defaultMonitoredPlatforms()

        // Default: none locked -> global strict must be false
        assertFalse(AccessRepository.computeSyncedStrictModeFlag(baseRules))

        // Partial per-app lockdown (only 1 app locked) -> global strict remains false
        val partialLock = baseRules.mapIndexed { idx, r ->
            if (idx == 0) r.copy(strictLockdown = true) else r
        }
        assertFalse(AccessRepository.computeSyncedStrictModeFlag(partialLock))

        // All shielded apps locked (even when one app is excluded via shieldEnabled = false) -> global strict is true
        val mixedWithExcluded = baseRules.mapIndexed { idx, r ->
            if (idx == baseRules.lastIndex) r.copy(shieldEnabled = false, strictLockdown = false)
            else r.copy(shieldEnabled = true, strictLockdown = true)
        }
        assertTrue(AccessRepository.computeSyncedStrictModeFlag(mixedWithExcluded))

        // All apps excluded -> global strict is false
        val allExcluded = baseRules.map { it.copy(shieldEnabled = false, strictLockdown = false) }
        assertFalse(AccessRepository.computeSyncedStrictModeFlag(allExcluded))
    }
}
