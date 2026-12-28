package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.StrictPeriodPreset
import com.example.domain.AccessRepository
import com.example.service.AccessHapticEngine
import com.example.ui.components.AccessPrimaryPillButton
import com.example.ui.components.AccessSelectChip
import com.example.ui.components.AccessStickySheetShell
import com.example.ui.components.AccessSwitch
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private enum class LockInQuickOption(
    val title: String,
    val preset: StrictPeriodPreset,
    val startOffsetDays: Int,
    val durationDays: Int,
    val defaultLabel: String
) {
    TODAY("Today (1d)", StrictPeriodPreset.DAY, 0, 1, "Strict Focus Day"),
    TOMORROW("Tomorrow (1d)", StrictPeriodPreset.DAY, 1, 1, "Strict Focus Day"),
    THIS_WEEK("7-Day Week", StrictPeriodPreset.WEEK, 0, 7, "Lock-In Week"),
    TWO_WEEKS("2 Weeks", StrictPeriodPreset.WEEK, 0, 14, "Deep Sprint"),
    THIS_MONTH("30-Day Month", StrictPeriodPreset.MONTH, 0, 30, "Lock-In Month"),
    CUSTOM("Custom", StrictPeriodPreset.CUSTOM, 0, 3, "Custom Lock-In")
}

private enum class ActiveDatePickerField {
    START,
    END
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StrictPeriodSheetContent(
    calendarPermissionGranted: Boolean,
    onRequestCalendarPermission: () -> Unit,
    onConfirm: (
        label: String,
        startDateKey: String,
        endDateKey: String,
        preset: StrictPeriodPreset,
        writeToCalendarApp: Boolean
    ) -> Unit
) {
    val colors = AccessTokens.colors
    val todayKey = remember { AccessRepository.dateKeyForOffset(0) }

    var selectedOption by remember { mutableStateOf(LockInQuickOption.THIS_WEEK) }
    var startDateKey by remember { mutableStateOf(todayKey) }
    var endDateKey by remember { mutableStateOf(AccessRepository.dateKeyForOffset(6)) }
    var labelText by remember { mutableStateOf("Lock-In Week") }
    var writeToCalendar by remember { mutableStateOf(calendarPermissionGranted) }
    var activeDateField by remember { mutableStateOf<ActiveDatePickerField?>(null) }

    val totalDays = AccessRepository.daysBetweenInclusive(startDateKey, endDateKey)
    val totalVaultReward = totalDays * AccessRepository.STRICT_DAY_VAULT_REWARD_MINS
    val datesValid = endDateKey >= startDateKey

    fun applyQuickOption(opt: LockInQuickOption) {
        selectedOption = opt
        if (opt != LockInQuickOption.CUSTOM) {
            startDateKey = AccessRepository.dateKeyForOffset(opt.startOffsetDays)
            endDateKey = AccessRepository.dateKeyForOffset(opt.startOffsetDays + opt.durationDays - 1)
            labelText = opt.defaultLabel
        }
    }

    AccessStickySheetShell(
        eyebrow = "$totalDays STRICT DAY${if (totalDays == 1) "" else "S"} • +${totalVaultReward}M VAULT REWARD",
        title = "Schedule Strict Lock-In",
        subtitle = "15m/day shared unscheduled cap • Vault locked • +20m permanent Vault per day.",
        footer = {
            AccessPrimaryPillButton(
                text = if (datesValid) {
                    "Lock In $totalDays Day${if (totalDays == 1) "" else "s"} (+${totalVaultReward}m)"
                } else {
                    "End date must be after start"
                },
                icon = Icons.Rounded.Lock,
                enabled = datesValid,
                playHaptic = false,
                onClick = {
                    onConfirm(
                        labelText.ifBlank { selectedOption.defaultLabel },
                        startDateKey,
                        endDateKey,
                        selectedOption.preset,
                        writeToCalendar
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "confirm_strict_period_button"
            )
        }
    ) {
        // Preset duration selector (48dp chips)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "LOCK-IN SPAN",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LockInQuickOption.entries.forEach { opt ->
                    AccessSelectChip(
                        label = opt.title,
                        selected = selectedOption == opt,
                        onClick = { applyQuickOption(opt) },
                        testTag = "strict_preset_${opt.name.lowercase()}"
                    )
                }
            }
        }

        // Start & End Date Pickers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val startInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = {
                    AccessHapticEngine.tapLight()
                    selectedOption = LockInQuickOption.CUSTOM
                    activeDateField = ActiveDatePickerField.START
                },
                interactionSource = startInteraction,
                shape = RoundedCornerShape(20.dp),
                color = colors.softSurface,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp)
                    .tactilePressScale(startInteraction)
                    .testTag("strict_start_date_button")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "START DATE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = formatShortDateKey(startDateKey),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                }
            }

            val endInteraction = remember { MutableInteractionSource() }
            Surface(
                onClick = {
                    AccessHapticEngine.tapLight()
                    selectedOption = LockInQuickOption.CUSTOM
                    activeDateField = ActiveDatePickerField.END
                },
                interactionSource = endInteraction,
                shape = RoundedCornerShape(20.dp),
                color = colors.softSurface,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp)
                    .tactilePressScale(endInteraction)
                    .testTag("strict_end_date_button")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "END DATE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = formatShortDateKey(endDateKey),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                }
            }
        }

        // Optional Label
        OutlinedTextField(
            value = labelText,
            onValueChange = { labelText = it.take(40) },
            label = { Text("Lock-In Label (e.g. Exam Week, Sprint)") },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.terracotta,
                unfocusedBorderColor = colors.stone.copy(alpha = 0.45f),
                focusedTextColor = colors.espresso,
                unfocusedTextColor = colors.espresso,
                focusedLabelColor = colors.terracotta,
                unfocusedLabelColor = colors.taupe,
                cursorColor = colors.terracotta
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("strict_label_input")
        )

        // Compact Reward Callout
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.softSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WorkspacePremium,
                    contentDescription = null,
                    tint = colors.terracotta,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Earn +${totalVaultReward}m permanent Vault across all 7 guarded apps.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.espresso
                )
            }
        }

        // Calendar Integration Toggle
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
                        contentDescription = "Calendar integration",
                        tint = colors.terracotta,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Sync to Calendar (#AccessStrict)",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.espresso
                        )
                        Text(
                            text = if (calendarPermissionGranted) {
                                "Adds all-day Lock-In block"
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
                    testTag = "toggle_strict_calendar"
                )
            }
        }
    }

    // Native Material 3 DatePickerDialog (today onward; end >= start)
    val field = activeDateField
    if (field != null) {
        val currentKey = if (field == ActiveDatePickerField.START) startDateKey else endDateKey
        val minAllowedKey = if (field == ActiveDatePickerField.START) todayKey else maxOf(todayKey, startDateKey)
        val minUtcMillis = remember(minAllowedKey) { dateKeyToUtcMillis(minAllowedKey) }
        val initialUtcMillis = remember(currentKey, minUtcMillis) {
            maxOf(dateKeyToUtcMillis(currentKey), minUtcMillis)
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialUtcMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    return utcTimeMillis >= minUtcMillis
                }
            }
        )

        DatePickerDialog(
            onDismissRequest = { activeDateField = null },
            colors = DatePickerDefaults.colors(containerColor = colors.card),
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedMillis = datePickerState.selectedDateMillis
                        if (pickedMillis != null) {
                            val pickedKey = maxOf(utcMillisToDateKey(pickedMillis), minAllowedKey)
                            if (field == ActiveDatePickerField.START) {
                                startDateKey = pickedKey
                                if (endDateKey < pickedKey) endDateKey = pickedKey
                            } else {
                                endDateKey = pickedKey
                            }
                            AccessHapticEngine.tabSelect()
                        }
                        activeDateField = null
                    }
                ) {
                    Text("Set Date", color = colors.terracotta)
                }
            },
            dismissButton = {
                TextButton(onClick = { activeDateField = null }) {
                    Text("Cancel", color = colors.espresso)
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                colors = DatePickerDefaults.colors(
                    containerColor = colors.card,
                    titleContentColor = colors.taupe,
                    headlineContentColor = colors.espresso,
                    weekdayContentColor = colors.taupe,
                    dayContentColor = colors.espresso,
                    selectedDayContainerColor = colors.terracotta,
                    selectedDayContentColor = colors.onTerracotta,
                    todayDateBorderColor = colors.terracotta,
                    todayContentColor = colors.terracotta
                )
            )
        }
    }
}

private fun dateKeyToUtcMillis(dateKey: String): Long {
    return try {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        fmt.parse(dateKey)?.time ?: System.currentTimeMillis()
    } catch (_: Exception) {
        System.currentTimeMillis()
    }
}

private fun utcMillisToDateKey(millis: Long): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return fmt.format(Date(millis))
}

fun formatShortDateKey(dateKey: String): String {
    return try {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateKey)
        if (parsed != null) SimpleDateFormat("MMM d, yyyy", Locale.US).format(parsed) else dateKey
    } catch (_: Exception) {
        dateKey
    }
}
