package com.example.service

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.example.BuildConfig
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Quiet-luxury tactile instrument sound synthesizer for Access.
 * Generates warm, low-latency 16-bit PCM wood/brass detents, bronze chimes,
 * and harmonic reward chords directly via Android AudioTrack (zero external assets).
 */
object AccessSoundEngine {

    private const val SAMPLE_RATE = 44100
    private val audioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AccessSoundEngine").apply { isDaemon = true }
    }

    @Volatile
    var enabled: Boolean = true

    /**
     * Crisp 18ms mechanical watch/brass detent click when turning the radial dial.
     * [normalizedPos] in 0f..1f subtly raises pitch as duration approaches Deep Lockdown.
     */
    fun playDialTick(normalizedPos: Float = 0.5f) {
        if (!enabled) return
        val baseFreq = 780.0 + normalizedPos.coerceIn(0f, 1f) * 520.0
        playSamplesAsync {
            val samples = ShortArray((SAMPLE_RATE * 0.022).toInt())
            for (i in samples.indices) {
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-t * 210.0)
                val body = sin(2.0 * PI * baseFreq * t) * 0.65 +
                    sin(2.0 * PI * (baseFreq * 2.42) * t) * 0.35
                samples[i] = (body * env * Short.MAX_VALUE * 0.24).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            samples
        }
    }

    /**
     * Tactile brushed-metal switch snap when toggling a platform shield or lockdown.
     */
    fun playShieldSnap(locked: Boolean) {
        if (!enabled) return
        playSamplesAsync {
            val durSec = if (locked) 0.14 else 0.09
            val samples = ShortArray((SAMPLE_RATE * durSec).toInt())
            val f1 = if (locked) 210.0 else 440.0
            val f2 = if (locked) 315.0 else 660.0
            for (i in samples.indices) {
                val t = i.toDouble() / SAMPLE_RATE
                val env = exp(-t * if (locked) 32.0 else 48.0)
                val wave = sin(2.0 * PI * f1 * t) * 0.65 + sin(2.0 * PI * f2 * t) * 0.35
                samples[i] = (wave * env * Short.MAX_VALUE * 0.30).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            samples
        }
    }

    /**
     * Deep resonant bronze detent + warm sub-harmonic when engaging timed Focus Lockdown from the Dial.
     */
    fun playLockdownEngaged() {
        if (!enabled) return
        playSamplesAsync {
            val durSec = 0.42
            val samples = ShortArray((SAMPLE_RATE * durSec).toInt())
            for (i in samples.indices) {
                val t = i.toDouble() / SAMPLE_RATE
                val attack = (t / 0.008).coerceAtMost(1.0)
                val env = attack * exp(-t * 7.5)
                val wave = sin(2.0 * PI * 196.0 * t) * 0.55 +
                    sin(2.0 * PI * 293.66 * t) * 0.30 +
                    sin(2.0 * PI * 392.0 * t) * 0.15
                samples[i] = (wave * env * Short.MAX_VALUE * 0.36).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            samples
        }
    }

    /**
     * Warm ascending dual-tone metallic resonance when banking unused minutes into Time Vault.
     */
    fun playVaultDeposit() {
        if (!enabled) return
        playSamplesAsync {
            val notes = listOf(523.25 to 0.0, 783.99 to 0.095) // C5 -> G5
            synthesizeChimeSequence(notes = notes, totalDurationSec = 0.48, decay = 8.5, gain = 0.32)
        }
    }

    /**
     * Celebratory warm marimba/bronze major-9th arpeggio when claiming an Achievement (+15m / +20m Vault reward).
     */
    fun playAchievementClaim() {
        if (!enabled) return
        playSamplesAsync {
            // C5 -> E5 -> G5 -> D6 warm luxury chime
            val notes = listOf(
                523.25 to 0.0,
                659.25 to 0.075,
                783.99 to 0.15,
                1174.66 to 0.23
            )
            synthesizeChimeSequence(notes = notes, totalDurationSec = 0.78, decay = 6.2, gain = 0.30)
        }
    }

    /**
     * Shimmering crystalline chord when forging an ultra-expensive Streak Freeze.
     */
    fun playFreezeForged() {
        if (!enabled) return
        playSamplesAsync {
            // E5 -> B5 -> E6 -> G#6 glassy shimmer
            val notes = listOf(
                659.25 to 0.0,
                987.77 to 0.07,
                1318.51 to 0.14,
                1661.22 to 0.21
            )
            synthesizeChimeSequence(notes = notes, totalDurationSec = 0.82, decay = 5.5, gain = 0.26)
        }
    }

    private fun synthesizeChimeSequence(
        notes: List<Pair<Double, Double>>,
        totalDurationSec: Double,
        decay: Double,
        gain: Double
    ): ShortArray {
        val totalSamples = (SAMPLE_RATE * totalDurationSec).toInt()
        val buffer = DoubleArray(totalSamples)
        for ((freq, offsetSec) in notes) {
            val startIdx = (offsetSec * SAMPLE_RATE).toInt()
            for (i in startIdx until totalSamples) {
                val t = (i - startIdx).toDouble() / SAMPLE_RATE
                val attack = (t / 0.006).coerceAtMost(1.0)
                val env = attack * exp(-t * decay)
                val harmonic = sin(2.0 * PI * freq * t) * 0.72 +
                    sin(2.0 * PI * (freq * 2.0) * t) * 0.20 +
                    sin(2.0 * PI * (freq * 3.0) * t) * 0.08
                buffer[i] += harmonic * env
            }
        }
        val out = ShortArray(totalSamples)
        for (i in out.indices) {
            val scaled = (buffer[i] * Short.MAX_VALUE * gain).toInt()
            out[i] = scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun playSamplesAsync(producer: () -> ShortArray) {
        audioExecutor.execute {
            var track: AudioTrack? = null
            try {
                val pcm = producer()
                if (pcm.isEmpty()) return@execute
                val byteLength = pcm.size * 2
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(byteLength)
                    .build()

                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    val sleepMs = ((pcm.size.toDouble() / SAMPLE_RATE) * 1000.0).toLong() + 30L
                    Thread.sleep(sleepMs)
                }
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) {
                    Log.w("AccessSoundEngine", "Audio playback skipped: ${e.message}")
                }
            } finally {
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Exception) {
                }
            }
        }
    }
}
