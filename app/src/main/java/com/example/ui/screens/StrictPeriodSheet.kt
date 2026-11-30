package com.example.ui.screens

import android.app.DatePickerDialog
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.StrictPeriodPreset
import com.example.domain.AccessRepository
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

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
    CUSTOM("Custom Dates", StrictPeriodPreset.CUSTOM, 0, 3, "Custom Lock-In")
}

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
    val context = LocalContext.current

    var selectedOption by remember { mutableStateOf(LockInQuickOption.THIS_WEEK) }
    var startDateKey by remember { mutableStateOf(AccessRepository.dateKeyForOffset(0)) }
    var endDateKey by remember { mutableStateOf(AccessRepository.dateKeyForOffset(6)) }
    var labelText by remember { mutableStateOf("Lock-In Week") }
    var writeToCalendar by remember { mutableStateOf(calendarPermissionGranted) }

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

    fun openDatePicker(currentKey: String, onPicked: (String) -> Unit) {
        val cal = Calendar.getInstance()
        try {
            val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(currentKey)
            if (parsed != null) cal.time = parsed
        } catch (_: Exception) {
        }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val pickedCal = Calendar.getInstance().apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, month)
                    set(Calendar.DAY_OF_MONTH, dayOfMonth)
                }
                val formatted = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(pickedCal.time)
                onPicked(formatted)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text(
                text = "Schedule Strict Lock-In",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.espresso
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Mark days, weeks, or months for deep lock-in. Distracting apps are blocked after 15m/day shared unscheduled use, Vault is locked, and you earn +20m permanent Vault every Strict Day.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.taupe
            )
        }

        // Preset duration selector (Day / Week / Month / Custom)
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
                    val active = selectedOption == opt
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) colors.matteBlack else colors.softSurface)
                            .clickable { applyQuickOption(opt) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("strict_preset_${opt.name.lowercase()}")
                    ) {
                        Text(
                            text = opt.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) colors.onMatteBlack else colors.espresso
                        )
                    }
                }
            }
        }

        // Start & End Date Pickers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = {
                    selectedOption = LockInQuickOption.CUSTOM
                    openDatePicker(startDateKey) { picked ->
                        startDateKey = picked
                        if (endDateKey < picked) endDateKey = picked
                    }
                },
                shape = RoundedCornerShape(20.dp),
                color = colors.softSurface,
                modifier = Modifier
                    .weight(1f)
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

            Surface(
                onClick = {
                    selectedOption = LockInQuickOption.CUSTOM
                    openDatePicker(endDateKey) { picked ->
                        endDateKey = picked
                    }
                },
                shape = RoundedCornerShape(20.dp),
                color = colors.softSurface,
                modifier = Modifier
                    .weight(1f)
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

        // Optional Name / Label
        OutlinedTextField(
            value = labelText,
            onValueChange = { labelText = it.take(40) },
            label = { Text("Lock-In Label (e.g. Exam Week, Sprint)") },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.terracotta,
                unfocusedBorderColor = colors.stone.copy(alpha = 0.5f),
                focusedTextColor = colors.espresso,
                unfocusedTextColor = colors.espresso,
                focusedLabelColor = colors.terracotta,
                unfocusedLabelColor = colors.taupe
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("strict_label_input")
        )

        // Reward & Rule Summary Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.softSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WorkspacePremium,
                        contentDescription = null,
                        tint = colors.terracotta,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "$totalDays STRICT DAY${if (totalDays == 1) "" else "S"} • +${totalVaultReward}m PERMANENT VAULT",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.terracotta
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = colors.espresso,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "15m/day shared unscheduled limit across all 7 distracting apps • Time Vault locked",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.espresso
                    )
                }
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
                                "Adds all-day Lock-In block visible in Calendar"
                            } else {
                                "Toggle to grant Calendar access"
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
                    modifier = Modifier.testTag("toggle_strict_calendar")
                )
            }
        }

        // Confirm CTA
        Surface(
            onClick = {
                onConfirm(
                    labelText.ifBlank { selectedOption.defaultLabel },
                    startDateKey,
                    endDateKey,
                    selectedOption.preset,
                    writeToCalendar
                )
            },
            enabled = datesValid,
            shape = RoundedCornerShape(999.dp),
            color = if (datesValid) colors.matteBlack else colors.stone,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("confirm_strict_period_button")
        ) {
            Box(
                modifier = Modifier.padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (datesValid) {
                        "Lock In $totalDays Day${if (totalDays == 1) "" else "s"} (+${totalVaultReward}m Reward)"
                    } else {
                        "End date must be on or after start date"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onMatteBlack
                )
            }
        }
    }
}

fun formatShortDateKey(dateKey: String): String {
    return try {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateKey)
        if (parsed != null) SimpleDateFormat("MMM d, yyyy", Locale.US).format(parsed) else dateKey
    } catch (_: Exception) {
        dateKey
    }
}
