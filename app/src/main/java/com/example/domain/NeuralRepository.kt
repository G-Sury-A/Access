package com.example.domain

import android.content.Context
import com.example.data.local.AccessDatabase
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralModelSnapshot
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralPlaceTag
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import com.example.neural.FeatureAttribution
import com.example.neural.FeatureEncoder
import com.example.neural.PatternInsightAnalyzer
import com.example.neural.TrainingResult
import com.example.neural.UrgeNeuralNetwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.UUID

class NeuralRepository(
    context: Context,
    private val database: AccessDatabase = AccessDatabase.getInstance(context)
) {
    private val neuralDao = database.neuralDao()
    private val encoder = FeatureEncoder()
    private val analyzer = PatternInsightAnalyzer()
    private val network = UrgeNeuralNetwork()
    private val trainMutex = Mutex()

    @Volatile
    private var weightsLoaded = false

    val recentEventsFlow: Flow<List<UrgeTelemetryEvent>> = neuralDao.observeRecentEvents()
    val modelSnapshotFlow: Flow<NeuralModelSnapshot?> = neuralDao.observeModelSnapshot()

    suspend fun ensureNetworkLoaded() = withContext(Dispatchers.Default) {
        if (weightsLoaded) return@withContext
        val snapshot = neuralDao.getModelSnapshot()
        if (snapshot != null && snapshot.weightsJson.isNotBlank()) {
            network.deserializeWeights(snapshot.weightsJson)
        } else if (snapshot == null) {
            neuralDao.upsertModelSnapshot(
                NeuralModelSnapshot(
                    id = 1,
                    weightsJson = network.serializeWeights(),
                    maturityStage = NeuralMaturityStage.OBSERVING.name
                )
            )
        }
        weightsLoaded = true
    }

    suspend fun recordUrgeEvent(
        targetPackage: String,
        targetDisplayName: String,
        placeTag: NeuralPlaceTag,
        coarseAreaLabel: String = "",
        trigger: NeuralTrigger,
        sessionDurationSeconds: Int,
        urgeIntensity: Int,
        outcome: NeuralOutcome,
        strictModeActive: Boolean,
        source: NeuralEventSource = NeuralEventSource.MANUAL_JOURNAL,
        note: String = ""
    ): UrgeTelemetryEvent = withContext(Dispatchers.Default) {
        ensureNetworkLoaded()
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val dow = cal.get(Calendar.DAY_OF_WEEK)

        val lastEvent = neuralDao.getLastEvent()
        val gapMinutes = if (lastEvent != null) {
            ((now - lastEvent.timestampMs).coerceAtLeast(0L) / 60_000f)
        } else {
            180f
        }

        val windowStart = now - 60L * 60_000L
        val burst60m = neuralDao.getEventsInWindow(windowStart, now).size

        val event = UrgeTelemetryEvent(
            id = UUID.randomUUID().toString(),
            timestampMs = now,
            hourOfDay = hour,
            dayOfWeek = dow,
            targetPackage = targetPackage,
            targetDisplayName = targetDisplayName,
            placeTag = placeTag.name,
            coarseAreaLabel = coarseAreaLabel,
            trigger = trigger.name,
            sessionDurationSeconds = sessionDurationSeconds,
            gapMinutes = gapMinutes,
            burst60m = burst60m,
            urgeIntensity = urgeIntensity.coerceIn(1, 5),
            outcome = outcome.name,
            strictModeActive = strictModeActive,
            source = source.name,
            note = note
        )

        neuralDao.upsertEvent(event)

        if (placeTag != NeuralPlaceTag.UNTAGGED) {
            val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
            neuralDao.upsertModelSnapshot(
                snap.copy(
                    activePlaceTag = placeTag.name,
                    activePlaceUpdatedMs = now
                )
            )
        }

        trainModel(epochs = 12)
        event
    }

    suspend fun recordBackgroundVisit(
        packageName: String,
        displayName: String,
        durationSeconds: Int,
        wasBlocked: Boolean,
        strictModeActive: Boolean
    ) = withContext(Dispatchers.Default) {
        ensureNetworkLoaded()
        val snap = neuralDao.getModelSnapshot()
        val now = System.currentTimeMillis()
        val twoHoursMs = 2L * 60L * 60_000L
        val inheritedPlace = if (snap != null && (now - snap.activePlaceUpdatedMs) <= twoHoursMs) {
            NeuralPlaceTag.entries.firstOrNull { it.name == snap.activePlaceTag } ?: NeuralPlaceTag.UNTAGGED
        } else {
            NeuralPlaceTag.UNTAGGED
        }

        val outcome = when {
            wasBlocked -> NeuralOutcome.BLOCKED
            durationSeconds >= 60 -> NeuralOutcome.SCROLLED
            else -> NeuralOutcome.RESISTED
        }

        recordUrgeEvent(
            targetPackage = packageName,
            targetDisplayName = displayName,
            placeTag = inheritedPlace,
            trigger = NeuralTrigger.AUTO_SIGNAL,
            sessionDurationSeconds = durationSeconds,
            urgeIntensity = if (wasBlocked || durationSeconds >= 120) 4 else 2,
            outcome = outcome,
            strictModeActive = strictModeActive,
            source = NeuralEventSource.AUTO_BACKGROUND,
            note = ""
        )
    }

    suspend fun trainModel(epochs: Int = 25): TrainingResult? = withContext(Dispatchers.Default) {
        trainMutex.withLock {
            ensureNetworkLoaded()
            val events = neuralDao.getAllEventsSnapshot()
            val positiveCount = events.count {
                it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
            }
            val negativeCount = events.size - positiveCount
            val currentSnap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()

            if (events.size < 4 || positiveCount == 0 || negativeCount == 0) {
                neuralDao.upsertModelSnapshot(
                    currentSnap.copy(
                        totalSamples = events.size,
                        positiveCount = positiveCount,
                        negativeCount = negativeCount,
                        maturityStage = NeuralMaturityStage.OBSERVING.name,
                        weightsJson = network.serializeWeights(),
                        lastTrainedMs = System.currentTimeMillis()
                    )
                )
                return@withLock null
            }

            val now = System.currentTimeMillis()
            val sevenDaysAgo = now - 7L * 24L * 60L * 60_000L
            val recent7d = events.filter { it.timestampMs >= sevenDaysAgo }
            val rollingRate = if (recent7d.isNotEmpty()) {
                recent7d.count {
                    it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
                }.toFloat() / recent7d.size.toFloat()
            } else {
                0.5f
            }

            val dataset = events.map { ev ->
                val x = encoder.encode(ev, rollingRate)
                val y = if (ev.outcome == NeuralOutcome.SCROLLED.name || ev.outcome == NeuralOutcome.BLOCKED.name) {
                    1f
                } else {
                    0f
                }
                x to y
            }

            val result = network.train(dataset = dataset, epochs = epochs)

            val newStage = when {
                events.size < MIN_SAMPLES_FOR_READY ||
                    positiveCount < MIN_PER_CLASS_FOR_READY ||
                    negativeCount < MIN_PER_CLASS_FOR_READY -> NeuralMaturityStage.OBSERVING
                result.valAccuracy < MIN_VAL_ACCURACY_FOR_READY -> NeuralMaturityStage.CALIBRATING
                else -> NeuralMaturityStage.READY
            }

            val autoGuardAllowed = if (newStage == NeuralMaturityStage.READY) {
                currentSnap.neuralAutoGuardEnabled
            } else {
                false
            }

            neuralDao.upsertModelSnapshot(
                currentSnap.copy(
                    weightsJson = network.serializeWeights(),
                    totalSamples = events.size,
                    positiveCount = positiveCount,
                    negativeCount = negativeCount,
                    totalEpochs = currentSnap.totalEpochs + result.epochsRun,
                    latestLoss = result.loss,
                    valAccuracy = result.valAccuracy,
                    maturityStage = newStage.name,
                    neuralAutoGuardEnabled = autoGuardAllowed,
                    lastTrainedMs = System.currentTimeMillis()
                )
            )
            result
        }
    }

    suspend fun buildCurrentContextVector(targetPackage: String = "com.instagram.android"): FloatArray =
        withContext(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val dow = cal.get(Calendar.DAY_OF_WEEK)

            val lastEvent = neuralDao.getLastEvent()
            val gapMinutes = if (lastEvent != null) {
                ((now - lastEvent.timestampMs).coerceAtLeast(0L) / 60_000f)
            } else {
                180f
            }
            val burst60m = neuralDao.getEventsInWindow(now - 60L * 60_000L, now).size

            val sevenDaysAgo = now - 7L * 24L * 60L * 60_000L
            val recent7d = neuralDao.getEventsAfter(sevenDaysAgo)
            val rollingRate = if (recent7d.isNotEmpty()) {
                recent7d.count {
                    it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
                }.toFloat() / recent7d.size.toFloat()
            } else {
                0.5f
            }

            val snap = neuralDao.getModelSnapshot()
            val placeTag = snap?.activePlaceTag ?: NeuralPlaceTag.UNTAGGED.name

            encoder.encodeRaw(
                hourOfDay = hour,
                dayOfWeek = dow,
                gapMinutes = gapMinutes,
                burst60m = burst60m,
                sessionDurationSeconds = 60,
                rolling7dUrgeRate = rollingRate,
                placeTag = placeTag,
                trigger = NeuralTrigger.AUTO_SIGNAL.name,
                targetPackage = targetPackage
            )
        }

    suspend fun predictCurrentRisk(targetPackage: String = "com.instagram.android"): Float =
        withContext(Dispatchers.Default) {
            ensureNetworkLoaded()
            val eventsCount = neuralDao.getEventCount()
            if (eventsCount < 4) return@withContext 0.15f
            val ctx = buildCurrentContextVector(targetPackage)
            network.forward(ctx)
        }

    suspend fun get24HourRiskCurve(): List<Float> = withContext(Dispatchers.Default) {
        ensureNetworkLoaded()
        val ctx = buildCurrentContextVector()
        analyzer.generate24HourRiskCurve(network, ctx)
    }

    suspend fun getFeatureAttributions(topK: Int = 3): List<FeatureAttribution> =
        withContext(Dispatchers.Default) {
            ensureNetworkLoaded()
            val ctx = buildCurrentContextVector()
            analyzer.computeFeatureAttribution(network, ctx, topK)
        }

    suspend fun generateInsights(): List<String> = withContext(Dispatchers.Default) {
        ensureNetworkLoaded()
        val events = neuralDao.getAllEventsSnapshot()
        val ctx = buildCurrentContextVector()
        analyzer.generateInsights(events, network, ctx)
    }

    suspend fun updateActivePlaceTag(tag: NeuralPlaceTag) = withContext(Dispatchers.Default) {
        val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
        neuralDao.upsertModelSnapshot(
            snap.copy(
                activePlaceTag = tag.name,
                activePlaceUpdatedMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun toggleNeuralAutoGuard(enabled: Boolean): Boolean = withContext(Dispatchers.Default) {
        val snap = neuralDao.getModelSnapshot() ?: return@withContext false
        if (enabled && snap.maturityStage != NeuralMaturityStage.READY.name) {
            return@withContext false
        }
        neuralDao.upsertModelSnapshot(snap.copy(neuralAutoGuardEnabled = enabled))
        true
    }

    suspend fun updateSensitivityThreshold(threshold: Float) = withContext(Dispatchers.Default) {
        val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
        neuralDao.upsertModelSnapshot(
            snap.copy(sensitivityThreshold = threshold.coerceIn(0.45f, 0.85f))
        )
    }

    suspend fun deleteEvent(eventId: String) = withContext(Dispatchers.Default) {
        neuralDao.deleteEvent(eventId)
        trainModel(epochs = 20)
    }

    suspend fun tagBackgroundEvent(
        eventId: String,
        place: NeuralPlaceTag?,
        trigger: NeuralTrigger?
    ) = withContext(Dispatchers.Default) {
        val existing = neuralDao.getEventById(eventId) ?: return@withContext
        val updated = existing.copy(
            placeTag = place?.name ?: existing.placeTag,
            trigger = trigger?.name ?: existing.trigger
        )
        neuralDao.upsertEvent(updated)
        trainModel(epochs = 15)
    }

    companion object {
        const val MIN_SAMPLES_FOR_READY = 30
        const val MIN_PER_CLASS_FOR_READY = 6
        const val MIN_VAL_ACCURACY_FOR_READY = 0.72f
    }
}
