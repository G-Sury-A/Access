package com.example.neural

import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class UrgeNeuralEngineTest {

    @Test
    fun neuralNetworkAutoCalibratesThresholdAndPredictsSeparablePatterns() {
        val network = UrgeNeuralNetwork(seed = 123L)
        val encoder = FeatureEncoder()

        val dataset = mutableListOf<WeightedSample>()
        repeat(24) { i ->
            val highRiskEvent = UrgeTelemetryEvent(
                hourOfDay = 23,
                dayOfWeek = Calendar.SUNDAY,
                targetPackage = "com.instagram.android",
                targetDisplayName = "Instagram Reels",
                contextState = NeuralContextState.LATE_NIGHT_CHARGING.name,
                isCharging = true,
                appSwitchCount5m = 5,
                trigger = NeuralTrigger.BOREDOM.name,
                sessionDurationSeconds = 900,
                gapMinutes = 8f,
                burst60m = 3 + (i % 2),
                outcome = NeuralOutcome.SCROLLED.name,
                source = NeuralEventSource.AUTO_BACKGROUND.name
            )
            dataset.add(WeightedSample(encoder.encode(highRiskEvent, 0.75f), 1f, weight = 1.0f))

            val calmEvent = UrgeTelemetryEvent(
                hourOfDay = 10,
                dayOfWeek = Calendar.TUESDAY,
                targetPackage = "",
                targetDisplayName = "Clean Focus Hour",
                contextState = NeuralContextState.WORK_FOCUS.name,
                isCharging = false,
                appSwitchCount5m = 0,
                trigger = NeuralTrigger.AUTO_SIGNAL.name,
                sessionDurationSeconds = 3600,
                gapMinutes = 300f,
                burst60m = 0,
                outcome = NeuralOutcome.CALM_CHECKIN.name,
                source = NeuralEventSource.AUTO_BACKGROUND.name
            )
            dataset.add(WeightedSample(encoder.encode(calmEvent, 0.2f), 0f, weight = 1.0f))
        }

        val result = network.trainWeighted(
            dataset = dataset,
            epochs = 36,
            learningRate = 0.01f,
            optimizeThreshold = true
        )
        assertEquals(36, result.epochsRun)
        assertTrue("Expected valAccuracy >= 0.75, was ${result.valAccuracy}", result.valAccuracy >= 0.75f)
        assertTrue("Expected calibrated threshold in [0.50, 0.85], was ${result.optimalThreshold}",
            result.optimalThreshold in 0.50f..0.85f)
        assertTrue("Expected F0.5 >= 0.70, was ${result.f05Score}", result.f05Score >= 0.70f)

        val highPred = network.forward(dataset.first().features)
        val lowPred = network.forward(dataset[1].features)
        assertTrue("Expected highPred ($highPred) > lowPred ($lowPred)", highPred > lowPred)

        val serialized = network.serializeWeights()
        val restored = UrgeNeuralNetwork(seed = 999L)
        assertTrue(restored.deserializeWeights(serialized))
        assertEquals(highPred, restored.forward(dataset.first().features), 1e-4f)
    }

    @Test
    fun zeroGpsContextClassifierInfersExpectedBehavioralStates() {
        assertEquals(
            NeuralContextState.LATE_NIGHT_CHARGING,
            DeviceContextClassifier.inferContextState(
                hourOfDay = 23,
                dayOfWeek = Calendar.THURSDAY,
                isCharging = true,
                appSwitchCount5m = 1,
                gapMinutes = 90f
            )
        )
        assertEquals(
            NeuralContextState.RAPID_APP_HOPPING,
            DeviceContextClassifier.inferContextState(
                hourOfDay = 15,
                dayOfWeek = Calendar.WEDNESDAY,
                isCharging = false,
                appSwitchCount5m = 6,
                gapMinutes = 40f
            )
        )
        assertEquals(
            NeuralContextState.POST_SESSION_REBOUND,
            DeviceContextClassifier.inferContextState(
                hourOfDay = 14,
                dayOfWeek = Calendar.MONDAY,
                isCharging = false,
                appSwitchCount5m = 2,
                gapMinutes = 10f
            )
        )
        assertEquals(
            NeuralContextState.WORK_FOCUS,
            DeviceContextClassifier.inferContextState(
                hourOfDay = 11,
                dayOfWeek = Calendar.TUESDAY,
                isCharging = false,
                appSwitchCount5m = 1,
                gapMinutes = 180f,
                isDndActive = false
            )
        )
    }

    @Test
    fun patternInsightAnalyzerGenerates24HourCurve() {
        val network = UrgeNeuralNetwork()
        val encoder = FeatureEncoder()
        val analyzer = PatternInsightAnalyzer()
        val base = encoder.encodeRaw(
            hourOfDay = 14,
            dayOfWeek = Calendar.WEDNESDAY,
            gapMinutes = 25f,
            burst60m = 1,
            sessionDurationSeconds = 120,
            rolling7dUrgeRate = 0.4f,
            contextState = NeuralContextState.MIDDAY_BREAK,
            isCharging = false,
            appSwitchCount5m = 2,
            trigger = NeuralTrigger.AUTO_SIGNAL.name,
            targetPackage = "com.instagram.android"
        )
        val curve = analyzer.generate24HourRiskCurve(network, base)
        assertEquals(24, curve.size)
        assertTrue(curve.all { it in 0f..1f })
    }
}
