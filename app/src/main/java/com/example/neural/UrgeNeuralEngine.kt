package com.example.neural

import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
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

data class WeightedSample(
    val features: FloatArray,
    val label: Float,
    val weight: Float = 1f
)

data class TrainingResult(
    val loss: Float,
    val valAccuracy: Float,
    val epochsRun: Int,
    val optimalThreshold: Float = 0.65f,
    val precision: Float = 0f,
    val recall: Float = 0f,
    val f05Score: Float = 0f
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

    @Synchronized
    fun resetWeights() {
        bH1 = FloatArray(h1Size)
        bH2 = FloatArray(h2Size)
        bO = FloatArray(outputSize)
        mWIH = Array(inputSize) { FloatArray(h1Size) }
        vWIH = Array(inputSize) { FloatArray(h1Size) }
        mBH1 = FloatArray(h1Size)
        vBH1 = FloatArray(h1Size)
        mWH1H2 = Array(h1Size) { FloatArray(h2Size) }
        vWH1H2 = Array(h1Size) { FloatArray(h2Size) }
        mBH2 = FloatArray(h2Size)
        vBH2 = FloatArray(h2Size)
        mWHO = Array(h2Size) { FloatArray(outputSize) }
        vWHO = Array(h2Size) { FloatArray(outputSize) }
        mBO = FloatArray(outputSize)
        vBO = FloatArray(outputSize)
        adamStep = 0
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
                val xi = if (input[i].isFinite()) input[i] else 0f
                sum += xi * wIH[i][j]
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
        val out = sigmoid(outSum)
        return if (out.isFinite()) out else 0.5f
    }

    @Synchronized
    fun train(
        dataset: List<Pair<FloatArray, Float>>,
        epochs: Int = 20,
        learningRate: Float = 0.002f,
        l2Lambda: Float = 0.0001f,
        validationSplit: Float = 0.2f
    ): TrainingResult {
        val weighted = dataset.map { (x, y) -> WeightedSample(x, y, 1f) }
        return trainWeighted(
            dataset = weighted,
            epochs = epochs,
            learningRate = learningRate,
            l2Lambda = l2Lambda,
            validationSplit = validationSplit,
            optimizeThreshold = true
        )
    }

    @Synchronized
    fun trainWeighted(
        dataset: List<WeightedSample>,
        epochs: Int = 24,
        learningRate: Float = 0.0025f,
        l2Lambda: Float = 0.0002f,
        validationSplit: Float = 0.2f,
        optimizeThreshold: Boolean = true
    ): TrainingResult {
        if (dataset.size < 4) {
            return TrainingResult(loss = 0f, valAccuracy = 0f, epochsRun = 0)
        }

        val positives = dataset.filter { it.label >= 0.5f }.shuffled(rng)
        val negatives = dataset.filter { it.label < 0.5f }.shuffled(rng)
        if (positives.isEmpty() || negatives.isEmpty()) {
            return TrainingResult(loss = 0f, valAccuracy = 0f, epochsRun = 0)
        }

        val valPosCount = max(1, (positives.size * validationSplit).toInt()).coerceAtMost(positives.size / 2)
        val valNegCount = max(1, (negatives.size * validationSplit).toInt()).coerceAtMost(negatives.size / 2)

        val valSet = (positives.take(valPosCount) + negatives.take(valNegCount)).shuffled(rng)
        val trainSet = (positives.drop(valPosCount) + negatives.drop(valNegCount)).shuffled(rng)

        val effectiveTrain = trainSet.ifEmpty { dataset }
        val effectiveVal = valSet.ifEmpty { dataset }

        // Inverse-frequency class balance weights so skewed urge/calm streams stay calibrated
        val trainPos = effectiveTrain.count { it.label >= 0.5f }.coerceAtLeast(1).toFloat()
        val trainNeg = effectiveTrain.count { it.label < 0.5f }.coerceAtLeast(1).toFloat()
        val totalTrain = (trainPos + trainNeg)
        val posBalance = (totalTrain / (2f * trainPos)).coerceIn(0.45f, 2.5f)
        val negBalance = (totalTrain / (2f * trainNeg)).coerceIn(0.45f, 2.5f)

        val balancedTrain = effectiveTrain.map { sample ->
            val clsWeight = if (sample.label >= 0.5f) posBalance else negBalance
            sample.copy(weight = (sample.weight * clsWeight).coerceIn(0.15f, 3.5f))
        }

        val batchSize = 8
        var lastLoss = 0f

        for (epoch in 0 until epochs) {
            val shuffled = balancedTrain.shuffled(rng)
            var epochLoss = 0f
            var weightSum = 0f

            var start = 0
            while (start < shuffled.size) {
                val end = min(start + batchSize, shuffled.size)
                val batch = shuffled.subList(start, end)
                val (bLoss, bWeight) = trainBatch(batch, learningRate, l2Lambda)
                epochLoss += bLoss
                weightSum += bWeight
                start = end
            }
            lastLoss = if (weightSum > 0f) epochLoss / weightSum else 0f
        }

        val calibration = if (optimizeThreshold) {
            calibrateThreshold(effectiveVal)
        } else {
            evaluateAtThreshold(effectiveVal, 0.65f)
        }

        return TrainingResult(
            loss = lastLoss,
            valAccuracy = calibration.accuracy,
            epochsRun = epochs,
            optimalThreshold = calibration.threshold,
            precision = calibration.precision,
            recall = calibration.recall,
            f05Score = calibration.f05
        )
    }

    /**
     * Evaluates current network weights on a labeled dataset without modifying parameters.
     */
    @Synchronized
    fun evaluate(
        dataset: List<WeightedSample>,
        threshold: Float = 0.65f,
        calibrate: Boolean = false
    ): TrainingResult {
        if (dataset.isEmpty()) {
            return TrainingResult(loss = 0f, valAccuracy = 0f, epochsRun = 0, optimalThreshold = threshold)
        }
        var lossSum = 0f
        var weightSum = 0f
        for (sample in dataset) {
            val w = sample.weight.coerceAtLeast(0.05f)
            val yHat = forward(sample.features).coerceIn(1e-6f, 1f - 1e-6f)
            lossSum += w * -(sample.label * ln(yHat) + (1f - sample.label) * ln(1f - yHat))
            weightSum += w
        }
        val metrics = if (calibrate) {
            calibrateThreshold(dataset)
        } else {
            evaluateAtThreshold(dataset, threshold)
        }
        return TrainingResult(
            loss = if (weightSum > 0f) lossSum / weightSum else 0f,
            valAccuracy = metrics.accuracy,
            epochsRun = adamStep,
            optimalThreshold = metrics.threshold,
            precision = metrics.precision,
            recall = metrics.recall,
            f05Score = metrics.f05
        )
    }

    private data class CalibrationMetrics(
        val threshold: Float,
        val accuracy: Float,
        val precision: Float,
        val recall: Float,
        val f05: Float
    )

    private fun calibrateThreshold(valSet: List<WeightedSample>): CalibrationMetrics {
        val preds = valSet.map { forward(it.features) to (it.label >= 0.5f) }
        var best = evaluatePreds(preds, 0.65f)
        var bestScore = -1f

        // Precision-weighted F0.5 sweep across safe alert threshold range [0.50, 0.85]
        var step = 0
        while (step <= 17) {
            val candidate = (0.50f + step * 0.02f).coerceIn(0.50f, 0.85f)
            val m = evaluatePreds(preds, candidate)
            val score = if (m.f05 > 0f) {
                m.f05 + 0.15f * m.accuracy
            } else {
                0.15f * m.accuracy - abs(candidate - 0.65f) * 0.05f
            }
            if (score > bestScore) {
                bestScore = score
                best = m
            }
            step++
        }
        return best
    }

    private fun evaluateAtThreshold(valSet: List<WeightedSample>, threshold: Float): CalibrationMetrics {
        val preds = valSet.map { forward(it.features) to (it.label >= 0.5f) }
        return evaluatePreds(preds, threshold)
    }

    private fun evaluatePreds(
        preds: List<Pair<Float, Boolean>>,
        threshold: Float
    ): CalibrationMetrics {
        if (preds.isEmpty()) {
            return CalibrationMetrics(threshold, 0f, 0f, 0f, 0f)
        }
        var tp = 0
        var fp = 0
        var tn = 0
        var fn = 0
        for ((p, actualPos) in preds) {
            val predPos = p >= threshold
            when {
                predPos && actualPos -> tp++
                predPos && !actualPos -> fp++
                !predPos && !actualPos -> tn++
                else -> fn++
            }
        }
        val accuracy = (tp + tn).toFloat() / preds.size.toFloat()
        val precision = if (tp + fp > 0) tp.toFloat() / (tp + fp).toFloat() else 0f
        val recall = if (tp + fn > 0) tp.toFloat() / (tp + fn).toFloat() else 0f
        val betaSq = 0.25f // beta = 0.5 weights precision 2x over recall to avoid noisy false alerts
        val denom = betaSq * precision + recall
        val f05 = if (denom > 0f) ((1f + betaSq) * precision * recall) / denom else 0f
        return CalibrationMetrics(
            threshold = threshold,
            accuracy = accuracy,
            precision = precision,
            recall = recall,
            f05 = f05
        )
    }

    private fun trainBatch(
        batch: List<WeightedSample>,
        lr: Float,
        l2Lambda: Float
    ): Pair<Float, Float> {
        val gWIH = Array(inputSize) { FloatArray(h1Size) }
        val gBH1 = FloatArray(h1Size)
        val gWH1H2 = Array(h1Size) { FloatArray(h2Size) }
        val gBH2 = FloatArray(h2Size)
        val gWHO = Array(h2Size) { FloatArray(outputSize) }
        val gBO = FloatArray(outputSize)

        var batchLoss = 0f
        var weightTotal = 0f

        for (sample in batch) {
            val x = sample.features
            val target = sample.label
            val w = sample.weight.coerceAtLeast(0.05f)
            weightTotal += w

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

            batchLoss += w * -(target * ln(yHat) + (1f - target) * ln(1f - yHat))

            val dOut = (yHat - target) * w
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

        val invWeight = 1f / weightTotal.coerceAtLeast(1e-4f)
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
                val g = grad[i] * invWeight + if (applyL2) l2Lambda * param[i] else 0f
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

        return batchLoss to weightTotal
    }

    @Synchronized
    fun serializeWeights(): String {
        return buildString {
            append('{')
            append("\"adamStep\":").append(adamStep).append(',')
            append("\"wIH\":"); appendMatrix(this, wIH); append(',')
            append("\"bH1\":"); appendArray(this, bH1); append(',')
            append("\"wH1H2\":"); appendMatrix(this, wH1H2); append(',')
            append("\"bH2\":"); appendArray(this, bH2); append(',')
            append("\"wHO\":"); appendMatrix(this, wHO); append(',')
            append("\"bO\":"); appendArray(this, bO)
            append('}')
        }
    }

    @Synchronized
    fun deserializeWeights(json: String): Boolean {
        if (json.isBlank()) return false
        return try {
            adamStep = parseIntField(json, "adamStep") ?: 0
            parseMatrixField(json, "wIH", wIH) &&
                parseArrayField(json, "bH1", bH1) &&
                parseMatrixField(json, "wH1H2", wH1H2) &&
                parseArrayField(json, "bH2", bH2) &&
                parseMatrixField(json, "wHO", wHO) &&
                parseArrayField(json, "bO", bO)
        } catch (_: Exception) {
            false
        }
    }

    fun readOptimalThreshold(json: String): Float? {
        val marker = "\"optimalThreshold\":"
        val idx = json.indexOf(marker)
        if (idx < 0) return null
        var pos = idx + marker.length
        while (pos < json.length && json[pos].isWhitespace()) pos++
        val start = pos
        while (pos < json.length && (json[pos].isDigit() || json[pos] == '.' || json[pos] == '-' || json[pos] == '+')) {
            pos++
        }
        return json.substring(start, pos).toFloatOrNull()?.coerceIn(0.50f, 0.85f)
    }

    private fun appendArray(sb: StringBuilder, arr: FloatArray) {
        sb.append('[')
        for (i in arr.indices) {
            if (i > 0) sb.append(',')
            val v = if (arr[i].isFinite()) arr[i] else 0f
            sb.append(v)
        }
        sb.append(']')
    }

    private fun appendMatrix(sb: StringBuilder, mat: Array<FloatArray>) {
        sb.append('[')
        for (r in mat.indices) {
            if (r > 0) sb.append(',')
            appendArray(sb, mat[r])
        }
        sb.append(']')
    }

    private fun parseIntField(json: String, key: String): Int? {
        val marker = "\"$key\":"
        val idx = json.indexOf(marker)
        if (idx < 0) return null
        var pos = idx + marker.length
        while (pos < json.length && json[pos].isWhitespace()) pos++
        val start = pos
        if (pos < json.length && (json[pos] == '-' || json[pos] == '+')) pos++
        while (pos < json.length && json[pos].isDigit()) pos++
        return json.substring(start, pos).toIntOrNull()
    }

    private fun extractBracketed(json: String, key: String): String? {
        val marker = "\"$key\":"
        val idx = json.indexOf(marker)
        if (idx < 0) return null
        val openIdx = json.indexOf('[', idx + marker.length)
        if (openIdx < 0) return null
        var depth = 0
        for (i in openIdx until json.length) {
            when (json[i]) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return json.substring(openIdx, i + 1)
                }
            }
        }
        return null
    }

    private fun parseFloatNumbers(slice: String): List<Float> {
        val out = ArrayList<Float>()
        var i = 0
        val n = slice.length
        while (i < n) {
            val c = slice[i]
            if (c == '-' || c == '+' || c.isDigit() || c == '.') {
                val start = i
                i++
                while (i < n) {
                    val ch = slice[i]
                    if (ch.isDigit() || ch == '.' || ch == 'e' || ch == 'E' || ch == '-' || ch == '+') {
                        i++
                    } else {
                        break
                    }
                }
                slice.substring(start, i).toFloatOrNull()?.let { out.add(it) }
            } else {
                i++
            }
        }
        return out
    }

    private fun parseArrayField(json: String, key: String, dest: FloatArray): Boolean {
        val raw = extractBracketed(json, key) ?: return false
        val vals = parseFloatNumbers(raw)
        if (vals.size != dest.size || vals.any { !it.isFinite() }) return false
        for (i in dest.indices) {
            dest[i] = vals[i]
        }
        return true
    }

    private fun parseMatrixField(json: String, key: String, dest: Array<FloatArray>): Boolean {
        val raw = extractBracketed(json, key) ?: return false
        val vals = parseFloatNumbers(raw)
        val expected = dest.size * (dest.firstOrNull()?.size ?: 0)
        if (vals.size != expected || vals.any { !it.isFinite() }) return false
        var cursor = 0
        for (r in dest.indices) {
            val row = dest[r]
            for (c in row.indices) {
                row[c] = vals[cursor++]
            }
        }
        return true
    }

    private fun leakyRelu(x: Float): Float = if (x > 0f) x else 0.01f * x
    private fun leakyReluDeriv(x: Float): Float = if (x > 0f) 1f else 0.01f
    private fun sigmoid(x: Float): Float = (1.0 / (1.0 + exp(-x.toDouble().coerceIn(-30.0, 30.0)))).toFloat()

    companion object {
        const val PRETRAINED_ASSET_PATH = "urge_neural_pretrained.json"
    }
}

class FeatureEncoder {

    fun encode(
        event: UrgeTelemetryEvent,
        rolling7dUrgeRate: Float = 0.5f
    ): FloatArray {
        val resolvedContext = NeuralContextState.entries.firstOrNull { it.name == event.contextState }
            ?: DeviceContextClassifier.inferContextState(
                hourOfDay = event.hourOfDay,
                dayOfWeek = event.dayOfWeek,
                isCharging = event.isCharging,
                appSwitchCount5m = event.appSwitchCount5m,
                gapMinutes = event.gapMinutes
            )

        return encodeRaw(
            hourOfDay = event.hourOfDay,
            dayOfWeek = event.dayOfWeek,
            gapMinutes = event.gapMinutes,
            burst60m = event.burst60m,
            sessionDurationSeconds = event.sessionDurationSeconds,
            rolling7dUrgeRate = rolling7dUrgeRate,
            contextState = resolvedContext,
            isCharging = event.isCharging,
            appSwitchCount5m = event.appSwitchCount5m,
            trigger = event.trigger,
            strictModeActive = event.strictModeActive,
            urgeIntensity = event.urgeIntensity,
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
        contextState: NeuralContextState = NeuralContextState.MIDDAY_BREAK,
        isCharging: Boolean = false,
        appSwitchCount5m: Int = 0,
        trigger: String = NeuralTrigger.AUTO_SIGNAL.name,
        strictModeActive: Boolean = false,
        urgeIntensity: Int = 3,
        targetPackage: String = ""
    ): FloatArray {
        val v = FloatArray(24)
        val hourAngle = (2.0 * PI * (hourOfDay.coerceIn(0, 23) / 24.0))
        val dowAngle = (2.0 * PI * ((dayOfWeek - 1).coerceIn(0, 6) / 7.0))

        // Temporal cyclic & circadian indicators (0..5)
        v[0] = sin(hourAngle).toFloat()
        v[1] = cos(hourAngle).toFloat()
        v[2] = sin(dowAngle).toFloat()
        v[3] = cos(dowAngle).toFloat()
        v[4] = if (dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY) 1f else 0f
        v[5] = if (hourOfDay >= 23 || hourOfDay <= 3) 1f else 0f

        // Behavioral cadence & rolling habit pressure (6..9)
        v[6] = (ln(1.0 + gapMinutes.coerceAtLeast(0f)) / ln(1.0 + 1440.0)).toFloat().coerceIn(0f, 1f)
        v[7] = (burst60m.toFloat() / 10f).coerceIn(0f, 1f)
        v[8] = (ln(1.0 + sessionDurationSeconds.coerceAtLeast(0)) / ln(1.0 + 7200.0)).toFloat().coerceIn(0f, 1f)
        v[9] = rolling7dUrgeRate.coerceIn(0f, 1f)

        // Zero-GPS inferred behavioral context states (10..15; MIDDAY_BREAK is baseline)
        when (contextState) {
            NeuralContextState.LATE_NIGHT_CHARGING -> v[10] = 1f
            NeuralContextState.RAPID_APP_HOPPING -> v[11] = 1f
            NeuralContextState.POST_SESSION_REBOUND -> v[12] = 1f
            NeuralContextState.WORK_FOCUS -> v[13] = 1f
            NeuralContextState.EVENING_WINDDOWN -> v[14] = 1f
            NeuralContextState.MORNING_WAKEUP -> v[15] = 1f
            NeuralContextState.MIDDAY_BREAK -> Unit
        }

        // Continuous zero-GPS device signals (16..17)
        v[16] = if (isCharging) 1f else 0f
        v[17] = (appSwitchCount5m.toFloat() / 8f).coerceIn(0f, 1f)

        // Optional check-in mood clusters (18..19)
        when (trigger) {
            NeuralTrigger.STRESS.name,
            NeuralTrigger.PROCRASTINATION.name,
            NeuralTrigger.FATIGUE.name -> v[18] = 1f
            NeuralTrigger.BOREDOM.name,
            NeuralTrigger.HABIT_LOOP.name,
            NeuralTrigger.LONELINESS.name -> v[19] = 1f
        }

        // Protection posture & intensity (20..21)
        v[20] = if (strictModeActive) 1f else 0f
        v[21] = ((urgeIntensity - 1).coerceIn(0, 4) / 4f)

        // Target app archetype (22..23)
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
        "Time of Day", "Circadian Rhythm", "Weekday Cycle", "Weekly Rhythm",
        "Weekend", "Late Night", "Rebound Gap", "60m Burst Density",
        "Session Length", "7-Day Urge Rate",
        "Late-Night Charging", "Rapid App-Hopping", "Post-Session Rebound",
        "Work / Focus", "Evening Wind-Down", "Morning Wake-Up",
        "Device Charging", "App-Switch Tempo",
        "Stress / Fatigue", "Boredom / Habit",
        "Strict Posture", "Urge Intensity",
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
            // Reflect natural time-of-day context shift across the 24h sweep
            for (idx in 10..15) copy[idx] = 0f
            val hourContext = DeviceContextClassifier.inferContextState(
                hourOfDay = hour,
                dayOfWeek = Calendar.getInstance().get(Calendar.DAY_OF_WEEK),
                isCharging = copy[16] >= 0.5f && (hour >= 22 || hour <= 4),
                appSwitchCount5m = (copy[17] * 8f).toInt(),
                gapMinutes = 90f
            )
            when (hourContext) {
                NeuralContextState.LATE_NIGHT_CHARGING -> copy[10] = 1f
                NeuralContextState.RAPID_APP_HOPPING -> copy[11] = 1f
                NeuralContextState.POST_SESSION_REBOUND -> copy[12] = 1f
                NeuralContextState.WORK_FOCUS -> copy[13] = 1f
                NeuralContextState.EVENING_WINDDOWN -> copy[14] = 1f
                NeuralContextState.MORNING_WAKEUP -> copy[15] = 1f
                NeuralContextState.MIDDAY_BREAK -> Unit
            }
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
            // Skip raw trig complements (1, 3) so attributions stay human-readable
            if (i == 1 || i == 3) continue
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
                "Observing your natural phone rhythm automatically — patterns appear as soon as your first sessions are captured."
            )
        }

        val insights = mutableListOf<String>()

        val positiveEvents = events.filter {
            it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
        }

        // 1. Rebound gap insight
        val shortGapCount = positiveEvents.count { it.gapMinutes in 0.1f..20f }
        if (positiveEvents.size >= 3 && shortGapCount > 0) {
            val pct = (shortGapCount * 100) / positiveEvents.size
            if (pct >= 25) {
                insights.add("$pct% of your urge spikes happen within 20 minutes of closing a previous session.")
            }
        }

        // 2. Automatically inferred behavioral context vulnerability
        if (positiveEvents.isNotEmpty()) {
            val topContextGroup = positiveEvents.groupBy { it.contextState }
                .maxByOrNull { it.value.size }
            if (topContextGroup != null && topContextGroup.value.size >= 2) {
                val ctxLabel = NeuralContextState.entries
                    .firstOrNull { it.name == topContextGroup.key }?.label
                    ?: topContextGroup.key
                val avgSec = topContextGroup.value
                    .map { it.sessionDurationSeconds }
                    .filter { it > 0 }
                    .let { if (it.isNotEmpty()) it.average().toInt() else 0 }
                val avgNote = if (avgSec >= 60) ", averaging ~${avgSec / 60}m per visit" else ""
                insights.add("'$ctxLabel' is your highest-risk state (${topContextGroup.value.size} urge signals$avgNote).")
            }
        }

        // 3. Rapid app-switching insight
        val hoppingUrges = positiveEvents.count { it.appSwitchCount5m >= 4 }
        if (positiveEvents.size >= 4 && hoppingUrges >= 2) {
            val pct = (hoppingUrges * 100) / positiveEvents.size
            insights.add("Rapid app-hopping preceded $pct% of your detected scroll spikes.")
        }

        // 4. Late-night vs daytime duration multiplier
        val lateNight = positiveEvents.filter { (it.hourOfDay >= 22 || it.hourOfDay <= 3) && it.sessionDurationSeconds > 0 }
        val daytime = positiveEvents.filter { it.hourOfDay in 7..20 && it.sessionDurationSeconds > 0 }
        if (lateNight.isNotEmpty() && daytime.isNotEmpty()) {
            val lateAvg = lateNight.map { it.sessionDurationSeconds }.average()
            val dayAvg = daytime.map { it.sessionDurationSeconds }.average().coerceAtLeast(1.0)
            val ratio = lateAvg / dayAvg
            if (ratio >= 1.25) {
                insights.add(String.format(Locale.US, "Late-night sessions last %.1f× longer than daytime visits.", ratio))
            }
        }

        // 5. Optional check-in mood insight (if user submitted any check-ins)
        val taggedTriggers = events.filter { it.trigger != NeuralTrigger.AUTO_SIGNAL.name }
        if (taggedTriggers.size >= 2) {
            val topTrigger = taggedTriggers.groupBy { it.trigger }.maxByOrNull { it.value.size }
            if (topTrigger != null) {
                val trigLabel = NeuralTrigger.entries.firstOrNull { it.name == topTrigger.key }?.label ?: topTrigger.key
                insights.add("'$trigLabel' appears most often in your optional check-ins (${topTrigger.value.size} entries).")
            }
        }

        // 6. Strongest live neural feature attribution
        val attrs = computeFeatureAttribution(network, baseInput, topK = 1)
        if (attrs.isNotEmpty() && events.size >= 8) {
            val top = attrs.first()
            if (top.deltaPercent >= 2f) {
                insights.add(
                    String.format(
                        Locale.US,
                        "Live model sensitivity highlights '%s' as your strongest current risk driver (%.0f%% swing).",
                        top.featureName,
                        top.deltaPercent
                    )
                )
            }
        }

        return insights.ifEmpty {
            listOf("Self-learning automatically from ${events.size} captured signals to refine your daily urge curve.")
        }
    }
}
