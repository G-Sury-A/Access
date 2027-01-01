package com.example.widget

/**
 * Pure-Kotlin refresh schedule calculator for home-screen widgets.
 * Computes the next battery-friendly AlarmManager wake timestamp so widgets stay fresh
 * across Focus Lock countdowns, Calendar window boundaries, hourly Neural rollovers, and midnight.
 */
object AccessWidgetScheduleHelper {

    const val MIN_REFRESH_INTERVAL_MS = 60_000L
    const val DEFAULT_PERIODIC_INTERVAL_MS = 15L * 60_000L
    private const val MINUTE_MS = 60_000L
    private const val BOUNDARY_GRACE_MS = 1_500L

    fun computeNextRefreshAtMs(
        nowMs: Long,
        focusLockdownUntilMs: Long = 0L,
        upcomingBoundaryEpochMs: List<Long> = emptyList()
    ): Long {
        val candidates = mutableListOf<Long>()

        // Next 15-minute wall-clock quarter boundary (:00, :15, :30, :45)
        val remainder = nowMs % DEFAULT_PERIODIC_INTERVAL_MS
        val nextQuarter = if (remainder == 0L) {
            nowMs + DEFAULT_PERIODIC_INTERVAL_MS
        } else {
            nowMs + (DEFAULT_PERIODIC_INTERVAL_MS - remainder)
        }
        candidates.add(nextQuarter)

        // When Focus Lockdown is active, refresh at the next whole minute (and exact expiry + grace)
        if (focusLockdownUntilMs > nowMs) {
            val minRem = nowMs % MINUTE_MS
            val nextMinute = nowMs + (MINUTE_MS - minRem) + BOUNDARY_GRACE_MS
            candidates.add(nextMinute)
            candidates.add(focusLockdownUntilMs + BOUNDARY_GRACE_MS)
        }

        // Include any upcoming schedule start/end or expiry boundary within the next 15 minutes
        val maxWindowMs = nowMs + DEFAULT_PERIODIC_INTERVAL_MS
        for (boundary in upcomingBoundaryEpochMs) {
            if (boundary in (nowMs + 1L)..maxWindowMs) {
                candidates.add(boundary + BOUNDARY_GRACE_MS)
            }
        }

        val earliest = candidates.minOrNull() ?: (nowMs + DEFAULT_PERIODIC_INTERVAL_MS)
        return earliest.coerceIn(nowMs + MIN_REFRESH_INTERVAL_MS, nowMs + DEFAULT_PERIODIC_INTERVAL_MS)
    }
}
