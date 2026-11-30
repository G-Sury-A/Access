package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.unit.sp
import com.example.data.local.ScheduleSource
import com.example.data.local.ScheduleStatus
import com.example.data.local.ScrollScheduleEntity
import com.example.data.local.StrictPeriodEntity
import com.example.data.local.StrictPeriodPreset
import com.example.data.local.TimeVaultEntryEntity
import com.example.data.local.VaultEntryType
import com.example.domain.AccessRepository
import com.example.domain.ScheduleCreationResult
import com.example.service.CalendarScheduleBridge
import com.example.ui.components.SettingsGearButton
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeVaultScreen(
    state: AccessUiState,
    onCalendarPermissionResult: (Boolean) -> Unit,
    onSyncCalendar: () -> Unit,
    onCreateCalendarSchedule: (
        targetPackage: String,
        targetName: String,
        category: String,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        daysOfWeekMask: Int,
        spendFromVault: Boolean,
        writeToCalendarApp: Boolean,
        startNow: Boolean,
        onResult: (ScheduleCreationResult) -> Unit
    ) -> Unit,
    onStartVaultWindowNow: (String) -> Unit,
    onEndWindowEarly: (String) -> Unit,
    onDeleteSchedule: (String) -> Unit,
    onBankTodaysUnused: () -> Unit,
    onCreateStrictPeriod: (
        label: String,
        startDateKey: String,
        endDateKey: String,
        preset: StrictPeriodPreset,
        writeToCalendarApp: Boolean,
        onResult: (Result<StrictPeriodEntity>) -> Unit
    ) -> Unit,
    onDeleteStrictPeriod: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val context = LocalContext.current
    var showSchedulerSheet by remember { mutableStateOf(false) }
    var schedulerStartsInVaultMode by remember { mutableStateOf(false) }
    var sheetInlineError by remember { mutableStateOf<String?>(null) }
    var showStrictSheet by remember { mutableStateOf(false) }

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

    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.US) }
    val activeNow = state.activeWindowNow
    val pendingBankable = state.todayPendingScheduleBankableMinutes
    val canBankToday = state.hasUnsettledStartedScheduleToday && pendingBankable > 0 && !state.isStrictDayToday
    val canUseVault = state.userState.vaultBalanceMinutes > 0 && !state.isStrictDayToday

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
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 124.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Header (Sync button if linked + Settings Gear)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Time Vault",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.espresso
                        )
                        Text(
                            text = "7-DAY SAVED FIFO • PERMANENT REWARDS",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.calendarPermissionGranted) {
                            Surface(
                                onClick = onSyncCalendar,
                                shape = CircleShape,
                                color = colors.card,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("calendar_sync_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Sync,
                                        contentDescription = "Sync Calendar now",
                                        tint = colors.terracotta,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        SettingsGearButton(
                            onClick = onOpenSettings,
                            hasSetupAlert = !state.accessibilityEnabled
                        )
                    }
                }
            }

            // Zero-chrome Time Vault Hero floating on matte canvas
            item {
                val nextLot = state.nextExpiringLot
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "BANKED MINUTES AVAILABLE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${state.userState.vaultBalanceMinutes}m",
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 62.sp),
                        color = colors.espresso,
                        modifier = Modifier.testTag("vault_balance_hero")
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "SAVED (7D): ${state.expiringSavedVaultMinutes}m  •  REWARDS (PERM): ${state.permanentRewardVaultMinutes}m",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe,
                        modifier = Modifier.testTag("vault_fifo_breakdown")
                    )

                    if (nextLot != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.terracotta.copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.HourglassBottom,
                                contentDescription = "Next expiry",
                                tint = colors.terracotta,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "${nextLot.remainingMinutes}m saved expires in ${formatExpiryCountdown(state.nextExpiryHoursLeft)} (oldest spent first)",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusDotLabel(
                            label = when {
                                state.isStrictDayToday -> "Vault Locked (Strict Day)"
                                activeNow != null -> "Window Open Now"
                                else -> "Reels & Shorts Shielded"
                            },
                            dotColor = if (state.isStrictDayToday || activeNow != null) colors.terracotta else colors.sage
                        )
                        Text("•", color = colors.stone)
                        Text(
                            text = "${formatSecondsShort(state.scrolledTodaySeconds)} today",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Clean 3-pill tactile action row: Use Vault • + Routine • + Lock-In
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                schedulerStartsInVaultMode = true
                                sheetInlineError = null
                                showSchedulerSheet = true
                            },
                            enabled = canUseVault,
                            shape = RoundedCornerShape(999.dp),
                            color = if (canUseVault) colors.terracotta else colors.softSurface,
                            modifier = Modifier.testTag("use_vault_time_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = if (state.isStrictDayToday) Icons.Rounded.Lock else Icons.Rounded.PlayArrow,
                                    contentDescription = "Use Vault time",
                                    tint = if (canUseVault) colors.onTerracotta else colors.taupe,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = when {
                                        state.isStrictDayToday -> "Locked"
                                        canUseVault -> "Use Vault"
                                        else -> "Empty"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (canUseVault) colors.onTerracotta else colors.taupe
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                schedulerStartsInVaultMode = false
                                sheetInlineError = null
                                showSchedulerSheet = true
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = colors.card,
                            modifier = Modifier.testTag("add_routine_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarMonth,
                                    contentDescription = "Add routine schedule",
                                    tint = colors.espresso,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "+ Routine",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.espresso
                                )
                            }
                        }

                        Surface(
                            onClick = { showStrictSheet = true },
                            shape = RoundedCornerShape(999.dp),
                            color = colors.matteBlack,
                            modifier = Modifier.testTag("open_strict_period_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = "Schedule Strict Lock-In",
                                    tint = colors.onMatteBlack,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "+ Lock-In",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onMatteBlack
                                )
                            }
                        }
                    }
                }
            }

            // Active Strict Lock-In Hero Card (if today falls inside a Strict Period)
            if (state.isStrictDayToday) {
                val activePeriod = state.activeStrictPeriodToday
                val usedRatio = (state.todayRecord.strictDayUsedSeconds.toFloat() /
                    AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS.toFloat()).coerceIn(0f, 1f)
                item {
                    BentoCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_active_strict_day_card"),
                        showDotMatrix = true
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "STRICT LOCK-IN ACTIVE TODAY",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                            Text(
                                text = "+20M PERMANENT",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.sage
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = activePeriod?.label ?: "Strict Lock-In Day",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "15m shared unscheduled pool across all 7 distracting apps • Vault spending locked",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.taupe
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { usedRatio },
                            color = colors.terracotta,
                            trackColor = colors.softSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${formatSecondsShort(state.todayRecord.strictDayUsedSeconds)} used",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.taupe
                            )
                            Text(
                                text = "${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} left",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                        }
                    }
                }
            }

            // Scheduled Strict Lock-In Days / Weeks / Months section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "STRICT LOCK-IN CALENDAR",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Text(
                        text = "${state.strictPeriods.size} SCHEDULED",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
            }

            if (state.strictPeriods.isEmpty()) {
                item {
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Strict Lock-In",
                                tint = colors.terracotta,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "No Strict Lock-In Days set",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
                                Text(
                                    text = "Tap + Lock-In to block days, weeks, or months in Calendar — 15m/day shared limit, Vault locked, and +20m permanent Vault per day.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }
                        }
                    }
                }
            } else {
                items(state.strictPeriods, key = { it.id }) { period ->
                    StrictPeriodCard(
                        period = period,
                        isActiveToday = state.activeStrictPeriodToday?.id == period.id,
                        onOpenInCalendar = {
                            CalendarScheduleBridge.openStrictPeriodInCalendarApp(
                                context = context,
                                calendarEventId = period.calendarEventId,
                                label = period.label,
                                startDateKey = period.startDateKey,
                                endDateKey = period.endDateKey
                            )
                        },
                        onDelete = { onDeleteStrictPeriod(period.id) }
                    )
                }
            }

            // Scheduled Scroll Windows Section Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CALENDAR & VAULT WINDOWS",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Text(
                        text = "${state.schedules.size} TOTAL",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
            }

            if (state.schedules.isEmpty()) {
                item {
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LockClock,
                                contentDescription = "No windows scheduled",
                                tint = colors.taupe,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "No scroll schedules yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
                                Text(
                                    text = "Tap Use Vault to unlock banked minutes now, or + Routine for a recurring Calendar window.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }
                        }
                    }
                }
            } else {
                items(state.schedules, key = { it.id }) { sched ->
                    CalendarScheduleCard(
                        schedule = sched,
                        isLiveNow = activeNow?.id == sched.id,
                        isStrictDayToday = state.isStrictDayToday,
                        nowClockMs = state.nowClockMs,
                        onOpenInCalendar = {
                            CalendarScheduleBridge.openEventInCalendarApp(
                                context = context,
                                calendarEventId = sched.calendarEventId,
                                title = "Access Scroll • ${sched.targetName}",
                                startEpochMs = sched.startEpochMs,
                                durationMinutes = sched.durationMinutes,
                                daysOfWeekMask = sched.daysOfWeekMask
                            )
                        },
                        onStartNow = { onStartVaultWindowNow(sched.id) },
                        onEndAndBank = { onEndWindowEarly(sched.id) },
                        onDelete = { onDeleteSchedule(sched.id) }
                    )
                }
            }

            // Unified Schedule-Driven Daily Allowance Card (single source of truth — never double-counted)
            item {
                BentoCard(
                    modifier = Modifier.fillMaxWidth(),
                    showDotMatrix = state.todayBankedFromSchedulesMinutes > 0 && !canBankToday
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Savings,
                                    contentDescription = "Today's scheduled allowance",
                                    tint = colors.terracotta,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (state.isStrictDayToday) {
                                        "STRICT LOCK-IN ALLOWANCE"
                                    } else {
                                        "TODAY'S SCHEDULED ALLOWANCE"
                                    },
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.taupe
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = when {
                                    state.isStrictDayToday -> "15m shared Strict Lock-In pool"
                                    state.todayScheduledAllowanceMinutes > 0 ->
                                        "${formatWindowDuration(state.todayScheduledAllowanceMinutes)} scheduled today"
                                    else -> "0m scheduled today"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = when {
                                    state.isStrictDayToday ->
                                        "Regular schedules paused • +20m permanent Vault reward"
                                    canBankToday ->
                                        "Settle active schedule now to bank +${pendingBankable}m (7d life)"
                                    state.todayBankedFromSchedulesMinutes > 0 ->
                                        "+${state.todayBankedFromSchedulesMinutes}m unused banked today (7d life)"
                                    state.todayScheduledAllowanceMinutes > 0 ->
                                        "Unused scheduled time auto-banks once when each window ends"
                                    else ->
                                        "Add a Calendar routine above to set today's daily allowance"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Surface(
                            onClick = onBankTodaysUnused,
                            enabled = canBankToday,
                            shape = RoundedCornerShape(999.dp),
                            color = if (canBankToday) colors.terracotta else colors.softSurface,
                            modifier = Modifier.testTag("bank_today_button")
                        ) {
                            Text(
                                text = when {
                                    state.isStrictDayToday -> "Strict"
                                    canBankToday -> "Settle +${pendingBankable}m"
                                    state.todayBankedFromSchedulesMinutes > 0 -> "+${state.todayBankedFromSchedulesMinutes}m"
                                    state.todayScheduledAllowanceMinutes > 0 -> "Auto"
                                    else -> "0m"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (canBankToday) colors.onTerracotta else colors.taupe,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            // Time Vault Ledger Section
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "VAULT LEDGER",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
            }

            if (state.vaultEntries.isEmpty()) {
                item {
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Your vault ledger is clear. Unused scheduled minutes bank here for 7 days (spent oldest-first), while rewards & Strict Day bonuses stay permanent.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.taupe
                        )
                    }
                }
            } else {
                items(state.vaultEntries.take(14), key = { it.id }) { entry ->
                    VaultLedgerRow(entry = entry, timeFmt = timeFmt)
                }
            }
        }
    }

    if (showSchedulerSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                sheetInlineError = null
                showSchedulerSheet = false
            },
            sheetState = sheetState,
            containerColor = colors.card,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        ) {
            CalendarScheduleSheetContent(
                rules = state.appRules,
                vaultBalance = state.userState.vaultBalanceMinutes,
                calendarPermissionGranted = state.calendarPermissionGranted,
                isStrictDayToday = state.isStrictDayToday,
                initialSpendFromVault = schedulerStartsInVaultMode,
                inlineError = sheetInlineError,
                onClearError = { sheetInlineError = null },
                onRequestCalendarPermission = requestCalendarPerms,
                onConfirm = { pkg, name, cat, startMin, endMin, mask, spendVault, writeCal, startNow ->
                    onCreateCalendarSchedule(
                        pkg,
                        name,
                        cat,
                        startMin,
                        endMin,
                        mask,
                        spendVault,
                        writeCal,
                        startNow
                    ) { result ->
                        when (result) {
                            is ScheduleCreationResult.Success -> {
                                sheetInlineError = null
                                showSchedulerSheet = false
                            }
                            is ScheduleCreationResult.Error -> {
                                sheetInlineError = result.message
                            }
                        }
                    }
                }
            )
        }
    }

    if (showStrictSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showStrictSheet = false },
            sheetState = sheetState,
            containerColor = colors.card,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        ) {
            StrictPeriodSheetContent(
                calendarPermissionGranted = state.calendarPermissionGranted,
                onRequestCalendarPermission = requestCalendarPerms,
                onConfirm = { label, startKey, endKey, preset, writeCal ->
                    onCreateStrictPeriod(label, startKey, endKey, preset, writeCal) { res ->
                        if (res.isSuccess) showStrictSheet = false
                    }
                }
            )
        }
    }
}

@Composable
private fun StrictPeriodCard(
    period: StrictPeriodEntity,
    isActiveToday: Boolean,
    onOpenInCalendar: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = AccessTokens.colors
    val days = AccessRepository.daysBetweenInclusive(period.startDateKey, period.endDateKey)
    val rewardMins = days * AccessRepository.STRICT_DAY_VAULT_REWARD_MINS

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("strict_period_card_${period.id}"),
        showDotMatrix = isActiveToday
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = period.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (isActiveToday) colors.terracotta else colors.softSurface
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (isActiveToday) "ACTIVE TODAY" else "${days}D • +${rewardMins}M",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = if (isActiveToday) colors.onTerracotta else colors.terracotta
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (period.startDateKey == period.endDateKey) {
                        "${formatShortDateKey(period.startDateKey)} • 15m/day shared • +${rewardMins}m Vault"
                    } else {
                        "${formatShortDateKey(period.startDateKey)} – ${formatShortDateKey(period.endDateKey)} • +${rewardMins}m Vault"
                    },
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("delete_strict_period_${period.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove Strict Lock-In period",
                    tint = colors.stone,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            onClick = onOpenInCalendar,
            shape = RoundedCornerShape(999.dp),
            color = colors.softSurface,
            modifier = Modifier.testTag("open_strict_calendar_${period.id}")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "Open Strict Lock-In in Calendar",
                    tint = colors.espresso,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (period.calendarEventId > 0L) "View in Calendar" else "Add to Calendar",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.espresso
                )
            }
        }
    }
}

@Composable
private fun CalendarScheduleCard(
    schedule: ScrollScheduleEntity,
    isLiveNow: Boolean,
    isStrictDayToday: Boolean,
    nowClockMs: Long,
    onOpenInCalendar: () -> Unit,
    onStartNow: () -> Unit,
    onEndAndBank: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = AccessTokens.colors
    val todayKey = AccessRepository.dateKeyForOffset(0)
    val isRecurring = schedule.daysOfWeekMask != 0
    val isVault = schedule.source == ScheduleSource.TIME_VAULT.name
    val isSettledToday = if (isRecurring) {
        schedule.lastSettledDateKey == todayKey
    } else {
        schedule.status == ScheduleStatus.COMPLETED.name || schedule.status == ScheduleStatus.ENDED_EARLY.name
    }
    val isUpcomingOneTime = !isRecurring && !isLiveNow && !isSettledToday && schedule.startEpochMs > nowClockMs

    val appliesToday = AccessRepository.isScheduleApplicableToDate(schedule, todayKey)
    val effectiveUsedSec = if (isRecurring && schedule.lastActiveDateKey != todayKey) {
        0
    } else {
        schedule.usedShortFormSeconds
    }
    val effectiveBudgetMins = if (isVault) {
        schedule.durationMinutes
    } else {
        AccessRepository.effectiveBankableMinutesForScheduleOnDate(schedule, todayKey)
    }
    val usedMinsCeil = ceil(effectiveUsedSec / 60.0).toInt().coerceIn(0, schedule.durationMinutes)
    val bankableMins = if (appliesToday && !isStrictDayToday) {
        (effectiveBudgetMins - usedMinsCeil).coerceAtLeast(0)
    } else {
        0
    }
    val progress = (effectiveUsedSec.toFloat() / (schedule.durationMinutes * 60f).coerceAtLeast(1f))
        .coerceIn(0f, 1f)

    val startStr = CalendarScheduleBridge.formatMinuteOfDay(schedule.startMinuteOfDay)
    val endStr = CalendarScheduleBridge.formatMinuteOfDay(schedule.endMinuteOfDay)
    val daysLabel = CalendarScheduleBridge.formatDaysSummary(schedule.daysOfWeekMask)

    val liveRemainingSec = if (!isRecurring && isLiveNow) {
        val endMs = schedule.startEpochMs + schedule.durationMinutes * 60_000L
        ((endMs - nowClockMs) / 1000L).coerceAtLeast(0L)
    } else {
        0L
    }
    val upcomingBadgeText = if (isUpcomingOneTime) {
        val minsUntil = ((schedule.startEpochMs - nowClockMs + 59_999L) / 60_000L).coerceAtLeast(1L)
        when {
            minsUntil < 60L -> "STARTS IN ${minsUntil}M"
            minsUntil < 24L * 60L -> "STARTS IN ${minsUntil / 60L}H"
            else -> "TOMORROW"
        }
    } else {
        null
    }

    val nowCal = Calendar.getInstance().apply { timeInMillis = nowClockMs }
    val nowMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
    val canEndAndBankNow = !isSettledToday && !isStrictDayToday && (
        isLiveNow || (isRecurring && CalendarScheduleBridge.isTodayIncludedInMask(schedule.daysOfWeekMask) && nowMin >= schedule.startMinuteOfDay)
    )

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("schedule_card_${schedule.id}"),
        showDotMatrix = isLiveNow
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = schedule.targetName,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                when {
                                    isLiveNow -> colors.matteBlack
                                    isVault -> colors.terracotta.copy(alpha = 0.14f)
                                    else -> colors.softSurface
                                }
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = when {
                                isLiveNow && !isRecurring -> "OPEN • ${formatCountdownClock(liveRemainingSec)}"
                                isLiveNow -> "OPEN NOW"
                                isStrictDayToday -> "PAUSED (STRICT)"
                                upcomingBadgeText != null -> upcomingBadgeText
                                isVault -> "VAULT"
                                else -> daysLabel
                            },
                            style = AccessMonoStyles.TelemetrySmall,
                            color = when {
                                isLiveNow -> colors.onMatteBlack
                                isVault -> colors.terracotta
                                else -> colors.taupe
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "$startStr – $endStr • ${formatWindowDuration(schedule.durationMinutes)}${if (isLiveNow && isRecurring) " • $daysLabel" else ""}",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(36.dp)
                    .testTag("delete_schedule_${schedule.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = if (isVault && !isSettledToday) "Cancel and refund Vault minutes" else "Delete schedule",
                    tint = colors.stone,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LinearProgressIndicator(
            progress = { progress },
            color = if (progress > 0.85f) colors.terracotta else colors.espresso,
            trackColor = colors.softSurface,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${formatSecondsShort(effectiveUsedSec)} Reels/Shorts used",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            Text(
                text = when {
                    isStrictDayToday -> "PAUSED (STRICT)"
                    !appliesToday && isRecurring -> "OFF TODAY"
                    isSettledToday && schedule.bankedMinutes > 0 -> "+${schedule.bankedMinutes}m BANKED"
                    isSettledToday -> "SETTLED"
                    else -> "${bankableMins}m bankable"
                },
                style = AccessMonoStyles.TelemetrySmall,
                color = when {
                    isStrictDayToday || (!appliesToday && isRecurring) -> colors.taupe
                    isSettledToday && schedule.bankedMinutes > 0 -> colors.sage
                    else -> colors.terracotta
                }
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isVault && isUpcomingOneTime && !isStrictDayToday) {
                Surface(
                    onClick = onStartNow,
                    shape = RoundedCornerShape(999.dp),
                    color = colors.matteBlack,
                    modifier = Modifier.testTag("start_vault_now_${schedule.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Start Vault window now",
                            tint = colors.onMatteBlack,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Start Now",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onMatteBlack
                        )
                    }
                }
            }

            if (canEndAndBankNow) {
                Surface(
                    onClick = onEndAndBank,
                    shape = RoundedCornerShape(999.dp),
                    color = colors.matteBlack,
                    modifier = Modifier.testTag("end_early_button_${schedule.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "End early and bank unused minutes",
                            tint = colors.onMatteBlack,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "End & Bank +${bankableMins}m",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onMatteBlack
                        )
                    }
                }
            }

            Surface(
                onClick = onOpenInCalendar,
                shape = RoundedCornerShape(999.dp),
                color = colors.softSurface,
                modifier = Modifier.testTag("open_calendar_event_${schedule.id}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Open in Calendar app",
                        tint = colors.espresso,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (schedule.calendarEventId > 0L) "View in Calendar" else "Calendar",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.espresso
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultLedgerRow(
    entry: TimeVaultEntryEntity,
    timeFmt: SimpleDateFormat
) {
    val colors = AccessTokens.colors
    val isDeposit = entry.deltaMinutes > 0
    val isWithdraw = entry.deltaMinutes < 0

    val tagText = when (entry.entryType) {
        VaultEntryType.DEPOSIT_REWARD.name -> "PERMANENT"
        VaultEntryType.DEPOSIT_STRICT_DAY.name -> "STRICT +20M"
        VaultEntryType.WITHDRAW_IMPULSE_2X.name -> "2× INTEREST"
        VaultEntryType.EXPIRED_SAVINGS.name -> "EXPIRED (7D)"
        VaultEntryType.DEPOSIT_DAILY_SAVINGS.name,
        VaultEntryType.DEPOSIT_EARLY_END.name -> "7D SAVED"
        else -> null
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isDeposit -> colors.sage.copy(alpha = 0.16f)
                                isWithdraw -> colors.terracotta.copy(alpha = 0.16f)
                                else -> colors.softSurface
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isWithdraw) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                        contentDescription = entry.note,
                        tint = if (isWithdraw) colors.terracotta else colors.sage,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Column {
                    Text(
                        text = entry.note,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.espresso
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = timeFmt.format(Date(entry.eventEpochMs)),
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                        if (tagText != null) {
                            Text(
                                text = "• $tagText",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = when (entry.entryType) {
                                    VaultEntryType.DEPOSIT_REWARD.name,
                                    VaultEntryType.DEPOSIT_STRICT_DAY.name -> colors.sage
                                    VaultEntryType.WITHDRAW_IMPULSE_2X.name,
                                    VaultEntryType.EXPIRED_SAVINGS.name -> colors.terracotta
                                    else -> colors.taupe
                                }
                            )
                        }
                    }
                }
            }

            val deltaText = when {
                entry.deltaMinutes > 0 -> "+${entry.deltaMinutes}m"
                entry.deltaMinutes < 0 -> "${entry.deltaMinutes}m"
                else -> "FREEZE"
            }
            Text(
                text = deltaText,
                style = AccessMonoStyles.TelemetryMedium,
                color = when {
                    isDeposit -> colors.sage
                    isWithdraw -> colors.terracotta
                    else -> colors.espresso
                }
            )
        }
    }
}

fun formatSecondsShort(seconds: Int): String {
    val mins = seconds / 60
    val remSec = seconds % 60
    return if (mins > 0) "${mins}m ${remSec.toString().padStart(2, '0')}s" else "${remSec}s"
}

fun formatExpiryCountdown(hoursLeft: Int): String {
    val safe = hoursLeft.coerceAtLeast(1)
    return if (safe >= 24) {
        val days = safe / 24
        val remH = safe % 24
        if (remH > 0) "${days}d ${remH}h" else "${days}d"
    } else {
        "${safe}h"
    }
}
