package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens

/**
 * Tactile spring press scale modifier for pills, chips, and icon buttons.
 */
fun Modifier.tactilePressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.965f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "tactile_press_scale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Unified top header shared across all 5 Access tabs and Settings.
 * Enforces consistent vertical rhythm, typography, and right-aligned action slots.
 */
@Composable
fun AccessTopBar(
    title: String,
    subtitle: String,
    subtitleAccent: Boolean = false,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val colors = AccessTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (leading != null) {
                leading()
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.espresso,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = AccessMonoStyles.TelemetrySmall,
                    color = if (subtitleAccent) colors.terracotta else colors.taupe,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = trailing
        )
    }
}

/**
 * Standardized Primary Pill CTA (52dp height, full capsule, spring press scale, crisp haptic).
 */
@Composable
fun AccessPrimaryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color = AccessTokens.colors.matteBlack,
    contentColor: Color = AccessTokens.colors.onMatteBlack,
    enabled: Boolean = true,
    height: Dp = 52.dp,
    playHaptic: Boolean = true,
    testTag: String? = null
) {
    val colors = AccessTokens.colors
    val interactionSource = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        targetValue = if (enabled) containerColor else colors.softSurface,
        label = "primary_pill_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (enabled) contentColor else colors.taupe,
        label = "primary_pill_fg"
    )

    Surface(
        onClick = {
            if (playHaptic) AccessHapticEngine.tapLight()
            onClick()
        },
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        modifier = modifier
            .heightIn(min = height)
            .tactilePressScale(interactionSource)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(7.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Standardized Secondary / Header Action Pill (48dp minimum touch height, full capsule).
 */
@Composable
fun AccessSecondaryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    active: Boolean = false,
    useAccentWhenActive: Boolean = false,
    enabled: Boolean = true,
    containerColor: Color? = null,
    contentColor: Color? = null,
    iconTint: Color? = null,
    playHaptic: Boolean = true,
    testTag: String? = null
) {
    val colors = AccessTokens.colors
    val interactionSource = remember { MutableInteractionSource() }
    val resolvedBg = containerColor ?: when {
        !enabled -> colors.softSurface
        active && useAccentWhenActive -> colors.terracotta
        active -> colors.matteBlack
        else -> colors.card
    }
    val resolvedFg = contentColor ?: when {
        !enabled -> colors.taupe
        active && useAccentWhenActive -> colors.onTerracotta
        active -> colors.onMatteBlack
        else -> colors.espresso
    }
    val bg by animateColorAsState(targetValue = resolvedBg, label = "secondary_pill_bg")
    val fg by animateColorAsState(targetValue = resolvedFg, label = "secondary_pill_fg")

    Surface(
        onClick = {
            if (playHaptic) AccessHapticEngine.tapLight()
            onClick()
        },
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        modifier = modifier
            .heightIn(min = 48.dp)
            .tactilePressScale(interactionSource)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint ?: fg,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Standardized 48dp circular icon button with dark-mode specular rim and press scale.
 */
@Composable
fun AccessIconCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = AccessTokens.colors.card,
    tint: Color = AccessTokens.colors.espresso,
    iconSize: Dp = 20.dp,
    playHaptic: Boolean = true,
    testTag: String? = null
) {
    val colors = AccessTokens.colors
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = {
            if (playHaptic) AccessHapticEngine.tapLight()
            onClick()
        },
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = containerColor,
        modifier = modifier
            .size(48.dp)
            .tactilePressScale(interactionSource, pressedScale = 0.93f)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    if (colors.isDark && containerColor == colors.card) {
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
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) tint else colors.stone,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Unified Sliding Segmented Control (48dp height) with spring capsule glide and watch-tick haptics.
 */
@Composable
fun AccessSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = AccessTokens.colors.card,
    activeContainerColor: Color = AccessTokens.colors.matteBlack,
    activeContentColor: Color = AccessTokens.colors.onMatteBlack,
    inactiveContentColor: Color = AccessTokens.colors.taupe,
    icons: List<ImageVector?>? = null,
    testTagForIndex: ((Int) -> String)? = null
) {
    if (items.isEmpty()) return
    val clampedIndex = selectedIndex.coerceIn(0, items.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .padding(4.dp)
    ) {
        val segmentWidth = maxWidth / items.size
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * clampedIndex,
            animationSpec = spring(
                dampingRatio = 0.80f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "segment_indicator_offset"
        )

        // Sliding active pill
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(activeContainerColor)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            items.forEachIndexed { index, label ->
                val active = index == clampedIndex
                val textColor by animateColorAsState(
                    targetValue = if (active) activeContentColor else inactiveContentColor,
                    label = "segment_text_color"
                )
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            if (index != clampedIndex) {
                                AccessHapticEngine.tabSelect()
                                AccessSoundEngine.playDialTick(0.55f)
                                onSelect(index)
                            }
                        }
                        .then(
                            if (testTagForIndex != null) Modifier.testTag(testTagForIndex(index))
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        val icon = icons?.getOrNull(index)
                        if (icon != null) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = textColor,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Standardized tactile Switch with dual-stage mechanical haptic snap.
 */
@Composable
fun AccessSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    uncheckedTrackColor: Color = AccessTokens.colors.softSurface,
    testTag: String? = null
) {
    val colors = AccessTokens.colors
    Switch(
        checked = checked,
        onCheckedChange = { next ->
            AccessHapticEngine.toggleSnap(engaged = next)
            onCheckedChange(next)
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.onMatteBlack,
            checkedTrackColor = colors.matteBlack,
            uncheckedThumbColor = colors.espresso,
            uncheckedTrackColor = uncheckedTrackColor
        ),
        modifier = modifier.then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    )
}

/**
 * Tactile selectable chip with guaranteed 48dp minimum touch height.
 */
@Composable
fun AccessSelectChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    useAccentWhenSelected: Boolean = false,
    testTag: String? = null
) {
    val colors = AccessTokens.colors
    val interactionSource = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        targetValue = when {
            selected && useAccentWhenSelected -> colors.terracotta
            selected -> colors.matteBlack
            else -> colors.softSurface
        },
        label = "chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = when {
            selected && useAccentWhenSelected -> colors.onTerracotta
            selected -> colors.onMatteBlack
            else -> colors.espresso
        },
        label = "chip_fg"
    )

    Surface(
        onClick = {
            AccessHapticEngine.tabSelect()
            onClick()
        },
        interactionSource = interactionSource,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        modifier = modifier
            .heightIn(min = 48.dp)
            .tactilePressScale(interactionSource)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingContent != null) {
                leadingContent()
                Spacer(modifier = Modifier.width(8.dp))
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) fg else colors.terracotta,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Ergonomic Sticky-Footer Bottom Sheet Shell:
 * - Compact header + single-line subtitle
 * - Independently scrollable body with comfortable vertical rhythm
 * - Pinned bottom action bar with hairline divider and navigation/IME insets so CTAs never hide below the fold
 */
@Composable
fun AccessStickySheetShell(
    title: String,
    subtitle: String? = null,
    subtitleAccent: Boolean = false,
    eyebrow: String? = null,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = AccessTokens.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!eyebrow.isNullOrBlank()) {
                    Text(
                        text = eyebrow,
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.espresso
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (subtitleAccent) colors.terracotta else colors.taupe
                    )
                }
            }
            content()
        }

        HorizontalDivider(color = colors.stone.copy(alpha = 0.16f))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.card)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp)
        ) {
            footer()
        }
    }
}
