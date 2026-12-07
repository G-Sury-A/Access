package com.example.neural

import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

class PatternHourlyEngineTest {

    private val utcZone: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcTimeMs(year: Int, month: Int, day: Int, hour: Int, minute: Int = 10): Long {
        val cal = Calendar.getInstance(utcZone)
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, month - 1)
        cal.set(Calendar.DAY_OF_MONTH, day)
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun makeUrgeEvent(
        id: String,
        tsMs: Long,
        pkg: String = "com.instagram.android",
        outcome: NeuralOutcome = NeuralOutcome.BLOCKED,
        source: NeuralEventSource = NeuralEventSource.AUTO_BACKGROUND,
        contextState: NeuralContextState = NeuralContextState.EVENING_WINDDOWN,
        trigger: NeuralTrigger = NeuralTrigger.AUTO_SIGNAL,
        durationSeconds: Int = 90
    ): UrgeTelemetryEvent {
        val cal = Calendar.getInstance(utcZone).apply { timeInMillis = tsMs }
        return UrgeTelemetryEvent(
            id = id,
            timestampMs = tsMs,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
            targetPackage = pkg,
            targetDisplayName = "Instagram Reels",
            trigger = trigger.name,
            sessionDurationSeconds = durationSeconds,
            outcome = outcome.name,
            source = source.name,
            contextState = contextState.name
        )
    }

    private fun promoteHour(
        engine: PatternHourlyEngine,
        hour: Int,
        dayCounts: List<Int>,
        startDay: Int = 1,
        contextState: NeuralContextState = NeuralContextState.EVENING_WINDDOWN
    ) {
        dayCounts.forEachIndexed { idx, count ->
            val day = startDay + idx
            repeat(count) { n ->
                val ts = utcTimeMs(2026, 10, day, hour, minute = 5 + n * 4)
                engine.ingestEvent(
                    makeUrgeEvent(
                        id = "promo_${hour}_${day}_$n",
                        tsMs = ts,
                        contextState = contextState
                    )
                )
            }
            // Roll over to next hour to consolidate
            engine.advanceToTime(utcTimeMs(2026, 10, day, (hour + 1) % 24, minute = 5))
        }
    }

    @Test
    fun baselineFormulaAndLockedConstantsMatchExactSpec() {
        assertEquals(0.20f, PatternHourlyEngine.NORMAL_EMA_ALPHA, 1e-6f)
        assertEquals(0.10f, PatternHourlyEngine.SURGE_CLAMP_EMA_ALPHA, 1e-6f)
        assertEquals(0.90f, PatternHourlyEngine.CLEAN_ACTIVE_HOUR_DECAY, 1e-6f)
        assertEquals(14, PatternHourlyEngine.ROLLING_WINDOW_DAYS)
        assertEquals(0.70f, PatternHourlyEngine.PROMOTION_RAMP_FACTOR, 1e-6f)
        assertEquals(0.25f, PatternHourlyEngine.DEMOTION_THRESHOLD, 1e-6f)

        // baseCount = 0 maps strictly to 6%
        assertEquals(6, PatternHourlyEngine.computeBaselinePercent(0f))
        // baseCount = 2.5 -> round(6 + 76 * (1 - exp(-1))) = 54%
        val expected25 = (6.0 + 76.0 * (1.0 - exp(-1.0))).roundToInt()
        assertEquals(expected25, PatternHourlyEngine.computeBaselinePercent(2.5f))
        // Asymptotic cap = 82% (never saturates to 99%)
        assertEquals(82, PatternHourlyEngine.computeBaselinePercent(100f))
    }

    @Test
    fun liveCountAtOrBelowBaseProducesZeroDeltaAndZeroNeighborBleed() {
        val engine = PatternHourlyEngine { utcZone }
        // Promote 13:00 (1 PM) across 3 days with counts 4, 4, 4 -> avg 4.0 -> promoted at 4.0 * 0.70 = 2.8f
        promoteHour(engine, hour = 13, dayCounts = listOf(4, 4, 4), startDay = 1)
        val slot13 = engine.getSlotSnapshot(13)
        assertTrue(slot13.isPatternActive)
        assertEquals(2.8f, slot13.baseCount, 1e-3f)

        val beforePoints = engine.get24HourPoints(utcTimeMs(2026, 10, 4, 13, 1))
        assertEquals(0, beforePoints[13].liveDeltaPercent)
        assertEquals(beforePoints[13].baselinePercent, beforePoints[13].displayPercent)

        // 1 urge (< base 2.8) -> liveDeltaPercent must be 0
        engine.ingestEvent(makeUrgeEvent("d4_1", utcTimeMs(2026, 10, 4, 13, 10)))
        val snap1 = engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 4, 13, 12))
        assertEquals(1, snap1.liveCount)
        assertEquals(0, snap1.liveDeltaPercent)
        assertEquals(snap1.baselinePercent, snap1.displayPercent)

        // 2 urges (< base 2.8) -> still liveDeltaPercent == 0
        engine.ingestEvent(makeUrgeEvent("d4_2", utcTimeMs(2026, 10, 4, 13, 20)))
        val snap2 = engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 4, 13, 22))
        assertEquals(2, snap2.liveCount)
        assertEquals(0, snap2.liveDeltaPercent)

        // Pure helper check: liveCount == baseCount (3 <= 3.0) -> 0
        assertEquals(0, PatternHourlyEngine.computeLiveDeltaPercent(true, 3.0f, 3))

        // 5 urges (> base 2.8) -> exact excess formula
        engine.ingestEvent(makeUrgeEvent("d4_3", utcTimeMs(2026, 10, 4, 13, 28)))
        engine.ingestEvent(makeUrgeEvent("d4_4", utcTimeMs(2026, 10, 4, 13, 36)))
        engine.ingestEvent(makeUrgeEvent("d4_5", utcTimeMs(2026, 10, 4, 13, 44)))
        val afterPoints = engine.get24HourPoints(utcTimeMs(2026, 10, 4, 13, 46))
        val expectedExcessDelta = (25.0 * (1.0 - exp(-(5.0 - 2.8) / max(2.8, 1.5)))).roundToInt()
        assertEquals(expectedExcessDelta, afterPoints[13].liveDeltaPercent)
        assertEquals(
            minOf(95, afterPoints[13].baselinePercent + expectedExcessDelta),
            afterPoints[13].displayPercent
        )

        // Zero mid-hour mutation of learned baseCount
        assertEquals(2.8f, engine.getSlotSnapshot(13).baseCount, 1e-4f)

        // Strict zero neighbor bleed: H-1 (12:00), H+1 (14:00), and all other 23 hours are untouched
        for (h in 0 until 24) {
            if (h == 13) continue
            assertEquals("Neighbor hour $h must have 0 liveDelta", 0, afterPoints[h].liveDeltaPercent)
            assertEquals("Neighbor hour $h displayPct changed", beforePoints[h].displayPercent, afterPoints[h].displayPercent)
            assertEquals("Neighbor hour $h baselinePct changed", beforePoints[h].baselinePercent, afterPoints[h].baselinePercent)
        }
    }

    @Test
    fun quietHourSurgeExpiryAt14DaysAndSlowBuildupPromotionAt70Percent() {
        val engine = PatternHourlyEngine { utcZone }

        // Day 1 (Oct 1) at 15:00 -> quiet hour, stays inactive, candidate #1
        engine.ingestEvent(makeUrgeEvent("q1", utcTimeMs(2026, 10, 1, 15, 10)))
        engine.ingestEvent(makeUrgeEvent("q1b", utcTimeMs(2026, 10, 1, 15, 25)))
        // Check quiet-hour live delta formula while active in hour 15: round(35 * (1 - exp(-2 / 2.5)))
        val quietSnap = engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 1, 15, 30))
        val expectedQuietDelta = (35.0 * (1.0 - exp(-2.0 / 2.5))).roundToInt()
        assertEquals(expectedQuietDelta, quietSnap.liveDeltaPercent)
        assertEquals(6 + expectedQuietDelta, quietSnap.displayPercent)

        engine.advanceToTime(utcTimeMs(2026, 10, 1, 16, 0))
        assertFalse(engine.getSlotSnapshot(15).isPatternActive)
        assertEquals(0f, engine.getSlotSnapshot(15).baseCount, 1e-6f)
        assertEquals(1, engine.getSlotSnapshot(15).surgeCandidates.size)

        // Day 16 (Oct 17 = 16 days later, > 14-day window) -> Oct 1 expires!
        engine.ingestEvent(makeUrgeEvent("q2", utcTimeMs(2026, 10, 17, 15, 10)))
        engine.ingestEvent(makeUrgeEvent("q2b", utcTimeMs(2026, 10, 17, 15, 20)))
        engine.ingestEvent(makeUrgeEvent("q2c", utcTimeMs(2026, 10, 17, 15, 30)))
        engine.advanceToTime(utcTimeMs(2026, 10, 17, 16, 0))
        assertFalse("Expired Oct 1 candidate should not count", engine.getSlotSnapshot(15).isPatternActive)
        assertEquals(1, engine.getSlotSnapshot(15).surgeCandidates.size)

        // Oct 18 (3 urges) -> 2/3 days
        repeat(3) { i ->
            engine.ingestEvent(makeUrgeEvent("q3_$i", utcTimeMs(2026, 10, 18, 15, 10 + i * 5)))
        }
        engine.advanceToTime(utcTimeMs(2026, 10, 18, 16, 0))
        assertFalse(engine.getSlotSnapshot(15).isPatternActive)
        assertEquals(2, engine.getSlotSnapshot(15).surgeCandidates.size)

        // Oct 19 (6 urges) -> 3 distinct days within 14d -> avg = (3+3+6)/3 = 4.0 -> promote at 4.0 * 0.70 = 2.8f
        repeat(6) { i ->
            engine.ingestEvent(makeUrgeEvent("q4_$i", utcTimeMs(2026, 10, 19, 15, 5 + i * 5)))
        }
        engine.advanceToTime(utcTimeMs(2026, 10, 19, 16, 0))
        val slot15 = engine.getSlotSnapshot(15)
        assertTrue(slot15.isPatternActive)
        assertEquals(2.8f, slot15.baseCount, 1e-3f)
        assertTrue(slot15.surgeCandidates.isEmpty())
    }

    @Test
    fun activeHourHugeSpikeClampsAtUpperBoundWithAlpha10AndEscalatesAfter3SpikeDays() {
        val engine = PatternHourlyEngine { utcZone }
        // Promote 21:00 with counts (3, 3, 3) -> baseCount = 3.0 * 0.70 = 2.1f, baseDev = 0f
        promoteHour(engine, hour = 21, dayCounts = listOf(3, 3, 3), startDay = 1)
        val slot = engine.getSlotSnapshot(21)
        assertTrue(slot.isPatternActive)
        assertEquals(2.1f, slot.baseCount, 1e-3f)

        val expectedUpper1 = (2.1 + maxOf(0.0, 1.5 * sqrt(2.1), 2.0)).toFloat()
        assertEquals(expectedUpper1, PatternHourlyEngine.computeUpperBound(slot.baseCount, slot.baseDev), 1e-3f)

        // Day 4: massive spike of 12 urges (> upperBound ~4.27)
        repeat(12) { i ->
            engine.ingestEvent(makeUrgeEvent("sp4_$i", utcTimeMs(2026, 10, 4, 21, 2 + i * 3)))
        }
        val liveSnap = engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 4, 21, 50))
        assertEquals(HourLiveStatus.ACTIVE_HOUR_SURGE, liveSnap.status)
        assertTrue("Display pct must be capped <= 95", liveSnap.displayPercent <= 95)

        // Consolidate Day 4: clamped to upperBound with SURGE_CLAMP_EMA_ALPHA = 0.10f
        engine.advanceToTime(utcTimeMs(2026, 10, 4, 22, 0))
        val expectedAfterDay4 = 0.90f * 2.1f + 0.10f * expectedUpper1
        assertEquals(expectedAfterDay4, slot.baseCount, 1e-3f)
        assertEquals(1, slot.escalationCandidates.size)

        // Day 5: 2nd spike of 12 urges -> still clamped, escalationCandidates = 2
        repeat(12) { i ->
            engine.ingestEvent(makeUrgeEvent("sp5_$i", utcTimeMs(2026, 10, 5, 21, 2 + i * 3)))
        }
        engine.advanceToTime(utcTimeMs(2026, 10, 5, 22, 0))
        assertEquals(2, slot.escalationCandidates.size)
        val baseAfter2Spikes = slot.baseCount
        assertTrue("2 spikes must stay clamped well below 12", baseAfter2Spikes < 4.0f)

        // Day 6: 3rd spike of 12 urges -> escalates upward cleanly and clears escalationCandidates
        repeat(12) { i ->
            engine.ingestEvent(makeUrgeEvent("sp6_$i", utcTimeMs(2026, 10, 6, 21, 2 + i * 3)))
        }
        engine.advanceToTime(utcTimeMs(2026, 10, 6, 22, 0))
        assertTrue(slot.escalationCandidates.isEmpty())
        assertTrue("3rd spike day should escalate baseCount upward", slot.baseCount > baseAfter2Spikes + 3.0f)
        assertEquals(12.0f * 0.70f, slot.baseCount, 1e-2f)
    }

    @Test
    fun fiveDayOfflineGapSkipsDecayWhileCleanActiveHoursDecayWithHysteresis() {
        val engine = PatternHourlyEngine { utcZone }
        // Promote 20:00 -> baseCount = 2.1f
        promoteHour(engine, hour = 20, dayCounts = listOf(3, 3, 3), startDay = 1)
        val initialBase = engine.getSlotSnapshot(20).baseCount
        assertEquals(2.1f, initialBase, 1e-3f)

        // Simulate 5-day offline gap (Oct 3 21:05 -> Oct 8 21:05) with zero device activity
        engine.advanceToTime(utcTimeMs(2026, 10, 8, 21, 5))
        assertEquals(
            "5-day offline gap must NOT decay learned baseline",
            initialBase,
            engine.getSlotSnapshot(20).baseCount,
            1e-5f
        )
        assertTrue(engine.getSlotSnapshot(20).isPatternActive)

        // Now mark 20:00 as device-active with 0 urges across consecutive days to verify 0.90x decay & 0.25 hysteresis
        var expected = initialBase
        var day = 9
        while (expected >= PatternHourlyEngine.DEMOTION_THRESHOLD) {
            engine.markDeviceActive(utcTimeMs(2026, 10, day, 20, 15))
            engine.advanceToTime(utcTimeMs(2026, 10, day, 21, 5))
            expected *= PatternHourlyEngine.CLEAN_ACTIVE_HOUR_DECAY
            if (expected >= PatternHourlyEngine.DEMOTION_THRESHOLD) {
                assertTrue("Must remain active above 0.25 hysteresis threshold (base=$expected)", engine.getSlotSnapshot(20).isPatternActive)
                assertEquals(expected, engine.getSlotSnapshot(20).baseCount, 1e-3f)
            } else {
                assertFalse("Must demote once decay drops below 0.25", engine.getSlotSnapshot(20).isPatternActive)
                assertEquals(0f, engine.getSlotSnapshot(20).baseCount, 1e-5f)
            }
            day++
        }
    }

    @Test
    fun fiveMinuteShieldAndJournalDedupAndUtilityFilteringAndContextShiftGuard() {
        val engine = PatternHourlyEngine { utcZone }

        // 1. Utility open filtering
        val utilityRes = engine.ingestEvent(
            makeUrgeEvent(
                id = "util_1",
                tsMs = utcTimeMs(2026, 10, 1, 14, 5),
                pkg = "com.android.settings",
                outcome = NeuralOutcome.SCROLLED,
                source = NeuralEventSource.AUTO_BACKGROUND,
                durationSeconds = 30
            )
        )
        assertTrue(utilityRes.filteredAsUtility)
        assertFalse(utilityRes.counted)
        assertEquals(0, engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 1, 14, 6)).liveCount)

        // 2. 5-minute shield + manual journal dedup (merges trigger without double counting)
        val blockRes = engine.ingestEvent(
            makeUrgeEvent(
                id = "blk_1",
                tsMs = utcTimeMs(2026, 10, 1, 14, 10),
                pkg = "com.instagram.android",
                outcome = NeuralOutcome.BLOCKED,
                source = NeuralEventSource.AUTO_BACKGROUND
            )
        )
        assertTrue(blockRes.counted)
        assertEquals(1, engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 1, 14, 11)).liveCount)

        val journalWithin5m = engine.ingestEvent(
            makeUrgeEvent(
                id = "jrn_1",
                tsMs = utcTimeMs(2026, 10, 1, 14, 13), // 3 minutes after shield block
                pkg = "com.instagram.android",
                outcome = NeuralOutcome.SCROLLED,
                source = NeuralEventSource.MANUAL_JOURNAL,
                trigger = NeuralTrigger.BOREDOM
            )
        )
        assertTrue(journalWithin5m.deduplicatedWithRecent)
        assertFalse(journalWithin5m.counted)
        assertEquals(1, engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 1, 14, 14)).liveCount)

        // Manual journal 8 minutes later (> 5m) DOES count
        val journalAfter5m = engine.ingestEvent(
            makeUrgeEvent(
                id = "jrn_2",
                tsMs = utcTimeMs(2026, 10, 1, 14, 18),
                pkg = "com.instagram.android",
                outcome = NeuralOutcome.SCROLLED,
                source = NeuralEventSource.MANUAL_JOURNAL,
                trigger = NeuralTrigger.STRESS
            )
        )
        assertFalse(journalAfter5m.deduplicatedWithRecent)
        assertTrue(journalAfter5m.counted)
        assertEquals(2, engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 1, 14, 19)).liveCount)

        // 3. Context Shift Guard: require 2 distinct days when contextMatch < 0.50
        promoteHour(
            engine,
            hour = 22,
            dayCounts = listOf(2, 2, 2),
            startDay = 2,
            contextState = NeuralContextState.EVENING_WINDDOWN
        )
        val slot22 = engine.getSlotSnapshot(22)
        assertEquals(NeuralContextState.EVENING_WINDDOWN, slot22.dominantContext())

        // Day 5: 1st day of LATE_NIGHT_CHARGING (contextMatch = 0 < 0.50) -> weights must NOT flip yet
        engine.ingestEvent(
            makeUrgeEvent(
                id = "ctx_d5",
                tsMs = utcTimeMs(2026, 10, 5, 22, 10),
                contextState = NeuralContextState.LATE_NIGHT_CHARGING
            )
        )
        engine.advanceToTime(utcTimeMs(2026, 10, 5, 23, 5))
        assertEquals(NeuralContextState.EVENING_WINDDOWN, slot22.dominantContext())

        // Day 6: 2nd distinct day of LATE_NIGHT_CHARGING -> now shifts learned context weights
        engine.ingestEvent(
            makeUrgeEvent(
                id = "ctx_d6",
                tsMs = utcTimeMs(2026, 10, 6, 22, 10),
                contextState = NeuralContextState.LATE_NIGHT_CHARGING
            )
        )
        engine.advanceToTime(utcTimeMs(2026, 10, 6, 23, 5))
        assertEquals(NeuralContextState.LATE_NIGHT_CHARGING, slot22.dominantContext())
    }

    @Test
    fun calibratingStatusAndDstSlotKeyGuardAndChronologicalMigrationReplayAndJsonRoundTrip() {
        val engine = PatternHourlyEngine { utcZone }

        // Day 1 -> CALIBRATING (activeDays < 2)
        engine.markDeviceActive(utcTimeMs(2026, 10, 1, 9, 10))
        assertEquals(HourLiveStatus.CALIBRATING, engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 1, 9, 20)).status)

        // Day 2 -> activeDays == 2 -> calibration complete
        engine.markDeviceActive(utcTimeMs(2026, 10, 2, 9, 10))
        assertNotEquals(HourLiveStatus.CALIBRATING, engine.getCurrentHourSnapshot(utcTimeMs(2026, 10, 2, 9, 20)).status)

        // Chronological day-by-day replay (deliberately passed out-of-order!)
        val historical = mutableListOf<UrgeTelemetryEvent>()
        // 3 days at 19:00 with 3 urges each (plus a deduped manual journal 2m after a block on Day 1)
        for (day in 1..3) {
            historical.add(makeUrgeEvent("h19_${day}_1", utcTimeMs(2026, 10, day, 19, 5)))
            historical.add(makeUrgeEvent("h19_${day}_2", utcTimeMs(2026, 10, day, 19, 20)))
            historical.add(makeUrgeEvent("h19_${day}_3", utcTimeMs(2026, 10, day, 19, 35)))
        }
        // Manual journal 2m after Day 1's first block -> must dedup cleanly during replay
        historical.add(
            makeUrgeEvent(
                id = "h19_1_dedup",
                tsMs = utcTimeMs(2026, 10, 1, 19, 7),
                outcome = NeuralOutcome.SCROLLED,
                source = NeuralEventSource.MANUAL_JOURNAL,
                trigger = NeuralTrigger.HABIT_LOOP
            )
        )
        // One-off anomaly at 11:00 on Day 2 ONLY -> must stay quarantined (6%, inactive)
        historical.add(makeUrgeEvent("anom_11_1", utcTimeMs(2026, 10, 2, 11, 10)))
        historical.add(makeUrgeEvent("anom_11_2", utcTimeMs(2026, 10, 2, 11, 20)))

        val replayNow = utcTimeMs(2026, 10, 4, 10, 0)
        val results = engine.rebuildFromChronologicalEvents(historical.reversed(), nowMs = replayNow)
        assertTrue(results["h19_1_dedup"]?.deduplicatedWithRecent == true)

        // 19:00 promoted at 3.0 * 0.70 = 2.1f (not inflated to 3.33 by the deduped journal!)
        assertTrue(engine.getSlotSnapshot(19).isPatternActive)
        assertEquals(2.1f, engine.getSlotSnapshot(19).baseCount, 1e-3f)

        // 11:00 one-off anomaly stays quiet (6% resting floor) with 1 surge candidate
        assertFalse(engine.getSlotSnapshot(11).isPatternActive)
        assertEquals(6, PatternHourlyEngine.computeBaselinePercent(engine.getSlotSnapshot(11).baseCount))
        assertEquals(1, engine.getSlotSnapshot(11).surgeCandidates.size)

        // DST / Timezone duplicate local slot key guard:
        // Mark Oct 4 19:00 active with 0 urges and consolidate -> decays once (*0.90)
        val beforeDecay = engine.getSlotSnapshot(19).baseCount
        engine.markDeviceActive(utcTimeMs(2026, 10, 4, 19, 10))
        engine.advanceToTime(utcTimeMs(2026, 10, 4, 20, 5))
        val afterFirstConsolidation = engine.getSlotSnapshot(19).baseCount
        assertEquals(beforeDecay * 0.90f, afterFirstConsolidation, 1e-3f)

        // Simulate clock falling back into the exact same local slot "2026-10-04#19" and rolling out again
        engine.markDeviceActive(utcTimeMs(2026, 10, 4, 19, 15))
        engine.advanceToTime(utcTimeMs(2026, 10, 4, 20, 10))
        assertEquals(
            "Duplicate local YYYY-MM-DD#HH slot must NOT double-decay on DST fallback",
            afterFirstConsolidation,
            engine.getSlotSnapshot(19).baseCount,
            1e-5f
        )

        // JSON serialization round-trip preserves full engine state
        val json = engine.serializeState()
        val restored = PatternHourlyEngine { utcZone }
        assertTrue(restored.deserializeState(json))
        assertEquals(engine.getSlotSnapshot(19).baseCount, restored.getSlotSnapshot(19).baseCount, 1e-5f)
        assertEquals(engine.getSlotSnapshot(19).isPatternActive, restored.getSlotSnapshot(19).isPatternActive)
        assertEquals(engine.getSlotSnapshot(11).surgeCandidates.size, restored.getSlotSnapshot(11).surgeCandidates.size)
        assertEquals(engine.getActiveDaysCount(), restored.getActiveDaysCount())
    }
}
