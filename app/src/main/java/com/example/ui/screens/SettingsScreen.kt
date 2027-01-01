package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.service.AccessHapticEngine
import com.example.service.UsageStatsTracker
import com.example.ui.components.AccessIconCircleButton
import com.example.ui.components.AccessSegmentedControl
import com.example.ui.components.AccessSwitch
import com.example.ui.components.AccessTopBar
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessThemeMode
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState
import com.example.widget.AccessWidgetKind

@Composable
fun SettingsScreen(
    state: AccessUiState,
    onBack: () -> Unit,
    onSelectThemeMode: (AccessThemeMode) -> Unit,
    onOpenVault: () -> Unit,
    onToggleAutoFreeze: (Boolean) -> Unit,
    onToggleAutoPauseForPayments: (Boolean) -> Unit = {},
    onToggleSoundEffects: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onSetNeuralAutoGuardPaused: (Boolean) -> Unit,
    onResetNeuralModel: () -> Unit,
    onPauseShieldForPayment: () -> Unit,
    onPinWidget: (AccessWidgetKind) -> Unit,
    onCalendarPermissionResult: (Boolean) -> Unit,
    onSyncCalendar: () -> Unit,
    onOpenSyncSheet: () -> Unit,
    updateStatusText: String = "",
    isCheckingUpdate: Boolean = false,
    onCheckForUpdates: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val colors = AccessTokens.colors
    val context = LocalContext.current
    var showResetNeuralDialog by remember { mutableStateOf(false) }
    var showAccessibilityDisclosureDialog by remember { mutableStateOf(false) }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = (grants[Manifest.permission.READ_CALENDAR] == true) &&
            (grants[Manifest.permission.WRITE_CALENDAR] == true)
        onCalendarPermissionResult(granted)
    }

    val requestCalendarPerms: () -> Unit = {
        calendarPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Unified Top Bar with Back Circle
            item {
                AccessTopBar(
                    title = "Settings",
                    subtitle = "APPEARANCE • TACTILE • GUARDRAILS",
                    leading = {
                        AccessIconCircleButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            onClick = onBack,
                            testTag = "settings_back_button"
                        )
                    }
                )
            }

            // Appearance (System / Light / Dark)
            item {
                val modes = AccessThemeMode.entries
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "APPEARANCE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (colors.isDark) "Nocturnal Smoked Basalt" else "Warm Matte Daylight",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    AccessSegmentedControl(
                        items = modes.map { it.label },
                        selectedIndex = modes.indexOf(state.prefs.themeMode).coerceAtLeast(0),
                        onSelect = { idx -> onSelectThemeMode(modes[idx]) },
                        containerColor = colors.softSurface,
                        inactiveContentColor = colors.espresso,
                        icons = modes.map { mode ->
                            when (mode) {
                                AccessThemeMode.SYSTEM -> Icons.Rounded.SettingsBrightness
                                AccessThemeMode.LIGHT -> Icons.Rounded.LightMode
                                AccessThemeMode.DARK -> Icons.Rounded.DarkMode
                            }
                        },
                        testTagForIndex = { idx -> "theme_mode_${modes[idx].name.lowercase()}" }
                    )
                }
            }

            // Quick Guide & New-User Tour
            item {
                BentoCard(
                    onClick = {
                        AccessHapticEngine.tapLight()
                        onOpenGuide()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_quick_guide_card"),
                    showCornerBrackets = true
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = "Quick guide",
                            tint = colors.terracotta,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quick Guide & App Tour",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "Plain-English guide to Vault, Focus Lock, Strict Days & Neural",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.taupe
                            )
                        }
                        Text(
                            text = "OPEN →",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.terracotta
                        )
                    }
                }
            }

            // Tactile & Focus Preferences
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "TACTILE & GUARDRAILS",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    SettingsToggleRow(
                        icon = Icons.Rounded.Vibration,
                        title = "Watch-Like Haptics",
                        subtitle = "Mechanical detents on dials, toggles, tabs & locks",
                        checked = state.prefs.hapticsEnabled,
                        testTag = "settings_haptics_switch",
                        onCheckedChange = onToggleHaptics
                    )

                    SettingsRowDivider()

                    SettingsToggleRow(
                        icon = if (state.prefs.soundEffectsEnabled) {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        },
                        title = "Tactile Sound Effects",
                        subtitle = "Watch clicks, chimes & lock snaps",
                        checked = state.prefs.soundEffectsEnabled,
                        testTag = "settings_sound_effects_switch",
                        onCheckedChange = onToggleSoundEffects
                    )

                    SettingsRowDivider()

                    SettingsToggleRow(
                        icon = Icons.Rounded.AcUnit,
                        title = "Auto-apply Streak Freeze",
                        subtitle = "Protects your streak if a busy day slips",
                        checked = state.prefs.autoFreezeEnabled,
                        testTag = "settings_auto_freeze_switch",
                        onCheckedChange = onToggleAutoFreeze
                    )

                    SettingsRowDivider()

                    SettingsToggleRow(
                        icon = Icons.Rounded.Payments,
                        title = "Auto-Pause for Payments",
                        subtitle = if (state.usageAccessEnabled) {
                            "Auto-disables Shield when GPay, Paytm, BHIM or banking apps open"
                        } else {
                            "Needs Usage Access enabled to detect payment apps"
                        },
                        checked = state.prefs.autoPauseForPayments,
                        testTag = "settings_auto_pause_payments_switch",
                        onCheckedChange = onToggleAutoPauseForPayments
                    )

                    SettingsRowDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                AccessHapticEngine.tapLight()
                                onOpenVault()
                            }
                            .padding(vertical = 8.dp)
                            .testTag("settings_schedule_allowance_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = "Daily Allowance",
                                tint = colors.espresso,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "Daily Allowance",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
                                Text(
                                    text = "Follows today's Calendar scroll schedules",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.softSurface)
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = when {
                                    state.isStrictDayToday -> "15m Strict"
                                    state.todayScheduledAllowanceMinutes > 0 ->
                                        formatWindowDuration(state.todayScheduledAllowanceMinutes)
                                    else -> "0m Today"
                                },
                                style = AccessMonoStyles.TelemetrySmall,
                                color = if (state.isStrictDayToday) colors.terracotta else colors.espresso
                            )
                        }
                    }
                }
            }

            // System Setup & Calendar
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "SYSTEM PERMISSIONS",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    SettingsPermissionRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = "Scroll Shield Service",
                        subtitle = if (state.accessibilityEnabled) {
                            "Active • Pause in 1 tap before payment apps"
                        } else {
                            "Required to pause Reels, Shorts & Strict Days"
                        },
                        granted = state.accessibilityEnabled,
                        actionLabel = if (state.accessibilityEnabled) "Pause" else "Enable",
                        alwaysClickable = true,
                        testTag = "settings_accessibility_row",
                        onClick = {
                            if (state.accessibilityEnabled) {
                                onPauseShieldForPayment()
                            } else {
                                AccessHapticEngine.tapLight()
                                showAccessibilityDisclosureDialog = true
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    SettingsPermissionRow(
                        icon = Icons.Rounded.QueryStats,
                        title = "Usage Access",
                        subtitle = if (state.usageAccessEnabled) {
                            "Active • Tracking daily scroll telemetry"
                        } else {
                            "Enable for accurate Today Scroll Meter"
                        },
                        granted = state.usageAccessEnabled,
                        actionLabel = "Enable",
                        testTag = "settings_usage_access_row",
                        onClick = {
                            AccessHapticEngine.tapLight()
                            UsageStatsTracker.openUsageAccessSettings(context)
                        }
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    SettingsPermissionRow(
                        icon = Icons.Rounded.CalendarMonth,
                        title = "Calendar Sync",
                        subtitle = if (state.calendarPermissionGranted) {
                            "Connected • Syncing #AccessScroll & #AccessStrict"
                        } else {
                            "Two-way sync for schedules & Lock-In Days"
                        },
                        granted = state.calendarPermissionGranted,
                        actionLabel = if (state.calendarPermissionGranted) "Sync" else "Connect",
                        alwaysClickable = true,
                        testTag = "settings_calendar_row",
                        onClick = {
                            AccessHapticEngine.tapLight()
                            if (state.calendarPermissionGranted) {
                                onSyncCalendar()
                            } else {
                                requestCalendarPerms()
                            }
                        }
                    )
                }
            }

            // Storage & Cloud Backup + Neural Controls
            item {
                val neural = state.neuralState
                val thresholdPct = (neural.sensitivityThreshold * 100f).toInt()
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "CLOUD & NEURAL ENGINE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    SettingsPermissionRow(
                        icon = if (state.cloudUid != null) Icons.Rounded.CloudDone else Icons.Outlined.Cloud,
                        title = if (state.cloudUid != null) "Google Cloud Sync" else "Local Room Storage",
                        subtitle = state.cloudUserEmail ?: "Optional Google sign-in for cloud backup",
                        granted = state.cloudUid != null,
                        actionLabel = if (state.cloudUid != null) "Manage" else "Connect",
                        alwaysClickable = true,
                        testTag = "settings_cloud_sync_row",
                        onClick = {
                            AccessHapticEngine.tapLight()
                            onOpenSyncSheet()
                        }
                    )

                    SettingsRowDivider()

                    SettingsToggleRow(
                        icon = Icons.Rounded.Psychology,
                        title = "Neural Auto-Guard",
                        subtitle = when {
                            neural.autoGuardPausedByUser -> "Paused • Passive learning continues"
                            neural.isReady -> "Armed at ${thresholdPct}% urge threshold"
                            else -> "Calibrating (Day ${neural.activeDaysObserved}/2 • ${neural.eventCount} signals)"
                        },
                        checked = !neural.autoGuardPausedByUser,
                        testTag = "settings_neural_autoguard_switch",
                        onCheckedChange = { enabled -> onSetNeuralAutoGuardPaused(!enabled) }
                    )

                    SettingsRowDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                AccessHapticEngine.tapLight()
                                showResetNeuralDialog = true
                            }
                            .padding(vertical = 8.dp)
                            .testTag("settings_neural_reset_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Reset learned neural model",
                                tint = colors.terracotta,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "Reset Learned Model",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
                                Text(
                                    text = "Clear captured signals & re-calibrate",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.softSurface)
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "Reset",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.terracotta
                            )
                        }
                    }
                }
            }

            // Home Screen Widgets Studio
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "HOME SCREEN WIDGETS",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AccessWidgetKind.entries.forEach { kind ->
                            val isMaster = kind == AccessWidgetKind.MASTER_HUB
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colors.softSurface)
                                    .clickable { onPinWidget(kind) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("settings_pin_widget_${kind.id}"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Widgets,
                                        contentDescription = kind.title,
                                        tint = if (isMaster) colors.terracotta else colors.espresso,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = kind.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = colors.espresso,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = kind.subtitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.taupe,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = kind.sizeSpec,
                                            style = AccessMonoStyles.TelemetrySmall,
                                            color = if (isMaster) colors.terracotta else colors.taupe
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (isMaster) colors.matteBlack else colors.card)
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(
                                        text = "Add",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isMaster) colors.onMatteBlack else colors.espresso
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // App Updates (GitHub Releases)
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "APP UPDATES",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SettingsPermissionRow(
                        icon = Icons.Rounded.SystemUpdate,
                        title = "Check for Updates",
                        subtitle = updateStatusText.ifBlank { "Check GitHub Releases for newer versions" },
                        granted = updateStatusText.startsWith("You're up to date"),
                        actionLabel = if (isCheckingUpdate) "Checking…" else "Check",
                        alwaysClickable = !isCheckingUpdate,
                        testTag = "settings_check_updates_row",
                        onClick = {
                            AccessHapticEngine.tapLight()
                            onCheckForUpdates()
                        }
                    )
                }
            }
        }
    }

    if (showResetNeuralDialog) {
        AlertDialog(
            onDismissRequest = { showResetNeuralDialog = false },
            containerColor = colors.card,
            title = {
                Text(
                    text = "Reset Neural Engine?",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.espresso
                )
            },
            text = {
                Text(
                    text = "Clears recorded urge signals and resets on-device weights. Access will start calibrating fresh.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetNeuralDialog = false
                        onResetNeuralModel()
                    }
                ) {
                    Text("Reset", color = colors.terracotta)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetNeuralDialog = false }) {
                    Text("Cancel", color = colors.espresso)
                }
            }
        )
    }

    if (showAccessibilityDisclosureDialog) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosureDialog = false },
            containerColor = colors.card,
            title = {
                Text(
                    text = "Accessibility Service Disclosure",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.espresso
                )
            },
            text = {
                Text(
                    text = "Access uses the Android Accessibility Service API strictly on-device and dynamically limits access ONLY to the specific apps you enable on the Shield page — solely to detect short-form video feeds (Reels, Shorts, Spotlight, TikTok, X, Reddit).\n\n" +
                        "Regular feeds, Stories, DMs, long-form videos, passwords, banking, and unselected apps are never monitored or sent off your device. Pause it in 1 tap anytime.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAccessibilityDisclosureDialog = false
                        UsageStatsTracker.openAccessibilitySettings(context)
                    },
                    modifier = Modifier.testTag("accessibility_disclosure_accept_button")
                ) {
                    Text("Continue to Settings", color = colors.terracotta)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAccessibilityDisclosureDialog = false },
                    modifier = Modifier.testTag("accessibility_disclosure_cancel_button")
                ) {
                    Text("Not Now", color = colors.espresso)
                }
            }
        )
    }
}

@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(
        color = AccessTokens.colors.stone.copy(alpha = 0.14f),
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

@Composable
private fun SettingsPermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    testTag: String,
    alwaysClickable: Boolean = false,
    onClick: () -> Unit
) {
    val colors = AccessTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.softSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (granted) colors.sageInk else colors.espresso,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted && !alwaysClickable) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Enabled",
                tint = colors.sageInk,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (granted) colors.card else colors.matteBlack)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (granted && actionLabel.contains("Sync", ignoreCase = true)) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = colors.espresso,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (granted) colors.espresso else colors.onMatteBlack
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = AccessTokens.colors
    Row(
        modifier = Modifier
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
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (checked) colors.terracotta else colors.taupe,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        AccessSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            testTag = testTag
        )
    }
}
