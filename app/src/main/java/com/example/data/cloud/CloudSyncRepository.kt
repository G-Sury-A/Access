package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.ScrollScheduleEntity
import com.example.data.local.TimeVaultEntryEntity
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
    val vaultEntries: List<CloudVaultEntry>
)

class CloudSyncRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private val allowedVaultEntryTypes: Set<String> = VaultEntryType.entries.mapTo(mutableSetOf()) { it.name }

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
        vaultEntries: List<TimeVaultEntryEntity>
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

            // Fetch existing remote snapshots in parallel (5 reads instead of ~80 serial reads)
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
                val ruleRef = userRef.collection("appRules").document(docId)
                currentPath = ruleRef.path
                if (docId in existingRuleIds) {
                    batch.update(
                        ruleRef,
                        mapOf(
                            "displayName" to rule.displayName.take(60),
                            "category" to rule.category,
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
                            "packageName" to rule.packageName.take(120),
                            "displayName" to rule.displayName.take(60),
                            "category" to rule.category,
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

            for (schedule in schedules.take(25)) {
                val docId = sanitizeDocId(schedule.id)
                val schedRef = userRef.collection("schedules").document(docId)
                currentPath = schedRef.path
                val existingStatus = existingScheduleStatuses[docId]
                if (existingStatus != null) {
                    if (existingStatus != "COMPLETED" && existingStatus != "ENDED_EARLY") {
                        batch.update(
                            schedRef,
                            mapOf(
                                "status" to schedule.status,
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
                            "targetPackage" to schedule.targetPackage.take(120),
                            "targetName" to schedule.targetName.take(60),
                            "category" to schedule.category,
                            "startEpochMs" to schedule.startEpochMs.coerceAtLeast(0L),
                            "durationMinutes" to schedule.durationMinutes.coerceIn(1, 480),
                            "source" to schedule.source,
                            "status" to schedule.status,
                            "bankedMinutes" to schedule.bankedMinutes.coerceIn(0, 480),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    opsInBatch++
                }
                flushIfNeeded()
            }

            for (record in dailyRecords.take(14)) {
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

            for (entry in vaultEntries.take(30)) {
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
                        "deltaMinutes" to entry.deltaMinutes.coerceIn(-480, 480),
                        "note" to entry.note.ifBlank { "Vault update" }.take(200),
                        "eventEpochMs" to entry.eventEpochMs.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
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

    suspend fun pullSnapshot(): Result<CloudPullBundle> {
        var currentPath = "users/${currentUserIdOrNull() ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val userRef = db.collection("users").document(uid)
            currentPath = userRef.path
            val (profile, rules, schedules, dailyRecords, vaultEntries) = coroutineScope {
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
                Tuple5(
                    profileDeferred.await(),
                    rulesDeferred.await(),
                    schedulesDeferred.await(),
                    dailyDeferred.await(),
                    vaultDeferred.await()
                )
            }

            Result.success(
                CloudPullBundle(
                    profile = profile,
                    appRules = rules,
                    schedules = schedules,
                    dailyRecords = dailyRecords,
                    vaultEntries = vaultEntries
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, currentPath)
            Result.failure(e)
        }
    }

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-.]"), "_").take(120)
        return cleaned.ifBlank { "doc_item" }
    }

    private data class Tuple5<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E
    )
}
