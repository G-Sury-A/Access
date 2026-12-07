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
import com.example.neural.CurrentHourSnapshot
import com.example.neural.DeviceContextClassifier
import com.example.neural.EmergingSurgeItem
import com.example.neural.FeatureAttribution
import com.example.neural.HourLiveStatus
import com.example.neural.HourlyCurvePoint
import com.example.neural.LiveDeviceContext
import com.example.neural.PatternHourlyEngine
import com.example.service.UsageStatsTracker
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
    private val appContext = context.applicationContext
    private val neuralDao = database.neuralDao()
    private val accessDao = database.accessDao()
    private val engine = PatternHourlyEngine()
    private val engineMutex = Mutex()

    @Volatile
    private var stateLoaded = false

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
        val now = System.currentTimeMillis()
        val snapshot = neuralDao.getModelSnapshot()
        val loadedV2 = snapshot != null &&
            snapshot.architecture == ARCHITECTURE_ID &&
            snapshot.weightsJson.isNotBlank() &&
            engine.deserializeState(snapshot.weightsJson)

        if (loadedV2) {
            val beforeJson = snapshot!!.weightsJson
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
            persistEngineSnapshotLocked(now = now)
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
            persistEngineSnapshotLocked(now = now)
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
            persistEngineSnapshotLocked(now = now)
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
            persistEngineSnapshotLocked(now = now)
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
            persistEngineSnapshotLocked(now = now)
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
                engine.predictCurrentRisk(System.currentTimeMillis())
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
                engine.getCurrentHourAttributions(System.currentTimeMillis(), topK)
            }
        }

    suspend fun generateInsights(): List<String> = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            ensureLoadedLocked()
            val events = neuralDao.getAllEventsSnapshot()
            engine.generatePatternInsights(events, System.currentTimeMillis())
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
                    sensitivityThreshold = DEFAULT_ALERT_THRESHOLD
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

        persistEngineSnapshotLocked(now = now, isFullRebuild = true)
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
        val safeThreshold = currentSnap.sensitivityThreshold.coerceIn(0.50f, 0.85f)

        neuralDao.upsertModelSnapshot(
            currentSnap.copy(
                id = 1,
                architecture = ARCHITECTURE_ID,
                weightsJson = engine.serializeState(),
                totalSamples = events.size,
                positiveCount = positiveCount,
                negativeCount = negativeCount,
                totalEpochs = activeDays,
                latestLoss = 0f,
                valAccuracy = if (activePatternHours > 0) 1f else (activeDays / 2f).coerceIn(0f, 1f),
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

    companion object {
        const val ARCHITECTURE_ID = PatternHourlyEngine.ARCHITECTURE_ID
        const val MIN_SAMPLES_FOR_READY = 6
        private const val DEFAULT_ALERT_THRESHOLD = 0.60f
        private const val MAX_STORED_EVENTS = 1000
        private const val MAX_BOOTSTRAP_EVENTS = 120
        private const val CLEAN_SAMPLE_INTERVAL_MS = 60L * 60_000L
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
