package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import kotlinx.coroutines.launch

private data class GuideSlide(
    val eyebrow: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val bullets: List<Pair<String, String>>,
    val chips: List<Pair<String, Boolean>> = emptyList()
)

private val ACCESS_GUIDE_SLIDES = listOf(
    GuideSlide(
        eyebrow = "01 / 04 • SCROLL SHIELD",
        title = "Blocks Reels & Shorts.\nKeeps the rest.",
        subtitle = "Access stops endless short-video loops without locking your entire social app or payments.",
        icon = Icons.Rounded.Shield,
        bullets = listOf(
            "Enabled apps only" to "Toggle exactly which apps Scroll Shield watches on the Shield tab.",
            "Safe for payments" to "Auto-pauses instantly when GPay, Paytm, BHIM, or banking apps open."
        ),
        chips = listOf(
            "DMs & Feeds" to true,
            "Payments" to true,
            "Reels/Shorts" to false
        )
    ),
    GuideSlide(
        eyebrow = "02 / 04 • TIME CONTROLS",
        title = "Three modes,\none simple job.",
        subtitle = "Know which lock to grab when you need focus.",
        icon = Icons.Rounded.Timer,
        bullets = listOf(
            "Daily Window" to "Schedule guilt-free scroll minutes on the Vault tab.",
            "Universal Focus Lock" to "Turn the dial (15m–4h) to lock ALL enabled apps at once. Hit sweet spots like 2h 15m for +27m Vault (max +45m).",
            "Strict Day" to "Hard lock-in period with a 15m shared cap and a +20m permanent Vault reward."
        )
    ),
    GuideSlide(
        eyebrow = "03 / 04 • TIME VAULT",
        title = "Save unused time.\nPay 2× for impulses.",
        subtitle = "Your Time Vault turns self-control into real minutes you actually own.",
        icon = Icons.Rounded.Savings,
        bullets = listOf(
            "Bank what you skip" to "Unused scheduled scroll time rolls into your Vault (7-day expiry). Earned rewards never expire.",
            "2× impulse pricing" to "Want Reels outside your window? +5m scroll costs −10m Vault.",
            "Streak freezes" to "Trade Focus Points + Vault minutes on Insights to shield busy days."
        )
    ),
    GuideSlide(
        eyebrow = "04 / 04 • NEURAL & VOICE",
        title = "An AI buddy that\nlearns your rhythm.",
        subtitle = "100% on-device — zero GPS, zero snooping. Just smart timing and a sarcastic friend.",
        icon = Icons.Rounded.Psychology,
        bullets = listOf(
            "High-urge lock" to "During risky hours off-schedule, time buttons start greyed out. Tap 'Not an urge' only if you really need in.",
            "Earned Breaks" to "Focus 45m+ cleanly and Access lets you take a guilt-free break (not counted as an urge).",
            "Friend Voice" to "Playful roasts & sarcastic props learn which tone actually works for you. Tune Off / Light / Full Roast on Neural."
        )
    )
)

/**
 * First-launch 4-card swipeable walkthrough explaining Access's concepts in plain English.
 * Also replayable anytime from the "?" Concept Guide sheet or Settings.
 */
@Composable
fun AccessOnboardingTourOverlay(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val pagerState = rememberPagerState(pageCount = { ACCESS_GUIDE_SLIDES.size })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == ACCESS_GUIDE_SLIDES.lastIndex

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        colors.canvas,
                        colors.canvas.copy(alpha = 0.98f),
                        colors.softSurface
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("onboarding_tour_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header: subtle brand mark + Skip button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "WELCOME TO ACCESS",
                    style = AccessMonoStyles.TelemetrySmall,
                    color = colors.terracotta
                )
                TextButton(
                    onClick = {
                        AccessHapticEngine.tapLight()
                        onFinish()
                    },
                    modifier = Modifier.testTag("onboarding_skip_button")
                ) {
                    Text(
                        text = "Skip",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.taupe
                    )
                }
            }

            // Swipeable cards
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 10.dp)
            ) { page ->
                val slide = ACCESS_GUIDE_SLIDES[page]
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = colors.card,
                    border = BorderStroke(0.75.dp, colors.hairline.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxSize()
                        .hudCornerBrackets(
                            color = colors.terracotta.copy(alpha = 0.35f),
                            inset = 7.dp,
                            cornerRadius = 28.dp
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 22.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(colors.terracotta.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = slide.icon,
                                contentDescription = null,
                                tint = colors.terracotta,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        Text(
                            text = slide.eyebrow,
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.terracotta
                        )

                        Text(
                            text = slide.title,
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontSize = 28.sp,
                                lineHeight = 33.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = colors.espresso
                        )

                        Text(
                            text = slide.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.taupe
                        )

                        if (slide.chips.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                slide.chips.forEach { (label, allowed) ->
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (allowed) colors.sage.copy(alpha = 0.15f)
                                        else colors.terracotta.copy(alpha = 0.15f),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = if (allowed) "✓ $label" else "⊘ $label",
                                            style = AccessMonoStyles.TelemetrySmall.copy(
                                                fontSize = 9.sp,
                                                letterSpacing = 0.sp
                                            ),
                                            color = if (allowed) colors.sageInk else colors.terracotta,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(2.dp))

                        slide.bullets.forEach { (title, desc) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colors.softSurface)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = colors.terracotta,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(16.dp)
                                )
                                Column {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.espresso
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.taupe
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Step indicator + Next / Start pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(ACCESS_GUIDE_SLIDES.size) { idx ->
                        val active = idx == pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .width(if (active) 22.dp else 7.dp)
                                .height(7.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) colors.terracotta else colors.stone.copy(alpha = 0.55f))
                        )
                    }
                }

                AccessPrimaryPillButton(
                    text = if (isLast) "Start Focusing" else "Next",
                    icon = if (isLast) Icons.Rounded.Shield else Icons.AutoMirrored.Rounded.ArrowForward,
                    containerColor = colors.matteBlack,
                    contentColor = colors.onMatteBlack,
                    onClick = {
                        if (isLast) {
                            AccessSoundEngine.playShieldSnap(locked = true)
                            AccessHapticEngine.lockEngaged()
                            onFinish()
                        } else {
                            AccessSoundEngine.playDialTick(0.6f)
                            AccessHapticEngine.tabSelect()
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    },
                    testTag = if (isLast) "onboarding_finish_button" else "onboarding_next_button"
                )
            }
        }
    }
}

/**
 * Compact, single-sheet "What is what?" reference guide accessible anytime from "?" on Today or Settings.
 */
@Composable
fun AccessConceptLegendSheetContent(
    onReplayTour: () -> Unit,
    onClose: () -> Unit
) {
    val colors = AccessTokens.colors
    val rows = listOf(
        Triple(Icons.Rounded.Tune, "Date Dial & Arc Reactor (Today)", "Drag the curved date bezel left/right to rewind up to 14 days of real history."),
        Triple(Icons.Rounded.Shield, "Shield vs Lockdown (Shield)", "Shield toggles which apps Access watches. Lockdown strictly seals one app."),
        Triple(Icons.Rounded.Timer, "Universal Focus Lock (Shield)", "Locks ALL enabled apps via the radial dial (15m–4h). Hit sweet spots like 2h 15m for +27m Vault (max +45m)."),
        Triple(Icons.Rounded.Savings, "Time Vault & 2× Borrow (Vault)", "Unused scheduled minutes roll in (7d life). Rewards never expire. After-hours scroll costs 2×."),
        Triple(Icons.Rounded.Lock, "Strict Day (Vault)", "Hard lock-in period with a 15m shared cap across apps. Finish clean for +20m permanent Vault."),
        Triple(Icons.Rounded.Psychology, "Neural Guard & Earned Breaks", "On-device rhythm AI (no GPS). High-urge popups lock time tiles until you confirm. Focus 45m+ to earn guilt-free breaks."),
        Triple(Icons.Rounded.AutoAwesome, "Friend Voice (Neural)", "Playful roasts & sarcastic props that learn what gets you off scrolling. Switch Off / Light / Full Roast anytime."),
        Triple(Icons.Rounded.Payments, "Payment Auto-Pause (Settings)", "Pauses Shield automatically when GPay, Paytm, BHIM or banking apps open.")
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "QUICK GUIDE • WHAT IS WHAT",
            style = AccessMonoStyles.TelemetrySmall,
            color = colors.terracotta
        )
        Text(
            text = "How Access works",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.espresso
        )
        Text(
            text = "Tap any tab along the bottom bar to move between Today, Shield, Neural, Vault & Stats.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.taupe
        )
        Spacer(modifier = Modifier.height(4.dp))

        rows.forEachIndexed { idx, (icon, title, desc) ->
            if (idx > 0) {
                HorizontalDivider(
                    color = colors.stone.copy(alpha = 0.22f),
                    thickness = 0.75.dp
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.softSurface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.terracotta,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.espresso
                    )
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.taupe
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AccessSecondaryPillButton(
                text = "Replay Tour",
                icon = Icons.Rounded.Replay,
                containerColor = colors.softSurface,
                contentColor = colors.espresso,
                onClick = onReplayTour,
                modifier = Modifier.weight(1f),
                testTag = "guide_replay_tour_button"
            )
            AccessPrimaryPillButton(
                text = "Got it",
                containerColor = colors.matteBlack,
                contentColor = colors.onMatteBlack,
                onClick = onClose,
                modifier = Modifier.weight(1f),
                testTag = "guide_close_button"
            )
        }
    }
}
