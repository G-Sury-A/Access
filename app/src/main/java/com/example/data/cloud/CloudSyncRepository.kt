package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralModelSnapshot
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.data.local.ScrollScheduleEntity
import com.example.data.local.TimeVaultEntryEntity
import com.example.data.local.UrgeTelemetryEvent
import com.example.data.local.UserWellbeingStateEntity
import com.example.data.local.VaultEntryType
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.WriteBatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

data class CloudPullBundle(
    val profile: UserWellbeingProfile?,
    val appRules: List<CloudAppRule>,
    val schedules: List<CloudScrollSchedule>,
    val dailyRecords: List<CloudDailyRecord>,
    val vaultEntries: List<CloudVaultEntry>,
    val neuralEvents: List<CloudNeuralTelemetryEvent> = emptyList(),
    val neuralModel: CloudNeuralModelState? = null
)

class CloudSyncRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private val allowedVaultEntryTypes: Set<String> = VaultEntryType.entries.mapTo(mutableSetOf()) { it.name }
    private val allowedTriggers: Set<String> = NeuralTrigger.entries.mapTo(mutableSetOf()) { it.name }
    private val allowedOutcomes: Set<String> = NeuralOutcome.entries.mapTo(mutableSetOf()) { it.name }
    private val allowedSources: Set<String> = NeuralEventSource.entries.mapTo(mutableSetOf()) { it.name }
    private val allowedContexts: Set<String> = NeuralContextState.entries.mapTo(mutableSetOf()) { it.name }
    private val allowedStages: Set<String> = NeuralMaturityStage.entries.mapTo(mutableSetOf()) { it.name }

    fun currentUserIdOrNull(): String? = auth.currentUser?.uid?.takeIf { it.isNotBlank() }

    private fun requireUserId(): String {
        return currentUserIdOrNull()
            ?: throw IllegalStateException("Google Sign-In is required for optional cloud sync.")
    }

    suspend fun pushSnapshot(
        state: UserWellbeingStateEntity,
        rules: List<MonitoredAppRuleEntity>,
        schedules: List<ScrollScheduleEntity>,
        dailyRecords: List<DailyWellbeingEntity>,
        vaultEntries: List<TimeVaultEntryEntity>,
        neuralEvents: List<UrgeTelemetryEvent> = emptyList(),
        neuralModelSnapshot: NeuralModelSnapshot? = null,
        mlpWeightsJson: String = ""
    ): Result<Unit> {
        var currentPath = "users/${currentUserIdOrNull() ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val userRef = db.collection("users").document(uid)
            currentPath = userRef.path

            val badges = state.unlockedBadgesCsv
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(20)

            // Fetch existing remote snapshots in parallel
            val (existingProfile, existingRuleIds, existingScheduleStatuses, existingDailyIds, existingVaultIds) =
                coroutineScope {
                    val profileDeferred = async { userRef.get().await() }
                    val rulesDeferred = async {
                        userRef.collection("appRules").get().await().documents.mapTo(mutableSetOf()) { it.id }
                    }
                    val schedulesDeferred = async {
                        userRef.collection("schedules").get().await().documents.associate {
                            it.id to (it.getString("status") ?: "UPCOMING")
                        }
                    }
                    val dailyDeferred = async {
                        userRef.collection("dailyRecords").get().await().documents.mapTo(mutableSetOf()) { it.id }
                    }
                    val vaultDeferred = async {
                        userRef.collection("vaultEntries").get().await().documents.mapTo(mutableSetOf()) { it.id }
                    }
                    Tuple5(
                        profileDeferred.await(),
                        rulesDeferred.await(),
                        schedulesDeferred.await(),
                        dailyDeferred.await(),
                        vaultDeferred.await()
                    )
                }

            val existingNeuralIds = if (neuralEvents.isNotEmpty()) {
                userRef.collection("neuralEvents").get().await().documents.mapTo(mutableSetOf()) { it.id }
            } else {
                emptySet()
            }
            val existingNeuralModel = if (neuralModelSnapshot != null) {
                userRef.collection("neuralModels").document(ACTIVE_NEURAL_MODEL_DOC_ID).get().await()
            } else {
                null
            }

            var batch: WriteBatch = db.batch()
            var opsInBatch = 0
            suspend fun flushIfNeeded(force: Boolean = false) {
                if (opsInBatch > 0 && (force || opsInBatch >= 400)) {
                    batch.commit().await()
                    batch = db.batch()
                    opsInBatch = 0
                }
            }

            if (existingProfile.exists()) {
                batch.update(
                    userRef,
                    mapOf(
                        "dailyLimitMinutes" to state.dailyLimitMinutes.coerceIn(0, 480),
                        "vaultBalanceMinutes" to state.vaultBalanceMinutes.coerceIn(0, 100000),
                        "currentStreak" to state.currentStreak.coerceIn(0, 10000),
                        "longestStreak" to state.longestStreak.coerceIn(0, 10000),
                        "streakFreezes" to state.streakFreezes.coerceIn(0, 50),
                        "focusPoints" to state.focusPoints.coerceIn(0, 1000000),
                        "strictModeEnabled" to state.strictModeEnabled,
                        "unlockedBadges" to badges,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    userRef,
                    mapOf(
                        "userId" to uid,
                        "dailyLimitMinutes" to state.dailyLimitMinutes.coerceIn(0, 480),
                        "vaultBalanceMinutes" to state.vaultBalanceMinutes.coerceIn(0, 100000),
                        "currentStreak" to state.currentStreak.coerceIn(0, 10000),
                        "longestStreak" to state.longestStreak.coerceIn(0, 10000),
                        "streakFreezes" to state.streakFreezes.coerceIn(0, 50),
                        "focusPoints" to state.focusPoints.coerceIn(0, 1000000),
                        "strictModeEnabled" to state.strictModeEnabled,
                        "unlockedBadges" to badges,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            opsInBatch++

            for (rule in rules) {
                val docId = sanitizeDocId(rule.packageName)
                val safePkg = rule.packageName.ifBlank { "app.rule" }.take(120)
                val safeDisplayName = rule.displayName.ifBlank { safePkg }.take(60)
                val safeCategory = if (rule.category == "SHORT_FORM" || rule.category == "FEEDS") rule.category else "SHORT_FORM"
                val ruleRef = userRef.collection("appRules").document(docId)
                currentPath = ruleRef.path
                if (docId in existingRuleIds) {
                    batch.update(
                        ruleRef,
                        mapOf(
                            "displayName" to safeDisplayName,
                            "category" to safeCategory,
                            "shieldEnabled" to rule.shieldEnabled,
                            "strictLockdown" to rule.strictLockdown,
                            "dailyCapMinutes" to rule.dailyCapMinutes.coerceIn(0, 480),
                            "blockedCount" to rule.blockedCount.coerceIn(0, 1000000),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    batch.set(
                        ruleRef,
                        mapOf(
                            "userId" to uid,
                            "packageName" to safePkg,
                            "displayName" to safeDisplayName,
                            "category" to safeCategory,
                            "shieldEnabled" to rule.shieldEnabled,
                            "strictLockdown" to rule.strictLockdown,
                            "dailyCapMinutes" to rule.dailyCapMinutes.coerceIn(0, 480),
                            "blockedCount" to rule.blockedCount.coerceIn(0, 1000000),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                opsInBatch++
                flushIfNeeded()
            }

            val allowedScheduleStatuses = setOf("UPCOMING", "ACTIVE", "COMPLETED", "ENDED_EARLY")
            for (schedule in schedules.sortedByDescending { it.startEpochMs }.take(25)) {
                val docId = sanitizeDocId(schedule.id)
                val safeStatus = if (schedule.status in allowedScheduleStatuses) schedule.status else "UPCOMING"
                val safeSource = if (schedule.source == "DAILY_ALLOWANCE" || schedule.source == "TIME_VAULT") schedule.source else "DAILY_ALLOWANCE"
                val safeCategory = if (schedule.category == "SHORT_FORM" || schedule.category == "FEEDS") schedule.category else "SHORT_FORM"
                val safePkg = schedule.targetPackage.ifBlank { "app.window" }.take(120)
                val safeName = schedule.targetName.ifBlank { "Scroll Window" }.take(60)
                val schedRef = userRef.collection("schedules").document(docId)
                currentPath = schedRef.path
                val existingStatus = existingScheduleStatuses[docId]
                if (existingStatus != null) {
                    if (existingStatus != "COMPLETED" && existingStatus != "ENDED_EARLY") {
                        batch.update(
                            schedRef,
                            mapOf(
                                "status" to safeStatus,
                                "bankedMinutes" to schedule.bankedMinutes.coerceIn(0, 480),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        opsInBatch++
                    }
                } else {
                    batch.set(
                        schedRef,
                        mapOf(
                            "userId" to uid,
                            "targetPackage" to safePkg,
                            "targetName" to safeName,
                            "category" to safeCategory,
                            "startEpochMs" to schedule.startEpochMs.coerceAtLeast(0L),
                            "durationMinutes" to schedule.durationMinutes.coerceIn(1, 480),
                            "source" to safeSource,
                            "status" to safeStatus,
                            "bankedMinutes" to schedule.bankedMinutes.coerceIn(0, 480),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    opsInBatch++
                }
                flushIfNeeded()
            }

            val dateKeyRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
            for (record in dailyRecords.filter { dateKeyRegex.matches(it.dateKey) }.sortedByDescending { it.dateKey }.take(14)) {
                val dayRef = userRef.collection("dailyRecords").document(record.dateKey)
                currentPath = dayRef.path
                if (record.dateKey in existingDailyIds) {
                    batch.update(
                        dayRef,
                        mapOf(
                            "dailyLimitMinutes" to record.dailyLimitMinutes.coerceIn(0, 480),
                            "scrolledMinutes" to record.scrolledMinutes.coerceIn(0, 1440),
                            "reclaimedMinutes" to record.reclaimedMinutes.coerceIn(0, 1440),
                            "shortFormBlocked" to record.shortFormBlocked.coerceIn(0, 100000),
                            "feedsBlocked" to record.feedsBlocked.coerceIn(0, 100000),
                            "urgeSpikes" to record.urgeSpikes.coerceIn(0, 100000),
                            "recoveryScore" to record.recoveryScore.coerceIn(0, 100),
                            "settled" to record.settled,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    batch.set(
                        dayRef,
                        mapOf(
                            "userId" to uid,
                            "dateKey" to record.dateKey,
                            "dailyLimitMinutes" to record.dailyLimitMinutes.coerceIn(0, 480),
                            "scrolledMinutes" to record.scrolledMinutes.coerceIn(0, 1440),
                            "reclaimedMinutes" to record.reclaimedMinutes.coerceIn(0, 1440),
                            "shortFormBlocked" to record.shortFormBlocked.coerceIn(0, 100000),
                            "feedsBlocked" to record.feedsBlocked.coerceIn(0, 100000),
                            "urgeSpikes" to record.urgeSpikes.coerceIn(0, 100000),
                            "recoveryScore" to record.recoveryScore.coerceIn(0, 100),
                            "settled" to record.settled,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                opsInBatch++
                flushIfNeeded()
            }

            for (entry in vaultEntries.sortedByDescending { it.eventEpochMs }.take(30)) {
                val docId = sanitizeDocId(entry.id)
                if (docId in existingVaultIds) continue
                val safeEntryType = if (entry.entryType in allowedVaultEntryTypes) {
                    entry.entryType
                } else {
                    VaultEntryType.DEPOSIT_DAILY_SAVINGS.name
                }
                val entryRef = userRef.collection("vaultEntries").document(docId)
                currentPath = entryRef.path
                batch.set(
                    entryRef,
                    mapOf(
                        "userId" to uid,
                        "entryType" to safeEntryType,
                        "deltaMinutes" to entry.deltaMinutes.coerceIn(-10000, 10000),
                        "note" to entry.note.ifBlank { "Vault update" }.take(200),
                        "eventEpochMs" to entry.eventEpochMs.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                opsInBatch++
                flushIfNeeded()
            }

            for (ev in neuralEvents.sortedBy { it.timestampMs }.takeLast(1500)) {
                val docId = sanitizeDocId(ev.id)
                if (docId in existingNeuralIds) continue
                val evRef = userRef.collection("neuralEvents").document(docId)
                currentPath = evRef.path
                batch.set(evRef, buildNeuralEventPayload(uid, ev))
                opsInBatch++
                flushIfNeeded()
            }

            if (neuralModelSnapshot != null) {
                val modelRef = userRef.collection("neuralModels").document(ACTIVE_NEURAL_MODEL_DOC_ID)
                currentPath = modelRef.path
                if (existingNeuralModel?.exists() == true) {
                    batch.update(modelRef, buildNeuralModelUpdatePayload(neuralModelSnapshot, mlpWeightsJson))
                } else {
                    batch.set(modelRef, buildNeuralModelCreatePayload(uid, neuralModelSnapshot, mlpWeightsJson))
                }
                opsInBatch++
                flushIfNeeded()
            }

            flushIfNeeded(force = true)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun pushNeuralTrainingData(
        events: List<UrgeTelemetryEvent>,
        modelSnapshot: NeuralModelSnapshot?,
        mlpWeightsJson: String
    ): Result<Int> {
        var currentPath = "users/${currentUserIdOrNull() ?: "unauthenticated"}/neuralEvents"
        return try {
            val uid = requireUserId()
            val userRef = db.collection("users").document(uid)
            val existingIds = if (events.isNotEmpty()) {
                userRef.collection("neuralEvents").get().await().documents.mapTo(mutableSetOf()) { it.id }
            } else {
                emptySet()
            }
            val existingModel = if (modelSnapshot != null) {
                userRef.collection("neuralModels").document(ACTIVE_NEURAL_MODEL_DOC_ID).get().await()
            } else {
                null
            }

            var batch: WriteBatch = db.batch()
            var opsInBatch = 0
            var uploadedCount = 0
            suspend fun flushIfNeeded(force: Boolean = false) {
                if (opsInBatch > 0 && (force || opsInBatch >= 400)) {
                    batch.commit().await()
                    batch = db.batch()
                    opsInBatch = 0
                }
            }

            for (ev in events.sortedBy { it.timestampMs }.takeLast(1500)) {
                val docId = sanitizeDocId(ev.id)
                if (docId in existingIds) continue
                val evRef = userRef.collection("neuralEvents").document(docId)
                currentPath = evRef.path
                batch.set(evRef, buildNeuralEventPayload(uid, ev))
                opsInBatch++
                uploadedCount++
                flushIfNeeded()
            }

            if (modelSnapshot != null) {
                val modelRef = userRef.collection("neuralModels").document(ACTIVE_NEURAL_MODEL_DOC_ID)
                currentPath = modelRef.path
                if (existingModel?.exists() == true) {
                    batch.update(modelRef, buildNeuralModelUpdatePayload(modelSnapshot, mlpWeightsJson))
                } else {
                    batch.set(modelRef, buildNeuralModelCreatePayload(uid, modelSnapshot, mlpWeightsJson))
                }
                opsInBatch++
            }

            flushIfNeeded(force = true)
            Result.success(uploadedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun pullSnapshot(): Result<CloudPullBundle> {
        var currentPath = "users/${currentUserIdOrNull() ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val userRef = db.collection("users").document(uid)
            currentPath = userRef.path
            val (baseBundle, neuralEvents, neuralModel) = coroutineScope {
                val profileDeferred = async {
                    val profileSnap = userRef.get().await()
                    if (profileSnap.exists()) {
                        profileSnap.toObject(
                            UserWellbeingProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                val rulesDeferred = async {
                    userRef.collection("appRules").get().await()
                        .toObjects(CloudAppRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                val schedulesDeferred = async {
                    userRef.collection("schedules").get().await()
                        .toObjects(CloudScrollSchedule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                val dailyDeferred = async {
                    userRef.collection("dailyRecords").get().await()
                        .toObjects(CloudDailyRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                val vaultDeferred = async {
                    userRef.collection("vaultEntries").get().await()
                        .toObjects(CloudVaultEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                val neuralEventsDeferred = async {
                    userRef.collection("neuralEvents").get().await()
                        .toObjects(CloudNeuralTelemetryEvent::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                val neuralModelDeferred = async {
                    val snap = userRef.collection("neuralModels").document(ACTIVE_NEURAL_MODEL_DOC_ID).get().await()
                    if (snap.exists()) {
                        snap.toObject(CloudNeuralModelState::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                val base = Tuple5(
                    profileDeferred.await(),
                    rulesDeferred.await(),
                    schedulesDeferred.await(),
                    dailyDeferred.await(),
                    vaultDeferred.await()
                )
                Triple(base, neuralEventsDeferred.await(), neuralModelDeferred.await())
            }

            Result.success(
                CloudPullBundle(
                    profile = baseBundle.first,
                    appRules = baseBundle.second,
                    schedules = baseBundle.third,
                    dailyRecords = baseBundle.fourth,
                    vaultEntries = baseBundle.fifth,
                    neuralEvents = neuralEvents,
                    neuralModel = neuralModel
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, currentPath)
            Result.failure(e)
        }
    }

    private fun buildNeuralEventPayload(uid: String, ev: UrgeTelemetryEvent): Map<String, Any> {
        val safeTrigger = if (ev.trigger in allowedTriggers) ev.trigger else NeuralTrigger.AUTO_SIGNAL.name
        val safeOutcome = if (ev.outcome in allowedOutcomes) ev.outcome else NeuralOutcome.SCROLLED.name
        val safeSource = if (ev.source in allowedSources) ev.source else NeuralEventSource.AUTO_BACKGROUND.name
        val safeContext = if (ev.contextState in allowedContexts) ev.contextState else NeuralContextState.MIDDAY_BREAK.name
        val safeGap = if (ev.gapMinutes.isFinite()) ev.gapMinutes.toDouble().coerceIn(0.0, 10080.0) else 0.0
        return mapOf(
            "userId" to uid,
            "schemaVersion" to 1L,
            "timestampMs" to ev.timestampMs.coerceAtLeast(0L),
            "hourOfDay" to ev.hourOfDay.coerceIn(0, 23).toLong(),
            "dayOfWeek" to ev.dayOfWeek.coerceIn(1, 7).toLong(),
            "targetPackage" to ev.targetPackage.take(120),
            "targetDisplayName" to ev.targetDisplayName.ifBlank { "Access Signal" }.take(60),
            "trigger" to safeTrigger,
            "sessionDurationSeconds" to ev.sessionDurationSeconds.coerceIn(0, 86400).toLong(),
            "gapMinutes" to safeGap,
            "burst60m" to ev.burst60m.coerceIn(0, 500).toLong(),
            "urgeIntensity" to ev.urgeIntensity.coerceIn(1, 5).toLong(),
            "outcome" to safeOutcome,
            "strictModeActive" to ev.strictModeActive,
            "source" to safeSource,
            "contextState" to safeContext,
            "isCharging" to ev.isCharging,
            "appSwitchCount5m" to ev.appSwitchCount5m.coerceIn(0, 500).toLong(),
            "patternStatus" to ev.patternStatus.take(40),
            "isOutOfPattern" to ev.isOutOfPattern,
            "createdAt" to FieldValue.serverTimestamp()
        )
    }

    private fun buildNeuralModelCreatePayload(
        uid: String,
        snap: NeuralModelSnapshot,
        mlpWeightsJson: String
    ): Map<String, Any> {
        val safeStage = if (snap.maturityStage in allowedStages) snap.maturityStage else NeuralMaturityStage.OBSERVING.name
        return mapOf(
            "userId" to uid,
            "architecture" to snap.architecture.ifBlank { "PATTERN_HOURLY_V2" }.take(40),
            "weightsJson" to snap.weightsJson.take(240000),
            "mlpWeightsJson" to mlpWeightsJson.take(48000),
            "totalSamples" to snap.totalSamples.coerceAtLeast(0).toLong(),
            "positiveCount" to snap.positiveCount.coerceAtLeast(0).toLong(),
            "negativeCount" to snap.negativeCount.coerceAtLeast(0).toLong(),
            "totalEpochs" to snap.totalEpochs.coerceAtLeast(0).toLong(),
            "latestLoss" to (if (snap.latestLoss.isFinite()) snap.latestLoss.toDouble().coerceIn(0.0, 100.0) else 0.0),
            "valAccuracy" to (if (snap.valAccuracy.isFinite()) snap.valAccuracy.toDouble().coerceIn(0.0, 1.0) else 0.0),
            "validationPrecision" to (if (snap.validationPrecision.isFinite()) snap.validationPrecision.toDouble().coerceIn(0.0, 1.0) else 0.0),
            "validationRecall" to (if (snap.validationRecall.isFinite()) snap.validationRecall.toDouble().coerceIn(0.0, 1.0) else 0.0),
            "validationF05" to (if (snap.validationF05.isFinite()) snap.validationF05.toDouble().coerceIn(0.0, 1.0) else 0.0),
            "sensitivityThreshold" to (if (snap.sensitivityThreshold.isFinite()) snap.sensitivityThreshold.toDouble().coerceIn(0.5, 0.85) else 0.60),
            "maturityStage" to safeStage,
            "lastTrainedMs" to snap.lastTrainedMs.coerceAtLeast(0L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    private fun buildNeuralModelUpdatePayload(
        snap: NeuralModelSnapshot,
        mlpWeightsJson: String
    ): Map<String, Any> {
        val safeStage = if (snap.maturityStage in allowedStages) snap.maturityStage else NeuralMaturityStage.OBSERVING.name
        return mapOf(
            "architecture" to snap.architecture.ifBlank { "PATTERN_HOURLY_V2" }.take(40),
            "weightsJson" to snap.weightsJson.take(240000),
            "mlpWeightsJson" to mlpWeightsJson.take(48000),
            "totalSamples" to snap.totalSamples.coerceAtLeast(0).toLong(),
            "positiveCount" to snap.positiveCount.coerceAtLeast(0).toLong(),
            "negativeCount" to snap.negativeCount.coerceAtLeast(0).toLong(),
            "totalEpochs" to snap.totalEpochs.coerceAtLeast(0).toLong(),
            "latestLoss" to (if (snap.latestLoss.isFinite()) snap.latestLoss.toDouble().coerceIn(0.0, 100.0) else 0.0),
            "valAccuracy" to (if (snap.valAccuracy.isFinite()) snap.valAccuracy.toDouble().coerceIn(0.0, 1.0) else 0.0),
            "validationPrecision" to (if (snap.validationPrecision.isFinite()) snap.validationPrecision.toDouble().coerceIn(0.0, 1.0) else 0.0),
            "validationRecall" to (if (snap.validationRecall.isFinite()) snap.validationRecall.toDouble().coerceIn(0.0, 1.0) else 0.0),
            "validationF05" to (if (snap.validationF05.isFinite()) snap.validationF05.toDouble().coerceIn(0.0, 1.0) else 0.0),
            "sensitivityThreshold" to (if (snap.sensitivityThreshold.isFinite()) snap.sensitivityThreshold.toDouble().coerceIn(0.5, 0.85) else 0.60),
            "maturityStage" to safeStage,
            "lastTrainedMs" to snap.lastTrainedMs.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-.]"), "_").take(120)
        return cleaned.ifBlank { "doc_item" }
    }

    companion object {
        const val ACTIVE_NEURAL_MODEL_DOC_ID = "active"
    }

    private data class Tuple5<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E
    )
}
