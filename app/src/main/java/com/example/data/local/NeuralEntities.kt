package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

enum class NeuralPlaceTag(val label: String) {
    HOME("Home"),
    BED("Bed"),
    WORK("Work / Study"),
    COMMUTE("Commute"),
    SOCIAL("Social / Out"),
    BREAK_TIME("Break"),
    UNTAGGED("Untagged")
}

enum class NeuralTrigger(val label: String) {
    BOREDOM("Boredom"),
    STRESS("Stress"),
    PROCRASTINATION("Procrastination"),
    FATIGUE("Fatigue"),
    HABIT_LOOP("Habit Loop"),
    LONELINESS("Loneliness"),
    AUTO_SIGNAL("Auto Signal")
}

enum class NeuralOutcome(val label: String, val isPositiveUrge: Boolean) {
    SCROLLED("Scrolled", true),
    BLOCKED("Blocked", true),
    RESISTED("Resisted", false),
    CALM_CHECKIN("Calm Check-In", false)
}

enum class NeuralEventSource(val label: String) {
    AUTO_BACKGROUND("Auto"),
    MANUAL_JOURNAL("Journal")
}

enum class NeuralMaturityStage(val label: String) {
    OBSERVING("Observing"),
    CALIBRATING("Calibrating"),
    READY("Armed")
}

@Entity(tableName = "urge_telemetry_events")
data class UrgeTelemetryEvent(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val hourOfDay: Int = 0,
    val dayOfWeek: Int = 1,
    val targetPackage: String = "",
    val targetDisplayName: String = "",
    val placeTag: String = NeuralPlaceTag.UNTAGGED.name,
    val coarseAreaLabel: String = "",
    val trigger: String = NeuralTrigger.AUTO_SIGNAL.name,
    val sessionDurationSeconds: Int = 0,
    val gapMinutes: Float = 0f,
    val burst60m: Int = 0,
    val urgeIntensity: Int = 3,
    val outcome: String = NeuralOutcome.SCROLLED.name,
    val strictModeActive: Boolean = false,
    val source: String = NeuralEventSource.AUTO_BACKGROUND.name,
    val note: String = ""
)

@Entity(tableName = "neural_model_snapshots")
data class NeuralModelSnapshot(
    @PrimaryKey val id: Int = 1,
    val architecture: String = "MLP_24_16_8_1",
    val weightsJson: String = "",
    val totalSamples: Int = 0,
    val positiveCount: Int = 0,
    val negativeCount: Int = 0,
    val totalEpochs: Int = 0,
    val latestLoss: Float = 0f,
    val valAccuracy: Float = 0f,
    val maturityStage: String = NeuralMaturityStage.OBSERVING.name,
    val neuralAutoGuardEnabled: Boolean = false,
    val lastTrainedMs: Long = 0L,
    val activePlaceTag: String = NeuralPlaceTag.UNTAGGED.name,
    val activePlaceUpdatedMs: Long = 0L,
    val sensitivityThreshold: Float = 0.65f
)
