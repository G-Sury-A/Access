package com.example.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessWidgetScheduleHelperTest {

    @Test
    fun snapsToNextQuarterHourWhenIdle() {
        val base = 1_700_000_000_000L
        val aligned = base - (base % AccessWidgetScheduleHelper.DEFAULT_PERIODIC_INTERVAL_MS)
        val now = aligned + 3L * 60_000L // :03 past the quarter
        val next = AccessWidgetScheduleHelper.computeNextRefreshAtMs(nowMs = now)
        assertEquals(aligned + 15L * 60_000L, next)
    }

    @Test
    fun refreshesEveryMinuteDuringActiveFocusLockdown() {
        val now = 1_700_000_010_000L // 10s into minute
        val lockUntil = now + 20L * 60_000L
        val next = AccessWidgetScheduleHelper.computeNextRefreshAtMs(
            nowMs = now,
            focusLockdownUntilMs = lockUntil
        )
        val expectedMin = now + AccessWidgetScheduleHelper.MIN_REFRESH_INTERVAL_MS
        assertTrue("Expected refresh within ~1 min during Focus Lockdown, got ${next - now}ms",
            next in expectedMin..(now + 120_000L))
    }

    @Test
    fun honorsUpcomingScheduleBoundaryWithinWindow() {
        val base = 1_700_000_000_000L
        val aligned = base - (base % AccessWidgetScheduleHelper.DEFAULT_PERIODIC_INTERVAL_MS)
        val now = aligned + 60_000L
        val windowStart = now + 4L * 60_000L
        val next = AccessWidgetScheduleHelper.computeNextRefreshAtMs(
            nowMs = now,
            upcomingBoundaryEpochMs = listOf(windowStart)
        )
        assertEquals(windowStart + 1_500L, next)
    }

    @Test
    fun enforcesOneMinuteMinimumFloor() {
        val now = 1_700_000_000_000L
        val immediateBoundary = now + 10_000L
        val next = AccessWidgetScheduleHelper.computeNextRefreshAtMs(
            nowMs = now,
            upcomingBoundaryEpochMs = listOf(immediateBoundary)
        )
        assertEquals(now + AccessWidgetScheduleHelper.MIN_REFRESH_INTERVAL_MS, next)
    }
}
