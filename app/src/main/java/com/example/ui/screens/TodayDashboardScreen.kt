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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PlatformCategory
import com.example.domain.AccessRepository
import com.example.ui.components.CurvedDateScroller
import com.example.ui.components.DottedEqualizerBars
import com.example.ui.components.HairlineSparkline
import com.example.ui.components.InlineCategoryPillSwitcher
import com.example.ui.components.PlusDotMatrixOverlay
import com.example.ui.components.SettingsGearButton
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState

@Composable
fun TodayDashboardScreen(
    state: AccessUiState,
    onSelectDate: (String) -> Unit,
    onSelectCategory: (PlatformCategory) -> Unit,
    onToggleStrictMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateToVault: () -> Unit,
    onNavigateToShield: () -> Unit,
    onNavigateToNeural: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val dayRecord = state.activeDayRecord
    val isShortForm = state.selectedCategory == PlatformCategory.SHORT_FORM
    val categoryBlocked = if (isShortForm) dayRecord.shortFormBlocked else dayRecord.feedsBlocked
    val totalBlocked = dayRecord.shortFormBlocked + dayRecord.feedsBlocked
    val reclaimedTotal = dayRecord.reclaimedMinutes
    val reclaimedHours = reclaimedTotal / 60
    val reclaimedMins = reclaimedTotal % 60

    val sparklineValues = state.dailyRecords
        .take(7)
        .reversed()
        .map { it.recoveryScore.toFloat() }
        .ifEmpty { listOf(84f, 88f, 92f, dayRecord.recoveryScore.toFloat()) }
        .let { if (it.size < 2) listOf(86f, it.first()) else it }

    val equalizerLevels = state.appRules
        .filter { it.category == state.selectedCategory.name }
        .map { rule ->
            val maxC = (state.appRules.maxOfOrNull { it.blockedCount } ?: 1).coerceAtLeast(1)
            (rule.blockedCount.toFloat() / maxC.toFloat()).coerceIn(0.18f, 1f)
        }
        .ifEmpty { listOf(0.25f, 0.45f, 0.3f, 0.55f, 0.35f) }

    val totalTodayBudgetMinutes = state.todayScheduledAllowanceMinutes + state.todayVaultBonusMinutes
    val scrollProgress = when {
        state.isStrictDayToday -> (
            state.scrolledTodaySeconds.toFloat() / AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS.toFloat()
            ).coerceIn(0f, 1f)
        totalTodayBudgetMinutes > 0 -> (
            state.scrolledTodaySeconds.toFloat() / (totalTodayBudgetMinutes * 60f)
            ).coerceIn(0f, 1f)
        state.scrolledTodaySeconds > 0 -> 1f
        else -> 0f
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
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 124.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Minimal airy top bar with Strict Pill + Top-Right Settings Gear
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Access",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.espresso
                        )
                        Text(
                            text = when {
                                state.isStrictDayToday ->
                                    "STRICT LOCK-IN • ${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} LEFT"
                                state.isFocusLockdownActive ->
                                    "FOCUS LOCKDOWN • ${formatCountdownClock(state.focusLockdownRemainingSeconds)}"
                                state.userState.strictModeEnabled -> "DEEP LOCKDOWN ACTIVE"
                                else -> "INTENTIONAL TIME"
                            },
                            style = AccessMonoStyles.TelemetrySmall,
                            color = if (state.isStrictDayToday || state.isFocusLockdownActive || state.userState.strictModeEnabled) {
                                colors.terracotta
                            } else {
                                colors.taupe
                            }
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = onToggleStrictMode,
                            shape = RoundedCornerShape(999.dp),
                            color = if (state.userState.strictModeEnabled) colors.matteBlack else colors.card,
                            modifier = Modifier.testTag("strict_mode_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = "Strict Mode",
                                    tint = if (state.userState.strictModeEnabled) colors.onMatteBlack else colors.espresso,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Strict",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (state.userState.strictModeEnabled) colors.onMatteBlack else colors.espresso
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

            // Gentle Neural Advisory Banner (Standard Mode when Neural Engine is Ready & Risk is Elevated)
            val neural = state.neuralState
            val strictPosture = state.userState.strictModeEnabled || state.isStrictDayToday
            val thresholdPct = (neural.sensitivityThreshold * 100).toInt()
            if (neural.isReady && !strictPosture && neural.currentRiskPercent >= thresholdPct) {
                item {
                    Surface(
                        onClick = onNavigateToNeural,
                        shape = RoundedCornerShape(22.dp),
                        color = colors.card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(colors.lavender.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Psychology,
                                    contentDescription = "Neural Advisory",
                                    tint = colors.lavender,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Not an ideal time for Reels (${neural.currentRiskPercent}% urge risk)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
                                Text(
                                    text = neural.insights.firstOrNull()
                                        ?: "Neural Engine detects an elevated urge window right now.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.taupe
                                )
                            }
                        }
                    }
                }
            }

            // Curved 5-day date strip
            item {
                Spacer(modifier = Modifier.height(2.dp))
                CurvedDateScroller(
                    days = state.dateStrip,
                    selectedDateKey = state.selectedDateKey,
                    onSelectDate = onSelectDate
                )
            }

            // Zero-chrome Hero Metric floating directly on the matte canvas
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "TIME RECLAIMED",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${reclaimedHours}h ${reclaimedMins.toString().padStart(2, '0')}m",
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 60.sp),
                        color = colors.espresso,
                        modifier = Modifier.testTag("hero_reclaimed_metric")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val activeWin = state.activeWindowNow
                        StatusDotLabel(
                            label = when {
                                state.isStrictDayToday -> "Strict Lock-In Day"
                                state.isFocusLockdownActive -> "Focus Lock ${formatCountdownClock(state.focusLockdownRemainingSeconds)}"
                                activeWin != null -> "Calendar Window Open"
                                totalTodayBudgetMinutes == 0 -> "Reels Shielded (No Schedule)"
                                state.remainingDailyAllowanceMinutes > 0 -> "Reels Shielded"
                                else -> "Scheduled Time Used"
                            },
                            dotColor = when {
                                state.isStrictDayToday -> colors.terracotta
                                state.isFocusLockdownActive -> colors.terracotta
                                activeWin != null -> colors.terracotta
                                totalTodayBudgetMinutes == 0 -> colors.sage
                                state.remainingDailyAllowanceMinutes > 0 -> colors.sage
                                else -> colors.terracotta
                            }
                        )
                        Text(
                            text = "•",
                            color = colors.stone
                        )
                        Text(
                            text = "${dayRecord.recoveryScore}% calm",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    InlineCategoryPillSwitcher(
                        selected = state.selectedCategory,
                        onSelect = onSelectCategory
                    )
                }
            }

            // Prominent Today's Scroll Meter Card (schedule-primary daily allowance!)
            item {
                BentoCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onNavigateToVault)
                        .testTag("bento_scrolled_today"),
                    showDotMatrix = state.isStrictDayToday
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = "Scrolled today",
                                tint = colors.terracotta,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "SCROLLED TODAY",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.taupe
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (state.isStrictDayToday) {
                                        colors.terracotta.copy(alpha = 0.16f)
                                    } else {
                                        colors.softSurface
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = when {
                                    state.isStrictDayToday -> "15M STRICT POOL"
                                    state.todayScheduledAllowanceMinutes > 0 && state.todayVaultBonusMinutes > 0 ->
                                        "${formatWindowDuration(state.todayScheduledAllowanceMinutes).uppercase()} + ${state.todayVaultBonusMinutes}M VAULT"
                                    state.todayScheduledAllowanceMinutes > 0 ->
                                        "SCHEDULED ${formatWindowDuration(state.todayScheduledAllowanceMinutes).uppercase()}"
                                    state.todayVaultBonusMinutes > 0 ->
                                        "VAULT ${formatWindowDuration(state.todayVaultBonusMinutes).uppercase()}"
                                    else -> "NO SCHEDULE TODAY"
                                },
                                style = AccessMonoStyles.TelemetrySmall,
                                color = if (state.isStrictDayToday) colors.terracotta else colors.taupe
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = formatSecondsShort(state.scrolledTodaySeconds),
                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 36.sp),
                            color = colors.espresso,
                            modifier = Modifier.testTag("today_scrolled_value")
                        )
                        Text(
                            text = when {
                                state.isStrictDayToday ->
                                    "${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} left"
                                totalTodayBudgetMinutes > 0 ->
                                    "${formatWindowDuration(state.remainingDailyAllowanceMinutes)} left"
                                else -> "Shielded all day"
                            },
                            style = AccessMonoStyles.TelemetryMedium,
                            color = when {
                                totalTodayBudgetMinutes == 0 && !state.isStrictDayToday -> colors.sage
                                scrollProgress >= 0.85f -> colors.terracotta
                                else -> colors.sage
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    LinearProgressIndicator(
                        progress = { scrollProgress },
                        color = if (scrollProgress >= 0.85f) colors.terracotta else colors.espresso,
                        trackColor = colors.softSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Reels & Shorts: ${formatSecondsShort(state.todayShortFormSeconds)}",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                        Text(
                            text = when {
                                state.isStrictDayToday -> "+20m VAULT REWARD"
                                totalTodayBudgetMinutes > 0 -> "${(scrollProgress * 100).toInt()}% OF SCHEDULE"
                                else -> "TAP TO SCHEDULE"
                            },
                            style = AccessMonoStyles.TelemetrySmall,
                            color = if (state.isStrictDayToday) colors.sage else colors.taupe
                        )
                    }
                }
            }

            // Row 1 Modular Bento Cards: Scrolls Blocked + Focus Streak
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoCard(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onNavigateToShield)
                            .testTag("bento_scrolls_blocked")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Scrolls Blocked",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                            Text(
                                text = if (totalBlocked > 0) "+${totalBlocked}" else "0",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "$categoryBlocked",
                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 38.sp),
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        DottedEqualizerBars(
                            levels = equalizerLevels,
                            activeColor = if (isShortForm) colors.terracotta else colors.lavender,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                        )
                    }

                    BentoCard(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bento_focus_streak"),
                        showDotMatrix = state.userState.currentStreak >= 1
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Focus Streak",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                            Icon(
                                imageVector = Icons.Rounded.LocalFireDepartment,
                                contentDescription = "Streak flame",
                                tint = colors.terracotta,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "${state.userState.currentStreak}d",
                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 38.sp),
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.softSurface)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${state.userState.streakFreezes} FREEZE",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.espresso
                            )
                        }
                    }
                }
            }

            // Row 2 Bento Card: Time Vault Balance with 7-day expiry telemetry
            item {
                val nextLot = state.nextExpiringLot
                BentoCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onNavigateToVault)
                        .testTag("bento_time_vault")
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
                                    contentDescription = "Time Vault",
                                    tint = colors.terracotta,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "TIME VAULT BALANCE",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.taupe
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "${state.userState.vaultBalanceMinutes} min saved",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.espresso
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = when {
                                    state.isStrictDayToday ->
                                        "Locked during Strict Day • +20m permanent reward active"
                                    nextLot != null ->
                                        "${nextLot.remainingMinutes}m saved expires in ${formatExpiryCountdown(state.nextExpiryHoursLeft)} • ${state.permanentRewardVaultMinutes}m permanent"
                                    state.permanentRewardVaultMinutes > 0 ->
                                        "${state.permanentRewardVaultMinutes}m permanent reward balance (never expires)"
                                    else ->
                                        "Unused scheduled time banks here for 7 days"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (nextLot != null && state.nextExpiryHoursLeft <= 24) colors.terracotta else colors.taupe
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (state.isStrictDayToday) colors.softSurface else colors.matteBlack)
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = if (state.isStrictDayToday) "Locked" else "Open",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (state.isStrictDayToday) colors.taupe else colors.onMatteBlack
                            )
                        }
                    }
                }
            }

            // Row 3 Behavioral Triggers Bento Pair: Urge Spikes & Dopamine Recovery Score
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoCard(modifier = Modifier.weight(1f)) {
                        StatusDotLabel(
                            label = if (dayRecord.urgeSpikes >= 5) "High" else "Calm",
                            dotColor = if (dayRecord.urgeSpikes >= 5) colors.terracotta else colors.sage
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${dayRecord.urgeSpikes}",
                            style = MaterialTheme.typography.headlineLarge,
                            color = colors.espresso
                        )
                        Text(
                            text = if (isShortForm) "Reels & Shorts Urges" else "Feed Urge Spikes",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.taupe
                        )
                    }

                    BentoCard(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recovery",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                            Text(
                                text = "+${(dayRecord.recoveryScore - 80).coerceAtLeast(0)}%",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.sage
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${dayRecord.recoveryScore}",
                            style = MaterialTheme.typography.headlineLarge,
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        HairlineSparkline(
                            points = sparklineValues,
                            strokeColor = colors.terracotta,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    showDotMatrix: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = AccessTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = colors.card,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.drawWithContent {
                drawContent()
                // Subtle 1dp top-edge specular light catch in Nocturnal Dark Mode
                if (colors.isDark && colors.cardTopHighlight != Color.Transparent) {
                    val inset = 22.dp.toPx()
                    drawLine(
                        color = colors.cardTopHighlight,
                        start = Offset(inset, 0.5.dp.toPx()),
                        end = Offset(size.width - inset, 0.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
        ) {
            if (showDotMatrix) {
                PlusDotMatrixOverlay(
                    modifier = Modifier.matchParentSize(),
                    color = colors.espresso.copy(alpha = if (colors.isDark) 0.06f else 0.05f),
                    spacingDp = 16.dp
                )
            }
            Column(modifier = Modifier.padding(18.dp)) {
                content()
            }
        }
    }
}

@Composable
fun StatusDotLabel(
    label: String,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.espresso
        )
    }
}
