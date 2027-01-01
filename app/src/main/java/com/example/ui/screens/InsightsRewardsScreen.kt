package com.example.ui.screens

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
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccessAchievement
import com.example.data.local.DailyWellbeingEntity
import com.example.data.local.MaterialBadgeTier
import com.example.domain.AccessRepository
import com.example.ui.components.AccessPrimaryPillButton
import com.example.ui.components.AccessSecondaryPillButton
import com.example.ui.components.AccessSegmentedControl
import com.example.ui.components.AccessStickySheetShell
import com.example.ui.components.AccessTopBar
import com.example.ui.components.AnimatedCounterText
import com.example.ui.components.EdgeToEdgeDotMatrixHeatmap
import com.example.ui.components.SegmentedGaugeBar
import com.example.ui.components.SettingsGearButton
import com.example.ui.components.starkEntrance
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState
import com.example.viewmodel.AchievementUiItem
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

private enum class InsightsSectionTab(val label: String) {
    CONSISTENCY("Consistency"),
    ACHIEVEMENTS("Achievements")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsRewardsScreen(
    state: AccessUiState,
    onClaimAchievement: (AccessAchievement) -> Unit,
    onRedeemStreakFreeze: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.US) }
    val totalBlockedAllTime = state.appRules.sumOf { it.blockedCount }
    val totalReclaimedMinutes = state.dailyRecords.sumOf { it.reclaimedMinutes } + state.userState.vaultBalanceMinutes

    val achievements = state.achievements
    val claimedCount = achievements.count { it.isClaimed }
    val unclaimedCount = state.unclaimedAchievementCount

    val ownedFreezes = state.userState.streakFreezes
    val maxFreezes = state.maxStreakFreezes
    val ptsCost = state.nextFreezePointCost
    val vaultCost = state.nextFreezeVaultCost
    val ptsProgress = (state.userState.focusPoints.toFloat() / ptsCost.toFloat()).coerceIn(0f, 1f)
    val vaultProgress = (state.userState.vaultBalanceMinutes.toFloat() / vaultCost.toFloat()).coerceIn(0f, 1f)
    val canForgeFreeze = ownedFreezes < maxFreezes &&
        state.userState.focusPoints >= ptsCost &&
        state.userState.vaultBalanceMinutes >= vaultCost

    var activeTab by rememberSaveable { mutableStateOf(InsightsSectionTab.CONSISTENCY) }
    var showFreezeForgeSheet by remember { mutableStateOf(false) }

    val todayKey = remember(state.nowClockMs) { AccessRepository.dateKeyForEpoch(state.nowClockMs) }
    var selectedHeatmapDateKey by rememberSaveable { mutableStateOf(todayKey) }
    var heatmapWindowOffset by rememberSaveable { mutableIntStateOf(0) }

    val recordsByKey = remember(state.dailyRecords) { state.dailyRecords.associateBy { it.dateKey } }
    val selectedDayRecord = recordsByKey[selectedHeatmapDateKey]
    val strictDateKeys = remember(state.strictPeriods) {
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        buildSet {
            state.strictPeriods.forEach { period ->
                val startMs = runCatching { keyFmt.parse(period.startDateKey)?.time }.getOrNull() ?: return@forEach
                val endMs = runCatching { keyFmt.parse(period.endDateKey)?.time }.getOrNull() ?: return@forEach
                val cal = Calendar.getInstance().apply { timeInMillis = startMs }
                var guard = 0
                while (cal.timeInMillis <= endMs && guard < 120) {
                    add(keyFmt.format(cal.time))
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                    guard++
                }
            }
        }
    }
    val isSelectedDayStrict = selectedHeatmapDateKey in strictDateKeys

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
            contentPadding = PaddingValues(top = 12.dp, bottom = 124.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Unified Header
            item {
                AccessTopBar(
                    title = "Stats",
                    subtitle = "$totalBlockedAllTime BLOCKED • ${numFmt.format(state.userState.focusPoints)} PTS",
                    modifier = Modifier.padding(horizontal = 20.dp),
                    trailing = {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.card
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocalFireDepartment,
                                    contentDescription = "Streak",
                                    tint = colors.terracotta,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "${state.userState.currentStreak}D",
                                    style = AccessMonoStyles.TelemetryMedium,
                                    color = colors.espresso
                                )
                            }
                        }
                        SettingsGearButton(
                            onClick = onOpenSettings,
                            hasSetupAlert = !state.accessibilityEnabled
                        )
                    }
                )
            }

            // Borderless Dot Matrix Heatmap with Spotlight + Diamond Pointer + Laser Hairline
            item(key = "stats_dot_matrix") {
                EdgeToEdgeDotMatrixHeatmap(
                    records = state.dailyRecords,
                    strictDateKeys = strictDateKeys,
                    selectedDateKey = selectedHeatmapDateKey,
                    onSelectDate = { key -> selectedHeatmapDateKey = key },
                    windowOffset = heatmapWindowOffset,
                    onWindowOffsetChange = { nextOffset ->
                        heatmapWindowOffset = nextOffset
                        val anchor = Calendar.getInstance().apply {
                            add(Calendar.DAY_OF_YEAR, -(nextOffset * 14))
                        }
                        selectedHeatmapDateKey = AccessRepository.dateKeyForEpoch(anchor.timeInMillis)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Selected-Day Telemetry Inspector Card (updates live with dot matrix selection)
            item(key = "selected_day_inspector") {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    SelectedDayInspectorCard(
                        dateKey = selectedHeatmapDateKey,
                        todayKey = todayKey,
                        record = selectedDayRecord,
                        isStrictDay = isSelectedDayStrict
                    )
                }
            }

            // 2-Segment Sliding Switcher: Consistency | Achievements
            item {
                val tabs = InsightsSectionTab.entries
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    AccessSegmentedControl(
                        items = tabs.map { tab ->
                            if (tab == InsightsSectionTab.ACHIEVEMENTS && unclaimedCount > 0) {
                                "Achievements ($unclaimedCount)"
                            } else {
                                tab.label
                            }
                        },
                        selectedIndex = tabs.indexOf(activeTab).coerceAtLeast(0),
                        onSelect = { idx -> activeTab = tabs[idx] },
                        testTagForIndex = { idx -> "insights_tab_${tabs[idx].name.lowercase()}" }
                    )
                }
            }

            when (activeTab) {
                InsightsSectionTab.CONSISTENCY -> {
                    // Restored Consistency Streak Card with Focus Points integrated right inside
                    item(key = "insights_consistency_card") {
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            BentoCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .starkEntrance(0),
                                showCornerBrackets = true
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column {
                                        Text(
                                            text = "CONSISTENCY STREAK",
                                            style = AccessMonoStyles.TelemetrySmall,
                                            color = colors.taupe
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        AnimatedCounterText(
                                            targetValue = state.userState.currentStreak,
                                            suffix = " days",
                                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 42.sp),
                                            color = colors.espresso
                                        )
                                        Text(
                                            text = "Best ${state.userState.longestStreak}d • ${formatCompactMins(totalReclaimedMinutes)} reclaimed",
                                            style = AccessMonoStyles.TelemetrySmall,
                                            color = colors.taupe
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(colors.softSurface)
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                imageVector = Icons.Rounded.AcUnit,
                                                contentDescription = "Streak freezes",
                                                tint = colors.lavenderInk,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = if (ownedFreezes > maxFreezes) "$ownedFreezes" else "$ownedFreezes/$maxFreezes",
                                                style = AccessMonoStyles.TelemetryMedium,
                                                color = colors.espresso
                                            )
                                            Text(
                                                text = if (ownedFreezes > maxFreezes) "MAX $maxFreezes" else "FREEZES",
                                                style = AccessMonoStyles.TelemetrySmall,
                                                color = colors.taupe
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Integrated Focus Points & Rewards strip inside the Consistency card
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(colors.softSurface)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "FOCUS POINTS",
                                            style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.5.sp),
                                            color = colors.taupe
                                        )
                                        Text(
                                            text = numFmt.format(state.userState.focusPoints),
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.terracotta
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(0.75.dp)
                                            .height(26.dp)
                                            .background(colors.stone.copy(alpha = 0.28f))
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { activeTab = InsightsSectionTab.ACHIEVEMENTS }
                                            .padding(start = 14.dp)
                                    ) {
                                        Text(
                                            text = "REWARDS",
                                            style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.5.sp),
                                            color = if (unclaimedCount > 0) colors.terracotta else colors.taupe
                                        )
                                        Text(
                                            text = "$claimedCount / ${achievements.size}",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.espresso
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                // Clean 7-day consistency rings ending on Today
                                val activeDots = state.userState.currentStreak.coerceIn(1, 7)
                                val trailingDays = remember(state.nowClockMs, activeDots) {
                                    (6 downTo 0).map { daysAgo ->
                                        val cal = Calendar.getInstance().apply {
                                            timeInMillis = state.nowClockMs
                                            add(Calendar.DAY_OF_YEAR, -daysAgo)
                                        }
                                        val letter = when (cal.get(Calendar.DAY_OF_WEEK)) {
                                            Calendar.MONDAY -> "M"
                                            Calendar.TUESDAY -> "T"
                                            Calendar.WEDNESDAY -> "W"
                                            Calendar.THURSDAY -> "T"
                                            Calendar.FRIDAY -> "F"
                                            Calendar.SATURDAY -> "S"
                                            else -> "S"
                                        }
                                        Triple(letter, daysAgo < activeDots, daysAgo == 0)
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    trailingDays.forEach { (letter, completed, isToday) ->
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (completed) colors.terracotta else colors.softSurface
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (completed) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = "Streak day complete",
                                                        tint = colors.onTerracotta,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .clip(CircleShape)
                                                            .background(colors.stone.copy(alpha = 0.6f))
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = if (isToday) "Today" else letter,
                                                style = AccessMonoStyles.TelemetrySmall,
                                                color = if (completed || isToday) colors.espresso else colors.stone
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(18.dp))

                                AccessPrimaryPillButton(
                                    text = if (ownedFreezes >= maxFreezes) {
                                        "Streak Freezes Full ($ownedFreezes stocked)"
                                    } else {
                                        "Open Streak Freeze Forge"
                                    },
                                    icon = Icons.Rounded.AcUnit,
                                    containerColor = if (canForgeFreeze) colors.matteBlack else colors.softSurface,
                                    contentColor = if (canForgeFreeze) colors.onMatteBlack else colors.espresso,
                                    onClick = { showFreezeForgeSheet = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "open_freeze_forge_button"
                                )
                            }
                        }
                    }

                    // 7-Day Focus Trend vs Prior 7 Days
                    item(key = "insights_weekly_trend") {
                        Box(modifier = Modifier.padding(horizontal = 20.dp).starkEntrance(1)) {
                            WeeklyTrendAnalyticsCard(
                                records = state.dailyRecords,
                                nowClockMs = state.nowClockMs
                            )
                        }
                    }

                    // Behavioral Rhythm Insights (app-wise interception breakdown moved to Shield page)
                    item(key = "insights_rhythm_summary") {
                        Box(modifier = Modifier.padding(horizontal = 20.dp).starkEntrance(2)) {
                            BehavioralRhythmInsightsCard(state = state)
                        }
                    }
                }

                InsightsSectionTab.ACHIEVEMENTS -> {
                    items(achievements, key = { it.achievement.id }) { item ->
                        Box(modifier = Modifier.padding(horizontal = 20.dp).starkEntrance(0)) {
                            AchievementCard(
                                item = item,
                                onClaim = { onClaimAchievement(item.achievement) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Focused Streak Freeze Forge Bottom Sheet
    if (showFreezeForgeSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showFreezeForgeSheet = false },
            sheetState = sheetState,
            containerColor = colors.card,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        ) {
            AccessStickySheetShell(
                eyebrow = "TIER ${(ownedFreezes + 1).coerceAtMost(maxFreezes)} OF $maxFreezes • HIGH STAKES",
                title = "Streak Freeze Forge",
                subtitle = if (ownedFreezes >= maxFreezes) {
                    "Maximum $maxFreezes freezes stocked. Your streak is protected."
                } else {
                    "Exchange Focus Points and Time Vault minutes to forge a streak shield."
                },
                footer = {
                    AccessPrimaryPillButton(
                        text = when {
                            ownedFreezes >= maxFreezes -> "Max $maxFreezes Freezes Stocked"
                            canForgeFreeze -> "Forge Freeze • ${numFmt.format(ptsCost)} pts + ${vaultCost}m"
                            else -> "Need ${numFmt.format(ptsCost)} pts & ${vaultCost}m Vault"
                        },
                        icon = Icons.Rounded.AcUnit,
                        enabled = canForgeFreeze,
                        containerColor = colors.matteBlack,
                        contentColor = colors.onMatteBlack,
                        playHaptic = false,
                        onClick = {
                            onRedeemStreakFreeze()
                            showFreezeForgeSheet = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "redeem_freeze_button"
                    )
                }
            ) {
                if (ownedFreezes < maxFreezes) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Focus Points", style = MaterialTheme.typography.titleMedium, color = colors.espresso)
                                Text(
                                    text = "${numFmt.format(state.userState.focusPoints)} / ${numFmt.format(ptsCost)}",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = if (state.userState.focusPoints >= ptsCost) colors.sageInk else colors.taupe
                                )
                            }
                            SegmentedGaugeBar(
                                progress = ptsProgress,
                                activeColor = if (state.userState.focusPoints >= ptsCost) colors.sage else colors.espresso,
                                trackColor = colors.softSurface,
                                segments = 20,
                                height = 7.dp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Time Vault Sacrifice", style = MaterialTheme.typography.titleMedium, color = colors.espresso)
                                Text(
                                    text = "${state.userState.vaultBalanceMinutes}m / ${vaultCost}m",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = if (state.userState.vaultBalanceMinutes >= vaultCost) colors.sageInk else colors.taupe
                                )
                            }
                            SegmentedGaugeBar(
                                progress = vaultProgress,
                                activeColor = if (state.userState.vaultBalanceMinutes >= vaultCost) colors.sage else colors.terracotta,
                                trackColor = colors.softSurface,
                                segments = 20,
                                height = 7.dp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Text(
                            text = "Escalation tiers: 2,500 pts + 45m → 4,500 pts + 60m → 7,500 pts + 90m",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedDayInspectorCard(
    dateKey: String,
    todayKey: String,
    record: DailyWellbeingEntity?,
    isStrictDay: Boolean
) {
    val colors = AccessTokens.colors
    val displayDate = remember(dateKey) {
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val out = SimpleDateFormat("EEEE, MMM d", Locale.US)
        runCatching { out.format(parser.parse(dateKey)!!) }.getOrDefault(dateKey).uppercase(Locale.US)
    }
    val shortBlocked = record?.shortFormBlocked ?: 0
    val feedsBlocked = record?.feedsBlocked ?: 0
    val totalBlocked = shortBlocked + feedsBlocked
    val scrolledMins = record?.let {
        maxOf(it.scrolledMinutes, (it.shortFormSecondsTracked + 30) / 60, (it.strictDayUsedSeconds + 30) / 60)
    } ?: 0
    val reclaimedMins = record?.reclaimedMinutes ?: 0
    val urges = record?.urgeSpikes ?: 0
    val recovery = record?.recoveryScore

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("insights_selected_day_card"),
        showDotMatrix = isStrictDay,
        showCornerBrackets = true
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = displayDate,
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.espresso
            )
            when {
                isStrictDay -> {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colors.terracotta.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "STRICT DAY",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.terracotta,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                dateKey == todayKey -> {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colors.softSurface
                    ) {
                        Text(
                            text = "TODAY",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.sageInk,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                record == null -> {
                    Text(
                        text = "NO DATA",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.stone
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InspectorMetricColumn(
                label = "BLOCKED",
                value = "$totalBlocked",
                sub = "${shortBlocked}S • ${feedsBlocked}F",
                valueColor = if (totalBlocked > 0) colors.terracotta else colors.espresso,
                modifier = Modifier.weight(1f)
            )
            InspectorMetricColumn(
                label = "SCROLLED",
                value = formatCompactMins(scrolledMins),
                sub = if (record?.settled == true) "Settled" else "Tracked",
                valueColor = colors.espresso,
                modifier = Modifier.weight(1f)
            )
            InspectorMetricColumn(
                label = "RECLAIMED",
                value = formatCompactMins(reclaimedMins),
                sub = "$urges urges",
                valueColor = colors.sageInk,
                modifier = Modifier.weight(1f)
            )
            InspectorMetricColumn(
                label = "RECOVERY",
                value = if (recovery != null) "$recovery%" else "—",
                sub = when {
                    recovery == null -> "Unlogged"
                    recovery >= 85 -> "Calm"
                    recovery >= 65 -> "Steady"
                    else -> "Elevated"
                },
                valueColor = when {
                    recovery == null -> colors.stone
                    recovery >= 85 -> colors.sageInk
                    else -> colors.terracotta
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun InspectorMetricColumn(
    label: String,
    value: String,
    sub: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    Column(modifier = modifier) {
        Text(
            text = label,
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.taupe,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1
        )
        Text(
            text = sub,
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.taupe,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WeeklyTrendAnalyticsCard(
    records: List<DailyWellbeingEntity>,
    nowClockMs: Long
) {
    val colors = AccessTokens.colors
    val stats = remember(records, nowClockMs) {
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val byKey = records.associateBy { it.dateKey }
        fun windowRecords(startDaysAgo: Int, endDaysAgo: Int): List<DailyWellbeingEntity> {
            return (startDaysAgo downTo endDaysAgo).mapNotNull { ago ->
                val cal = Calendar.getInstance().apply {
                    timeInMillis = nowClockMs
                    add(Calendar.DAY_OF_YEAR, -ago)
                }
                byKey[keyFmt.format(cal.time)]
            }
        }
        val curr = windowRecords(6, 0)
        val prev = windowRecords(13, 7)

        val currBlocked = curr.sumOf { it.shortFormBlocked + it.feedsBlocked }
        val prevBlocked = prev.sumOf { it.shortFormBlocked + it.feedsBlocked }
        val currReclaimed = curr.sumOf { it.reclaimedMinutes }
        val prevReclaimed = prev.sumOf { it.reclaimedMinutes }
        val currAvgRecovery = if (curr.isNotEmpty()) curr.map { it.recoveryScore }.average().toInt() else 100
        val prevAvgRecovery = if (prev.isNotEmpty()) prev.map { it.recoveryScore }.average().toInt() else currAvgRecovery
        val calmDays = curr.count { it.recoveryScore >= 85 }
        WeeklyTrendStats(
            currBlocked = currBlocked,
            blockedDelta = currBlocked - prevBlocked,
            currReclaimed = currReclaimed,
            reclaimedDelta = currReclaimed - prevReclaimed,
            currAvgRecovery = currAvgRecovery,
            recoveryDelta = currAvgRecovery - prevAvgRecovery,
            calmDays = calmDays,
            loggedDays = curr.size,
            hasPrior = prev.isNotEmpty()
        )
    }

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("insights_weekly_trend_card"),
        showCornerBrackets = true
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "7-DAY FOCUS TREND",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.terracotta
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (stats.hasPrior) "vs prior 7 days" else "Rolling 7-day baseline",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.softSurface
            ) {
                Text(
                    text = "${stats.calmDays}/${stats.loggedDays.coerceAtLeast(1)} CALM",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.sageInk,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TrendDeltaTile(
                label = "BLOCKED",
                value = "${stats.currBlocked}",
                deltaLabel = if (stats.hasPrior) formatSignedDelta(stats.blockedDelta, "") else "this wk",
                positiveIsGood = false,
                deltaValue = stats.blockedDelta,
                hasPrior = stats.hasPrior,
                modifier = Modifier.weight(1f)
            )
            TrendDeltaTile(
                label = "RECLAIMED",
                value = formatCompactMins(stats.currReclaimed),
                deltaLabel = if (stats.hasPrior) formatSignedDelta(stats.reclaimedDelta, "m") else "this wk",
                positiveIsGood = true,
                deltaValue = stats.reclaimedDelta,
                hasPrior = stats.hasPrior,
                modifier = Modifier.weight(1f)
            )
            TrendDeltaTile(
                label = "AVG CALM",
                value = "${stats.currAvgRecovery}%",
                deltaLabel = if (stats.hasPrior) formatSignedDelta(stats.recoveryDelta, "pt") else "avg",
                positiveIsGood = true,
                deltaValue = stats.recoveryDelta,
                hasPrior = stats.hasPrior,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private data class WeeklyTrendStats(
    val currBlocked: Int,
    val blockedDelta: Int,
    val currReclaimed: Int,
    val reclaimedDelta: Int,
    val currAvgRecovery: Int,
    val recoveryDelta: Int,
    val calmDays: Int,
    val loggedDays: Int,
    val hasPrior: Boolean
)

@Composable
private fun TrendDeltaTile(
    label: String,
    value: String,
    deltaLabel: String,
    positiveIsGood: Boolean,
    deltaValue: Int,
    hasPrior: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val isGood = if (positiveIsGood) deltaValue >= 0 else deltaValue <= 0
    val deltaColor = when {
        !hasPrior || deltaValue == 0 -> colors.taupe
        isGood -> colors.sageInk
        else -> colors.terracotta
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.softSurface)
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Text(
            text = label,
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.taupe,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = colors.espresso,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(3.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (hasPrior && deltaValue != 0) {
                Icon(
                    imageVector = if (deltaValue > 0) Icons.AutoMirrored.Rounded.TrendingUp else Icons.AutoMirrored.Rounded.TrendingDown,
                    contentDescription = null,
                    tint = deltaColor,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = deltaLabel,
                style = AccessMonoStyles.TelemetrySmall,
                color = deltaColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BehavioralRhythmInsightsCard(state: AccessUiState) {
    val colors = AccessTokens.colors
    val rhythm = remember(state.dailyRecords, state.neuralState) {
        val dateIn = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dateOut = SimpleDateFormat("EEE, MMM d", Locale.US)
        fun labelFor(key: String): String =
            runCatching { dateOut.format(dateIn.parse(key)!!) }.getOrDefault(key)

        val busiest = state.dailyRecords.maxByOrNull { it.shortFormBlocked + it.feedsBlocked }
            ?.takeIf { (it.shortFormBlocked + it.feedsBlocked) > 0 }
        val cleanest = state.dailyRecords
            .filter { it.reclaimedMinutes > 0 || it.shortFormBlocked + it.feedsBlocked > 0 }
            .sortedWith(
                compareByDescending<DailyWellbeingEntity> { it.recoveryScore }
                    .thenByDescending { it.reclaimedMinutes }
                    .thenBy { it.urgeSpikes }
            )
            .firstOrNull()
        val peakHourPoint = state.neuralState.hourlyCurvePoints.maxByOrNull { it.displayPercent }
        val hasRealPeak = (peakHourPoint?.displayPercent ?: 0) >= 15
        val topDriver = state.neuralState.featureAttributions.firstOrNull()?.featureName
        val avgUrges = if (state.dailyRecords.isNotEmpty()) {
            state.dailyRecords.map { it.urgeSpikes }.average()
        } else 0.0

        buildList {
            if (peakHourPoint != null) {
                val h = peakHourPoint.hour
                val hh = when {
                    h == 0 -> "12 AM"
                    h < 12 -> "$h AM"
                    h == 12 -> "12 PM"
                    else -> "${h - 12} PM"
                }
                if (hasRealPeak) {
                    add(
                        Triple(
                            "PEAK URGE WINDOW",
                            "$hh • ${peakHourPoint.displayPercent}% predicted risk",
                            if (topDriver != null) "Primary driver: $topDriver" else "On-device Neural telemetry"
                        )
                    )
                } else {
                    add(
                        Triple(
                            "NEURAL BASELINE",
                            "Quiet pattern • ${peakHourPoint.displayPercent}% peak risk",
                            "Keep Scroll Shield active to surface real daily urge spikes"
                        )
                    )
                }
            }
            if (cleanest != null) {
                add(
                    Triple(
                        "BEST CALM DAY",
                        "${labelFor(cleanest.dateKey)} • ${cleanest.recoveryScore}%",
                        "${cleanest.urgeSpikes} urges • ${formatCompactMins(cleanest.reclaimedMinutes)} reclaimed"
                    )
                )
            }
            if (busiest != null) {
                val count = busiest.shortFormBlocked + busiest.feedsBlocked
                add(
                    Triple(
                        "HEAVIEST SHIELD DAY",
                        "${labelFor(busiest.dateKey)} • $count blocked",
                        "Average ${String.format(Locale.US, "%.1f", avgUrges)} urge spikes / logged day"
                    )
                )
            }
        }
    }

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("insights_rhythm_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (state.neuralState.hourlyCurvePoints.isNotEmpty()) Icons.Rounded.Psychology else Icons.Rounded.Insights,
                contentDescription = null,
                tint = colors.lavenderInk,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "RHYTHM & PATTERNS",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.lavenderInk
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        if (rhythm.isEmpty()) {
            Text(
                text = "Complete a few shielded sessions to reveal your peak urge hour, calmest days, and strongest habits.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.taupe
            )
        } else {
            rhythm.forEachIndexed { idx, (eyebrow, headline, detail) ->
                if (idx > 0) {
                    HorizontalDivider(
                        color = colors.stone.copy(alpha = 0.22f),
                        thickness = 0.75.dp,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                }
                Text(eyebrow, style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
                Spacer(modifier = Modifier.height(2.dp))
                Text(headline, style = MaterialTheme.typography.titleMedium, color = colors.espresso)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.taupe)
            }
        }
    }
}

@Composable
private fun AchievementCard(
    item: AchievementUiItem,
    onClaim: () -> Unit
) {
    val colors = AccessTokens.colors
    val ach = item.achievement
    val canClaim = item.isUnlocked && !item.isClaimed

    val swatchBrush = when (ach.materialTier) {
        MaterialBadgeTier.RAW_STONE -> Brush.linearGradient(listOf(colors.softSurface, colors.stone))
        MaterialBadgeTier.BRUSHED_COPPER -> Brush.linearGradient(listOf(colors.copper, colors.terracotta))
        MaterialBadgeTier.WARM_BRONZE -> Brush.linearGradient(listOf(colors.frostedTaupe, colors.warmBronze))
        MaterialBadgeTier.FROSTED_OBSIDIAN -> Brush.linearGradient(listOf(colors.taupe, colors.matteBlack))
    }

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("achievement_card_${ach.id}"),
        showDotMatrix = canClaim,
        showCornerBrackets = canClaim,
        activeSheen = canClaim
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(swatchBrush),
                contentAlignment = Alignment.Center
            ) {
                val badgeIconTint = when {
                    colors.isDark && ach.materialTier == MaterialBadgeTier.WARM_BRONZE -> colors.espresso
                    colors.isDark && ach.materialTier == MaterialBadgeTier.RAW_STONE -> colors.espresso
                    else -> colors.onTerracotta
                }
                Icon(
                    imageVector = if (item.isClaimed) Icons.Rounded.Check else Icons.Rounded.WorkspacePremium,
                    contentDescription = ach.title,
                    tint = badgeIconTint.copy(alpha = if (item.isUnlocked) 0.96f else 0.55f),
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ach.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "+${ach.vaultRewardMinutes}m",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = when {
                            item.isClaimed -> colors.sageInk
                            canClaim -> colors.terracotta
                            else -> colors.taupe
                        }
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = ach.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(8.dp))

                SegmentedGaugeBar(
                    progress = item.progress,
                    activeColor = when {
                        item.isClaimed -> colors.sage
                        canClaim -> colors.terracotta
                        else -> colors.espresso
                    },
                    trackColor = colors.softSurface,
                    segments = 18,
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
                        text = if (item.isClaimed) "CLAIMED" else item.progressLabel,
                        style = AccessMonoStyles.TelemetrySmall,
                        color = if (item.isClaimed) colors.sageInk else colors.taupe
                    )
                    if (canClaim) {
                        AccessSecondaryPillButton(
                            text = "Claim +${ach.vaultRewardMinutes}m",
                            icon = Icons.Rounded.CardGiftcard,
                            iconTint = colors.terracotta,
                            active = true,
                            playHaptic = false,
                            onClick = onClaim,
                            testTag = "claim_achievement_${ach.id}"
                        )
                    } else {
                        Text(
                            text = "+${ach.focusPointsReward} PTS",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }
                }
            }
        }
    }
}

private fun formatCompactMins(minutes: Int): String {
    return if (minutes >= 60) {
        "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"
    } else {
        "${minutes}m"
    }
}

private fun formatSignedDelta(delta: Int, suffix: String): String {
    val sign = if (delta > 0) "+" else if (delta < 0) "−" else "±"
    return "$sign${abs(delta)}$suffix"
}
