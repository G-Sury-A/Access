package com.example.neural

import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralOutcome
import com.example.data.local.UrgeTelemetryEvent
import java.util.Calendar
import java.util.Locale
import kotlin.math.exp

data class EarnedBreakDecision(
    val allowed: Boolean,
    val probability: Float,
    val focusMinutes: Int,
    val title: String,
    val message: String,
    val badgeText: String
)

data class UpcomingSpikeAlert(
    val dateKey: String,
    val targetHour: Int,
    val minutesUntil: Int,
    val predictedPercent: Int,
    val dayTypeLabel: String,
    val dominantContextLabel: String?,
    val title: String,
    val message: String
)

/**
 * Pure-Kotlin evaluator for Access V3's Earned-Break head (`8 -> 6 -> 1`),
 * trained on 40,000 samples alongside UrgeNeuralNetwork on Google Colab.
 *
 * Allows an intentional mindful break during a high-urge window ONLY when:
 *   1. The user sustained real uninterrupted focus (>= 45m),
 *   2. There is no active scrolling burst (burst60m <= 1),
 *   3. App-switching is calm (appSwitchCount5m <= 2),
 *   4. It is not a late-night charging bed binge,
 *   5. The earned-break cooldown (90m) is clear, AND
 *   6. The neural earned-break head probability meets its threshold.
 */
class EarnedBreakModel {
    private val inputSize = 8
    private val hiddenSize = 6

    private var threshold: Float = DEFAULT_THRESHOLD
    private var wIH = Array(inputSize) { FloatArray(hiddenSize) }
    private var bH = FloatArray(hiddenSize)
    private var wHO = Array(hiddenSize) { FloatArray(1) }
    private var bO = FloatArray(1)
    private var loaded: Boolean = false

    @Synchronized
    fun deserializeFromAssetJson(json: String): Boolean {
        val marker = "\"earnedBreakHead\""
        val startIdx = json.indexOf(marker)
        if (startIdx < 0) return false
        val openBrace = json.indexOf('{', startIdx + marker.length)
        if (openBrace < 0) return false
        var depth = 0
        var closeBrace = -1
        for (i in openBrace until json.length) {
            when (json[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        closeBrace = i
                        break
                    }
                }
            }
        }
        if (closeBrace < 0) return false
        val block = json.substring(openBrace, closeBrace + 1)

        return try {
            val parsedThreshold = parseFloatField(block, "threshold") ?: DEFAULT_THRESHOLD
            val ok = parseMatrixField(block, "wIH", wIH) &&
                parseArrayField(block, "bH", bH) &&
                parseMatrixField(block, "wHO", wHO) &&
                parseArrayField(block, "bO", bO)
            if (ok) {
                threshold = parsedThreshold.coerceIn(0.60f, 0.90f)
                loaded = true
            }
            ok
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun score(
        focusMinutes: Float,
        burst60m: Int,
        appSwitchCount5m: Int,
        isLateNightCharging: Boolean,
        cooldownActive: Boolean,
        currentUrgeRisk: Float,
        isWorkOrDaytimeContext: Boolean,
        rolling7dUrgeRate: Float
    ): Float {
        if (!loaded) {
            // Safe deterministic fallback if legacy asset lacks earnedBreakHead
            return if (focusMinutes >= MIN_FOCUS_MINUTES &&
                burst60m <= MAX_RECENT_BURST &&
                appSwitchCount5m <= MAX_SWITCHES_5M &&
                !isLateNightCharging &&
                !cooldownActive
            ) {
                0.85f
            } else {
                0.05f
            }
        }
        val x = floatArrayOf(
            (focusMinutes / 120f).coerceIn(0f, 1f),
            (burst60m.toFloat() / 10f).coerceIn(0f, 1f),
            (appSwitchCount5m.toFloat() / 8f).coerceIn(0f, 1f),
            if (isLateNightCharging) 1f else 0f,
            if (cooldownActive) 1f else 0f,
            currentUrgeRisk.coerceIn(0f, 1f),
            if (isWorkOrDaytimeContext) 1f else 0f,
            rolling7dUrgeRate.coerceIn(0f, 1f)
        )
        val h = FloatArray(hiddenSize)
        for (j in 0 until hiddenSize) {
            var s = bH[j]
            for (i in 0 until inputSize) s += x[i] * wIH[i][j]
            h[j] = if (s > 0f) s else 0.01f * s
        }
        var z = bO[0]
        for (j in 0 until hiddenSize) z += h[j] * wHO[j][0]
        return (1.0 / (1.0 + exp(-z.toDouble().coerceIn(-30.0, 30.0)))).toFloat()
    }

    fun evaluate(
        focusMinutes: Float,
        burst60m: Int,
        appSwitchCount5m: Int,
        contextState: NeuralContextState,
        isCharging: Boolean,
        hourOfDay: Int,
        cooldownActive: Boolean,
        currentUrgeRisk: Float,
        rolling7dUrgeRate: Float
    ): EarnedBreakDecision {
        val isLateNightCharging = (hourOfDay >= 22 || hourOfDay <= 4) && isCharging
        val isWorkOrDaytime = contextState == NeuralContextState.WORK_FOCUS ||
            contextState == NeuralContextState.MIDDAY_BREAK ||
            contextState == NeuralContextState.MORNING_WAKEUP

        val prob = score(
            focusMinutes = focusMinutes,
            burst60m = burst60m,
            appSwitchCount5m = appSwitchCount5m,
            isLateNightCharging = isLateNightCharging,
            cooldownActive = cooldownActive,
            currentUrgeRisk = currentUrgeRisk,
            isWorkOrDaytimeContext = isWorkOrDaytime,
            rolling7dUrgeRate = rolling7dUrgeRate
        )

        val hardGuardsPass = focusMinutes >= MIN_FOCUS_MINUTES &&
            burst60m <= MAX_RECENT_BURST &&
            appSwitchCount5m <= MAX_SWITCHES_5M &&
            !isLateNightCharging &&
            !cooldownActive

        val allowed = hardGuardsPass && prob >= threshold
        val roundedMins = focusMinutes.toInt().coerceAtLeast(0)
        val durationLabel = if (roundedMins >= 60) {
            val hrs = roundedMins / 60
            val rem = roundedMins % 60
            if (rem > 0) "${hrs}h ${rem}m" else "${hrs}h"
        } else {
            "${roundedMins}m"
        }

        return if (allowed) {
            EarnedBreakDecision(
                allowed = true,
                probability = prob,
                focusMinutes = roundedMins,
                title = "Earned Break",
                message = "You stayed focused for $durationLabel before this high-urge window. Enjoy a mindful breather — this won't count as an urge.",
                badgeText = "EARNED BREAK • NOT COUNTED"
            )
        } else {
            EarnedBreakDecision(
                allowed = false,
                probability = prob,
                focusMinutes = roundedMins,
                title = "",
                message = "",
                badgeText = ""
            )
        }
    }

    private fun parseFloatField(json: String, key: String): Float? {
        val marker = "\"$key\":"
        val idx = json.indexOf(marker)
        if (idx < 0) return null
        var pos = idx + marker.length
        while (pos < json.length && json[pos].isWhitespace()) pos++
        val start = pos
        while (pos < json.length && (json[pos].isDigit() || json[pos] in ".-+eE")) pos++
        return json.substring(start, pos).toFloatOrNull()
    }

    private fun extractBracketed(json: String, key: String): String? {
        val marker = "\"$key\":"
        val idx = json.indexOf(marker)
        if (idx < 0) return null
        val openIdx = json.indexOf('[', idx + marker.length)
        if (openIdx < 0) return null
        var depth = 0
        for (i in openIdx until json.length) {
            when (json[i]) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return json.substring(openIdx, i + 1)
                }
            }
        }
        return null
    }

    private fun parseFloatNumbers(slice: String): List<Float> {
        val out = ArrayList<Float>()
        var i = 0
        while (i < slice.length) {
            val c = slice[i]
            if (c.isDigit() || c == '-' || c == '+' || c == '.') {
                val start = i
                i++
                while (i < slice.length && (slice[i].isDigit() || slice[i] in ".eE-+")) i++
                slice.substring(start, i).toFloatOrNull()?.let { out.add(it) }
            } else {
                i++
            }
        }
        return out
    }

    private fun parseArrayField(json: String, key: String, dest: FloatArray): Boolean {
        val raw = extractBracketed(json, key) ?: return false
        val vals = parseFloatNumbers(raw)
        if (vals.size != dest.size || vals.any { !it.isFinite() }) return false
        for (i in dest.indices) dest[i] = vals[i]
        return true
    }

    private fun parseMatrixField(json: String, key: String, dest: Array<FloatArray>): Boolean {
        val raw = extractBracketed(json, key) ?: return false
        val vals = parseFloatNumbers(raw)
        val expected = dest.size * (dest.firstOrNull()?.size ?: 0)
        if (vals.size != expected || vals.any { !it.isFinite() }) return false
        var cursor = 0
        for (r in dest.indices) {
            for (c in dest[r].indices) dest[r][c] = vals[cursor++]
        }
        return true
    }

    companion object {
        const val DEFAULT_THRESHOLD = 0.72f
        const val MIN_FOCUS_MINUTES = 45f
        const val MAX_RECENT_BURST = 1
        const val MAX_SWITCHES_5M = 2
        const val EARNED_BREAK_COOLDOWN_MS = 90L * 60_000L
        const val EARNED_BREAK_GRACE_MS = 12L * 60_000L
    }
}

/**
 * Day-of-week-aware proactive pre-spike predictor & insight synthesizer.
 * Fires calmly 15–30 minutes ahead of an upcoming predicted urge spike hour.
 */
object PreSpikePredictor {

    private val DAY_LABELS = mapOf(
        Calendar.SUNDAY to "Sundays",
        Calendar.MONDAY to "Mondays",
        Calendar.TUESDAY to "Tuesdays",
        Calendar.WEDNESDAY to "Wednesdays",
        Calendar.THURSDAY to "Thursdays",
        Calendar.FRIDAY to "Fridays",
        Calendar.SATURDAY to "Saturdays"
    )

    fun evaluateUpcomingSpike(
        curvePoints: List<HourlyCurvePoint>,
        events: List<UrgeTelemetryEvent>,
        nowMs: Long = System.currentTimeMillis(),
        lastAlertSlotKey: String? = null
    ): UpcomingSpikeAlert? {
        if (curvePoints.size < 24) return null
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val minuteOfHour = cal.get(Calendar.MINUTE)
        // Alert calmly 15–35 minutes ahead of the next clock hour
        if (minuteOfHour < 25 || minuteOfHour > 52) return null

        val currentHour = cal.get(Calendar.HOUR_OF_DAY)
        val nextHour = (currentHour + 1) % 24
        val nextCal = Calendar.getInstance().apply {
            timeInMillis = nowMs + (60 - minuteOfHour) * 60_000L
        }
        val nextDow = nextCal.get(Calendar.DAY_OF_WEEK)
        val nextDateKey = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            nextCal.get(Calendar.YEAR),
            nextCal.get(Calendar.MONTH) + 1,
            nextCal.get(Calendar.DAY_OF_MONTH)
        )
        val slotKey = "${nextDateKey}#${String.format(Locale.US, "%02d", nextHour)}"
        if (slotKey == lastAlertSlotKey) return null

        val currentPt = curvePoints.getOrNull(currentHour) ?: return null
        val nextPt = curvePoints.getOrNull(nextHour) ?: return null
        if (!nextPt.isPatternActive && nextPt.baselinePercent < 50) return null

        val dayMultiplier = computeDayMultiplier(events, nextDow)
        val adjustedPercent = (nextPt.baselinePercent * dayMultiplier).toInt().coerceIn(0, 95)
        val risesSharply = adjustedPercent >= currentPt.baselinePercent + 12
        if (adjustedPercent < 50 && !risesSharply) return null

        val minutesUntil = 60 - minuteOfHour
        val hourLabel = formatHourShort(nextHour)
        val dayLabel = DAY_LABELS[nextDow] ?: "today"
        val ctxText = nextPt.dominantContext?.label?.let { " • $it" } ?: ""

        return UpcomingSpikeAlert(
            dateKey = slotKey,
            targetHour = nextHour,
            minutesUntil = minutesUntil,
            predictedPercent = adjustedPercent,
            dayTypeLabel = dayLabel,
            dominantContextLabel = nextPt.dominantContext?.label,
            title = "Heads up: $hourLabel urge window in ${minutesUntil}m",
            message = "On $dayLabel, your pattern rises to ${adjustedPercent}% around $hourLabel$ctxText. Stay focused now and you'll earn a mindful break."
        )
    }

    fun computeDayMultiplier(events: List<UrgeTelemetryEvent>, targetDow: Int): Float {
        if (events.size < 14) return 1.0f
        val overallPos = events.count {
            it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
        }.toFloat() / events.size.toFloat()
        if (overallPos <= 0.05f) return 1.0f

        val dayEvents = events.filter { it.dayOfWeek == targetDow }
        if (dayEvents.size < 5) return 1.0f
        val dayPos = dayEvents.count {
            it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
        }.toFloat() / dayEvents.size.toFloat()

        return (dayPos / overallPos).coerceIn(0.80f, 1.30f)
    }

    fun buildDayAwareInsights(
        events: List<UrgeTelemetryEvent>,
        curvePoints: List<HourlyCurvePoint>,
        earnedBreaksCount: Int,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val out = mutableListOf<String>()

        if (events.size >= 14) {
            val byDow = events.groupBy { it.dayOfWeek }
                .filter { it.value.size >= 4 }
                .mapValues { (_, list) ->
                    list.count {
                        it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
                    }.toFloat() / list.size.toFloat()
                }
            val peakDay = byDow.maxByOrNull { it.value }
            val calmDay = byDow.minByOrNull { it.value }
            if (peakDay != null && calmDay != null && peakDay.key != calmDay.key && (peakDay.value - calmDay.value) >= 0.12f) {
                val peakPct = (peakDay.value * 100f).toInt()
                val calmPct = (calmDay.value * 100f).toInt()
                out.add(
                    "${DAY_LABELS[peakDay.key] ?: "Peak days"} are your highest-urge days ($peakPct% urge rate vs $calmPct% on ${DAY_LABELS[calmDay.key] ?: "calm days"})."
                )
            }

            val weekendEvents = events.filter { it.dayOfWeek == Calendar.SATURDAY || it.dayOfWeek == Calendar.SUNDAY }
            val weekdayEvents = events.filter { it.dayOfWeek != Calendar.SATURDAY && it.dayOfWeek != Calendar.SUNDAY }
            if (weekendEvents.size >= 5 && weekdayEvents.size >= 10) {
                val wkndRate = weekendEvents.count {
                    it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
                }.toFloat() / weekendEvents.size
                val wkdyRate = weekdayEvents.count {
                    it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
                }.toFloat() / weekdayEvents.size
                if (wkndRate >= wkdyRate + 0.10f) {
                    out.add("Weekends run ${((wkndRate - wkdyRate) * 100).toInt()}% higher urge pressure than weekdays — consider tighter weekend schedules.")
                } else if (wkdyRate >= wkndRate + 0.10f) {
                    out.add("Weekdays carry ${((wkdyRate - wkndRate) * 100).toInt()}% higher urge pressure than weekends (work/study stress loops).")
                }
            }
        }

        if (earnedBreaksCount > 0) {
            val plural = if (earnedBreaksCount == 1) "break" else "breaks"
            out.add("You unlocked $earnedBreaksCount earned $plural after sustained focus — none counted as urges.")
        }

        // Always surface the next upcoming active spike hour
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val curHour = cal.get(Calendar.HOUR_OF_DAY)
        val nextPeak = (1..6)
            .map { offset -> (curHour + offset) % 24 }
            .firstNotNullOfOrNull { h ->
                curvePoints.getOrNull(h)?.takeIf { it.isPatternActive && it.baselinePercent >= 45 }
            }
        if (nextPeak != null) {
            val ctx = nextPeak.dominantContext?.label?.let { " • $it" } ?: ""
            out.add("Next predicted spike window: ${formatHourShort(nextPeak.hour)} (${nextPeak.baselinePercent}% baseline$ctx). You'll get a calm heads-up before it starts.")
        }

        return out
    }

    private fun formatHourShort(hour: Int): String = when {
        hour == 0 -> "12 AM"
        hour < 12 -> "$hour AM"
        hour == 12 -> "12 PM"
        else -> "${hour - 12} PM"
    }
}
