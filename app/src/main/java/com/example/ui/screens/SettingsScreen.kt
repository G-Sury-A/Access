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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import com.example.service.UsageStatsTracker
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessThemeMode
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState

@Composable
fun SettingsScreen(
    state: AccessUiState,
    onBack: () -> Unit,
    onSelectThemeMode: (AccessThemeMode) -> Unit,
    onOpenVault: () -> Unit,
    onToggleAutoFreeze: (Boolean) -> Unit,
    onToggleSoundEffects: (Boolean) -> Unit,
    onSetNeuralAutoGuardPaused: (Boolean) -> Unit,
    onResetNeuralModel: () -> Unit,
    onCalendarPermissionResult: (Boolean) -> Unit,
    onSyncCalendar: () -> Unit,
    onOpenSyncSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val colors = AccessTokens.colors
    val context = LocalContext.current
    var showResetNeuralDialog by remember { mutableStateOf(false) }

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
            // Top bar with Back button
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        onClick = onBack,
                        shape = CircleShape,
                        color = colors.card,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("settings_back_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = colors.espresso,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.espresso
                        )
                        Text(
                            text = "APPEARANCE • PERMISSIONS • GUARDRAILS",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }
                }
            }

            // Appearance (Light / Nocturnal Dark / System)
            item {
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

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.softSurface)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AccessThemeMode.entries.forEach { mode ->
                            val active = state.prefs.themeMode == mode
                            val icon = when (mode) {
                                AccessThemeMode.SYSTEM -> Icons.Rounded.SettingsBrightness
                                AccessThemeMode.LIGHT -> Icons.Rounded.LightMode
                                AccessThemeMode.DARK -> Icons.Rounded.DarkMode
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (active) colors.matteBlack else colors.softSurface)
                                    .clickable { onSelectThemeMode(mode) }
                                    .padding(vertical = 11.dp)
                                    .testTag("theme_mode_${mode.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = mode.label,
                                        tint = if (active) colors.onMatteBlack else colors.taupe,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) colors.onMatteBlack else colors.espresso
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // One-Time System Setup & Permissions (moved out of Shield & Vault!)
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "SYSTEM INTERCEPTION & CALENDAR",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    SettingsPermissionRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = "Scroll Shield Service",
                        subtitle = if (state.accessibilityEnabled) {
                            "Active • Shows 2× pop-up on Reels/Shorts & enforces Strict Days"
                        } else {
                            "Enable Accessibility to intercept Reels, Shorts & Strict Days"
                        },
                        granted = state.accessibilityEnabled,
                        actionLabel = "Enable",
                        testTag = "settings_accessibility_row",
                        onClick = { UsageStatsTracker.openAccessibilitySettings(context) }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    SettingsPermissionRow(
                        icon = Icons.Rounded.QueryStats,
                        title = "Usage Access Telemetry",
                        subtitle = if (state.usageAccessEnabled) {
                            "Active • Tracking daily social app scroll time"
                        } else {
                            "Grant Usage Access for accurate Today Scroll Meter"
                        },
                        granted = state.usageAccessEnabled,
                        actionLabel = "Enable",
                        testTag = "settings_usage_access_row",
                        onClick = { UsageStatsTracker.openUsageAccessSettings(context) }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    SettingsPermissionRow(
                        icon = Icons.Rounded.CalendarMonth,
                        title = "Android Calendar Sync",
                        subtitle = if (state.calendarPermissionGranted) {
                            "Connected • Syncing #AccessScroll & #AccessStrict events"
                        } else {
                            "Connect to sync schedules & Lock-In Days two-way"
                        },
                        granted = state.calendarPermissionGranted,
                        actionLabel = if (state.calendarPermissionGranted) "Sync Now" else "Connect",
                        alwaysClickable = true,
                        testTag = "settings_calendar_row",
                        onClick = {
                            if (state.calendarPermissionGranted) {
                                onSyncCalendar()
                            } else {
                                requestCalendarPerms()
                            }
                        }
                    )
                }
            }

            // Cloud Backup & Google Sync (moved out of Today top bar!)
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "STORAGE & CLOUD SYNC",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.softSurface)
                            .clickable(onClick = onOpenSyncSheet)
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                            .testTag("settings_cloud_sync_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (state.cloudUid != null) Icons.Rounded.CloudDone else Icons.Outlined.Cloud,
                                contentDescription = "Cloud backup",
                                tint = if (state.cloudUid != null) colors.terracotta else colors.espresso,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = if (state.cloudUid != null) "Google Cloud Connected" else "Local Room Primary",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
                                Text(
                                    text = state.cloudUserEmail ?: "Sign in with Google for optional cloud backup",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.matteBlack)
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = if (state.cloudUid != null) "Manage" else "Connect",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.onMatteBlack
                            )
                        }
                    }
                }
            }

            // Focus & Guardrail Preferences (Daily Limit, Auto-Freeze, Sound Effects)
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "FOCUS & GUARDRAILS",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    // Schedule-Driven Daily Allowance (Single Source of Truth)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.softSurface)
                            .clickable(onClick = onOpenVault)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("settings_schedule_allowance_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Daily Allowance (Schedule-Driven)",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "Automatically equals today's Calendar scroll schedules. Tap to edit schedules.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.card)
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

                    Spacer(modifier = Modifier.height(16.dp))

                    // Auto-apply Streak Freeze toggle (moved from Insights)
                    SettingsToggleRow(
                        icon = Icons.Rounded.AcUnit,
                        title = "Auto-apply Streak Freeze",
                        subtitle = "Automatically protect your streak if a busy day slips",
                        checked = state.prefs.autoFreezeEnabled,
                        testTag = "settings_auto_freeze_switch",
                        onCheckedChange = onToggleAutoFreeze
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // Sound Effects toggle (moved from Insights)
                    SettingsToggleRow(
                        icon = if (state.prefs.soundEffectsEnabled) {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        },
                        title = "Tactile Sound Effects",
                        subtitle = "Mechanical watch detents, chimes & lock snaps",
                        checked = state.prefs.soundEffectsEnabled,
                        testTag = "settings_sound_effects_switch",
                        onCheckedChange = onToggleSoundEffects
                    )
                }
            }

            // Autonomous Neural Engine Master Control
            item {
                val neural = state.neuralState
                val thresholdPct = (neural.sensitivityThreshold * 100f).toInt()
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "AUTONOMOUS NEURAL ENGINE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    SettingsToggleRow(
                        icon = Icons.Rounded.Psychology,
                        title = "Neural Auto-Guard",
                        subtitle = when {
                            neural.autoGuardPausedByUser ->
                                "Paused • Passive self-learning still runs quietly in the background"
                            neural.isReady ->
                                "Auto-armed • Calibrated at ${thresholdPct}% urge threshold"
                            else ->
                                "Auto-arms automatically once calibrated (${neural.eventCount}/12 signals)"
                        },
                        checked = !neural.autoGuardPausedByUser,
                        testTag = "settings_neural_autoguard_switch",
                        onCheckedChange = { enabled -> onSetNeuralAutoGuardPaused(!enabled) }
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.softSurface)
                            .clickable { showResetNeuralDialog = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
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
                                    text = "Clear captured signals & re-run fresh self-calibration",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.card)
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

            // Policy / Mechanics Reference Summary
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "VAULT & LOCK-IN RULES",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "• Daily allowance automatically equals today's Calendar scroll schedules — unused scheduled time banks once per window (never double-counted).\n" +
                            "• Saved scroll minutes expire after 7 days (oldest spent first). Achievement & Strict Day rewards never expire.\n" +
                            "• Emergency pop-up borrows (2m–15m) deduct 2× from your Time Vault.\n" +
                            "• Strict Lock-In Days allow 15m/day shared across distracting apps, lock Vault spending, and reward +20m permanent Vault per day.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.taupe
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
                    text = "This clears all recorded urge signals and resets the on-device neural weights. Access will automatically start learning fresh from your device history.",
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
                tint = if (granted) colors.sage else colors.espresso,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted && !alwaysClickable) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Enabled",
                tint = colors.sage,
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
                    if (granted) {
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
        modifier = Modifier.fillMaxWidth(),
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
                    color = colors.espresso
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onMatteBlack,
                checkedTrackColor = colors.matteBlack,
                uncheckedThumbColor = colors.espresso,
                uncheckedTrackColor = colors.softSurface
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}
