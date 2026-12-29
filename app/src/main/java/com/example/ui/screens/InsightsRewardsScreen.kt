package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccessAchievement
import com.example.data.local.MaterialBadgeTier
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
import java.util.Calendar
import java.util.Locale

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
                    title = "Insights",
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

            // Borderless Edge-to-Edge Dot Matrix Heatmap owning the canvas
            item {
                EdgeToEdgeDotMatrixHeatmap(
                    records = state.dailyRecords,
                    modifier = Modifier.fillMaxWidth()
                )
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
                    item(key = "insights_consistency_card") {
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            BentoCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .starkEntrance(0),
                                showDotMatrix = false,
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
                                        val reclaimedFormatted = if (totalReclaimedMinutes >= 60) {
                                            "${totalReclaimedMinutes / 60}h ${(totalReclaimedMinutes % 60).toString().padStart(2, '0')}m"
                                        } else {
                                            "${totalReclaimedMinutes}m"
                                        }
                                        Text(
                                            text = "Best ${state.userState.longestStreak}d • $reclaimedFormatted reclaimed",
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

                                Spacer(modifier = Modifier.height(18.dp))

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
                                        val completed = daysAgo < activeDots
                                        Triple(letter, completed, daysAgo == 0)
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

                    // Concise Lifetime Summary Pair
                    item(key = "insights_summary_pair") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .starkEntrance(1),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            BentoCard(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "FOCUS POINTS",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.taupe
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                AnimatedCounterText(
                                    targetValue = state.userState.focusPoints,
                                    formatter = { numFmt.format(it) },
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = colors.espresso
                                )
                            }
                            BentoCard(
                                onClick = { activeTab = InsightsSectionTab.ACHIEVEMENTS },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "REWARDS",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = if (unclaimedCount > 0) colors.terracotta else colors.taupe
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "$claimedCount / ${achievements.size}",
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = colors.espresso
                                )
                            }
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

    // Focused Streak Freeze Forge Bottom Sheet (replaces cluttered nested card!)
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
                                Text(
                                    text = "Focus Points",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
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
                                Text(
                                    text = "Time Vault Sacrifice",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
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
