package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.PlatformCategory
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.service.CalendarScheduleBridge
import com.example.ui.components.AccessIconCircleButton
import com.example.ui.components.AccessPrimaryPillButton
import com.example.ui.components.AccessSegmentedControl
import com.example.ui.components.AccessSelectChip
import com.example.ui.components.AccessStickySheetShell
import com.example.ui.components.PlatformBrandIcon
import com.example.ui.components.AccessSwitch
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import java.util.Calendar

private data class TargetChoice(
    val packageName: String,
    val displayName: String,
    val category: String,
    val tagSuffix: String
)

private enum class VaultStartMode(val label: String, val offsetMinutes: Int, val tag: String) {
    START_NOW("Start Now", 0, "vault_start_now"),
    IN_10M("In 10m", 10, "vault_start_10m"),
    IN_30M("In 30m", 30, "vault_start_30m"),
    IN_1H("In 1h", 60, "vault_start_1h"),
    CUSTOM("Pick Time", -1, "vault_start_custom")
}

private enum class ActiveTimePickerField {
    ROUTINE_START,
    ROUTINE_END,
    VAULT_CUSTOM_START
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScheduleSheetContent(
    rules: List<MonitoredAppRuleEntity>,
    vaultBalance: Int,
    calendarPermissionGranted: Boolean,
    isStrictDayToday: Boolean = false,
    initialSpendFromVault: Boolean = false,
    inlineError: String? = null,
    onClearError: () -> Unit = {},
    onRequestCalendarPermission: () -> Unit,
    onConfirm: (
        targetPackage: String,
        targetName: String,
        category: String,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        daysOfWeekMask: Int,
        spendFromVault: Boolean,
        writeToCalendarApp: Boolean,
        startNow: Boolean
    ) -> Unit
) {
    val colors = AccessTokens.colors

    val targets = remember(rules) {
        buildList {
            add(
                TargetChoice(
                    packageName = "ALL",
                    displayName = "All Reels & Shorts",
                    category = PlatformCategory.SHORT_FORM.name,
                    tagSuffix = "all"
                )
            )
            rules.forEach { rule ->
                add(
                    TargetChoice(
                        packageName = rule.packageName,
                        displayName = rule.displayName,
                        category = rule.category,
                        tagSuffix = rule.shortCode.lowercase()
                    )
                )
            }
        }
    }

    var spendFromVault by remember(initialSpendFromVault) { mutableStateOf(initialSpendFromVault) }
    var selectedTargetIndex by remember { mutableIntStateOf(0) }

    // Calendar routine state (default: Mon-Fri 3:00 PM – 5:30 PM = 2h 30m)
    var daysMask by remember { mutableIntStateOf(CalendarScheduleBridge.MASK_WEEKDAYS) }
    var routineStartMinute by remember { mutableIntStateOf(15 * 60) }
    var routineEndMinute by remember { mutableIntStateOf(17 * 60 + 30) }

    // Spend Time Vault state (supports any balance 1m..480m)
    val maxSpendable = vaultBalance.coerceIn(0, 480)
    var vaultStartMode by remember { mutableStateOf(VaultStartMode.START_NOW) }
    var vaultDurationMinutes by remember(vaultBalance) {
        mutableIntStateOf(if (maxSpendable <= 0) 0 else minOf(maxSpendable, 15))
    }
    var vaultCustomStartMinute by remember {
        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        mutableIntStateOf(((nowMin + 15) / 5 * 5) % 1440)
    }

    var writeToCalendar by remember { mutableStateOf(calendarPermissionGranted) }
    var activeTimePickerField by remember { mutableStateOf<ActiveTimePickerField?>(null) }

    val selectedTarget = targets.getOrElse(selectedTargetIndex) { targets.first() }
    val activeDurationMinutes = if (spendFromVault) {
        vaultDurationMinutes.coerceIn(0, maxSpendable)
    } else {
        (routineEndMinute - routineStartMinute).coerceAtLeast(0)
    }
    val durationValid = if (spendFromVault) {
        activeDurationMinutes in 1..480
    } else {
        activeDurationMinutes in 5..480
    }
    val hasEnoughVault = !spendFromVault || (!isStrictDayToday && vaultBalance > 0 && vaultBalance >= activeDurationMinutes)
    val canSubmit = durationValid && hasEnoughVault

    fun switchMode(toVault: Boolean) {
        onClearError()
        spendFromVault = toVault
        if (toVault) {
            vaultStartMode = VaultStartMode.START_NOW
            if (maxSpendable > 0 && (vaultDurationMinutes <= 0 || vaultDurationMinutes > maxSpendable)) {
                vaultDurationMinutes = minOf(maxSpendable, 15)
            }
        }
    }

    val confirmLabel = when {
        spendFromVault && isStrictDayToday -> "Vault Locked During Strict Day"
        spendFromVault && vaultBalance <= 0 -> "No Minutes Saved in Vault"
        !durationValid -> if (spendFromVault) "Pick at least 1m to spend" else "End must be 5m – 8h after start"
        !hasEnoughVault -> "Need ${activeDurationMinutes}m in Vault (${vaultBalance}m saved)"
        spendFromVault && vaultStartMode == VaultStartMode.START_NOW ->
            "Unlock ${formatWindowDuration(activeDurationMinutes)} Now"
        spendFromVault ->
            "Schedule ${formatWindowDuration(activeDurationMinutes)} from Vault"
        writeToCalendar && calendarPermissionGranted ->
            "Create ${formatWindowDuration(activeDurationMinutes)} Calendar Routine"
        else ->
            "Save ${formatWindowDuration(activeDurationMinutes)} Routine"
    }

    AccessStickySheetShell(
        eyebrow = if (spendFromVault) "TIME VAULT • ${vaultBalance}M SAVED" else "CALENDAR SCROLL ROUTINE",
        title = if (spendFromVault) "Use Saved Vault Time" else "Schedule Scroll Window",
        subtitle = if (spendFromVault) {
            "Unlock saved minutes now or later. Unused time refunds automatically."
        } else {
            "Scroll uninterrupted inside this window. Unused minutes auto-bank."
        },
        subtitleAccent = spendFromVault,
        footer = {
            AccessPrimaryPillButton(
                text = confirmLabel,
                enabled = canSubmit,
                containerColor = if (spendFromVault && vaultStartMode == VaultStartMode.START_NOW) {
                    colors.terracotta
                } else {
                    colors.matteBlack
                },
                contentColor = if (spendFromVault && vaultStartMode == VaultStartMode.START_NOW) {
                    colors.onTerracotta
                } else {
                    colors.onMatteBlack
                },
                playHaptic = false,
                onClick = {
                    val calNow = Calendar.getInstance()
                    val nowMin = calNow.get(Calendar.HOUR_OF_DAY) * 60 + calNow.get(Calendar.MINUTE)
                    val finalStartMin: Int
                    val finalEndMin: Int
                    val finalStartNow: Boolean
                    if (spendFromVault) {
                        finalStartNow = vaultStartMode == VaultStartMode.START_NOW
                        finalStartMin = when (vaultStartMode) {
                            VaultStartMode.START_NOW -> nowMin
                            VaultStartMode.CUSTOM -> vaultCustomStartMinute
                            else -> (nowMin + vaultStartMode.offsetMinutes) % 1440
                        }
                        finalEndMin = finalStartMin + activeDurationMinutes
                    } else {
                        finalStartNow = false
                        finalStartMin = routineStartMinute
                        finalEndMin = routineEndMinute
                    }
                    onConfirm(
                        selectedTarget.packageName,
                        selectedTarget.displayName,
                        selectedTarget.category,
                        finalStartMin,
                        finalEndMin,
                        if (spendFromVault) 0 else daysMask,
                        spendFromVault,
                        writeToCalendar && calendarPermissionGranted,
                        finalStartNow
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "confirm_schedule_button"
            )
        }
    ) {
        // Sliding Mode Switcher: Routine vs Spend Vault
        AccessSegmentedControl(
            items = listOf("Calendar Routine", "Use Vault (${vaultBalance}m)"),
            selectedIndex = if (spendFromVault) 1 else 0,
            onSelect = { idx -> switchMode(idx == 1) },
            containerColor = colors.softSurface,
            inactiveContentColor = colors.espresso,
            testTagForIndex = { idx -> if (idx == 1) "mode_spend_vault" else "mode_calendar_routine" }
        )

        // Target Platform Selector (48dp chips)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "APPLY TO",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                targets.forEachIndexed { idx, item ->
                    AccessSelectChip(
                        label = item.displayName,
                        selected = idx == selectedTargetIndex,
                        leadingContent = {
                            PlatformBrandIcon(
                                packageName = item.packageName,
                                size = 20.dp,
                                cornerRadius = 6.dp
                            )
                        },
                        onClick = {
                            onClearError()
                            selectedTargetIndex = idx
                        },
                        testTag = "sheet_platform_${item.tagSuffix}"
                    )
                }
            }
        }

        if (spendFromVault) {
            if (isStrictDayToday) {
                VaultStatusBanner(
                    title = "Time Vault locked today",
                    body = "Strict Lock-In Day is active. Stay within your 15m shared pool to earn +20m permanent Vault."
                )
            } else if (vaultBalance <= 0) {
                VaultStatusBanner(
                    title = "Time Vault is empty",
                    body = "Bank unused allowance, end a scroll window early, or claim rewards in Insights."
                )
            } else {
                // 1. WHEN TO USE
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "WHEN TO USE",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                        Text(
                            text = when (vaultStartMode) {
                                VaultStartMode.START_NOW -> "UNLOCKS NOW"
                                VaultStartMode.CUSTOM -> CalendarScheduleBridge.formatMinuteOfDay(vaultCustomStartMinute)
                                else -> "STARTS ${vaultStartMode.label.uppercase()}"
                            },
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.terracotta
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VaultStartMode.entries.forEach { mode ->
                            AccessSelectChip(
                                label = mode.label,
                                selected = vaultStartMode == mode,
                                icon = if (mode == VaultStartMode.START_NOW) Icons.Rounded.PlayArrow else null,
                                onClick = {
                                    onClearError()
                                    vaultStartMode = mode
                                },
                                testTag = mode.tag
                            )
                        }
                    }

                    if (vaultStartMode == VaultStartMode.CUSTOM) {
                        TimeStepperCard(
                            label = "START TIME",
                            minuteOfDay = vaultCustomStartMinute,
                            testTag = "vault_custom_start_picker",
                            onOpenPicker = {
                                AccessHapticEngine.tapLight()
                                activeTimePickerField = ActiveTimePickerField.VAULT_CUSTOM_START
                            },
                            onStep = { delta ->
                                onClearError()
                                vaultCustomStartMinute = ((vaultCustomStartMinute + delta) % 1440 + 1440) % 1440
                                val pos = vaultCustomStartMinute / 1440f
                                AccessHapticEngine.dialDetent(pos)
                                AccessSoundEngine.playDialTick(pos)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 2. VAULT DURATION (48dp tactile steppers + chips)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "VAULT DURATION",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                        Text(
                            text = "${vaultBalance - activeDurationMinutes}m LEFT AFTER",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.sage
                        )
                    }

                    val stepAmount = if (maxSpendable < 5) 1 else 5
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = colors.softSurface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AccessIconCircleButton(
                                icon = Icons.Rounded.Remove,
                                contentDescription = "Decrease duration",
                                enabled = vaultDurationMinutes > 1,
                                playHaptic = false,
                                onClick = {
                                    onClearError()
                                    val next = (vaultDurationMinutes - stepAmount).coerceAtLeast(1)
                                    vaultDurationMinutes = next
                                    val pos = next.toFloat() / maxSpendable.coerceAtLeast(1)
                                    AccessHapticEngine.dialDetent(pos)
                                    AccessSoundEngine.playDialTick(pos)
                                },
                                testTag = "vault_dur_minus"
                            )

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = formatWindowDuration(activeDurationMinutes),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = colors.espresso,
                                    modifier = Modifier.testTag("vault_duration_value")
                                )
                                Text(
                                    text = "OF ${formatWindowDuration(vaultBalance)} SAVED",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.taupe
                                )
                            }

                            AccessIconCircleButton(
                                icon = Icons.Rounded.Add,
                                contentDescription = "Increase duration",
                                enabled = vaultDurationMinutes < maxSpendable,
                                playHaptic = false,
                                onClick = {
                                    onClearError()
                                    val next = (vaultDurationMinutes + stepAmount).coerceAtMost(maxSpendable)
                                    vaultDurationMinutes = next
                                    val pos = next.toFloat() / maxSpendable.coerceAtLeast(1)
                                    AccessHapticEngine.dialDetent(pos)
                                    AccessSoundEngine.playDialTick(pos)
                                },
                                testTag = "vault_dur_plus"
                            )
                        }
                    }

                    val quickOptions = remember(maxSpendable) {
                        buildList {
                            listOf(5, 10, 15, 20, 30, 60).forEach { m ->
                                if (m <= maxSpendable) add(m to "${m}m")
                            }
                            if (maxSpendable > 0 && none { it.first == maxSpendable }) {
                                add(maxSpendable to "All (${maxSpendable}m)")
                            }
                        }
                    }
                    if (quickOptions.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            quickOptions.forEach { (mins, label) ->
                                AccessSelectChip(
                                    label = label,
                                    selected = activeDurationMinutes == mins,
                                    useAccentWhenSelected = true,
                                    onClick = {
                                        onClearError()
                                        vaultDurationMinutes = mins
                                    },
                                    testTag = "vault_dur_${mins}m"
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // CALENDAR ROUTINE FLOW
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "REPEAT DAYS",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Text(
                        text = CalendarScheduleBridge.formatDaysSummary(daysMask),
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.terracotta
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "Mon–Fri" to CalendarScheduleBridge.MASK_WEEKDAYS,
                        "Sat–Sun" to CalendarScheduleBridge.MASK_WEEKENDS,
                        "Every Day" to CalendarScheduleBridge.MASK_EVERY_DAY,
                        "One-Time" to 0
                    ).forEach { (label, presetMask) ->
                        AccessSelectChip(
                            label = label,
                            selected = daysMask == presetMask,
                            useAccentWhenSelected = true,
                            onClick = {
                                onClearError()
                                daysMask = presetMask
                            },
                            testTag = "preset_days_${label.lowercase().replace("[^a-z]".toRegex(), "_")}"
                        )
                    }
                }

                // 7-day tactile circular toggles (48dp touch height)
                val dayItems = listOf(
                    "M" to CalendarScheduleBridge.MASK_MON,
                    "T" to CalendarScheduleBridge.MASK_TUE,
                    "W" to CalendarScheduleBridge.MASK_WED,
                    "T" to CalendarScheduleBridge.MASK_THU,
                    "F" to CalendarScheduleBridge.MASK_FRI,
                    "S" to CalendarScheduleBridge.MASK_SAT,
                    "S" to CalendarScheduleBridge.MASK_SUN
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    dayItems.forEachIndexed { idx, (letter, bit) ->
                        val selected = (daysMask and bit) != 0
                        val interactionSource = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .minimumInteractiveComponentSize()
                                .tactilePressScale(interactionSource, pressedScale = 0.90f)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null
                                ) {
                                    onClearError()
                                    AccessHapticEngine.tabSelect()
                                    daysMask = if (selected) daysMask and bit.inv() else daysMask or bit
                                }
                                .testTag("weekday_chip_$idx"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) colors.matteBlack else colors.softSurface),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = letter,
                                    style = AccessMonoStyles.TelemetryMedium,
                                    color = if (selected) colors.onMatteBlack else colors.espresso
                                )
                            }
                        }
                    }
                }
            }

            // Start & End Time Selector Pair
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SCROLL WINDOW TIME",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Text(
                        text = if (durationValid) formatWindowDuration(activeDurationMinutes) else "INVALID RANGE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = if (durationValid) colors.terracotta else colors.taupe
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TimeStepperCard(
                        label = "START",
                        minuteOfDay = routineStartMinute,
                        testTag = "start_time_picker",
                        onOpenPicker = {
                            AccessHapticEngine.tapLight()
                            activeTimePickerField = ActiveTimePickerField.ROUTINE_START
                        },
                        onStep = { delta ->
                            onClearError()
                            val next = (routineStartMinute + delta).coerceIn(0, 23 * 60 + 50)
                            routineStartMinute = next
                            if (routineEndMinute <= next + 5) {
                                routineEndMinute = (next + 30).coerceAtMost(23 * 60 + 55)
                            }
                            val pos = next / 1440f
                            AccessHapticEngine.dialDetent(pos)
                            AccessSoundEngine.playDialTick(pos)
                        },
                        modifier = Modifier.weight(1f)
                    )

                    TimeStepperCard(
                        label = "END",
                        minuteOfDay = routineEndMinute,
                        testTag = "end_time_picker",
                        onOpenPicker = {
                            AccessHapticEngine.tapLight()
                            activeTimePickerField = ActiveTimePickerField.ROUTINE_END
                        },
                        onStep = { delta ->
                            onClearError()
                            val next = (routineEndMinute + delta).coerceIn(
                                (routineStartMinute + 5).coerceAtMost(23 * 60 + 55),
                                23 * 60 + 59
                            )
                            routineEndMinute = next
                            val pos = next / 1440f
                            AccessHapticEngine.dialDetent(pos)
                            AccessSoundEngine.playDialTick(pos)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Write to Android Calendar App toggle row
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.softSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = "Calendar sync",
                        tint = colors.terracotta,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Add to Calendar app",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.espresso
                        )
                        Text(
                            text = if (calendarPermissionGranted) {
                                "Creates #AccessScroll event"
                            } else {
                                "Toggle to grant Calendar access"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.taupe
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                AccessSwitch(
                    checked = writeToCalendar,
                    onCheckedChange = { checked ->
                        writeToCalendar = checked
                        if (checked && !calendarPermissionGranted) {
                            onRequestCalendarPermission()
                        }
                    },
                    uncheckedTrackColor = colors.card,
                    testTag = "toggle_write_calendar"
                )
            }
        }

        // Inline error callout
        if (!inlineError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.terracotta.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sheet_inline_error")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Schedule error",
                        tint = colors.terracotta,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = inlineError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.espresso
                    )
                }
            }
        }
    }

    // Native Material 3 TimePicker Dialog (replaces jarring legacy TimePickerDialog)
    val pickerField = activeTimePickerField
    if (pickerField != null) {
        val initialMin = when (pickerField) {
            ActiveTimePickerField.ROUTINE_START -> routineStartMinute
            ActiveTimePickerField.ROUTINE_END -> routineEndMinute
            ActiveTimePickerField.VAULT_CUSTOM_START -> vaultCustomStartMinute
        }
        val timePickerState = rememberTimePickerState(
            initialHour = (initialMin / 60).coerceIn(0, 23),
            initialMinute = (initialMin % 60).coerceIn(0, 59),
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { activeTimePickerField = null },
            containerColor = colors.card,
            title = {
                Text(
                    text = when (pickerField) {
                        ActiveTimePickerField.ROUTINE_START -> "Start Time"
                        ActiveTimePickerField.ROUTINE_END -> "End Time"
                        ActiveTimePickerField.VAULT_CUSTOM_START -> "Vault Start Time"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.espresso
                )
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(
                        state = timePickerState,
                        colors = TimePickerDefaults.colors(
                            clockDialColor = colors.softSurface,
                            selectorColor = colors.terracotta,
                            containerColor = colors.card,
                            periodSelectorBorderColor = colors.stone.copy(alpha = 0.3f),
                            periodSelectorSelectedContainerColor = colors.matteBlack,
                            periodSelectorUnselectedContainerColor = colors.softSurface,
                            periodSelectorSelectedContentColor = colors.onMatteBlack,
                            periodSelectorUnselectedContentColor = colors.espresso,
                            timeSelectorSelectedContainerColor = colors.terracotta.copy(alpha = 0.16f),
                            timeSelectorUnselectedContainerColor = colors.softSurface,
                            timeSelectorSelectedContentColor = colors.terracotta,
                            timeSelectorUnselectedContentColor = colors.espresso,
                            clockDialSelectedContentColor = colors.onTerracotta,
                            clockDialUnselectedContentColor = colors.espresso
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearError()
                        val picked = timePickerState.hour * 60 + timePickerState.minute
                        when (pickerField) {
                            ActiveTimePickerField.ROUTINE_START -> {
                                routineStartMinute = picked.coerceIn(0, 23 * 60 + 50)
                                if (routineEndMinute <= routineStartMinute + 5) {
                                    routineEndMinute = (routineStartMinute + 30).coerceAtMost(23 * 60 + 55)
                                }
                            }
                            ActiveTimePickerField.ROUTINE_END -> {
                                routineEndMinute = picked.coerceIn(5, 23 * 60 + 59)
                            }
                            ActiveTimePickerField.VAULT_CUSTOM_START -> {
                                vaultCustomStartMinute = picked.coerceIn(0, 1439)
                            }
                        }
                        AccessHapticEngine.tabSelect()
                        activeTimePickerField = null
                    }
                ) {
                    Text("Set Time", color = colors.terracotta)
                }
            },
            dismissButton = {
                TextButton(onClick = { activeTimePickerField = null }) {
                    Text("Cancel", color = colors.espresso)
                }
            }
        )
    }
}

@Composable
private fun VaultStatusBanner(
    title: String,
    body: String
) {
    val colors = AccessTokens.colors
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.softSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.terracotta.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Savings,
                    contentDescription = title,
                    tint = colors.terracotta,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )
            }
        }
    }
}

@Composable
private fun TimeStepperCard(
    label: String,
    minuteOfDay: Int,
    testTag: String,
    onOpenPicker: () -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val minusInteraction = remember { MutableInteractionSource() }
    val plusInteraction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.softSurface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenPicker)
                    .padding(vertical = 4.dp)
                    .testTag(testTag),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = "Pick $label time",
                        tint = colors.terracotta,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = label,
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = CalendarScheduleBridge.formatMinuteOfDay(minuteOfDay),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.espresso
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = { onStep(-15) },
                    interactionSource = minusInteraction,
                    shape = CircleShape,
                    color = colors.card,
                    modifier = Modifier
                        .size(48.dp)
                        .tactilePressScale(minusInteraction, pressedScale = 0.90f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Subtract 15 minutes",
                            tint = colors.espresso,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = "15m",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
                Surface(
                    onClick = { onStep(15) },
                    interactionSource = plusInteraction,
                    shape = CircleShape,
                    color = colors.card,
                    modifier = Modifier
                        .size(48.dp)
                        .tactilePressScale(plusInteraction, pressedScale = 0.90f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add 15 minutes",
                            tint = colors.espresso,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

fun formatWindowDuration(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}
