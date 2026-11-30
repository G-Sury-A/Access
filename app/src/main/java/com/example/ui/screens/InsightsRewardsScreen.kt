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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccessAchievement
import com.example.data.local.MaterialBadgeTier
import com.example.ui.components.EdgeToEdgeDotMatrixHeatmap
import com.example.ui.components.SettingsGearButton
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState
import com.example.viewmodel.AchievementUiItem
import java.text.NumberFormat
import java.util.Locale

@Composable
fun InsightsRewardsScreen(
    state: AccessUiState,
    onClaimAchievement: (AccessAchievement) -> Unit,
    onRedeemStreakFreeze: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val numFmt = NumberFormat.getIntegerInstance(Locale.US)
    val totalBlockedAllTime = state.appRules.sumOf { it.blockedCount }
    val totalReclaimedMinutes = state.dailyRecords.sumOf { it.reclaimedMinutes } + state.userState.vaultBalanceMinutes

    val achievements = state.achievements
    val claimedCount = achievements.count { it.isClaimed }
    val unclaimedCount = state.unclaimedAchievementCount
    val unclaimedVaultMins = state.unclaimedVaultMinutes

    val ownedFreezes = state.userState.streakFreezes
    val maxFreezes = state.maxStreakFreezes
    val ptsCost = state.nextFreezePointCost
    val vaultCost = state.nextFreezeVaultCost
    val ptsProgress = (state.userState.focusPoints.toFloat() / ptsCost.toFloat()).coerceIn(0f, 1f)
    val vaultProgress = (state.userState.vaultBalanceMinutes.toFloat() / vaultCost.toFloat()).coerceIn(0f, 1f)
    val canForgeFreeze = ownedFreezes < maxFreezes &&
        state.userState.focusPoints >= ptsCost &&
        state.userState.vaultBalanceMinutes >= vaultCost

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
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Minimal Header with Streak Pill + Top-Right Settings Gear (Sound & Auto-Freeze live in Settings)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Insights",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.espresso
                        )
                        Text(
                            text = "$totalBlockedAllTime BLOCKED • ${numFmt.format(state.userState.focusPoints)} PTS",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.card
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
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
                }
            }

            // Borderless Edge-to-Edge Dot Matrix Heatmap owning the matte canvas
            item {
                EdgeToEdgeDotMatrixHeatmap(
                    records = state.dailyRecords,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Clean Consistency Streak & High-Stakes Streak Freeze Forge Card
            item {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    BentoCard(
                        modifier = Modifier.fillMaxWidth(),
                        showDotMatrix = true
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
                                Text(
                                    text = "${state.userState.currentStreak} days",
                                    style = MaterialTheme.typography.displayMedium.copy(fontSize = 40.sp),
                                    color = colors.espresso
                                )
                                Text(
                                    text = "Best ${state.userState.longestStreak}d • ${totalReclaimedMinutes}m reclaimed",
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
                                        tint = colors.lavender,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "$ownedFreezes/$maxFreezes",
                                        style = AccessMonoStyles.TelemetryMedium,
                                        color = colors.espresso
                                    )
                                    Text(
                                        text = "FREEZES",
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = colors.taupe
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // 7-day consistency rings
                        val weekDays = listOf("M", "T", "W", "T", "F", "S", "S")
                        val activeDots = state.userState.currentStreak.coerceIn(1, 7)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            weekDays.forEachIndexed { idx, letter ->
                                val completed = idx < activeDots
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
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
                                            Text(
                                                text = letter,
                                                style = AccessMonoStyles.TelemetrySmall,
                                                color = colors.taupe
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = letter,
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = if (completed) colors.espresso else colors.stone
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Ultra-Expensive Streak Freeze Forge Requirements Panel
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.softSurface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (ownedFreezes >= maxFreezes) {
                                            "VAULT STOCK FULL ($maxFreezes/$maxFreezes)"
                                        } else {
                                            "STREAK FREEZE FORGE • TIER ${ownedFreezes + 1}/$maxFreezes"
                                        },
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = colors.terracotta
                                    )
                                    Text(
                                        text = "HIGH STAKES",
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = colors.taupe
                                    )
                                }

                                if (ownedFreezes < maxFreezes) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Focus Points",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.espresso
                                        )
                                        Text(
                                            text = "${numFmt.format(state.userState.focusPoints)} / ${numFmt.format(ptsCost)} pts",
                                            style = AccessMonoStyles.TelemetrySmall,
                                            color = if (state.userState.focusPoints >= ptsCost) colors.sage else colors.taupe
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { ptsProgress },
                                        color = if (state.userState.focusPoints >= ptsCost) colors.sage else colors.espresso,
                                        trackColor = colors.card,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                    )

                                    Spacer(modifier = Modifier.height(2.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Time Vault Sacrifice",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.espresso
                                        )
                                        Text(
                                            text = "${state.userState.vaultBalanceMinutes}m / ${vaultCost}m",
                                            style = AccessMonoStyles.TelemetrySmall,
                                            color = if (state.userState.vaultBalanceMinutes >= vaultCost) colors.sage else colors.taupe
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { vaultProgress },
                                        color = if (state.userState.vaultBalanceMinutes >= vaultCost) colors.sage else colors.terracotta,
                                        trackColor = colors.card,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                    )

                                    Text(
                                        text = "Escalates: 2,500 pts+45m → 4,500 pts+60m → 7,500 pts+90m",
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = colors.taupe
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Surface(
                            onClick = onRedeemStreakFreeze,
                            enabled = canForgeFreeze,
                            shape = RoundedCornerShape(999.dp),
                            color = if (canForgeFreeze) colors.matteBlack else colors.softSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("redeem_freeze_button")
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 13.dp, horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = when {
                                        ownedFreezes >= maxFreezes -> "Max $maxFreezes Streak Freezes Stocked"
                                        canForgeFreeze -> "Forge Streak Freeze • ${numFmt.format(ptsCost)} pts + ${vaultCost}m Vault"
                                        else -> "Requires ${numFmt.format(ptsCost)} pts & ${vaultCost}m Vault"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (canForgeFreeze) colors.onMatteBlack else colors.taupe
                                )
                            }
                        }
                    }
                }
            }

            // Achievements & Permanent Time Vault Rewards Section Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "ACHIEVEMENTS & PERMANENT REWARDS",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                        Text(
                            text = "$claimedCount of ${achievements.size} claimed • +15m to +20m never expire",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.espresso
                        )
                    }
                    if (unclaimedCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.terracotta)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "+${unclaimedVaultMins}m READY",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.onTerracotta
                            )
                        }
                    }
                }
            }

            // Claimable Achievement Cards
            items(achievements, key = { it.achievement.id }) { item ->
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    AchievementCard(
                        item = item,
                        onClaim = { onClaimAchievement(item.achievement) }
                    )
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
        MaterialBadgeTier.RAW_STONE -> Brush.linearGradient(
            listOf(colors.softSurface, colors.stone)
        )
        MaterialBadgeTier.BRUSHED_COPPER -> Brush.linearGradient(
            listOf(colors.copper, colors.terracotta)
        )
        MaterialBadgeTier.WARM_BRONZE -> Brush.linearGradient(
            listOf(colors.frostedTaupe, colors.warmBronze)
        )
        MaterialBadgeTier.FROSTED_OBSIDIAN -> Brush.linearGradient(
            listOf(colors.taupe, colors.matteBlack)
        )
    }

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("achievement_card_${ach.id}"),
        showDotMatrix = canClaim
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(swatchBrush),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (item.isClaimed) Icons.Rounded.Check else Icons.Rounded.WorkspacePremium,
                    contentDescription = ach.title,
                    tint = colors.onTerracotta.copy(alpha = if (item.isUnlocked) 0.96f else 0.55f),
                    modifier = Modifier.size(22.dp)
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
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                when {
                                    item.isClaimed -> colors.sage.copy(alpha = 0.16f)
                                    canClaim -> colors.terracotta.copy(alpha = 0.16f)
                                    else -> colors.softSurface
                                }
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "+${ach.vaultRewardMinutes}m PERM",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = when {
                                item.isClaimed -> colors.sage
                                canClaim -> colors.terracotta
                                else -> colors.taupe
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = ach.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.progressLabel,
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Text(
                        text = "+${ach.focusPointsReward} PTS",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.espresso
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { item.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = when {
                        item.isClaimed -> colors.sage
                        canClaim -> colors.terracotta
                        else -> colors.espresso
                    },
                    trackColor = colors.softSurface
                )

                if (canClaim || item.isClaimed) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (canClaim) {
                            Surface(
                                onClick = onClaim,
                                shape = RoundedCornerShape(999.dp),
                                color = colors.matteBlack,
                                modifier = Modifier.testTag("claim_achievement_${ach.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CardGiftcard,
                                        contentDescription = "Claim reward",
                                        tint = colors.terracotta,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Claim +${ach.vaultRewardMinutes}m Permanent",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.onMatteBlack
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "CLAIMED • +${ach.vaultRewardMinutes}m PERMANENT VAULT",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.sage
                            )
                        }
                    }
                }
            }
        }
    }
}
