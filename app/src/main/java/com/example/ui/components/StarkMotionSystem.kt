package com.example.ui.components

import android.animation.ValueAnimator
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.ui.theme.WarmAlabaster
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Calibrated physics springs & easing curves grounded in tactile precision mechanics
 * (easings.net / Apple HIG motion / Compose spring damping specs).
 */
object StarkMotionSpecs {
    /** Crisp mechanical detent for micro-pills, toggles, and active badges. */
    val DetentSpring = spring<Float>(dampingRatio = 0.72f, stiffness = 520f)

    /** Smooth zero-overshoot glide for directional tab switches and drawers. */
    val GlideSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 380f)
    val GlideIntOffsetSpring = spring<IntOffset>(dampingRatio = 0.86f, stiffness = 380f)

    /** Weighted analog needle settle for radial reticles, gauges, and hero counters. */
    val InstrumentSpring = spring<Float>(dampingRatio = 0.80f, stiffness = 280f)
    val InstrumentIntSpring = spring<Int>(dampingRatio = 0.80f, stiffness = 280f)

    /** Signature Expo-out deceleration curve for choreographed card entrances. */
    val PrecisionEaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
}

/**
 * Returns true when system Animator Duration Scale is disabled (reduced motion / accessibility).
 */
@Composable
fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f || !ValueAnimator.areAnimatorsEnabled()
        }.getOrDefault(false)
    }
}

/**
 * Choreographed micro-rise entrance (45ms stagger, Expo-out deceleration, 0.975 -> 1f scale).
 * Renders instantaneously when system reduced motion is enabled.
 */
fun Modifier.starkEntrance(
    index: Int,
    initialOffsetDp: Float = 14f
): Modifier = composed {
    val reducedMotion = rememberReducedMotion()
    if (reducedMotion) return@composed this

    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val staggerMs = (index.coerceIn(0, 8) * 45L)
        if (staggerMs > 0L) delay(staggerMs)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 440, easing = StarkMotionSpecs.PrecisionEaseOut)
        )
    }

    graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * initialOffsetDp.dp.toPx()
        val scale = 0.975f + (0.025f * p)
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Curved aerospace corner registration arcs that hug RoundedCornerShape(cornerRadius) cleanly
 * with zero corner clipping (replaces square L-brackets).
 */
fun Modifier.hudCornerBrackets(
    color: Color? = null,
    length: Dp = 8.dp,
    strokeWidth: Dp = 1.dp,
    inset: Dp = 5.dp,
    cornerRadius: Dp = 24.dp
): Modifier = composed {
    val resolvedColor = color ?: AccessTokens.colors.reticleTick
    drawWithContent {
        drawContent()
        val stroke = strokeWidth.toPx()
        val pad = inset.toPx()
        val maxR = (minOf(size.width, size.height) / 2f) - pad
        val r = (cornerRadius.toPx() - pad).coerceIn(4.dp.toPx(), maxR.coerceAtLeast(4.dp.toPx()))
        val arcSize = Size(r * 2f, r * 2f)
        val arcStyle = Stroke(width = stroke, cap = StrokeCap.Round)

        // Pill fallback (very large cornerRadius relative to height) uses subtle left/right rim ticks
        if (cornerRadius.toPx() >= size.height * 0.48f) {
            val cy = size.height / 2f
            val hTick = (size.height * 0.16f).coerceAtMost(length.toPx())
            drawLine(resolvedColor, Offset(pad + 5.dp.toPx(), cy - hTick), Offset(pad + 5.dp.toPx(), cy + hTick), stroke, StrokeCap.Round)
            drawLine(resolvedColor, Offset(size.width - pad - 5.dp.toPx(), cy - hTick), Offset(size.width - pad - 5.dp.toPx(), cy + hTick), stroke, StrokeCap.Round)
            return@drawWithContent
        }

        // Top-left
        drawArc(resolvedColor, startAngle = 192f, sweepAngle = 62f, useCenter = false, topLeft = Offset(pad, pad), size = arcSize, style = arcStyle)
        // Top-right
        drawArc(resolvedColor, startAngle = 286f, sweepAngle = 62f, useCenter = false, topLeft = Offset(size.width - pad - r * 2f, pad), size = arcSize, style = arcStyle)
        // Bottom-right
        drawArc(resolvedColor, startAngle = 12f, sweepAngle = 62f, useCenter = false, topLeft = Offset(size.width - pad - r * 2f, size.height - pad - r * 2f), size = arcSize, style = arcStyle)
        // Bottom-left
        drawArc(resolvedColor, startAngle = 106f, sweepAngle = 62f, useCenter = false, topLeft = Offset(pad, size.height - pad - r * 2f), size = arcSize, style = arcStyle)
    }
}

/**
 * Subtle ambient diagonal specular sheen that sweeps slowly across active/strict hero cards.
 */
fun Modifier.specularLightSweep(
    active: Boolean,
    tint: Color? = null,
    durationMillis: Int = 4600
): Modifier = composed {
    val reducedMotion = rememberReducedMotion()
    if (!active || reducedMotion) return@composed this

    val colors = AccessTokens.colors
    val sheenColor = tint ?: if (colors.isDark) {
        colors.espresso.copy(alpha = 0.055f)
    } else {
        colors.terracotta.copy(alpha = 0.06f)
    }
    val infinite = rememberInfiniteTransition(label = "specular_sweep")
    val phase by infinite.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)),
            repeatMode = RepeatMode.Restart
        ),
        label = "specular_phase"
    )

    drawWithContent {
        drawContent()
        val bandWidth = size.width * 0.42f
        val centerX = phase * size.width
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, sheenColor, Color.Transparent),
                start = Offset(centerX - bandWidth, 0f),
                end = Offset(centerX + bandWidth, size.height)
            )
        )
    }
}

/**
 * TODAY TAB HERO — True 3D-depth Stark Arc Reactor machined in Access's warm luxury palette.
 * Features cast drop shadow, ambient floor bloom, brushed metallic outer bezel bevel,
 * deep recessed cavity well, counter-rotating inner turbine iris, 10 sculpted radial
 * electromagnetic stator coils with wire-winding striations, volumetric glowing plasma ring,
 * smoked sapphire center glass lens (high AAA readability), and curved glass specular sheen.
 */
@Composable
fun ArcReactorCoreHero(
    progress: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 274.dp,
    isActiveMode: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = AccessTokens.colors
    val reducedMotion = rememberReducedMotion()
    val clampedProgress = progress.coerceIn(0.08f, 1f)

    val animatedProgress by animateFloatAsState(
        targetValue = clampedProgress,
        animationSpec = if (reducedMotion) tween(0) else StarkMotionSpecs.InstrumentSpring,
        label = "arc_progress"
    )
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = if (reducedMotion) tween(0) else tween(450, easing = StarkMotionSpecs.PrecisionEaseOut),
        label = "arc_accent"
    )

    val turbineRot: Float
    val sheenRot: Float
    val corePulse: Float
    if (reducedMotion) {
        turbineRot = 0f
        sheenRot = 0f
        corePulse = 0.72f
    } else {
        val infinite = rememberInfiniteTransition(label = "arc_reactor_loop")
        val tRot by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(if (isActiveMode) 11000 else 28000, easing = LinearEasing)),
            label = "arc_turbine_rot"
        )
        val sRot by infinite.animateFloat(
            initialValue = 360f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(tween(36000, easing = LinearEasing)),
            label = "arc_bezel_rot"
        )
        val pulse by infinite.animateFloat(
            initialValue = 0.52f,
            targetValue = if (isActiveMode) 1.0f else 0.84f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isActiveMode) 1350 else 2900, easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)),
                repeatMode = RepeatMode.Reverse
            ),
            label = "arc_core_pulse"
        )
        turbineRot = tRot
        sheenRot = sRot
        corePulse = pulse
    }

    val isDark = colors.isDark
    val bezelLight = if (isDark) Color(0xFF4A423C) else Color(0xFF6B5D55)
    val bezelMid = if (isDark) Color(0xFF28221F) else Color(0xFF3E312B)
    val bezelDark = if (isDark) Color(0xFF14110F) else Color(0xFF211815)
    val cavityDeep = if (isDark) Color(0xFF090706) else Color(0xFF1B1412)
    val cavityWall = if (isDark) Color(0xFF1E1916) else Color(0xFF332621)
    val unlitCoil = if (isDark) Color(0xFF2E2723) else Color(0xFF473731)
    val unlitCoilEdge = if (isDark) Color(0xFF4A403A) else Color(0xFF6E5951)

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val center = Offset(cx, cy)
            val maxR = this.size.minDimension / 2f

            val outerBezelR = maxR * 0.88f
            val innerBezelR = maxR * 0.77f
            val coilOuterR = maxR * 0.74f
            val coilInnerR = maxR * 0.56f
            val plasmaRingR = maxR * 0.555f
            val centerDiscR = maxR * 0.505f

            // Layer 0: Ambient floor glow cast outward onto matte canvas
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = (if (isDark) 0.30f else 0.22f) * corePulse),
                        animatedAccent.copy(alpha = (if (isDark) 0.12f else 0.08f) * corePulse),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR * 1.06f
                ),
                radius = maxR * 1.06f,
                center = center
            )

            // Layer 1: Cast drop shadow beneath machined housing
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = if (isDark) 0.70f else 0.34f),
                        Color.Black.copy(alpha = if (isDark) 0.28f else 0.12f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy + 7.dp.toPx()),
                    radius = outerBezelR * 1.12f
                ),
                radius = outerBezelR * 1.12f,
                center = Offset(cx, cy + 7.dp.toPx())
            )

            // Layer 2: Outer brushed CNC bezel ring (3D bevel metallic sweep)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(bezelLight, bezelMid, bezelDark, bezelMid, bezelLight.copy(alpha = 0.85f)),
                    start = Offset(cx - outerBezelR, cy - outerBezelR),
                    end = Offset(cx + outerBezelR, cy + outerBezelR)
                ),
                radius = outerBezelR,
                center = center
            )
            // Outer machined chamfer rim highlight
            drawCircle(
                brush = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.08f),
                        0.32f to Color.Black.copy(alpha = 0.45f),
                        0.62f to Color.White.copy(alpha = 0.42f),
                        0.84f to Color.White.copy(alpha = 0.12f),
                        1.0f to Color.White.copy(alpha = 0.08f)
                    ),
                    center = center
                ),
                radius = outerBezelR - 1.dp.toPx(),
                center = center,
                style = Stroke(width = 1.8.dp.toPx())
            )

            // 36 recessed bezel detent ticks etched into outer chamfer
            val tickOuter = outerBezelR - 2.5.dp.toPx()
            val tickInnerBase = outerBezelR - 6.dp.toPx()
            for (i in 0 until 36) {
                val major = i % 3 == 0
                val rad = (i * 10.0 - 90.0) * (PI / 180.0)
                val rIn = if (major) tickInnerBase - 2.dp.toPx() else tickInnerBase
                drawLine(
                    color = if (major) WarmAlabaster.copy(alpha = 0.36f) else WarmAlabaster.copy(alpha = 0.14f),
                    start = Offset(cx + (cos(rad) * rIn).toFloat(), cy + (sin(rad) * rIn).toFloat()),
                    end = Offset(cx + (cos(rad) * tickOuter).toFloat(), cy + (sin(rad) * tickOuter).toFloat()),
                    strokeWidth = if (major) 1.3.dp.toPx() else 0.8.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Inner chamfer shadow step down into the reactor cavity
            drawCircle(
                color = Color.Black.copy(alpha = 0.65f),
                radius = innerBezelR + 2.dp.toPx(),
                center = center,
                style = Stroke(width = 3.dp.toPx())
            )

            // Layer 3: Deep recessed reactor cavity well
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = 0.28f * corePulse),
                        cavityWall,
                        cavityDeep
                    ),
                    center = center,
                    radius = innerBezelR
                ),
                radius = innerBezelR,
                center = center
            )

            // Layer 4: Counter-rotating recessed turbine iris blades (sits deeper than coils)
            rotate(degrees = turbineRot, pivot = center) {
                for (b in 0 until 6) {
                    val deg = b * 60f
                    rotate(degrees = deg, pivot = center) {
                        val bladePath = Path().apply {
                            moveTo(cx - 5.dp.toPx(), cy - centerDiscR)
                            lineTo(cx + 9.dp.toPx(), cy - centerDiscR)
                            lineTo(cx + 3.dp.toPx(), cy - innerBezelR + 4.dp.toPx())
                            lineTo(cx - 8.dp.toPx(), cy - innerBezelR + 4.dp.toPx())
                            close()
                        }
                        drawPath(
                            path = bladePath,
                            brush = Brush.verticalGradient(
                                colors = listOf(Color(0xFF050403), Color(0xFF28221F)),
                                startY = cy - innerBezelR,
                                endY = cy - centerDiscR
                            )
                        )
                        drawLine(
                            color = WarmAlabaster.copy(alpha = 0.08f),
                            start = Offset(cx - 5.dp.toPx(), cy - centerDiscR),
                            end = Offset(cx - 8.dp.toPx(), cy - innerBezelR + 4.dp.toPx()),
                            strokeWidth = 0.75.dp.toPx()
                        )
                    }
                }
            }

            // Layer 5: 10 sculpted radial electromagnetic stator coils with wire striations
            val coilCount = 10
            val litCoils = (animatedProgress * coilCount).roundToInt().coerceIn(1, coilCount)
            for (c in 0 until coilCount) {
                val deg = c * (360f / coilCount)
                val isLit = c < litCoils
                val isLeadCoil = c == (litCoils - 1)
                rotate(degrees = deg, pivot = center) {
                    val halfWTop = 10.5.dp.toPx()
                    val halfWBot = 7.6.dp.toPx()
                    val yTop = cy - coilOuterR
                    val yBot = cy - coilInnerR

                    val coilShape = Path().apply {
                        moveTo(cx - halfWTop, yTop)
                        lineTo(cx + halfWTop, yTop)
                        lineTo(cx + halfWBot, yBot)
                        lineTo(cx - halfWBot, yBot)
                        close()
                    }

                    // Recessed coil cast shadow
                    drawPath(
                        path = Path().apply {
                            moveTo(cx - halfWTop - 1.5.dp.toPx(), yTop + 1.5.dp.toPx())
                            lineTo(cx + halfWTop + 1.5.dp.toPx(), yTop + 1.5.dp.toPx())
                            lineTo(cx + halfWBot + 1.5.dp.toPx(), yBot + 2.dp.toPx())
                            lineTo(cx - halfWBot - 1.5.dp.toPx(), yBot + 2.dp.toPx())
                            close()
                        },
                        color = Color.Black.copy(alpha = 0.55f)
                    )

                    if (isLit) {
                        // Illuminated plasma-backed coil housing
                        val glowStrength = if (isLeadCoil) 1f else 0.85f
                        drawPath(
                            path = coilShape,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    animatedAccent.copy(alpha = 0.42f * glowStrength),
                                    animatedAccent.copy(alpha = (0.78f + 0.22f * corePulse) * glowStrength),
                                    WarmAlabaster.copy(alpha = 0.72f * corePulse * glowStrength)
                                ),
                                startY = yTop,
                                endY = yBot
                            )
                        )
                        // Coil luminous outer aura
                        drawPath(
                            path = coilShape,
                            color = animatedAccent.copy(alpha = 0.34f * corePulse),
                            style = Stroke(width = 4.dp.toPx())
                        )
                    } else {
                        drawPath(
                            path = coilShape,
                            brush = Brush.verticalGradient(
                                colors = listOf(unlitCoilEdge.copy(alpha = 0.65f), unlitCoil, cavityDeep),
                                startY = yTop,
                                endY = yBot
                            )
                        )
                    }

                    // 4 fine perpendicular metallic wire-winding striations across every coil
                    for (wIdx in 1..4) {
                        val frac = wIdx / 5f
                        val wy = yTop + (yBot - yTop) * frac
                        val halfW = halfWTop + (halfWBot - halfWTop) * frac
                        drawLine(
                            color = if (isLit) Color(0xFF1F1613).copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.65f),
                            start = Offset(cx - halfW + 1.dp.toPx(), wy),
                            end = Offset(cx + halfW - 1.dp.toPx(), wy),
                            strokeWidth = 1.15.dp.toPx()
                        )
                        drawLine(
                            color = if (isLit) WarmAlabaster.copy(alpha = 0.28f) else WarmAlabaster.copy(alpha = 0.08f),
                            start = Offset(cx - halfW + 1.dp.toPx(), wy - 1.dp.toPx()),
                            end = Offset(cx + halfW - 1.dp.toPx(), wy - 1.dp.toPx()),
                            strokeWidth = 0.55.dp.toPx()
                        )
                    }

                    // Machined coil border rim
                    drawPath(
                        path = coilShape,
                        color = if (isLit) WarmAlabaster.copy(alpha = 0.50f) else unlitCoilEdge.copy(alpha = 0.40f),
                        style = Stroke(width = 0.9.dp.toPx())
                    )
                }
            }

            // Subtle sweeping telemetry highlight orbiting inside cavity
            rotate(degrees = sheenRot, pivot = center) {
                val r = innerBezelR - 1.dp.toPx()
                drawArc(
                    color = animatedAccent.copy(alpha = 0.52f),
                    startAngle = -12f,
                    sweepAngle = 40f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Layer 6: Layered volumetric incandescent plasma core ring
            drawCircle(
                color = animatedAccent.copy(alpha = 0.34f * corePulse),
                radius = plasmaRingR,
                center = center,
                style = Stroke(width = 11.dp.toPx())
            )
            drawCircle(
                color = animatedAccent.copy(alpha = 0.85f),
                radius = plasmaRingR - 0.8.dp.toPx(),
                center = center,
                style = Stroke(width = 4.2.dp.toPx())
            )
            drawCircle(
                color = WarmAlabaster.copy(alpha = 0.72f + 0.20f * corePulse),
                radius = plasmaRingR - 2.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // Layer 7: Smoked sapphire center glass disc (guarantees AAA contrast for readout!)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF28211E).copy(alpha = 0.94f),
                        Color(0xFF14100F).copy(alpha = 0.97f),
                        Color(0xFF0A0807).copy(alpha = 0.98f)
                    ),
                    center = Offset(cx, cy - centerDiscR * 0.25f),
                    radius = centerDiscR * 1.15f
                ),
                radius = centerDiscR,
                center = center
            )
            // Fine inner core accent tint ring inside glass
            drawCircle(
                color = animatedAccent.copy(alpha = 0.35f * corePulse),
                radius = centerDiscR - 5.dp.toPx(),
                center = center,
                style = Stroke(width = 0.8.dp.toPx())
            )

            // Layer 8: Curved sapphire glass dome specular highlight (upper-left + lower-right rim)
            val glassR = innerBezelR - 2.dp.toPx()
            val glassPath = Path().apply {
                addOval(
                    androidx.compose.ui.geometry.Rect(
                        left = cx - glassR,
                        top = cy - glassR,
                        right = cx + glassR,
                        bottom = cy + glassR
                    )
                )
            }
            clipPath(glassPath) {
                drawArc(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.24f),
                            Color.White.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        start = Offset(cx - glassR, cy - glassR),
                        end = Offset(cx + glassR * 0.2f, cy)
                    ),
                    startAngle = 198f,
                    sweepAngle = 92f,
                    useCenter = false,
                    topLeft = Offset(cx - glassR + 5.dp.toPx(), cy - glassR + 5.dp.toPx()),
                    size = Size((glassR - 5.dp.toPx()) * 2f, (glassR - 5.dp.toPx()) * 2f),
                    style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.12f),
                    startAngle = 32f,
                    sweepAngle = 36f,
                    useCenter = false,
                    topLeft = Offset(cx - glassR + 7.dp.toPx(), cy - glassR + 7.dp.toPx()),
                    size = Size((glassR - 7.dp.toPx()) * 2f, (glassR - 7.dp.toPx()) * 2f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        content()
    }
}

/**
 * NEURAL TAB HERO — Semi-circular Precision Radar Horizon & Live Waveform Oscilloscope.
 * Distinct silhouette from Today's Arc Reactor: recessed dark diagnostic cockpit with
 * calibrated 180-degree protractor, hazard threshold arc, sweeping radar sector, spring
 * analog pointer needle, live dual-sine harmonic neural wave, and crisp embedded readout.
 */
@Composable
fun NeuralTelemetryHorizonHero(
    riskPercent: Int,
    thresholdFraction: Float,
    accentColor: Color,
    hourLabel: String,
    baseSummaryText: String,
    modifier: Modifier = Modifier,
    isCalibrating: Boolean = false
) {
    val colors = AccessTokens.colors
    val reducedMotion = rememberReducedMotion()
    val normRisk = (riskPercent / 100f).coerceIn(0f, 1f)
    val clampedThreshold = thresholdFraction.coerceIn(0.15f, 0.95f)

    val animatedRisk by animateFloatAsState(
        targetValue = normRisk,
        animationSpec = if (reducedMotion) tween(0) else StarkMotionSpecs.InstrumentSpring,
        label = "radar_risk"
    )
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = if (reducedMotion) tween(0) else tween(380),
        label = "radar_accent"
    )

    val sweepAngle: Float
    val wavePhase: Float
    if (reducedMotion) {
        sweepAngle = 270f
        wavePhase = 0f
    } else {
        val infinite = rememberInfiniteTransition(label = "neural_horizon_loop")
        val sweep by infinite.animateFloat(
            initialValue = 186f,
            targetValue = 354f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isCalibrating) 2200 else 4400, easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)),
                repeatMode = RepeatMode.Reverse
            ),
            label = "radar_sweep"
        )
        val wPhase by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(if (riskPercent >= (clampedThreshold * 100)) 1200 else 2800, easing = LinearEasing)
            ),
            label = "wave_phase"
        )
        sweepAngle = sweep
        wavePhase = wPhase
    }

    val cockpitShape = RoundedCornerShape(28.dp)
    val cockpitBg = if (colors.isDark) {
        Brush.verticalGradient(listOf(Color(0xFF1D1917), Color(0xFF120F0D)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFF281F1B), Color(0xFF1B1412)))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(214.dp)
            .clip(cockpitShape)
            .background(cockpitBg)
            .border(
                width = 1.dp,
                color = WarmAlabaster.copy(alpha = if (colors.isDark) 0.10f else 0.18f),
                shape = cockpitShape
            )
            .hudCornerBrackets(
                color = animatedAccent.copy(alpha = 0.42f),
                inset = 6.dp,
                cornerRadius = 28.dp
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val hubY = h * 0.72f
            val arcR = minOf(w * 0.39f, h * 0.56f)

            // Recessed diagnostic oscilloscope graticule grid
            val gridColor = WarmAlabaster.copy(alpha = 0.045f)
            val cols = 10
            for (i in 1 until cols) {
                val x = (w / cols) * i
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 0.7.dp.toPx())
            }
            for (j in 1..4) {
                val y = (h / 5f) * j
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 0.7.dp.toPx())
            }

            // Ambient radar glow beneath the dome
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(animatedAccent.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(cx, hubY),
                    radius = arcR * 1.15f
                ),
                radius = arcR * 1.15f,
                center = Offset(cx, hubY)
            )

            val arcTopLeft = Offset(cx - arcR, hubY - arcR)
            val arcSize = Size(arcR * 2f, arcR * 2f)

            // Inner dashed range rings
            listOf(0.56f, 0.78f).forEach { factor ->
                val r = arcR * factor
                drawArc(
                    color = WarmAlabaster.copy(alpha = 0.09f),
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(cx - r, hubY - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(
                        width = 0.85.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 8f), 0f)
                    )
                )
            }

            // Sweeping soft radar sector beam
            drawArc(
                brush = Brush.radialGradient(
                    colors = listOf(animatedAccent.copy(alpha = 0.22f), animatedAccent.copy(alpha = 0.03f)),
                    center = Offset(cx, hubY),
                    radius = arcR
                ),
                startAngle = (sweepAngle - 22f).coerceAtLeast(180f),
                sweepAngle = 22f,
                useCenter = true,
                topLeft = arcTopLeft,
                size = arcSize
            )

            // Base protractor track
            drawArc(
                color = WarmAlabaster.copy(alpha = 0.14f),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )

            // Hazard zone shaded arc from threshold -> 100%
            val threshStart = 180f + (clampedThreshold * 180f)
            drawArc(
                color = Color(0xFFC86D5B).copy(alpha = 0.42f),
                startAngle = threshStart,
                sweepAngle = (360f - threshStart).coerceAtLeast(0f),
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )

            // Active risk progress arc
            val riskSweep = (animatedRisk * 180f).coerceIn(0f, 180f)
            if (riskSweep > 1f) {
                drawArc(
                    color = animatedAccent.copy(alpha = 0.30f),
                    startAngle = 180f,
                    sweepAngle = riskSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = animatedAccent,
                    startAngle = 180f,
                    sweepAngle = riskSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // 25 calibrated semicircular degree ticks
            for (t in 0..24) {
                val frac = t / 24f
                val rad = (180.0 + frac * 180.0) * (PI / 180.0)
                val isMajor = t % 6 == 0
                val rIn = arcR + 6.dp.toPx()
                val rOut = arcR + (if (isMajor) 14.dp.toPx() else 10.dp.toPx())
                drawLine(
                    color = if (frac >= clampedThreshold) Color(0xFFC86D5B).copy(alpha = 0.85f)
                    else WarmAlabaster.copy(alpha = if (isMajor) 0.48f else 0.22f),
                    start = Offset(cx + (cos(rad) * rIn).toFloat(), hubY + (sin(rad) * rIn).toFloat()),
                    end = Offset(cx + (cos(rad) * rOut).toFloat(), hubY + (sin(rad) * rOut).toFloat()),
                    strokeWidth = if (isMajor) 1.5.dp.toPx() else 0.9.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Threshold alert marker pin
            val tRad = (180.0 + clampedThreshold * 180.0) * (PI / 180.0)
            drawLine(
                color = WarmAlabaster.copy(alpha = 0.92f),
                start = Offset(cx + (cos(tRad) * (arcR - 8.dp.toPx())).toFloat(), hubY + (sin(tRad) * (arcR - 8.dp.toPx())).toFloat()),
                end = Offset(cx + (cos(tRad) * (arcR + 14.dp.toPx())).toFloat(), hubY + (sin(tRad) * (arcR + 14.dp.toPx())).toFloat()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Analog spring-damped risk pointer indicator pip on the horizon rim
            val needleRad = (180.0 + animatedRisk * 180.0) * (PI / 180.0)
            val tipX = cx + (cos(needleRad) * arcR).toFloat()
            val tipY = hubY + (sin(needleRad) * arcR).toFloat()
            val baseX = cx + (cos(needleRad) * (arcR - 22.dp.toPx())).toFloat()
            val baseY = hubY + (sin(needleRad) * (arcR - 22.dp.toPx())).toFloat()
            drawLine(
                color = WarmAlabaster.copy(alpha = 0.90f),
                start = Offset(baseX, baseY),
                end = Offset(tipX, tipY),
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = animatedAccent.copy(alpha = 0.36f), radius = 10.dp.toPx(), center = Offset(tipX, tipY))
            drawCircle(color = WarmAlabaster, radius = 4.dp.toPx(), center = Offset(tipX, tipY))
            drawCircle(color = animatedAccent, radius = 2.2.dp.toPx(), center = Offset(tipX, tipY))

            // Horizontal baseline divider under radar hub
            drawLine(
                color = WarmAlabaster.copy(alpha = 0.14f),
                start = Offset(18.dp.toPx(), hubY),
                end = Offset(w - 18.dp.toPx(), hubY),
                strokeWidth = 0.85.dp.toPx()
            )

            // Live animated dual-sine oscilloscope neural waveform in bottom chamber
            val waveMidY = hubY + (h - hubY) * 0.44f
            val waveAmp = (4.dp.toPx() + animatedRisk * 9.dp.toPx())
            val wavePath = Path()
            val steps = 64
            val leftX = 18.dp.toPx()
            val usableW = w - 36.dp.toPx()
            for (s in 0..steps) {
                val frac = s.toFloat() / steps
                val env = sin(frac * PI).toFloat() // smooth taper at both edges
                val yOff = (sin(frac * 14f + wavePhase) * 0.7f + sin(frac * 27f - wavePhase * 1.4f) * 0.3f) * waveAmp * env
                val px = leftX + frac * usableW
                val py = waveMidY + yOff
                if (s == 0) wavePath.moveTo(px, py) else wavePath.lineTo(px, py)
            }
            drawPath(
                path = wavePath,
                color = animatedAccent.copy(alpha = 0.25f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
            drawPath(
                path = wavePath,
                color = animatedAccent.copy(alpha = 0.90f),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Top-left & Top-right crisp corner telemetry labels
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "RADAR • $hourLabel",
                style = AccessMonoStyles.TelemetrySmall,
                color = WarmAlabaster.copy(alpha = 0.68f)
            )
            Text(
                text = "THR ${(clampedThreshold * 100).roundToInt()}%",
                style = AccessMonoStyles.TelemetrySmall,
                color = Color(0xFFD49272)
            )
        }

        // Centered bold tabular risk readout nestled inside the radar dome (fontScale clamped)
        val radarDensity = LocalDensity.current
        val clampedRadarDensity = remember(radarDensity.density, radarDensity.fontScale) {
            Density(radarDensity.density, radarDensity.fontScale.coerceAtMost(1.12f))
        }
        CompositionLocalProvider(LocalDensity provides clampedRadarDensity) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedCounterText(
                    targetValue = riskPercent,
                    suffix = "%",
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 48.sp),
                    color = animatedAccent
                )
                Text(
                    text = "URGE LEVEL",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = WarmAlabaster.copy(alpha = 0.68f)
                )
            }
        }

        // Base numerical comparison anchored subtly along the bottom rim
        Text(
            text = baseSummaryText,
            style = AccessMonoStyles.TelemetrySmall,
            color = WarmAlabaster.copy(alpha = 0.78f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
        )
    }
}

/**
 * TIME VAULT TAB HERO — Horizontal Pressurized Dual-Chamber Glass Storage Cylinder.
 * Distinct silhouette from Today's Arc Reactor and Neural's Horizon Radar: machined CNC
 * end-caps with bolts, recessed glass tube, separate 7-day expiring (copper/terracotta) and
 * permanent reward (sage) energy chambers, ruler graduations, and curved specular glass streak.
 */
@Composable
fun VaultChamberCylinderHero(
    totalMinutes: Int,
    saved7dMinutes: Int,
    permanentMinutes: Int,
    isLockedToday: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val reducedMotion = rememberReducedMotion()
    val safeTotal = totalMinutes.coerceAtLeast(0)
    val capacity = maxOf(60, ((safeTotal + 29) / 30) * 30).toFloat()

    val animatedSavedFrac by animateFloatAsState(
        targetValue = (saved7dMinutes.coerceAtLeast(0).toFloat() / capacity).coerceIn(0f, 1f),
        animationSpec = if (reducedMotion) tween(0) else StarkMotionSpecs.InstrumentSpring,
        label = "vault_saved_frac"
    )
    val animatedPermFrac by animateFloatAsState(
        targetValue = (permanentMinutes.coerceAtLeast(0).toFloat() / capacity).coerceIn(0f, 1f),
        animationSpec = if (reducedMotion) tween(0) else StarkMotionSpecs.InstrumentSpring,
        label = "vault_perm_frac"
    )

    val shimmerPhase: Float = if (reducedMotion) {
        0.5f
    } else {
        val infinite = rememberInfiniteTransition(label = "vault_cylinder_shimmer")
        val p by infinite.animateFloat(
            initialValue = -0.2f,
            targetValue = 1.2f,
            animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing)),
            label = "vault_shimmer_phase"
        )
        p
    }

    val housingShape = RoundedCornerShape(26.dp)
    val statusColor = if (isLockedToday) colors.terracotta else colors.sageInk

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(housingShape)
            .background(colors.card)
            .border(
                width = 0.9.dp,
                color = if (colors.isDark) WarmAlabaster.copy(alpha = 0.08f) else colors.stone.copy(alpha = 0.25f),
                shape = housingShape
            )
            .hudCornerBrackets(
                color = if (isLockedToday) colors.terracotta.copy(alpha = 0.42f) else colors.reticleTick,
                inset = 6.dp,
                cornerRadius = 26.dp
            )
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        // Header row: Bold balance left, Status Beacon pill right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "BANKED BALANCE",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
                Spacer(modifier = Modifier.height(2.dp))
                AnimatedCounterText(
                    targetValue = safeTotal,
                    suffix = "m",
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 44.sp),
                    color = colors.espresso
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isLockedToday) colors.terracotta.copy(alpha = 0.14f) else colors.softSurface)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PulsingStatusBeacon(
                    color = if (isLockedToday) colors.terracotta else colors.sage,
                    size = 6.dp
                )
                Text(
                    text = if (isLockedToday) "LOCKED" else "FIFO READY",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = statusColor
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Pressurized Dual-Chamber Glass Storage Tube with CNC End-Caps
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            val w = size.width
            val h = size.height
            val capW = 16.dp.toPx()
            val tubeLeft = capW - 2.dp.toPx()
            val tubeRight = w - capW + 2.dp.toPx()
            val tubeW = (tubeRight - tubeLeft).coerceAtLeast(10f)
            val tubeCorner = CornerRadius(6.dp.toPx(), 6.dp.toPx())

            // Recessed dark smoked-glass cavity
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0E0B0A), Color(0xFF211B18), Color(0xFF14100E)),
                    startY = 0f,
                    endY = h
                ),
                topLeft = Offset(tubeLeft, 4.dp.toPx()),
                size = Size(tubeW, h - 8.dp.toPx()),
                cornerRadius = tubeCorner
            )

            // Clip energy chambers cleanly inside tube
            val cavityPath = Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = tubeLeft + 2.dp.toPx(),
                        top = 6.dp.toPx(),
                        right = tubeRight - 2.dp.toPx(),
                        bottom = h - 6.dp.toPx(),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                )
            }
            val innerLeft = tubeLeft + 2.dp.toPx()
            val innerW = (tubeW - 4.dp.toPx()).coerceAtLeast(1f)
            val innerTop = 6.dp.toPx()
            val innerH = h - 12.dp.toPx()

            clipPath(cavityPath) {
                val savedW = (animatedSavedFrac * innerW).coerceIn(0f, innerW)
                val permW = (animatedPermFrac * innerW).coerceIn(0f, innerW - savedW)

                // Chamber 1: 7-day expiring saved minutes (warm copper/terracotta)
                if (savedW > 1f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xFFD98E77), Color(0xFFAC5F4F), Color(0xFF7D3F33)),
                            startY = innerTop,
                            endY = innerTop + innerH
                        ),
                        topLeft = Offset(innerLeft, innerTop),
                        size = Size(savedW, innerH)
                    )
                }

                // Chamber 2: Permanent reward minutes (luminous mineral sage)
                if (permW > 1f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xFFACC6B5), Color(0xFF758F7E), Color(0xFF4B6454)),
                            startY = innerTop,
                            endY = innerTop + innerH
                        ),
                        topLeft = Offset(innerLeft + savedW, innerTop),
                        size = Size(permW, innerH)
                    )
                }

                // Traveling glass specular shimmer over filled region
                val fillEnd = savedW + permW
                if (fillEnd > 4f) {
                    val sx = innerLeft + (shimmerPhase * fillEnd)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.24f), Color.Transparent),
                            startX = sx - 28.dp.toPx(),
                            endX = sx + 28.dp.toPx()
                        ),
                        topLeft = Offset(innerLeft, innerTop),
                        size = Size(fillEnd, innerH)
                    )
                }

                // Glowing brass divider seam between chambers
                if (savedW > 2f && permW > 2f) {
                    drawLine(
                        color = WarmAlabaster.copy(alpha = 0.85f),
                        start = Offset(innerLeft + savedW, innerTop),
                        end = Offset(innerLeft + savedW, innerTop + innerH),
                        strokeWidth = 1.6.dp.toPx()
                    )
                }

                // Precision millimeter graduations etched along bottom edge of glass
                val ticks = 24
                for (i in 1 until ticks) {
                    val tx = innerLeft + (innerW / ticks) * i
                    val major = i % 6 == 0
                    drawLine(
                        color = WarmAlabaster.copy(alpha = if (major) 0.45f else 0.18f),
                        start = Offset(tx, innerTop + innerH - (if (major) 10.dp.toPx() else 5.dp.toPx())),
                        end = Offset(tx, innerTop + innerH),
                        strokeWidth = if (major) 1.2.dp.toPx() else 0.7.dp.toPx()
                    )
                }

                // Curved glass cylinder top specular reflection streak
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.04f), Color.Transparent),
                        startY = innerTop,
                        endY = innerTop + innerH * 0.40f
                    ),
                    topLeft = Offset(innerLeft, innerTop),
                    size = Size(innerW, innerH * 0.40f)
                )
            }

            // Tube crisp outer bevel outline
            drawRoundRect(
                color = WarmAlabaster.copy(alpha = 0.22f),
                topLeft = Offset(tubeLeft, 4.dp.toPx()),
                size = Size(tubeW, h - 8.dp.toPx()),
                cornerRadius = tubeCorner,
                style = Stroke(width = 0.9.dp.toPx())
            )

            // Machined left & right CNC metal end-caps with vertical bevel & 2 recessed bolts each
            val capBrush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF7B6F67),
                    Color(0xFF423833),
                    Color(0xFF201A17),
                    Color(0xFF4F433D)
                ),
                startY = 0f,
                endY = h
            )
            listOf(0f, w - capW).forEach { capX ->
                drawRoundRect(
                    brush = capBrush,
                    topLeft = Offset(capX, 0f),
                    size = Size(capW, h),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )
                drawRoundRect(
                    color = WarmAlabaster.copy(alpha = 0.22f),
                    topLeft = Offset(capX + 0.5.dp.toPx(), 0.5.dp.toPx()),
                    size = Size(capW - 1.dp.toPx(), h - 1.dp.toPx()),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                    style = Stroke(width = 0.75.dp.toPx())
                )
                // Two recessed micro-rivets
                drawCircle(color = Color.Black.copy(alpha = 0.55f), radius = 2.dp.toPx(), center = Offset(capX + capW / 2f, 11.dp.toPx()))
                drawCircle(color = WarmAlabaster.copy(alpha = 0.30f), radius = 0.9.dp.toPx(), center = Offset(capX + capW / 2f - 0.5f, 10.5.dp.toPx()))
                drawCircle(color = Color.Black.copy(alpha = 0.55f), radius = 2.dp.toPx(), center = Offset(capX + capW / 2f, h - 11.dp.toPx()))
                drawCircle(color = WarmAlabaster.copy(alpha = 0.30f), radius = 0.9.dp.toPx(), center = Offset(capX + capW / 2f - 0.5f, h - 11.5.dp.toPx()))
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Chamber legend + capacity scale
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(colors.terracotta))
                    Text(
                        text = "${saved7dMinutes}m saved (7d)",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(colors.sage))
                    Text(
                        text = "${permanentMinutes}m perm",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
            }
            Text(
                text = "MAX ${capacity.roundToInt()}M",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.stone
            )
        }
    }
}

/**
 * 24-segment precision tick progress gauge replacing plain flat LinearProgressIndicator bars.
 */
@Composable
fun SegmentedGaugeBar(
    progress: Float,
    activeColor: Color,
    trackColor: Color = AccessTokens.colors.softSurface,
    segments: Int = 24,
    modifier: Modifier = Modifier,
    height: Dp = 7.dp
) {
    val reducedMotion = rememberReducedMotion()
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = if (reducedMotion) tween(0) else StarkMotionSpecs.InstrumentSpring,
        label = "segmented_gauge_progress"
    )
    val animatedColor by animateColorAsState(
        targetValue = activeColor,
        animationSpec = if (reducedMotion) tween(0) else tween(320),
        label = "segmented_gauge_color"
    )

    Canvas(modifier = modifier.size(width = 180.dp, height = height)) {
        val count = segments.coerceAtLeast(6)
        val gap = 2.5.dp.toPx()
        val segW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1f)
        val filledFloat = animatedProgress * count
        val fullCount = filledFloat.toInt()
        val radius = CornerRadius(1.8.dp.toPx(), 1.8.dp.toPx())

        for (i in 0 until count) {
            val x = i * (segW + gap)
            val color = when {
                i < fullCount -> animatedColor
                i == fullCount && animatedProgress > 0f && (filledFloat - fullCount) > 0.15f ->
                    animatedColor.copy(alpha = (0.35f + 0.65f * (filledFloat - fullCount)).coerceIn(0f, 1f))
                else -> trackColor
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height),
                cornerRadius = radius
            )
            if (i == (fullCount - 1).coerceAtLeast(0) && animatedProgress > 0.02f && i < count) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.28f),
                    topLeft = Offset(x, 0f),
                    size = Size(segW, size.height * 0.42f),
                    cornerRadius = radius
                )
            }
        }
    }
}

/**
 * Calm concentric sonar beacon dot indicating live guard, active lockdown, or system feedback.
 */
@Composable
fun PulsingStatusBeacon(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    active: Boolean = true
) {
    val reducedMotion = rememberReducedMotion()
    val pingFraction: Float
    val pingAlpha: Float

    if (!active || reducedMotion) {
        pingFraction = 0f
        pingAlpha = 0f
    } else {
        val infinite = rememberInfiniteTransition(label = "status_beacon")
        val frac by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = StarkMotionSpecs.PrecisionEaseOut),
                repeatMode = RepeatMode.Restart
            ),
            label = "beacon_frac"
        )
        pingFraction = frac
        pingAlpha = (1f - frac) * 0.55f
    }

    Canvas(modifier = modifier.size(size * 2.1f)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val coreR = (size.toPx() / 2f)
        if (pingAlpha > 0.01f) {
            val ringR = coreR + (pingFraction * coreR * 1.4f)
            drawCircle(
                color = color.copy(alpha = pingAlpha),
                radius = ringR,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )
        }
        drawCircle(
            color = color,
            radius = coreR,
            center = center
        )
    }
}

/**
 * Smooth spring-interpolated integer telemetry readout paired with tabular numerals ("tnum").
 */
@Composable
fun AnimatedCounterText(
    targetValue: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
    formatter: (Int) -> String = { it.toString() }
) {
    val reducedMotion = rememberReducedMotion()
    val animatedValue by animateIntAsState(
        targetValue = targetValue,
        animationSpec = if (reducedMotion) tween(0) else StarkMotionSpecs.InstrumentIntSpring,
        label = "animated_counter"
    )
    Text(
        text = "$prefix${formatter(animatedValue)}$suffix",
        style = style,
        color = color,
        modifier = modifier
    )
}
