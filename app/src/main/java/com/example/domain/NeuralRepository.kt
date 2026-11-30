package com.example.domain

import android.content.Context
import com.example.data.local.AccessDatabase
import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralModelSnapshot
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralPlaceTag
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import com.example.neural.DeviceContextClassifier
import com.example.neural.FeatureAttribution
import com.example.neural.FeatureEncoder
import com.example.neural.LiveDeviceContext
import com.example.neural.PatternInsightAnalyzer
import com.example.neural.TrainingResult
import com.example.neural.UrgeNeuralNetwork
import com.example.neural.WeightedSample
import com.example.service.UsageStatsTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.UUID
import kotlin.math.exp
import kotlin.math.ln

class NeuralRepository(
    context: Context,
    private val database: AccessDatabase = AccessDatabase.getInstance(context)
) {
    private val appContext = context.applicationContext
    private val neuralDao = database.neuralDao()
    private val accessDao = database.accessDao()
    private val encoder = FeatureEncoder()
    private val analyzer = PatternInsightAnalyzer()
    private val network = UrgeNeuralNetwork()
    private val trainMutex = Mutex()

    @Volatile
    private var weightsLoaded = false

    val recentEventsFlow: Flow<List<UrgeTelemetryEvent>> = neuralDao.observeRecentEvents()
    val modelSnapshotFlow: Flow<NeuralModelSnapshot?> = neuralDao.observeModelSnapshot()

    suspend fun ensureNetworkLoaded() = withContext(Dispatchers.IO) {
        if (weightsLoaded) return@withContext
        val snapshot = neuralDao.getModelSnapshot()
        if (snapshot != null && snapshot.weightsJson.isNotBlank() &&
            snapshot.architecture == ARCHITECTURE_ID
        ) {
            network.deserializeWeights(snapshot.weightsJson)
        } else {
            val base = snapshot ?: NeuralModelSnapshot(id = 1)
            neuralDao.upsertModelSnapshot(
                base.copy(
                    id = 1,
                    architecture = ARCHITECTURE_ID,
                    weightsJson = network.serializeWeights(),
                    maturityStage = base.maturityStage.ifBlank { NeuralMaturityStage.OBSERVING.name }
                )
            )
        }
        weightsLoaded = true
    }

    /**
     * One-time idempotent cold-start bootstrapper.
     * Ingests up to 7 days of real UsageStatsManager sessions (social urges + quick resists + clean
     * non-distracting active hours) so the model starts calibrated automatically on Day 1.
     */
    suspend fun bootstrapFromHistoryIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        trainMutex.withLock {
            ensureNetworkLoaded()
            val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
            if (snap.bootstrapCompleted) return@withLock false

            val hasUsageAccess = UsageStatsTracker.hasUsageStatsPermission(appContext)
            if (!hasUsageAccess) {
                // If user already accumulated real passive events without Usage Access, run calibration anyway
                val existingCount = neuralDao.getEventCount()
                if (existingCount >= 4) {
                    runTrainingLocked(forceFull = true, forceIncremental = false)
                }
                return@withLock false
            }

            val rules = accessDao.getAppRulesSnapshot()
            val nameByPkg = rules.associate { it.packageName to it.displayName }
            val monitoredPkgs = rules.map { it.packageName }.toSet().ifEmpty { DEFAULT_MONITORED_PACKAGES }

            val historicalSignals = UsageStatsTracker.queryHistoricalUsageSignals(
                context = appContext,
                monitoredPackages = monitoredPkgs,
                daysBack = 7,
                maxSignals = MAX_BOOTSTRAP_EVENTS
            )

            val now = System.currentTimeMillis()
            val eventsToInsert = historicalSignals.map { sig ->
                val cal = Calendar.getInstance().apply { timeInMillis = sig.timestampMs }
                val hour = cal.get(Calendar.HOUR_OF_DAY)
                val dow = cal.get(Calendar.DAY_OF_WEEK)
                val inferredCtx = DeviceContextClassifier.inferContextState(
                    hourOfDay = hour,
                    dayOfWeek = dow,
                    isCharging = false,
                    appSwitchCount5m = sig.appSwitchCount5m,
                    gapMinutes = sig.gapMinutes
                )
                val outcome = when {
                    sig.isUrge -> NeuralOutcome.SCROLLED
                    sig.isCalmWindow -> NeuralOutcome.CALM_CHECKIN
                    else -> NeuralOutcome.RESISTED
                }
                val displayName = when {
                    sig.isCalmWindow -> "Focused Hour"
                    sig.packageName.isNotBlank() -> nameByPkg[sig.packageName] ?: friendlyPackageName(sig.packageName)
                    else -> "Calm Window"
                }
                UrgeTelemetryEvent(
                    id = "boot_${sig.timestampMs}_${sig.packageName.hashCode()}",
                    timestampMs = sig.timestampMs,
                    hourOfDay = hour,
                    dayOfWeek = dow,
                    targetPackage = sig.packageName,
                    targetDisplayName = displayName,
                    placeTag = NeuralPlaceTag.UNTAGGED.name,
                    coarseAreaLabel = "",
                    trigger = NeuralTrigger.AUTO_SIGNAL.name,
                    sessionDurationSeconds = sig.durationSeconds,
                    gapMinutes = sig.gapMinutes,
                    burst60m = if (sig.gapMinutes in 0.5f..60f) 2 else 0,
                    urgeIntensity = when {
                        sig.isUrge && sig.durationSeconds >= 300 -> 4
                        sig.isUrge -> 3
                        else -> 1
                    },
                    outcome = outcome.name,
                    strictModeActive = false,
                    source = NeuralEventSource.BOOTSTRAP.name,
                    note = "",
                    contextState = inferredCtx.name,
                    isCharging = false,
                    appSwitchCount5m = sig.appSwitchCount5m
                )
            }

            if (eventsToInsert.isNotEmpty()) {
                neuralDao.upsertEvents(eventsToInsert)
                neuralDao.pruneOldestBeyond(MAX_STORED_EVENTS)
            }

            val updatedSnap = (neuralDao.getModelSnapshot() ?: snap).copy(
                bootstrapCompleted = true,
                lastTrainedMs = now
            )
            neuralDao.upsertModelSnapshot(updatedSnap)

            runTrainingLocked(forceFull = true, forceIncremental = false)
            eventsToInsert.isNotEmpty()
        }
    }

    suspend fun recordQuickCheckIn(
        targetPackage: String,
        targetDisplayName: String,
        trigger: NeuralTrigger,
        outcome: NeuralOutcome,
        sessionDurationSeconds: Int,
        urgeIntensity: Int,
        strictModeActive: Boolean,
        note: String = ""
    ): UrgeTelemetryEvent = withContext(Dispatchers.IO) {
        ensureNetworkLoaded()
        val now = System.currentTimeMillis()
        val gapMinutes = computeGapSinceLastUrgeMinutes(now)
        val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val burst60m = neuralDao.getEventsInWindow(now - 60L * 60_000L, now).size

        val event = UrgeTelemetryEvent(
            id = UUID.randomUUID().toString(),
            timestampMs = now,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
            targetPackage = targetPackage,
            targetDisplayName = targetDisplayName,
            placeTag = NeuralPlaceTag.UNTAGGED.name,
            coarseAreaLabel = "",
            trigger = trigger.name,
            sessionDurationSeconds = sessionDurationSeconds,
            gapMinutes = gapMinutes,
            burst60m = burst60m,
            urgeIntensity = urgeIntensity.coerceIn(1, 5),
            outcome = outcome.name,
            strictModeActive = strictModeActive,
            source = NeuralEventSource.MANUAL_JOURNAL.name,
            note = note,
            contextState = liveCtx.contextState.name,
            isCharging = liveCtx.isCharging,
            appSwitchCount5m = liveCtx.appSwitchesLast5m
        )

        persistAndAutoLearn(event = event, forceIncremental = true)
        event
    }

    suspend fun recordBackgroundVisit(
        packageName: String,
        displayName: String,
        durationSeconds: Int,
        wasBlocked: Boolean,
        strictModeActive: Boolean,
        wasImpulseBorrow: Boolean = false
    ) = withContext(Dispatchers.IO) {
        ensureNetworkLoaded()
        val now = System.currentTimeMillis()
        val gapMinutes = computeGapSinceLastUrgeMinutes(now)
        val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val burst60m = neuralDao.getEventsInWindow(now - 60L * 60_000L, now).size

        val outcome = when {
            wasBlocked -> NeuralOutcome.BLOCKED
            wasImpulseBorrow || durationSeconds >= 45 -> NeuralOutcome.SCROLLED
            else -> NeuralOutcome.RESISTED
        }

        // Online false-negative sensitivity tuning: if a substantial unpredicted scroll binge (>= 3m)
        // slipped below our threshold while Armed, tighten sensitivity slightly (-0.01f).
        if (!wasBlocked && durationSeconds >= 180) {
            val snap = neuralDao.getModelSnapshot()
            if (snap != null && snap.maturityStage == NeuralMaturityStage.READY.name) {
                val predicted = predictCurrentRisk(packageName)
                if (predicted < snap.effectiveThreshold) {
                    val nextOffset = (snap.thresholdOffset - 0.01f).coerceIn(-MAX_THRESHOLD_OFFSET, MAX_THRESHOLD_OFFSET)
                    neuralDao.upsertModelSnapshot(snap.copy(thresholdOffset = nextOffset))
                }
            }
        }

        val event = UrgeTelemetryEvent(
            id = UUID.randomUUID().toString(),
            timestampMs = now,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
            targetPackage = packageName,
            targetDisplayName = displayName,
            placeTag = NeuralPlaceTag.UNTAGGED.name,
            coarseAreaLabel = "",
            trigger = NeuralTrigger.AUTO_SIGNAL.name,
            sessionDurationSeconds = durationSeconds,
            gapMinutes = gapMinutes,
            burst60m = burst60m,
            urgeIntensity = when {
                wasImpulseBorrow -> 5
                wasBlocked || durationSeconds >= 180 -> 4
                outcome.isPositiveUrge -> 3
                else -> 1
            },
            outcome = outcome.name,
            strictModeActive = strictModeActive,
            source = NeuralEventSource.AUTO_BACKGROUND.name,
            note = if (wasImpulseBorrow) "2× Vault impulse borrow" else "",
            contextState = liveCtx.contextState.name,
            isCharging = liveCtx.isCharging,
            appSwitchCount5m = liveCtx.appSwitchesLast5m
        )

        persistAndAutoLearn(event = event, forceIncremental = false)
    }

    /**
     * Records natural positive focus milestones (completed Focus Lockdowns, early banked windows)
     * as balanced negative ("calm/resisted") training examples.
     */
    suspend fun recordCalmMilestone(
        label: String,
        durationSeconds: Int,
        strictModeActive: Boolean
    ) = withContext(Dispatchers.IO) {
        ensureNetworkLoaded()
        val now = System.currentTimeMillis()
        val gapMinutes = computeGapSinceLastUrgeMinutes(now)
        val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val burst60m = neuralDao.getEventsInWindow(now - 60L * 60_000L, now).size

        val event = UrgeTelemetryEvent(
            id = UUID.randomUUID().toString(),
            timestampMs = now,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
            targetPackage = "",
            targetDisplayName = label,
            placeTag = NeuralPlaceTag.UNTAGGED.name,
            coarseAreaLabel = "",
            trigger = NeuralTrigger.AUTO_SIGNAL.name,
            sessionDurationSeconds = durationSeconds,
            gapMinutes = gapMinutes,
            burst60m = burst60m,
            urgeIntensity = 1,
            outcome = NeuralOutcome.RESISTED.name,
            strictModeActive = strictModeActive,
            source = NeuralEventSource.AUTO_BACKGROUND.name,
            note = "",
            contextState = liveCtx.contextState.name,
            isCharging = liveCtx.isCharging,
            appSwitchCount5m = liveCtx.appSwitchesLast5m
        )

        persistAndAutoLearn(event = event, forceIncremental = false)
    }

    /**
     * Passively samples clean, distraction-free active hours (when screen is interactive and
     * at least 45m have passed since any urge event and 60m since the previous clean sample).
     */
    suspend fun maybeRecordCleanActiveHour(strictModeActive: Boolean): Boolean = withContext(Dispatchers.IO) {
        ensureNetworkLoaded()
        val now = System.currentTimeMillis()
        val gapMinutes = computeGapSinceLastUrgeMinutes(now)
        val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
        if (!liveCtx.isInteractive) return@withContext false
        if (gapMinutes < 45f) return@withContext false

        val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
        if (now - snap.lastCleanSampleMs < CLEAN_SAMPLE_INTERVAL_MS) return@withContext false

        neuralDao.upsertModelSnapshot(snap.copy(lastCleanSampleMs = now))

        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val event = UrgeTelemetryEvent(
            id = UUID.randomUUID().toString(),
            timestampMs = now,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
            targetPackage = "",
            targetDisplayName = "Clean Focus Hour",
            placeTag = NeuralPlaceTag.UNTAGGED.name,
            coarseAreaLabel = "",
            trigger = NeuralTrigger.AUTO_SIGNAL.name,
            sessionDurationSeconds = 3600,
            gapMinutes = gapMinutes,
            burst60m = 0,
            urgeIntensity = 1,
            outcome = NeuralOutcome.CALM_CHECKIN.name,
            strictModeActive = strictModeActive,
            source = NeuralEventSource.AUTO_BACKGROUND.name,
            note = "",
            contextState = liveCtx.contextState.name,
            isCharging = liveCtx.isCharging,
            appSwitchCount5m = liveCtx.appSwitchesLast5m
        )
        persistAndAutoLearn(event = event, forceIncremental = false)
        true
    }

    /**
     * Closes the online feedback loop when a proactive Neural Auto-Guard overlay is shown.
     * - dismissedAsFalseAlarm = true: user chose "Not an urge • Continue" -> logs calm signal &
     *   gently relaxes threshold (+0.015f) to reduce noise.
     * - dismissedAsFalseAlarm = false: user tapped "Return to Calm" -> logs resisted win.
     */
    suspend fun recordProtectionFeedback(
        packageName: String,
        displayName: String,
        dismissedAsFalseAlarm: Boolean,
        strictModeActive: Boolean
    ) = withContext(Dispatchers.IO) {
        ensureNetworkLoaded()
        val now = System.currentTimeMillis()
        val gapMinutes = computeGapSinceLastUrgeMinutes(now)
        val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val burst60m = neuralDao.getEventsInWindow(now - 60L * 60_000L, now).size

        if (dismissedAsFalseAlarm) {
            val snap = neuralDao.getModelSnapshot()
            if (snap != null) {
                val nextOffset = (snap.thresholdOffset + 0.015f).coerceIn(-MAX_THRESHOLD_OFFSET, MAX_THRESHOLD_OFFSET)
                neuralDao.upsertModelSnapshot(snap.copy(thresholdOffset = nextOffset))
            }
        }

        val event = UrgeTelemetryEvent(
            id = UUID.randomUUID().toString(),
            timestampMs = now,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
            targetPackage = packageName,
            targetDisplayName = displayName,
            placeTag = NeuralPlaceTag.UNTAGGED.name,
            coarseAreaLabel = "",
            trigger = NeuralTrigger.AUTO_SIGNAL.name,
            sessionDurationSeconds = 0,
            gapMinutes = gapMinutes,
            burst60m = burst60m,
            urgeIntensity = if (dismissedAsFalseAlarm) 1 else 2,
            outcome = if (dismissedAsFalseAlarm) NeuralOutcome.CALM_CHECKIN.name else NeuralOutcome.RESISTED.name,
            strictModeActive = strictModeActive,
            source = NeuralEventSource.AUTO_BACKGROUND.name,
            note = if (dismissedAsFalseAlarm) "Marked calm • threshold relaxed" else "Paused by Neural Guard",
            contextState = liveCtx.contextState.name,
            isCharging = liveCtx.isCharging,
            appSwitchCount5m = liveCtx.appSwitchesLast5m
        )
        persistAndAutoLearn(event = event, forceIncremental = true)
    }

    /**
     * Periodic background maintenance check (called on app resume / tick) to guarantee
     * continual full self-calibration at least every 12 hours when new data exists.
     */
    suspend fun runPeriodicMaintenanceIfDue(): Boolean = withContext(Dispatchers.IO) {
        trainMutex.withLock {
            ensureNetworkLoaded()
            val snap = neuralDao.getModelSnapshot() ?: return@withLock false
            val now = System.currentTimeMillis()
            val dueByAge = snap.lastFullCalibrationMs == 0L ||
                (now - snap.lastFullCalibrationMs) >= FULL_CALIBRATION_INTERVAL_MS
            val hasNewData = snap.pendingNewSamples > 0 || snap.totalEpochs == 0
            if (dueByAge && hasNewData) {
                runTrainingLocked(forceFull = true, forceIncremental = false) != null
            } else {
                false
            }
        }
    }

    private suspend fun persistAndAutoLearn(
        event: UrgeTelemetryEvent,
        forceIncremental: Boolean
    ) {
        trainMutex.withLock {
            neuralDao.upsertEvent(event)
            neuralDao.pruneOldestBeyond(MAX_STORED_EVENTS)

            val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
            val nextPending = snap.pendingNewSamples + 1
            neuralDao.upsertModelSnapshot(snap.copy(pendingNewSamples = nextPending))

            val totalCount = neuralDao.getEventCount()
            val now = System.currentTimeMillis()
            val shouldFull = totalCount >= MIN_SAMPLES_FOR_READY && (
                nextPending >= FULL_RETRAIN_SAMPLE_BATCH ||
                    snap.lastFullCalibrationMs == 0L ||
                    (now - snap.lastFullCalibrationMs) >= FULL_CALIBRATION_INTERVAL_MS ||
                    snap.maturityStage != NeuralMaturityStage.READY.name
                )
            val shouldIncremental = forceIncremental || nextPending >= INCREMENTAL_SAMPLE_BATCH

            if (shouldFull || shouldIncremental) {
                runTrainingLocked(forceFull = shouldFull, forceIncremental = shouldIncremental)
            } else {
                // Keep snapshot counts fresh even between debounced training passes
                val events = neuralDao.getAllEventsSnapshot()
                val pos = events.count { it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name }
                neuralDao.upsertModelSnapshot(
                    snap.copy(
                        totalSamples = events.size,
                        positiveCount = pos,
                        negativeCount = events.size - pos,
                        pendingNewSamples = nextPending
                    )
                )
            }
        }
    }

    private suspend fun runTrainingLocked(
        forceFull: Boolean,
        forceIncremental: Boolean
    ): TrainingResult? {
        ensureNetworkLoaded()
        val events = neuralDao.getAllEventsSnapshot()
        val positiveCount = events.count {
            it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
        }
        val negativeCount = events.size - positiveCount
        val currentSnap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
        val now = System.currentTimeMillis()

        if (events.size < 4 || positiveCount == 0 || negativeCount == 0) {
            neuralDao.upsertModelSnapshot(
                currentSnap.copy(
                    architecture = ARCHITECTURE_ID,
                    totalSamples = events.size,
                    positiveCount = positiveCount,
                    negativeCount = negativeCount,
                    maturityStage = NeuralMaturityStage.OBSERVING.name,
                    neuralAutoGuardEnabled = false,
                    weightsJson = network.serializeWeights(),
                    pendingNewSamples = 0,
                    lastTrainedMs = now
                )
            )
            return null
        }

        val sevenDaysAgo = now - 7L * 24L * 60L * 60_000L
        val recent7d = events.filter { it.timestampMs >= sevenDaysAgo }
        val rollingRate = if (recent7d.isNotEmpty()) {
            recent7d.count {
                it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
            }.toFloat() / recent7d.size.toFloat()
        } else {
            0.5f
        }

        val decayRate = ln(2.0) / RECENCY_HALF_LIFE_DAYS
        val weightedDataset = events.map { ev ->
            val x = encoder.encode(ev, rollingRate)
            val y = if (ev.outcome == NeuralOutcome.SCROLLED.name || ev.outcome == NeuralOutcome.BLOCKED.name) {
                1f
            } else {
                0f
            }
            val ageDays = ((now - ev.timestampMs).coerceAtLeast(0L) / 86_400_000.0)
            val recencyWeight = exp(-ageDays * decayRate).toFloat().coerceIn(0.25f, 1.0f)
            val sourceMultiplier = when (ev.source) {
                NeuralEventSource.BOOTSTRAP.name -> 0.65f
                NeuralEventSource.MANUAL_JOURNAL.name -> 1.25f
                else -> 1.0f
            }
            WeightedSample(features = x, label = y, weight = recencyWeight * sourceMultiplier)
        }

        val isFullPass = forceFull || !forceIncremental
        val result = network.trainWeighted(
            dataset = weightedDataset,
            epochs = if (isFullPass) FULL_CALIBRATION_EPOCHS else INCREMENTAL_EPOCHS,
            learningRate = if (isFullPass) 0.0025f else 0.0012f,
            l2Lambda = 0.0002f,
            validationSplit = 0.2f,
            optimizeThreshold = isFullPass
        )

        val qualityMet = result.valAccuracy >= MIN_VAL_ACCURACY_FOR_READY ||
            result.f05Score >= MIN_F05_FOR_READY

        val newStage = when {
            events.size < MIN_SAMPLES_FOR_READY ||
                positiveCount < MIN_PER_CLASS_FOR_READY ||
                negativeCount < MIN_PER_CLASS_FOR_READY -> NeuralMaturityStage.OBSERVING
            !qualityMet -> NeuralMaturityStage.CALIBRATING
            else -> NeuralMaturityStage.READY
        }

        // Auto-arm automatically once calibrated unless explicitly paused by the user in Settings
        val autoGuardActive = newStage == NeuralMaturityStage.READY && !currentSnap.autoGuardPausedByUser

        val nextThreshold = if (isFullPass) {
            result.optimalThreshold.coerceIn(0.50f, 0.85f)
        } else {
            currentSnap.sensitivityThreshold.coerceIn(0.50f, 0.85f)
        }
        val nextOffset = if (isFullPass) 0f else currentSnap.thresholdOffset

        neuralDao.upsertModelSnapshot(
            currentSnap.copy(
                architecture = ARCHITECTURE_ID,
                weightsJson = network.serializeWeights(),
                totalSamples = events.size,
                positiveCount = positiveCount,
                negativeCount = negativeCount,
                totalEpochs = currentSnap.totalEpochs + result.epochsRun,
                latestLoss = result.loss,
                valAccuracy = result.valAccuracy,
                validationPrecision = result.precision,
                validationRecall = result.recall,
                validationF05 = result.f05Score,
                maturityStage = newStage.name,
                neuralAutoGuardEnabled = autoGuardActive,
                sensitivityThreshold = nextThreshold,
                thresholdOffset = nextOffset,
                pendingNewSamples = 0,
                lastTrainedMs = now,
                lastFullCalibrationMs = if (isFullPass) now else currentSnap.lastFullCalibrationMs
            )
        )
        return result
    }

    suspend fun getLiveDeviceContext(): LiveDeviceContext = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val gapMinutes = computeGapSinceLastUrgeMinutes(now)
        DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
    }

    suspend fun buildCurrentContextVector(targetPackage: String = "com.instagram.android"): FloatArray =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val dow = cal.get(Calendar.DAY_OF_WEEK)

            val gapMinutes = computeGapSinceLastUrgeMinutes(now)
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

            val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
            val strictNow = accessDao.getUserStateSnapshot()?.strictModeEnabled == true

            encoder.encodeRaw(
                hourOfDay = hour,
                dayOfWeek = dow,
                gapMinutes = gapMinutes,
                burst60m = burst60m,
                sessionDurationSeconds = 60,
                rolling7dUrgeRate = rollingRate,
                contextState = liveCtx.contextState,
                isCharging = liveCtx.isCharging,
                appSwitchCount5m = liveCtx.appSwitchesLast5m,
                trigger = NeuralTrigger.AUTO_SIGNAL.name,
                strictModeActive = strictNow,
                urgeIntensity = 3,
                targetPackage = targetPackage
            )
        }

    suspend fun predictCurrentRisk(targetPackage: String = "com.instagram.android"): Float =
        withContext(Dispatchers.IO) {
            ensureNetworkLoaded()
            val eventsCount = neuralDao.getEventCount()
            if (eventsCount < 4) return@withContext 0.15f
            val ctx = buildCurrentContextVector(targetPackage)
            network.forward(ctx)
        }

    suspend fun get24HourRiskCurve(): List<Float> = withContext(Dispatchers.IO) {
        ensureNetworkLoaded()
        val ctx = buildCurrentContextVector()
        analyzer.generate24HourRiskCurve(network, ctx)
    }

    suspend fun getFeatureAttributions(topK: Int = 3): List<FeatureAttribution> =
        withContext(Dispatchers.IO) {
            ensureNetworkLoaded()
            val ctx = buildCurrentContextVector()
            analyzer.computeFeatureAttribution(network, ctx, topK)
        }

    suspend fun generateInsights(): List<String> = withContext(Dispatchers.IO) {
        ensureNetworkLoaded()
        val events = neuralDao.getAllEventsSnapshot()
        val ctx = buildCurrentContextVector()
        analyzer.generateInsights(events, network, ctx)
    }

    suspend fun setAutoGuardPaused(paused: Boolean) = withContext(Dispatchers.IO) {
        val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
        val isReady = snap.maturityStage == NeuralMaturityStage.READY.name
        neuralDao.upsertModelSnapshot(
            snap.copy(
                autoGuardPausedByUser = paused,
                neuralAutoGuardEnabled = isReady && !paused
            )
        )
    }

    suspend fun resetLearnedModel() = withContext(Dispatchers.IO) {
        trainMutex.withLock {
            neuralDao.deleteAllEvents()
            network.resetWeights()
            weightsLoaded = true
            neuralDao.upsertModelSnapshot(
                NeuralModelSnapshot(
                    id = 1,
                    architecture = ARCHITECTURE_ID,
                    weightsJson = network.serializeWeights(),
                    maturityStage = NeuralMaturityStage.OBSERVING.name,
                    bootstrapCompleted = false,
                    autoGuardPausedByUser = false,
                    neuralAutoGuardEnabled = false
                )
            )
        }
        bootstrapFromHistoryIfNeeded()
    }

    suspend fun deleteEvent(eventId: String) = withContext(Dispatchers.IO) {
        trainMutex.withLock {
            neuralDao.deleteEvent(eventId)
            runTrainingLocked(forceFull = true, forceIncremental = false)
        }
    }

    private suspend fun computeGapSinceLastUrgeMinutes(nowMs: Long): Float {
        val lastUrge = neuralDao.getLastUrgeEvent() ?: return 180f
        return ((nowMs - lastUrge.timestampMs).coerceAtLeast(0L) / 60_000f)
    }

    private fun friendlyPackageName(pkg: String): String = when (pkg) {
        "com.instagram.android" -> "Instagram Reels"
        "com.google.android.youtube" -> "YouTube Shorts"
        "com.zhiliaoapp.musically" -> "TikTok"
        "com.facebook.katana" -> "Facebook"
        "com.snapchat.android" -> "Snapchat"
        "com.twitter.android" -> "X"
        "com.reddit.frontpage" -> "Reddit"
        else -> pkg.substringAfterLast('.')
    }

    companion object {
        const val ARCHITECTURE_ID = "MLP_24_16_8_1_AUTO"
        const val MIN_SAMPLES_FOR_READY = 12
        const val MIN_PER_CLASS_FOR_READY = 4
        const val MIN_VAL_ACCURACY_FOR_READY = 0.60f
        const val MIN_F05_FOR_READY = 0.55f

        private const val MAX_STORED_EVENTS = 1000
        private const val MAX_BOOTSTRAP_EVENTS = 120
        private const val RECENCY_HALF_LIFE_DAYS = 14.0
        private const val INCREMENTAL_SAMPLE_BATCH = 3
        private const val FULL_RETRAIN_SAMPLE_BATCH = 8
        private const val INCREMENTAL_EPOCHS = 8
        private const val FULL_CALIBRATION_EPOCHS = 28
        private const val FULL_CALIBRATION_INTERVAL_MS = 12L * 60L * 60_000L
        private const val CLEAN_SAMPLE_INTERVAL_MS = 60L * 60_000L
        private const val MAX_THRESHOLD_OFFSET = 0.08f

        private val DEFAULT_MONITORED_PACKAGES = setOf(
            "com.instagram.android",
            "com.google.android.youtube",
            "com.zhiliaoapp.musically",
            "com.facebook.katana",
            "com.snapchat.android",
            "com.twitter.android",
            "com.reddit.frontpage"
        )
    }
}
