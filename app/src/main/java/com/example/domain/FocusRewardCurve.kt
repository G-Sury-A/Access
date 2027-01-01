package com.example.domain

import kotlin.math.roundToInt

/**
 * Single source of truth for Access's universal Focus Lockdown Vault reward curve.
 *
 * Rewards scale proportionally from 15m (2m) up to 4h Deep (45m permanent Vault cap),
 * punctuated by out-of-proportion quarter-hour "sweet spots" — most notably
 * 2h (20m) → 2h 15m (27m) — so committing just 5–15 extra minutes yields a visible jump.
 *
 * Pure Kotlin (zero Android dependencies) for direct JVM unit testing.
 */
object FocusRewardCurve {

    const val MIN_DURATION_MINUTES = 15
    const val MAX_DURATION_MINUTES = 240
    const val STEP_MINUTES = 5
    const val MAX_VAULT_REWARD_MINUTES = 45

    data class RewardSweetSpot(
        val durationMinutes: Int,
        val rewardMinutes: Int,
        val bonusDeltaMinutes: Int,
        val shortLabel: String
    )

    val sweetSpots: List<RewardSweetSpot> = listOf(
        RewardSweetSpot(durationMinutes = 75, rewardMinutes = 13, bonusDeltaMinutes = 3, shortLabel = "1h 15m"),
        RewardSweetSpot(durationMinutes = 135, rewardMinutes = 27, bonusDeltaMinutes = 5, shortLabel = "2h 15m"),
        RewardSweetSpot(durationMinutes = 195, rewardMinutes = 39, bonusDeltaMinutes = 4, shortLabel = "3h 15m"),
        RewardSweetSpot(durationMinutes = 240, rewardMinutes = 45, bonusDeltaMinutes = 5, shortLabel = "4h Deep")
    )

    private val sweetSpotByDuration: Map<Int, RewardSweetSpot> = sweetSpots.associateBy { it.durationMinutes }

    /**
     * Exact monotonic lookup table for 5-minute dial notches (15..240).
     * Non-multiple-of-5 durations are rounded down to the nearest completed 5-minute notch
     * so rewards never over-grant compared to what the dial displays.
     */
    private val exactNotchRewards: Map<Int, Int> = mapOf(
        15 to 2, 20 to 2, 25 to 3,
        30 to 4, 35 to 4, 40 to 5,
        45 to 6, 50 to 7, 55 to 8,
        60 to 9, 65 to 9, 70 to 10,
        75 to 13, 80 to 14, 85 to 14,
        90 to 15, 95 to 16, 100 to 16,
        105 to 17, 110 to 18, 115 to 19,
        120 to 20, 125 to 21, 130 to 22,
        135 to 27, 140 to 28, 145 to 28,
        150 to 29, 155 to 30, 160 to 30,
        165 to 31, 170 to 32, 175 to 33,
        180 to 34, 185 to 35, 190 to 35,
        195 to 39, 200 to 40, 205 to 40,
        210 to 41, 215 to 42, 220 to 42,
        225 to 43, 230 to 44, 235 to 44,
        240 to 45
    )

    fun snapToDialStep(durationMinutes: Int): Int {
        val clamped = durationMinutes.coerceIn(MIN_DURATION_MINUTES, MAX_DURATION_MINUTES)
        val steps = ((clamped - MIN_DURATION_MINUTES).toFloat() / STEP_MINUTES).roundToInt()
        return (MIN_DURATION_MINUTES + steps * STEP_MINUTES)
            .coerceIn(MIN_DURATION_MINUTES, MAX_DURATION_MINUTES)
    }

    fun vaultRewardMinutes(durationMinutes: Int): Int {
        if (durationMinutes < MIN_DURATION_MINUTES) return 0
        val clamped = durationMinutes.coerceIn(MIN_DURATION_MINUTES, MAX_DURATION_MINUTES)
        val flooredNotch = (clamped / STEP_MINUTES) * STEP_MINUTES
        return (exactNotchRewards[flooredNotch] ?: 0).coerceIn(0, MAX_VAULT_REWARD_MINUTES)
    }

    fun pointsForSession(durationMinutes: Int): Int {
        return durationMinutes.coerceIn(MIN_DURATION_MINUTES, MAX_DURATION_MINUTES) * 3
    }

    fun isSweetSpot(durationMinutes: Int): Boolean {
        return durationMinutes in sweetSpotByDuration
    }

    fun sweetSpotAt(durationMinutes: Int): RewardSweetSpot? {
        return sweetSpotByDuration[durationMinutes]
    }

    fun sweetSpotBonusDelta(durationMinutes: Int): Int {
        return sweetSpotByDuration[durationMinutes]?.bonusDeltaMinutes ?: 0
    }

    fun nextSweetSpotAfter(durationMinutes: Int): RewardSweetSpot? {
        return sweetSpots.firstOrNull { it.durationMinutes > durationMinutes }
    }

    fun formatDurationCompact(durationMinutes: Int): String {
        val clamped = durationMinutes.coerceAtLeast(0)
        val h = clamped / 60
        val m = clamped % 60
        return when {
            clamped >= MAX_DURATION_MINUTES -> "4h Deep"
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }
}
