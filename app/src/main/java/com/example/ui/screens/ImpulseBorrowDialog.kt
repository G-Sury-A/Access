package com.example.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.AccessRepository
import com.example.service.AccessHapticEngine
import com.example.ui.components.AccessPrimaryPillButton
import com.example.ui.components.PlusDotMatrixOverlay
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens

/**
 * Tactile in-app Impulse Borrow Pop-up Dialog matching the live Accessibility Overlay.
 * Offers 2m, 5m, 10m, or 15m passes at 2× Vault cost, or a primary "Stay Focused" return action.
 */
@Composable
fun ImpulseBorrowPopupDialog(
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

    Dialog(
        onDismissRequest = onDismissStayFocused,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.card,
            shadowElevation = 16.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .then(
                    if (colors.isDark) {
                        Modifier.border(1.dp, colors.cardTopHighlight, RoundedCornerShape(28.dp))
                    } else {
                        Modifier
                    }
                )
                .testTag("impulse_borrow_popup")
        ) {
            Box {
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
                        .padding(22.dp)
                ) {
                    // Top status pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.terracotta.copy(alpha = 0.16f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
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
                            text = "VAULT: ${vaultBalanceMinutes}m",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "$platformName Paused",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.espresso
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = when {
                            isStrictDayToday ->
                                "Vault withdrawals are locked on Strict Days. Stay inside your 15m shared cap for +20m Vault."
                            isFocusLockdownActive ->
                                "Focus Lockdown is active. Finish the session or cancel on Shield to unlock Vault access."
                            else ->
                                "Window ended. Borrow up to 15m from your Vault at 2× cost, or return to focus."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.taupe
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    if (!borrowLocked) {
                        // 2×2 tactile borrow tiles (64dp+ height, spring press scale)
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
                                                    AccessHapticEngine.softError()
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
                                                .heightIn(min = 64.dp)
                                                .alpha(if (affordable) 1f else 0.44f)
                                                .tactilePressScale(tileInteraction)
                                                .then(
                                                    if (affordable) {
                                                        Modifier.border(
                                                            1.dp,
                                                            colors.terracotta.copy(alpha = 0.45f),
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
                                                    text = "−${cost}m VAULT",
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

                    // Primary calm escape button with firm lock-in haptic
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
