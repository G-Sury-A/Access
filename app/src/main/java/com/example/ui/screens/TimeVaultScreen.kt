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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.service.AccessHapticEngine
import com.example.service.CalendarScheduleBridge
import com.example.ui.components.AccessIconCircleButton
import com.example.ui.components.AccessSecondaryPillButton
import com.example.ui.components.AccessSegmentedControl
import com.example.ui.components.AccessTopBar
import com.example.ui.components.AnimatedCounterText
import com.example.ui.components.PlatformBrandIcon
import com.example.ui.components.PulsingStatusBeacon
import com.example.ui.components.SegmentedGaugeBar
import com.example.ui.components.SettingsGearButton
import com.example.ui.components.VaultChamberCylinderHero
import com.example.ui.components.starkEntrance
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

private enum class VaultSectionTab(val label: String) {
    WINDOWS("Windows"),
    LOCK_IN("Lock-In"),
    LEDGER("Ledger")
}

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
    var activeTab by rememberSaveable { mutableStateOf(VaultSectionTab.WINDOWS) }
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
            // Unified Header
            item {
                AccessTopBar(
                    title = "Time Vault",
                    subtitle = if (state.isStrictDayToday) {
                        "LOCKED TODAY • +20M REWARD ACTIVE"
                    } else {
                        "7-DAY SAVED • PERMANENT REWARDS"
                    },
                    subtitleAccent = state.isStrictDayToday,
                    trailing = {
                        if (state.calendarPermissionGranted) {
                            AccessIconCircleButton(
                                icon = Icons.Rounded.Sync,
                                contentDescription = "Sync Calendar now",
                                tint = colors.terracotta,
                                onClick = onSyncCalendar,
                                testTag = "calendar_sync_button"
                            )
                        }
                        SettingsGearButton(
                            onClick = onOpenSettings,
                            hasSetupAlert = !state.accessibilityEnabled
                        )
                    }
                )
            }

            // Horizontal Dual-Chamber Vault Cylinder Hero + Clean Action Row + 3-Segment Switcher
            item {
                val nextLot = state.nextExpiringLot
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                        .starkEntrance(0),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    VaultChamberCylinderHero(
                        totalMinutes = state.userState.vaultBalanceMinutes,
                        saved7dMinutes = state.expiringSavedVaultMinutes,
                        permanentMinutes = state.permanentRewardVaultMinutes,
                        isLockedToday = state.isStrictDayToday,
                        modifier = Modifier.testTag("vault_balance_hero")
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
                                text = "${nextLot.remainingMinutes}m expires in ${formatExpiryCountdown(state.nextExpiryHoursLeft)}",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Standardized 48dp Action Dock (fontScale-clamped so 3 pills never wrap/clip)
                    val dockDensity = LocalDensity.current
                    val clampedDockDensity = remember(dockDensity.density, dockDensity.fontScale) {
                        Density(dockDensity.density, dockDensity.fontScale.coerceAtMost(1.06f))
                    }
                    CompositionLocalProvider(LocalDensity provides clampedDockDensity) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AccessSecondaryPillButton(
                                text = when {
                                    state.isStrictDayToday -> "Locked"
                                    canUseVault -> "Use Vault"
                                    else -> "Empty"
                                },
                                icon = if (state.isStrictDayToday) Icons.Rounded.Lock else Icons.Rounded.PlayArrow,
                                enabled = canUseVault,
                                containerColor = if (canUseVault) colors.terracotta else colors.softSurface,
                                contentColor = if (canUseVault) colors.onTerracotta else colors.taupe,
                                onClick = {
                                    schedulerStartsInVaultMode = true
                                    sheetInlineError = null
                                    showSchedulerSheet = true
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "use_vault_time_button"
                            )

                            AccessSecondaryPillButton(
                                text = "Routine",
                                icon = Icons.Rounded.CalendarMonth,
                                containerColor = colors.card,
                                contentColor = colors.espresso,
                                onClick = {
                                    schedulerStartsInVaultMode = false
                                    sheetInlineError = null
                                    showSchedulerSheet = true
                                },
                                modifier = Modifier.weight(1f),
                                testTag = "add_routine_button"
                            )

                            AccessSecondaryPillButton(
                                text = "Lock-In",
                                icon = Icons.Rounded.Lock,
                                containerColor = colors.matteBlack,
                                contentColor = colors.onMatteBlack,
                                onClick = { showStrictSheet = true },
                                modifier = Modifier.weight(1f),
                                testTag = "open_strict_period_button"
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // 3-Segment Sliding Switcher cuts vertical clutter dramatically
                    val tabs = VaultSectionTab.entries
                    AccessSegmentedControl(
                        items = tabs.map { tab ->
                            when (tab) {
                                VaultSectionTab.WINDOWS -> if (state.schedules.isNotEmpty()) "Windows (${state.schedules.size})" else "Windows"
                                VaultSectionTab.LOCK_IN -> if (state.strictPeriods.isNotEmpty()) "Lock-In (${state.strictPeriods.size})" else "Lock-In"
                                VaultSectionTab.LEDGER -> "Ledger"
                            }
                        },
                        selectedIndex = tabs.indexOf(activeTab).coerceAtLeast(0),
                        onSelect = { idx -> activeTab = tabs[idx] },
                        testTagForIndex = { idx -> "vault_tab_${tabs[idx].name.lowercase()}" }
                    )
                }
            }

            when (activeTab) {
                VaultSectionTab.WINDOWS -> {
                    // Compact Today's Allowance summary card
                    item(key = "vault_allowance_card") {
                        BentoCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .starkEntrance(1),
                            showDotMatrix = state.isStrictDayToday,
                            showCornerBrackets = true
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
                                            text = if (state.isStrictDayToday) "STRICT POOL" else "TODAY'S ALLOWANCE",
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
                                            else -> "No schedule today"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.espresso
                                    )
                                    Text(
                                        text = when {
                                            state.isStrictDayToday -> "Regular windows paused • +20m reward"
                                            pendingBankable > 0 -> "${pendingBankable}m unused • banks at 12 AM"
                                            else -> "Unused windows auto-bank at 12 AM"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.taupe,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (state.isStrictDayToday) colors.terracotta.copy(alpha = 0.14f)
                                            else colors.softSurface
                                        )
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                        .testTag("today_allowance_status_badge")
                                ) {
                                    Text(
                                        text = when {
                                            state.isStrictDayToday -> "STRICT"
                                            state.todayScheduledAllowanceMinutes > 0 -> "AUTO @ 12 AM"
                                            else -> "SHIELDED"
                                        },
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = if (state.isStrictDayToday) colors.terracotta else colors.taupe
                                    )
                                }
                            }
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
                                            text = "Tap Routine to add a Calendar window, or Use Vault to unlock saved minutes.",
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
                                    AccessHapticEngine.tapLight()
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
                }

                VaultSectionTab.LOCK_IN -> {
                    if (state.isStrictDayToday) {
                        val activePeriod = state.activeStrictPeriodToday
                        val usedRatio = (state.todayRecord.strictDayUsedSeconds.toFloat() /
                            AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS.toFloat()).coerceIn(0f, 1f)
                        item {
                            BentoCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .starkEntrance(1)
                                    .testTag("vault_active_strict_day_card"),
                                showDotMatrix = true,
                                showCornerBrackets = true,
                                activeSheen = true
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        PulsingStatusBeacon(color = colors.terracotta, size = 6.dp)
                                        Text(
                                            text = "ACTIVE TODAY",
                                            style = AccessMonoStyles.TelemetrySmall,
                                            color = colors.terracotta
                                        )
                                    }
                                    Text(
                                        text = "+20M PERMANENT",
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = colors.sageInk
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = activePeriod?.label ?: "Strict Lock-In Day",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.espresso
                                )
                                Text(
                                    text = "${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} left in 15m shared pool • Vault locked",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                SegmentedGaugeBar(
                                    progress = usedRatio,
                                    activeColor = colors.terracotta,
                                    trackColor = colors.softSurface,
                                    segments = 24,
                                    height = 7.dp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    if (state.strictPeriods.isEmpty()) {
                        item(key = "vault_empty_strict") {
                            BentoCard(modifier = Modifier.fillMaxWidth().starkEntrance(0)) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                                text = "No Lock-In Days scheduled",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = colors.espresso
                                            )
                                            Text(
                                                text = "15m/day shared pool, Vault locked, +20m permanent reward per day.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.taupe
                                            )
                                        }
                                    }
                                    AccessSecondaryPillButton(
                                        text = "Schedule Lock-In",
                                        icon = Icons.Rounded.Lock,
                                        active = true,
                                        onClick = { showStrictSheet = true }
                                    )
                                }
                            }
                        }
                    } else {
                        items(state.strictPeriods, key = { it.id }) { period ->
                            StrictPeriodCard(
                                period = period,
                                isActiveToday = state.activeStrictPeriodToday?.id == period.id,
                                onOpenInCalendar = {
                                    AccessHapticEngine.tapLight()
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
                }

                VaultSectionTab.LEDGER -> {
                    if (state.vaultEntries.isEmpty()) {
                        item {
                            BentoCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Your ledger is empty. Unused scheduled minutes auto-bank after 12:00 AM for 7 days, while rewards stay permanent.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }
                        }
                    } else {
                        items(state.vaultEntries.take(20), key = { it.id }) { entry ->
                            VaultLedgerRow(entry = entry, timeFmt = timeFmt)
                        }
                    }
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
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = period.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isActiveToday) colors.terracotta else colors.softSurface)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (isActiveToday) "ACTIVE" else "${days}D • +${rewardMins}M",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = if (isActiveToday) colors.onTerracotta else colors.terracotta
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (period.startDateKey == period.endDateKey) {
                        "${formatShortDateKey(period.startDateKey)} • +${rewardMins}m Vault"
                    } else {
                        "${formatShortDateKey(period.startDateKey)} – ${formatShortDateKey(period.endDateKey)}"
                    },
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("delete_strict_period_${period.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove Strict Lock-In period",
                    tint = colors.stone,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        AccessSecondaryPillButton(
            text = if (period.calendarEventId > 0L) "View in Calendar" else "Add to Calendar",
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            containerColor = colors.softSurface,
            contentColor = colors.espresso,
            onClick = onOpenInCalendar,
            testTag = "open_strict_calendar_${period.id}"
        )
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

    val isImpulseVault = isVault && schedule.id.startsWith("imp_")
    val vaultRemainingSec = if (isVault) {
        ((schedule.durationMinutes * 60) - effectiveUsedSec).coerceAtLeast(0).toLong()
    } else {
        0L
    }
    val liveRemainingSec = when {
        isVault && isLiveNow -> vaultRemainingSec
        !isRecurring && isLiveNow -> {
            val endMs = schedule.startEpochMs + schedule.durationMinutes * 60_000L
            ((endMs - nowClockMs) / 1000L).coerceAtLeast(0L)
        }
        else -> 0L
    }
    val upcomingBadgeText = if (isUpcomingOneTime) {
        val minsUntil = ((schedule.startEpochMs - nowClockMs + 59_999L) / 60_000L).coerceAtLeast(1L)
        when {
            minsUntil < 60L -> "IN ${minsUntil}M"
            minsUntil < 24L * 60L -> "IN ${minsUntil / 60L}H"
            else -> "TOMORROW"
        }
    } else {
        null
    }

    val canEndVaultPassNow = isVault && isLiveNow && !isSettledToday && !isStrictDayToday

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("schedule_card_${schedule.id}"),
        showDotMatrix = isLiveNow
    ) {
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
                PlatformBrandIcon(
                    packageName = schedule.targetPackage,
                    contentDescription = "${schedule.targetName} logo",
                    size = 38.dp,
                    cornerRadius = 11.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = schedule.targetName,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.espresso,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                                    isStrictDayToday -> "STRICT PAUSE"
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
                        text = if (isVault) {
                            if (isLiveNow) {
                                "Priority open pass • ${formatWindowDuration(schedule.durationMinutes)} • Auto-deletes"
                            } else {
                                "$startStr • ${formatWindowDuration(schedule.durationMinutes)} • Auto-deletes"
                            }
                        } else {
                            "$startStr – $endStr • ${formatWindowDuration(schedule.durationMinutes)}"
                        },
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("delete_schedule_${schedule.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = if (isVault && !isSettledToday) "Cancel and refund Vault minutes" else "Delete schedule",
                    tint = colors.stone,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        SegmentedGaugeBar(
            progress = progress,
            activeColor = if (progress > 0.85f) colors.terracotta else colors.espresso,
            trackColor = colors.softSurface,
            segments = 22,
            height = 6.dp,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${formatSecondsShort(effectiveUsedSec)} used",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            Text(
                text = when {
                    isStrictDayToday -> "PAUSED"
                    !appliesToday && isRecurring -> "OFF TODAY"
                    isVault && isLiveNow -> "PRIORITY • ${formatSecondsShort(vaultRemainingSec.toInt())} left"
                    isSettledToday && schedule.bankedMinutes > 0 -> "+${schedule.bankedMinutes}m BANKED"
                    isSettledToday -> "SETTLED"
                    isVault -> "${bankableMins}m ready"
                    else -> "${bankableMins}m @ 12 AM"
                },
                style = AccessMonoStyles.TelemetrySmall,
                color = when {
                    isStrictDayToday || (!appliesToday && isRecurring) -> colors.taupe
                    isVault && isLiveNow -> colors.sageInk
                    isSettledToday && schedule.bankedMinutes > 0 -> colors.sageInk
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
                AccessSecondaryPillButton(
                    text = "Start Now",
                    icon = Icons.Rounded.PlayArrow,
                    active = true,
                    playHaptic = false,
                    onClick = onStartNow,
                    testTag = "start_vault_now_${schedule.id}"
                )
            }

            if (canEndVaultPassNow) {
                AccessSecondaryPillButton(
                    text = if (!isImpulseVault && bankableMins > 0) "End +${bankableMins}m" else "End Pass",
                    icon = Icons.Rounded.Stop,
                    active = true,
                    playHaptic = false,
                    onClick = onEndAndBank,
                    testTag = "end_early_button_${schedule.id}"
                )
            }

            AccessSecondaryPillButton(
                text = if (schedule.calendarEventId > 0L) "Calendar" else "Add to Cal",
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                containerColor = colors.softSurface,
                contentColor = colors.espresso,
                onClick = onOpenInCalendar,
                testTag = "open_calendar_event_${schedule.id}"
            )

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = if (schedule.calendarEventId > 0L) "SYNCED" else "LOCAL ONLY",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.stone
            )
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
        VaultEntryType.EXPIRED_SAVINGS.name -> "EXPIRED"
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
                        .size(36.dp)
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
                        tint = if (isWithdraw) colors.terracotta else colors.sageInk,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Column {
                    Text(
                        text = entry.note,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.espresso,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(timeFmt.format(Date(entry.eventEpochMs)))
                            if (tagText != null) append(" • $tagText")
                        },
                        style = AccessMonoStyles.TelemetrySmall,
                        color = when (entry.entryType) {
                            VaultEntryType.DEPOSIT_REWARD.name,
                            VaultEntryType.DEPOSIT_STRICT_DAY.name -> colors.sageInk
                            VaultEntryType.WITHDRAW_IMPULSE_2X.name,
                            VaultEntryType.EXPIRED_SAVINGS.name -> colors.terracotta
                            else -> colors.taupe
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            val deltaText = when {
                entry.deltaMinutes > 0 -> "+${entry.deltaMinutes}m"
                entry.deltaMinutes < 0 -> "${entry.deltaMinutes}m"
                else -> "FREEZE"
            }
            Text(
                text = deltaText,
                style = AccessMonoStyles.TelemetryMedium,
                color = when {
                    isDeposit -> colors.sageInk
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
