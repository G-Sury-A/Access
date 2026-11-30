package com.example.ui.screens

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.PlatformCategory
import com.example.service.CalendarScheduleBridge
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
    val context = LocalContext.current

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

    // Spend Time Vault state (supports any balance 1m..480m and instant Start Now or scheduled slots)
    val maxSpendable = vaultBalance.coerceIn(0, 480)
    var vaultStartMode by remember { mutableStateOf(VaultStartMode.START_NOW) }
    var vaultDurationMinutes by remember(vaultBalance) {
        mutableIntStateOf(
            if (maxSpendable <= 0) 0 else minOf(maxSpendable, 15)
        )
    }
    var vaultCustomStartMinute by remember {
        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        mutableIntStateOf(((nowMin + 15) / 5 * 5) % 1440)
    }

    var writeToCalendar by remember { mutableStateOf(calendarPermissionGranted) }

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

    fun openTimePicker(initialMinute: Int, onPicked: (Int) -> Unit) {
        val h = (initialMinute / 60).coerceIn(0, 23)
        val m = (initialMinute % 60).coerceIn(0, 59)
        TimePickerDialog(
            context,
            { _, pickedHour, pickedMinute ->
                onClearError()
                onPicked(pickedHour * 60 + pickedMinute)
            },
            h,
            m,
            false
        ).show()
    }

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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Column {
            Text(
                text = if (spendFromVault) "Use Saved Vault Time" else "Calendar Scroll Schedule",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.espresso
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (spendFromVault) {
                    "Spend banked minutes (${vaultBalance}m saved) right now or for a later slot. Any unused time auto-refunds back."
                } else {
                    "Scroll Reels & Shorts uninterrupted during this window. Any unused minutes auto-bank into your Time Vault."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (spendFromVault) colors.terracotta else colors.taupe
            )
        }

        // Mode segmented pill: Calendar Routine vs Spend Time Vault
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(999.dp))
                .background(colors.softSurface)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                false to "Calendar Routine",
                true to "Use Vault (${vaultBalance}m)"
            ).forEach { (isVaultMode, label) ->
                val active = spendFromVault == isVaultMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (active) colors.matteBlack else colors.softSurface)
                        .clickable { switchMode(isVaultMode) }
                        .padding(vertical = 11.dp)
                        .testTag(if (isVaultMode) "mode_spend_vault" else "mode_calendar_routine"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) colors.onMatteBlack else colors.espresso
                    )
                }
            }
        }

        // Target Platform selector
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
                    val active = idx == selectedTargetIndex
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) colors.matteBlack else colors.softSurface)
                            .clickable {
                                onClearError()
                                selectedTargetIndex = idx
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("sheet_platform_${item.tagSuffix}")
                    ) {
                        Text(
                            text = item.displayName,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) colors.onMatteBlack else colors.espresso
                        )
                    }
                }
            }
        }

        if (spendFromVault) {
            // SPEND TIME VAULT FLOW
            if (isStrictDayToday) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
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
                                contentDescription = "Vault locked on Strict Day",
                                tint = colors.terracotta,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Time Vault locked today",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "Strict Lock-In Day is active. Vault withdrawals are disabled today — enjoy your 15m shared unscheduled pool and earn +20m permanent Vault.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                    }
                }
            } else if (vaultBalance <= 0) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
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
                                contentDescription = "Empty Time Vault",
                                tint = colors.terracotta,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Time Vault is empty",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "Bank today's unused allowance, end a Calendar scroll window early, or claim +15m/+20m achievement rewards in Insights.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                    }
                }
            } else {
                // 1. WHEN TO USE selector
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
                                VaultStartMode.START_NOW -> "UNLOCKS IMMEDIATELY"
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
                            val active = vaultStartMode == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (active) colors.matteBlack else colors.softSurface)
                                    .clickable {
                                        onClearError()
                                        vaultStartMode = mode
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag(mode.tag)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (mode == VaultStartMode.START_NOW) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = if (active) colors.onMatteBlack else colors.terracotta,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) colors.onMatteBlack else colors.espresso
                                    )
                                }
                            }
                        }
                    }

                    if (vaultStartMode == VaultStartMode.CUSTOM) {
                        TimeStepperCard(
                            label = "START TIME",
                            minuteOfDay = vaultCustomStartMinute,
                            testTag = "vault_custom_start_picker",
                            onOpenPicker = {
                                openTimePicker(vaultCustomStartMinute) { picked ->
                                    vaultCustomStartMinute = picked.coerceIn(0, 1439)
                                }
                            },
                            onStep = { delta ->
                                onClearError()
                                vaultCustomStartMinute = ((vaultCustomStartMinute + delta) % 1440 + 1440) % 1440
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 2. VAULT DURATION selector (works for ANY balance 1m..480m!)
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

                    // Tactile stepper card for exact duration control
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
                            Surface(
                                onClick = {
                                    onClearError()
                                    vaultDurationMinutes = (vaultDurationMinutes - stepAmount).coerceAtLeast(1)
                                },
                                enabled = vaultDurationMinutes > 1,
                                shape = CircleShape,
                                color = colors.card,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("vault_dur_minus")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Remove,
                                        contentDescription = "Decrease duration",
                                        tint = if (vaultDurationMinutes > 1) colors.espresso else colors.stone,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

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

                            Surface(
                                onClick = {
                                    onClearError()
                                    vaultDurationMinutes = (vaultDurationMinutes + stepAmount).coerceAtMost(maxSpendable)
                                },
                                enabled = vaultDurationMinutes < maxSpendable,
                                shape = CircleShape,
                                color = colors.card,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("vault_dur_plus")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "Increase duration",
                                        tint = if (vaultDurationMinutes < maxSpendable) colors.espresso else colors.stone,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Quick duration chips tailored to the user's actual balance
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
                                val active = activeDurationMinutes == mins
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) colors.terracotta else colors.softSurface)
                                        .clickable {
                                            onClearError()
                                            vaultDurationMinutes = mins
                                        }
                                        .padding(horizontal = 14.dp, vertical = 9.dp)
                                        .testTag("vault_dur_${mins}m")
                                ) {
                                    Text(
                                        text = label,
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = if (active) colors.onTerracotta else colors.espresso
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // CALENDAR ROUTINE FLOW (Recurring Days + Start/End Time)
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

                // Quick preset chips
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
                        val active = daysMask == presetMask
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) colors.terracotta else colors.softSurface)
                                .clickable {
                                    onClearError()
                                    daysMask = presetMask
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("preset_days_${label.lowercase().replace("[^a-z]".toRegex(), "_")}")
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) colors.onTerracotta else colors.espresso
                            )
                        }
                    }
                }

                // 7-day tactile circular toggle row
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
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(if (selected) colors.matteBlack else colors.softSurface)
                                .clickable {
                                    onClearError()
                                    daysMask = if (selected) daysMask and bit.inv() else daysMask or bit
                                }
                                .testTag("weekday_chip_$idx"),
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

            // Start & End Time tactile selector pair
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
                            openTimePicker(routineStartMinute) { picked ->
                                routineStartMinute = picked.coerceIn(0, 23 * 60 + 50)
                                if (routineEndMinute <= routineStartMinute + 5) {
                                    routineEndMinute = (routineStartMinute + 30).coerceAtMost(23 * 60 + 55)
                                }
                            }
                        },
                        onStep = { delta ->
                            onClearError()
                            val next = (routineStartMinute + delta).coerceIn(0, 23 * 60 + 50)
                            routineStartMinute = next
                            if (routineEndMinute <= next + 5) {
                                routineEndMinute = (next + 30).coerceAtMost(23 * 60 + 55)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )

                    TimeStepperCard(
                        label = "END",
                        minuteOfDay = routineEndMinute,
                        testTag = "end_time_picker",
                        onOpenPicker = {
                            openTimePicker(routineEndMinute) { picked ->
                                routineEndMinute = picked.coerceIn(5, 23 * 60 + 59)
                            }
                        },
                        onStep = { delta ->
                            onClearError()
                            routineEndMinute = (routineEndMinute + delta).coerceIn(
                                (routineStartMinute + 5).coerceAtMost(23 * 60 + 55),
                                23 * 60 + 59
                            )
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                                "Creates #AccessScroll event visible in Calendar"
                            } else {
                                "Optional — toggle on to grant Calendar permission"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.taupe
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = writeToCalendar,
                    onCheckedChange = { checked ->
                        writeToCalendar = checked
                        if (checked && !calendarPermissionGranted) {
                            onRequestCalendarPermission()
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onMatteBlack,
                        checkedTrackColor = colors.matteBlack,
                        uncheckedThumbColor = colors.espresso,
                        uncheckedTrackColor = colors.card
                    ),
                    modifier = Modifier.testTag("toggle_write_calendar")
                )
            }
        }

        // Inline error callout so sheet errors are immediately visible (never hidden behind sheet!)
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

        // Confirm CTA
        Surface(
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
            enabled = canSubmit,
            shape = RoundedCornerShape(999.dp),
            color = when {
                !canSubmit -> colors.stone
                spendFromVault && vaultStartMode == VaultStartMode.START_NOW -> colors.terracotta
                else -> colors.matteBlack
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("confirm_schedule_button")
        ) {
            Box(
                modifier = Modifier.padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        spendFromVault && isStrictDayToday -> "Vault Locked During Strict Day"
                        spendFromVault && vaultBalance <= 0 -> "No Minutes Saved in Vault Yet"
                        !durationValid -> if (spendFromVault) "Pick at least 1m to spend" else "End time must be 5m – 8h after start"
                        !hasEnoughVault -> "Need ${activeDurationMinutes}m in Time Vault (${vaultBalance}m saved)"
                        spendFromVault && vaultStartMode == VaultStartMode.START_NOW ->
                            "Unlock ${formatWindowDuration(activeDurationMinutes)} from Vault Now"
                        spendFromVault ->
                            "Schedule ${formatWindowDuration(activeDurationMinutes)} from Vault"
                        writeToCalendar && calendarPermissionGranted ->
                            "Create ${formatWindowDuration(activeDurationMinutes)} Calendar Schedule"
                        else ->
                            "Save ${formatWindowDuration(activeDurationMinutes)} Scroll Schedule"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = when {
                        !canSubmit -> colors.card
                        spendFromVault && vaultStartMode == VaultStartMode.START_NOW -> colors.onTerracotta
                        else -> colors.onMatteBlack
                    }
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
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.softSurface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenPicker)
                    .padding(vertical = 4.dp)
                    .testTag(testTag),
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
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = CalendarScheduleBridge.formatMinuteOfDay(minuteOfDay),
                style = MaterialTheme.typography.titleLarge,
                color = colors.espresso,
                modifier = Modifier.clickable(onClick = onOpenPicker)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = { onStep(-15) },
                    shape = CircleShape,
                    color = colors.card,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Subtract 15 minutes",
                            tint = colors.espresso,
                            modifier = Modifier.size(16.dp)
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
                    shape = CircleShape,
                    color = colors.card,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add 15 minutes",
                            tint = colors.espresso,
                            modifier = Modifier.size(16.dp)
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
