package com.example.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.graphics.Outline
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.domain.AccessRepository
import com.example.ui.components.platformBrandDrawableRes
import java.util.Locale

/**
 * High-craft system overlay renderer for Access's Scroll Shield.
 *
 * Uses Access's exact Warm Matte Daylight and Nocturnal Smoked Basalt palettes,
 * bundled Plus Jakarta Sans + JetBrains Mono typography, subtle '+' dot-matrix
 * texture, terracotta ambient glow, breathing shield crest, spring press-scale
 * touch physics, and smooth entrance/exit choreography.
 */
internal class ShieldOverlayRenderer(private val context: Context) {

    private val sansTypeface: Typeface = try {
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
            ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
    } catch (_: Exception) {
        Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val sansMedium: Typeface = try {
        Typeface.create(sansTypeface, Typeface.BOLD)
    } catch (_: Exception) {
        Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val monoTypeface: Typeface = try {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    } catch (_: Exception) {
        Typeface.MONOSPACE
    }

    data class OverlayPalette(
        val isDark: Boolean,
        val scrim: Int,
        val cardBg: Int,
        val cardBorder: Int,
        val cardTopHighlight: Int,
        val softSurface: Int,
        val espresso: Int,
        val taupe: Int,
        val stone: Int,
        val terracotta: Int,
        val terracottaTint: Int,
        val onTerracotta: Int,
        val pillBg: Int,
        val pillFg: Int,
        val dotMatrix: Int
    )

    private fun palette(isDark: Boolean): OverlayPalette = if (isDark) {
        OverlayPalette(
            isDark = true,
            scrim = Color.parseColor("#D912100E"),
            cardBg = Color.parseColor("#1C1917"),
            cardBorder = Color.parseColor("#2A2522"),
            cardTopHighlight = Color.parseColor("#3D3531"),
            softSurface = Color.parseColor("#262220"),
            espresso = Color.parseColor("#F3EFEA"),
            taupe = Color.parseColor("#9C8F88"),
            stone = Color.parseColor("#5E544F"),
            terracotta = Color.parseColor("#C86D5B"),
            terracottaTint = Color.parseColor("#2AC86D5B"),
            onTerracotta = Color.parseColor("#12100E"),
            pillBg = Color.parseColor("#F3EFEA"),
            pillFg = Color.parseColor("#12100E"),
            dotMatrix = Color.parseColor("#12F3EFEA")
        )
    } else {
        OverlayPalette(
            isDark = false,
            scrim = Color.parseColor("#B52B1B16"),
            cardBg = Color.parseColor("#FFFFFF"),
            cardBorder = Color.parseColor("#E6E6E5"),
            cardTopHighlight = Color.TRANSPARENT,
            softSurface = Color.parseColor("#F3F2F0"),
            espresso = Color.parseColor("#2B1B16"),
            taupe = Color.parseColor("#6B5B53"),
            stone = Color.parseColor("#BBACA7"),
            terracotta = Color.parseColor("#AC5F4F"),
            terracottaTint = Color.parseColor("#24AC5F4F"),
            onTerracotta = Color.parseColor("#FFFFFF"),
            pillBg = Color.parseColor("#020202"),
            pillFg = Color.parseColor("#FFFFFF"),
            dotMatrix = Color.parseColor("#102B1B16")
        )
    }

    /**
     * Wraps a rendered overlay root with its animated card & pulse handle for smooth exit choreography.
     */
    class ActiveOverlayHandle(
        val rootView: View,
        private val cardView: View,
        private val pulseAnimator: ValueAnimator?
    ) {
        private var dismissing = false
        private var entranceAnimatorSet: AnimatorSet? = null

        fun playEntrance() {
            rootView.alpha = 0f
            cardView.alpha = 0f
            cardView.scaleX = 0.92f
            cardView.scaleY = 0.92f
            cardView.translationY = cardView.resources.displayMetrics.density * 34f

            val easeOut = PathInterpolator(0.20f, 1.0f, 0.32f, 1.0f)

            val scrimIn = ObjectAnimator.ofFloat(rootView, View.ALPHA, 0f, 1f).apply {
                duration = 210L
                interpolator = DecelerateInterpolator()
            }
            val cardAlpha = ObjectAnimator.ofFloat(cardView, View.ALPHA, 0f, 1f).apply {
                duration = 240L
                interpolator = DecelerateInterpolator()
            }
            val cardScaleX = ObjectAnimator.ofFloat(cardView, View.SCALE_X, 0.92f, 1f).apply {
                duration = 310L
                interpolator = easeOut
            }
            val cardScaleY = ObjectAnimator.ofFloat(cardView, View.SCALE_Y, 0.92f, 1f).apply {
                duration = 310L
                interpolator = easeOut
            }
            val cardLift = ObjectAnimator.ofFloat(cardView, View.TRANSLATION_Y, cardView.translationY, 0f).apply {
                duration = 310L
                interpolator = easeOut
            }

            entranceAnimatorSet = AnimatorSet().apply {
                playTogether(scrimIn, cardAlpha, cardScaleX, cardScaleY, cardLift)
                start()
            }
            pulseAnimator?.start()
        }

        fun playExit(animate: Boolean, onFinished: () -> Unit) {
            if (dismissing) return
            dismissing = true
            entranceAnimatorSet?.cancel()
            entranceAnimatorSet = null
            pulseAnimator?.cancel()
            if (!animate) {
                onFinished()
                return
            }
            val dropPx = cardView.resources.displayMetrics.density * 20f
            val easeIn = AccelerateInterpolator(1.2f)
            val scrimOut = ObjectAnimator.ofFloat(rootView, View.ALPHA, rootView.alpha, 0f).apply {
                duration = 165L
                interpolator = easeIn
            }
            val cardScaleX = ObjectAnimator.ofFloat(cardView, View.SCALE_X, cardView.scaleX, 0.95f).apply {
                duration = 165L
                interpolator = easeIn
            }
            val cardScaleY = ObjectAnimator.ofFloat(cardView, View.SCALE_Y, cardView.scaleY, 0.95f).apply {
                duration = 165L
                interpolator = easeIn
            }
            val cardDrop = ObjectAnimator.ofFloat(cardView, View.TRANSLATION_Y, cardView.translationY, dropPx).apply {
                duration = 165L
                interpolator = easeIn
            }
            AnimatorSet().apply {
                playTogether(scrimOut, cardScaleX, cardScaleY, cardDrop)
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        onFinished()
                    }
                    override fun onAnimationCancel(animation: Animator) {
                        onFinished()
                    }
                })
                start()
            }
        }
    }

    fun buildWindowLayoutParams(): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) WindowManager.LayoutParams.FLAG_BLUR_BEHIND else 0)

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurBehindRadius = dp(18)
            }
        }
    }

    fun buildImpulseBorrowOverlay(
        platformPackageName: String? = null,
        platformName: String,
        vaultBalance: Int,
        dialLockdownActive: Boolean,
        isDark: Boolean,
        onStayFocused: () -> Unit,
        onBorrowMinutes: (Int) -> Unit
    ): ActiveOverlayHandle {
        val p = palette(isDark)
        val (root, card, pulse) = createBaseShell(
            p = p,
            platformPackageName = platformPackageName,
            badgeText = if (dialLockdownActive) "FOCUS LOCKDOWN ACTIVE" else "2× VAULT INTEREST",
            rightTelemetry = "VAULT: ${vaultBalance}M",
            titleText = "$platformName Paused",
            subtitleText = if (dialLockdownActive) {
                "Focus Lockdown is active right now. Finish the session or cancel on Shield to unlock Vault access."
            } else {
                "Your scheduled window is closed. Borrow up to 15m from your Time Vault at 2× cost, or return to focus."
            },
            showDotMatrix = dialLockdownActive,
            onBackPressed = onStayFocused
        )

        if (!dialLockdownActive) {
            val options = listOf(2, 5, 10, 15)
            val row1 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(10))
            }
            val row2 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(18))
            }

            options.forEachIndexed { idx, mins ->
                val cost = mins * AccessRepository.IMPULSE_INTEREST_MULTIPLIER
                val affordable = vaultBalance >= cost

                val tile = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    minimumHeight = dp(66)
                    setPadding(dp(12), dp(13), dp(12), dp(13))
                    background = GradientDrawable().apply {
                        setColor(p.softSurface)
                        cornerRadius = dp(18).toFloat()
                        if (affordable) {
                            setStroke(dp(1), Color.argb(120, Color.red(p.terracotta), Color.green(p.terracotta), Color.blue(p.terracotta)))
                        }
                    }
                    alpha = if (affordable) 1f else 0.42f
                    isClickable = true
                    isFocusable = true
                    attachTactilePressPhysics(this, pressedScale = 0.955f)
                    setOnClickListener {
                        if (affordable) {
                            onBorrowMinutes(mins)
                        } else {
                            AccessHapticEngine.softError()
                        }
                    }
                }

                tile.addView(TextView(context).apply {
                    text = "+${mins} min"
                    setTextColor(p.espresso)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                    typeface = sansMedium
                    gravity = Gravity.CENTER
                })
                tile.addView(TextView(context).apply {
                    text = "−${cost}M VAULT"
                    setTextColor(if (affordable) p.terracotta else p.taupe)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    typeface = monoTypeface
                    letterSpacing = 0.04f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(3), 0, 0)
                })

                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx % 2 == 0) rightMargin = dp(10)
                }
                if (idx < 2) row1.addView(tile, lp) else row2.addView(tile, lp)
            }

            card.addView(row1)
            card.addView(row2)

            if (vaultBalance < 4) {
                card.addView(TextView(context).apply {
                    text = "NEED AT LEAST 4M IN VAULT TO BORROW 2M AT 2× COST"
                    setTextColor(p.taupe)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    typeface = monoTypeface
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, dp(14))
                })
            }
        } else {
            val lockedNote = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                background = GradientDrawable().apply {
                    setColor(p.softSurface)
                    cornerRadius = dp(18).toFloat()
                }
            }
            lockedNote.addView(TextView(context).apply {
                text = "Vault borrowing is disabled while Focus Lockdown is active."
                setTextColor(p.espresso)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = sansTypeface
            })
            card.addView(
                lockedNote,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(18) }
            )
        }

        card.addView(
            buildPrimaryCapsuleButton(
                p = p,
                label = "Stay Focused",
                onClick = onStayFocused
            )
        )

        return ActiveOverlayHandle(root, card, pulse)
    }

    fun buildStrictDayOverlay(
        platformPackageName: String? = null,
        platformName: String,
        periodLabel: String,
        isDark: Boolean,
        onReturnHome: () -> Unit
    ): ActiveOverlayHandle {
        val p = palette(isDark)
        val (root, card, pulse) = createBaseShell(
            p = p,
            platformPackageName = platformPackageName,
            badgeText = "STRICT LOCK-IN • ${periodLabel.uppercase(Locale.US)}",
            rightTelemetry = "+20M REWARD",
            titleText = "$platformName Locked",
            subtitleText = "Your 15m shared allowance is complete for today. Time Vault withdrawals stay locked during Strict Days.",
            showDotMatrix = true,
            onBackPressed = onReturnHome
        )

        card.addView(
            buildPrimaryCapsuleButton(
                p = p,
                label = "Return Home",
                onClick = onReturnHome
            )
        )

        return ActiveOverlayHandle(root, card, pulse)
    }

    fun buildEarnedBreakOverlay(
        platformPackageName: String? = null,
        platformName: String,
        badgeText: String,
        titleText: String,
        messageText: String,
        focusMinutes: Int,
        isDark: Boolean,
        onTakeBreak: () -> Unit,
        onStayFocused: () -> Unit
    ): ActiveOverlayHandle {
        val base = palette(isDark)
        val sage = if (isDark) Color.parseColor("#8AA895") else Color.parseColor("#758F7E")
        val sageTint = if (isDark) Color.parseColor("#2A8AA895") else Color.parseColor("#22758F7E")
        // Reuse the exact Access shell, swapping only the accent to calm Sage for Earned Break
        val p = base.copy(terracotta = sage, terracottaTint = sageTint)
        val focusLabel = if (focusMinutes >= 60) "${focusMinutes / 60}h ${focusMinutes % 60}m FOCUS" else "${focusMinutes}m FOCUS"

        val (root, card, pulse) = createBaseShell(
            p = p,
            platformPackageName = platformPackageName,
            badgeText = badgeText,
            rightTelemetry = focusLabel,
            titleText = "$titleText • $platformName",
            subtitleText = messageText,
            gaugeProgress = 1f,
            showDotMatrix = true,
            onBackPressed = onTakeBreak
        )

        card.addView(
            buildPrimaryCapsuleButton(
                p = p,
                label = "Enjoy Break (Not Counted)",
                onClick = onTakeBreak
            )
        )

        val secondaryBtn = TextView(context).apply {
            text = "Stay Focused Instead"
            setTextColor(p.taupe)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = sansMedium
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(16), dp(12), dp(16), dp(6))
            isClickable = true
            isFocusable = true
            attachTactilePressPhysics(this, pressedScale = 0.96f)
            setOnClickListener {
                AccessHapticEngine.tapLight()
                onStayFocused()
            }
        }
        card.addView(
            secondaryBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        )

        return ActiveOverlayHandle(root, card, pulse)
    }

    fun buildNeuralGuardOverlay(
        platformPackageName: String? = null,
        platformName: String,
        riskPercent: Int,
        topDriver: String,
        vaultTimeRunning: Boolean = false,
        isDark: Boolean,
        onReturnToCalm: () -> Unit,
        onDismissFalseAlarm: () -> Unit
    ): ActiveOverlayHandle {
        val p = palette(isDark)
        val subtitle = if (vaultTimeRunning) {
            "Neural Guard paused your active Vault session — your on-device model flagged a high-urge moment driven by $topDriver."
        } else {
            "Your on-device model flagged a high-urge moment driven by $topDriver."
        }
        val (root, card, pulse) = createBaseShell(
            p = p,
            platformPackageName = platformPackageName,
            badgeText = "NEURAL AUTO-GUARD • TOP PRIORITY",
            rightTelemetry = "${riskPercent}% URGE RISK",
            titleText = "$platformName Paused",
            subtitleText = subtitle,
            gaugeProgress = (riskPercent / 100f).coerceIn(0.05f, 1f),
            showDotMatrix = true,
            onBackPressed = onReturnToCalm
        )

        card.addView(
            buildPrimaryCapsuleButton(
                p = p,
                label = "Return to Calm",
                onClick = onReturnToCalm
            )
        )

        val secondaryBtn = TextView(context).apply {
            text = "Not an urge • Continue"
            setTextColor(p.taupe)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = sansMedium
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(16), dp(12), dp(16), dp(6))
            isClickable = true
            isFocusable = true
            attachTactilePressPhysics(this, pressedScale = 0.96f)
            setOnClickListener {
                AccessHapticEngine.tapLight()
                onDismissFalseAlarm()
            }
        }
        card.addView(
            secondaryBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        )

        return ActiveOverlayHandle(root, card, pulse)
    }

    private fun createBaseShell(
        p: OverlayPalette,
        platformPackageName: String? = null,
        badgeText: String,
        rightTelemetry: String,
        titleText: String,
        subtitleText: String,
        showDotMatrix: Boolean,
        gaugeProgress: Float? = null,
        onBackPressed: () -> Unit
    ): Triple<FrameLayout, LinearLayout, ValueAnimator> {
        val root = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
                if (event?.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    onBackPressed()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(p.scrim)
            setPadding(dp(20), dp(28), dp(20), dp(28))
            isFocusableInTouchMode = true
            requestFocus()
        }

        val card = AccessOverlayCardLayout(context, p, showDotMatrix).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(22), dp(24), dp(24))
            elevation = dp(18).toFloat()
        }

        // Top telemetry row: accent capsule pill + right mono status
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badgePill = TextView(context).apply {
            text = badgeText
            setTextColor(p.terracotta)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = monoTypeface
            letterSpacing = 0.05f
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(p.terracottaTint)
                cornerRadius = dp(999).toFloat()
            }
            maxLines = 1
        }
        val spacer = View(context)
        val rightLabel = TextView(context).apply {
            text = rightTelemetry
            setTextColor(p.taupe)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = monoTypeface
            letterSpacing = 0.04f
            maxLines = 1
        }
        topRow.addView(badgePill)
        topRow.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        topRow.addView(rightLabel)
        card.addView(
            topRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(18) }
        )

        // Official platform brand logo framed inside a breathing terracotta halo (or Access shield crest)
        val hasBrandDrawable = !platformPackageName.isNullOrBlank() &&
            ContextCompat.getDrawable(context, platformBrandDrawableRes(platformPackageName)) != null
        val emblem = AccessShieldEmblemView(context, p, drawShieldCrest = !hasBrandDrawable)
        val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2_400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                emblem.pulseProgress = anim.animatedValue as Float
                emblem.invalidate()
            }
        }
        val emblemFrame = FrameLayout(context).apply {
            addView(
                emblem,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            if (!platformPackageName.isNullOrBlank()) {
                val brandDrawable = ContextCompat.getDrawable(
                    context,
                    platformBrandDrawableRes(platformPackageName)
                )
                if (brandDrawable != null) {
                    val iconRadius = dp(10).toFloat()
                    val brandIcon = ImageView(context).apply {
                        setImageDrawable(brandDrawable)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        outlineProvider = object : ViewOutlineProvider() {
                            override fun getOutline(view: View, outline: Outline) {
                                outline.setRoundRect(0, 0, view.width, view.height, iconRadius)
                            }
                        }
                        clipToOutline = true
                    }
                    addView(
                        brandIcon,
                        FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
                    )
                }
            }
        }
        val emblemRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        emblemRow.addView(emblemFrame, LinearLayout.LayoutParams(dp(50), dp(50)))

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        titleCol.addView(TextView(context).apply {
            text = titleText
            setTextColor(p.espresso)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21.5f)
            typeface = sansMedium
            letterSpacing = -0.02f
        })
        titleCol.addView(TextView(context).apply {
            text = "ACCESS SCROLL SHIELD"
            setTextColor(p.taupe)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = monoTypeface
            letterSpacing = 0.06f
            setPadding(0, dp(2), 0, 0)
        })
        emblemRow.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(
            emblemRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        )

        // Concise calm subtitle
        card.addView(TextView(context).apply {
            text = subtitleText
            setTextColor(p.taupe)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = sansTypeface
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, 0, 0, dp(if (gaugeProgress != null) 12 else 18))
        })

        // Optional precision segmented telemetry gauge (Neural risk % or Earned Break calm bar)
        if (gaugeProgress != null) {
            card.addView(
                OverlaySegmentedGaugeView(context, p, gaugeProgress),
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(7)
                ).apply { bottomMargin = dp(18) }
            )
        }

        // Clamp card width on tablets/foldables to 440dp max
        val maxCardWidth = minOf(
            context.resources.displayMetrics.widthPixels - dp(40),
            dp(440)
        )
        root.addView(
            card,
            FrameLayout.LayoutParams(
                maxCardWidth,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        return Triple(root, card, pulseAnimator)
    }

    private fun buildPrimaryCapsuleButton(
        p: OverlayPalette,
        label: String,
        onClick: () -> Unit
    ): View {
        val btn = TextView(context).apply {
            text = label
            setTextColor(p.pillFg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = sansMedium
            gravity = Gravity.CENTER
            minimumHeight = dp(54)
            setPadding(dp(20), dp(15), dp(20), dp(15))
            background = GradientDrawable().apply {
                setColor(p.pillBg)
                cornerRadius = dp(999).toFloat()
            }
            isClickable = true
            isFocusable = true
            attachTactilePressPhysics(this, pressedScale = 0.965f)
            setOnClickListener { onClick() }
        }
        btn.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        return btn
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTactilePressPhysics(view: View, pressedScale: Float) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .setDuration(90L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(150L)
                        .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
                        .start()
                }
            }
            false
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    /**
     * Custom card container drawing Access's exact BentoCard aesthetics:
     * 28dp rounded surface, subtle '+' dot-matrix grid texture, soft ambient terracotta glow,
     * and dark-mode specular top-edge highlight rim.
     */
    private class AccessOverlayCardLayout(
        context: Context,
        private val palette: OverlayPalette,
        private val showDotMatrix: Boolean
    ) : LinearLayout(context) {

        private val density = context.resources.displayMetrics.density
        private val cornerRadius = 28f * density
        private val rect = RectF()
        private val clipPath = Path()

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.cardBg
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.cardBorder
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }
        private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.cardTopHighlight
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(
                if (palette.isDark) 115 else 95,
                Color.red(palette.terracotta),
                Color.green(palette.terracotta),
                Color.blue(palette.terracotta)
            )
            style = Paint.Style.STROKE
            strokeWidth = 1.15f * density
            strokeCap = Paint.Cap.ROUND
        }
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(if (palette.isDark) 10 else 8, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val arcRect = RectF()

        init {
            setWillNotDraw(false)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            rect.set(0.5f * density, 0.5f * density, w - 0.5f * density, h - 0.5f * density)
            clipPath.reset()
            clipPath.addRoundRect(rect, cornerRadius, cornerRadius, Path.Direction.CW)

            val glowAlpha = if (palette.isDark) 38 else 24
            val glowColor = Color.argb(
                glowAlpha,
                Color.red(palette.terracotta),
                Color.green(palette.terracotta),
                Color.blue(palette.terracotta)
            )
            glowPaint.shader = RadialGradient(
                w * 0.22f,
                h * 0.14f,
                maxOf(w, 1) * 0.65f,
                intArrayOf(glowColor, Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun onDraw(canvas: Canvas) {
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)
            canvas.drawRect(rect, glowPaint)

            if (showDotMatrix) {
                // Machined subtle diagonal sapphire glass lines instead of noisy '+' wallpaper
                val step = 16f * density
                var x = -height.toFloat()
                while (x < width + height) {
                    canvas.drawLine(x, 0f, x + height * 0.55f, height.toFloat(), sheenPaint)
                    x += step
                }
            }
            canvas.restore()

            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)

            // Curved aerospace corner registration arcs hugging the 28dp rounded perimeter
            val pad = 5.5f * density
            val r = (cornerRadius - pad).coerceAtLeast(6f * density)
            val d = r * 2f
            arcRect.set(pad, pad, pad + d, pad + d)
            canvas.drawArc(arcRect, 192f, 60f, false, arcPaint)
            arcRect.set(width - pad - d, pad, width - pad, pad + d)
            canvas.drawArc(arcRect, 286f, 60f, false, arcPaint)
            arcRect.set(width - pad - d, height - pad - d, width - pad, height - pad)
            canvas.drawArc(arcRect, 12f, 60f, false, arcPaint)
            arcRect.set(pad, height - pad - d, pad + d, height - pad)
            canvas.drawArc(arcRect, 106f, 60f, false, arcPaint)

            if (palette.isDark) {
                canvas.drawLine(
                    cornerRadius,
                    0.8f * density,
                    width - cornerRadius,
                    0.8f * density,
                    highlightPaint
                )
            }
        }
    }

    /**
     * 20-segment precision gauge view matching Compose SegmentedGaugeBar inside system overlays.
     */
    private class OverlaySegmentedGaugeView(
        context: Context,
        private val palette: OverlayPalette,
        private val progress: Float
    ) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.terracotta
            style = Paint.Style.FILL
        }
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.softSurface
            style = Paint.Style.FILL
        }
        private val segRect = RectF()

        override fun onDraw(canvas: Canvas) {
            val segments = 20
            val gap = 2.5f * density
            val segW = ((width - gap * (segments - 1)) / segments).coerceAtLeast(1f)
            val filled = (progress.coerceIn(0f, 1f) * segments).toInt()
            val cr = 1.8f * density
            for (i in 0 until segments) {
                val x = i * (segW + gap)
                segRect.set(x, 0f, x + segW, height.toFloat())
                canvas.drawRoundRect(segRect, cr, cr, if (i < filled) activePaint else trackPaint)
            }
        }
    }

    /**
     * Machined tactile shield emblem with breathing concentric sonar halo and 16 precision ticks.
     */
    private class AccessShieldEmblemView(
        context: Context,
        private val palette: OverlayPalette,
        private val drawShieldCrest: Boolean = true
    ) : View(context) {

        var pulseProgress: Float = 0f

        private val density = context.resources.displayMetrics.density
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
        }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(
                90,
                Color.red(palette.terracotta),
                Color.green(palette.terracotta),
                Color.blue(palette.terracotta)
            )
            style = Paint.Style.STROKE
            strokeWidth = 0.9f * density
            strokeCap = Paint.Cap.ROUND
        }
        private val innerCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.softSurface
            style = Paint.Style.FILL
        }
        private val shieldStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.terracotta
            style = Paint.Style.STROKE
            strokeWidth = 2.1f * density
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        private val shieldFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.terracottaTint
            style = Paint.Style.FILL
        }
        private val shieldPath = Path()

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val maxR = minOf(cx, cy)

            // Breathing concentric sonar ring
            val haloAlpha = ((1f - pulseProgress) * 140f).toInt().coerceIn(0, 140)
            ringPaint.color = Color.argb(
                haloAlpha,
                Color.red(palette.terracotta),
                Color.green(palette.terracotta),
                Color.blue(palette.terracotta)
            )
            val haloR = maxR * (0.76f + pulseProgress * 0.22f)
            canvas.drawCircle(cx, cy, haloR, ringPaint)

            // 16 fine calibrated bezel ticks around the emblem rim
            for (i in 0 until 16) {
                val rad = Math.toRadians(i * 22.5)
                val rIn = maxR * (if (i % 4 == 0) 0.78f else 0.83f)
                val rOut = maxR * 0.91f
                canvas.drawLine(
                    cx + (Math.cos(rad) * rIn).toFloat(),
                    cy + (Math.sin(rad) * rIn).toFloat(),
                    cx + (Math.cos(rad) * rOut).toFloat(),
                    cy + (Math.sin(rad) * rOut).toFloat(),
                    tickPaint
                )
            }

            // Inner warm circle
            canvas.drawCircle(cx, cy, maxR * 0.72f, innerCirclePaint)

            if (!drawShieldCrest) return

            // Minimal geometric shield crest when no platform brand icon is shown
            val w = maxR * 0.44f
            val h = maxR * 0.50f
            shieldPath.reset()
            shieldPath.moveTo(cx, cy - h)
            shieldPath.lineTo(cx + w, cy - h * 0.56f)
            shieldPath.lineTo(cx + w * 0.92f, cy + h * 0.14f)
            shieldPath.quadTo(cx + w * 0.75f, cy + h * 0.72f, cx, cy + h)
            shieldPath.quadTo(cx - w * 0.75f, cy + h * 0.72f, cx - w * 0.92f, cy + h * 0.14f)
            shieldPath.lineTo(cx - w, cy - h * 0.56f)
            shieldPath.close()

            canvas.drawPath(shieldPath, shieldFill)
            canvas.drawPath(shieldPath, shieldStroke)
        }
    }
}
