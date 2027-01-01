package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.AccessRepository
import com.example.service.AccessHapticEngine
import com.example.ui.components.AccessPrimaryPillButton
import com.example.ui.components.PlatformBrandIcon
import com.example.ui.components.PlusDotMatrixOverlay
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens

/**
 * Tactile in-app Impulse Borrow Pop-up Dialog — exact visual twin of the live ShieldOverlayRenderer.
 * Features smooth entrance lift, breathing terracotta halo around the platform's official brand logo,
 * 2× Vault borrow tiles, and mechanical haptic feedback.
 */
@Composable
fun ImpulseBorrowPopupDialog(
    platformPackageName: String = "",
    platformName: String,
    vaultBalanceMinutes: Int,
    isStrictDayToday: Boolean,
    isFocusLockdownActive: Boolean,
    onDismissStayFocused: () -> Unit,
    onBorrowMinutes: (grantedMinutes: Int) -> Unit
) {
    val colors = AccessTokens.colors
    val borrowLocked = isStrictDayToday || isFocusLockdownActive
    val options = listOf(2, 5, 10, 15)

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        entered = true
        AccessHapticEngine.lockEngaged()
    }

    val cardScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.93f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "impulse_dialog_scale"
    )
    val cardAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "impulse_dialog_alpha"
    )
    val cardShiftPx by animateFloatAsState(
        targetValue = if (entered) 0f else 48f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "impulse_dialog_shift"
    )

    val pulseTransition = rememberInfiniteTransition(label = "shield_crest_pulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shield_crest_pulse_val"
    )

    Dialog(
        onDismissRequest = onDismissStayFocused,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.card,
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .graphicsLayer {
                    scaleX = cardScale
                    scaleY = cardScale
                    alpha = cardAlpha
                    translationY = cardShiftPx
                }
                .then(
                    if (colors.isDark) {
                        Modifier.border(1.dp, colors.cardTopHighlight, RoundedCornerShape(28.dp))
                    } else {
                        Modifier.border(1.dp, colors.canvas, RoundedCornerShape(28.dp))
                    }
                )
                .testTag("impulse_borrow_popup")
        ) {
            Box(
                modifier = Modifier.drawBehind {
                    // Subtle brushed anodized titanium horizontal micro-grain striations
                    val grainStep = 3.2.dp.toPx()
                    var gy = grainStep
                    var alt = false
                    val gLight = Color.White.copy(alpha = if (colors.isDark) 0.025f else 0.02f)
                    val gDark = Color.Black.copy(alpha = if (colors.isDark) 0.05f else 0.02f)
                    while (gy < size.height) {
                        drawLine(if (alt) gLight else gDark, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 0.7.dp.toPx())
                        alt = !alt
                        gy += grainStep
                    }
                    // Dual ambient radial glows
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.terracotta.copy(alpha = if (colors.isDark) 0.16f else 0.10f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.20f, size.height * 0.12f),
                            radius = size.width * 0.70f
                        )
                    )
                    // Two-layer CNC inner chamfer bevel
                    val cr = 26.dp.toPx()
                    drawRoundRect(
                        color = if (colors.isDark) Color.White.copy(alpha = 0.10f) else colors.espresso.copy(alpha = 0.07f),
                        topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cr, cr),
                        style = Stroke(width = 0.8.dp.toPx())
                    )
                    // 4 precision corner micro-rivets
                    val rivOff = 13.5.dp.toPx()
                    val rivR = 1.9.dp.toPx()
                    val rivRim = if (colors.isDark) Color.White.copy(alpha = 0.42f) else colors.espresso.copy(alpha = 0.28f)
                    val rivCore = if (colors.isDark) Color(0xFF0F0D0C) else Color(0xFFCEC6BE)
                    listOf(
                        Offset(rivOff, rivOff),
                        Offset(size.width - rivOff, rivOff),
                        Offset(size.width - rivOff, size.height - rivOff),
                        Offset(rivOff, size.height - rivOff)
                    ).forEach { center ->
                        drawCircle(color = rivCore, radius = rivR, center = center)
                        drawCircle(color = rivRim, radius = rivR, center = center, style = Stroke(width = 0.8.dp.toPx()))
                    }
                    // Curved aerospace corner arcs
                    val arcPad = 5.5.dp.toPx()
                    val arcR = 22.5.dp.toPx()
                    val arcColor = colors.terracotta.copy(alpha = if (colors.isDark) 0.50f else 0.40f)
                    val arcStroke = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    val d = arcR * 2f
                    drawArc(arcColor, 192f, 58f, false, Offset(arcPad, arcPad), androidx.compose.ui.geometry.Size(d, d), style = arcStroke)
                    drawArc(arcColor, 288f, 58f, false, Offset(size.width - arcPad - d, arcPad), androidx.compose.ui.geometry.Size(d, d), style = arcStroke)
                    drawArc(arcColor, 14f, 58f, false, Offset(size.width - arcPad - d, size.height - arcPad - d), androidx.compose.ui.geometry.Size(d, d), style = arcStroke)
                    drawArc(arcColor, 108f, 58f, false, Offset(arcPad, size.height - arcPad - d), androidx.compose.ui.geometry.Size(d, d), style = arcStroke)
                }
            ) {
                if (borrowLocked) {
                    PlusDotMatrixOverlay(
                        modifier = Modifier.matchParentSize(),
                        color = colors.espresso.copy(alpha = 0.05f),
                        spacingDp = 18.dp
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp)
                ) {
                    // Top status pill + Vault balance telemetry
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.terracotta.copy(alpha = 0.15f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = when {
                                    isStrictDayToday -> "STRICT LOCK-IN DAY"
                                    isFocusLockdownActive -> "FOCUS LOCKDOWN ACTIVE"
                                    else -> "2× VAULT INTEREST"
                                },
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                        }
                        Text(
                            text = "VAULT: ${vaultBalanceMinutes}M",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Breathing Access Shield Crest + Platform Title
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val terracotta = colors.terracotta
                        val softSurface = colors.softSurface
                        Box(
                            modifier = Modifier.size(50.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.size(50.dp)) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val maxR = minOf(cx, cy)

                                drawCircle(
                                    color = terracotta.copy(alpha = 0.10f + pulse * 0.12f),
                                    radius = maxR * (0.86f + pulse * 0.14f),
                                    center = Offset(cx, cy)
                                )
                                drawCircle(
                                    color = softSurface,
                                    radius = maxR * 0.74f,
                                    center = Offset(cx, cy)
                                )
                                if (platformPackageName.isBlank()) {
                                    val w = maxR * 0.44f
                                    val h = maxR * 0.50f
                                    val shieldPath = Path().apply {
                                        moveTo(cx, cy - h)
                                        lineTo(cx + w, cy - h * 0.56f)
                                        lineTo(cx + w * 0.92f, cy + h * 0.14f)
                                        quadraticTo(cx + w * 0.75f, cy + h * 0.72f, cx, cy + h)
                                        quadraticTo(cx - w * 0.75f, cy + h * 0.72f, cx - w * 0.92f, cy + h * 0.14f)
                                        lineTo(cx - w, cy - h * 0.56f)
                                        close()
                                    }
                                    drawPath(shieldPath, color = terracotta.copy(alpha = 0.16f))
                                    drawPath(
                                        path = shieldPath,
                                        color = terracotta,
                                        style = Stroke(
                                            width = 2.1.dp.toPx(),
                                            join = StrokeJoin.Round,
                                            cap = StrokeCap.Round
                                        )
                                    )
                                }
                            }
                            if (platformPackageName.isNotBlank()) {
                                PlatformBrandIcon(
                                    packageName = platformPackageName,
                                    contentDescription = "$platformName logo",
                                    size = 34.dp,
                                    cornerRadius = 10.dp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$platformName Paused",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "ACCESS SCROLL SHIELD • MK III",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.taupe
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = when {
                            isStrictDayToday ->
                                "Vault withdrawals are locked on Strict Days. Stay inside your 15m shared cap for +20m Vault."
                            isFocusLockdownActive ->
                                "Focus Lockdown is active. Finish the session or cancel on Shield to unlock Vault access."
                            else ->
                                "Your scheduled window is closed. Borrow up to 15m from your Time Vault at 2× cost, or return to focus."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.taupe
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    if (!borrowLocked) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            options.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    pair.forEach { mins ->
                                        val cost = mins * AccessRepository.IMPULSE_INTEREST_MULTIPLIER
                                        val affordable = vaultBalanceMinutes >= cost
                                        val tileInteraction = remember { MutableInteractionSource() }
                                        Surface(
                                            onClick = {
                                                if (affordable) {
                                                    onBorrowMinutes(mins)
                                                } else {
                                                    AccessHapticEngine.softError()
                                                }
                                            },
                                            interactionSource = tileInteraction,
                                            shape = RoundedCornerShape(18.dp),
                                            color = colors.softSurface,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 66.dp)
                                                .alpha(if (affordable) 1f else 0.42f)
                                                .tactilePressScale(tileInteraction)
                                                .then(
                                                    if (affordable) {
                                                        Modifier.border(
                                                            1.dp,
                                                            colors.terracotta.copy(alpha = 0.46f),
                                                            RoundedCornerShape(18.dp)
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .testTag("impulse_borrow_${mins}m")
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 13.dp, horizontal = 10.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Text(
                                                    text = "+${mins} min",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = colors.espresso
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = "−${cost}M VAULT",
                                                    style = AccessMonoStyles.TelemetrySmall,
                                                    color = if (affordable) colors.terracotta else colors.taupe
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (vaultBalanceMinutes < 4) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Need at least 4m in Vault to borrow 2m at 2× cost.",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.taupe
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(colors.softSurface)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Vault locked",
                                tint = colors.terracotta,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Vault borrowing disabled while lock-in is active.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.espresso
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    AccessPrimaryPillButton(
                        text = "Stay Focused",
                        icon = Icons.Rounded.Shield,
                        playHaptic = false,
                        onClick = {
                            AccessHapticEngine.lockEngaged()
                            onDismissStayFocused()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "impulse_stay_focused_button"
                    )
                }
            }
        }
    }
}
