package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.AccessTimeFilled
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.PlatformCategory
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.ui.theme.SmokedBasaltCanvas
import com.example.ui.theme.WarmAlabaster
import com.example.viewmodel.AccessDestination
import com.example.viewmodel.DayStripItem
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Floating circular top-right Settings gear button shared across all 4 main tabs.
 * Keeps the 4-tab bottom floating pill clean while giving one-tap access to Settings.
 */
@Composable
fun SettingsGearButton(
    onClick: () -> Unit,
    hasSetupAlert: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = {
            AccessSoundEngine.playDialTick(0.6f)
            AccessHapticEngine.tabSelect()
            onClick()
        },
        interactionSource = interactionSource,
        shape = CircleShape,
        color = colors.card,
        modifier = modifier
            .size(48.dp)
            .tactilePressScale(interactionSource, pressedScale = 0.93f)
            .testTag("open_settings_button")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    if (colors.isDark) {
                        drawArc(
                            color = colors.cardTopHighlight,
                            startAngle = 200f,
                            sweepAngle = 140f,
                            useCenter = false,
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = "Open Settings",
                tint = colors.espresso,
                modifier = Modifier.size(21.dp)
            )
            if (hasSetupAlert) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 11.dp, end = 11.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(colors.terracotta)
                )
            }
        }
    }
}

/**
 * Technical Neo-Brutalist subtle `+` dot-matrix texture (6% opacity in dark mode)
 * for Lockdown, Strict Days, and active focus states.
 */
@Composable
fun PlusDotMatrixOverlay(
    modifier: Modifier = Modifier,
    color: Color = AccessTokens.colors.espresso.copy(alpha = if (AccessTokens.colors.isDark) 0.06f else 0.07f),
    spacingDp: Dp = 18.dp,
    armDp: Dp = 3.dp
) {
    Canvas(modifier = modifier) {
        val spacing = spacingDp.toPx()
        val arm = armDp.toPx()
        val stroke = 1.dp.toPx()
        var y = spacing * 0.5f
        while (y < size.height) {
            var x = spacing * 0.5f
            while (x < size.width) {
                drawLine(
                    color = color,
                    start = Offset(x - arm, y),
                    end = Offset(x + arm, y),
                    strokeWidth = stroke
                )
                drawLine(
                    color = color,
                    start = Offset(x, y - arm),
                    end = Offset(x, y + arm),
                    strokeWidth = stroke
                )
                x += spacing
            }
            y += spacing
        }
    }
}

/**
 * Curved 5-day tactile date arc where the active center date is Espresso / Warm Alabaster
 * and outer dates gently curve & fade.
 */
@Composable
fun CurvedDateScroller(
    days: List<DayStripItem>,
    selectedDateKey: String,
    onSelectDate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val selectedIdx = days.indexOfFirst { it.dateKey == selectedDateKey }.coerceAtLeast(0)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top
    ) {
        days.forEachIndexed { index, item ->
            val distance = kotlin.math.abs(index - selectedIdx)
            val isSelected = item.dateKey == selectedDateKey
            val verticalDrop by animateDpAsState(
                targetValue = when (distance) {
                    0 -> 0.dp
                    1 -> 8.dp
                    else -> 18.dp
                },
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
                label = "date_arc_drop"
            )
            val itemAlpha by animateFloatAsState(
                targetValue = when (distance) {
                    0 -> 1f
                    1 -> 0.62f
                    else -> 0.35f
                },
                label = "date_arc_alpha"
            )

            Column(
                modifier = Modifier
                    .offset(y = verticalDrop)
                    .alpha(itemAlpha)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isSelected) colors.card else Color.Transparent)
                    .clickable { onSelectDate(item.dateKey) }
                    .minimumInteractiveComponentSize()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("date_arc_${item.dateKey}"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = item.dayShort.uppercase(),
                    style = AccessMonoStyles.TelemetrySmall,
                    color = if (isSelected) colors.terracotta else colors.taupe
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = item.dayNumber,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = colors.espresso
                )
                if (isSelected) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(colors.terracotta)
                    )
                }
            }
        }
    }
}

/**
 * Inline pill switcher (`Short-Form` | `Feeds`) snapping active filter with spring capsule glide.
 */
@Composable
fun InlineCategoryPillSwitcher(
    selected: PlatformCategory,
    onSelect: (PlatformCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    val entries = PlatformCategory.entries
    AccessSegmentedControl(
        items = entries.map { it.label },
        selectedIndex = entries.indexOf(selected).coerceAtLeast(0),
        onSelect = { idx -> onSelect(entries[idx]) },
        testTagForIndex = { idx -> "category_pill_${entries[idx].name.lowercase()}" },
        modifier = modifier.width(236.dp)
    )
}

/**
 * Vertical dotted equalizer micro-visualization for Bento cards.
 */
@Composable
fun DottedEqualizerBars(
    levels: List<Float>,
    activeColor: Color,
    inactiveColor: Color = AccessTokens.colors.stone.copy(alpha = 0.45f),
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val barCount = levels.size.coerceAtLeast(1)
        val dotRadius = 2.2.dp.toPx()
        val maxRows = 6
        val colStep = size.width / barCount
        val rowStep = size.height / maxRows

        levels.forEachIndexed { col, raw ->
            val filledRows = (raw.coerceIn(0f, 1f) * maxRows).roundToInt().coerceIn(1, maxRows)
            val cx = col * colStep + colStep * 0.5f
            for (row in 0 until maxRows) {
                val fromBottom = maxRows - 1 - row
                val isFilled = fromBottom < filledRows
                val cy = row * rowStep + rowStep * 0.5f
                drawCircle(
                    color = if (isFilled) activeColor else inactiveColor,
                    radius = dotRadius,
                    center = Offset(cx, cy)
                )
            }
        }
    }
}

/**
 * 1.5dp hairline sparkline micro-visualization for Bento cards.
 */
@Composable
fun HairlineSparkline(
    points: List<Float>,
    strokeColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        val minV = points.minOrNull() ?: 0f
        val maxV = (points.maxOrNull() ?: 1f).let { if (it <= minV) minV + 1f else it }
        val stepX = size.width / (points.size - 1)
        val padY = 4.dp.toPx()
        val usableH = (size.height - padY * 2).coerceAtLeast(4f)

        val path = Path()
        points.forEachIndexed { i, v ->
            val norm = ((v - minV) / (maxV - minV)).coerceIn(0f, 1f)
            val x = i * stepX
            val y = size.height - padY - norm * usableH
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = strokeColor,
            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
        )
        val lastNorm = ((points.last() - minV) / (maxV - minV)).coerceIn(0f, 1f)
        drawCircle(
            color = strokeColor,
            radius = 3.dp.toPx(),
            center = Offset(size.width, size.height - padY - lastNorm * usableH)
        )
    }
}

/**
 * Architectural Studio Brand Showcase — presents each platform's authentic official brand logo
 * on a sculpted frosted pedestal with subtle brand-tinted ambient rim-lighting, a short-form
 * scope pill badge, and optional frosted-glass lockdown veil + `+` dot-matrix.
 */
@Composable
fun SculpturalAppEmblem(
    rule: MonitoredAppRuleEntity,
    modifier: Modifier = Modifier,
    isLocked: Boolean = rule.shieldEnabled && rule.strictLockdown
) {
    val colors = AccessTokens.colors
    val primaryGlow = platformBrandGlowColor(rule.packageName)
    val secondaryGlow = platformBrandSecondaryGlow(rule.packageName)
    val scopeBadge = platformShortFormBadgeLabel(rule.packageName)
    val isDark = colors.isDark
    val dimAlpha = if (rule.shieldEnabled) 1f else 0.45f

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(32.dp))
            .background(
                if (isDark) Color(0xFF191614) else colors.card
            )
            .border(
                width = 1.dp,
                color = if (isDark) {
                    WarmAlabaster.copy(alpha = 0.08f)
                } else {
                    colors.stone.copy(alpha = 0.22f)
                },
                shape = RoundedCornerShape(32.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        // Subtle directional brand-tinted studio lighting wash
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            primaryGlow.copy(alpha = (if (isDark) 0.34f else 0.18f) * dimAlpha),
                            secondaryGlow.copy(alpha = (if (isDark) 0.14f else 0.06f) * dimAlpha),
                            Color.Transparent
                        ),
                        radius = 480f
                    )
                )
        )

        // Recessed machined concentric precision target rings (replaces flat '+' wallpaper)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.36f
            val ringTint = if (isDark) WarmAlabaster else colors.espresso
            drawCircle(color = ringTint.copy(alpha = if (isDark) 0.08f else 0.06f), radius = baseR, center = c, style = Stroke(width = 0.85.dp.toPx()))
            drawCircle(color = ringTint.copy(alpha = if (isDark) 0.05f else 0.04f), radius = baseR * 1.24f, center = c, style = Stroke(width = 0.75.dp.toPx()))
            drawLine(color = ringTint.copy(alpha = if (isDark) 0.06f else 0.05f), start = Offset(c.x - baseR * 1.38f, c.y), end = Offset(c.x - baseR * 0.92f, c.y), strokeWidth = 0.8.dp.toPx())
            drawLine(color = ringTint.copy(alpha = if (isDark) 0.06f else 0.05f), start = Offset(c.x + baseR * 0.92f, c.y), end = Offset(c.x + baseR * 1.38f, c.y), strokeWidth = 0.8.dp.toPx())
        }

        // Nocturnal smoked basalt bottom vignette for cohesive card grounding
        if (isDark) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Transparent,
                                SmokedBasaltCanvas.copy(alpha = 0.58f)
                            )
                        )
                    )
            )
        }

        // Sculpted frosted studio pedestal framing the official brand logo
        Box(
            modifier = Modifier
                .size(116.dp)
                .shadow(
                    elevation = if (isDark) 18.dp else 12.dp,
                    shape = RoundedCornerShape(30.dp),
                    ambientColor = primaryGlow.copy(alpha = 0.35f),
                    spotColor = primaryGlow.copy(alpha = 0.45f)
                )
                .clip(RoundedCornerShape(30.dp))
                .background(
                    if (isDark) {
                        Color(0xFF231F1D).copy(alpha = 0.92f)
                    } else {
                        Color.White.copy(alpha = 0.92f)
                    }
                )
                .border(
                    width = 1.dp,
                    color = if (isDark) {
                        WarmAlabaster.copy(alpha = 0.14f)
                    } else {
                        colors.stone.copy(alpha = 0.28f)
                    },
                    shape = RoundedCornerShape(30.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            PlatformBrandIcon(
                packageName = rule.packageName,
                contentDescription = "${rule.displayName} official logo",
                size = 86.dp,
                cornerRadius = 22.dp,
                dimmed = !rule.shieldEnabled
            )
        }

        // Top-right short-form scope pill badge (REELS, SHORTS, SPOTLIGHT, etc.)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(colors.frostedPill)
                .border(
                    width = 0.75.dp,
                    color = if (isDark) WarmAlabaster.copy(alpha = 0.10f) else colors.stone.copy(alpha = 0.24f),
                    shape = RoundedCornerShape(999.dp)
                )
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text(
                text = scopeBadge,
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.espresso
            )
        }

        // Clean frosted brushed-glass seal when strict lockdown or focus lock is engaged (replaces '+' wallpaper)
        if (isLocked) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            colors.canvas.copy(alpha = if (colors.isDark) 0.14f else 0.12f),
                            colors.warmBronze.copy(alpha = if (colors.isDark) 0.24f else 0.18f)
                        )
                    )
                )
                val stripeStep = 18.dp.toPx()
                val stripeColor = if (colors.isDark) WarmAlabaster.copy(alpha = 0.032f) else colors.espresso.copy(alpha = 0.035f)
                var x = -size.height
                while (x < size.width + size.height) {
                    drawLine(stripeColor, Offset(x, 0f), Offset(x + size.height * 0.6f, size.height), strokeWidth = 0.9.dp.toPx())
                    x += stripeStep
                }
            }
        }
    }
}

/**
 * Atmospheric vignette with curved tick-marked radial dial slider (`15m`, `45m`, `90m`, `4h Deep`).
 * In Dark Mode: deep burnt umber (`#2E1B14`) fading into smoked glass (`rgba(18,16,14,0.78)`),
 * active ticks sweeping from `#5E544F` to glowing `#C86D5B`, alabaster thumb & circular action buttons.
 */
@Composable
fun CurvedRadialDialOverlay(
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (durationMinutes: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors

    val initialProgress = ((initialMinutes.coerceIn(15, 240) - 15).toFloat() / 225f).coerceIn(0f, 1f)
    var progress by remember { mutableFloatStateOf(initialProgress) }

    val snappedMinutes = (15 + (progress * 45f).roundToInt() * 5).coerceIn(15, 240)
    val isDeep = snappedMinutes >= 180
    val earnsVaultBonus = snappedMinutes >= 60

    val lastTickMinutes = remember { androidx.compose.runtime.mutableIntStateOf(snappedMinutes) }
    fun updateProgress(next: Float) {
        progress = next.coerceIn(0f, 1f)
        val nextSnap = (15 + (progress * 45f).roundToInt() * 5).coerceIn(15, 240)
        if (nextSnap != lastTickMinutes.intValue) {
            lastTickMinutes.intValue = nextSnap
            AccessSoundEngine.playDialTick(progress)
            AccessHapticEngine.dialDetent(progress)
        }
    }

    val heroLabel = when {
        snappedMinutes >= 240 -> "4h Deep"
        snappedMinutes >= 60 && snappedMinutes % 60 == 0 -> "${snappedMinutes / 60}h"
        snappedMinutes > 60 -> "${snappedMinutes / 60}h ${snappedMinutes % 60}m"
        else -> "${snappedMinutes}m"
    }

    val vignetteStops = if (colors.isDark) {
        arrayOf(
            0.0f to Color(0xEC100E0C),
            0.40f to Color(0xF218120F),
            0.74f to colors.warmBronze.copy(alpha = 0.98f),
            1.0f to SmokedBasaltCanvas
        )
    } else {
        arrayOf(
            0.0f to Color(0xEB221916),
            0.40f to Color(0xF53B271F),
            0.74f to colors.warmBronze.copy(alpha = 0.98f),
            1.0f to colors.espresso
        )
    }

    val overlayTextColor = WarmAlabaster
    val dialActionBg = WarmAlabaster
    val dialActionFg = SmokedBasaltCanvas

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colorStops = vignetteStops))
            .clickable(enabled = true, onClick = {})
    ) {
        if (isDeep || colors.isDark) {
            PlusDotMatrixOverlay(
                modifier = Modifier.fillMaxSize(),
                color = WarmAlabaster.copy(alpha = if (isDeep) 0.08f else 0.04f),
                spacingDp = 24.dp
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 52.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (isDeep) "DEEP FOCUS OVERRIDE" else "INSTANT FOCUS LOCKDOWN",
                style = AccessMonoStyles.TelemetrySmall,
                color = overlayTextColor.copy(alpha = 0.78f),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = heroLabel,
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 58.sp),
                color = overlayTextColor,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Overrides open Calendar windows • Blocks all Reels & Shorts",
                style = MaterialTheme.typography.bodyMedium,
                color = overlayTextColor.copy(alpha = 0.80f),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (earnsVaultBonus) colors.terracotta.copy(alpha = 0.90f)
                        else WarmAlabaster.copy(alpha = 0.14f)
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    text = if (earnsVaultBonus) {
                        "COMPLETE FOR +${snappedMinutes * 3} PTS & +15m PERMANENT VAULT"
                    } else {
                        "COMPLETE FOR +${snappedMinutes * 3} FOCUS PTS • 60m+ EARNS +15m VAULT"
                    },
                    style = AccessMonoStyles.TelemetrySmall,
                    color = WarmAlabaster
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Curved Tick-Marked Radial Dial Slider
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                updateProgress(computeArcProgress(offset, size.width.toFloat(), size.height.toFloat()))
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                updateProgress(computeArcProgress(change.position, size.width.toFloat(), size.height.toFloat()))
                            }
                        }
                        .testTag("radial_dial_slider")
                ) {
                    val radius = size.width * 0.44f
                    val center = Offset(size.width / 2f, radius + 24.dp.toPx())
                    val startAngleDeg = 205.0
                    val sweepAngleDeg = 130.0
                    val tickCount = 31

                    val activeTickColor = if (colors.isDark) colors.terracotta else WarmAlabaster
                    val inactiveTickColor = if (colors.isDark) colors.stone else WarmAlabaster.copy(alpha = 0.30f)

                    for (i in 0 until tickCount) {
                        val t = i.toFloat() / (tickCount - 1)
                        val angleRad = Math.toRadians(startAngleDeg + t * sweepAngleDeg)
                        val isMajor = i % 5 == 0
                        val innerR = radius - if (isMajor) 14.dp.toPx() else 8.dp.toPx()
                        val outerR = radius + if (isMajor) 4.dp.toPx() else 0f
                        val start = Offset(
                            center.x + (cos(angleRad) * innerR).toFloat(),
                            center.y + (sin(angleRad) * innerR).toFloat()
                        )
                        val end = Offset(
                            center.x + (cos(angleRad) * outerR).toFloat(),
                            center.y + (sin(angleRad) * outerR).toFloat()
                        )
                        if (t <= progress && colors.isDark) {
                            drawLine(
                                color = colors.accentGlow,
                                start = start,
                                end = end,
                                strokeWidth = if (isMajor) 6.dp.toPx() else 4.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        drawLine(
                            color = if (t <= progress) activeTickColor else inactiveTickColor,
                            start = start,
                            end = end,
                            strokeWidth = if (isMajor) 2.2.dp.toPx() else 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Active alabaster thumb on arc with ambient ember glow
                    val thumbAngleRad = Math.toRadians(startAngleDeg + progress * sweepAngleDeg)
                    val thumbCenter = Offset(
                        center.x + (cos(thumbAngleRad) * radius).toFloat(),
                        center.y + (sin(thumbAngleRad) * radius).toFloat()
                    )
                    drawCircle(
                        color = colors.terracotta.copy(alpha = 0.32f),
                        radius = 22.dp.toPx(),
                        center = thumbCenter
                    )
                    drawCircle(
                        color = WarmAlabaster,
                        radius = 13.dp.toPx(),
                        center = thumbCenter
                    )
                    drawCircle(
                        color = if (isDeep) SmokedBasaltCanvas else colors.terracotta,
                        radius = 4.dp.toPx(),
                        center = thumbCenter
                    )
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        "15m" to 0.0f,
                        "45m" to (30f / 225f),
                        "90m" to (75f / 225f),
                        "2h" to (105f / 225f),
                        "4h Deep" to 1.0f
                    ).forEach { (label, snap) ->
                        val active = kotlin.math.abs(progress - snap) < 0.09f
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    AccessHapticEngine.dialDetent(snap)
                                    updateProgress(snap)
                                }
                                .padding(horizontal = 10.dp, vertical = 12.dp)
                                .testTag("dial_preset_${label.lowercase().replace(" ", "_")}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = AccessMonoStyles.TelemetrySmall,
                                color = if (active) WarmAlabaster else WarmAlabaster.copy(alpha = 0.58f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Floating circular alabaster action buttons (`<` and `✓`)
            val cancelInteraction = remember { MutableInteractionSource() }
            val confirmInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = {
                        AccessHapticEngine.tapLight()
                        onDismiss()
                    },
                    interactionSource = cancelInteraction,
                    shape = CircleShape,
                    color = dialActionBg,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(58.dp)
                        .tactilePressScale(cancelInteraction, pressedScale = 0.92f)
                        .testTag("radial_dial_cancel")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Cancel focus lockdown",
                            tint = dialActionFg
                        )
                    }
                }

                Text(
                    text = "TURN DIAL TO LOCK IN",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = WarmAlabaster.copy(alpha = 0.65f)
                )

                Surface(
                    onClick = {
                        AccessHapticEngine.lockEngaged()
                        onConfirm(snappedMinutes)
                    },
                    interactionSource = confirmInteraction,
                    shape = CircleShape,
                    color = dialActionBg,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(58.dp)
                        .tactilePressScale(confirmInteraction, pressedScale = 0.92f)
                        .testTag("radial_dial_confirm")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Engage Focus Lockdown",
                            tint = colors.terracotta
                        )
                    }
                }
            }
        }
    }
    }
}

private fun computeArcProgress(offset: Offset, width: Float, height: Float): Float {
    val radius = width * 0.44f
    val cx = width / 2f
    val cy = radius + height * 0.16f
    val angle = atan2((offset.y - cy).toDouble(), (offset.x - cx).toDouble()) * (180.0 / PI)
    val normalized = if (angle < 0) angle + 360.0 else angle
    return ((normalized - 205.0) / 130.0).toFloat().coerceIn(0f, 1f)
}

/**
 * Edge-to-Edge Borderless Dot Matrix Heatmap shifting from translucent low heat to solid terracotta / ember terracotta.
 */
@Composable
fun EdgeToEdgeDotMatrixHeatmap(
    records: List<DailyWellbeingEntity>,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val dayFmt = remember { SimpleDateFormat("EEE", Locale.US) }
    val keyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }

    val columnsData = remember(records) {
        val byKey = records.associateBy { it.dateKey }
        val todayCal = Calendar.getInstance()
        val recentCols = (-13..0).map { offset ->
            val cal = (todayCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            val key = keyFmt.format(cal.time)
            val rec = byKey[key]
            val totalBlocked = (rec?.shortFormBlocked ?: 0) + (rec?.feedsBlocked ?: 0)
            HeatmapDayCol(
                label = if (offset == 0) "Now" else dayFmt.format(cal.time),
                count = totalBlocked
            )
        }
        val recentSum = recentCols.sumOf { it.count }
        if (recentSum > 0) {
            Triple(recentCols, false, recentSum)
        } else {
            val latestActive = records
                .filter { (it.shortFormBlocked + it.feedsBlocked) > 0 }
                .maxByOrNull { it.dateKey }
            if (latestActive != null) {
                val anchor = runCatching { keyFmt.parse(latestActive.dateKey) }.getOrNull()
                if (anchor != null) {
                    val anchorCal = Calendar.getInstance().apply { time = anchor }
                    val activeCols = (-13..0).map { offset ->
                        val cal = (anchorCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
                        val key = keyFmt.format(cal.time)
                        val rec = byKey[key]
                        val totalBlocked = (rec?.shortFormBlocked ?: 0) + (rec?.feedsBlocked ?: 0)
                        HeatmapDayCol(
                            label = if (offset == 0) dayFmt.format(cal.time) else dayFmt.format(cal.time),
                            count = totalBlocked
                        )
                    }
                    Triple(activeCols, true, activeCols.sumOf { it.count })
                } else {
                    Triple(recentCols, false, 0)
                }
            } else {
                Triple(recentCols, false, 0)
            }
        }
    }
    val columns = columnsData.first
    val isLastActiveWindow = columnsData.second
    val peakValue = (columns.maxOfOrNull { it.count } ?: 0).coerceAtLeast(8)
    val topPeaks = remember(columns) {
        columns.mapIndexed { idx, col -> idx to col }
            .filter { it.second.count > 0 }
            .sortedByDescending { it.second.count }
            .take(3)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (topPeaks.isEmpty()) {
                Text(
                    text = "LIVE MATRIX • NO BLOCKS YET",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
                Text(
                    text = "14D WINDOW",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.terracotta
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    topPeaks.forEach { (_, col) ->
                        Text(
                            text = "${col.label}: ${col.count}",
                            style = AccessMonoStyles.TelemetryMedium,
                            color = colors.espresso
                        )
                    }
                }
                if (isLastActiveWindow) {
                    Text(
                        text = "LAST ACTIVE 14D",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.terracotta
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .padding(horizontal = 16.dp)
        ) {
            val cols = columns.size
            val rows = 10
            val squareSize = 6.dp.toPx()
            val corner = 2.dp.toPx()
            val colStep = size.width / cols
            val rowStep = size.height / rows

            columns.forEachIndexed { colIndex, col ->
                val ratio = if (col.count == 0) 0f else (col.count.toFloat() / peakValue.toFloat()).coerceIn(0.15f, 1f)
                val filledRows = if (col.count == 0) 1 else (ratio * rows).roundToInt().coerceIn(2, rows)
                val x = colIndex * colStep + (colStep - squareSize) / 2f

                for (r in 0 until rows) {
                    val rowFromBottom = rows - 1 - r
                    val y = r * rowStep + (rowStep - squareSize) / 2f
                    val cellColor = when {
                        col.count == 0 && rowFromBottom == 0 -> colors.heatLow.copy(alpha = 0.65f)
                        col.count == 0 -> colors.stone.copy(alpha = if (colors.isDark) 0.25f else 0.22f)
                        rowFromBottom >= filledRows -> colors.stone.copy(alpha = if (colors.isDark) 0.18f else 0.16f)
                        else -> {
                            val intensity = (rowFromBottom + 1).toFloat() / rows.toFloat()
                            when {
                                intensity >= 0.65f -> colors.terracotta
                                intensity >= 0.35f -> colors.heatMid
                                else -> colors.heatLow
                            }
                        }
                    }
                    drawRoundRect(
                        color = cellColor,
                        topLeft = Offset(x, y),
                        size = Size(squareSize, squareSize),
                        cornerRadius = CornerRadius(corner, corner)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf(columns.first().label, columns[4].label, columns[9].label, columns.last().label).forEach { lbl ->
                Text(
                    text = lbl.uppercase(),
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
            }
        }
    }
}

private data class HeatmapDayCol(
    val label: String,
    val count: Int
)

/**
 * Floating centered 5-tab pill navigation (`999dp` radius) anchored over canvas bottom,
 * featuring a spring-gliding terracotta active circle, subtle icon lift, and watch-tick haptics.
 */
@Composable
fun FloatingPillNavBar(
    current: AccessDestination,
    onSelect: (AccessDestination) -> Unit,
    unclaimedRewardCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val destinations = AccessDestination.entries
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)
    val itemSize = 50.dp
    val itemSpacing = 6.dp
    val indicatorOffset by animateDpAsState(
        targetValue = (itemSize + itemSpacing) * selectedIndex,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "floating_nav_indicator"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.32f to colors.canvas.copy(alpha = 0.72f),
                        0.68f to colors.canvas.copy(alpha = 0.94f),
                        1.0f to colors.canvas
                    )
                )
            )
            .navigationBarsPadding()
            .padding(top = 28.dp, bottom = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = colors.card,
            shadowElevation = if (colors.isDark) 12.dp else 10.dp,
            modifier = Modifier
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(999.dp),
                    ambientColor = if (colors.isDark) Color.Black.copy(alpha = 0.55f) else colors.espresso.copy(alpha = 0.12f),
                    spotColor = if (colors.isDark) Color.Black.copy(alpha = 0.65f) else colors.espresso.copy(alpha = 0.14f)
                )
                .drawBehind {
                    if (colors.isDark) {
                        drawRoundRect(
                            color = colors.cardTopHighlight,
                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }
        ) {
            Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
                // Spring-gliding solid terracotta active orb with crisp specular inner rim
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .size(itemSize)
                        .clip(CircleShape)
                        .background(colors.terracotta)
                        .drawBehind {
                            drawCircle(
                                color = Color.White.copy(alpha = if (colors.isDark) 0.24f else 0.30f),
                                radius = (size.minDimension / 2f) - 1.dp.toPx(),
                                style = Stroke(width = 0.85.dp.toPx())
                            )
                        }
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    destinations.forEach { dest ->
                        val selected = dest == current
                        val iconTint by animateColorAsState(
                            targetValue = if (selected) colors.onTerracotta else colors.taupe,
                            label = "nav_icon_tint"
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.07f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "nav_icon_scale"
                        )
                        val icon = when (dest) {
                            AccessDestination.TODAY -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
                            AccessDestination.SHIELD -> if (selected) Icons.Rounded.Shield else Icons.Outlined.Shield
                            AccessDestination.NEURAL -> if (selected) Icons.Rounded.Psychology else Icons.Outlined.Psychology
                            AccessDestination.VAULT -> if (selected) Icons.Rounded.AccessTimeFilled else Icons.Outlined.AccessTime
                            AccessDestination.INSIGHTS -> if (selected) Icons.Rounded.BarChart else Icons.Outlined.BarChart
                        }
                        val interactionSource = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(itemSize)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null
                                ) {
                                    if (!selected) {
                                        AccessSoundEngine.playDialTick(0.55f)
                                        AccessHapticEngine.tabSelect()
                                        onSelect(dest)
                                    }
                                }
                                .testTag("nav_tab_${dest.route}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = dest.label,
                                tint = iconTint,
                                modifier = Modifier
                                    .size(23.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            if (dest == AccessDestination.INSIGHTS && unclaimedRewardCount > 0 && !selected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 9.dp, end = 9.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(colors.terracotta)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
