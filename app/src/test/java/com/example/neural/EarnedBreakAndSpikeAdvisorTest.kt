package com.example.neural

import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralOutcome
import com.example.data.local.UrgeTelemetryEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar

class EarnedBreakAndSpikeAdvisorTest {

    private fun loadBundledJson(): String {
        val stream = javaClass.classLoader?.getResourceAsStream("urge_neural_pretrained.json")
        return stream?.bufferedReader()?.use { it.readText() }
            ?: File("src/test/resources/urge_neural_pretrained.json").takeIf { it.exists() }?.readText()
            ?: File("app/src/main/assets/urge_neural_pretrained.json").readText()
    }

    @Test
    fun earnedBreakAllowsFocusedDaytimeBreakAndBlocksUnsafeCases() {
        val model = EarnedBreakModel()
        assertTrue(
            "V3 earnedBreakHead must deserialize from asset JSON",
            model.deserializeFromAssetJson(loadBundledJson())
        )

        // 75m sustained focus, 0 recent bursts, calm switching, afternoon high-urge window -> ALLOWED
        val allowed = model.evaluate(
            focusMinutes = 75f,
            burst60m = 0,
            appSwitchCount5m = 1,
            contextState = NeuralContextState.WORK_FOCUS,
            isCharging = false,
            hourOfDay = 16,
            cooldownActive = false,
            currentUrgeRisk = 0.78f,
            rolling7dUrgeRate = 0.45f
        )
        assertTrue("Expected earned break allowed, prob=${allowed.probability}", allowed.allowed)
        assertTrue(allowed.message.contains("won't count as an urge"))
        assertTrue(allowed.message.contains("1h 15m"))

        // Short focus rebound loop -> BLOCKED
        val rebound = model.evaluate(
            focusMinutes = 12f,
            burst60m = 4,
            appSwitchCount5m = 5,
            contextState = NeuralContextState.POST_SESSION_REBOUND,
            isCharging = false,
            hourOfDay = 16,
            cooldownActive = false,
            currentUrgeRisk = 0.85f,
            rolling7dUrgeRate = 0.65f
        )
        assertFalse(rebound.allowed)

        // Late-night charging bed binge -> BLOCKED even after long focus
        val lateNight = model.evaluate(
            focusMinutes = 120f,
            burst60m = 0,
            appSwitchCount5m = 0,
            contextState = NeuralContextState.LATE_NIGHT_CHARGING,
            isCharging = true,
            hourOfDay = 23,
            cooldownActive = false,
            currentUrgeRisk = 0.90f,
            rolling7dUrgeRate = 0.50f
        )
        assertFalse(lateNight.allowed)

        // Inside 90m cooldown -> BLOCKED
        val cooldown = model.evaluate(
            focusMinutes = 80f,
            burst60m = 0,
            appSwitchCount5m = 0,
            contextState = NeuralContextState.WORK_FOCUS,
            isCharging = false,
            hourOfDay = 15,
            cooldownActive = true,
            currentUrgeRisk = 0.76f,
            rolling7dUrgeRate = 0.45f
        )
        assertFalse(cooldown.allowed)
    }

    @Test
    fun preSpikePredictorAlertsBeforePeakAndDeduplicatesSlot() {
        val curve = (0 until 24).map { h ->
            val isPeak = h == 21
            HourlyCurvePoint(
                hour = h,
                baselinePercent = if (isPeak) 72 else 12,
                liveDeltaPercent = 0,
                displayPercent = if (isPeak) 72 else 12,
                baseCount = if (isPeak) 4.0f else 0f,
                baseDev = 0.5f,
                upperBound = if (isPeak) 7.0f else 2.0f,
                isPatternActive = isPeak,
                isCurrentHour = h == 20,
                liveCount = 0,
                status = if (isPeak) HourLiveStatus.IN_PATTERN else HourLiveStatus.BELOW_PATTERN,
                dominantContext = if (isPeak) NeuralContextState.EVENING_WINDDOWN else null,
                surgeCandidateDays = 0,
                escalationCandidateDays = 0
            )
        }
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.FRIDAY - 1, 25, 20, 40, 0) // 8:40 PM -> 20m before 9 PM spike
            set(Calendar.MILLISECOND, 0)
        }
        val alert = PreSpikePredictor.evaluateUpcomingSpike(
            curvePoints = curve,
            events = emptyList(),
            nowMs = cal.timeInMillis,
            lastAlertSlotKey = null
        )
        assertNotNull(alert)
        assertEquals(21, alert!!.targetHour)
        assertEquals(20, alert.minutesUntil)
        assertTrue(alert.title.contains("9 PM"))

        // Second check for same slot key must stay silent (rate-limited)
        val duplicate = PreSpikePredictor.evaluateUpcomingSpike(
            curvePoints = curve,
            events = emptyList(),
            nowMs = cal.timeInMillis,
            lastAlertSlotKey = alert.dateKey
        )
        assertNull(duplicate)

        // Early in the hour (8:05 PM) -> too early to notify
        val tooEarlyCal = (cal.clone() as Calendar).apply { set(Calendar.MINUTE, 5) }
        val tooEarly = PreSpikePredictor.evaluateUpcomingSpike(
            curvePoints = curve,
            events = emptyList(),
            nowMs = tooEarlyCal.timeInMillis,
            lastAlertSlotKey = null
        )
        assertNull(tooEarly)
    }

    @Test
    fun dayAwareInsightsHighlightPeakDayEarnedBreaksAndNextSpike() {
        val events = buildList {
            repeat(6) { idx ->
                add(
                    UrgeTelemetryEvent(
                        id = "fri_$idx",
                        timestampMs = 1000L * idx,
                        hourOfDay = 21,
                        dayOfWeek = Calendar.FRIDAY,
                        outcome = NeuralOutcome.SCROLLED.name
                    )
                )
            }
            repeat(6) { idx ->
                add(
                    UrgeTelemetryEvent(
                        id = "wed_$idx",
                        timestampMs = 2000L * idx,
                        hourOfDay = 10,
                        dayOfWeek = Calendar.WEDNESDAY,
                        outcome = NeuralOutcome.CALM_CHECKIN.name
                    )
                )
            }
            repeat(4) { idx ->
                add(
                    UrgeTelemetryEvent(
                        id = "mon_$idx",
                        timestampMs = 3000L * idx,
                        hourOfDay = 14,
                        dayOfWeek = Calendar.MONDAY,
                        outcome = NeuralOutcome.BLOCKED.name
                    )
                )
            }
        }
        val curve = (0 until 24).map { h ->
            HourlyCurvePoint(
                hour = h,
                baselinePercent = if (h == 21) 70 else 10,
                liveDeltaPercent = 0,
                displayPercent = if (h == 21) 70 else 10,
                baseCount = if (h == 21) 4.0f else 0f,
                baseDev = 0.5f,
                upperBound = if (h == 21) 7.0f else 2.0f,
                isPatternActive = h == 21,
                isCurrentHour = h == 19,
                liveCount = 0,
                status = if (h == 21) HourLiveStatus.IN_PATTERN else HourLiveStatus.BELOW_PATTERN,
                dominantContext = if (h == 21) NeuralContextState.EVENING_WINDDOWN else null,
                surgeCandidateDays = 0,
                escalationCandidateDays = 0
            )
        }
        val nowCal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 19) }
        val insights = PreSpikePredictor.buildDayAwareInsights(
            events = events,
            curvePoints = curve,
            earnedBreaksCount = 3,
            nowMs = nowCal.timeInMillis
        )
        assertTrue(insights.any { it.contains("Fridays") })
        assertTrue(insights.any { it.contains("3 earned breaks") })
        assertTrue(insights.any { it.contains("9 PM") })
    }
}
