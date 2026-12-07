package com.example.neural

import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.UrgeTelemetryEvent

data class NeuralUiState(
    val currentRiskPercent: Int = 6,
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
    val sensitivityThreshold: Float = 0.60f,
    val liveContext: LiveDeviceContext = LiveDeviceContext(),
    val hourlyRiskCurve: List<Float> = emptyList(),
    val hourlyCurvePoints: List<HourlyCurvePoint> = emptyList(),
    val currentHourSnapshot: CurrentHourSnapshot? = null,
    val emergingSurges: List<EmergingSurgeItem> = emptyList(),
    val featureAttributions: List<FeatureAttribution> = emptyList(),
    val insights: List<String> = emptyList(),
    val recentEvents: List<UrgeTelemetryEvent> = emptyList(),
    val strictModeActive: Boolean = false
) {
    val activeDaysObserved: Int
        get() = currentHourSnapshot?.activeDaysObserved ?: totalEpochs

    val isCalibratingBaseline: Boolean
        get() = currentHourSnapshot?.isCalibrating ?: (activeDaysObserved < PatternHourlyEngine.CALIBRATING_ACTIVE_DAYS_REQUIRED)

    val currentHourStatus: HourLiveStatus
        get() = currentHourSnapshot?.status ?: HourLiveStatus.CALIBRATING

    val currentBaseCount: Float
        get() = currentHourSnapshot?.baseCount ?: 0f

    val currentLiveCount: Int
        get() = currentHourSnapshot?.liveCount ?: 0

    val currentBaselinePercent: Int
        get() = currentHourSnapshot?.baselinePercent ?: 6

    val currentLiveDeltaPercent: Int
        get() = currentHourSnapshot?.liveDeltaPercent ?: 0

    val maturityProgress: Float
        get() {
            if (maturityStage == NeuralMaturityStage.READY) return 1f
            val dayProg = (activeDaysObserved.toFloat() / PatternHourlyEngine.CALIBRATING_ACTIVE_DAYS_REQUIRED.toFloat()).coerceIn(0f, 1f)
            val sampleProg = (eventCount.toFloat() / 6f).coerceIn(0f, 1f)
            return ((dayProg * 0.7f) + (sampleProg * 0.3f)).coerceIn(0f, 1f)
        }

    val isReady: Boolean
        get() = maturityStage == NeuralMaturityStage.READY

    val isEffectivelyArmed: Boolean
        get() = isReady && !autoGuardPausedByUser

    val activeContextState: NeuralContextState
        get() = liveContext.contextState

    val autonomousStatusLabel: String
        get() = when {
            isBootstrapping -> "Replaying 7d history…"
            isTraining -> "Consolidating pattern…"
            autoGuardPausedByUser -> "Paused in Settings • Learning"
            isCalibratingBaseline -> "Calibrating • Day ${activeDaysObserved.coerceAtLeast(0)}/${PatternHourlyEngine.CALIBRATING_ACTIVE_DAYS_REQUIRED}"
            isReady -> "Hourly Pattern Active • Armed"
            else -> "Observing hourly counts"
        }

    val interventionMode: String
        get() = when {
            autoGuardPausedByUser -> "Interventions Paused"
            strictModeActive -> "Strict Auto-Guard"
            else -> "Gentle Advisory"
        }
}
