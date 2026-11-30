package com.example.neural

import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.UrgeTelemetryEvent

data class NeuralUiState(
    val currentRiskPercent: Int = 0,
    val maturityStage: NeuralMaturityStage = NeuralMaturityStage.OBSERVING,
    val eventCount: Int = 0,
    val positiveCount: Int = 0,
    val negativeCount: Int = 0,
    val totalEpochs: Int = 0,
    val latestLoss: Float = 0f,
    val valAccuracy: Float = 0f,
    val validationPrecision: Float = 0f,
    val validationRecall: Float = 0f,
    val validationF05: Float = 0f,
    val neuralAutoGuardEnabled: Boolean = false,
    val autoGuardPausedByUser: Boolean = false,
    val bootstrapCompleted: Boolean = false,
    val isBootstrapping: Boolean = false,
    val isTraining: Boolean = false,
    val lastTrainedMs: Long = 0L,
    val sensitivityThreshold: Float = 0.65f,
    val liveContext: LiveDeviceContext = LiveDeviceContext(),
    val hourlyRiskCurve: List<Float> = emptyList(),
    val featureAttributions: List<FeatureAttribution> = emptyList(),
    val insights: List<String> = emptyList(),
    val recentEvents: List<UrgeTelemetryEvent> = emptyList(),
    val strictModeActive: Boolean = false
) {
    val maturityProgress: Float
        get() {
            val totalProg = (eventCount.toFloat() / 12f).coerceIn(0f, 1f)
            val posProg = (positiveCount.toFloat() / 4f).coerceIn(0f, 1f)
            val negProg = (negativeCount.toFloat() / 4f).coerceIn(0f, 1f)
            return ((totalProg + posProg + negProg) / 3f).coerceIn(0f, 1f)
        }

    val isReady: Boolean
        get() = maturityStage == NeuralMaturityStage.READY

    val isEffectivelyArmed: Boolean
        get() = isReady && !autoGuardPausedByUser

    val activeContextState: NeuralContextState
        get() = liveContext.contextState

    val autonomousStatusLabel: String
        get() = when {
            isBootstrapping -> "Bootstrapping 7d history…"
            isTraining -> "Self-calibrating…"
            autoGuardPausedByUser -> "Paused in Settings • Learning"
            isReady -> "Self-Learning Active • Armed"
            maturityStage == NeuralMaturityStage.CALIBRATING -> "Calibrating • Auto-arms soon"
            else -> "Learning automatically • $eventCount/12"
        }

    val interventionMode: String
        get() = when {
            autoGuardPausedByUser -> "Interventions Paused"
            strictModeActive -> "Strict Auto-Guard"
            else -> "Gentle Advisory"
        }
}
