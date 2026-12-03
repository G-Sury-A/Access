package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PlatformCategory
import com.example.domain.AccessRepository
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.ui.components.AccessSecondaryPillButton
import com.example.ui.components.AccessTopBar
import com.example.ui.components.CurvedRadialDialOverlay
import com.example.ui.components.SculpturalAppEmblem
import com.example.ui.components.SettingsGearButton
import com.example.ui.components.tactilePressScale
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

    // Tactile watch-detent haptic when swiping across platform emblems
    var lastSettledPage by remember { mutableIntStateOf(pagerState.settledPage) }
    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage != lastSettledPage) {
            lastSettledPage = pagerState.settledPage
            AccessHapticEngine.tabSelect()
            AccessSoundEngine.playDialTick(0.45f)
        }
    }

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
            // Unified Header
            AccessTopBar(
                title = "Shield",
                subtitle = when {
                    state.isStrictDayToday ->
                        "STRICT DAY • ${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} LEFT"
                    lockdownActive ->
                        "FOCUS LOCK • ${formatCountdownClock(remainingSec)}"
                    else ->
                        "${rules.count { it.shieldEnabled }} OF ${rules.size} GUARDED"
                },
                subtitleAccent = lockdownActive || state.isStrictDayToday,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                trailing = {
                    AccessSecondaryPillButton(
                        text = if (lockdownActive) formatCountdownClock(remainingSec) else "Dial",
                        icon = Icons.Rounded.Timer,
                        iconTint = colors.terracotta,
                        active = lockdownActive,
                        onClick = { showRadialDial = true },
                        testTag = "open_radial_dial_button"
                    )
                    SettingsGearButton(
                        onClick = onOpenSettings,
                        hasSetupAlert = !state.accessibilityEnabled
                    )
                }
            )

            // Single contextual status slot (never stacks 3 banners above the emblem showcase)
            when {
                lockdownActive -> {
                    val totalSec = (state.userState.focusLockdownDurationMins.coerceAtLeast(1) * 60L)
                    val progress = (1f - (remainingSec.toFloat() / totalSec.toFloat())).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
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
                                        text = "FOCUS LOCKDOWN ACTIVE",
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = colors.terracotta
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = formatCountdownClock(remainingSec),
                                        style = MaterialTheme.typography.displayMedium.copy(fontSize = 32.sp),
                                        color = colors.espresso
                                    )
                                }
                                AccessSecondaryPillButton(
                                    text = "End Early",
                                    containerColor = colors.softSurface,
                                    contentColor = colors.espresso,
                                    playHaptic = false,
                                    onClick = onCancelFocusLockdown,
                                    testTag = "cancel_focus_lockdown_button"
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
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

                state.isStrictDayToday -> {
                    val period = state.activeStrictPeriodToday
                    val usedRatio = (state.todayRecord.strictDayUsedSeconds.toFloat() /
                        AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS.toFloat()).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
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
                                    text = "STRICT • ${period?.label?.uppercase() ?: "ACTIVE"}",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.terracotta
                                )
                                Text(
                                    text = "${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} LEFT",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.espresso
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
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

                !state.accessibilityEnabled -> {
                    val nudgeInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                    ) {
                        Surface(
                            onClick = {
                                AccessHapticEngine.tapLight()
                                onOpenSettings()
                            },
                            interactionSource = nudgeInteraction,
                            shape = RoundedCornerShape(999.dp),
                            color = colors.terracotta.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .tactilePressScale(nudgeInteraction)
                                .testTag("shield_setup_nudge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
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
                                        text = "Enable Scroll Shield in Settings",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.espresso,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
            }

            // Refined Sculptural 3D App Emblem Showcase (4:3 proportion keeps controls above the fold)
            if (rules.isNotEmpty()) {
                HorizontalPager(
                    state = pagerState,
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    pageSpacing = 16.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("shield_emblem_pager")
                ) { page ->
                    val rule = rules[page]
                    val pillInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 24.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        SculpturalAppEmblem(
                            rule = rule,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.22f)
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
                            rule.shieldEnabled -> "Guarded"
                            else -> "Paused"
                        }

                        Surface(
                            onClick = { onTogglePlatformShield(rule.packageName) },
                            interactionSource = pillInteraction,
                            shape = RoundedCornerShape(999.dp),
                            color = pillBg,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .offset(y = 20.dp)
                                .heightIn(min = 48.dp)
                                .tactilePressScale(pillInteraction)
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

                // Minimal dash pagination
                Spacer(modifier = Modifier.height(6.dp))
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

            // Clean Platform Precision Control Card
            if (activeRule != null) {
                Spacer(modifier = Modifier.height(18.dp))
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    BentoCard(
                        modifier = Modifier.fillMaxWidth(),
                        showDotMatrix = activeRule.strictLockdown || lockdownActive || state.isStrictDayToday
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeRule.displayName,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.espresso,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${if (activeRule.category == PlatformCategory.SHORT_FORM.name) "SHORT-FORM" else "FEED"} • ${activeRule.blockedCount} BLOCKED",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.taupe
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            AccessSecondaryPillButton(
                                text = if (activeRule.strictLockdown) "Locked" else "Lockdown",
                                icon = Icons.Rounded.Lock,
                                active = activeRule.strictLockdown,
                                containerColor = if (activeRule.strictLockdown) colors.matteBlack else colors.softSurface,
                                contentColor = if (activeRule.strictLockdown) colors.onMatteBlack else colors.espresso,
                                playHaptic = false,
                                onClick = { onTogglePlatformLockdown(activeRule.packageName) },
                                testTag = "platform_lockdown_toggle"
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AccessSecondaryPillButton(
                                text = if (lockdownActive) "Extend Lock" else "Focus Lock",
                                icon = Icons.Rounded.Timer,
                                containerColor = colors.matteBlack,
                                contentColor = colors.onMatteBlack,
                                onClick = { showRadialDial = true },
                                modifier = Modifier.weight(1f),
                                testTag = "calibrate_dial_chip"
                            )

                            AccessSecondaryPillButton(
                                text = "2× Pop-up",
                                icon = Icons.Rounded.Bolt,
                                containerColor = colors.terracotta,
                                contentColor = colors.onTerracotta,
                                onClick = { showImpulsePopup = true },
                                modifier = Modifier.weight(1f),
                                testTag = "test_shield_button"
                            )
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

        // In-app 2x Vault Interest Impulse Borrow Modal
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
