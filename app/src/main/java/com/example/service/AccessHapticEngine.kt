package com.example.service

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Hardware-aware watch-like tactile haptic engine for Access.
 *
 * Uses Android's [VibrationEffect.Composition] mechanical primitives on API 30+/31+
 * (escapement ticks, dual-stage toggle snaps, vault-bolt thuds, ascending reward pulses)
 * and degrades gracefully to tuned one-shot waveforms or predefined effects on older devices.
 * All calls are fail-safe on devices or emulators without a vibrator motor.
 */
object AccessHapticEngine {

    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var vibrator: Vibrator? = null

    @Volatile
    private var hasTickPrimitive: Boolean = false

    @Volatile
    private var hasLowTickPrimitive: Boolean = false

    @Volatile
    private var hasClickPrimitive: Boolean = false

    @Volatile
    private var hasThudPrimitive: Boolean = false

    @Volatile
    private var hasQuickRiseFall: Boolean = false

    fun init(context: Context) {
        if (vibrator != null) return
        runCatching {
            val appCtx = context.applicationContext
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vib != null && vib.hasVibrator()) {
                vibrator = vib
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    hasTickPrimitive = vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)
                    hasClickPrimitive = vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)
                    hasQuickRiseFall = vib.areAllPrimitivesSupported(
                        VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
                        VibrationEffect.Composition.PRIMITIVE_QUICK_FALL
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    hasLowTickPrimitive = vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
                    hasThudPrimitive = vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD)
                }
            }
        }
    }

    /**
     * Ultra-crisp watch escapement micro-tick for radial dial detents, 24h chart scrubbing,
     * and intensity orbs. Scales subtly with [normalizedPos] in 0f..1f.
     */
    fun dialDetent(normalizedPos: Float = 0.5f) {
        if (!enabled) return
        val vib = vibrator ?: return
        val pos = normalizedPos.coerceIn(0f, 1f)
        val scale = 0.36f + pos * 0.48f
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTickPrimitive -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    val amp = (55 + (pos * 75)).toInt().coerceIn(40, 140)
                    vib.vibrate(VibrationEffect.createOneShot(10L, amp))
                }
                else -> {
                    @Suppress("DEPRECATION")
                    vib.vibrate(10L)
                }
            }
        }
    }

    /**
     * Light mechanical detent for bottom nav tabs, segmented controls, and date scroller.
     */
    fun tabSelect() {
        if (!enabled) return
        val vib = vibrator ?: return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLowTickPrimitive -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.52f)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTickPrimitive -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.42f)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    vib.vibrate(VibrationEffect.createOneShot(10L, 65))
                }
                else -> {
                    @Suppress("DEPRECATION")
                    vib.vibrate(10L)
                }
            }
        }
    }

    /**
     * Gentle tactile click for standard pills, chips, and steppers.
     */
    fun tapLight() {
        if (!enabled) return
        val vib = vibrator ?: return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasClickPrimitive -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.45f)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    vib.vibrate(VibrationEffect.createOneShot(12L, 80))
                }
                else -> {
                    @Suppress("DEPRECATION")
                    vib.vibrate(12L)
                }
            }
        }
    }

    /**
     * Dual-stage mechanical switch snap: crisp rise + click when engaging, clean drop when releasing.
     */
    fun toggleSnap(engaged: Boolean) {
        if (!enabled) return
        val vib = vibrator ?: return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasQuickRiseFall && hasClickPrimitive -> {
                    val effect = if (engaged) {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.55f)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.72f, 18)
                            .compose()
                    } else {
                        VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.50f)
                            .compose()
                    }
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    vib.vibrate(
                        VibrationEffect.createPredefined(
                            if (engaged) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK
                        )
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    vib.vibrate(VibrationEffect.createOneShot(if (engaged) 18L else 12L, if (engaged) 130 else 80))
                }
                else -> {
                    @Suppress("DEPRECATION")
                    vib.vibrate(if (engaged) 18L else 12L)
                }
            }
        }
    }

    /**
     * Weighted vault-bolt lock signature for Focus Lockdown confirm and Strict Lock-In scheduling.
     */
    fun lockEngaged() {
        if (!enabled) return
        val vib = vibrator ?: return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasThudPrimitive && hasClickPrimitive -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.85f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.80f, 40)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasQuickRiseFall && hasClickPrimitive -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.78f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.88f, 36)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    vib.vibrate(
                        VibrationEffect.createWaveform(
                            longArrayOf(0L, 26L, 38L, 18L),
                            intArrayOf(0, 180, 0, 140),
                            -1
                        )
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    vib.vibrate(longArrayOf(0L, 26L, 38L, 18L), -1)
                }
            }
        }
    }

    /**
     * Ascending double-pulse when banking or unlocking Time Vault minutes.
     */
    fun vaultDeposit() {
        if (!enabled) return
        val vib = vibrator ?: return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTickPrimitive && hasQuickRiseFall -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.50f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.72f, 32)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    vib.vibrate(
                        VibrationEffect.createWaveform(
                            longArrayOf(0L, 14L, 36L, 20L),
                            intArrayOf(0, 95, 0, 155),
                            -1
                        )
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    vib.vibrate(longArrayOf(0L, 14L, 36L, 20L), -1)
                }
            }
        }
    }

    /**
     * Ascending triple celebration pulse for Achievement claims and Streak Freeze forging.
     */
    fun rewardClaim() {
        if (!enabled) return
        val vib = vibrator ?: return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTickPrimitive && hasQuickRiseFall && hasClickPrimitive -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.45f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.68f, 35)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.90f, 45)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    vib.vibrate(
                        VibrationEffect.createWaveform(
                            longArrayOf(0L, 12L, 32L, 16L, 38L, 24L),
                            intArrayOf(0, 85, 0, 130, 0, 190),
                            -1
                        )
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    vib.vibrate(longArrayOf(0L, 12L, 32L, 16L, 38L, 24L), -1)
                }
            }
        }
    }

    /**
     * Crisp double micro-tick caution for invalid actions or 2x Impulse Borrow warning.
     */
    fun softError() {
        if (!enabled) return
        val vib = vibrator ?: return
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLowTickPrimitive -> {
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.72f)
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.62f, 48)
                        .compose()
                    vib.vibrate(effect)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    vib.vibrate(
                        VibrationEffect.createWaveform(
                            longArrayOf(0L, 16L, 48L, 16L),
                            intArrayOf(0, 125, 0, 110),
                            -1
                        )
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    vib.vibrate(longArrayOf(0L, 16L, 48L, 16L), -1)
                }
            }
        }
    }
}
