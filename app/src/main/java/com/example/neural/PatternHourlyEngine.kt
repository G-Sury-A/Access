package com.example.neural

import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class HourLiveStatus(val label: String, val badgeLabel: String) {
    CALIBRATING("Calibrating Baseline", "CALIBRATING"),
    BELOW_PATTERN("Below Pattern", "BELOW PATTERN"),
    IN_PATTERN("Within Pattern", "IN PATTERN"),
    OUT_OF_PATTERN_SURGE("Out-of-Pattern Surge", "SURGE"),
    ACTIVE_HOUR_SURGE("Active-Hour Surge", "ACTIVE SURGE")
}

data class HourlyCurvePoint(
    val hour: Int,
    val baselinePercent: Int,
    val liveDeltaPercent: Int,
    val displayPercent: Int,
    val baseCount: Float,
    val baseDev: Float,
    val upperBound: Float,
    val isPatternActive: Boolean,
    val isCurrentHour: Boolean,
    val liveCount: Int,
    val status: HourLiveStatus,
    val dominantContext: NeuralContextState?,
    val surgeCandidateDays: Int,
    val escalationCandidateDays: Int
)

data class EmergingSurgeItem(
    val hour: Int,
    val isEscalation: Boolean,
    val distinctDays: Int,
    val requiredDays: Int,
    val averageCount: Float,
    val dominantContext: NeuralContextState?
)

data class CurrentHourSnapshot(
    val hour: Int,
    val slotKey: String,
    val baselinePercent: Int,
    val liveDeltaPercent: Int,
    val displayPercent: Int,
    val baseCount: Float,
    val baseDev: Float,
    val upperBound: Float,
    val liveCount: Int,
    val isPatternActive: Boolean,
    val status: HourLiveStatus,
    val dominantContext: NeuralContextState?,
    val surgeDaysCount: Int,
    val escalationDaysCount: Int,
    val activeDaysObserved: Int,
    val isCalibrating: Boolean
)

data class IngestEventResult(
    val counted: Boolean,
    val filteredAsUtility: Boolean,
    val deduplicatedWithRecent: Boolean,
    val slotKey: String,
    val statusAtIngest: HourLiveStatus,
    val isOutOfPattern: Boolean,
    val mergedTriggerNote: String? = null
)

/**
 * Pattern-Anchored Numerical Hourly Urge Engine.
 *
 * Models 24 independent clock-hour slots (00:00..23:00) using numerical urge counts,
 * per-clock-hour consolidation guarded by local "YYYY-MM-DD#HH" keys, 14-day rolling
 * anomaly buffers, 3-day slow promotion (0.70x ramp) with hysteresis (< 0.25 demotion),
 * established-hour spike clamping (upperBound + 0.10 alpha + 3-day escalation),
 * engine-side utility filtering, 5-minute shield+journal deduplication, 2-day context
 * shift confirmation, offline-gap decay protection, and strictly isolated current-hour
 * live delta scoring with zero bleed to neighboring hours.
 *
 * Uses DeviceContextClassifier verbatim without modifying it.
 */
class PatternHourlyEngine(
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() }
) {

    data class CandidateDay(
        val dateKey: String,
        val count: Int,
        val contextName: String = NeuralContextState.MIDDAY_BREAK.name
    )

    data class ContextShiftCandidate(
        val dateKey: String,
        val contextName: String
    )

    data class RecentUrgeEpisode(
        val timestampMs: Long,
        val slotKey: String,
        val source: String,
        val targetPackage: String,
        val contextName: String,
        val trigger: String
    )

    class HourlyPatternSlot(
        val hour: Int,
        var baseCount: Float = 0f,
        var baseDev: Float = 0f,
        var isPatternActive: Boolean = false,
        var patternDays: Int = 0,
        val contextWeights: MutableMap<NeuralContextState, Float> = LinkedHashMap(),
        val surgeCandidates: MutableList<CandidateDay> = mutableListOf(),
        val escalationCandidates: MutableList<CandidateDay> = mutableListOf(),
        val contextShiftCandidates: MutableList<ContextShiftCandidate> = mutableListOf()
    ) {
        fun dominantContext(): NeuralContextState? =
            contextWeights.entries.maxByOrNull { it.value }?.key

        fun reset() {
            baseCount = 0f
            baseDev = 0f
            isPatternActive = false
            patternDays = 0
            contextWeights.clear()
            surgeCandidates.clear()
            escalationCandidates.clear()
            contextShiftCandidates.clear()
        }
    }

    private val slots: Array<HourlyPatternSlot> = Array(24) { HourlyPatternSlot(it) }

    // Active (not-yet-consolidated) local clock-hour buffer
    private var activeSlotKey: String? = null
    private var activeDateKey: String? = null
    private var activeHour: Int = -1
    private var liveCount: Int = 0
    private var wasDeviceActive: Boolean = false
    private val liveContextCounts: MutableMap<NeuralContextState, Int> = LinkedHashMap()
    private val liveTriggerCounts: MutableMap<String, Int> = LinkedHashMap()

    // Lifecycle & deduplication trackers
    private val consolidatedSlotKeys: LinkedHashSet<String> = LinkedHashSet()
    private val activeDayKeys: LinkedHashSet<String> = LinkedHashSet()
    private val recentEpisodes: MutableList<RecentUrgeEpisode> = mutableListOf()

    @Synchronized
    fun reset() {
        slots.forEach { it.reset() }
        activeSlotKey = null
        activeDateKey = null
        activeHour = -1
        liveCount = 0
        wasDeviceActive = false
        liveContextCounts.clear()
        liveTriggerCounts.clear()
        consolidatedSlotKeys.clear()
        activeDayKeys.clear()
        recentEpisodes.clear()
    }

    @Synchronized
    fun getSlotSnapshot(hour: Int): HourlyPatternSlot = slots[hour.coerceIn(0, 23)]

    @Synchronized
    fun getActiveDaysCount(): Int = activeDayKeys.size

    @Synchronized
    fun isCalibrating(): Boolean = activeDayKeys.size < CALIBRATING_ACTIVE_DAYS_REQUIRED

    @Synchronized
    fun getActivePatternHoursCount(): Int = slots.count { it.isPatternActive }

    /**
     * Marks device interactivity inside the current local clock hour without recording an urge.
     * Ensures clean active hours decay properly while offline/catch-up gap hours skip decay.
     */
    @Synchronized
    fun markDeviceActive(nowMs: Long = System.currentTimeMillis()) {
        val (dateKey, hour, slotKey) = resolveLocalSlot(nowMs)
        advanceToSlotLocked(dateKey, hour, slotKey)
        wasDeviceActive = true
        recordActiveDayLocked(dateKey)
    }

    /**
     * Advances the engine clock to [nowMs], consolidating the previously open local hour
     * if the clock has crossed an hour boundary, while skipping decay on any unvisited
     * offline/catch-up gap hours.
     */
    @Synchronized
    fun advanceToTime(nowMs: Long = System.currentTimeMillis()) {
        val (dateKey, hour, slotKey) = resolveLocalSlot(nowMs)
        advanceToSlotLocked(dateKey, hour, slotKey)
        pruneAllCandidatesLocked(dateKey)
    }

    /**
     * Ingests a telemetry event into the live buffer for its local clock hour.
     * Never mutates the active hour's learned baseline mid-hour.
     */
    @Synchronized
    fun ingestEvent(
        event: UrgeTelemetryEvent,
        monitoredPackages: Set<String> = DEFAULT_MONITORED_PACKAGES,
        wasBlockedHint: Boolean = event.outcome == NeuralOutcome.BLOCKED.name,
        wasImpulseBorrowHint: Boolean = event.note.contains("impulse borrow", ignoreCase = true)
    ): IngestEventResult {
        val (dateKey, hour, slotKey) = resolveLocalSlot(event.timestampMs)
        advanceToSlotLocked(dateKey, hour, slotKey)
        wasDeviceActive = true
        recordActiveDayLocked(dateKey)

        val outcome = NeuralOutcome.entries.firstOrNull { it.name == event.outcome }
            ?: NeuralOutcome.SCROLLED
        val contextState = resolveContextState(event)
        val slot = slots[hour]

        // Non-urge events (calm check-in, clean focus hour, resisted) mark device active
        // so active clean hours are distinguished from offline gaps, without incrementing liveCount.
        if (!outcome.isPositiveUrge) {
            val status = computeHourStatusLocked(slot, liveCount)
            return IngestEventResult(
                counted = false,
                filteredAsUtility = false,
                deduplicatedWithRecent = false,
                slotKey = slotKey,
                statusAtIngest = status,
                isOutOfPattern = false
            )
        }

        // Engine-side non-compulsive utility open filtering
        if (isNonCompulsiveUtilityOpen(event, monitoredPackages, wasBlockedHint, wasImpulseBorrowHint)) {
            val status = computeHourStatusLocked(slot, liveCount)
            return IngestEventResult(
                counted = false,
                filteredAsUtility = true,
                deduplicatedWithRecent = false,
                slotKey = slotKey,
                statusAtIngest = status,
                isOutOfPattern = false
            )
        }

        // Prune stale dedup episodes (> 10m older than incoming event)
        pruneRecentEpisodesLocked(event.timestampMs)

        // 5-minute Shield + Manual Journal deduplication (merge trigger/context without double-counting)
        val matchingDuplicate = findCrossSourceDuplicateLocked(event)
        if (matchingDuplicate != null) {
            if (event.trigger != NeuralTrigger.AUTO_SIGNAL.name && event.trigger.isNotBlank()) {
                liveTriggerCounts[event.trigger] = (liveTriggerCounts[event.trigger] ?: 0) + 1
            }
            // Merge context only lightly without incrementing liveCount
            if (liveContextCounts.isEmpty()) {
                liveContextCounts[contextState] = 1
            }
            val status = computeHourStatusLocked(slot, liveCount)
            val isAnomaly = status == HourLiveStatus.OUT_OF_PATTERN_SURGE ||
                status == HourLiveStatus.ACTIVE_HOUR_SURGE
            return IngestEventResult(
                counted = false,
                filteredAsUtility = false,
                deduplicatedWithRecent = true,
                slotKey = slotKey,
                statusAtIngest = status,
                isOutOfPattern = isAnomaly,
                mergedTriggerNote = if (event.trigger != NeuralTrigger.AUTO_SIGNAL.name) {
                    "Merged ${event.trigger} trigger with recent shield block"
                } else {
                    "Deduplicated within 5-minute window"
                }
            )
        }

        // Genuine urge inside active clock hour: increment live buffer only (no mid-hour baseline mutation)
        liveCount += 1
        liveContextCounts[contextState] = (liveContextCounts[contextState] ?: 0) + 1
        if (event.trigger != NeuralTrigger.AUTO_SIGNAL.name && event.trigger.isNotBlank()) {
            liveTriggerCounts[event.trigger] = (liveTriggerCounts[event.trigger] ?: 0) + 1
        }
        recentEpisodes.add(
            RecentUrgeEpisode(
                timestampMs = event.timestampMs,
                slotKey = slotKey,
                source = event.source,
                targetPackage = event.targetPackage,
                contextName = contextState.name,
                trigger = event.trigger
            )
        )

        val status = computeHourStatusLocked(slot, liveCount)
        val isAnomaly = status == HourLiveStatus.OUT_OF_PATTERN_SURGE ||
            status == HourLiveStatus.ACTIVE_HOUR_SURGE
        return IngestEventResult(
            counted = true,
            filteredAsUtility = false,
            deduplicatedWithRecent = false,
            slotKey = slotKey,
            statusAtIngest = status,
            isOutOfPattern = isAnomaly
        )
    }

    /**
     * Rebuilds the entire engine state by replaying historical events strictly in chronological
     * order day-by-day and hour-by-hour through the real consolidation pipeline (never raw averages).
     */
    @Synchronized
    fun rebuildFromChronologicalEvents(
        events: List<UrgeTelemetryEvent>,
        nowMs: Long = System.currentTimeMillis(),
        monitoredPackages: Set<String> = DEFAULT_MONITORED_PACKAGES
    ): Map<String, IngestEventResult> {
        reset()
        val sorted = events.sortedBy { it.timestampMs }
        val results = LinkedHashMap<String, IngestEventResult>(sorted.size)
        for (ev in sorted) {
            results[ev.id] = ingestEvent(
                event = ev,
                monitoredPackages = monitoredPackages
            )
        }
        advanceToTime(nowMs)
        return results
    }

    /**
     * Evaluates the current hour's isolated snapshot.
     */
    @Synchronized
    fun getCurrentHourSnapshot(nowMs: Long = System.currentTimeMillis()): CurrentHourSnapshot {
        advanceToTime(nowMs)
        val (dateKey, hour, slotKey) = resolveLocalSlot(nowMs)
        val slot = slots[hour]
        val currentLive = if (activeSlotKey == slotKey) liveCount else 0
        val basePct = computeBaselinePercent(slot.baseCount)
        val deltaPct = computeLiveDeltaPercent(slot.isPatternActive, slot.baseCount, currentLive)
        val displayPct = min(LIVE_CAP_PCT, basePct + deltaPct)
        val status = computeHourStatusLocked(slot, currentLive)
        val upper = computeUpperBound(slot.baseCount, slot.baseDev)
        pruneSlotCandidatesLocked(slot, dateKey)

        return CurrentHourSnapshot(
            hour = hour,
            slotKey = slotKey,
            baselinePercent = basePct,
            liveDeltaPercent = deltaPct,
            displayPercent = displayPct,
            baseCount = slot.baseCount,
            baseDev = slot.baseDev,
            upperBound = upper,
            liveCount = currentLive,
            isPatternActive = slot.isPatternActive,
            status = status,
            dominantContext = slot.dominantContext(),
            surgeDaysCount = slot.surgeCandidates.size,
            escalationDaysCount = slot.escalationCandidates.size,
            activeDaysObserved = activeDayKeys.size,
            isCalibrating = isCalibrating()
        )
    }

    /**
     * Returns normalized [0f..1f] current-hour risk for compatibility with shield & widgets.
     */
    @Synchronized
    fun predictCurrentRisk(nowMs: Long = System.currentTimeMillis()): Float {
        return getCurrentHourSnapshot(nowMs).displayPercent / 100f
    }

    /**
     * Returns the full 24-hour curve where:
     * - For every hour h != currentHour: liveDeltaPercent == 0 and displayPercent == baselinePercent.
     * - For h == currentHour ONLY: displayPercent == min(95, baselinePercent + liveDeltaPercent).
     */
    @Synchronized
    fun get24HourPoints(nowMs: Long = System.currentTimeMillis()): List<HourlyCurvePoint> {
        advanceToTime(nowMs)
        val (dateKey, currentHour, slotKey) = resolveLocalSlot(nowMs)
        val currentLive = if (activeSlotKey == slotKey) liveCount else 0

        return (0 until 24).map { h ->
            val slot = slots[h]
            pruneSlotCandidatesLocked(slot, dateKey)
            val isCurrent = h == currentHour
            val hourLive = if (isCurrent) currentLive else 0
            val basePct = computeBaselinePercent(slot.baseCount)
            val deltaPct = if (isCurrent) {
                computeLiveDeltaPercent(slot.isPatternActive, slot.baseCount, hourLive)
            } else {
                0
            }
            val displayPct = min(LIVE_CAP_PCT, basePct + deltaPct)
            val status = if (isCurrent) {
                computeHourStatusLocked(slot, hourLive)
            } else if (isCalibrating()) {
                HourLiveStatus.CALIBRATING
            } else if (slot.isPatternActive) {
                HourLiveStatus.IN_PATTERN
            } else {
                HourLiveStatus.BELOW_PATTERN
            }
            HourlyCurvePoint(
                hour = h,
                baselinePercent = basePct,
                liveDeltaPercent = deltaPct,
                displayPercent = displayPct,
                baseCount = slot.baseCount,
                baseDev = slot.baseDev,
                upperBound = computeUpperBound(slot.baseCount, slot.baseDev),
                isPatternActive = slot.isPatternActive,
                isCurrentHour = isCurrent,
                liveCount = hourLive,
                status = status,
                dominantContext = slot.dominantContext(),
                surgeCandidateDays = slot.surgeCandidates.size,
                escalationCandidateDays = slot.escalationCandidates.size
            )
        }
    }

    @Synchronized
    fun get24HourRiskCurve(nowMs: Long = System.currentTimeMillis()): List<Float> {
        return get24HourPoints(nowMs).map { it.displayPercent / 100f }
    }

    @Synchronized
    fun getEmergingSurges(nowMs: Long = System.currentTimeMillis()): List<EmergingSurgeItem> {
        advanceToTime(nowMs)
        val (dateKey, _, _) = resolveLocalSlot(nowMs)
        val out = mutableListOf<EmergingSurgeItem>()
        for (slot in slots) {
            pruneSlotCandidatesLocked(slot, dateKey)
            if (!slot.isPatternActive && slot.surgeCandidates.isNotEmpty()) {
                val avg = slot.surgeCandidates.map { it.count }.average().toFloat()
                val topCtx = slot.surgeCandidates
                    .groupingBy { it.contextName }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?.let { name -> NeuralContextState.entries.firstOrNull { it.name == name } }
                out.add(
                    EmergingSurgeItem(
                        hour = slot.hour,
                        isEscalation = false,
                        distinctDays = slot.surgeCandidates.size,
                        requiredDays = PROMOTION_REQUIRED_DAYS,
                        averageCount = avg,
                        dominantContext = topCtx
                    )
                )
            } else if (slot.isPatternActive && slot.escalationCandidates.isNotEmpty()) {
                val avg = slot.escalationCandidates.map { it.count }.average().toFloat()
                out.add(
                    EmergingSurgeItem(
                        hour = slot.hour,
                        isEscalation = true,
                        distinctDays = slot.escalationCandidates.size,
                        requiredDays = ESCALATION_REQUIRED_DAYS,
                        averageCount = avg,
                        dominantContext = slot.dominantContext()
                    )
                )
            }
        }
        return out.sortedWith(compareByDescending<EmergingSurgeItem> { it.distinctDays }.thenBy { it.hour })
    }

    @Synchronized
    fun getCurrentHourAttributions(
        nowMs: Long = System.currentTimeMillis(),
        topK: Int = 3
    ): List<FeatureAttribution> {
        val snap = getCurrentHourSnapshot(nowMs)
        val out = mutableListOf<FeatureAttribution>()

        if (snap.isPatternActive) {
            out.add(
                FeatureAttribution(
                    featureName = "${formatHourShort(snap.hour)} Base (${formatRate(snap.baseCount)}/hr)",
                    deltaPercent = snap.baselinePercent.toFloat(),
                    direction = "increases"
                )
            )
        } else {
            out.add(
                FeatureAttribution(
                    featureName = "${formatHourShort(snap.hour)} Quiet Window",
                    deltaPercent = snap.baselinePercent.toFloat(),
                    direction = "reduces"
                )
            )
        }

        if (snap.liveDeltaPercent > 0) {
            val label = when (snap.status) {
                HourLiveStatus.OUT_OF_PATTERN_SURGE -> "Out-of-Pattern Surge (${snap.liveCount} today)"
                HourLiveStatus.ACTIVE_HOUR_SURGE -> "Active-Hour Spike (${snap.liveCount} vs ${formatRate(snap.baseCount)})"
                else -> "Live Hour Excess (${snap.liveCount} vs ${formatRate(snap.baseCount)})"
            }
            out.add(
                FeatureAttribution(
                    featureName = label,
                    deltaPercent = snap.liveDeltaPercent.toFloat(),
                    direction = "increases"
                )
            )
        }

        snap.dominantContext?.let { ctx ->
            val weightPct = ((slots[snap.hour].contextWeights[ctx] ?: 0f) * 100f)
            if (weightPct >= 15f) {
                out.add(
                    FeatureAttribution(
                        featureName = ctx.shortLabel,
                        deltaPercent = weightPct,
                        direction = if (snap.isPatternActive) "increases" else "reduces"
                    )
                )
            }
        }

        return out.take(topK)
    }

    @Synchronized
    fun generatePatternInsights(
        events: List<UrgeTelemetryEvent>,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val snap = getCurrentHourSnapshot(nowMs)
        val insights = mutableListOf<String>()

        if (snap.isCalibrating) {
            insights.add(
                "Calibrating your hourly baseline (${snap.activeDaysObserved}/$CALIBRATING_ACTIVE_DAYS_REQUIRED active days). " +
                    "Quiet-hour urges need $PROMOTION_REQUIRED_DAYS separate days within $ROLLING_WINDOW_DAYS days to join your main pattern."
            )
        }

        val activePeaks = slots.filter { it.isPatternActive }.sortedByDescending { it.baseCount }
        if (activePeaks.isNotEmpty()) {
            val top = activePeaks.first()
            val ctxSuffix = top.dominantContext()?.let { " during ${it.label}" } ?: ""
            insights.add(
                "Peak urge hour is ${formatHourShort(top.hour)} averaging ${formatRate(top.baseCount)} urges/hr " +
                    "(${computeBaselinePercent(top.baseCount)}% baseline)$ctxSuffix."
            )
            if (activePeaks.size >= 2) {
                val second = activePeaks[1]
                insights.add(
                    "Secondary recurring window at ${formatHourShort(second.hour)} " +
                        "(${formatRate(second.baseCount)} urges/hr • ${computeBaselinePercent(second.baseCount)}%)."
                )
            }
        }

        val emerging = getEmergingSurges(nowMs)
        if (emerging.isNotEmpty()) {
            val topSurge = emerging.first()
            val kind = if (topSurge.isEscalation) "escalation spike" else "out-of-pattern surge"
            insights.add(
                "Monitoring $kind at ${formatHourShort(topSurge.hour)} " +
                    "(${topSurge.distinctDays}/${topSurge.requiredDays} days in 14d window, ~${formatRate(topSurge.averageCount)}/hr)."
            )
        }

        val quietActiveHours = slots.count { !it.isPatternActive }
        if (activePeaks.isNotEmpty() && quietActiveHours > 0) {
            insights.add(
                "$quietActiveHours of 24 hours remain calm quiet windows (6% resting baseline) — live activity never bleeds into neighboring hours."
            )
        }

        val positiveEvents = events.filter {
            it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
        }
        val reboundCount = positiveEvents.count { it.gapMinutes in 0.5f..20f }
        if (positiveEvents.size >= 4 && reboundCount >= 2) {
            val pct = (reboundCount * 100) / positiveEvents.size
            insights.add("$pct% of urges occurred within 20 minutes of a prior session (Post-Session Rebound).")
        }

        return insights.ifEmpty {
            listOf("Observing your hourly urge counts automatically — peaks and quiet hours stabilize after $PROMOTION_REQUIRED_DAYS recurring days.")
        }
    }

    // -------------------------------------------------------------------------
    // Core Consolidation Logic
    // -------------------------------------------------------------------------

    private fun advanceToSlotLocked(newDateKey: String, newHour: Int, newSlotKey: String) {
        val prevSlotKey = activeSlotKey
        if (prevSlotKey == null) {
            activeSlotKey = newSlotKey
            activeDateKey = newDateKey
            activeHour = newHour
            liveCount = 0
            wasDeviceActive = false
            liveContextCounts.clear()
            liveTriggerCounts.clear()
            return
        }
        if (prevSlotKey == newSlotKey) return

        // Consolidate the closing local slot exactly once (DST / timezone guarded by local "YYYY-MM-DD#HH" key).
        // Any skipped unvisited gap hours between prevSlotKey and newSlotKey had wasDeviceActive == false,
        // so decay is automatically skipped for all offline/catch-up gap hours.
        val prevDate = activeDateKey
        val prevHour = activeHour
        if (prevDate != null && prevHour in 0..23) {
            consolidateSlotLocked(
                slotKey = prevSlotKey,
                dateKey = prevDate,
                hour = prevHour,
                actualCount = liveCount,
                deviceWasActive = wasDeviceActive,
                observedContexts = LinkedHashMap(liveContextCounts)
            )
        }

        // Open the newly entered local hour slot
        activeSlotKey = newSlotKey
        activeDateKey = newDateKey
        activeHour = newHour
        liveCount = 0
        wasDeviceActive = false
        liveContextCounts.clear()
        liveTriggerCounts.clear()
    }

    private fun consolidateSlotLocked(
        slotKey: String,
        dateKey: String,
        hour: Int,
        actualCount: Int,
        deviceWasActive: Boolean,
        observedContexts: Map<NeuralContextState, Int>
    ) {
        // Guard against duplicate consolidation on timezone travel or DST fall-back
        if (consolidatedSlotKeys.contains(slotKey)) return
        consolidatedSlotKeys.add(slotKey)
        while (consolidatedSlotKeys.size > MAX_CONSOLIDATED_SLOT_HISTORY) {
            val oldest = consolidatedSlotKeys.iterator().next()
            consolidatedSlotKeys.remove(oldest)
        }

        val slot = slots[hour]
        pruneSlotCandidatesLocked(slot, dateKey)

        val dominantObservedContext = observedContexts.entries
            .maxByOrNull { it.value }
            ?.key

        if (!slot.isPatternActive) {
            // Quiet hour
            if (actualCount > 0) {
                val ctxName = (dominantObservedContext ?: NeuralContextState.MIDDAY_BREAK).name
                upsertCandidateDay(slot.surgeCandidates, dateKey, actualCount, ctxName)
                if (slot.surgeCandidates.size >= PROMOTION_REQUIRED_DAYS) {
                    val avg = slot.surgeCandidates.map { it.count }.average().toFloat()
                    slot.baseCount = avg * PROMOTION_RAMP_FACTOR
                    slot.baseDev = slot.surgeCandidates
                        .map { abs(it.count.toFloat() - avg) }
                        .average()
                        .toFloat()
                    slot.isPatternActive = true
                    slot.patternDays += slot.surgeCandidates.size
                    initializeContextWeightsFromCandidates(slot)
                    slot.surgeCandidates.clear()
                }
            }
            // Quiet hour with actualCount == 0 remains at 0f (no decay needed)
            return
        }

        // Established active pattern hour (isPatternActive == true)
        if (actualCount == 0) {
            // Skip decay completely on offline / catch-up gap hours
            if (!deviceWasActive) return

            slot.baseCount *= CLEAN_ACTIVE_HOUR_DECAY
            slot.baseDev *= CLEAN_ACTIVE_HOUR_DECAY
            if (slot.baseCount < DEMOTION_THRESHOLD) {
                slot.isPatternActive = false
                slot.baseCount = 0f
                slot.baseDev = 0f
                slot.escalationCandidates.clear()
                slot.contextShiftCandidates.clear()
            }
            return
        }

        val prevBase = slot.baseCount
        val upperBound = computeUpperBound(prevBase, slot.baseDev)
        slot.patternDays += 1

        if (actualCount.toFloat() > upperBound) {
            // Huge-spike protection: ACTIVE_HOUR_SURGE -> clamp consolidation input at upperBound with alpha = 0.10f
            slot.baseCount = (1f - SURGE_CLAMP_EMA_ALPHA) * prevBase + SURGE_CLAMP_EMA_ALPHA * upperBound
            slot.baseDev = (1f - SURGE_CLAMP_EMA_ALPHA) * slot.baseDev +
                SURGE_CLAMP_EMA_ALPHA * abs(upperBound - prevBase)

            val ctxName = (dominantObservedContext ?: slot.dominantContext() ?: NeuralContextState.MIDDAY_BREAK).name
            upsertCandidateDay(slot.escalationCandidates, dateKey, actualCount, ctxName)

            if (slot.escalationCandidates.size >= ESCALATION_REQUIRED_DAYS) {
                val avgSpike = slot.escalationCandidates.map { it.count }.average().toFloat()
                val rampedTarget = avgSpike * PROMOTION_RAMP_FACTOR
                slot.baseCount = if (rampedTarget > slot.baseCount) {
                    rampedTarget
                } else {
                    slot.baseCount + (avgSpike - slot.baseCount) * 0.5f
                }
                slot.baseDev = slot.escalationCandidates
                    .map { abs(it.count.toFloat() - avgSpike) }
                    .average()
                    .toFloat()
                    .coerceAtLeast(0.5f)
                slot.escalationCandidates.clear()
            }
        } else {
            // Normal in-pattern reinforcement with alpha = 0.20f
            slot.baseDev = (1f - NORMAL_EMA_ALPHA) * slot.baseDev +
                NORMAL_EMA_ALPHA * abs(actualCount.toFloat() - prevBase)
            slot.baseCount = (1f - NORMAL_EMA_ALPHA) * prevBase +
                NORMAL_EMA_ALPHA * actualCount.toFloat()
        }

        // Update learned behavioral context weights with 2-day Context Shift Guard
        if (dominantObservedContext != null) {
            updateContextWeightsWithGuardLocked(slot, dateKey, dominantObservedContext)
        }
    }

    private fun initializeContextWeightsFromCandidates(slot: HourlyPatternSlot) {
        val counts = LinkedHashMap<NeuralContextState, Float>()
        for (c in slot.surgeCandidates) {
            val state = NeuralContextState.entries.firstOrNull { it.name == c.contextName }
                ?: NeuralContextState.MIDDAY_BREAK
            counts[state] = (counts[state] ?: 0f) + 1f
        }
        val total = counts.values.sum().coerceAtLeast(1f)
        slot.contextWeights.clear()
        counts.forEach { (state, value) ->
            slot.contextWeights[state] = value / total
        }
    }

    private fun updateContextWeightsWithGuardLocked(
        slot: HourlyPatternSlot,
        dateKey: String,
        observedState: NeuralContextState
    ) {
        if (slot.contextWeights.isEmpty()) {
            slot.contextWeights[observedState] = 1f
            return
        }

        val contextMatch = slot.contextWeights[observedState] ?: 0f
        if (contextMatch >= CONTEXT_MATCH_THRESHOLD) {
            // Matches learned context -> reinforce gently and re-normalize
            val updated = LinkedHashMap<NeuralContextState, Float>()
            slot.contextWeights.forEach { (state, weight) ->
                val target = if (state == observedState) 1f else 0f
                updated[state] = (1f - NORMAL_EMA_ALPHA) * weight + NORMAL_EMA_ALPHA * target
            }
            if (!updated.containsKey(observedState)) {
                updated[observedState] = NORMAL_EMA_ALPHA
            }
            normalizeAndStoreWeights(slot.contextWeights, updated)
            slot.contextShiftCandidates.removeAll { it.contextName == observedState.name }
        } else {
            // Context Shift Guard: require 2 distinct days before overwriting established context weights
            val alreadyRecordedToday = slot.contextShiftCandidates.any {
                it.dateKey == dateKey && it.contextName == observedState.name
            }
            if (!alreadyRecordedToday) {
                slot.contextShiftCandidates.add(ContextShiftCandidate(dateKey, observedState.name))
            }
            val distinctDaysForState = slot.contextShiftCandidates
                .filter { it.contextName == observedState.name }
                .map { it.dateKey }
                .distinct()
                .size

            if (distinctDaysForState >= CONTEXT_SHIFT_REQUIRED_DAYS) {
                val updated = LinkedHashMap<NeuralContextState, Float>()
                slot.contextWeights.forEach { (state, weight) ->
                    updated[state] = weight * 0.45f
                }
                updated[observedState] = (updated[observedState] ?: 0f) + 0.55f
                normalizeAndStoreWeights(slot.contextWeights, updated)
                slot.contextShiftCandidates.removeAll { it.contextName == observedState.name }
            }
        }
    }

    private fun normalizeAndStoreWeights(
        dest: MutableMap<NeuralContextState, Float>,
        src: Map<NeuralContextState, Float>
    ) {
        val total = src.values.sum()
        dest.clear()
        if (total <= 0f) return
        src.forEach { (state, weight) ->
            val norm = weight / total
            if (norm >= 0.01f) {
                dest[state] = norm
            }
        }
        // Renormalize after pruning tiny weights
        val prunedTotal = dest.values.sum()
        if (prunedTotal > 0f) {
            dest.keys.toList().forEach { k ->
                dest[k] = (dest[k] ?: 0f) / prunedTotal
            }
        }
    }

    private fun upsertCandidateDay(
        list: MutableList<CandidateDay>,
        dateKey: String,
        count: Int,
        contextName: String
    ) {
        val existingIdx = list.indexOfFirst { it.dateKey == dateKey }
        if (existingIdx >= 0) {
            val prev = list[existingIdx]
            list[existingIdx] = prev.copy(count = max(prev.count, count), contextName = contextName)
        } else {
            list.add(CandidateDay(dateKey = dateKey, count = count, contextName = contextName))
        }
    }

    private fun pruneAllCandidatesLocked(currentDateKey: String) {
        for (slot in slots) {
            pruneSlotCandidatesLocked(slot, currentDateKey)
        }
    }

    private fun pruneSlotCandidatesLocked(slot: HourlyPatternSlot, currentDateKey: String) {
        val currentDay = dateKeyToEpochDay(currentDateKey)
        slot.surgeCandidates.removeAll { (currentDay - dateKeyToEpochDay(it.dateKey)) > ROLLING_WINDOW_DAYS }
        slot.escalationCandidates.removeAll { (currentDay - dateKeyToEpochDay(it.dateKey)) > ROLLING_WINDOW_DAYS }
        slot.contextShiftCandidates.removeAll { (currentDay - dateKeyToEpochDay(it.dateKey)) > ROLLING_WINDOW_DAYS }
    }

    private fun computeHourStatusLocked(slot: HourlyPatternSlot, currentLiveCount: Int): HourLiveStatus {
        if (isCalibrating()) return HourLiveStatus.CALIBRATING
        if (!slot.isPatternActive) {
            return if (currentLiveCount > 0) {
                HourLiveStatus.OUT_OF_PATTERN_SURGE
            } else {
                HourLiveStatus.BELOW_PATTERN
            }
        }
        val upper = computeUpperBound(slot.baseCount, slot.baseDev)
        return when {
            currentLiveCount.toFloat() > upper -> HourLiveStatus.ACTIVE_HOUR_SURGE
            currentLiveCount == 0 || currentLiveCount.toFloat() < slot.baseCount -> HourLiveStatus.BELOW_PATTERN
            else -> HourLiveStatus.IN_PATTERN
        }
    }

    private fun isNonCompulsiveUtilityOpen(
        event: UrgeTelemetryEvent,
        monitoredPackages: Set<String>,
        wasBlockedHint: Boolean,
        wasImpulseBorrowHint: Boolean
    ): Boolean {
        if (wasBlockedHint || wasImpulseBorrowHint) return false
        if (event.source == NeuralEventSource.MANUAL_JOURNAL.name) return false
        if (event.source == NeuralEventSource.BOOTSTRAP.name) return false

        val pkg = event.targetPackage.lowercase(Locale.US).trim()
        if (pkg.isBlank()) return true

        // Filter known system / utility packages
        if (UTILITY_PACKAGE_PREFIXES.any { pkg.startsWith(it) } || pkg in UTILITY_EXACT_PACKAGES) {
            return true
        }

        // If package is not in monitored/short-form apps and not explicitly blocked, treat as utility open
        val isMonitoredOrShortForm = pkg in monitoredPackages ||
            SHORT_FORM_PACKAGE_KEYWORDS.any { pkg.contains(it) }
        if (!isMonitoredOrShortForm) return true

        // Ultra-brief accidental open (< 15s) without shield interception or impulse borrow
        if (event.sessionDurationSeconds in 1 until MIN_COMPULSIVE_SESSION_SECONDS) {
            return true
        }

        return false
    }

    private fun findCrossSourceDuplicateLocked(event: UrgeTelemetryEvent): RecentUrgeEpisode? {
        val isManual = event.source == NeuralEventSource.MANUAL_JOURNAL.name
        val isAuto = event.source == NeuralEventSource.AUTO_BACKGROUND.name
        if (!isManual && !isAuto) return null

        return recentEpisodes.lastOrNull { ep ->
            val within5m = abs(event.timestampMs - ep.timestampMs) <= DEDUP_WINDOW_MS
            val oppositeSource = (isManual && ep.source == NeuralEventSource.AUTO_BACKGROUND.name) ||
                (isAuto && ep.source == NeuralEventSource.MANUAL_JOURNAL.name)
            val compatiblePkg = event.targetPackage.isBlank() ||
                ep.targetPackage.isBlank() ||
                event.targetPackage.equals(ep.targetPackage, ignoreCase = true)
            within5m && oppositeSource && compatiblePkg
        }
    }

    private fun pruneRecentEpisodesLocked(nowMs: Long) {
        val cutoff = nowMs - (DEDUP_WINDOW_MS * 2L)
        recentEpisodes.removeAll { it.timestampMs < cutoff }
    }

    private fun recordActiveDayLocked(dateKey: String) {
        activeDayKeys.add(dateKey)
        while (activeDayKeys.size > MAX_ACTIVE_DAYS_TRACKED) {
            val oldest = activeDayKeys.iterator().next()
            activeDayKeys.remove(oldest)
        }
    }

    private fun resolveContextState(event: UrgeTelemetryEvent): NeuralContextState {
        return NeuralContextState.entries.firstOrNull { it.name == event.contextState }
            ?: DeviceContextClassifier.inferContextState(
                hourOfDay = event.hourOfDay,
                dayOfWeek = event.dayOfWeek,
                isCharging = event.isCharging,
                appSwitchCount5m = event.appSwitchCount5m,
                gapMinutes = event.gapMinutes
            )
    }

    private fun resolveLocalSlot(timestampMs: Long): Triple<String, Int, String> {
        val cal = Calendar.getInstance(timeZoneProvider()).apply { timeInMillis = timestampMs }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val dateKey = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        val slotKey = formatSlotKey(dateKey, hour)
        return Triple(dateKey, hour, slotKey)
    }

    // -------------------------------------------------------------------------
    // Pure-Kotlin Zero-Dependency JSON Serialization
    // -------------------------------------------------------------------------

    @Synchronized
    fun serializeState(): String {
        val sb = StringBuilder(4096)
        sb.append('{')
        sb.append("\"version\":2,")
        sb.append("\"activeSlotKey\":").append(jsonStringOrNull(activeSlotKey)).append(',')
        sb.append("\"activeDateKey\":").append(jsonStringOrNull(activeDateKey)).append(',')
        sb.append("\"activeHour\":").append(activeHour).append(',')
        sb.append("\"liveCount\":").append(liveCount).append(',')
        sb.append("\"wasDeviceActive\":").append(wasDeviceActive).append(',')

        sb.append("\"liveContextCounts\":{")
        var first = true
        for ((k, v) in liveContextCounts) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(k.name).append("\":").append(v)
        }
        sb.append("},")

        sb.append("\"activeDayKeys\":[")
        activeDayKeys.forEachIndexed { idx, key ->
            if (idx > 0) sb.append(',')
            sb.append('"').append(escapeJson(key)).append('"')
        }
        sb.append("],")

        sb.append("\"consolidatedSlotKeys\":[")
        consolidatedSlotKeys.forEachIndexed { idx, key ->
            if (idx > 0) sb.append(',')
            sb.append('"').append(escapeJson(key)).append('"')
        }
        sb.append("],")

        sb.append("\"recentEpisodes\":[")
        recentEpisodes.forEachIndexed { idx, ep ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"ts\":").append(ep.timestampMs).append(',')
            sb.append("\"slot\":\"").append(escapeJson(ep.slotKey)).append("\",")
            sb.append("\"src\":\"").append(escapeJson(ep.source)).append("\",")
            sb.append("\"pkg\":\"").append(escapeJson(ep.targetPackage)).append("\",")
            sb.append("\"ctx\":\"").append(escapeJson(ep.contextName)).append("\",")
            sb.append("\"trig\":\"").append(escapeJson(ep.trigger)).append('"')
            sb.append('}')
        }
        sb.append("],")

        sb.append("\"slots\":[")
        slots.forEachIndexed { idx, slot ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"h\":").append(slot.hour).append(',')
            sb.append("\"base\":").append(safeFloat(slot.baseCount)).append(',')
            sb.append("\"dev\":").append(safeFloat(slot.baseDev)).append(',')
            sb.append("\"active\":").append(slot.isPatternActive).append(',')
            sb.append("\"days\":").append(slot.patternDays).append(',')

            sb.append("\"ctxW\":{")
            var cf = true
            for ((k, v) in slot.contextWeights) {
                if (!cf) sb.append(',')
                cf = false
                sb.append('"').append(k.name).append("\":").append(safeFloat(v))
            }
            sb.append("},")

            sb.append("\"surge\":[")
            slot.surgeCandidates.forEachIndexed { ci, c ->
                if (ci > 0) sb.append(',')
                sb.append("{\"d\":\"").append(escapeJson(c.dateKey))
                    .append("\",\"c\":").append(c.count)
                    .append(",\"x\":\"").append(escapeJson(c.contextName)).append("\"}")
            }
            sb.append("],")

            sb.append("\"esc\":[")
            slot.escalationCandidates.forEachIndexed { ci, c ->
                if (ci > 0) sb.append(',')
                sb.append("{\"d\":\"").append(escapeJson(c.dateKey))
                    .append("\",\"c\":").append(c.count)
                    .append(",\"x\":\"").append(escapeJson(c.contextName)).append("\"}")
            }
            sb.append("],")

            sb.append("\"shift\":[")
            slot.contextShiftCandidates.forEachIndexed { ci, c ->
                if (ci > 0) sb.append(',')
                sb.append("{\"d\":\"").append(escapeJson(c.dateKey))
                    .append("\",\"x\":\"").append(escapeJson(c.contextName)).append("\"}")
            }
            sb.append(']')
            sb.append('}')
        }
        sb.append(']')
        sb.append('}')
        return sb.toString()
    }

    @Synchronized
    fun deserializeState(json: String): Boolean {
        if (json.isBlank()) return false
        return try {
            val root = SimpleJsonParser(json).parseObject() ?: return false
            val version = (root["version"] as? Number)?.toInt() ?: return false
            if (version != 2) return false

            reset()
            activeSlotKey = root["activeSlotKey"] as? String
            activeDateKey = root["activeDateKey"] as? String
            activeHour = (root["activeHour"] as? Number)?.toInt() ?: -1
            liveCount = (root["liveCount"] as? Number)?.toInt() ?: 0
            wasDeviceActive = (root["wasDeviceActive"] as? Boolean) ?: false

            val liveCtxObj = root["liveContextCounts"] as? Map<*, *>
            liveCtxObj?.forEach { (k, v) ->
                val state = NeuralContextState.entries.firstOrNull { it.name == k.toString() }
                val count = (v as? Number)?.toInt()
                if (state != null && count != null && count > 0) {
                    liveContextCounts[state] = count
                }
            }

            (root["activeDayKeys"] as? List<*>)?.forEach { item ->
                (item as? String)?.let { activeDayKeys.add(it) }
            }
            (root["consolidatedSlotKeys"] as? List<*>)?.forEach { item ->
                (item as? String)?.let { consolidatedSlotKeys.add(it) }
            }
            (root["recentEpisodes"] as? List<*>)?.forEach { item ->
                val obj = item as? Map<*, *> ?: return@forEach
                val ts = (obj["ts"] as? Number)?.toLong() ?: return@forEach
                recentEpisodes.add(
                    RecentUrgeEpisode(
                        timestampMs = ts,
                        slotKey = obj["slot"] as? String ?: "",
                        source = obj["src"] as? String ?: "",
                        targetPackage = obj["pkg"] as? String ?: "",
                        contextName = obj["ctx"] as? String ?: NeuralContextState.MIDDAY_BREAK.name,
                        trigger = obj["trig"] as? String ?: NeuralTrigger.AUTO_SIGNAL.name
                    )
                )
            }

            val rawSlots = root["slots"] as? List<*> ?: return false
            for (entry in rawSlots) {
                val obj = entry as? Map<*, *> ?: continue
                val h = (obj["h"] as? Number)?.toInt() ?: continue
                if (h !in 0..23) continue
                val slot = slots[h]
                slot.baseCount = ((obj["base"] as? Number)?.toFloat() ?: 0f).coerceAtLeast(0f)
                slot.baseDev = ((obj["dev"] as? Number)?.toFloat() ?: 0f).coerceAtLeast(0f)
                slot.isPatternActive = (obj["active"] as? Boolean) ?: false
                slot.patternDays = (obj["days"] as? Number)?.toInt() ?: 0

                val ctxW = obj["ctxW"] as? Map<*, *>
                ctxW?.forEach { (k, v) ->
                    val state = NeuralContextState.entries.firstOrNull { it.name == k.toString() }
                    val w = (v as? Number)?.toFloat()
                    if (state != null && w != null && w.isFinite() && w > 0f) {
                        slot.contextWeights[state] = w
                    }
                }

                (obj["surge"] as? List<*>)?.forEach { item ->
                    val c = item as? Map<*, *> ?: return@forEach
                    val d = c["d"] as? String ?: return@forEach
                    val cnt = (c["c"] as? Number)?.toInt() ?: return@forEach
                    val x = c["x"] as? String ?: NeuralContextState.MIDDAY_BREAK.name
                    slot.surgeCandidates.add(CandidateDay(d, cnt, x))
                }
                (obj["esc"] as? List<*>)?.forEach { item ->
                    val c = item as? Map<*, *> ?: return@forEach
                    val d = c["d"] as? String ?: return@forEach
                    val cnt = (c["c"] as? Number)?.toInt() ?: return@forEach
                    val x = c["x"] as? String ?: NeuralContextState.MIDDAY_BREAK.name
                    slot.escalationCandidates.add(CandidateDay(d, cnt, x))
                }
                (obj["shift"] as? List<*>)?.forEach { item ->
                    val c = item as? Map<*, *> ?: return@forEach
                    val d = c["d"] as? String ?: return@forEach
                    val x = c["x"] as? String ?: return@forEach
                    slot.contextShiftCandidates.add(ContextShiftCandidate(d, x))
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun safeFloat(v: Float): Float = if (v.isFinite()) v else 0f

    private fun jsonStringOrNull(value: String?): String {
        return if (value == null) "null" else "\"${escapeJson(value)}\""
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parseObject(): Map<String, Any?>? {
            skipWhitespace()
            if (pos >= src.length || src[pos] != '{') return null
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWhitespace()
                val key = parseString() ?: return null
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') return null
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else if (pos < src.length && src[pos] == '}') {
                    pos++
                    return map
                } else {
                    return null
                }
            }
            return null
        }

        private fun parseArray(): List<Any?>? {
            skipWhitespace()
            if (pos >= src.length || src[pos] != '[') return null
            pos++
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWhitespace()
                if (pos < src.length && src[pos] == ',') {
                    pos++
                } else if (pos < src.length && src[pos] == ']') {
                    pos++
                    return list
                } else {
                    return null
                }
            }
            return null
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> if (src.startsWith("true", pos)) { pos += 4; true } else null
                'f' -> if (src.startsWith("false", pos)) { pos += 5; false } else null
                'n' -> if (src.startsWith("null", pos)) { pos += 4; null } else null
                else -> parseNumber()
            }
        }

        private fun parseString(): String? {
            if (pos >= src.length || src[pos] != '"') return null
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' && pos < src.length -> {
                        val esc = src[pos++]
                        when (esc) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return null
        }

        private fun parseNumber(): Number? {
            val start = pos
            if (pos < src.length && (src[pos] == '-' || src[pos] == '+')) pos++
            var isFloat = false
            while (pos < src.length) {
                val c = src[pos]
                if (c.isDigit()) {
                    pos++
                } else if (c == '.' || c == 'e' || c == 'E') {
                    isFloat = true
                    pos++
                    if ((c == 'e' || c == 'E') && pos < src.length && (src[pos] == '-' || src[pos] == '+')) {
                        pos++
                    }
                } else {
                    break
                }
            }
            val token = src.substring(start, pos)
            return if (isFloat) {
                token.toDoubleOrNull()
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull()
            }
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }

    companion object {
        const val ARCHITECTURE_ID = "PATTERN_HOURLY_V2"

        // Locked specification constants
        const val NORMAL_EMA_ALPHA = 0.20f
        const val SURGE_CLAMP_EMA_ALPHA = 0.10f
        const val CLEAN_ACTIVE_HOUR_DECAY = 0.90f
        const val ROLLING_WINDOW_DAYS = 14
        const val PROMOTION_RAMP_FACTOR = 0.70f
        const val DEMOTION_THRESHOLD = 0.25f

        const val PROMOTION_REQUIRED_DAYS = 3
        const val ESCALATION_REQUIRED_DAYS = 3
        const val CONTEXT_SHIFT_REQUIRED_DAYS = 2
        const val CONTEXT_MATCH_THRESHOLD = 0.50f
        const val CALIBRATING_ACTIVE_DAYS_REQUIRED = 2
        const val DEDUP_WINDOW_MS = 5L * 60_000L
        const val LIVE_CAP_PCT = 95

        private const val MIN_COMPULSIVE_SESSION_SECONDS = 15
        private const val MAX_CONSOLIDATED_SLOT_HISTORY = 400
        private const val MAX_ACTIVE_DAYS_TRACKED = 60

        private val DEFAULT_MONITORED_PACKAGES = setOf(
            "com.instagram.android",
            "com.google.android.youtube",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.facebook.katana",
            "com.snapchat.android",
            "com.twitter.android",
            "com.reddit.frontpage"
        )

        private val SHORT_FORM_PACKAGE_KEYWORDS = listOf(
            "instagram", "youtube", "musically", "trill", "tiktok",
            "snapchat", "facebook", "twitter", "reddit"
        )

        private val UTILITY_PACKAGE_PREFIXES = listOf(
            "com.android.settings",
            "com.android.systemui",
            "com.android.launcher",
            "com.google.android.apps.nexuslauncher",
            "com.google.android.dialer",
            "com.google.android.contacts",
            "com.google.android.deskclock",
            "com.google.android.calculator",
            "com.google.android.calendar",
            "com.google.android.gm",
            "com.google.android.apps.messaging",
            "com.google.android.apps.maps",
            "com.google.android.apps.docs",
            "com.sec.android.app.launcher",
            "com.example",
            "com.aistudio.access"
        )

        private val UTILITY_EXACT_PACKAGES = setOf(
            "android",
            "com.whatsapp",
            "org.telegram.messenger",
            "com.slack",
            "com.spotify.music"
        )

        /**
         * Locked baseline formula:
         * baselinePct = round(6 + 76 * (1 - exp(-baseCount / 2.5)))
         * baseCount = 0 -> 6%, asymptotic cap = 82%.
         */
        fun computeBaselinePercent(baseCount: Float): Int {
            val safe = baseCount.coerceAtLeast(0f).toDouble()
            return (6.0 + 76.0 * (1.0 - exp(-safe / 2.5)))
                .roundToInt()
                .coerceIn(6, 82)
        }

        /**
         * Locked isolated current-hour live delta formula:
         * - Established hour (isPatternActive == true):
         *     liveCount <= baseCount -> 0
         *     liveCount > baseCount  -> round(25 * (1 - exp(-(liveCount - baseCount) / max(baseCount, 1.5))))
         * - Quiet hour (isPatternActive == false):
         *     liveCount == 0 -> 0
         *     liveCount > 0  -> round(35 * (1 - exp(-liveCount / 2.5)))
         */
        fun computeLiveDeltaPercent(
            isPatternActive: Boolean,
            baseCount: Float,
            liveCount: Int
        ): Int {
            if (liveCount <= 0) return 0
            return if (isPatternActive) {
                if (liveCount.toFloat() <= baseCount) {
                    0
                } else {
                    val excess = liveCount.toDouble() - baseCount.toDouble()
                    val denom = max(baseCount.toDouble(), 1.5)
                    (25.0 * (1.0 - exp(-excess / denom))).roundToInt().coerceAtLeast(0)
                }
            } else {
                (35.0 * (1.0 - exp(-liveCount.toDouble() / 2.5))).roundToInt().coerceAtLeast(0)
            }
        }

        /**
         * Locked huge-spike upper bound for established hours:
         * upperBound = baseCount + max(2.0 * baseDev, 1.5 * sqrt(baseCount), 2.0)
         */
        fun computeUpperBound(baseCount: Float, baseDev: Float): Float {
            val safeBase = baseCount.coerceAtLeast(0f).toDouble()
            val safeDev = baseDev.coerceAtLeast(0f).toDouble()
            val margin = maxOf(2.0 * safeDev, 1.5 * sqrt(safeBase), 2.0)
            return (safeBase + margin).toFloat()
        }

        fun formatSlotKey(dateKey: String, hour: Int): String {
            return String.format(Locale.US, "%s#%02d", dateKey, hour.coerceIn(0, 23))
        }

        fun formatHourShort(hour: Int): String {
            val h = hour.coerceIn(0, 23)
            return when {
                h == 0 -> "12 AM"
                h < 12 -> "$h AM"
                h == 12 -> "12 PM"
                else -> "${h - 12} PM"
            }
        }

        fun formatRate(value: Float): String {
            return if (abs(value - value.roundToInt()) < 0.05f) {
                "${value.roundToInt()}"
            } else {
                String.format(Locale.US, "%.1f", value)
            }
        }

        /**
         * Pure-Kotlin Gregorian civil-date to epoch-day conversion (Howard Hinnant algorithm)
         * for exact 14-day rolling calendar expiry with full minSdk 24 compatibility.
         */
        fun dateKeyToEpochDay(dateKey: String): Long {
            val parts = dateKey.split('-')
            if (parts.size != 3) return 0L
            val yOrig = parts[0].toLongOrNull() ?: return 0L
            val m = parts[1].toLongOrNull() ?: return 0L
            val d = parts[2].toLongOrNull() ?: return 0L
            val y = yOrig - if (m <= 2L) 1L else 0L
            val era = (if (y >= 0L) y else y - 399L) / 400L
            val yoe = y - era * 400L
            val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L + d - 1L
            val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
            return era * 146097L + doe - 719468L
        }
    }
}
