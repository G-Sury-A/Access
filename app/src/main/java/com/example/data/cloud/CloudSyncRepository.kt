package com.example.data.cloud

import android.content.Context
import com.example.R
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.ScrollScheduleEntity
import com.example.data.local.TimeVaultEntryEntity
import com.example.data.local.UserWellbeingStateEntity
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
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

            val existingProfile = userRef.get().await()
            if (existingProfile.exists()) {
                userRef.update(
                    mapOf(
                        "dailyLimitMinutes" to state.dailyLimitMinutes.coerceIn(10, 480),
                        "vaultBalanceMinutes" to state.vaultBalanceMinutes.coerceIn(0, 100000),
                        "currentStreak" to state.currentStreak.coerceIn(0, 10000),
                        "longestStreak" to state.longestStreak.coerceIn(0, 10000),
                        "streakFreezes" to state.streakFreezes.coerceIn(0, 50),
                        "focusPoints" to state.focusPoints.coerceIn(0, 1000000),
                        "strictModeEnabled" to state.strictModeEnabled,
                        "unlockedBadges" to badges,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                userRef.set(
                    mapOf(
                        "userId" to uid,
                        "dailyLimitMinutes" to state.dailyLimitMinutes.coerceIn(10, 480),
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
                ).await()
            }

            for (rule in rules) {
                val docId = sanitizeDocId(rule.packageName)
                val ruleRef = userRef.collection("appRules").document(docId)
                currentPath = ruleRef.path
                val snap = ruleRef.get().await()
                if (snap.exists()) {
                    ruleRef.update(
                        mapOf(
                            "displayName" to rule.displayName.take(60),
                            "category" to rule.category,
                            "shieldEnabled" to rule.shieldEnabled,
                            "strictLockdown" to rule.strictLockdown,
                            "dailyCapMinutes" to rule.dailyCapMinutes.coerceIn(0, 480),
                            "blockedCount" to rule.blockedCount.coerceIn(0, 1000000),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    ruleRef.set(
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
                    ).await()
                }
            }

            for (schedule in schedules.take(25)) {
                val docId = sanitizeDocId(schedule.id)
                val schedRef = userRef.collection("schedules").document(docId)
                currentPath = schedRef.path
                val snap = schedRef.get().await()
                if (snap.exists()) {
                    val existingStatus = snap.getString("status") ?: "UPCOMING"
                    if (existingStatus != "COMPLETED" && existingStatus != "ENDED_EARLY") {
                        schedRef.update(
                            mapOf(
                                "status" to schedule.status,
                                "bankedMinutes" to schedule.bankedMinutes.coerceIn(0, 480),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                } else {
                    schedRef.set(
                        mapOf(
                            "userId" to uid,
                            "targetPackage" to schedule.targetPackage.take(120),
                            "targetName" to schedule.targetName.take(60),
                            "category" to schedule.category,
                            "startEpochMs" to schedule.startEpochMs.coerceAtLeast(0L),
                            "durationMinutes" to schedule.durationMinutes.coerceIn(5, 480),
                            "source" to schedule.source,
                            "status" to schedule.status,
                            "bankedMinutes" to schedule.bankedMinutes.coerceIn(0, 480),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            for (record in dailyRecords.take(14)) {
                val dayRef = userRef.collection("dailyRecords").document(record.dateKey)
                currentPath = dayRef.path
                val snap = dayRef.get().await()
                if (snap.exists()) {
                    dayRef.update(
                        mapOf(
                            "dailyLimitMinutes" to record.dailyLimitMinutes.coerceIn(10, 480),
                            "scrolledMinutes" to record.scrolledMinutes.coerceIn(0, 1440),
                            "reclaimedMinutes" to record.reclaimedMinutes.coerceIn(0, 1440),
                            "shortFormBlocked" to record.shortFormBlocked.coerceIn(0, 100000),
                            "feedsBlocked" to record.feedsBlocked.coerceIn(0, 100000),
                            "urgeSpikes" to record.urgeSpikes.coerceIn(0, 100000),
                            "recoveryScore" to record.recoveryScore.coerceIn(0, 100),
                            "settled" to record.settled,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    dayRef.set(
                        mapOf(
                            "userId" to uid,
                            "dateKey" to record.dateKey,
                            "dailyLimitMinutes" to record.dailyLimitMinutes.coerceIn(10, 480),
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
                    ).await()
                }
            }

            for (entry in vaultEntries.take(30)) {
                val docId = sanitizeDocId(entry.id)
                val entryRef = userRef.collection("vaultEntries").document(docId)
                currentPath = entryRef.path
                val snap = entryRef.get().await()
                if (!snap.exists()) {
                    entryRef.set(
                        mapOf(
                            "userId" to uid,
                            "entryType" to entry.entryType,
                            "deltaMinutes" to entry.deltaMinutes.coerceIn(-480, 480),
                            "note" to entry.note.ifBlank { "Vault update" }.take(200),
                            "eventEpochMs" to entry.eventEpochMs.coerceAtLeast(0L),
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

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
            val profileSnap = userRef.get().await()
            val profile = if (profileSnap.exists()) {
                profileSnap.toObject(
                    UserWellbeingProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else null

            currentPath = "${userRef.path}/appRules"
            val rules = userRef.collection("appRules").get().await()
                .toObjects(CloudAppRule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

            currentPath = "${userRef.path}/schedules"
            val schedules = userRef.collection("schedules").get().await()
                .toObjects(CloudScrollSchedule::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

            currentPath = "${userRef.path}/dailyRecords"
            val dailyRecords = userRef.collection("dailyRecords").get().await()
                .toObjects(CloudDailyRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

            currentPath = "${userRef.path}/vaultEntries"
            val vaultEntries = userRef.collection("vaultEntries").get().await()
                .toObjects(CloudVaultEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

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
}
