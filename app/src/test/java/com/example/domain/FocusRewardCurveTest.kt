package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusRewardCurveTest {

    @Test
    fun exactUserAnchorValuesAndMaxCapMatchSpec() {
        assertEquals(20, FocusRewardCurve.vaultRewardMinutes(120))
        assertEquals(27, FocusRewardCurve.vaultRewardMinutes(135))
        assertEquals(45, FocusRewardCurve.vaultRewardMinutes(240))
        assertEquals(45, FocusRewardCurve.vaultRewardMinutes(300))
        assertEquals(0, FocusRewardCurve.vaultRewardMinutes(0))
        assertEquals(2, FocusRewardCurve.vaultRewardMinutes(15))
    }

    @Test
    fun rewardCurveIsMonotonicallyNonDecreasingAcrossEveryMinute() {
        var prev = 0
        for (mins in 0..260) {
            val current = FocusRewardCurve.vaultRewardMinutes(mins)
            assertTrue("Reward dropped at ${mins}m: $current < $prev", current >= prev)
            assertTrue("Reward exceeded 45m cap at ${mins}m: $current", current <= FocusRewardCurve.MAX_VAULT_REWARD_MINUTES)
            prev = current
        }
    }

    @Test
    fun sweetSpotsProduceOutOfProportionJumps() {
        assertTrue(FocusRewardCurve.isSweetSpot(75))
        assertTrue(FocusRewardCurve.isSweetSpot(135))
        assertTrue(FocusRewardCurve.isSweetSpot(195))
        assertTrue(FocusRewardCurve.isSweetSpot(240))
        assertFalse(FocusRewardCurve.isSweetSpot(120))

        // 2h -> 2h 15m jumps +7m total (+5m jump on the last 5m notch alone)
        val jumpTo215 = FocusRewardCurve.vaultRewardMinutes(135) - FocusRewardCurve.vaultRewardMinutes(130)
        assertTrue("Expected sweet-spot jump at 2h 15m >= 4m, got $jumpTo215", jumpTo215 >= 4)

        val jumpTo115 = FocusRewardCurve.vaultRewardMinutes(75) - FocusRewardCurve.vaultRewardMinutes(70)
        assertTrue("Expected sweet-spot jump at 1h 15m >= 3m, got $jumpTo115", jumpTo115 >= 3)

        val nextAfter2h = FocusRewardCurve.nextSweetSpotAfter(120)
        assertNotNull(nextAfter2h)
        assertEquals(135, nextAfter2h?.durationMinutes)
        assertEquals(27, nextAfter2h?.rewardMinutes)
    }

    @Test
    fun pointsScaleLinearlyAndSnapRespectsDialBounds() {
        assertEquals(45, FocusRewardCurve.pointsForSession(15))
        assertEquals(360, FocusRewardCurve.pointsForSession(120))
        assertEquals(720, FocusRewardCurve.pointsForSession(240))
        assertEquals(15, FocusRewardCurve.snapToDialStep(5))
        assertEquals(240, FocusRewardCurve.snapToDialStep(999))
        assertEquals(135, FocusRewardCurve.snapToDialStep(136))
    }
}
