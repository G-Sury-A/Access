package com.example.neural

import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralPlaceTag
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
    val neuralAutoGuardEnabled: Boolean = false,
    val hourlyRiskCurve: List<Float> = emptyList(),
    val featureAttributions: List<FeatureAttribution> = emptyList(),
    val insights: List<String> = emptyList(),
    val recentEvents: List<UrgeTelemetryEvent> = emptyList(),
    val activePlaceTag: NeuralPlaceTag = NeuralPlaceTag.UNTAGGED,
    val isTraining: Boolean = false,
    val sensitivityThreshold: Float = 0.65f,
    val strictModeActive: Boolean = false
) {
    val maturityProgress: Float
        get() = (eventCount.toFloat() / 30f).coerceIn(0f, 1f)

    val isReady: Boolean
        get() = maturityStage == NeuralMaturityStage.READY

    val interventionMode: String
        get() = if (strictModeActive) "Strict Auto-Guard" else "Gentle Advisory Mode"

    val readinessLabel: String
        get() = maturityStage.label
}
