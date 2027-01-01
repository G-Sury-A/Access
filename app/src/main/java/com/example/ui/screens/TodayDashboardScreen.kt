package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PlatformCategory
import com.example.domain.AccessRepository
import com.example.service.AccessHapticEngine
import com.example.ui.components.AccessIconCircleButton
import com.example.ui.components.AccessSecondaryPillButton
import com.example.ui.components.AccessTopBar
import com.example.ui.components.AnimatedCounterText
import com.example.ui.components.ArcReactorCoreHero
import com.example.ui.components.CurvedDateScroller
import com.example.ui.components.DottedEqualizerBars
import com.example.ui.components.HairlineSparkline
import com.example.ui.components.InlineCategoryPillSwitcher
import com.example.ui.components.PlusDotMatrixOverlay
import com.example.ui.components.PulsingStatusBeacon
import com.example.ui.components.SegmentedGaugeBar
import com.example.ui.components.SettingsGearButton
import com.example.ui.components.hudCornerBrackets
import com.example.ui.components.specularLightSweep
import com.example.ui.components.starkEntrance
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.ui.theme.WarmAlabaster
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
    onOpenGuide: () -> Unit = {},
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

    val equalizerLevels = remember(state.dailyRecords, state.appRules, state.selectedCategory) {
        val recentDays = state.dailyRecords.take(7).reversed()
        val dailyVals = recentDays.map {
            (if (isShortForm) it.shortFormBlocked else it.feedsBlocked).toFloat()
        }
        val maxDaily = (dailyVals.maxOrNull() ?: 0f).coerceAtLeast(1f)
        if (dailyVals.size >= 5) {
            dailyVals.map { if (it <= 0f) 0.16f else (it / maxDaily).coerceIn(0.24f, 1f) }
        } else {
            val fromRules = state.appRules
                .filter { it.category == state.selectedCategory.name }
                .map { rule ->
                    val maxC = (state.appRules.maxOfOrNull { it.blockedCount } ?: 1).coerceAtLeast(1)
                    if (rule.blockedCount == 0) 0.16f else (rule.blockedCount.toFloat() / maxC.toFloat()).coerceIn(0.24f, 1f)
                }
            if (fromRules.size >= 7) {
                fromRules.take(7)
            } else {
                List(7) { idx -> fromRules.getOrNull(idx) ?: 0.16f }
            }
        }
    }

    val todayKey = remember(state.nowClockMs) { AccessRepository.dateKeyForEpoch(state.nowClockMs) }
    val isTodaySelected = state.selectedDateKey == todayKey
    val isPastSelected = state.selectedDateKey < todayKey
    val isStrictSelectedDay = remember(state.strictPeriods, state.selectedDateKey) {
        state.strictPeriods.any { state.selectedDateKey in it.startDateKey..it.endDateKey }
    }
    val selectedDayShortLabel = state.dateStrip
        .firstOrNull { it.dateKey == state.selectedDateKey }
        ?.let { "${it.dayShort.uppercase(java.util.Locale.US)} ${it.dayNumber}" }
        ?: state.selectedDateKey

    val selectedUsedSeconds = if (isTodaySelected) {
        state.scrolledTodaySeconds
    } else {
        maxOf(
            dayRecord.shortFormSecondsTracked,
            dayRecord.strictDayUsedSeconds,
            dayRecord.scrolledMinutes * 60
        )
    }

    val selectedBudgetMinutes = if (isTodaySelected) {
        state.todayScheduledAllowanceMinutes + state.todayVaultBonusMinutes
    } else {
        state.selectedDateScheduledAllowanceMinutes
    }
    val vaultUsedWithZeroScheduleToday =
        isTodaySelected && !isStrictSelectedDay && selectedBudgetMinutes == 0 && selectedUsedSeconds > 0

    val scrollProgress = when {
        isStrictSelectedDay -> (
            selectedUsedSeconds.toFloat() / AccessRepository.STRICT_DAY_ALLOWANCE_SECONDS.toFloat()
            ).coerceIn(0f, 1f)
        selectedBudgetMinutes > 0 -> (
            selectedUsedSeconds.toFloat() / (selectedBudgetMinutes * 60f)
            ).coerceIn(0f, 1f)
        selectedUsedSeconds > 0 -> 1f
        else -> 0f
    }

    val neural = state.neuralState
    val thresholdPct = (neural.sensitivityThreshold * 100).toInt()
    val showNeuralAdvisory = neural.isEffectivelyArmed && neural.currentRiskPercent >= thresholdPct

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
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 124.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Unified Top Bar
            item {
                AccessTopBar(
                    title = "Access",
                    subtitle = when {
                        state.isStrictDayToday ->
                            "STRICT DAY • ${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} LEFT"
                        state.isFocusLockdownActive ->
                            "FOCUS LOCK • ${formatCountdownClock(state.focusLockdownRemainingSeconds)}"
                        state.userState.strictModeEnabled -> "STRICT MODE ACTIVE"
                        else -> "INTENTIONAL TIME"
                    },
                    subtitleAccent = state.isStrictDayToday || state.isFocusLockdownActive || state.userState.strictModeEnabled,
                    trailing = {
                        AccessSecondaryPillButton(
                            text = "Strict",
                            icon = Icons.Rounded.Lock,
                            active = state.userState.strictModeEnabled,
                            playHaptic = false, // ViewModel plays toggleSnap
                            onClick = onToggleStrictMode,
                            testTag = "strict_mode_pill"
                        )
                        AccessIconCircleButton(
                            icon = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = "Quick guide — what is what",
                            onClick = onOpenGuide,
                            testTag = "open_guide_button"
                        )
                        SettingsGearButton(
                            onClick = onOpenSettings,
                            hasSetupAlert = !state.accessibilityEnabled
                        )
                    }
                )
            }

            // Curved 5-day date arc
            item {
                CurvedDateScroller(
                    days = state.dateStrip,
                    selectedDateKey = state.selectedDateKey,
                    onSelectDate = onSelectDate,
                    modifier = Modifier.starkEntrance(0)
                )
            }

            // Concentric Stark Hero Reticle anchored in Access's warm matte palette
            item {
                val activeWin = state.activeWindowNow
                val heroAccent = when {
                    !isTodaySelected -> if (isStrictSelectedDay) colors.terracotta else colors.sage
                    state.isStrictDayToday || state.isFocusLockdownActive || activeWin != null -> colors.terracotta
                    selectedBudgetMinutes == 0 || state.remainingDailyAllowanceMinutes > 0 -> colors.sage
                    else -> colors.terracotta
                }
                val heroStatusLabel = when {
                    !isTodaySelected && isStrictSelectedDay -> "Strict Lock-In"
                    !isTodaySelected && isPastSelected -> if (dayRecord.settled || selectedUsedSeconds == 0) "Day Settled" else "Completed"
                    !isTodaySelected -> if (selectedBudgetMinutes > 0) "Scheduled" else "Reels Shielded"
                    state.isStrictDayToday -> "Strict Lock-In"
                    state.isFocusLockdownActive -> "Focus ${formatCountdownClock(state.focusLockdownRemainingSeconds)}"
                    activeWin != null -> "Window Open"
                    selectedBudgetMinutes == 0 -> "Reels Shielded"
                    state.remainingDailyAllowanceMinutes > 0 -> "Shielded"
                    else -> "Allowance Used"
                }
                val heroProgress = if (isStrictSelectedDay || selectedBudgetMinutes > 0) {
                    (1f - scrollProgress).coerceIn(0.08f, 1f)
                } else {
                    (dayRecord.recoveryScore / 100f).coerceIn(0.12f, 1f)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .starkEntrance(1),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ArcReactorCoreHero(
                        progress = heroProgress,
                        accentColor = heroAccent,
                        size = 248.dp,
                        isActiveMode = state.isStrictDayToday || state.isFocusLockdownActive || activeWin != null
                    ) {
                        val currentDensity = LocalDensity.current
                        val cappedDensity = remember(currentDensity.density, currentDensity.fontScale) {
                            Density(
                                density = currentDensity.density,
                                fontScale = currentDensity.fontScale.coerceAtMost(1.12f)
                            )
                        }
                        CompositionLocalProvider(LocalDensity provides cappedDensity) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "TIME RECLAIMED",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = WarmAlabaster.copy(alpha = 0.68f)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${reclaimedHours}h ${reclaimedMins.toString().padStart(2, '0')}m",
                                    style = MaterialTheme.typography.displayLarge.copy(
                                        fontSize = 34.sp,
                                        letterSpacing = 0.4.sp
                                    ),
                                    color = WarmAlabaster,
                                    maxLines = 1,
                                    modifier = Modifier.testTag("hero_reclaimed_metric")
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "${dayRecord.recoveryScore}% calm",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = heroAccent
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    StatusDotLabel(
                        label = heroStatusLabel,
                        dotColor = heroAccent,
                        pulsing = isTodaySelected && (state.isStrictDayToday || state.isFocusLockdownActive || activeWin != null || state.accessibilityEnabled)
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    InlineCategoryPillSwitcher(
                        selected = state.selectedCategory,
                        onSelect = onSelectCategory
                    )
                }
            }

            // Optional slim 1-line Neural Guard Advisory only when urge risk is elevated
            if (showNeuralAdvisory) {
                item {
                    val advisoryInteraction = remember { MutableInteractionSource() }
                    Surface(
                        onClick = {
                            AccessHapticEngine.tapLight()
                            onNavigateToNeural()
                        },
                        interactionSource = advisoryInteraction,
                        shape = RoundedCornerShape(999.dp),
                        color = colors.card,
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactilePressScale(advisoryInteraction)
                            .testTag("today_neural_advisory_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Psychology,
                                contentDescription = "Neural Advisory",
                                tint = colors.lavenderInk,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Urge risk ${neural.currentRiskPercent}% — pause before opening Reels & Shorts",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.espresso,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = colors.taupe,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Streamlined Today's Scroll Pulse card
            item {
                BentoCard(
                    onClick = {
                        AccessHapticEngine.tapLight()
                        onNavigateToVault()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .starkEntrance(2)
                        .testTag("bento_scrolled_today"),
                    showDotMatrix = isStrictSelectedDay,
                    showCornerBrackets = true,
                    activeSheen = isStrictSelectedDay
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
                                contentDescription = if (isTodaySelected) "Scrolled today" else "Scrolled $selectedDayShortLabel",
                                tint = colors.terracotta,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isTodaySelected) "SCROLLED TODAY" else "SCROLLED • $selectedDayShortLabel",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.taupe
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (isStrictSelectedDay) colors.terracotta.copy(alpha = 0.14f)
                                    else colors.softSurface
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = when {
                                    isStrictSelectedDay -> "15M STRICT"
                                    selectedBudgetMinutes > 0 ->
                                        "${formatWindowDuration(selectedBudgetMinutes).uppercase()} ALLOWANCE"
                                    vaultUsedWithZeroScheduleToday -> "VAULT USED"
                                    else -> "SHIELDED"
                                },
                                style = AccessMonoStyles.TelemetrySmall,
                                color = if (isStrictSelectedDay) colors.terracotta else colors.taupe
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
                            text = formatSecondsShort(selectedUsedSeconds),
                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 36.sp),
                            color = colors.espresso,
                            modifier = Modifier.testTag("today_scrolled_value")
                        )
                        val selectedRemainingMins = (selectedBudgetMinutes - (selectedUsedSeconds / 60)).coerceAtLeast(0)
                        Text(
                            text = when {
                                isTodaySelected && state.isStrictDayToday ->
                                    "${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} left"
                                isTodaySelected && selectedBudgetMinutes > 0 ->
                                    "${formatWindowDuration(state.remainingDailyAllowanceMinutes)} left"
                                isTodaySelected && vaultUsedWithZeroScheduleToday ->
                                    "Protected now"
                                !isTodaySelected && selectedBudgetMinutes > 0 ->
                                    if (isPastSelected) "${formatWindowDuration(selectedRemainingMins)} unused"
                                    else "${formatWindowDuration(selectedBudgetMinutes)} planned"
                                !isTodaySelected && isPastSelected -> "Day settled"
                                else -> "Tap to schedule"
                            },
                            style = AccessMonoStyles.TelemetryMedium,
                            color = when {
                                selectedBudgetMinutes == 0 && !isStrictSelectedDay -> colors.taupe
                                scrollProgress >= 0.85f && (isStrictSelectedDay || selectedBudgetMinutes > 0) -> colors.terracotta
                                else -> colors.sageInk
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val isBudgetNearCap = (isStrictSelectedDay || selectedBudgetMinutes > 0) && scrollProgress >= 0.85f
                    SegmentedGaugeBar(
                        progress = scrollProgress,
                        activeColor = if (isBudgetNearCap) colors.terracotta else colors.espresso,
                        trackColor = colors.softSurface,
                        segments = 24,
                        height = 7.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Compact 2x2 High-Signal Grid — Row 1: Blocked & Streak
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .starkEntrance(3),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoCard(
                        onClick = {
                            AccessHapticEngine.tapLight()
                            onNavigateToShield()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bento_scrolls_blocked")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Blocked",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                            Text(
                                text = if (totalBlocked > 0) "+$totalBlocked" else "0",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        AnimatedCounterText(
                            targetValue = categoryBlocked,
                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 36.sp),
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        DottedEqualizerBars(
                            levels = equalizerLevels,
                            activeColor = if (isShortForm) colors.terracotta else colors.lavender,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp)
                        )
                    }

                    BentoCard(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bento_focus_streak"),
                        showDotMatrix = false,
                        showCornerBrackets = state.userState.currentStreak >= 1
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Streak",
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
                        Spacer(modifier = Modifier.height(8.dp))
                        AnimatedCounterText(
                            targetValue = state.userState.currentStreak,
                            suffix = "d",
                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 36.sp),
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "${state.userState.streakFreezes} freeze${if (state.userState.streakFreezes == 1) "" else "s"} ready",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe,
                            maxLines = 1
                        )
                    }
                }
            }

            // Compact 2x2 High-Signal Grid — Row 2: Time Vault & Recovery
            item {
                val nextLot = state.nextExpiringLot
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .starkEntrance(4),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoCard(
                        onClick = {
                            AccessHapticEngine.tapLight()
                            onNavigateToVault()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("bento_time_vault")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Time Vault",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                            Icon(
                                imageVector = Icons.Rounded.Savings,
                                contentDescription = "Time Vault",
                                tint = colors.terracotta,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        AnimatedCounterText(
                            targetValue = state.userState.vaultBalanceMinutes,
                            suffix = "m",
                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 36.sp),
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = when {
                                state.isStrictDayToday -> "Locked today"
                                nextLot != null -> "${nextLot.remainingMinutes}m exp ${formatExpiryCountdown(state.nextExpiryHoursLeft)}"
                                state.permanentRewardVaultMinutes > 0 -> "${state.permanentRewardVaultMinutes}m permanent"
                                else -> "7d banked roll"
                            },
                            style = AccessMonoStyles.TelemetrySmall,
                            color = if (nextLot != null && state.nextExpiryHoursLeft <= 24) colors.terracotta else colors.taupe,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    BentoCard(
                        onClick = {
                            AccessHapticEngine.tapLight()
                            onNavigateToNeural()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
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
                                text = "${dayRecord.urgeSpikes} urges",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = if (dayRecord.urgeSpikes >= 5) colors.terracotta else colors.sageInk
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        AnimatedCounterText(
                            targetValue = dayRecord.recoveryScore,
                            suffix = "%",
                            style = MaterialTheme.typography.displayMedium.copy(fontSize = 36.sp),
                            color = colors.espresso
                        )
                        Spacer(modifier = Modifier.height(10.dp))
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
    showCornerBrackets: Boolean = showDotMatrix,
    activeSheen: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val colors = AccessTokens.colors
    val interactionSource = remember { MutableInteractionSource() }
    val cardModifier = if (onClick != null) {
        modifier.tactilePressScale(interactionSource, pressedScale = 0.985f)
    } else {
        modifier
    }

    val cardBody: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .specularLightSweep(active = activeSheen)
                .then(
                    if (showCornerBrackets) {
                        Modifier.hudCornerBrackets(
                            color = if (showDotMatrix) colors.terracotta.copy(alpha = 0.42f) else colors.reticleTick,
                            inset = 5.dp,
                            cornerRadius = 24.dp
                        )
                    } else {
                        Modifier
                    }
                )
                .drawWithContent {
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

    val shape = RoundedCornerShape(24.dp)
    val borderColor = if (showDotMatrix) {
        colors.terracotta.copy(alpha = if (colors.isDark) 0.28f else 0.22f)
    } else {
        colors.hairline.copy(alpha = if (colors.isDark) 0.72f else 0.55f)
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            interactionSource = interactionSource,
            modifier = cardModifier.border(0.75.dp, borderColor, shape),
            shape = shape,
            color = colors.card,
            shadowElevation = 0.dp,
            content = cardBody
        )
    } else {
        Surface(
            modifier = cardModifier.border(0.75.dp, borderColor, shape),
            shape = shape,
            color = colors.card,
            shadowElevation = 0.dp,
            content = cardBody
        )
    }
}

@Composable
fun StatusDotLabel(
    label: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
    pulsing: Boolean = false
) {
    val colors = AccessTokens.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (pulsing) {
            PulsingStatusBeacon(
                color = dotColor,
                size = 7.dp
            )
        } else {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
        Text(
            text = label,
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.espresso
        )
    }
}
