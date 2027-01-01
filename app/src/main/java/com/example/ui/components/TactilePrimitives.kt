package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.PlatformCategory
import com.example.domain.FocusRewardCurve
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
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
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
 * Rotatable curved bezel date dial above the Arc Reactor.
 * Drag horizontally (or tap any visible day) to smoothly rewind across up to 14 past days
 * with watch-detent haptics, calibrated rotating degree ticks, spring snap-to-center,
 * and a 1-tap `TODAY` jump pill whenever browsing another day.
 */
@Composable
fun CurvedDateScroller(
    days: List<DayStripItem>,
    selectedDateKey: String,
    onSelectDate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (days.isEmpty()) return
    val colors = AccessTokens.colors
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val selectedIdx = days.indexOfFirst { it.dateKey == selectedDateKey }.coerceIn(0, days.lastIndex)
    val todayItem = days.firstOrNull { it.offsetFromToday == 0 }
    val selectedItem = days[selectedIdx]
    val maxIdx = days.lastIndex.toFloat()

    val scrollIndex = remember { Animatable(selectedIdx.toFloat()) }
    val lastHapticIdx = remember { mutableIntStateOf(selectedIdx) }

    LaunchedEffect(selectedIdx) {
        lastHapticIdx.intValue = selectedIdx
        if (abs(scrollIndex.value - selectedIdx.toFloat()) > 0.01f) {
            scrollIndex.animateTo(
                targetValue = selectedIdx.toFloat(),
                animationSpec = spring(dampingRatio = 0.80f, stiffness = 340f)
            )
        }
    }

    val dialHeight = 96.dp
    val dayItemWidth = 64.dp
    val dayItemWidthPx = with(density) { dayItemWidth.toPx() }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(dialHeight)
                .clipToBounds()
                .pointerInput(days.size, dayItemWidthPx) {
                    val stepPx = (size.width / 5.15f).coerceAtLeast(dayItemWidthPx * 0.9f)
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val snapped = scrollIndex.value.roundToInt().coerceIn(0, days.lastIndex)
                            scope.launch {
                                scrollIndex.animateTo(
                                    targetValue = snapped.toFloat(),
                                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f)
                                )
                            }
                            if (days[snapped].dateKey != selectedDateKey) {
                                onSelectDate(days[snapped].dateKey)
                            }
                        },
                        onDragCancel = {
                            val snapped = scrollIndex.value.roundToInt().coerceIn(0, days.lastIndex)
                            scope.launch {
                                scrollIndex.animateTo(
                                    targetValue = snapped.toFloat(),
                                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f)
                                )
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val next = (scrollIndex.value - (dragAmount / stepPx)).coerceIn(0f, maxIdx)
                            scope.launch { scrollIndex.snapTo(next) }
                            val nearest = next.roundToInt().coerceIn(0, days.lastIndex)
                            if (nearest != lastHapticIdx.intValue) {
                                lastHapticIdx.intValue = nearest
                                val norm = if (maxIdx > 0f) nearest / maxIdx else 0.5f
                                AccessHapticEngine.dialDetent(norm)
                                AccessSoundEngine.playDialTick(0.45f + norm * 0.35f)
                                // Live preview update so the Arc Reactor & metrics respond as you dial!
                                onSelectDate(days[nearest].dateKey)
                            }
                        }
                    )
                }
                .testTag("home_date_dial")
        ) {
            val containerWidthPx = with(density) { maxWidth.toPx() }
            val stepPx = (containerWidthPx / 5.15f).coerceAtLeast(dayItemWidthPx * 0.9f)
            val displayIdx = scrollIndex.value
            val maxArcDropPx = with(density) { 18.dp.toPx() }

            // Calibrated rotating bezel arc & degree ticks behind date chips
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val arcBaseY = 74.dp.toPx()
                val arcCurvePx = 22.dp.toPx()
                val tickTop = Path().apply {
                    moveTo(12.dp.toPx(), arcBaseY + arcCurvePx * 0.85f)
                    quadraticTo(cx, arcBaseY - arcCurvePx * 0.85f, size.width - 12.dp.toPx(), arcBaseY + arcCurvePx * 0.85f)
                }
                drawPath(
                    path = tickTop,
                    color = colors.hairline.copy(alpha = if (colors.isDark) 0.55f else 0.65f),
                    style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                )

                // Draw moving calibrated bezel ticks (4 subdivisions per day)
                val ticksPerDay = 4
                val minTick = ((displayIdx - 3.2f) * ticksPerDay).toInt()
                val maxTick = ((displayIdx + 3.2f) * ticksPerDay).toInt()
                for (t in minTick..maxTick) {
                    val dayPos = t.toFloat() / ticksPerDay
                    if (dayPos < -0.25f || dayPos > maxIdx + 0.25f) continue
                    val dx = dayPos - displayIdx
                    val normX = (dx * stepPx) / (size.width / 2f)
                    if (abs(normX) > 0.96f) continue
                    val x = cx + dx * stepPx
                    val yBase = arcBaseY + (normX * normX) * arcCurvePx * 0.88f
                    val isMajor = t % ticksPerDay == 0
                    val tickH = if (isMajor) 9.dp.toPx() else 4.5.dp.toPx()
                    val edgeFade = (1f - abs(normX)).coerceIn(0f, 1f)
                    val tickColor = if (isMajor) {
                        if (abs(dx) < 0.35f) colors.terracotta else colors.taupe.copy(alpha = 0.68f * edgeFade)
                    } else {
                        colors.stone.copy(alpha = 0.55f * edgeFade)
                    }
                    drawLine(
                        color = tickColor,
                        start = Offset(x, yBase),
                        end = Offset(x, yBase + tickH),
                        strokeWidth = (if (isMajor) 1.6.dp else 1.dp).toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Fixed center crown pointer pip directly beneath the active date slot
                val pointerPath = Path().apply {
                    moveTo(cx, arcBaseY + 2.dp.toPx())
                    lineTo(cx - 4.dp.toPx(), arcBaseY + 9.dp.toPx())
                    lineTo(cx + 4.dp.toPx(), arcBaseY + 9.dp.toPx())
                    close()
                }
                drawPath(pointerPath, color = colors.terracotta)
            }

            // Visible curved day pills smoothly rotating along the arc
            val centerX = (containerWidthPx - dayItemWidthPx) / 2f
            val baseTopY = with(density) { 4.dp.toPx() }

            days.forEachIndexed { index, item ->
                val dx = index - displayIdx
                if (abs(dx) > 2.95f) return@forEachIndexed
                val isCentered = abs(dx) < 0.42f
                val isSelected = item.dateKey == selectedDateKey
                val curveDrop = ((dx * dx) / 4f).coerceIn(0f, 1.4f) * maxArcDropPx
                val itemAlpha = (1f - abs(dx) * 0.32f).coerceIn(0.14f, 1f)
                val itemScale = (1f - abs(dx) * 0.08f).coerceIn(0.76f, 1f)
                val offsetX = (centerX + dx * stepPx).roundToInt()
                val offsetY = (baseTopY + curveDrop).roundToInt()

                Column(
                    modifier = Modifier
                        .offset { IntOffset(offsetX, offsetY) }
                        .width(dayItemWidth)
                        .graphicsLayer {
                            alpha = itemAlpha
                            scaleX = itemScale
                            scaleY = itemScale
                        }
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (isCentered) colors.card else Color.Transparent
                        )
                        .then(
                            if (isCentered) {
                                Modifier.border(
                                    0.75.dp,
                                    colors.terracotta.copy(alpha = if (colors.isDark) 0.45f else 0.35f),
                                    RoundedCornerShape(999.dp)
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clickable {
                            if (!isSelected) {
                                AccessHapticEngine.dialDetent(if (maxIdx > 0f) index / maxIdx else 0.5f)
                                AccessSoundEngine.playDialTick(0.6f)
                                onSelectDate(item.dateKey)
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 9.dp)
                        .testTag("date_arc_${item.dateKey}"),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (item.offsetFromToday == 0) "NOW" else item.dayShort.uppercase(Locale.US),
                        style = AccessMonoStyles.TelemetrySmall,
                        color = if (isCentered || item.offsetFromToday == 0) colors.terracotta else colors.taupe,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = item.dayNumber,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (isCentered) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = colors.espresso,
                        maxLines = 1
                    )
                }
            }
        }

        // Compact dial caption / 1-tap Today jump pill when rewound
        Spacer(modifier = Modifier.height(2.dp))
        if (selectedItem.offsetFromToday != 0 && todayItem != null) {
            val offsetLabel = when {
                selectedItem.offsetFromToday == -1 -> "YESTERDAY"
                selectedItem.offsetFromToday < 0 -> "${abs(selectedItem.offsetFromToday)}D AGO"
                selectedItem.offsetFromToday == 1 -> "TOMORROW"
                else -> "IN ${selectedItem.offsetFromToday}D"
            }
            Surface(
                onClick = {
                    AccessHapticEngine.tabSelect()
                    AccessSoundEngine.playDialTick(0.7f)
                    onSelectDate(todayItem.dateKey)
                },
                shape = RoundedCornerShape(999.dp),
                color = colors.terracotta.copy(alpha = if (colors.isDark) 0.18f else 0.13f),
                border = BorderStroke(
                    0.75.dp,
                    colors.terracotta.copy(alpha = 0.40f)
                ),
                modifier = Modifier.testTag("date_dial_jump_today")
            ) {
                Text(
                    text = "$offsetLabel • JUMP TO TODAY ↩",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.terracotta,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        } else {
            Text(
                text = "← TURN DIAL TO REWIND 14D →",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe.copy(alpha = 0.72f)
            )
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
    isLocked: Boolean = rule.shieldEnabled && rule.strictLockdown,
    pedestalSize: Dp = 116.dp,
    logoSize: Dp = 86.dp,
    pedestalCornerRadius: Dp = 30.dp,
    showScopeBadge: Boolean = true,
    logoOffsetY: Dp = 0.dp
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
        // Density-independent directional brand-tinted studio lighting wash
        Canvas(modifier = Modifier.fillMaxSize()) {
            val glowCenter = Offset(size.width / 2f, size.height / 2f + logoOffsetY.toPx())
            val glowR = size.maxDimension * 0.72f
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryGlow.copy(alpha = (if (isDark) 0.40f else 0.24f) * dimAlpha),
                        secondaryGlow.copy(alpha = (if (isDark) 0.16f else 0.08f) * dimAlpha),
                        Color.Transparent
                    ),
                    center = glowCenter,
                    radius = glowR.coerceAtLeast(180f)
                )
            )

            // Recessed machined concentric precision target rings
            val baseR = size.minDimension * 0.36f
            val ringTint = if (isDark) WarmAlabaster else colors.espresso
            drawCircle(color = ringTint.copy(alpha = if (isDark) 0.08f else 0.06f), radius = baseR, center = glowCenter, style = Stroke(width = 0.85.dp.toPx()))
            drawCircle(color = ringTint.copy(alpha = if (isDark) 0.05f else 0.04f), radius = baseR * 1.28f, center = glowCenter, style = Stroke(width = 0.75.dp.toPx()))
            drawCircle(color = ringTint.copy(alpha = if (isDark) 0.03f else 0.025f), radius = baseR * 1.62f, center = glowCenter, style = Stroke(width = 0.65.dp.toPx()))
            drawLine(color = ringTint.copy(alpha = if (isDark) 0.06f else 0.05f), start = Offset(glowCenter.x - baseR * 1.45f, glowCenter.y), end = Offset(glowCenter.x - baseR * 0.94f, glowCenter.y), strokeWidth = 0.8.dp.toPx())
            drawLine(color = ringTint.copy(alpha = if (isDark) 0.06f else 0.05f), start = Offset(glowCenter.x + baseR * 0.94f, glowCenter.y), end = Offset(glowCenter.x + baseR * 1.45f, glowCenter.y), strokeWidth = 0.8.dp.toPx())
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
                .offset(y = logoOffsetY)
                .size(pedestalSize)
                .shadow(
                    elevation = if (isDark) 22.dp else 14.dp,
                    shape = RoundedCornerShape(pedestalCornerRadius),
                    ambientColor = primaryGlow.copy(alpha = 0.42f),
                    spotColor = primaryGlow.copy(alpha = 0.52f)
                )
                .clip(RoundedCornerShape(pedestalCornerRadius))
                .background(
                    if (isDark) {
                        Color(0xFF231F1D).copy(alpha = 0.94f)
                    } else {
                        Color.White.copy(alpha = 0.94f)
                    }
                )
                .border(
                    width = 1.dp,
                    color = if (isDark) {
                        WarmAlabaster.copy(alpha = 0.14f)
                    } else {
                        colors.stone.copy(alpha = 0.28f)
                    },
                    shape = RoundedCornerShape(pedestalCornerRadius)
                ),
            contentAlignment = Alignment.Center
        ) {
            PlatformBrandIcon(
                packageName = rule.packageName,
                contentDescription = "${rule.displayName} official logo",
                size = logoSize,
                cornerRadius = (logoSize * 0.26f),
                dimmed = !rule.shieldEnabled
            )
        }

        // Top-right short-form scope pill badge (REELS, SHORTS, SPOTLIGHT, etc.)
        if (showScopeBadge) {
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
        }

        // Clean frosted brushed-glass seal when strict lockdown or focus lock is engaged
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
    guardedAppCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors

    val minM = FocusRewardCurve.MIN_DURATION_MINUTES.toFloat()
    val spanM = (FocusRewardCurve.MAX_DURATION_MINUTES - FocusRewardCurve.MIN_DURATION_MINUTES).toFloat()
    val initialProgress = ((initialMinutes.coerceIn(15, 240) - minM) / spanM).coerceIn(0f, 1f)
    var progress by remember { mutableFloatStateOf(initialProgress) }

    val snappedMinutes = (FocusRewardCurve.MIN_DURATION_MINUTES + (progress * 45f).roundToInt() * FocusRewardCurve.STEP_MINUTES)
        .coerceIn(FocusRewardCurve.MIN_DURATION_MINUTES, FocusRewardCurve.MAX_DURATION_MINUTES)
    val isDeep = snappedMinutes >= 180
    val vaultRewardMinutes = FocusRewardCurve.vaultRewardMinutes(snappedMinutes)
    val pointsEarned = FocusRewardCurve.pointsForSession(snappedMinutes)
    val sweetSpot = FocusRewardCurve.sweetSpotAt(snappedMinutes)
    val nextSweet = FocusRewardCurve.nextSweetSpotAfter(snappedMinutes)

    val lastTickMinutes = remember { mutableIntStateOf(snappedMinutes) }
    fun updateProgress(next: Float) {
        progress = next.coerceIn(0f, 1f)
        val nextSnap = (FocusRewardCurve.MIN_DURATION_MINUTES + (progress * 45f).roundToInt() * FocusRewardCurve.STEP_MINUTES)
            .coerceIn(FocusRewardCurve.MIN_DURATION_MINUTES, FocusRewardCurve.MAX_DURATION_MINUTES)
        if (nextSnap != lastTickMinutes.intValue) {
            lastTickMinutes.intValue = nextSnap
            AccessSoundEngine.playDialTick(progress)
            if (FocusRewardCurve.isSweetSpot(nextSnap)) {
                AccessHapticEngine.lockEngaged()
            } else {
                AccessHapticEngine.dialDetent(progress)
            }
        }
    }

    val heroLabel = FocusRewardCurve.formatDurationCompact(snappedMinutes)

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
    val scopeBadge = if (guardedAppCount > 0) {
        "ALL $guardedAppCount ENABLED APPS"
    } else {
        "ALL ENABLED APPS"
    }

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
                text = if (isDeep) "DEEP FOCUS • $scopeBadge" else "UNIVERSAL FOCUS • $scopeBadge",
                style = AccessMonoStyles.TelemetrySmall,
                color = overlayTextColor.copy(alpha = 0.80f),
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
                text = "Locks Reels & Shorts across every enabled app • Overrides Calendar windows",
                style = MaterialTheme.typography.bodyMedium,
                color = overlayTextColor.copy(alpha = 0.80f),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (sweetSpot != null) colors.terracotta
                        else WarmAlabaster.copy(alpha = 0.16f)
                    )
                    .then(
                        if (sweetSpot != null) {
                            Modifier.border(1.dp, WarmAlabaster.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (sweetSpot != null) {
                        "★ SWEET SPOT • +${vaultRewardMinutes}m VAULT (+${sweetSpot.bonusDeltaMinutes}m BONUS) • +$pointsEarned PTS"
                    } else {
                        "+${vaultRewardMinutes}m PERMANENT VAULT • +$pointsEarned PTS"
                    },
                    style = AccessMonoStyles.TelemetrySmall,
                    color = WarmAlabaster,
                    textAlign = TextAlign.Center
                )
            }
            if (sweetSpot == null && nextSweet != null && nextSweet.durationMinutes - snappedMinutes <= 30) {
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = "Dial +${nextSweet.durationMinutes - snappedMinutes}m to ${nextSweet.shortLabel} ★ for +${nextSweet.rewardMinutes}m Vault",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.terracotta.copy(alpha = 0.95f),
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Curved Tick-Marked Radial Dial Slider with highlighted Sweet-Spot pips
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(174.dp),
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

                    // Sweet-spot diamond markers along the outer bezel rim
                    FocusRewardCurve.sweetSpots.forEach { spot ->
                        val t = (spot.durationMinutes - minM) / spanM
                        val angleRad = Math.toRadians(startAngleDeg + t * sweepAngleDeg)
                        val pipR = radius + 12.dp.toPx()
                        val px = center.x + (cos(angleRad) * pipR).toFloat()
                        val py = center.y + (sin(angleRad) * pipR).toFloat()
                        val isHit = snappedMinutes == spot.durationMinutes
                        val diamondSize = (if (isHit) 5.5.dp else 3.8.dp).toPx()
                        val diamond = Path().apply {
                            moveTo(px, py - diamondSize)
                            lineTo(px + diamondSize, py)
                            lineTo(px, py + diamondSize)
                            lineTo(px - diamondSize, py)
                            close()
                        }
                        drawPath(
                            path = diamond,
                            color = if (isHit || t <= progress) WarmAlabaster else colors.terracotta.copy(alpha = 0.88f)
                        )
                    }

                    // Active alabaster thumb on arc with ambient ember glow
                    val thumbAngleRad = Math.toRadians(startAngleDeg + progress * sweepAngleDeg)
                    val thumbCenter = Offset(
                        center.x + (cos(thumbAngleRad) * radius).toFloat(),
                        center.y + (sin(thumbAngleRad) * radius).toFloat()
                    )
                    drawCircle(
                        color = colors.terracotta.copy(alpha = if (sweetSpot != null) 0.52f else 0.32f),
                        radius = (if (sweetSpot != null) 25.dp else 22.dp).toPx(),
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
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        "15m" to 0.0f,
                        "1h" to (45f / 225f),
                        "2h" to (105f / 225f),
                        "2h15★" to (120f / 225f),
                        "4h Deep" to 1.0f
                    ).forEach { (label, snap) ->
                        val active = abs(progress - snap) < 0.03f
                        val isStar = label.contains("★")
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    if (isStar) AccessHapticEngine.lockEngaged() else AccessHapticEngine.dialDetent(snap)
                                    updateProgress(snap)
                                }
                                .padding(horizontal = 8.dp, vertical = 12.dp)
                                .testTag("dial_preset_${label.lowercase().replace(" ", "_").replace("★", "star")}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = AccessMonoStyles.TelemetrySmall,
                                color = when {
                                    active -> WarmAlabaster
                                    isStar -> colors.terracotta.copy(alpha = 0.95f)
                                    else -> WarmAlabaster.copy(alpha = 0.58f)
                                }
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
 * Signature 14-column × 10-row Dot Matrix Calendar Heatmap restored to its initial
 * full vertical height while keeping the Stark selected-day updates: spotlight dimming
 * of unfocused days, vertical laser hairline, glowing top diamond pointer, active bottom
 * indicator bar, day-number axis, paging controls, and tap/scrub support.
 */
@Composable
fun EdgeToEdgeDotMatrixHeatmap(
    records: List<DailyWellbeingEntity>,
    strictDateKeys: Set<String> = emptySet(),
    selectedDateKey: String? = null,
    onSelectDate: ((String) -> Unit)? = null,
    windowOffset: Int = 0,
    onWindowOffsetChange: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val dayFmt = remember { SimpleDateFormat("EEE", Locale.US) }
    val rangeFmt = remember { SimpleDateFormat("MMM d", Locale.US) }
    val keyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val todayKey = remember { keyFmt.format(Calendar.getInstance().time) }

    val windowDays = 14
    val oldestOffsetWindows = remember(records) {
        val oldestKey = records.minByOrNull { it.dateKey }?.dateKey ?: todayKey
        val oldestMs = runCatching { keyFmt.parse(oldestKey)?.time }.getOrNull() ?: System.currentTimeMillis()
        val daysBack = ((System.currentTimeMillis() - oldestMs) / 86_400_000L).coerceAtLeast(0L)
        (daysBack / windowDays.toLong()).toInt().coerceIn(0, 12)
    }
    val clampedOffset = windowOffset.coerceIn(0, oldestOffsetWindows)

    val byKey = remember(records) { records.associateBy { it.dateKey } }
    val windowData = remember(byKey, clampedOffset, strictDateKeys) {
        val anchorCal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -(clampedOffset * windowDays))
        }
        val builtCols = (-(windowDays - 1)..0).map { offset ->
            val cal = (anchorCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            val key = keyFmt.format(cal.time)
            val rec = byKey[key]
            val totalBlocked = (rec?.shortFormBlocked ?: 0) + (rec?.feedsBlocked ?: 0)
            HeatmapDayCol(
                dateKey = key,
                label = if (key == todayKey) "NOW" else dayFmt.format(cal.time).uppercase(Locale.US),
                dayNumber = SimpleDateFormat("d", Locale.US).format(cal.time),
                shortDate = rangeFmt.format(cal.time),
                detailDate = "",
                count = totalBlocked,
                isStrict = key in strictDateKeys,
                isToday = key == todayKey
            )
        }
        val label = "${builtCols.first().shortDate.uppercase(Locale.US)} – ${builtCols.last().shortDate.uppercase(Locale.US)} • 14D"
        Pair(builtCols, label)
    }
    val columns = windowData.first
    val rangeLabel = windowData.second
    val peakValue = (columns.maxOfOrNull { it.count } ?: 0).coerceAtLeast(8)
    val lastColKey = remember { mutableIntStateOf(-1) }
    val selectedIdx = columns.indexOfFirst { it.dateKey == selectedDateKey }.let { if (it >= 0) it else columns.lastIndex }
    val activeCol = columns[selectedIdx]

    fun pickColumnAt(x: Float, width: Float) {
        if (onSelectDate == null || width <= 0f) return
        val idx = ((x / width) * columns.size).toInt().coerceIn(0, columns.lastIndex)
        if (idx != lastColKey.intValue) {
            lastColKey.intValue = idx
            AccessHapticEngine.dialDetent(idx.toFloat() / columns.lastIndex.coerceAtLeast(1))
            AccessSoundEngine.playDialTick(0.45f + (idx.toFloat() / windowDays.toFloat()) * 0.35f)
            onSelectDate(columns[idx].dateKey)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Window pager & selected-day chip header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.terracotta.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
                    border = BorderStroke(0.75.dp, colors.terracotta.copy(alpha = 0.36f))
                ) {
                    Text(
                        text = "${activeCol.shortDate.uppercase(Locale.US)} • ${activeCol.count} BLOCKED",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.terracotta,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = rangeLabel,
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }

            if (onWindowOffsetChange != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canGoOlder = clampedOffset < oldestOffsetWindows
                    val canGoNewer = clampedOffset > 0
                    if (canGoNewer) {
                        Surface(
                            onClick = {
                                AccessHapticEngine.tabSelect()
                                onWindowOffsetChange(0)
                                onSelectDate?.invoke(todayKey)
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = colors.card
                        ) {
                            Text(
                                text = "NOW",
                                style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 9.sp),
                                color = colors.terracotta,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            if (canGoOlder) {
                                AccessHapticEngine.tabSelect()
                                onWindowOffsetChange(clampedOffset + 1)
                            }
                        },
                        enabled = canGoOlder,
                        shape = CircleShape,
                        color = colors.card,
                        modifier = Modifier
                            .size(34.dp)
                            .alpha(if (canGoOlder) 1f else 0.35f)
                            .testTag("heatmap_prev_window")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "Previous 14 days",
                                tint = colors.espresso,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            if (canGoNewer) {
                                AccessHapticEngine.tabSelect()
                                onWindowOffsetChange(clampedOffset - 1)
                            }
                        },
                        enabled = canGoNewer,
                        shape = CircleShape,
                        color = colors.card,
                        modifier = Modifier
                            .size(34.dp)
                            .alpha(if (canGoNewer) 1f else 0.35f)
                            .testTag("heatmap_next_window")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Next 14 days",
                                tint = colors.espresso,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Full-height 14×10 Dot Matrix (matches initial 148dp matrix height + pointer/beacon space)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(172.dp)
                .padding(horizontal = 16.dp)
                .pointerInput(columns, onSelectDate) {
                    detectTapGestures { offset ->
                        lastColKey.intValue = -1
                        pickColumnAt(offset.x, size.width.toFloat())
                    }
                }
                .pointerInput(columns, onSelectDate) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset -> pickColumnAt(offset.x, size.width.toFloat()) },
                        onDragEnd = { lastColKey.intValue = -1 },
                        onDragCancel = { lastColKey.intValue = -1 },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            pickColumnAt(change.position.x, size.width.toFloat())
                        }
                    )
                }
                .testTag("interactive_heatmap_canvas")
        ) {
            val cols = columns.size
            val rows = 10
            val topPointerSpace = 14.dp.toPx()
            val bottomBeaconSpace = 10.dp.toPx()
            val matrixHeight = size.height - topPointerSpace - bottomBeaconSpace
            val colStep = size.width / cols
            val rowStep = matrixHeight / rows

            // Vertical precision caliper hairline behind selected column
            val activeCx = selectedIdx * colStep + colStep / 2f
            drawLine(
                color = colors.terracotta.copy(alpha = if (colors.isDark) 0.44f else 0.32f),
                start = Offset(activeCx, topPointerSpace - 2.dp.toPx()),
                end = Offset(activeCx, size.height - bottomBeaconSpace + 2.dp.toPx()),
                strokeWidth = 1.2.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Glowing top diamond pointer hovering over the selected day
            val dHalf = 4.2.dp.toPx()
            val dy = 5.dp.toPx()
            val diamond = Path().apply {
                moveTo(activeCx, dy - dHalf)
                lineTo(activeCx + dHalf, dy)
                lineTo(activeCx, dy + dHalf)
                lineTo(activeCx - dHalf, dy)
                close()
            }
            drawCircle(
                color = colors.terracotta.copy(alpha = 0.25f),
                radius = 9.dp.toPx(),
                center = Offset(activeCx, dy)
            )
            drawPath(diamond, color = colors.terracotta)

            columns.forEachIndexed { colIndex, col ->
                val isSelectedCol = colIndex == selectedIdx
                val colCx = colIndex * colStep + colStep / 2f
                val dimFactor = if (isSelectedCol) 1f else 0.46f
                val squareSize = (if (isSelectedCol) 7.4.dp else 6.dp).toPx()
                val corner = (if (isSelectedCol) 2.5.dp else 2.dp).toPx()
                val ratio = if (col.count == 0) 0f else (col.count.toFloat() / peakValue.toFloat()).coerceIn(0.15f, 1f)
                val filledRows = if (col.count == 0) 1 else (ratio * rows).roundToInt().coerceIn(2, rows)
                val x = colCx - squareSize / 2f

                for (r in 0 until rows) {
                    val rowFromBottom = rows - 1 - r
                    val y = topPointerSpace + r * rowStep + (rowStep - squareSize) / 2f
                    val baseColor = when {
                        col.count == 0 && rowFromBottom == 0 -> colors.heatLow.copy(alpha = if (isSelectedCol) 0.95f else 0.65f)
                        col.count == 0 -> colors.stone.copy(alpha = if (colors.isDark) 0.26f else 0.22f)
                        rowFromBottom >= filledRows -> colors.stone.copy(alpha = if (colors.isDark) 0.18f else 0.15f)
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
                        color = baseColor.copy(alpha = baseColor.alpha * dimFactor),
                        topLeft = Offset(x, y),
                        size = Size(squareSize, squareSize),
                        cornerRadius = CornerRadius(corner, corner)
                    )
                }

                // Bottom active indicator bar directly below the selected column
                if (isSelectedCol) {
                    val pillW = 14.dp.toPx()
                    val pillH = 3.dp.toPx()
                    drawRoundRect(
                        color = colors.terracotta,
                        topLeft = Offset(colCx - pillW / 2f, size.height - 4.5.dp.toPx()),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(pillH / 2f, pillH / 2f)
                    )
                } else if (col.isStrict) {
                    drawCircle(
                        color = colors.terracotta.copy(alpha = 0.55f),
                        radius = 1.8.dp.toPx(),
                        center = Offset(colCx, size.height - 3.dp.toPx())
                    )
                }
            }
        }

        // Day-number axis underneath with active column highlighted
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            columns.forEachIndexed { idx, col ->
                val isSelected = idx == selectedIdx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            AccessHapticEngine.dialDetent(idx.toFloat() / columns.lastIndex.coerceAtLeast(1))
                            AccessSoundEngine.playDialTick(0.6f)
                            onSelectDate?.invoke(col.dateKey)
                        }
                        .padding(vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = col.dayNumber,
                        style = AccessMonoStyles.TelemetrySmall.copy(
                            fontSize = if (isSelected) 10.sp else 8.8.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        ),
                        color = when {
                            isSelected -> colors.terracotta
                            col.isToday -> colors.espresso
                            else -> colors.taupe.copy(alpha = 0.72f)
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private data class HeatmapDayCol(
    val dateKey: String,
    val label: String,
    val dayNumber: String,
    val shortDate: String,
    val detailDate: String,
    val count: Int,
    val isStrict: Boolean,
    val isToday: Boolean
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
    val itemWidth = 60.dp
    val itemHeight = 52.dp
    val itemSpacing = 4.dp
    val indicatorOffset by animateDpAsState(
        targetValue = (itemWidth + itemSpacing) * selectedIndex,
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
            Box(modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp)) {
                // Spring-gliding solid terracotta active capsule with crisp specular inner rim
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(itemWidth)
                        .height(itemHeight)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.terracotta)
                        .drawBehind {
                            drawRoundRect(
                                color = Color.White.copy(alpha = if (colors.isDark) 0.24f else 0.30f),
                                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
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
                        val shortLabel = when (dest) {
                            AccessDestination.TODAY -> "Today"
                            AccessDestination.SHIELD -> "Shield"
                            AccessDestination.NEURAL -> "Neural"
                            AccessDestination.VAULT -> "Vault"
                            AccessDestination.INSIGHTS -> "Stats"
                        }
                        val interactionSource = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .width(itemWidth)
                                .height(itemHeight)
                                .clip(RoundedCornerShape(999.dp))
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
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = dest.label,
                                    tint = iconTint,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        }
                                )
                                Spacer(modifier = Modifier.height(1.dp))
                                Text(
                                    text = shortLabel,
                                    style = AccessMonoStyles.TelemetrySmall.copy(
                                        fontSize = 8.8.sp,
                                        letterSpacing = 0.02.sp
                                    ),
                                    color = iconTint,
                                    maxLines = 1
                                )
                            }
                            if (dest == AccessDestination.INSIGHTS && unclaimedRewardCount > 0 && !selected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 6.dp, end = 11.dp)
                                        .size(7.dp)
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
