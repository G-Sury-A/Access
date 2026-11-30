package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PlatformCategory
import com.example.domain.AccessRepository
import com.example.ui.components.CurvedRadialDialOverlay
import com.example.ui.components.SculpturalAppEmblem
import com.example.ui.components.SettingsGearButton
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState

@Composable
fun ShieldControlScreen(
    state: AccessUiState,
    onTogglePlatformShield: (String) -> Unit,
    onTogglePlatformLockdown: (String) -> Unit,
    onStartFocusLockdown: (durationMinutes: Int) -> Unit,
    onCancelFocusLockdown: () -> Unit,
    onTestInterception: (packageName: String, displayName: String) -> Unit,
    onBorrowImpulse: (
        targetPackage: String,
        targetName: String,
        grantedMinutes: Int,
        onDone: (Boolean, String?) -> Unit
    ) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    var showRadialDial by remember { mutableStateOf(false) }
    var showImpulsePopup by remember { mutableStateOf(false) }

    val rules = state.appRules
    val pagerState = rememberPagerState(pageCount = { rules.size.coerceAtLeast(1) })
    val activeRule = rules.getOrNull(pagerState.currentPage)
    val lockdownActive = state.isFocusLockdownActive
    val remainingSec = state.focusLockdownRemainingSeconds

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 124.dp)
        ) {
            // Minimal airy header with Focus Dial pill + Settings Gear
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shield",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.espresso
                    )
                    Text(
                        text = when {
                            state.isStrictDayToday ->
                                "STRICT LOCK-IN • ${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} SHARED LEFT"
                            lockdownActive ->
                                "FOCUS LOCKDOWN • OVERRIDING CALENDAR"
                            else ->
                                "${rules.count { it.shieldEnabled }} OF ${rules.size} PLATFORMS GUARDED"
                        },
                        style = AccessMonoStyles.TelemetrySmall,
                        color = if (lockdownActive || state.isStrictDayToday) colors.terracotta else colors.taupe
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Instant Focus Lockdown Dial button
                    Surface(
                        onClick = { showRadialDial = true },
                        shape = RoundedCornerShape(999.dp),
                        color = if (lockdownActive) colors.matteBlack else colors.card,
                        modifier = Modifier.testTag("open_radial_dial_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timer,
                                contentDescription = "Open Focus Lockdown Dial",
                                tint = colors.terracotta,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (lockdownActive) formatCountdownClock(remainingSec) else "Dial",
                                style = AccessMonoStyles.TelemetryMedium,
                                color = if (lockdownActive) colors.onMatteBlack else colors.espresso
                            )
                        }
                    }

                    SettingsGearButton(
                        onClick = onOpenSettings,
                        hasSetupAlert = !state.accessibilityEnabled
                    )
                }
            }

            // Slim 1-line setup nudge ONLY if Accessibility Service is not yet enabled (full setup moved to Settings)
            if (!state.accessibilityEnabled) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp)
                ) {
                    Surface(
                        onClick = onOpenSettings,
                        shape = RoundedCornerShape(999.dp),
                        color = colors.terracotta.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shield_setup_nudge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccessibilityNew,
                                    contentDescription = "Setup needed",
                                    tint = colors.terracotta,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Enable Scroll Shield Service in Settings",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.espresso
                                )
                            }
                            Text(
                                text = "SETUP →",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                        }
                    }
                }
            }

            // Active Strict Lock-In Day banner when scheduled today
            if (state.isStrictDayToday) {
                val period = state.activeStrictPeriodToday
                val usedRatio = (state.todayRecord.strictDayUsedSeconds.toFloat() /
                    AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS.toFloat()).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                ) {
                    BentoCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shield_strict_day_card"),
                        showDotMatrix = true
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "STRICT LOCK-IN • ${period?.label?.uppercase() ?: "ACTIVE"}",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                            Text(
                                text = "+20M REWARD",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.sage
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} left in 15m shared pool • Vault locked",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { usedRatio },
                            color = colors.terracotta,
                            trackColor = colors.softSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                }
            }

            // Live Focus Lockdown Countdown Card when Dial timer is active
            if (lockdownActive) {
                val totalSec = (state.userState.focusLockdownDurationMins.coerceAtLeast(1) * 60L)
                val progress = (1f - (remainingSec.toFloat() / totalSec.toFloat())).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                ) {
                    BentoCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("active_focus_lockdown_card"),
                        showDotMatrix = true
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "INSTANT FOCUS LOCKDOWN ACTIVE",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.terracotta
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = formatCountdownClock(remainingSec),
                                    style = MaterialTheme.typography.displayMedium.copy(fontSize = 36.sp),
                                    color = colors.espresso
                                )
                                Text(
                                    text = if (state.userState.focusLockdownDurationMins >= 60) {
                                        "Overrides Calendar • Finish for +15m permanent Vault"
                                    } else {
                                        "Overrides Calendar • Finish for +${state.userState.focusLockdownDurationMins * 3} pts"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }

                            Surface(
                                onClick = onCancelFocusLockdown,
                                shape = RoundedCornerShape(999.dp),
                                color = colors.softSurface,
                                modifier = Modifier.testTag("cancel_focus_lockdown_button")
                            ) {
                                Text(
                                    text = "End Early",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.espresso,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            color = colors.terracotta,
                            trackColor = colors.softSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                    }
                }
            }

            // Hero Sculptural 3D App Emblem Horizontal Carousel
            if (rules.isNotEmpty()) {
                HorizontalPager(
                    state = pagerState,
                    contentPadding = PaddingValues(horizontal = 36.dp),
                    pageSpacing = 18.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("shield_emblem_pager")
                ) { page ->
                    val rule = rules[page]
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 22.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        SculpturalAppEmblem(
                            rule = rule,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )

                        val isLocked = rule.strictLockdown || lockdownActive || state.isStrictDayToday
                        val pillBg = if (isLocked) colors.matteBlack else colors.frostedPill
                        val pillFg = if (isLocked) colors.onMatteBlack else colors.espresso
                        val dotColor = when {
                            isLocked -> colors.terracotta
                            rule.shieldEnabled -> colors.sage
                            else -> colors.stone
                        }
                        val statusWord = when {
                            state.isStrictDayToday -> "Strict Day"
                            lockdownActive -> "Focus Lock"
                            rule.strictLockdown -> "Lockdown"
                            rule.shieldEnabled -> "Blocked"
                            else -> "Paused"
                        }

                        Surface(
                            onClick = { onTogglePlatformShield(rule.packageName) },
                            shape = RoundedCornerShape(999.dp),
                            color = pillBg,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .offset(y = 18.dp)
                                .testTag("emblem_status_pill_${rule.shortCode.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Text(
                                    text = "${rule.displayName} — $statusWord",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = pillFg
                                )
                            }
                        }
                    }
                }

                // Subtle dash pagination (`— — —`)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    rules.forEachIndexed { idx, _ ->
                        val active = idx == pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .width(if (active) 20.dp else 10.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) colors.espresso else colors.stone)
                        )
                    }
                }
            }

            // Active platform precision controls
            if (activeRule != null) {
                Spacer(modifier = Modifier.height(22.dp))
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoCard(
                        modifier = Modifier.fillMaxWidth(),
                        showDotMatrix = activeRule.strictLockdown || lockdownActive || state.isStrictDayToday
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = activeRule.displayName,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.espresso
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${if (activeRule.category == PlatformCategory.SHORT_FORM.name) "SHORT-FORM" else "INFINITE FEED"} • ${activeRule.blockedCount} BLOCKED",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.taupe
                                )
                            }

                            Surface(
                                onClick = { onTogglePlatformLockdown(activeRule.packageName) },
                                shape = RoundedCornerShape(999.dp),
                                color = if (activeRule.strictLockdown) colors.matteBlack else colors.softSurface,
                                modifier = Modifier.testTag("platform_lockdown_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Toggle lockdown",
                                        tint = if (activeRule.strictLockdown) colors.onMatteBlack else colors.espresso,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (activeRule.strictLockdown) "Locked" else "Lockdown",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (activeRule.strictLockdown) colors.onMatteBlack else colors.espresso
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Open Instant Focus Lockdown Dial
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.matteBlack)
                                    .clickable { showRadialDial = true }
                                    .padding(vertical = 12.dp)
                                    .testTag("calibrate_dial_chip"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Timer,
                                        contentDescription = "Start Focus Lockdown",
                                        tint = colors.onMatteBlack,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (lockdownActive) "Extend Lock" else "Focus Lock",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.onMatteBlack
                                    )
                                }
                            }

                            // Open 2x Impulse Borrow Pop-up Tab (or record block if Stay Focused)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.terracotta)
                                    .clickable { showImpulsePopup = true }
                                    .padding(vertical = 12.dp)
                                    .testTag("test_shield_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = "Open 2x Vault Borrow Pop-up",
                                        tint = colors.onTerracotta,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "2× Pop-up",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.onTerracotta
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Curved Radial Dial Overlay (Instant Focus Lockdown Override)
        AnimatedVisibility(
            visible = showRadialDial,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            CurvedRadialDialOverlay(
                initialMinutes = if (lockdownActive) state.userState.focusLockdownDurationMins.coerceIn(15, 240) else 60,
                onDismiss = { showRadialDial = false },
                onConfirm = { mins ->
                    showRadialDial = false
                    onStartFocusLockdown(mins)
                }
            )
        }

        // In-app 2x Vault Interest Impulse Borrow Pop-up Tab
        if (showImpulsePopup && activeRule != null) {
            ImpulseBorrowPopupDialog(
                platformName = activeRule.displayName,
                vaultBalanceMinutes = state.userState.vaultBalanceMinutes,
                isStrictDayToday = state.isStrictDayToday,
                isFocusLockdownActive = lockdownActive,
                onDismissStayFocused = {
                    showImpulsePopup = false
                    onTestInterception(activeRule.packageName, activeRule.displayName)
                },
                onBorrowMinutes = { mins ->
                    onBorrowImpulse(activeRule.packageName, activeRule.displayName, mins) { success, _ ->
                        if (success) showImpulsePopup = false
                    }
                }
            )
        }
    }
}

fun formatCountdownClock(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val h = safe / 3600L
    val m = (safe % 3600L) / 60L
    val s = safe % 60L
    return if (h > 0L) {
        "${h}:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    } else {
        "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    }
}
