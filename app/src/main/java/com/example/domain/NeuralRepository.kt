package com.example.domain

import android.content.Context
import com.example.data.cloud.CloudSyncRepository
import com.example.data.local.AccessDatabase
import com.example.data.local.AccessPreferences
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralModelSnapshot
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralPlaceTag
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import com.example.neural.CurrentHourSnapshot
import com.example.neural.DeviceContextClassifier
import com.example.neural.EarnedBreakDecision
import com.example.neural.EarnedBreakModel
import com.example.neural.EmergingSurgeItem
import com.example.neural.FeatureAttribution
import com.example.neural.FeatureEncoder
import com.example.neural.FriendVoiceComposer
import com.example.neural.FriendVoiceHarness
import com.example.neural.ToneBanditState
import com.example.neural.VoiceContext
import com.example.neural.VoiceIntensity
import com.example.neural.VoiceMessage
import com.example.neural.VoiceMode
import com.example.neural.VoiceTone
import com.example.neural.HourLiveStatus
import com.example.neural.HourlyCurvePoint
import com.example.neural.LiveDeviceContext
import com.example.neural.PatternHourlyEngine
import com.example.neural.PatternInsightAnalyzer
import com.example.neural.PreSpikePredictor
import com.example.neural.TrainingResult
import com.example.neural.UpcomingSpikeAlert
import com.example.neural.UrgeNeuralNetwork
import com.example.neural.WeightedSample
import com.example.service.UsageStatsTracker
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.UUID

class NeuralRepository(
    context: Context,
    private val database: AccessDatabase = AccessDatabase.getInstance(context)
) {
    private val appContext = context.applicationContext
    private val neuralDao = database.neuralDao()
    private val accessDao = database.accessDao()
    private val preferences = AccessPreferences(appContext)
    private val cloudSyncHandler = CoroutineExceptionHandler { _, _ -> }
    private val cloudSyncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + cloudSyncHandler)
    private val cloudUploadMutex = Mutex()
    private val engine = PatternHourlyEngine()
    private val encoder = FeatureEncoder()
    private val network = UrgeNeuralNetwork()
    private val earnedBreakModel = EarnedBreakModel()
    private val advisorPrefs by lazy {
        appContext.getSharedPreferences("access_neural_v3_advisor", Context.MODE_PRIVATE)
    }
    private val voiceBandit = ToneBanditState()
    private val voiceComposer = FriendVoiceComposer(voiceBandit)
    @Volatile
    private var voiceBanditLoaded = false
    private val insightAnalyzer = PatternInsightAnalyzer()
    private val engineMutex = Mutex()

    @Volatile
    private var stateLoaded = false

    @Volatile
    private var mlpLoaded = false

    @Volatile
    private var mlpThreshold = DEFAULT_ALERT_THRESHOLD

    @Volatile
    private var latestMlpMetrics = TrainingResult(0f, 0f, 0, optimalThreshold = DEFAULT_ALERT_THRESHOLD)

    val recentEventsFlow: Flow<List<UrgeTelemetryEvent>> = neuralDao.observeRecentEvents()
    val modelSnapshotFlow: Flow<NeuralModelSnapshot?> = neuralDao.observeModelSnapshot()

    suspend fun ensureNetworkLoaded() = withContext(Dispatchers.IO) {
        if (stateLoaded) return@withContext
        engineMutex.withLock {
            if (stateLoaded) return@withLock
            ensureLoadedLocked()
        }
    }

    private suspend fun ensureLoadedLocked() {
        ensureMlpLoadedLocked()
        val now = System.currentTimeMillis()
        val snapshot = neuralDao.getModelSnapshot()
        val loadedV2 = snapshot != null &&
            snapshot.architecture == ARCHITECTURE_ID &&
            snapshot.weightsJson.isNotBlank() &&
            engine.deserializeState(snapshot.weightsJson)

        if (snapshot != null && loadedV2) {
            val beforeJson = snapshot.weightsJson
            engine.advanceToTime(now)
            val afterJson = engine.serializeState()
            if (afterJson != beforeJson) {
                persistEngineSnapshotLocked(now = now)
            }
        } else {
            // Upgrade from legacy MLP or cold start: rebuild via chronological day-by-day replay
            rebuildChronologicallyLocked(now = now)
        }
        stateLoaded = true
    }

    private fun ensureMlpLoadedLocked(forceResetToPretrained: Boolean = false) {
        if (mlpLoaded && !forceResetToPretrained) return
        val liveFile = File(appContext.filesDir, LIVE_MLP_WEIGHTS_FILE)
        if (!forceResetToPretrained && liveFile.exists()) {
            val loaded = runCatching {
                val json = liveFile.readText()
                if (network.deserializeWeights(json)) {
                    network.readOptimalThreshold(json)?.let { mlpThreshold = it }
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
            if (loaded) {
                mlpLoaded = true
                return
            }
        }

        val assetLoaded = runCatching {
            appContext.assets.open(UrgeNeuralNetwork.PRETRAINED_ASSET_PATH).bufferedReader().use { reader ->
                val json = reader.readText()
                earnedBreakModel.deserializeFromAssetJson(json)
                if (network.deserializeWeights(json)) {
                    mlpThreshold = network.readOptimalThreshold(json) ?: DEFAULT_ALERT_THRESHOLD
                    true
                } else {
                    false
                }
            }
        }.getOrDefault(false)

        if (!assetLoaded && forceResetToPretrained) {
            network.resetWeights()
            mlpThreshold = DEFAULT_ALERT_THRESHOLD
        }
        mlpLoaded = true
    }

    private fun persistLiveMlpWeightsLocked() {
        runCatching {
            val payload = buildString {
                val raw = network.serializeWeights()
                append("{\"optimalThreshold\":").append(mlpThreshold).append(',')
                append(raw.removePrefix("{"))
            }
            File(appContext.filesDir, LIVE_MLP_WEIGHTS_FILE).writeText(payload)
        }
    }

    /**
     * One-time idempotent cold-start bootstrapper.
     * Ingests up to 7 days of real UsageStatsManager sessions (using verbatim DeviceContextClassifier)
     * and replays them chronologically day-by-day through PatternHourlyEngine's consolidation pipeline.
     */
    suspend fun bootstrapFromHistoryIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
            if (snap.bootstrapCompleted) return@withLock false

            val now = System.currentTimeMillis()
            val hasUsageAccess = UsageStatsTracker.hasUsageStatsPermission(appContext)
            if (!hasUsageAccess) {
                val existingCount = neuralDao.getEventCount()
                if (existingCount > 0) {
                    rebuildChronologicallyLocked(now = now)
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

            rebuildChronologicallyLocked(now = now)
            if (eventsToInsert.isNotEmpty()) {
                scheduleNeuralCloudUpload(immediate = true)
            }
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
        engineMutex.withLock {
            ensureLoadedLocked()
            val now = System.currentTimeMillis()
            val gapMinutes = computeGapSinceLastUrgeMinutes(now)
            val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val burst60m = neuralDao.getEventsInWindow(now - 60L * 60_000L, now).size

            val rawEvent = UrgeTelemetryEvent(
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

            val monitored = getMonitoredPackagesLocked()
            val result = engine.ingestEvent(
                event = rawEvent,
                monitoredPackages = monitored,
                wasBlockedHint = outcome == NeuralOutcome.BLOCKED,
                wasImpulseBorrowHint = false
            )

            val taggedNote = if (result.deduplicatedWithRecent) {
                if (note.isBlank()) {
                    result.mergedTriggerNote ?: "Merged with recent shield block"
                } else {
                    "$note • merged with shield block"
                }
            } else {
                note
            }
            val taggedEvent = rawEvent.copy(
                note = taggedNote,
                patternStatus = if (result.deduplicatedWithRecent) {
                    "DEDUP_MERGED"
                } else {
                    result.statusAtIngest.name
                },
                isOutOfPattern = result.isOutOfPattern
            )

            neuralDao.upsertEvent(taggedEvent)
            neuralDao.pruneOldestBeyond(MAX_STORED_EVENTS)
            fineTuneMlpFromStoredEventsLocked(epochs = 6)
            persistEngineSnapshotLocked(now = now)
            scheduleNeuralCloudUpload(immediate = true)
            taggedEvent
        }
    }

    suspend fun recordBackgroundVisit(
        packageName: String,
        displayName: String,
        durationSeconds: Int,
        wasBlocked: Boolean,
        strictModeActive: Boolean,
        wasImpulseBorrow: Boolean = false
    ) = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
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

            // Online false-negative sensitivity tuning for substantial unpredicted binges
            if (!wasBlocked && durationSeconds >= 180) {
                val snap = neuralDao.getModelSnapshot()
                if (snap != null && snap.maturityStage == NeuralMaturityStage.READY.name) {
                    val predicted = engine.predictCurrentRisk(now)
                    if (predicted < snap.effectiveThreshold) {
                        val nextOffset = (snap.thresholdOffset - 0.01f).coerceIn(-MAX_THRESHOLD_OFFSET, MAX_THRESHOLD_OFFSET)
                        neuralDao.upsertModelSnapshot(snap.copy(thresholdOffset = nextOffset))
                    }
                }
            }

            val rawEvent = UrgeTelemetryEvent(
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

            val monitored = getMonitoredPackagesLocked()
            val result = engine.ingestEvent(
                event = rawEvent,
                monitoredPackages = monitored,
                wasBlockedHint = wasBlocked,
                wasImpulseBorrowHint = wasImpulseBorrow
            )

            // Do not pollute telemetry log with filtered non-compulsive utility opens
            if (result.filteredAsUtility) {
                persistEngineSnapshotLocked(now = now)
                return@withLock
            }

            val taggedEvent = rawEvent.copy(
                patternStatus = if (result.deduplicatedWithRecent) {
                    "DEDUP_MERGED"
                } else {
                    result.statusAtIngest.name
                },
                isOutOfPattern = result.isOutOfPattern
            )
            neuralDao.upsertEvent(taggedEvent)
            neuralDao.pruneOldestBeyond(MAX_STORED_EVENTS)
            fineTuneMlpFromStoredEventsLocked(epochs = 6)
            persistEngineSnapshotLocked(now = now)
            scheduleNeuralCloudUpload(immediate = false)
        }
    }

    suspend fun recordCalmMilestone(
        label: String,
        durationSeconds: Int,
        strictModeActive: Boolean
    ) = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            val now = System.currentTimeMillis()
            val gapMinutes = computeGapSinceLastUrgeMinutes(now)
            val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val burst60m = neuralDao.getEventsInWindow(now - 60L * 60_000L, now).size

            val rawEvent = UrgeTelemetryEvent(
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

            val result = engine.ingestEvent(rawEvent, getMonitoredPackagesLocked())
            val taggedEvent = rawEvent.copy(
                patternStatus = result.statusAtIngest.name,
                isOutOfPattern = false
            )
            neuralDao.upsertEvent(taggedEvent)
            neuralDao.pruneOldestBeyond(MAX_STORED_EVENTS)
            fineTuneMlpFromStoredEventsLocked(epochs = 4)
            persistEngineSnapshotLocked(now = now)
            scheduleNeuralCloudUpload(immediate = false)
        }
    }

    /**
     * Marks the active hour as device-active when interactive, consolidates any completed
     * clock hour, and logs a clean active hour once per 60m when distraction-free.
     */
    suspend fun maybeRecordCleanActiveHour(strictModeActive: Boolean): Boolean = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            val now = System.currentTimeMillis()
            val gapMinutes = computeGapSinceLastUrgeMinutes(now)
            val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
            if (!liveCtx.isInteractive) return@withLock false

            // Always mark current hour device-active so clean active hours can decay properly on rollover
            engine.markDeviceActive(now)

            if (gapMinutes < 45f) {
                persistEngineSnapshotLocked(now = now)
                return@withLock false
            }

            val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
            if (now - snap.lastCleanSampleMs < CLEAN_SAMPLE_INTERVAL_MS) {
                persistEngineSnapshotLocked(now = now)
                return@withLock false
            }

            neuralDao.upsertModelSnapshot(snap.copy(lastCleanSampleMs = now))

            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val rawEvent = UrgeTelemetryEvent(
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

            val result = engine.ingestEvent(rawEvent, getMonitoredPackagesLocked())
            neuralDao.upsertEvent(
                rawEvent.copy(
                    patternStatus = result.statusAtIngest.name,
                    isOutOfPattern = false
                )
            )
            neuralDao.pruneOldestBeyond(MAX_STORED_EVENTS)
            fineTuneMlpFromStoredEventsLocked(epochs = 4)
            persistEngineSnapshotLocked(now = now)
            scheduleNeuralCloudUpload(immediate = false)
            true
        }
    }

    suspend fun recordProtectionFeedback(
        packageName: String,
        displayName: String,
        dismissedAsFalseAlarm: Boolean,
        strictModeActive: Boolean
    ) = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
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

            val rawEvent = UrgeTelemetryEvent(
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

            val result = engine.ingestEvent(rawEvent, getMonitoredPackagesLocked())
            neuralDao.upsertEvent(
                rawEvent.copy(
                    patternStatus = result.statusAtIngest.name,
                    isOutOfPattern = false
                )
            )
            neuralDao.pruneOldestBeyond(MAX_STORED_EVENTS)
            fineTuneMlpFromStoredEventsLocked(epochs = 8)
            persistEngineSnapshotLocked(now = now)
            scheduleNeuralCloudUpload(immediate = true)
        }
    }

    /**
     * Advances the per-clock-hour consolidation clock (e.g., on app resume or periodic tick).
     * Consolidates any completed active clock hour without touching offline gap hours.
     */
    suspend fun runPeriodicMaintenanceIfDue(): Boolean = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            val now = System.currentTimeMillis()
            val before = engine.serializeState()
            val liveCtx = DeviceContextClassifier.captureLiveContext(
                appContext,
                computeGapSinceLastUrgeMinutes(now),
                now
            )
            engine.advanceToTime(now)
            if (liveCtx.isInteractive) {
                engine.markDeviceActive(now)
            }
            val after = engine.serializeState()
            if (after != before) {
                persistEngineSnapshotLocked(now = now)
                true
            } else {
                false
            }
        }
    }

    suspend fun getLiveDeviceContext(): LiveDeviceContext = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val gapMinutes = computeGapSinceLastUrgeMinutes(now)
        DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
    }

    suspend fun predictCurrentRisk(targetPackage: String = "com.instagram.android"): Float =
        withContext(Dispatchers.IO) {
            engineMutex.withLock {
                ensureLoadedLocked()
                val now = System.currentTimeMillis()
                val patternRisk = engine.predictCurrentRisk(now)
                val liveFeatures = buildLiveFeaturesLocked(now, targetPackage)
                val mlpRisk = network.forward(liveFeatures)
                val blended = if (engine.isCalibrating()) {
                    0.45f * patternRisk + 0.55f * mlpRisk
                } else {
                    0.75f * patternRisk + 0.25f * mlpRisk
                }
                blended.coerceIn(0.06f, 0.95f)
            }
        }

    suspend fun getCurrentHourSnapshot(): CurrentHourSnapshot = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            engine.getCurrentHourSnapshot(System.currentTimeMillis())
        }
    }

    suspend fun get24HourPoints(): List<HourlyCurvePoint> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            engine.get24HourPoints(System.currentTimeMillis())
        }
    }

    suspend fun get24HourRiskCurve(): List<Float> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            engine.get24HourRiskCurve(System.currentTimeMillis())
        }
    }

    suspend fun getEmergingSurges(): List<EmergingSurgeItem> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            engine.getEmergingSurges(System.currentTimeMillis())
        }
    }

    suspend fun getFeatureAttributions(topK: Int = 3): List<FeatureAttribution> =
        withContext(Dispatchers.IO) {
            engineMutex.withLock {
                ensureLoadedLocked()
                val now = System.currentTimeMillis()
                val hourlyAttrs = engine.getCurrentHourAttributions(now, topK)
                if (hourlyAttrs.size >= topK) return@withLock hourlyAttrs
                val liveFeatures = buildLiveFeaturesLocked(now, "com.instagram.android")
                val mlpAttrs = insightAnalyzer.computeFeatureAttribution(network, liveFeatures, topK = 1)
                (hourlyAttrs + mlpAttrs)
                    .distinctBy { it.featureName }
                    .take(topK)
            }
        }

    suspend fun evaluateEarnedBreak(
        currentUrgeRisk: Float,
        nowMs: Long = System.currentTimeMillis()
    ): EarnedBreakDecision = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            ensureMlpLoadedLocked()
            val gapMinutes = computeGapSinceLastUrgeMinutes(nowMs)
            val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, nowMs)
            val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
            val burst60m = neuralDao.getEventsInWindow(nowMs - 60L * 60_000L, nowMs)
                .count { it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name }
            val weekEvents = neuralDao.getEventsAfter(nowMs - 7L * 24L * 3600_000L)
            val rollingRate = if (weekEvents.isEmpty()) 0.5f else {
                weekEvents.count {
                    it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
                }.toFloat() / weekEvents.size.toFloat()
            }
            val lastBreakMs = advisorPrefs.getLong("last_earned_break_ms", 0L)
            val cooldownActive = lastBreakMs > 0L && (nowMs - lastBreakMs) < EarnedBreakModel.EARNED_BREAK_COOLDOWN_MS

            val decision = earnedBreakModel.evaluate(
                focusMinutes = gapMinutes,
                burst60m = burst60m,
                appSwitchCount5m = liveCtx.appSwitchesLast5m,
                contextState = liveCtx.contextState,
                isCharging = liveCtx.isCharging,
                hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                cooldownActive = cooldownActive,
                currentUrgeRisk = currentUrgeRisk,
                rolling7dUrgeRate = rollingRate
            )
            if (decision.allowed) {
                // Intentionally DO NOT record an urge event or mutate PatternHourlyEngine!
                val count = advisorPrefs.getInt("earned_breaks_count", 0) + 1
                advisorPrefs.edit()
                    .putLong("last_earned_break_ms", nowMs)
                    .putInt("earned_breaks_count", count)
                    .apply()
                ensureVoiceBanditLoaded()
                val intensity = preferences.getVoiceIntensitySnapshot()
                val voiceMsg = voiceComposer.compose(
                    VoiceContext(
                        mode = VoiceMode.EARNED_BREAK,
                        contextState = liveCtx.contextState,
                        appName = "Reels & Shorts",
                        riskPercent = (currentUrgeRisk * 100f).toInt().coerceIn(0, 99),
                        focusMinutes = decision.focusMinutes,
                        hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                        intensity = intensity
                    )
                )
                return@withLock decision.copy(
                    title = voiceMsg.headline,
                    message = voiceMsg.body,
                    badgeText = voiceMsg.badgeTag
                )
            }
            decision
        }
    }

    suspend fun checkUpcomingSpikeAlert(
        nowMs: Long = System.currentTimeMillis()
    ): UpcomingSpikeAlert? = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            val curvePoints = engine.get24HourPoints(nowMs)
            val events = neuralDao.getAllEventsSnapshot()
            val lastSlot = advisorPrefs.getString("last_prespike_slot", null)
            val alert = PreSpikePredictor.evaluateUpcomingSpike(
                curvePoints = curvePoints,
                events = events,
                nowMs = nowMs,
                lastAlertSlotKey = lastSlot
            )
            if (alert != null) {
                advisorPrefs.edit().putString("last_prespike_slot", alert.dateKey).apply()
                ensureVoiceBanditLoaded()
                val intensity = preferences.getVoiceIntensitySnapshot()
                val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, computeGapSinceLastUrgeMinutes(nowMs), nowMs)
                val voiceMsg = voiceComposer.compose(
                    VoiceContext(
                        mode = VoiceMode.PRE_SPIKE,
                        contextState = liveCtx.contextState,
                        appName = "Reels & Shorts",
                        riskPercent = alert.predictedPercent,
                        dayLabel = alert.dayTypeLabel,
                        minutesUntilSpike = alert.minutesUntil,
                        intensity = intensity
                    )
                )
                return@withLock alert.copy(
                    title = voiceMsg.headline,
                    message = voiceMsg.body
                )
            }
            alert
        }
    }

    private fun ensureVoiceBanditLoaded() {
        if (voiceBanditLoaded) return
        synchronized(this) {
            if (voiceBanditLoaded) return
            voiceBandit.deserialize(advisorPrefs.getString("friend_voice_bandit_json", null))
            voiceBanditLoaded = true
        }
    }

    suspend fun composeVoiceMessage(
        mode: VoiceMode,
        appName: String = "Reels & Shorts",
        riskPercent: Int = 0,
        topDriver: String = "learned pattern",
        focusMinutes: Int = 0,
        rewardMinutes: Int = 0,
        sweetSpotHit: Boolean = false
    ): VoiceMessage = withContext(Dispatchers.IO) {
        ensureVoiceBanditLoaded()
        val now = System.currentTimeMillis()
        val gapMinutes = computeGapSinceLastUrgeMinutes(now)
        val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, now)
        val userState = accessDao.getUserStateSnapshot()
        val todayKey = AccessRepository.dateKeyForEpoch(now)
        val todayRec = accessDao.getDailyRecord(todayKey)
        val blocksToday = (todayRec?.shortFormBlocked ?: 0) + (todayRec?.feedsBlocked ?: 0)
        val intensity = preferences.getVoiceIntensitySnapshot()
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        voiceComposer.compose(
            VoiceContext(
                mode = mode,
                contextState = liveCtx.contextState,
                appName = appName,
                riskPercent = riskPercent,
                topDriver = topDriver,
                focusMinutes = if (focusMinutes > 0) focusMinutes else gapMinutes.toInt().coerceAtLeast(0),
                vaultBalanceMinutes = userState?.vaultBalanceMinutes ?: 0,
                streakDays = userState?.currentStreak ?: 0,
                blocksToday = blocksToday,
                hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                sweetSpotHit = sweetSpotHit,
                rewardMinutes = rewardMinutes,
                intensity = intensity
            )
        )
    }

    suspend fun recordVoiceFeedback(mode: VoiceMode, tone: VoiceTone, resisted: Boolean) =
        withContext(Dispatchers.IO) {
            ensureVoiceBanditLoaded()
            voiceComposer.recordOutcome(mode, tone, resisted)
            advisorPrefs.edit().putString("friend_voice_bandit_json", voiceBandit.serialize()).apply()
        }

    suspend fun getVoiceBanditSummary(): String = withContext(Dispatchers.IO) {
        ensureVoiceBanditLoaded()
        voiceComposer.summaryLine()
    }

    suspend fun setVoiceIntensity(intensity: VoiceIntensity) = withContext(Dispatchers.IO) {
        preferences.setVoiceIntensity(intensity)
    }

    fun runVoiceHarnessReport(): FriendVoiceHarness.HarnessReport {
        return FriendVoiceHarness.runFullSuite()
    }

    suspend fun generateInsights(): List<String> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            val now = System.currentTimeMillis()
            val events = neuralDao.getAllEventsSnapshot()
            val curvePoints = engine.get24HourPoints(now)
            val earnedCount = advisorPrefs.getInt("earned_breaks_count", 0)
            val dayInsights = PreSpikePredictor.buildDayAwareInsights(
                events = events,
                curvePoints = curvePoints,
                earnedBreaksCount = earnedCount,
                nowMs = now
            )
            val baseInsights = engine.generatePatternInsights(events, now)
            (dayInsights + baseInsights).distinct().take(7)
        }
    }

    suspend fun setAutoGuardPaused(paused: Boolean) = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            val snap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot()
            val isReady = snap.maturityStage == NeuralMaturityStage.READY.name
            neuralDao.upsertModelSnapshot(
                snap.copy(
                    autoGuardPausedByUser = paused,
                    neuralAutoGuardEnabled = isReady && !paused
                )
            )
        }
    }

    suspend fun resetLearnedModel() = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            neuralDao.deleteAllEvents()
            engine.reset()
            runCatching { File(appContext.filesDir, LIVE_MLP_WEIGHTS_FILE).delete() }
            ensureMlpLoadedLocked(forceResetToPretrained = true)
            latestMlpMetrics = TrainingResult(0f, 0f, 0, optimalThreshold = mlpThreshold)
            stateLoaded = true
            neuralDao.upsertModelSnapshot(
                NeuralModelSnapshot(
                    id = 1,
                    architecture = ARCHITECTURE_ID,
                    weightsJson = engine.serializeState(),
                    maturityStage = NeuralMaturityStage.OBSERVING.name,
                    bootstrapCompleted = false,
                    autoGuardPausedByUser = false,
                    neuralAutoGuardEnabled = false,
                    sensitivityThreshold = mlpThreshold
                )
            )
        }
        bootstrapFromHistoryIfNeeded()
    }

    suspend fun deleteEvent(eventId: String) = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            neuralDao.deleteEvent(eventId)
            rebuildChronologicallyLocked(now = System.currentTimeMillis())
        }
    }

    private suspend fun rebuildChronologicallyLocked(now: Long) {
        val events = neuralDao.getAllEventsSnapshot()
        val monitored = getMonitoredPackagesLocked()
        val replayResults = engine.rebuildFromChronologicalEvents(
            events = events,
            nowMs = now,
            monitoredPackages = monitored
        )

        // Backfill patternStatus / isOutOfPattern tags cleanly on migrated events
        val updatedEvents = events.mapNotNull { ev ->
            val res = replayResults[ev.id] ?: return@mapNotNull null
            val desiredStatus = when {
                res.deduplicatedWithRecent -> "DEDUP_MERGED"
                else -> res.statusAtIngest.name
            }
            if (ev.patternStatus != desiredStatus || ev.isOutOfPattern != res.isOutOfPattern) {
                ev.copy(patternStatus = desiredStatus, isOutOfPattern = res.isOutOfPattern)
            } else {
                null
            }
        }
        if (updatedEvents.isNotEmpty()) {
            neuralDao.upsertEvents(updatedEvents)
        }

        fineTuneMlpFromStoredEventsLocked(epochs = 12)
        persistEngineSnapshotLocked(now = now, isFullRebuild = true)
    }

    private suspend fun buildLiveFeaturesLocked(
        nowMs: Long,
        targetPackage: String
    ): FloatArray {
        val gapMinutes = computeGapSinceLastUrgeMinutes(nowMs)
        val liveCtx = DeviceContextClassifier.captureLiveContext(appContext, gapMinutes, nowMs)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val burst60m = neuralDao.getEventsInWindow(nowMs - 60L * 60_000L, nowMs).size
        val weekEvents = neuralDao.getEventsAfter(nowMs - 7L * 24L * 3600_000L)
        val rollingRate = if (weekEvents.isEmpty()) {
            0.5f
        } else {
            val pos = weekEvents.count {
                it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
            }
            (pos.toFloat() / weekEvents.size.toFloat()).coerceIn(0f, 1f)
        }
        return encoder.encodeRaw(
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
            gapMinutes = gapMinutes,
            burst60m = burst60m,
            sessionDurationSeconds = 0,
            rolling7dUrgeRate = rollingRate,
            contextState = liveCtx.contextState,
            isCharging = liveCtx.isCharging,
            appSwitchCount5m = liveCtx.appSwitchesLast5m,
            strictModeActive = false,
            urgeIntensity = 3,
            targetPackage = targetPackage
        )
    }

    private suspend fun fineTuneMlpFromStoredEventsLocked(epochs: Int) {
        ensureMlpLoadedLocked()
        val events = neuralDao.getLatestEvents(240).asReversed()
        if (events.size < MIN_MLP_FINETUNE_EVENTS) {
            if (events.size >= 4) {
                latestMlpMetrics = network.evaluate(encodeEventsForMlp(events), threshold = mlpThreshold)
            } else {
                latestMlpMetrics = TrainingResult(0f, 0f, 0, optimalThreshold = mlpThreshold)
            }
            return
        }
        val samples = encodeEventsForMlp(events)
        val posCount = samples.count { it.label >= 0.5f }
        val negCount = samples.size - posCount
        if (posCount < MIN_MLP_CLASS_COUNT || negCount < MIN_MLP_CLASS_COUNT) {
            latestMlpMetrics = network.evaluate(samples, threshold = mlpThreshold)
            return
        }

        // Snapshot weights before gentle online update so bad/noisy updates roll back safely
        val backupWeights = network.serializeWeights()
        val backupThreshold = mlpThreshold
        val result = network.trainWeighted(
            dataset = samples,
            epochs = epochs.coerceIn(2, 6),
            learningRate = 0.0008f,
            l2Lambda = 0.0005f,
            validationSplit = 0.2f,
            optimizeThreshold = true
        )
        if (result.epochsRun > 0 && result.valAccuracy >= 0.70f && result.f05Score >= 0.65f) {
            mlpThreshold = result.optimalThreshold.coerceIn(0.50f, 0.85f)
            latestMlpMetrics = result
            persistLiveMlpWeightsLocked()
        } else {
            network.deserializeWeights(backupWeights)
            mlpThreshold = backupThreshold
            latestMlpMetrics = network.evaluate(samples, threshold = mlpThreshold)
        }
    }

    private fun encodeEventsForMlp(events: List<UrgeTelemetryEvent>): List<WeightedSample> {
        val sevenDaysMs = 7L * 24L * 3600_000L
        val window = ArrayDeque<Pair<Long, Boolean>>()
        var posInWindow = 0
        val out = ArrayList<WeightedSample>(events.size)
        for (ev in events) {
            while (window.isNotEmpty() && (ev.timestampMs - window.first().first) > sevenDaysMs) {
                if (window.removeFirst().second) posInWindow--
            }
            val isPos = ev.outcome == NeuralOutcome.SCROLLED.name || ev.outcome == NeuralOutcome.BLOCKED.name
            val rollingRate = if (window.isEmpty()) 0.5f else (posInWindow.toFloat() / window.size.toFloat())
            window.addLast(ev.timestampMs to isPos)
            if (isPos) posInWindow++
            val isManual = ev.source == NeuralEventSource.MANUAL_JOURNAL.name
            val weight = if (isManual) 1.25f else 1.0f
            val label = if (isPos) 1f else 0f
            // Strip post-session / hardcoded label-leak fields (urgeIntensity, duration, strictMode)
            // on automatic events so online fine-tuning stays sharp at live pre-session interception.
            val trainingEvent = if (isManual) {
                ev.copy(sessionDurationSeconds = 0, strictModeActive = false)
            } else {
                ev.copy(
                    sessionDurationSeconds = 0,
                    urgeIntensity = 3,
                    trigger = NeuralTrigger.AUTO_SIGNAL.name,
                    strictModeActive = false
                )
            }
            out.add(
                WeightedSample(
                    features = encoder.encode(trainingEvent, rolling7dUrgeRate = rollingRate),
                    label = label,
                    weight = weight
                )
            )
        }
        return out
    }

    private suspend fun persistEngineSnapshotLocked(
        now: Long,
        isFullRebuild: Boolean = false
    ) {
        val events = neuralDao.getAllEventsSnapshot()
        val positiveCount = events.count {
            it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
        }
        val negativeCount = events.size - positiveCount
        val currentSnap = neuralDao.getModelSnapshot() ?: NeuralModelSnapshot(
            id = 1,
            architecture = ARCHITECTURE_ID,
            sensitivityThreshold = DEFAULT_ALERT_THRESHOLD
        )

        val activeDays = engine.getActiveDaysCount()
        val activePatternHours = engine.getActivePatternHoursCount()
        val newStage = when {
            events.isEmpty() && activeDays == 0 -> NeuralMaturityStage.OBSERVING
            engine.isCalibrating() -> NeuralMaturityStage.CALIBRATING
            activePatternHours > 0 || events.size >= MIN_SAMPLES_FOR_READY -> NeuralMaturityStage.READY
            else -> NeuralMaturityStage.CALIBRATING
        }

        val autoGuardActive = newStage == NeuralMaturityStage.READY && !currentSnap.autoGuardPausedByUser
        val hasMlpMetrics = latestMlpMetrics.epochsRun > 0
        val resolvedValAcc = if (hasMlpMetrics) {
            latestMlpMetrics.valAccuracy
        } else if (activePatternHours > 0) {
            1f
        } else {
            (activeDays / 2f).coerceIn(0f, 1f)
        }
        val safeThreshold = (if (hasMlpMetrics) mlpThreshold else currentSnap.sensitivityThreshold).coerceIn(0.50f, 0.85f)

        neuralDao.upsertModelSnapshot(
            currentSnap.copy(
                id = 1,
                architecture = ARCHITECTURE_ID,
                weightsJson = engine.serializeState(),
                totalSamples = events.size,
                positiveCount = positiveCount,
                negativeCount = negativeCount,
                totalEpochs = activeDays,
                latestLoss = if (hasMlpMetrics) latestMlpMetrics.loss else 0f,
                valAccuracy = resolvedValAcc,
                validationPrecision = if (hasMlpMetrics) latestMlpMetrics.precision else currentSnap.validationPrecision,
                validationRecall = if (hasMlpMetrics) latestMlpMetrics.recall else currentSnap.validationRecall,
                validationF05 = if (hasMlpMetrics) latestMlpMetrics.f05Score else currentSnap.validationF05,
                maturityStage = newStage.name,
                neuralAutoGuardEnabled = autoGuardActive,
                sensitivityThreshold = safeThreshold,
                pendingNewSamples = 0,
                lastTrainedMs = now,
                lastFullCalibrationMs = if (isFullRebuild) now else currentSnap.lastFullCalibrationMs
            )
        )
    }

    private suspend fun getMonitoredPackagesLocked(): Set<String> {
        val rules = accessDao.getAppRulesSnapshot()
        return rules.map { it.packageName }.toSet().ifEmpty { DEFAULT_MONITORED_PACKAGES }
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

    suspend fun syncNeuralTrainingDataToCloud(forceAll: Boolean = false): Result<Int> = withContext(Dispatchers.IO) {
        cloudUploadMutex.withLock {
            val uid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
            if (uid.isNullOrBlank()) {
                return@withLock Result.success(0)
            }
            val now = System.currentTimeMillis()
            val lastSyncMs = runCatching { preferences.getLastNeuralCloudSyncMs() }.getOrDefault(0L)
            val events = if (forceAll || lastSyncMs <= 0L) {
                neuralDao.getAllEventsSnapshot()
            } else {
                neuralDao.getEventsAfter((lastSyncMs - 60_000L).coerceAtLeast(0L))
            }
            val snapshot = neuralDao.getModelSnapshot()
            if (events.isEmpty() && snapshot == null) {
                return@withLock Result.success(0)
            }
            val mlpJson = readCurrentMlpWeightsJson()
            val repo = runCatching { CloudSyncRepository(appContext) }.getOrNull()
                ?: return@withLock Result.success(0)
            val res = repo.pushNeuralTrainingData(
                events = events,
                modelSnapshot = snapshot,
                mlpWeightsJson = mlpJson
            )
            if (res.isSuccess) {
                runCatching { preferences.setLastNeuralCloudSyncMs(now) }
            }
            res
        }
    }

    private fun scheduleNeuralCloudUpload(immediate: Boolean) {
        val uid = runCatching { Firebase.auth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank()) return
        cloudSyncScope.launch {
            val now = System.currentTimeMillis()
            val lastSync = runCatching { preferences.getLastNeuralCloudSyncMs() }.getOrDefault(0L)
            if (!immediate && (now - lastSync) < AUTO_CLOUD_SYNC_INTERVAL_MS) return@launch
            syncNeuralTrainingDataToCloud(forceAll = lastSync <= 0L)
        }
    }

    private fun readCurrentMlpWeightsJson(): String {
        val liveFile = File(appContext.filesDir, LIVE_MLP_WEIGHTS_FILE)
        if (liveFile.exists()) {
            val raw = runCatching { liveFile.readText() }.getOrNull()
            if (!raw.isNullOrBlank()) return raw
        }
        return runCatching {
            appContext.assets.open(UrgeNeuralNetwork.PRETRAINED_ASSET_PATH).bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    companion object {
        const val ARCHITECTURE_ID = PatternHourlyEngine.ARCHITECTURE_ID
        const val MIN_SAMPLES_FOR_READY = 6
        private const val MIN_MLP_FINETUNE_EVENTS = 16
        private const val MIN_MLP_CLASS_COUNT = 5
        private const val LIVE_MLP_WEIGHTS_FILE = "urge_neural_live.json"
        private const val DEFAULT_ALERT_THRESHOLD = 0.60f
        private const val MAX_STORED_EVENTS = 1000
        private const val MAX_BOOTSTRAP_EVENTS = 120
        private const val CLEAN_SAMPLE_INTERVAL_MS = 60L * 60_000L
        private const val AUTO_CLOUD_SYNC_INTERVAL_MS = 2L * 60_000L
        private const val MAX_THRESHOLD_OFFSET = 0.08f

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
    }
}
