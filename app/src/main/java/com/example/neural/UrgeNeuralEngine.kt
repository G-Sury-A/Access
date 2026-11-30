package com.example.neural

import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralPlaceTag
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class TrainingResult(
    val loss: Float,
    val valAccuracy: Float,
    val epochsRun: Int
)

data class FeatureAttribution(
    val featureName: String,
    val deltaPercent: Float,
    val direction: String
)

class UrgeNeuralNetwork(
    private val inputSize: Int = 24,
    private val h1Size: Int = 16,
    private val h2Size: Int = 8,
    private val outputSize: Int = 1,
    seed: Long = 42L
) {
    private val rng = Random(seed)

    private var wIH = Array(inputSize) { FloatArray(h1Size) }
    private var bH1 = FloatArray(h1Size)
    private var wH1H2 = Array(h1Size) { FloatArray(h2Size) }
    private var bH2 = FloatArray(h2Size)
    private var wHO = Array(h2Size) { FloatArray(outputSize) }
    private var bO = FloatArray(outputSize)

    private var mWIH = Array(inputSize) { FloatArray(h1Size) }
    private var vWIH = Array(inputSize) { FloatArray(h1Size) }
    private var mBH1 = FloatArray(h1Size)
    private var vBH1 = FloatArray(h1Size)

    private var mWH1H2 = Array(h1Size) { FloatArray(h2Size) }
    private var vWH1H2 = Array(h1Size) { FloatArray(h2Size) }
    private var mBH2 = FloatArray(h2Size)
    private var vBH2 = FloatArray(h2Size)

    private var mWHO = Array(h2Size) { FloatArray(outputSize) }
    private var vWHO = Array(h2Size) { FloatArray(outputSize) }
    private var mBO = FloatArray(outputSize)
    private var vBO = FloatArray(outputSize)

    private var adamStep = 0

    init {
        initWeights()
    }

    private fun initWeights() {
        val std1 = sqrt(2.0 / inputSize).toFloat()
        val std2 = sqrt(2.0 / h1Size).toFloat()
        val std3 = sqrt(1.0 / h2Size).toFloat()

        for (i in 0 until inputSize) {
            for (j in 0 until h1Size) {
                wIH[i][j] = nextGaussian() * std1
            }
        }
        for (i in 0 until h1Size) {
            for (j in 0 until h2Size) {
                wH1H2[i][j] = nextGaussian() * std2
            }
        }
        for (i in 0 until h2Size) {
            for (j in 0 until outputSize) {
                wHO[i][j] = nextGaussian() * std3
            }
        }
    }

    private fun nextGaussian(): Float {
        val u1 = max(1e-7, rng.nextDouble())
        val u2 = rng.nextDouble()
        return (sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)).toFloat()
    }

    @Synchronized
    fun forward(input: FloatArray): Float {
        require(input.size == inputSize) { "Expected $inputSize features, got ${input.size}" }
        val h1 = FloatArray(h1Size)
        for (j in 0 until h1Size) {
            var sum = bH1[j]
            for (i in 0 until inputSize) {
                sum += input[i] * wIH[i][j]
            }
            h1[j] = leakyRelu(sum)
        }

        val h2 = FloatArray(h2Size)
        for (k in 0 until h2Size) {
            var sum = bH2[k]
            for (j in 0 until h1Size) {
                sum += h1[j] * wH1H2[j][k]
            }
            h2[k] = leakyRelu(sum)
        }

        var outSum = bO[0]
        for (k in 0 until h2Size) {
            outSum += h2[k] * wHO[k][0]
        }
        return sigmoid(outSum)
    }

    @Synchronized
    fun train(
        dataset: List<Pair<FloatArray, Float>>,
        epochs: Int = 20,
        learningRate: Float = 0.002f,
        l2Lambda: Float = 0.0001f,
        validationSplit: Float = 0.2f
    ): TrainingResult {
        if (dataset.size < 4) {
            return TrainingResult(loss = 0f, valAccuracy = 0f, epochsRun = 0)
        }

        val positives = dataset.filter { it.second >= 0.5f }.shuffled(rng)
        val negatives = dataset.filter { it.second < 0.5f }.shuffled(rng)

        val valPosCount = max(1, (positives.size * validationSplit).toInt()).coerceAtMost(positives.size / 2)
        val valNegCount = max(1, (negatives.size * validationSplit).toInt()).coerceAtMost(negatives.size / 2)

        val valSet = (positives.take(valPosCount) + negatives.take(valNegCount)).shuffled(rng)
        val trainSet = (positives.drop(valPosCount) + negatives.drop(valNegCount)).shuffled(rng)

        val effectiveTrain = trainSet.ifEmpty { dataset }
        val effectiveVal = valSet.ifEmpty { dataset }

        val batchSize = 8
        var lastLoss = 0f

        for (epoch in 0 until epochs) {
            val shuffled = effectiveTrain.shuffled(rng)
            var epochLoss = 0f

            var start = 0
            while (start < shuffled.size) {
                val end = min(start + batchSize, shuffled.size)
                val batch = shuffled.subList(start, end)
                epochLoss += trainBatch(batch, learningRate, l2Lambda)
                start = end
            }
            lastLoss = epochLoss / effectiveTrain.size.toFloat()
        }

        var correct = 0
        for ((x, y) in effectiveVal) {
            val pred = forward(x)
            val predLabel = if (pred >= 0.5f) 1f else 0f
            val trueLabel = if (y >= 0.5f) 1f else 0f
            if (predLabel == trueLabel) correct++
        }
        val valAcc = correct.toFloat() / effectiveVal.size.toFloat()

        return TrainingResult(
            loss = lastLoss,
            valAccuracy = valAcc,
            epochsRun = epochs
        )
    }

    private fun trainBatch(
        batch: List<Pair<FloatArray, Float>>,
        lr: Float,
        l2Lambda: Float
    ): Float {
        val gWIH = Array(inputSize) { FloatArray(h1Size) }
        val gBH1 = FloatArray(h1Size)
        val gWH1H2 = Array(h1Size) { FloatArray(h2Size) }
        val gBH2 = FloatArray(h2Size)
        val gWHO = Array(h2Size) { FloatArray(outputSize) }
        val gBO = FloatArray(outputSize)

        var batchLoss = 0f

        for ((x, target) in batch) {
            val z1 = FloatArray(h1Size)
            val a1 = FloatArray(h1Size)
            for (j in 0 until h1Size) {
                var sum = bH1[j]
                for (i in 0 until inputSize) sum += x[i] * wIH[i][j]
                z1[j] = sum
                a1[j] = leakyRelu(sum)
            }

            val z2 = FloatArray(h2Size)
            val a2 = FloatArray(h2Size)
            for (k in 0 until h2Size) {
                var sum = bH2[k]
                for (j in 0 until h1Size) sum += a1[j] * wH1H2[j][k]
                z2[k] = sum
                a2[k] = leakyRelu(sum)
            }

            var zOut = bO[0]
            for (k in 0 until h2Size) zOut += a2[k] * wHO[k][0]
            val yHat = sigmoid(zOut).coerceIn(1e-6f, 1f - 1e-6f)

            batchLoss += -(target * ln(yHat) + (1f - target) * ln(1f - yHat))

            val dOut = yHat - target
            gBO[0] += dOut
            val dA2 = FloatArray(h2Size)
            for (k in 0 until h2Size) {
                gWHO[k][0] += a2[k] * dOut
                dA2[k] = dOut * wHO[k][0]
            }

            val dZ2 = FloatArray(h2Size)
            for (k in 0 until h2Size) {
                dZ2[k] = dA2[k] * leakyReluDeriv(z2[k])
                gBH2[k] += dZ2[k]
            }

            val dA1 = FloatArray(h1Size)
            for (j in 0 until h1Size) {
                var sum = 0f
                for (k in 0 until h2Size) {
                    gWH1H2[j][k] += a1[j] * dZ2[k]
                    sum += dZ2[k] * wH1H2[j][k]
                }
                dA1[j] = sum
            }

            for (j in 0 until h1Size) {
                val dZ1 = dA1[j] * leakyReluDeriv(z1[j])
                gBH1[j] += dZ1
                for (i in 0 until inputSize) {
                    gWIH[i][j] += x[i] * dZ1
                }
            }
        }

        val invBatch = 1f / batch.size.toFloat()
        adamStep++
        val beta1 = 0.9f
        val beta2 = 0.999f
        val eps = 1e-8f
        val bc1 = 1f - beta1.pow(adamStep)
        val bc2 = 1f - beta2.pow(adamStep)

        fun updateParam(
            param: FloatArray,
            grad: FloatArray,
            m: FloatArray,
            v: FloatArray,
            applyL2: Boolean
        ) {
            for (i in param.indices) {
                val g = grad[i] * invBatch + if (applyL2) l2Lambda * param[i] else 0f
                m[i] = beta1 * m[i] + (1f - beta1) * g
                v[i] = beta2 * v[i] + (1f - beta2) * g * g
                val mHat = m[i] / bc1
                val vHat = v[i] / bc2
                param[i] -= lr * mHat / (sqrt(vHat) + eps)
            }
        }

        for (i in 0 until inputSize) {
            updateParam(wIH[i], gWIH[i], mWIH[i], vWIH[i], applyL2 = true)
        }
        updateParam(bH1, gBH1, mBH1, vBH1, applyL2 = false)

        for (j in 0 until h1Size) {
            updateParam(wH1H2[j], gWH1H2[j], mWH1H2[j], vWH1H2[j], applyL2 = true)
        }
        updateParam(bH2, gBH2, mBH2, vBH2, applyL2 = false)

        for (k in 0 until h2Size) {
            updateParam(wHO[k], gWHO[k], mWHO[k], vWHO[k], applyL2 = true)
        }
        updateParam(bO, gBO, mBO, vBO, applyL2 = false)

        return batchLoss
    }

    @Synchronized
    fun serializeWeights(): String {
        val root = JSONObject()
        root.put("adamStep", adamStep)
        root.put("wIH", matrixToJson(wIH))
        root.put("bH1", arrayToJson(bH1))
        root.put("wH1H2", matrixToJson(wH1H2))
        root.put("bH2", arrayToJson(bH2))
        root.put("wHO", matrixToJson(wHO))
        root.put("bO", arrayToJson(bO))
        return root.toString()
    }

    @Synchronized
    fun deserializeWeights(json: String): Boolean {
        if (json.isBlank()) return false
        return try {
            val root = JSONObject(json)
            adamStep = root.optInt("adamStep", 0)
            jsonToMatrix(root.getJSONArray("wIH"), wIH)
            jsonToArray(root.getJSONArray("bH1"), bH1)
            jsonToMatrix(root.getJSONArray("wH1H2"), wH1H2)
            jsonToArray(root.getJSONArray("bH2"), bH2)
            jsonToMatrix(root.getJSONArray("wHO"), wHO)
            jsonToArray(root.getJSONArray("bO"), bO)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun arrayToJson(arr: FloatArray): JSONArray {
        return JSONArray().apply {
            for (v in arr) put(v.toDouble())
        }
    }

    private fun matrixToJson(mat: Array<FloatArray>): JSONArray {
        return JSONArray().apply {
            for (row in mat) put(arrayToJson(row))
        }
    }

    private fun jsonToArray(arr: JSONArray, dest: FloatArray) {
        val count = min(arr.length(), dest.size)
        for (i in 0 until count) {
            dest[i] = arr.getDouble(i).toFloat()
        }
    }

    private fun jsonToMatrix(arr: JSONArray, dest: Array<FloatArray>) {
        val rows = min(arr.length(), dest.size)
        for (i in 0 until rows) {
            jsonToArray(arr.getJSONArray(i), dest[i])
        }
    }

    private fun leakyRelu(x: Float): Float = if (x > 0f) x else 0.01f * x
    private fun leakyReluDeriv(x: Float): Float = if (x > 0f) 1f else 0.01f
    private fun sigmoid(x: Float): Float = (1.0 / (1.0 + exp(-x.toDouble().coerceIn(-30.0, 30.0)))).toFloat()
}

class FeatureEncoder {

    fun encode(
        event: UrgeTelemetryEvent,
        rolling7dUrgeRate: Float = 0.5f
    ): FloatArray {
        return encodeRaw(
            hourOfDay = event.hourOfDay,
            dayOfWeek = event.dayOfWeek,
            gapMinutes = event.gapMinutes,
            burst60m = event.burst60m,
            sessionDurationSeconds = event.sessionDurationSeconds,
            rolling7dUrgeRate = rolling7dUrgeRate,
            placeTag = event.placeTag,
            trigger = event.trigger,
            targetPackage = event.targetPackage
        )
    }

    fun encodeRaw(
        hourOfDay: Int,
        dayOfWeek: Int,
        gapMinutes: Float,
        burst60m: Int,
        sessionDurationSeconds: Int,
        rolling7dUrgeRate: Float,
        placeTag: String,
        trigger: String,
        targetPackage: String
    ): FloatArray {
        val v = FloatArray(24)
        val hourAngle = (2.0 * PI * (hourOfDay.coerceIn(0, 23) / 24.0))
        val dowAngle = (2.0 * PI * ((dayOfWeek - 1).coerceIn(0, 6) / 7.0))

        v[0] = sin(hourAngle).toFloat()
        v[1] = cos(hourAngle).toFloat()
        v[2] = sin(dowAngle).toFloat()
        v[3] = cos(dowAngle).toFloat()
        v[4] = if (dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY) 1f else 0f
        v[5] = if (hourOfDay >= 23 || hourOfDay <= 3) 1f else 0f

        v[6] = (ln(1.0 + gapMinutes.coerceAtLeast(0f)) / ln(1.0 + 1440.0)).toFloat().coerceIn(0f, 1f)
        v[7] = (burst60m.toFloat() / 10f).coerceIn(0f, 1f)
        v[8] = (ln(1.0 + sessionDurationSeconds.coerceAtLeast(0)) / ln(1.0 + 7200.0)).toFloat().coerceIn(0f, 1f)
        v[9] = rolling7dUrgeRate.coerceIn(0f, 1f)

        when (placeTag) {
            NeuralPlaceTag.HOME.name -> v[10] = 1f
            NeuralPlaceTag.BED.name -> v[11] = 1f
            NeuralPlaceTag.WORK.name -> v[12] = 1f
            NeuralPlaceTag.COMMUTE.name -> v[13] = 1f
            NeuralPlaceTag.SOCIAL.name -> v[14] = 1f
            NeuralPlaceTag.BREAK_TIME.name -> v[15] = 1f
        }

        when (trigger) {
            NeuralTrigger.BOREDOM.name -> v[16] = 1f
            NeuralTrigger.STRESS.name -> v[17] = 1f
            NeuralTrigger.PROCRASTINATION.name -> v[18] = 1f
            NeuralTrigger.FATIGUE.name -> v[19] = 1f
            NeuralTrigger.HABIT_LOOP.name -> v[20] = 1f
            NeuralTrigger.LONELINESS.name -> v[21] = 1f
        }

        val pkg = targetPackage.lowercase(Locale.US)
        val isShortForm = pkg.contains("instagram") ||
            pkg.contains("youtube") ||
            pkg.contains("musically") ||
            pkg.contains("trill") ||
            pkg.contains("snapchat")
        if (isShortForm) {
            v[22] = 1f
        } else if (pkg.isNotBlank()) {
            v[23] = 1f
        }
        return v
    }
}

class PatternInsightAnalyzer {

    private val featureNames = listOf(
        "Hour (sin)", "Hour (cos)", "Weekday (sin)", "Weekday (cos)",
        "Weekend", "Late Night", "Short Visit Gap", "60m Burst Density",
        "Session Length", "7-Day Urge Rate",
        "Place: Home", "Place: Bed", "Place: Work", "Place: Commute", "Place: Social", "Place: Break",
        "Mood: Boredom", "Mood: Stress", "Mood: Procrastination", "Mood: Fatigue", "Mood: Habit Loop", "Mood: Loneliness",
        "Short-Form Video", "Infinite Feeds"
    )

    fun generate24HourRiskCurve(
        network: UrgeNeuralNetwork,
        baseContext: FloatArray
    ): List<Float> {
        val curve = ArrayList<Float>(24)
        for (hour in 0 until 24) {
            val copy = baseContext.copyOf()
            val angle = 2.0 * PI * (hour / 24.0)
            copy[0] = sin(angle).toFloat()
            copy[1] = cos(angle).toFloat()
            copy[5] = if (hour >= 23 || hour <= 3) 1f else 0f
            curve.add(network.forward(copy))
        }
        return curve
    }

    fun computeFeatureAttribution(
        network: UrgeNeuralNetwork,
        baseInput: FloatArray,
        topK: Int = 3
    ): List<FeatureAttribution> {
        val basePred = network.forward(baseInput)
        val results = mutableListOf<FeatureAttribution>()
        for (i in baseInput.indices) {
            val perturbedUp = baseInput.copyOf()
            perturbedUp[i] = (perturbedUp[i] + 0.5f).coerceIn(-1f, 1f)
            val predUp = network.forward(perturbedUp)

            val perturbedDown = baseInput.copyOf()
            perturbedDown[i] = (perturbedDown[i] - 0.5f).coerceIn(-1f, 1f)
            val predDown = network.forward(perturbedDown)

            val delta = max(abs(predUp - basePred), abs(basePred - predDown)) * 100f
            val direction = if (predUp >= basePred) "increases" else "reduces"
            results.add(
                FeatureAttribution(
                    featureName = featureNames.getOrElse(i) { "Factor $i" },
                    deltaPercent = delta,
                    direction = direction
                )
            )
        }
        return results
            .sortedByDescending { it.deltaPercent }
            .take(topK)
    }

    fun generateInsights(
        events: List<UrgeTelemetryEvent>,
        network: UrgeNeuralNetwork,
        baseInput: FloatArray
    ): List<String> {
        if (events.isEmpty()) {
            return listOf(
                "Log an urge check-in or let Access observe background visits to wake the neural engine."
            )
        }

        val insights = mutableListOf<String>()

        val positiveEvents = events.filter {
            it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
        }
        val shortGapCount = positiveEvents.count { it.gapMinutes in 0.1f..20f }
        if (positiveEvents.size >= 3 && shortGapCount > 0) {
            val pct = (shortGapCount * 100) / positiveEvents.size
            insights.add("$pct% of your urge spikes happen within 20 minutes of closing a previous session.")
        }

        val taggedPlaces = events.filter { it.placeTag != NeuralPlaceTag.UNTAGGED.name }
        if (taggedPlaces.isNotEmpty()) {
            val topPlaceGroup = taggedPlaces.groupBy { it.placeTag }
                .maxByOrNull { (_, list) ->
                    list.count { it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name }
                }
            if (topPlaceGroup != null) {
                val placeLabel = NeuralPlaceTag.entries.firstOrNull { it.name == topPlaceGroup.key }?.label ?: topPlaceGroup.key
                val urgeCount = topPlaceGroup.value.count {
                    it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
                }
                if (urgeCount > 0) {
                    val avgSec = topPlaceGroup.value.map { it.sessionDurationSeconds }.average().toInt()
                    val avgMin = (avgSec / 60).coerceAtLeast(1)
                    insights.add("'$placeLabel' is your highest-risk context ($urgeCount urges, averaging ~${avgMin}m per visit).")
                }
            }
        }

        val taggedTriggers = events.filter { it.trigger != NeuralTrigger.AUTO_SIGNAL.name }
        if (taggedTriggers.isNotEmpty()) {
            val topTrigger = taggedTriggers.groupBy { it.trigger }
                .maxByOrNull { it.value.size }
            if (topTrigger != null) {
                val trigLabel = NeuralTrigger.entries.firstOrNull { it.name == topTrigger.key }?.label ?: topTrigger.key
                insights.add("'$trigLabel' is your most frequent emotional trigger (${topTrigger.value.size} logged entries).")
            }
        }

        val lateNight = positiveEvents.filter { it.hourOfDay >= 23 || it.hourOfDay <= 3 && it.sessionDurationSeconds > 0 }
        val daytime = positiveEvents.filter { it.hourOfDay in 7..20 && it.sessionDurationSeconds > 0 }
        if (lateNight.isNotEmpty() && daytime.isNotEmpty()) {
            val lateAvg = lateNight.map { it.sessionDurationSeconds }.average()
            val dayAvg = daytime.map { it.sessionDurationSeconds }.average().coerceAtLeast(1.0)
            val ratio = lateAvg / dayAvg
            if (ratio >= 1.25) {
                insights.add(String.format(Locale.US, "Late-night sessions last %.1f× longer than daytime visits.", ratio))
            }
        }

        val attrs = computeFeatureAttribution(network, baseInput, topK = 1)
        if (attrs.isNotEmpty() && events.size >= 10) {
            val top = attrs.first()
            insights.add(
                String.format(
                    Locale.US,
                    "Neural sensitivity highlights '%s' as your strongest live risk driver (%.0f%% swing).",
                    top.featureName,
                    top.deltaPercent
                )
            )
        }

        return insights.ifEmpty {
            listOf("Collecting more balanced examples (${events.size} recorded) to sharpen your personal urge curve.")
        }
    }
}
