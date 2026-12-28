package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralTrigger
import com.example.neural.LiveDeviceContext
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.ui.components.AccessPrimaryPillButton
import com.example.ui.components.AccessSelectChip
import com.example.ui.components.AccessStickySheetShell
import com.example.ui.components.PlatformBrandIcon
import com.example.ui.components.tactilePressScale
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

/**
 * Lightweight optional 1-tap check-in sheet with sticky footer, 48dp chips, and escalating watch haptics.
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
        AccessStickySheetShell(
            eyebrow = "OPTIONAL CHECK-IN",
            title = "Quick Reflection",
            footer = {
                AccessPrimaryPillButton(
                    text = "Save Check-In",
                    containerColor = colors.terracotta,
                    contentColor = colors.onTerracotta,
                    playHaptic = false,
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
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "neural_save_checkin_button"
                )
            }
        ) {
            // Auto-inferred context readout pill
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

            // Outcome selector (1-tap, 48dp chips)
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
                        AccessSelectChip(
                            label = label,
                            selected = selectedOutcome == out,
                            useAccentWhenSelected = out.isPositiveUrge,
                            onClick = { selectedOutcome = out },
                            modifier = Modifier.weight(1f),
                            testTag = "checkin_outcome_${out.name.lowercase()}"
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
                    AccessSelectChip(
                        label = "None",
                        selected = selectedTrigger == NeuralTrigger.AUTO_SIGNAL,
                        onClick = { selectedTrigger = NeuralTrigger.AUTO_SIGNAL }
                    )
                    NeuralTrigger.entries.filter { it != NeuralTrigger.AUTO_SIGNAL }.forEach { trig ->
                        AccessSelectChip(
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
                            AccessSelectChip(
                                label = p.displayName,
                                selected = selectedPlatform == p,
                                leadingContent = {
                                    PlatformBrandIcon(
                                        packageName = p.packageName,
                                        size = 20.dp,
                                        cornerRadius = 6.dp
                                    )
                                },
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
                            AccessSelectChip(
                                label = "${mins}m",
                                selected = selectedDurationMin == mins,
                                useAccentWhenSelected = true,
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
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        (1..5).forEach { level ->
                            val active = intensity == level
                            val orbInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    intensity = level
                                    val pos = level / 5f
                                    AccessHapticEngine.dialDetent(pos)
                                    AccessSoundEngine.playDialTick(pos)
                                },
                                interactionSource = orbInteraction,
                                shape = CircleShape,
                                color = if (active) colors.terracotta else colors.softSurface,
                                modifier = Modifier
                                    .size(48.dp)
                                    .tactilePressScale(orbInteraction, pressedScale = 0.90f)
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
        }
    }
}
