package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import com.example.neural.EmergingSurgeItem
import com.example.neural.FeatureAttribution
import com.example.neural.HourLiveStatus
import com.example.neural.HourlyCurvePoint
import com.example.neural.NeuralUiState
import com.example.neural.PatternHourlyEngine
import com.example.neural.VoiceIntensity
import com.example.neural.VoiceMessage
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.service.UsageStatsTracker
import com.example.ui.components.AccessSecondaryPillButton
import com.example.ui.components.AccessSegmentedControl
import com.example.ui.components.AccessTopBar
import com.example.ui.components.AnimatedCounterText
import com.example.ui.components.NeuralTelemetryHorizonHero
import com.example.ui.components.SegmentedGaugeBar
import com.example.ui.components.SettingsGearButton
import com.example.ui.components.starkEntrance
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class NeuralSectionTab(val label: String) {
    OVERVIEW("Overview"),
    PATTERNS("Patterns"),
    LOG("Log")
}

@Composable
fun NeuralEngineScreen(
    neuralState: NeuralUiState,
    usageAccessEnabled: Boolean,
    onQuickCheckIn: (
        targetPackage: String,
        targetName: String,
        trigger: NeuralTrigger,
        outcome: NeuralOutcome,
        durationSeconds: Int,
        intensity: Int,
        note: String
    ) -> Unit,
    onDeleteEvent: (String) -> Unit,
    onOpenSettings: () -> Unit,
    voiceIntensity: VoiceIntensity = VoiceIntensity.FULL,
    voicePreview: VoiceMessage? = null,
    voiceBanditSummary: String = "Learning what actually gets you off scrolling",
    onSelectVoiceIntensity: (VoiceIntensity) -> Unit = {},
    onNextVoicePreview: () -> Unit = {},
    onRateVoice: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val context = LocalContext.current
    var activeTab by rememberSaveable { mutableStateOf(NeuralSectionTab.OVERVIEW) }
    var showCheckInSheet by remember { mutableStateOf(false) }

    val riskColor = when {
        neuralState.currentRiskPercent >= (neuralState.sensitivityThreshold * 100f) -> colors.terracotta
        neuralState.currentRiskPercent >= 40 -> colors.copper
        else -> colors.sage
    }
    val stageColor = when {
        neuralState.autoGuardPausedByUser -> colors.taupe
        neuralState.maturityStage == NeuralMaturityStage.READY -> colors.sageInk
        neuralState.maturityStage == NeuralMaturityStage.CALIBRATING -> colors.copper
        else -> colors.lavenderInk
    }

    val isActivelyLearning = neuralState.isTraining || neuralState.isBootstrapping
    val learningPulseAlpha = if (isActivelyLearning) {
        val pulseTransition = rememberInfiniteTransition(label = "neural_learning_pulse")
        val animated by pulseTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "neural_pulse_alpha"
        )
        animated
    } else {
        1f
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
            // Unified Header
            item {
                AccessTopBar(
                    title = "Neural",
                    subtitle = "V3 MULTI-HEAD • ${neuralState.eventCount} SIGNALS",
                    trailing = {
                        AccessSecondaryPillButton(
                            text = "Check-In",
                            icon = Icons.Rounded.Add,
                            onClick = { showCheckInSheet = true },
                            testTag = "neural_quick_checkin_button"
                        )
                        SettingsGearButton(onClick = onOpenSettings)
                    }
                )
            }

            // Airy Hero Risk Readout + Current-Hour Numerical Comparison + Sliding Segment Switcher
            item {
                val currentSnap = neuralState.currentHourSnapshot
                val currentHourLabel = PatternHourlyEngine.formatHourShort(
                    currentSnap?.hour ?: Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                )
                val statusColor = when (neuralState.currentHourStatus) {
                    HourLiveStatus.OUT_OF_PATTERN_SURGE,
                    HourLiveStatus.ACTIVE_HOUR_SURGE -> colors.terracotta
                    HourLiveStatus.IN_PATTERN -> colors.copper
                    HourLiveStatus.BELOW_PATTERN -> colors.sageInk
                    HourLiveStatus.CALIBRATING -> colors.lavenderInk
                }
                val statusPillText = when (neuralState.currentHourStatus) {
                    HourLiveStatus.CALIBRATING -> "CALIBRATING • DAY ${neuralState.activeDaysObserved.coerceAtLeast(0)}/2"
                    HourLiveStatus.BELOW_PATTERN -> if (currentSnap?.isPatternActive == true) "BELOW PATTERN" else "QUIET HOUR"
                    HourLiveStatus.IN_PATTERN -> "WITHIN PATTERN"
                    HourLiveStatus.OUT_OF_PATTERN_SURGE -> {
                        val days = ((currentSnap?.surgeDaysCount ?: 0) + if (neuralState.currentLiveCount > 0) 1 else 0)
                            .coerceIn(1, PatternHourlyEngine.PROMOTION_REQUIRED_DAYS)
                        "OUT-OF-PATTERN SURGE • DAY $days/3"
                    }
                    HourLiveStatus.ACTIVE_HOUR_SURGE -> {
                        val days = ((currentSnap?.escalationDaysCount ?: 0) + if (neuralState.currentLiveCount > 0) 1 else 0)
                            .coerceIn(1, PatternHourlyEngine.ESCALATION_REQUIRED_DAYS)
                        "ACTIVE-HOUR SURGE • DAY $days/3"
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp)
                        .starkEntrance(0),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val baseRateText = PatternHourlyEngine.formatRate(neuralState.currentBaseCount)
                    val liveCount = neuralState.currentLiveCount
                    val deltaPct = neuralState.currentLiveDeltaPercent
                    val liveUnit = if (liveCount == 1) "urge" else "urges"

                    NeuralTelemetryHorizonHero(
                        riskPercent = neuralState.currentRiskPercent,
                        thresholdFraction = neuralState.sensitivityThreshold,
                        accentColor = riskColor,
                        hourLabel = currentHourLabel,
                        baseSummaryText = "Base $baseRateText/hr (${neuralState.currentBaselinePercent}%) • Now: $liveCount $liveUnit (+${deltaPct}%)",
                        isCalibrating = isActivelyLearning,
                        modifier = Modifier.testTag("neural_hero_risk")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Semantic HourLiveStatus + Context badge side-by-side cleanly
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(statusColor.copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("neural_hour_status_pill")
                        ) {
                            Text(
                                text = statusPillText,
                                style = AccessMonoStyles.TelemetrySmall,
                                color = statusColor
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.card)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("neural_auto_context_pill")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (neuralState.liveContext.isCharging) {
                                        Icons.Rounded.BatteryChargingFull
                                    } else {
                                        Icons.Rounded.Sensors
                                    },
                                    contentDescription = "Auto-detected behavioral context",
                                    tint = colors.lavenderInk,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = buildString {
                                        append(neuralState.activeContextState.shortLabel)
                                        if (neuralState.liveContext.isCharging &&
                                            neuralState.activeContextState != NeuralContextState.LATE_NIGHT_CHARGING
                                        ) {
                                            append(" • Charging")
                                        }
                                    },
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = colors.espresso,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.alpha(if (isActivelyLearning) learningPulseAlpha else 1f)
                    ) {
                        StatusDotLabel(
                            label = neuralState.autonomousStatusLabel,
                            dotColor = stageColor,
                            pulsing = !neuralState.autoGuardPausedByUser
                        )
                        Text("•", color = colors.stone)
                        Text(
                            text = if (!neuralState.autoGuardPausedByUser) "Auto-Guard On" else "Paused",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = if (!neuralState.autoGuardPausedByUser) {
                                colors.terracotta
                            } else {
                                colors.taupe
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val tabs = NeuralSectionTab.entries
                    AccessSegmentedControl(
                        items = tabs.map { tab ->
                            if (tab == NeuralSectionTab.LOG && neuralState.recentEvents.isNotEmpty()) {
                                "${tab.label} (${neuralState.recentEvents.size})"
                            } else {
                                tab.label
                            }
                        },
                        selectedIndex = tabs.indexOf(activeTab).coerceAtLeast(0),
                        onSelect = { idx -> activeTab = tabs[idx] },
                        testTagForIndex = { idx -> "neural_tab_${tabs[idx].name.lowercase()}" }
                    )
                }
            }

            when (activeTab) {
                NeuralSectionTab.OVERVIEW -> {
                    if (!usageAccessEnabled && !neuralState.bootstrapCompleted) {
                        item(key = "neural_bootstrap_card") {
                            Box(modifier = Modifier.starkEntrance(0)) {
                                UsageBootstrapCalloutCard(
                                    onGrantUsageAccess = { UsageStatsTracker.openUsageAccessSettings(context) }
                                )
                            }
                        }
                    }

                    // Card 1: Interactive 24h Urge Forecast with isolated current-hour live stem
                    item(key = "neural_curve_card") {
                        HourlyRiskCurveCard(
                            hourlyCurve = neuralState.hourlyRiskCurve,
                            curvePoints = neuralState.hourlyCurvePoints,
                            threshold = neuralState.sensitivityThreshold
                        )
                    }

                    // Card 2: Unified Live Guard & Context Card
                    item(key = "neural_guard_card") {
                        UnifiedGuardContextCard(
                            neuralState = neuralState,
                            stageColor = stageColor,
                            onOpenSettings = onOpenSettings
                        )
                    }

                    // Card 3: Tier-1 Friend Voice & Live Roast Lab
                    item(key = "neural_friend_voice_card") {
                        FriendVoiceLabCard(
                            intensity = voiceIntensity,
                            preview = voicePreview,
                            banditSummary = voiceBanditSummary,
                            onSelectIntensity = onSelectVoiceIntensity,
                            onNextPreview = onNextVoicePreview,
                            onRate = onRateVoice
                        )
                    }
                }

                NeuralSectionTab.PATTERNS -> {
                    item(key = "neural_summary_strip") {
                        Box(modifier = Modifier.starkEntrance(0)) {
                            TelemetrySummaryStrip(events = neuralState.recentEvents)
                        }
                    }

                    item(key = "neural_surges_card") {
                        Box(modifier = Modifier.starkEntrance(1)) {
                            EmergingSurgesCard(surges = neuralState.emergingSurges)
                        }
                    }

                    item(key = "neural_insights_card") {
                        Box(modifier = Modifier.starkEntrance(2)) {
                            LearnedInsightsCard(
                                insights = neuralState.insights,
                                attributions = neuralState.featureAttributions
                            )
                        }
                    }

                    item(key = "neural_vuln_card") {
                        Box(modifier = Modifier.starkEntrance(3)) {
                            VulnerabilityBreakdownCard(events = neuralState.recentEvents)
                        }
                    }
                }

                NeuralSectionTab.LOG -> {
                    if (neuralState.recentEvents.isEmpty()) {
                        item {
                            BentoCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .starkEntrance(1)
            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Listening quietly in the background",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.espresso
                                    )
                                    Text(
                                        text = "Urge spikes, resisted exits, and clean focus hours are logged automatically.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.taupe
                                    )
                                    AccessSecondaryPillButton(
                                        text = "Quick Check-In",
                                        active = true,
                                        onClick = { showCheckInSheet = true }
                                    )
                                }
                            }
                        }
                    } else {
                        items(neuralState.recentEvents.take(40), key = { it.id }) { event ->
                            UrgeEventRow(
                                event = event,
                                onDelete = { onDeleteEvent(event.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCheckInSheet) {
        QuickCheckInSheet(
            liveContext = neuralState.liveContext,
            onDismiss = { showCheckInSheet = false },
            onSave = { pkg, name, trigger, outcome, durSec, intensity, note ->
                onQuickCheckIn(pkg, name, trigger, outcome, durSec, intensity, note)
                showCheckInSheet = false
            }
        )
    }
}

@Composable
private fun UsageBootstrapCalloutCard(
    onGrantUsageAccess: () -> Unit
) {
    val colors = AccessTokens.colors
    BentoCard(
        onClick = {
            AccessHapticEngine.tapLight()
            onGrantUsageAccess()
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("neural_bootstrap_usage_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.lavender.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.QueryStats,
                    contentDescription = "Instant 7-day calibration",
                    tint = colors.lavenderInk,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Calibrate from 7-Day History",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso
                )
                Text(
                    text = "Grant Usage Access for instant rhythm baseline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )
            }
            AccessSecondaryPillButton(
                text = "Enable",
                active = true,
                onClick = onGrantUsageAccess
            )
        }
    }
}

@Composable
private fun HourlyRiskCurveCard(
    hourlyCurve: List<Float>,
    curvePoints: List<HourlyCurvePoint>,
    threshold: Float
) {
    val colors = AccessTokens.colors
    val currentHour = curvePoints.firstOrNull { it.isCurrentHour }?.hour
        ?: remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    var selectedHour by remember { mutableIntStateOf(currentHour) }

    val hasRichPoints = curvePoints.size == 24
    val baselineFloats = remember(curvePoints, hourlyCurve) {
        if (hasRichPoints) {
            curvePoints.map { (it.baselinePercent / 100f).coerceIn(0f, 1f) }
        } else if (hourlyCurve.size == 24) {
            hourlyCurve
        } else {
            List(24) { 0.06f }
        }
    }
    val selectedPoint = if (hasRichPoints) curvePoints[selectedHour] else null
    val selectedDisplayPct = selectedPoint?.displayPercent
        ?: ((baselineFloats.getOrElse(selectedHour) { 0.06f }) * 100f).roundToInt()
    val thresholdPct = (threshold * 100f).roundToInt()

    fun scrubToHour(idx: Int) {
        if (idx != selectedHour) {
            selectedHour = idx
            AccessHapticEngine.dialDetent(idx / 23f)
            AccessSoundEngine.playDialTick(0.25f + (idx / 23f) * 0.55f)
        }
    }

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "24-Hour Learned Pattern",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.espresso
                )
                val subtitle = if (selectedPoint != null) {
                    val baseRate = PatternHourlyEngine.formatRate(selectedPoint.baseCount)
                    val ctxText = selectedPoint.dominantContext?.shortLabel?.let { " • $it" } ?: ""
                    if (selectedPoint.isCurrentHour && selectedPoint.liveCount > 0) {
                        "Base $baseRate/hr (${selectedPoint.baselinePercent}%) • Now ${selectedPoint.liveCount} (+${selectedPoint.liveDeltaPercent}%)"
                    } else if (selectedPoint.isPatternActive) {
                        "Learned base $baseRate/hr$ctxText"
                    } else if (selectedPoint.surgeCandidateDays > 0) {
                        "Quiet base (6%) • Surge ${selectedPoint.surgeCandidateDays}/3d"
                    } else {
                        "Quiet hour • Resting floor 6%"
                    }
                } else {
                    "Scrub hours • Alert threshold $thresholdPct%"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (selectedDisplayPct >= thresholdPct) {
                            colors.terracotta.copy(alpha = 0.16f)
                        } else {
                            colors.softSurface
                        }
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "${PatternHourlyEngine.formatHourShort(selectedHour)} • $selectedDisplayPct%",
                    style = AccessMonoStyles.TelemetryMedium,
                    color = if (selectedDisplayPct >= thresholdPct) colors.terracotta else colors.espresso
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        val baselineLineColor = colors.lavender
        val liveAccentColor = colors.terracotta
        val fillTop = colors.lavender.copy(alpha = 0.24f)
        val fillBottom = Color.Transparent
        val markerRing = colors.card
        val gridColor = colors.stone.copy(alpha = 0.18f)
        val thresholdColor = colors.taupe.copy(alpha = 0.55f)

        Box(modifier = Modifier.fillMaxWidth()) {
            // Subtle Y-axis reference labels tucked left so flat quiet days still read as an instrument
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .height(152.dp)
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text("100", style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 9.sp), color = colors.taupe.copy(alpha = 0.72f))
                Text("50", style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 9.sp), color = colors.taupe.copy(alpha = 0.72f))
                Text("0%", style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 9.sp), color = colors.taupe.copy(alpha = 0.72f))
            }

            // Explicit threshold pill tucked right at threshold height on the left/right
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = ((1f - threshold.coerceIn(0.15f, 0.90f)) * 124f).dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.terracotta.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "THR $thresholdPct%",
                    style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 9.sp),
                    color = colors.terracotta
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 26.dp)
                    .height(152.dp)
                    .pointerInput(baselineFloats) {
                        detectTapGestures { offset ->
                            val idx = ((offset.x / size.width.coerceAtLeast(1)) * 23f)
                                .roundToInt()
                                .coerceIn(0, 23)
                            scrubToHour(idx)
                        }
                    }
                    .pointerInput(baselineFloats) {
                        detectHorizontalDragGestures { change, _ ->
                            val idx = ((change.position.x / size.width.coerceAtLeast(1)) * 23f)
                                .roundToInt()
                                .coerceIn(0, 23)
                            scrubToHour(idx)
                        }
                    }
            ) {
            val w = size.width
            val h = size.height
            val topPad = 14.dp.toPx()
            val bottomPad = 12.dp.toPx()
            val usableH = (h - topPad - bottomPad).coerceAtLeast(1f)

            listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                val y = topPad + usableH * (1f - frac)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            val threshY = topPad + usableH * (1f - threshold.coerceIn(0f, 1f))
            drawLine(
                color = thresholdColor,
                start = Offset(0f, threshY),
                end = Offset(w, threshY),
                strokeWidth = 1.25.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
            )

            // Plot pure learned baseline across all 24 hours (no neighbor bleed)
            val baseCoords = baselineFloats.mapIndexed { idx, risk ->
                val x = (idx / 23f) * w
                val y = topPad + usableH * (1f - risk.coerceIn(0f, 1f))
                Offset(x, y)
            }

            val linePath = Path().apply {
                moveTo(baseCoords.first().x, baseCoords.first().y)
                for (i in 0 until baseCoords.lastIndex) {
                    val p0 = baseCoords[i]
                    val p1 = baseCoords[i + 1]
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
            }

            val areaPath = Path().apply {
                addPath(linePath)
                lineTo(baseCoords.last().x, h - bottomPad)
                lineTo(baseCoords.first().x, h - bottomPad)
                close()
            }

            drawPath(
                path = areaPath,
                brush = Brush.verticalGradient(listOf(fillTop, fillBottom))
            )
            drawPath(
                path = linePath,
                color = baselineLineColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )

            // Draw isolated live stem strictly at currentHour when liveDeltaPercent > 0
            val nowPt = if (hasRichPoints) curvePoints[currentHour] else null
            if (nowPt != null) {
                val baseOffset = baseCoords[currentHour]
                val liveY = topPad + usableH * (1f - (nowPt.displayPercent / 100f).coerceIn(0f, 1f))
                val liveOffset = Offset(baseOffset.x, liveY)
                if (nowPt.liveDeltaPercent > 0) {
                    drawLine(
                        color = liveAccentColor,
                        start = baseOffset,
                        end = liveOffset,
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(color = liveAccentColor.copy(alpha = 0.22f), radius = 9.dp.toPx(), center = liveOffset)
                    drawCircle(color = markerRing, radius = 5.5.dp.toPx(), center = liveOffset)
                    drawCircle(color = liveAccentColor, radius = 3.5.dp.toPx(), center = liveOffset)
                }
            }

            // Selected scrub indicator
            val selBasePt = baseCoords[selectedHour]
            val selDisplayY = if (selectedPoint != null && selectedPoint.isCurrentHour && selectedPoint.liveDeltaPercent > 0) {
                topPad + usableH * (1f - (selectedPoint.displayPercent / 100f).coerceIn(0f, 1f))
            } else {
                selBasePt.y
            }
            val selPt = Offset(selBasePt.x, selDisplayY)
            val selDotColor = if (selectedPoint?.isCurrentHour == true && selectedPoint.liveDeltaPercent > 0) {
                liveAccentColor
            } else {
                baselineLineColor
            }
            drawLine(
                color = selDotColor.copy(alpha = 0.35f),
                start = Offset(selPt.x, topPad),
                end = Offset(selPt.x, h - bottomPad),
                strokeWidth = 1.dp.toPx()
            )
            drawCircle(color = markerRing, radius = 6.dp.toPx(), center = selPt)
            drawCircle(color = selDotColor, radius = 4.dp.toPx(), center = selPt)
        }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("12 AM", "6 AM", "12 PM", "6 PM", "11 PM").forEach { label ->
                Text(
                    text = label,
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
            }
        }
    }
}

@Composable
private fun UnifiedGuardContextCard(
    neuralState: NeuralUiState,
    stageColor: Color,
    onOpenSettings: () -> Unit
) {
    val colors = AccessTokens.colors
    val animatedProgress by animateFloatAsState(
        targetValue = neuralState.maturityProgress,
        animationSpec = spring(),
        label = "neural_maturity_progress"
    )

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .starkEntrance(2),
        showDotMatrix = neuralState.isEffectivelyArmed,
        showCornerBrackets = true,
        activeSheen = neuralState.isEffectivelyArmed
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
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(stageColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = "Autonomous protection status",
                        tint = stageColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = when {
                            neuralState.autoGuardPausedByUser -> "Auto-Guard Paused"
                            neuralState.isCalibratingBaseline -> "Calibrating Hourly Rhythm"
                            neuralState.isReady -> "Hourly Pattern Guard Armed"
                            else -> "Learning Clock-Hour Counts"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                    Text(
                        text = when {
                            neuralState.autoGuardPausedByUser -> "Hourly consolidation continues quietly"
                            neuralState.isCalibratingBaseline -> "Day ${neuralState.activeDaysObserved.coerceAtLeast(0)} of 2 • Baselines update at hour rollover"
                            neuralState.isReady -> "Top priority • Always pauses high-urge Reels & Shorts, even during Vault time"
                            else -> "Quarantines one-off spikes until 3 separate days"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.taupe,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        SegmentedGaugeBar(
            progress = animatedProgress,
            activeColor = stageColor,
            trackColor = colors.softSurface,
            segments = 24,
            height = 7.dp,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "AUC 0.915 OOD" to colors.lavenderInk,
                "PRE-SPIKE GUARD" to colors.terracotta,
                "EARNED BREAK READY" to colors.sageInk
            ).forEach { (chipLabel, chipTint) ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(chipTint.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = chipLabel,
                        style = AccessMonoStyles.TelemetrySmall,
                        color = chipTint
                    )
                }
            }
        }

        if (neuralState.liveContext.signalBadges.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = colors.stone.copy(alpha = 0.14f))
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                neuralState.liveContext.signalBadges.forEach { badge ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.softSurface)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = badge,
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.espresso
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val activeHours = neuralState.hourlyCurvePoints.count { it.isPatternActive }
            Text(
                text = if (activeHours > 0) {
                    "$activeHours peak hour${if (activeHours == 1) "" else "s"} • 14d rolling memory • Zero-GPS"
                } else {
                    "Zero-GPS • Per-hour consolidation"
                },
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            AccessSecondaryPillButton(
                text = if (neuralState.autoGuardPausedByUser) "Resume" else "Controls",
                containerColor = colors.softSurface,
                contentColor = colors.espresso,
                onClick = onOpenSettings,
                testTag = "neural_settings_shortcut"
            )
        }
    }
}

@Composable
private fun TelemetrySummaryStrip(events: List<UrgeTelemetryEvent>) {
    val durations = events.map { it.sessionDurationSeconds }.filter { it in 1..3599 }
    val avgDurationMin = if (durations.isNotEmpty()) (durations.average() / 60.0).roundToInt() else 0

    val gaps = events.map { it.gapMinutes }.filter { it > 0f }.sorted()
    val medianGapMin = if (gaps.isNotEmpty()) gaps[gaps.size / 2].roundToInt() else 0
    val fastestLoopMin = events
        .filter { it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name }
        .map { it.gapMinutes }
        .filter { it > 0f }
        .minOrNull()?.roundToInt() ?: 0

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CompactStatBento(
            label = "AVG VISIT",
            value = "${avgDurationMin}m",
            modifier = Modifier.weight(1f)
        )
        CompactStatBento(
            label = "MEDIAN GAP",
            value = "${medianGapMin}m",
            modifier = Modifier.weight(1f)
        )
        CompactStatBento(
            label = "FAST LOOP",
            value = "${fastestLoopMin}m",
            accent = fastestLoopMin in 1..20,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CompactStatBento(
    label: String,
    value: String,
    accent: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    BentoCard(modifier = modifier) {
        Text(
            text = label,
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.taupe
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            color = if (accent) colors.terracotta else colors.espresso
        )
    }
}

@Composable
private fun EmergingSurgesCard(surges: List<EmergingSurgeItem>) {
    val colors = AccessTokens.colors
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "EMERGING SURGES (14D WINDOW)",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            Text(
                text = "${surges.size} TRACKED",
                style = AccessMonoStyles.TelemetrySmall,
                color = if (surges.isNotEmpty()) colors.terracotta else colors.sageInk
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        if (surges.isEmpty()) {
            Text(
                text = "No out-of-pattern surges pending. One-off spikes stay quarantined until they repeat across 3 separate days in the same clock hour.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.taupe
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                surges.take(5).forEach { surge ->
                    val kindLabel = if (surge.isEscalation) "Escalation" else "New Window"
                    val ctxText = surge.dominantContext?.shortLabel?.let { " • $it" } ?: ""
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${PatternHourlyEngine.formatHourShort(surge.hour)} • $kindLabel",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "~${PatternHourlyEngine.formatRate(surge.averageCount)} urges/hr$ctxText",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.terracotta.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "DAY ${surge.distinctDays}/${surge.requiredDays}",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.terracotta
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LearnedInsightsCard(
    insights: List<String>,
    attributions: List<FeatureAttribution>
) {
    val colors = AccessTokens.colors
    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = "Auto-discovered patterns",
                tint = colors.lavenderInk,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = "DISCOVERED PATTERNS",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
        }

        if (attributions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                attributions.forEach { attr ->
                    val isIncrease = attr.direction == "increases"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                (if (isIncrease) colors.terracotta else colors.sage).copy(alpha = 0.14f)
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "${attr.featureName} ${if (isIncrease) "+" else "-"}${attr.deltaPercent.roundToInt()}%",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = if (isIncrease) colors.terracotta else colors.sageInk
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val list = insights.ifEmpty {
            listOf("Learning quietly from your phone rhythm to surface personal urge triggers.")
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            list.forEach { insight ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(24.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.lavender)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = insight,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.espresso
                    )
                }
            }
        }
    }
}

@Composable
private fun VulnerabilityBreakdownCard(events: List<UrgeTelemetryEvent>) {
    val colors = AccessTokens.colors
    val urgeEvents = events.filter {
        it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
    }

    val contextCounts = urgeEvents
        .groupingBy { it.contextState }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(3)

    val triggerCounts = events
        .filter { it.trigger != NeuralTrigger.AUTO_SIGNAL.name }
        .groupingBy { it.trigger }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(3)

    val platformCounts = urgeEvents
        .filter { it.targetDisplayName.isNotBlank() }
        .groupingBy { it.targetDisplayName }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(3)

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "VULNERABILITY BREAKDOWN",
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.taupe
        )
        Spacer(modifier = Modifier.height(10.dp))

        if (contextCounts.isEmpty() && triggerCounts.isEmpty() && platformCounts.isEmpty()) {
            Text(
                text = "Your highest-risk behavioral states and apps appear here as signals build.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.taupe
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (contextCounts.isNotEmpty()) {
                    BreakdownGroup(
                        title = "CONTEXT STATES",
                        rows = contextCounts.map { (key, count) ->
                            val label = NeuralContextState.entries.firstOrNull { it.name == key }?.label ?: key
                            label to count
                        },
                        barColor = colors.terracotta
                    )
                }
                if (platformCounts.isNotEmpty()) {
                    val total = urgeEvents.size.coerceAtLeast(1)
                    BreakdownGroup(
                        title = "PLATFORMS",
                        rows = platformCounts.map { (platform, count) ->
                            "$platform (${(count * 100) / total}%)" to count
                        },
                        barColor = colors.copper
                    )
                }
                if (triggerCounts.isNotEmpty()) {
                    BreakdownGroup(
                        title = "CHECK-IN MOODS",
                        rows = triggerCounts.map { (key, count) ->
                            val label = NeuralTrigger.entries.firstOrNull { it.name == key }?.label ?: key
                            label to count
                        },
                        barColor = colors.lavender
                    )
                }
            }
        }
    }
}

@Composable
private fun BreakdownGroup(
    title: String,
    rows: List<Pair<String, Int>>,
    barColor: Color
) {
    val colors = AccessTokens.colors
    val maxVal = rows.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.taupe
        )
        rows.forEach { (label, count) ->
            val fraction = (count.toFloat() / maxVal.toFloat()).coerceIn(0.08f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.espresso
                    )
                    Text(
                        text = "$count",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.softSurface)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(barColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun UrgeEventRow(
    event: UrgeTelemetryEvent,
    onDelete: () -> Unit
) {
    val colors = AccessTokens.colors
    val timeFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }
    val outcomeEnum = NeuralOutcome.entries.firstOrNull { it.name == event.outcome } ?: NeuralOutcome.SCROLLED
    val contextEnum = NeuralContextState.entries.firstOrNull { it.name == event.contextState }
        ?: NeuralContextState.MIDDAY_BREAK
    val sourceEnum = NeuralEventSource.entries.firstOrNull { it.name == event.source }
        ?: NeuralEventSource.AUTO_BACKGROUND
    val triggerEnum = NeuralTrigger.entries.firstOrNull { it.name == event.trigger }
    val badgeColor = if (outcomeEnum.isPositiveUrge) colors.terracotta else colors.sageInk

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.card,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("neural_event_${event.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = event.targetDisplayName.ifBlank { "Calm Window" },
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.espresso,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(badgeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = outcomeEnum.label.uppercase(Locale.US),
                                style = AccessMonoStyles.TelemetrySmall,
                                color = badgeColor
                            )
                        }
                        val patternBadge: Pair<String, Color>? = when (event.patternStatus) {
                            HourLiveStatus.OUT_OF_PATTERN_SURGE.name -> "SURGE" to colors.terracotta
                            HourLiveStatus.ACTIVE_HOUR_SURGE.name -> "ACTIVE SURGE" to colors.terracotta
                            HourLiveStatus.IN_PATTERN.name -> "IN PATTERN" to colors.lavenderInk
                            HourLiveStatus.CALIBRATING.name -> "CALIBRATING" to colors.lavenderInk
                            "DEDUP_MERGED" -> "MERGED 5M" to colors.sageInk
                            else -> if (event.isOutOfPattern) "SURGE" to colors.terracotta else null
                        }
                        if (patternBadge != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(patternBadge.second.copy(alpha = 0.12f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = patternBadge.first,
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = patternBadge.second
                                )
                            }
                        }
                    }
                    val moodSuffix = if (triggerEnum != null && triggerEnum != NeuralTrigger.AUTO_SIGNAL) {
                        " • ${triggerEnum.label}"
                    } else {
                        ""
                    }
                    Text(
                        text = "${timeFmt.format(Date(event.timestampMs))} • ${contextEnum.shortLabel} • ${sourceEnum.label}$moodSuffix",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete signal",
                    tint = colors.stone,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FriendVoiceLabCard(
    intensity: VoiceIntensity,
    preview: VoiceMessage?,
    banditSummary: String,
    onSelectIntensity: (VoiceIntensity) -> Unit,
    onNextPreview: () -> Unit,
    onRate: (Boolean) -> Unit
) {
    val colors = AccessTokens.colors
    val intensities = VoiceIntensity.entries

    BentoCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("neural_friend_voice_card"),
        showCornerBrackets = true
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FRIEND VOICE • TIER 1 NLP",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.terracotta
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Playful roasts & sarcastic props",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso
                )
            }
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.terracotta,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = banditSummary,
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.taupe
        )

        Spacer(modifier = Modifier.height(12.dp))

        AccessSegmentedControl(
            items = intensities.map { it.label },
            selectedIndex = intensities.indexOf(intensity).coerceAtLeast(0),
            onSelect = { idx -> onSelectIntensity(intensities[idx]) },
            testTagForIndex = { idx -> "voice_intensity_${intensities[idx].name.lowercase()}" }
        )

        if (intensity != VoiceIntensity.OFF) {
            Spacer(modifier = Modifier.height(14.dp))

            if (preview != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.softSurface)
                        .padding(14.dp)
                ) {
                    Text(
                        text = preview.badgeTag,
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.terracotta
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = preview.headline,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.espresso
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = preview.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.taupe
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AccessSecondaryPillButton(
                        text = "Hits home",
                        active = true,
                        onClick = { onRate(true) },
                        modifier = Modifier.weight(1f),
                        testTag = "voice_rate_like"
                    )
                    AccessSecondaryPillButton(
                        text = "Too much",
                        containerColor = colors.softSurface,
                        contentColor = colors.espresso,
                        onClick = { onRate(false) },
                        modifier = Modifier.weight(1f),
                        testTag = "voice_rate_dislike"
                    )
                }
            } else {
                AccessSecondaryPillButton(
                    text = "Test Roast / Preview Line",
                    icon = Icons.Rounded.AutoAwesome,
                    containerColor = colors.matteBlack,
                    contentColor = colors.onMatteBlack,
                    onClick = onNextPreview,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "voice_preview_button"
                )
            }
        }
    }
}
