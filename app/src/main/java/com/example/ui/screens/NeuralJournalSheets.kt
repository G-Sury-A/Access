package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.neural.LiveDeviceContext
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import java.util.Locale

internal data class NeuralPlatformOption(
    val packageName: String,
    val displayName: String
)

internal val NEURAL_PLATFORMS = listOf(
    NeuralPlatformOption("com.instagram.android", "Instagram Reels"),
    NeuralPlatformOption("com.google.android.youtube", "YouTube Shorts"),
    NeuralPlatformOption("com.zhiliaoapp.musically", "TikTok"),
    NeuralPlatformOption("com.snapchat.android", "Snapchat"),
    NeuralPlatformOption("com.facebook.katana", "Facebook"),
    NeuralPlatformOption("com.twitter.android", "X"),
    NeuralPlatformOption("com.reddit.frontpage", "Reddit")
)

@Composable
internal fun NeuralSelectPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    useAccentWhenSelected: Boolean = false
) {
    val colors = AccessTokens.colors
    val containerColor = when {
        selected && useAccentWhenSelected -> colors.terracotta
        selected -> colors.matteBlack
        else -> colors.softSurface
    }
    val contentColor = when {
        selected && useAccentWhenSelected -> colors.onTerracotta
        selected -> colors.onMatteBlack
        else -> colors.espresso
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor
        )
    }
}

/**
 * Lightweight optional 1-tap check-in sheet.
 * Automatically captures live zero-GPS behavioral context (charging, app-switch tempo, time)
 * without requiring manual place tags or location permissions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickCheckInSheet(
    liveContext: LiveDeviceContext,
    onDismiss: () -> Unit,
    onSave: (
        targetPackage: String,
        targetName: String,
        trigger: NeuralTrigger,
        outcome: NeuralOutcome,
        durationSeconds: Int,
        intensity: Int,
        note: String
    ) -> Unit
) {
    val colors = AccessTokens.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedOutcome by remember { mutableStateOf(NeuralOutcome.RESISTED) }
    var selectedTrigger by remember { mutableStateOf(NeuralTrigger.AUTO_SIGNAL) }
    var selectedPlatform by remember { mutableStateOf(NEURAL_PLATFORMS.first()) }
    var selectedDurationMin by remember { mutableIntStateOf(5) }
    var intensity by remember { mutableIntStateOf(3) }
    var note by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "OPTIONAL CHECK-IN",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.taupe
                )
                Text(
                    text = "Quick Reflection",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.espresso
                )
                // Auto-inferred context readout pill (zero manual place picking)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.lavender.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "AUTO CONTEXT: ${liveContext.contextState.label.uppercase(Locale.US)}",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.lavender
                    )
                }
            }

            // Outcome selector (1-tap)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("HOW ARE YOU FEELING?", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        NeuralOutcome.CALM_CHECKIN to "Calm",
                        NeuralOutcome.RESISTED to "Resisted",
                        NeuralOutcome.SCROLLED to "Scrolled"
                    ).forEach { (out, label) ->
                        NeuralSelectPill(
                            label = label,
                            selected = selectedOutcome == out,
                            useAccentWhenSelected = out.isPositiveUrge,
                            onClick = { selectedOutcome = out },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("checkin_outcome_${out.name.lowercase()}")
                        )
                    }
                }
            }

            // Optional Mood / Trigger chips
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MOOD (OPTIONAL)", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NeuralSelectPill(
                        label = "None",
                        selected = selectedTrigger == NeuralTrigger.AUTO_SIGNAL,
                        onClick = { selectedTrigger = NeuralTrigger.AUTO_SIGNAL }
                    )
                    NeuralTrigger.entries.filter { it != NeuralTrigger.AUTO_SIGNAL }.forEach { trig ->
                        NeuralSelectPill(
                            label = trig.label,
                            selected = selectedTrigger == trig,
                            onClick = { selectedTrigger = trig }
                        )
                    }
                }
            }

            if (selectedOutcome != NeuralOutcome.CALM_CHECKIN) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("APP (OPTIONAL)", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NEURAL_PLATFORMS.forEach { p ->
                            NeuralSelectPill(
                                label = p.displayName,
                                selected = selectedPlatform == p,
                                onClick = { selectedPlatform = p }
                            )
                        }
                    }
                }
            }

            if (selectedOutcome == NeuralOutcome.SCROLLED) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("DURATION", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(2, 5, 10, 15, 30, 60).forEach { mins ->
                            NeuralSelectPill(
                                label = "${mins}m",
                                selected = selectedDurationMin == mins,
                                onClick = { selectedDurationMin = mins }
                            )
                        }
                    }
                }
            }

            if (selectedOutcome != NeuralOutcome.CALM_CHECKIN) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("URGE STRENGTH", style = AccessMonoStyles.TelemetrySmall, color = colors.taupe)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        (1..5).forEach { level ->
                            val active = intensity == level
                            Surface(
                                onClick = { intensity = level },
                                shape = CircleShape,
                                color = if (active) colors.terracotta else colors.softSurface,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "$level",
                                        style = AccessMonoStyles.TelemetryMedium,
                                        color = if (active) colors.onTerracotta else colors.espresso
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                placeholder = { Text("Optional 1-line reflection", color = colors.taupe) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.terracotta,
                    unfocusedBorderColor = colors.stone.copy(alpha = 0.35f),
                    focusedTextColor = colors.espresso,
                    unfocusedTextColor = colors.espresso,
                    cursorColor = colors.terracotta
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Surface(
                onClick = {
                    val isCalm = selectedOutcome == NeuralOutcome.CALM_CHECKIN
                    val durSec = if (selectedOutcome == NeuralOutcome.SCROLLED) selectedDurationMin * 60 else 0
                    onSave(
                        if (isCalm) "" else selectedPlatform.packageName,
                        if (isCalm) "Calm Check-In" else selectedPlatform.displayName,
                        selectedTrigger,
                        selectedOutcome,
                        durSec,
                        if (isCalm) 1 else intensity,
                        note.trim()
                    )
                },
                shape = RoundedCornerShape(999.dp),
                color = colors.terracotta,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("neural_save_checkin_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Save Check-In",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onTerracotta
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
