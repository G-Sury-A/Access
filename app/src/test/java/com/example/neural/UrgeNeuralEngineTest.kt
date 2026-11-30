package com.example.neural

import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralPlaceTag
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class UrgeNeuralEngineTest {
    @org.junit.Test
    fun neuralNetworkTrainsAndPredictsSeparablePatterns() {
        val network = UrgeNeuralNetwork(seed = 123L)
        val encoder = FeatureEncoder()

        val dataset = mutableListOf<Pair<FloatArray, Float>>()
        repeat(20) { i ->
            val highRiskEvent = UrgeTelemetryEvent(
                hourOfDay = 23,
                dayOfWeek = Calendar.SUNDAY,
                targetPackage = "com.instagram.android",
                targetDisplayName = "Instagram Reels",
                placeTag = NeuralPlaceTag.BED.name,
                trigger = NeuralTrigger.BOREDOM.name,
                sessionDurationSeconds = 900,
                gapMinutes = 8f,
                burst60m = 3 + (i % 2),
                outcome = NeuralOutcome.SCROLLED.name,
                source = NeuralEventSource.MANUAL_JOURNAL.name
            )
            dataset.add(encoder.encode(highRiskEvent, 0.7f) to 1f)

            val calmEvent = UrgeTelemetryEvent(
                hourOfDay = 10,
                dayOfWeek = Calendar.TUESDAY,
                targetPackage = "com.reddit.frontpage",
                targetDisplayName = "Reddit",
                placeTag = NeuralPlaceTag.WORK.name,
                trigger = NeuralTrigger.AUTO_SIGNAL.name,
                sessionDurationSeconds = 0,
                gapMinutes = 300f,
                burst60m = 0,
                outcome = NeuralOutcome.RESISTED.name,
                source = NeuralEventSource.MANUAL_JOURNAL.name
            )
            dataset.add(encoder.encode(calmEvent, 0.2f) to 0f)
        }

        val result = network.train(dataset, epochs = 40, learningRate = 0.01f)
        org.junit.Assert.assertEquals(40, result.epochsRun)
        org.junit.Assert.assertTrue("Expected valAccuracy >= 0.75, was ${result.valAccuracy}", result.valAccuracy >= 0.75f)

        val highPred = network.forward(dataset.first().first)
        val lowPred = network.forward(dataset[1].first)
        org.junit.Assert.assertTrue("Expected highPred ($highPred) > lowPred ($lowPred)", highPred > lowPred)

        val serialized = network.serializeWeights()
        val restored = UrgeNeuralNetwork(seed = 999L)
        org.junit.Assert.assertTrue(restored.deserializeWeights(serialized))
        org.junit.Assert.assertEquals(highPred, restored.forward(dataset.first().first), 1e-4f)
    }

    @org.junit.Test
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
            placeTag = NeuralPlaceTag.HOME.name,
            trigger = NeuralTrigger.BOREDOM.name,
            targetPackage = "com.instagram.android"
        )
        val curve = analyzer.generate24HourRiskCurve(network, base)
        org.junit.Assert.assertEquals(24, curve.size)
        org.junit.Assert.assertTrue(curve.all { it in 0f..1f })
    }
}
