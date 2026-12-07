package com.example.data.cloud

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserWellbeingProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dailyLimitMinutes: Long = 45L,
    val vaultBalanceMinutes: Long = 0L,
    val currentStreak: Long = 1L,
    val longestStreak: Long = 1L,
    val streakFreezes: Long = 1L,
    val focusPoints: Long = 50L,
    val strictModeEnabled: Boolean = false,
    val unlockedBadges: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudAppRule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val packageName: String = "",
    val displayName: String = "",
    val category: String = "SHORT_FORM",
    val shieldEnabled: Boolean = true,
    val strictLockdown: Boolean = false,
    val dailyCapMinutes: Long = 15L,
    val blockedCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudScrollSchedule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val targetPackage: String = "",
    val targetName: String = "",
    val category: String = "SHORT_FORM",
    val startEpochMs: Long = 0L,
    val durationMinutes: Long = 15L,
    val source: String = "DAILY_ALLOWANCE",
    val status: String = "UPCOMING",
    val bankedMinutes: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudDailyRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dateKey: String = "",
    val dailyLimitMinutes: Long = 45L,
    val scrolledMinutes: Long = 0L,
    val reclaimedMinutes: Long = 0L,
    val shortFormBlocked: Long = 0L,
    val feedsBlocked: Long = 0L,
    val urgeSpikes: Long = 0L,
    val recoveryScore: Long = 100L,
    val settled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudVaultEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val entryType: String = "DEPOSIT_DAILY_SAVINGS",
    val deltaMinutes: Long = 0L,
    val note: String = "",
    val eventEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudNeuralTelemetryEvent(
    @DocumentId val id: String = "",
    val userId: String = "",
    val schemaVersion: Long = 1L,
    val timestampMs: Long = 0L,
    val hourOfDay: Long = 0L,
    val dayOfWeek: Long = 1L,
    val targetPackage: String = "",
    val targetDisplayName: String = "",
    val trigger: String = "AUTO_SIGNAL",
    val sessionDurationSeconds: Long = 0L,
    val gapMinutes: Double = 0.0,
    val burst60m: Long = 0L,
    val urgeIntensity: Long = 3L,
    val outcome: String = "SCROLLED",
    val strictModeActive: Boolean = false,
    val source: String = "AUTO_BACKGROUND",
    val contextState: String = "MIDDAY_BREAK",
    val isCharging: Boolean = false,
    val appSwitchCount5m: Long = 0L,
    val patternStatus: String = "",
    val isOutOfPattern: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudNeuralModelState(
    @DocumentId val id: String = "",
    val userId: String = "",
    val architecture: String = "PATTERN_HOURLY_V2",
    val weightsJson: String = "",
    val mlpWeightsJson: String = "",
    val totalSamples: Long = 0L,
    val positiveCount: Long = 0L,
    val negativeCount: Long = 0L,
    val totalEpochs: Long = 0L,
    val latestLoss: Double = 0.0,
    val valAccuracy: Double = 0.0,
    val validationPrecision: Double = 0.0,
    val validationRecall: Double = 0.0,
    val validationF05: Double = 0.0,
    val sensitivityThreshold: Double = 0.60,
    val maturityStage: String = "OBSERVING",
    val lastTrainedMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
