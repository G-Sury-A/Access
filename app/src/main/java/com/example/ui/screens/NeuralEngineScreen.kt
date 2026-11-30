package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.NeuralEventSource
import com.example.data.local.NeuralMaturityStage
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralPlaceTag
import com.example.data.local.NeuralTrigger
import com.example.data.local.UrgeTelemetryEvent
import com.example.neural.NeuralUiState
import com.example.ui.components.PlusDotMatrixOverlay
import com.example.ui.components.SettingsGearButton
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private data class NeuralPlatformOption(
    val packageName: String,
    val displayName: String
)

private val NEURAL_PLATFORMS = listOf(
    NeuralPlatformOption("com.instagram.android", "Instagram Reels"),
    NeuralPlatformOption("com.google.android.youtube", "YouTube Shorts"),
    NeuralPlatformOption("com.zhiliaoapp.musically", "TikTok"),
    NeuralPlatformOption("com.snapchat.android", "Snapchat"),
    NeuralPlatformOption("com.facebook.katana", "Facebook"),
    NeuralPlatformOption("com.twitter.android", "X"),
    NeuralPlatformOption("com.reddit.frontpage", "Reddit")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NeuralEngineScreen(
    neuralState: NeuralUiState,
    strictModeActive: Boolean,
    onLogUrge: (
        targetPackage: String,
        targetName: String,
        place: NeuralPlaceTag,
        coarseAreaLabel: String,
        trigger: NeuralTrigger,
        outcome: NeuralOutcome,
        durationSeconds: Int,
        intensity: Int,
        note: String
    ) -> Unit,
    onTrainNow: () -> Unit,
    onToggleAutoGuard: (Boolean) -> Unit,
    onUpdatePlaceTag: (NeuralPlaceTag) -> Unit,
    onUpdateSensitivity: (Float) -> Unit,
    onDeleteEvent: (String) -> Unit,
    onTagEvent: (String, NeuralPlaceTag?, NeuralTrigger?) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    var showLogSheet by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<UrgeTelemetryEvent?>(null) }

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
                            text = "ON-DEVICE MLP • ${neuralState.eventCount} SAMPLES • ${neuralState.totalEpochs} EPOCHS",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { showLogSheet = true },
                            shape = RoundedCornerShape(999.dp),
                            color = colors.terracotta
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Log Urge",
                                    tint = colors.onTerracotta,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Log Urge",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onTerracotta
                                )
                            }
                        }

                        SettingsGearButton(onClick = onOpenSettings)
                    }
                }
            }

            item {
                NeuralHeroCard(
                    neuralState = neuralState,
                    strictModeActive = strictModeActive,
                    onToggleAutoGuard = onToggleAutoGuard,
                    onTrainNow = onTrainNow,
                    onUpdateSensitivity = onUpdateSensitivity
                )
            }

            item {
                ActivePlaceContextCard(
                    activePlace = neuralState.activePlaceTag,
                    onSelectPlace = onUpdatePlaceTag
                )
            }

            item {
                HourlyRiskCurveCard(
                    hourlyCurve = neuralState.hourlyRiskCurve,
                    strictModeActive = strictModeActive
                )
            }

            item {
                GapAndDurationTelemetryCard(events = neuralState.recentEvents)
            }

            item {
                WhereAndTriggerCard(events = neuralState.recentEvents)
            }

            item {
                LearnedInsightsCard(insights = neuralState.insights)
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Urge & Visit Timeline",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.espresso
                    )
                    Text(
                        text = "${neuralState.recentEvents.size} RECENT",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
            }

            if (neuralState.recentEvents.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Waiting for first signal",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "Tap + Log Urge to record a check-in, or let Access observe background visits automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                    }
                }
            } else {
                items(neuralState.recentEvents.take(25), key = { it.id }) { event ->
                    UrgeEventRow(
                        event = event,
                        onTagClick = { editingEvent = event },
                        onDelete = { onDeleteEvent(event.id) }
                    )
                }
            }
        }
    }

    if (showLogSheet) {
        UrgeJournalSheet(
            onDismiss = { showLogSheet = false },
            onSave = { pkg, name, place, coarseArea, trigger, outcome, durSec, intensity, note ->
                onLogUrge(pkg, name, place, coarseArea, trigger, outcome, durSec, intensity, note)
                showLogSheet = false
            }
        )
    }

    editingEvent?.let { target ->
        QuickTagEventSheet(
            event = target,
            onDismiss = { editingEvent = null },
            onSave = { place, trigger ->
                onTagEvent(target.id, place, trigger)
                editingEvent = null
            }
        )
    }
}

@Composable
private fun NeuralHeroCard(
    neuralState: NeuralUiState,
    strictModeActive: Boolean,
    onToggleAutoGuard: (Boolean) -> Unit,
    onTrainNow: () -> Unit,
    onUpdateSensitivity: (Float) -> Unit
) {
    val colors = AccessTokens.colors
    val animatedProgress by animateFloatAsState(
        targetValue = neuralState.maturityProgress,
        animationSpec = spring(),
        label = "maturityProgress"
    )
    val stageColor = when (neuralState.maturityStage) {
        NeuralMaturityStage.READY -> colors.sage
        NeuralMaturityStage.CALIBRATING -> colors.copper
        NeuralMaturityStage.OBSERVING -> colors.lavender
    }
    val riskColor = when {
        neuralState.currentRiskPercent >= 65 -> colors.terracotta
        neuralState.currentRiskPercent >= 40 -> colors.copper
        else -> colors.sage
    }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (neuralState.isReady && neuralState.neuralAutoGuardEnabled) {
                PlusDotMatrixOverlay(
                    modifier = Modifier.matchParentSize(),
                    color = colors.sage.copy(alpha = 0.08f)
                )
            }
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "LIVE URGE RISK",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${neuralState.currentRiskPercent}%",
                                style = MaterialTheme.typography.displayMedium,
                                color = riskColor
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = (if (strictModeActive) colors.terracotta else colors.lavender).copy(alpha = 0.16f),
                                modifier = Modifier.padding(bottom = 8.dp)
                            ) {
                                Text(
                                    text = if (strictModeActive) "Strict Auto-Guard" else "Gentle Nudge Mode",
                                    style = AccessMonoStyles.TelemetrySmall,
                                    color = if (strictModeActive) colors.terracotta else colors.lavender,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = stageColor.copy(alpha = 0.16f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Psychology,
                                contentDescription = null,
                                tint = stageColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = neuralState.readinessLabel.uppercase(Locale.US),
                                style = AccessMonoStyles.TelemetrySmall,
                                color = stageColor
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = stageColor,
                        trackColor = colors.softSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${neuralState.eventCount} / 30 events (${neuralState.positiveCount} urge, ${neuralState.negativeCount} calm)",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                        Text(
                            text = "VAL ACC ${(neuralState.valAccuracy * 100).roundToInt()}%",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = stageColor
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.softSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = if (neuralState.isReady) colors.sage else colors.taupe,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Neural Auto-Guard",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.espresso
                                )
                            }
                            Text(
                                text = when {
                                    !neuralState.isReady -> "Unlocks at 30 balanced events & >= 72% accuracy"
                                    strictModeActive -> "Auto-blocks high-risk Reels/Shorts with explanation"
                                    else -> "Sends gentle advisory nudges during high-risk windows"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                        Switch(
                            checked = neuralState.neuralAutoGuardEnabled,
                            onCheckedChange = onToggleAutoGuard,
                            enabled = neuralState.isReady,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.onTerracotta,
                                checkedTrackColor = colors.sage
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "THRESHOLD ${(neuralState.sensitivityThreshold * 100).roundToInt()}%",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                        Slider(
                            value = neuralState.sensitivityThreshold,
                            onValueChange = onUpdateSensitivity,
                            valueRange = 0.45f..0.85f,
                            colors = SliderDefaults.colors(
                                thumbColor = colors.terracotta,
                                activeTrackColor = colors.terracotta
                            )
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Surface(
                        onClick = onTrainNow,
                        shape = RoundedCornerShape(14.dp),
                        color = colors.softSurface
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Train Now",
                                tint = colors.espresso,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (neuralState.isTraining) "Training..." else "Train Now",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.espresso
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivePlaceContextCard(
    activePlace: NeuralPlaceTag,
    onSelectPlace: (NeuralPlaceTag) -> Unit
) {
    val colors = AccessTokens.colors
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Current Where Context (Privacy-First)",
                style = MaterialTheme.typography.titleMedium,
                color = colors.espresso
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NeuralPlaceTag.entries.filter { it != NeuralPlaceTag.UNTAGGED }.forEach { place ->
                    val selected = activePlace == place
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectPlace(place) },
                        label = { Text(place.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.terracotta.copy(alpha = 0.2f),
                            selectedLabelColor = colors.terracotta
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun HourlyRiskCurveCard(
    hourlyCurve: List<Float>,
    strictModeActive: Boolean
) {
    val colors = AccessTokens.colors
    val currentHour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    var selectedHour by remember { mutableIntStateOf(currentHour) }
    val points = if (hourlyCurve.size == 24) hourlyCurve else List(24) { 0.15f }
    val selectedRisk = ((points.getOrElse(selectedHour) { 0f }) * 100).roundToInt()

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "24-Hour Urge Risk Curve",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.espresso
                    )
                    Text(
                        text = "TAP CHART TO INSPECT HOUR",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.softSurface
                ) {
                    Text(
                        text = String.format(Locale.US, "%02d:00 • %d%%", selectedHour, selectedRisk),
                        style = AccessMonoStyles.TelemetryMedium,
                        color = if (selectedRisk >= 65) colors.terracotta else colors.espresso,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            val lineColor = colors.terracotta
            val fillTop = colors.terracotta.copy(alpha = 0.28f)
            val fillBottom = Color.Transparent
            val markerColor = colors.espresso
            val gridColor = colors.stone.copy(alpha = 0.25f)

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .pointerInput(points) {
                        detectTapGestures { offset ->
                            val idx = ((offset.x / size.width.coerceAtLeast(1)) * 23f)
                                .roundToInt()
                                .coerceIn(0, 23)
                            selectedHour = idx
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                val topPad = 14.dp.toPx()
                val bottomPad = 14.dp.toPx()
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

                val coords = points.mapIndexed { idx, risk ->
                    val x = (idx / 23f) * w
                    val y = topPad + usableH * (1f - risk.coerceIn(0f, 1f))
                    Offset(x, y)
                }

                val linePath = Path().apply {
                    coords.forEachIndexed { idx, pt ->
                        if (idx == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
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
                drawCircle(
                    color = markerColor,
                    radius = 5.dp.toPx(),
                    center = selPt
                )
                drawCircle(
                    color = lineColor,
                    radius = 3.dp.toPx(),
                    center = selPt
                )
            }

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
}

@Composable
private fun GapAndDurationTelemetryCard(events: List<UrgeTelemetryEvent>) {
    val colors = AccessTokens.colors
    val durations = events.map { it.sessionDurationSeconds }.filter { it > 0 }
    val avgDurationMin = if (durations.isNotEmpty()) (durations.average() / 60.0).roundToInt() else 0

    val gaps = events.map { it.gapMinutes }.filter { it > 0f }.sorted()
    val medianGapMin = if (gaps.isNotEmpty()) gaps[gaps.size / 2].roundToInt() else 0
    val shortestRelapseMin = events
        .filter { it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name }
        .map { it.gapMinutes }
        .filter { it > 0f }
        .minOrNull()?.roundToInt() ?: 0

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Visit-Gap & Duration Telemetry",
                style = MaterialTheme.typography.titleLarge,
                color = colors.espresso
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryMetricPill(
                    label = "AVG SESSION",
                    value = "${avgDurationMin}m",
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricPill(
                    label = "MEDIAN GAP",
                    value = "${medianGapMin}m",
                    modifier = Modifier.weight(1f)
                )
                TelemetryMetricPill(
                    label = "FASTEST LOOP",
                    value = "${shortestRelapseMin}m",
                    modifier = Modifier.weight(1f)
                )
            }

            val urgeEvents = events.filter {
                it.outcome == NeuralOutcome.SCROLLED.name || it.outcome == NeuralOutcome.BLOCKED.name
            }
            val platformCounts = urgeEvents
                .groupingBy { it.targetDisplayName.ifBlank { "Short-Form" } }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(4)
            if (platformCounts.isNotEmpty()) {
                val totalUrges = urgeEvents.size.coerceAtLeast(1)
                Text(
                    text = "PLATFORM URGE SHARE",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
                platformCounts.forEach { (platform, count) ->
                    val pct = (count * 100) / totalUrges
                    HorizontalBarRow(
                        label = "$platform ($pct%)",
                        count = count,
                        fraction = count.toFloat() / totalUrges.toFloat(),
                        barColor = colors.copper
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryMetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.softSurface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = AccessMonoStyles.TelemetrySmall,
                color = colors.taupe
            )
            Text(
                text = value,
                style = AccessMonoStyles.TelemetryLarge,
                color = colors.espresso
            )
        }
    }
}

@Composable
private fun WhereAndTriggerCard(events: List<UrgeTelemetryEvent>) {
    val colors = AccessTokens.colors
    val placeCounts = events
        .filter { it.placeTag != NeuralPlaceTag.UNTAGGED.name }
        .groupingBy { it.placeTag }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(4)

    val triggerCounts = events
        .filter { it.trigger != NeuralTrigger.AUTO_SIGNAL.name }
        .groupingBy { it.trigger }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .take(4)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Where & Trigger Breakdown",
                style = MaterialTheme.typography.titleLarge,
                color = colors.espresso
            )

            if (placeCounts.isEmpty() && triggerCounts.isEmpty()) {
                Text(
                    text = "Tag your check-ins with Where & Mood to reveal your personal vulnerability map.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.taupe
                )
            } else {
                if (placeCounts.isNotEmpty()) {
                    Text(
                        text = "TOP PLACES",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    val maxPlace = placeCounts.maxOf { it.value }.coerceAtLeast(1)
                    placeCounts.forEach { (key, count) ->
                        val label = NeuralPlaceTag.entries.firstOrNull { it.name == key }?.label ?: key
                        HorizontalBarRow(
                            label = label,
                            count = count,
                            fraction = count.toFloat() / maxPlace.toFloat(),
                            barColor = colors.terracotta
                        )
                    }
                }
                if (triggerCounts.isNotEmpty()) {
                    Text(
                        text = "TOP TRIGGERS",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    val maxTrig = triggerCounts.maxOf { it.value }.coerceAtLeast(1)
                    triggerCounts.forEach { (key, count) ->
                        val label = NeuralTrigger.entries.firstOrNull { it.name == key }?.label ?: key
                        HorizontalBarRow(
                            label = label,
                            count = count,
                            fraction = count.toFloat() / maxTrig.toFloat(),
                            barColor = colors.lavender
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalBarRow(
    label: String,
    count: Int,
    fraction: Float,
    barColor: Color
) {
    val colors = AccessTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = colors.espresso)
            Text(text = "$count", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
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
                    .fillMaxWidth(fraction.coerceIn(0.08f, 1f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun LearnedInsightsCard(insights: List<String>) {
    val colors = AccessTokens.colors
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.card,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = colors.lavender,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Learned Pattern Insights",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.espresso
                )
            }
            insights.forEach { insight ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.softSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp)) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(36.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.lavender)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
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
}

@Composable
private fun UrgeEventRow(
    event: UrgeTelemetryEvent,
    onTagClick: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = AccessTokens.colors
    val timeFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }
    val outcomeEnum = NeuralOutcome.entries.firstOrNull { it.name == event.outcome } ?: NeuralOutcome.SCROLLED
    val placeEnum = NeuralPlaceTag.entries.firstOrNull { it.name == event.placeTag } ?: NeuralPlaceTag.UNTAGGED
    val triggerEnum = NeuralTrigger.entries.firstOrNull { it.name == event.trigger } ?: NeuralTrigger.AUTO_SIGNAL
    val badgeColor = if (outcomeEnum.isPositiveUrge) colors.terracotta else colors.sage

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onTagClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = event.targetDisplayName.ifBlank { "Short-Form" },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.espresso
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = outcomeEnum.label,
                            style = AccessMonoStyles.TelemetrySmall,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                val placeDisplay = if (event.coarseAreaLabel.isNotBlank()) {
                    "${placeEnum.label} (${event.coarseAreaLabel})"
                } else {
                    placeEnum.label
                }
                Text(
                    text = "${timeFmt.format(Date(event.timestampMs))} • $placeDisplay • ${triggerEnum.label}",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
            }

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete event",
                    tint = colors.taupe,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UrgeJournalSheet(
    onDismiss: () -> Unit,
    onSave: (
        targetPackage: String,
        targetName: String,
        place: NeuralPlaceTag,
        coarseAreaLabel: String,
        trigger: NeuralTrigger,
        outcome: NeuralOutcome,
        durationSeconds: Int,
        intensity: Int,
        note: String
    ) -> Unit
) {
    val colors = AccessTokens.colors
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedPlatform by remember { mutableStateOf(NEURAL_PLATFORMS.first()) }
    var selectedPlace by remember { mutableStateOf(NeuralPlaceTag.HOME) }
    var coarseAreaLabel by remember { mutableStateOf("") }
    var selectedTrigger by remember { mutableStateOf(NeuralTrigger.BOREDOM) }
    var selectedOutcome by remember { mutableStateOf(NeuralOutcome.RESISTED) }
    var selectedDurationMin by remember { mutableIntStateOf(5) }
    var intensity by remember { mutableIntStateOf(3) }
    var note by remember { mutableStateOf("") }

    val coarsePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            coarseAreaLabel = resolveForegroundCoarseArea(context)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.card
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Log Urge Check-In",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.espresso
            )

            Text("PLATFORM", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NEURAL_PLATFORMS.forEach { p ->
                    FilterChip(
                        selected = selectedPlatform == p,
                        onClick = { selectedPlatform = p },
                        label = { Text(p.displayName) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("WHERE", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
                Surface(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            coarseAreaLabel = resolveForegroundCoarseArea(context)
                        } else {
                            coarsePermLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = colors.softSurface
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = "Detect coarse area",
                            tint = colors.terracotta,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (coarseAreaLabel.isNotBlank()) coarseAreaLabel else "Tag Coarse Area",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.espresso
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NeuralPlaceTag.entries.filter { it != NeuralPlaceTag.UNTAGGED }.forEach { place ->
                    FilterChip(
                        selected = selectedPlace == place,
                        onClick = { selectedPlace = place },
                        label = { Text(place.label) }
                    )
                }
            }

            Text("TRIGGER / MOOD", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NeuralTrigger.entries.filter { it != NeuralTrigger.AUTO_SIGNAL }.forEach { trig ->
                    FilterChip(
                        selected = selectedTrigger == trig,
                        onClick = { selectedTrigger = trig },
                        label = { Text(trig.label) }
                    )
                }
            }

            Text("OUTCOME", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(NeuralOutcome.RESISTED, NeuralOutcome.SCROLLED, NeuralOutcome.BLOCKED).forEach { out ->
                    FilterChip(
                        selected = selectedOutcome == out,
                        onClick = { selectedOutcome = out },
                        label = { Text(out.label) }
                    )
                }
            }

            if (selectedOutcome == NeuralOutcome.SCROLLED) {
                Text("DURATION", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(2, 5, 10, 15, 30, 60).forEach { mins ->
                        FilterChip(
                            selected = selectedDurationMin == mins,
                            onClick = { selectedDurationMin = mins },
                            label = { Text("${mins}m") }
                        )
                    }
                }
            }

            Text("URGE INTENSITY (1-5)", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..5).forEach { level ->
                    Surface(
                        onClick = { intensity = level },
                        shape = CircleShape,
                        color = if (intensity == level) colors.terracotta else colors.softSurface,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "$level",
                                style = AccessMonoStyles.TelemetryMedium,
                                color = if (intensity == level) colors.onTerracotta else colors.espresso
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Optional 1-line note") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    val durSec = if (selectedOutcome == NeuralOutcome.SCROLLED) selectedDurationMin * 60 else 0
                    onSave(
                        selectedPlatform.packageName,
                        selectedPlatform.displayName,
                        selectedPlace,
                        coarseAreaLabel,
                        selectedTrigger,
                        selectedOutcome,
                        durSec,
                        intensity,
                        note.trim()
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.terracotta),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text("Save & Train On-Device", color = colors.onTerracotta)
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickTagEventSheet(
    event: UrgeTelemetryEvent,
    onDismiss: () -> Unit,
    onSave: (NeuralPlaceTag?, NeuralTrigger?) -> Unit
) {
    val colors = AccessTokens.colors
    var place by remember {
        mutableStateOf(NeuralPlaceTag.entries.firstOrNull { it.name == event.placeTag } ?: NeuralPlaceTag.HOME)
    }
    var trigger by remember {
        mutableStateOf(NeuralTrigger.entries.firstOrNull { it.name == event.trigger } ?: NeuralTrigger.HABIT_LOOP)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Enrich ${event.targetDisplayName.ifBlank { "Event" }} Context",
                style = MaterialTheme.typography.titleLarge,
                color = colors.espresso
            )
            Text("WHERE", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NeuralPlaceTag.entries.filter { it != NeuralPlaceTag.UNTAGGED }.forEach { p ->
                    FilterChip(
                        selected = place == p,
                        onClick = { place = p },
                        label = { Text(p.label) }
                    )
                }
            }
            Text("TRIGGER", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NeuralTrigger.entries.filter { it != NeuralTrigger.AUTO_SIGNAL }.forEach { t ->
                    FilterChip(
                        selected = trigger == t,
                        onClick = { trigger = t },
                        label = { Text(t.label) }
                    )
                }
            }
            Button(
                onClick = { onSave(place, trigger) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.terracotta),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Update & Retrain", color = colors.onTerracotta)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@SuppressLint("MissingPermission")
private fun resolveForegroundCoarseArea(context: Context): String {
    return try {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return ""
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return ""
        val loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
            ?: return ""
        @Suppress("DEPRECATION")
        val addresses = Geocoder(context, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)
        val addr = addresses?.firstOrNull()
        addr?.subLocality ?: addr?.locality ?: addr?.adminArea ?: "Local Zone"
    } catch (_: Exception) {
        ""
    }
}
