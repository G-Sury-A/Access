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
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import com.example.neural.FeatureAttribution
import com.example.neural.LiveDeviceContext
import com.example.neural.NeuralUiState
import com.example.service.UsageStatsTracker
import com.example.ui.components.SettingsGearButton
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
    strictModeActive: Boolean,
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
        neuralState.maturityStage == NeuralMaturityStage.READY -> colors.sage
        neuralState.maturityStage == NeuralMaturityStage.CALIBRATING -> colors.copper
        else -> colors.lavender
    }

    val pulseTransition = rememberInfiniteTransition(label = "neural_learning_pulse")
    val learningPulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "neural_pulse_alpha"
    )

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
            // Minimal Top Bar with optional compact + Check-In pill & Settings Gear
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Neural",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.espresso
                        )
                        Text(
                            text = "AUTONOMOUS ON-DEVICE • ${neuralState.eventCount} SIGNALS",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { showCheckInSheet = true },
                            shape = RoundedCornerShape(999.dp),
                            color = colors.card,
                            modifier = Modifier.testTag("neural_quick_checkin_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Optional quick check-in",
                                    tint = colors.espresso,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Check-In",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.espresso
                                )
                            }
                        }

                        SettingsGearButton(onClick = onOpenSettings)
                    }
                }
            }

            // Zero-Chrome Floating Autonomous Hero directly on the matte canvas
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "LIVE URGE RISK",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${neuralState.currentRiskPercent}%",
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 64.sp),
                        color = riskColor,
                        modifier = Modifier.testTag("neural_hero_risk")
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    // Auto-detected zero-GPS context badge
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.card)
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                            .testTag("neural_auto_context_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = if (neuralState.liveContext.isCharging) {
                                    Icons.Rounded.BatteryChargingFull
                                } else {
                                    Icons.Rounded.Sensors
                                },
                                contentDescription = "Auto-detected behavioral context",
                                tint = colors.lavender,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = buildString {
                                    append(neuralState.activeContextState.label)
                                    if (neuralState.liveContext.isCharging &&
                                        neuralState.activeContextState != NeuralContextState.LATE_NIGHT_CHARGING
                                    ) {
                                        append(" • Charging")
                                    }
                                },
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.espresso
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Autonomous self-learning status line (read-only)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.alpha(
                            if (neuralState.isTraining || neuralState.isBootstrapping) learningPulseAlpha else 1f
                        )
                    ) {
                        StatusDotLabel(
                            label = neuralState.autonomousStatusLabel,
                            dotColor = stageColor
                        )
                        Text("•", color = colors.stone)
                        Text(
                            text = neuralState.interventionMode,
                            style = AccessMonoStyles.TelemetrySmall,
                            color = if (strictModeActive && !neuralState.autoGuardPausedByUser) {
                                colors.terracotta
                            } else {
                                colors.taupe
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    NeuralSegmentSwitcher(
                        selected = activeTab,
                        logCount = neuralState.recentEvents.size,
                        onSelect = { activeTab = it }
                    )
                }
            }

            when (activeTab) {
                NeuralSectionTab.OVERVIEW -> {
                    if (!usageAccessEnabled && !neuralState.bootstrapCompleted) {
                        item {
                            UsageBootstrapCalloutCard(
                                onGrantUsageAccess = { UsageStatsTracker.openUsageAccessSettings(context) }
                            )
                        }
                    }

                    item {
                        HourlyRiskCurveCard(
                            hourlyCurve = neuralState.hourlyRiskCurve,
                            threshold = neuralState.sensitivityThreshold
                        )
                    }

                    item {
                        LiveSignalsReadoutCard(
                            liveContext = neuralState.liveContext
                        )
                    }

                    item {
                        AutonomousHealthCard(
                            neuralState = neuralState,
                            strictModeActive = strictModeActive,
                            stageColor = stageColor,
                            onOpenSettings = onOpenSettings
                        )
                    }
                }

                NeuralSectionTab.PATTERNS -> {
                    item {
                        TelemetrySummaryStrip(events = neuralState.recentEvents)
                    }

                    item {
                        LearnedInsightsCard(
                            insights = neuralState.insights,
                            attributions = neuralState.featureAttributions
                        )
                    }

                    item {
                        VulnerabilityBreakdownCard(events = neuralState.recentEvents)
                    }
                }

                NeuralSectionTab.LOG -> {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "PASSIVE & CHECK-IN TELEMETRY",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.taupe
                            )
                            Text(
                                text = "${neuralState.recentEvents.size} SIGNALS",
                                style = AccessMonoStyles.TelemetrySmall,
                                color = colors.taupe
                            )
                        }
                    }

                    if (neuralState.recentEvents.isEmpty()) {
                        item {
                            BentoCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Listening quietly in the background",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.espresso
                                    )
                                    Text(
                                        text = "Access automatically captures urge spikes, resisted exits, and clean focus hours. Optional check-ins are always welcome.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.taupe
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Surface(
                                        onClick = { showCheckInSheet = true },
                                        shape = RoundedCornerShape(999.dp),
                                        color = colors.matteBlack
                                    ) {
                                        Text(
                                            text = "Optional Quick Check-In",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.onMatteBlack,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                        )
                                    }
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
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onGrantUsageAccess)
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
                    tint = colors.lavender,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Jump-Start from 7-Day History",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.espresso
                )
                Text(
                    text = "Grant Usage Access so the model calibrates immediately from recent sessions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.matteBlack)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Enable",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onMatteBlack
                )
            }
        }
    }
}

@Composable
private fun NeuralSegmentSwitcher(
    selected: NeuralSectionTab,
    logCount: Int,
    onSelect: (NeuralSectionTab) -> Unit
) {
    val colors = AccessTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .background(colors.card)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        NeuralSectionTab.entries.forEach { tab ->
            val active = tab == selected
            val label = if (tab == NeuralSectionTab.LOG && logCount > 0) {
                "${tab.label} ($logCount)"
            } else {
                tab.label
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) colors.matteBlack else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(vertical = 11.dp)
                    .testTag("neural_tab_${tab.name.lowercase()}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.onMatteBlack else colors.taupe
                )
            }
        }
    }
}

@Composable
private fun HourlyRiskCurveCard(
    hourlyCurve: List<Float>,
    threshold: Float
) {
    val colors = AccessTokens.colors
    val currentHour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    var selectedHour by remember { mutableIntStateOf(currentHour) }
    val points = if (hourlyCurve.size == 24) hourlyCurve else List(24) { 0.15f }
    val selectedRisk = ((points.getOrElse(selectedHour) { 0f }) * 100f).roundToInt()
    val thresholdPct = (threshold * 100f).roundToInt()

    BentoCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "AUTO-CALIBRATED THRESHOLD • ${thresholdPct}%",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "24-Hour Urge Forecast",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.espresso
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (selectedRisk >= thresholdPct) {
                            colors.terracotta.copy(alpha = 0.16f)
                        } else {
                            colors.softSurface
                        }
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%02d:00 • %d%%", selectedHour, selectedRisk),
                    style = AccessMonoStyles.TelemetryMedium,
                    color = if (selectedRisk >= thresholdPct) colors.terracotta else colors.espresso
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        val lineColor = colors.terracotta
        val fillTop = colors.terracotta.copy(alpha = 0.24f)
        val fillBottom = Color.Transparent
        val markerRing = colors.card
        val gridColor = colors.stone.copy(alpha = 0.18f)
        val thresholdColor = colors.taupe.copy(alpha = 0.55f)

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        val idx = ((offset.x / size.width.coerceAtLeast(1)) * 23f)
                            .roundToInt()
                            .coerceIn(0, 23)
                        selectedHour = idx
                    }
                }
                .pointerInput(points) {
                    detectHorizontalDragGestures { change, _ ->
                        val idx = ((change.position.x / size.width.coerceAtLeast(1)) * 23f)
                            .roundToInt()
                            .coerceIn(0, 23)
                        selectedHour = idx
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val topPad = 12.dp.toPx()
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

            // Dashed auto-calibrated threshold line
            val threshY = topPad + usableH * (1f - threshold.coerceIn(0f, 1f))
            drawLine(
                color = thresholdColor,
                start = Offset(0f, threshY),
                end = Offset(w, threshY),
                strokeWidth = 1.25.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
            )

            val coords = points.mapIndexed { idx, risk ->
                val x = (idx / 23f) * w
                val y = topPad + usableH * (1f - risk.coerceIn(0f, 1f))
                Offset(x, y)
            }

            val linePath = Path().apply {
                moveTo(coords.first().x, coords.first().y)
                for (i in 0 until coords.lastIndex) {
                    val p0 = coords[i]
                    val p1 = coords[i + 1]
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
            }

            val areaPath = Path().apply {
                addPath(linePath)
                lineTo(coords.last().x, h - bottomPad)
                lineTo(coords.first().x, h - bottomPad)
                close()
            }

            drawPath(
                path = areaPath,
                brush = Brush.verticalGradient(listOf(fillTop, fillBottom))
            )
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )

            val selPt = coords[selectedHour]
            drawLine(
                color = lineColor.copy(alpha = 0.35f),
                start = Offset(selPt.x, topPad),
                end = Offset(selPt.x, h - bottomPad),
                strokeWidth = 1.dp.toPx()
            )
            drawCircle(color = markerRing, radius = 6.dp.toPx(), center = selPt)
            drawCircle(color = lineColor, radius = 4.dp.toPx(), center = selPt)
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("0h", "6h", "12h", "18h", "23h").forEach { label ->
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
private fun LiveSignalsReadoutCard(
    liveContext: LiveDeviceContext
) {
    val colors = AccessTokens.colors
    BentoCard(modifier = Modifier.fillMaxWidth()) {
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
                    imageVector = Icons.Rounded.Sensors,
                    contentDescription = "Passive device signals",
                    tint = colors.lavender,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "LIVE CONTEXT SIGNALS",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
            }
            Text(
                text = "ZERO-GPS",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.lavender
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = liveContext.contextState.label,
            style = MaterialTheme.typography.titleMedium,
            color = colors.espresso
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            liveContext.signalBadges.forEach { badge ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.softSurface)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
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
}

@Composable
private fun AutonomousHealthCard(
    neuralState: NeuralUiState,
    strictModeActive: Boolean,
    stageColor: Color,
    onOpenSettings: () -> Unit
) {
    val colors = AccessTokens.colors
    val animatedProgress by animateFloatAsState(
        targetValue = neuralState.maturityProgress,
        animationSpec = spring(),
        label = "neural_maturity_progress"
    )
    val lastSyncLabel = remember(neuralState.lastTrainedMs) {
        if (neuralState.lastTrainedMs > 0L) {
            SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(neuralState.lastTrainedMs))
        } else {
            "Waiting for first signals"
        }
    }

    BentoCard(
        modifier = Modifier.fillMaxWidth(),
        showDotMatrix = neuralState.isEffectivelyArmed
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                            neuralState.isReady -> "Autonomous Guard Armed"
                            else -> "Self-Calibration In Progress"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                    Text(
                        text = when {
                            neuralState.autoGuardPausedByUser ->
                                "Passive learning continues quietly. Resume anytime in Settings."
                            neuralState.isReady && strictModeActive ->
                                "Automatically pauses high-risk Reels & Shorts and adapts to your feedback."
                            neuralState.isReady ->
                                "Automatically surfaces calm nudges during elevated urge windows."
                            else ->
                                "Trains and tunes its own threshold automatically as signals arrive."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.taupe
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = colors.stone.copy(alpha = 0.15f))
        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${neuralState.positiveCount} URGE • ${neuralState.negativeCount} CALM",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            Text(
                text = if (neuralState.valAccuracy > 0f) {
                    "VAL ${(neuralState.valAccuracy * 100f).roundToInt()}% • PREC ${(neuralState.validationPrecision * 100f).roundToInt()}%"
                } else {
                    "TARGET 12 BALANCED"
                },
                style = AccessMonoStyles.TelemetrySmall,
                color = stageColor
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        LinearProgressIndicator(
            progress = { animatedProgress },
            color = stageColor,
            trackColor = colors.softSurface,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
        )

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "UPDATED $lastSyncLabel",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            Text(
                text = if (neuralState.autoGuardPausedByUser) "Resume in Settings" else "Pause in Settings",
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.espresso,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("neural_settings_shortcut")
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
                tint = colors.lavender,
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
                            color = if (isIncrease) colors.terracotta else colors.sage
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val list = insights.ifEmpty {
            listOf("Passively learning from your phone rhythm to surface personal urge triggers.")
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            list.forEach { insight ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.softSurface)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(28.dp)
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
                text = "As sessions accumulate automatically, your highest-risk behavioral states and apps appear here.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.taupe
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (contextCounts.isNotEmpty()) {
                    BreakdownGroup(
                        title = "AUTO CONTEXT STATES",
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
    val badgeColor = if (outcomeEnum.isPositiveUrge) colors.terracotta else colors.sage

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
                            color = colors.espresso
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
                    }
                    val moodSuffix = if (triggerEnum != null && triggerEnum != NeuralTrigger.AUTO_SIGNAL) {
                        " • ${triggerEnum.label}"
                    } else {
                        ""
                    }
                    Text(
                        text = "${timeFmt.format(Date(event.timestampMs))} • ${contextEnum.shortLabel} • ${sourceEnum.label}$moodSuffix",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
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
