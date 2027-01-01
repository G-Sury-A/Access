package com.example.ui.screens

import android.content.pm.PackageManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.example.data.local.MonitoredAppRuleEntity
import com.example.data.local.NeuralContextState
import com.example.data.local.NeuralOutcome
import com.example.data.local.NeuralPlaceTag
import com.example.data.local.NeuralTrigger
import com.example.service.AccessHapticEngine
import com.example.service.AccessSoundEngine
import com.example.ui.components.AccessPrimaryPillButton
import com.example.ui.components.AccessTopBar
import com.example.ui.components.CurvedRadialDialOverlay
import com.example.ui.components.PlatformBrandIcon
import com.example.ui.components.PulsingStatusBeacon
import com.example.ui.components.SculpturalAppEmblem
import com.example.ui.components.SettingsGearButton
import com.example.ui.components.StarkMotionSpecs
import com.example.ui.components.rememberReducedMotion
import com.example.ui.components.tactilePressScale
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTokens
import com.example.viewmodel.AccessUiState
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ShieldControlScreen(
    state: AccessUiState,
    onTogglePlatformShield: (String) -> Unit,
    onTogglePlatformLockdown: (String) -> Unit,
    onStartFocusLockdown: (durationMinutes: Int) -> Unit,
    onCancelFocusLockdown: () -> Unit,
    onBorrowImpulse: (
        targetPackage: String,
        targetName: String,
        grantedMinutes: Int,
        onDone: (Boolean, String?) -> Unit
    ) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    var showRadialDial by remember { mutableStateOf(false) }
    var borrowTargetRule by remember { mutableStateOf<MonitoredAppRuleEntity?>(null) }

    // Filter strictly to installed supported apps (respecting TikTok regional alias)
    val installedRules = remember(state.appRules, context) {
        val pm = context.packageManager
        state.appRules.filter { rule -> isAppPackageInstalled(pm, rule.packageName) }
    }
    val enabledAppCount = remember(installedRules) { installedRules.count { it.shieldEnabled } }
    val allRulesSortedByBlocks = remember(state.appRules) {
        state.appRules.sortedByDescending { it.blockedCount }
    }
    val allRulesTotalBlocked = remember(state.appRules) { state.appRules.sumOf { it.blockedCount } }

    // Start centered on multi-app phones so BOTH left & right neighboring edges peek immediately!
    val initialCenterPage = remember(installedRules.size) {
        if (installedRules.size >= 3) 1 else 0
    }
    val pagerState = rememberPagerState(
        initialPage = initialCenterPage,
        pageCount = { installedRules.size.coerceAtLeast(1) }
    )

    // Shared stacking progress (0f = full-page hero, 1f = pinned MK III sheet docked on top)
    // and shared inner scroll state so swiping horizontally preserves BOTH states seamlessly!
    val sheetProgress = remember { Animatable(0f) }
    val innerScrollState = rememberScrollState()
    val lockdownActive = state.isFocusLockdownActive
    val remainingSec = state.focusLockdownRemainingSeconds

    // Calm precision entrance paced to match the rest of the app (slightly grander than 440ms starkEntrance)
    val riseProgress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reducedMotion) {
            riseProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 580,
                    easing = StarkMotionSpecs.PrecisionEaseOut
                )
            )
        }
    }

    var lastSettledPage by remember { mutableIntStateOf(pagerState.settledPage) }
    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage != lastSettledPage) {
            lastSettledPage = pagerState.settledPage
            AccessHapticEngine.tabSelect()
            AccessSoundEngine.playDialTick(0.45f)
        }
    }

    // Subtle floating motion for the "Scroll up for breakdown" chevron
    val pulseTransition = rememberInfiniteTransition(label = "shield_chevron_float")
    val chevronOffsetY by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = -5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "chevron_y"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .statusBarsPadding()
        ) {
            // Minimal Header
            AccessTopBar(
                title = "Shield",
                subtitle = when {
                    state.isStrictDayToday ->
                        "STRICT DAY • ${formatCountdownClock(state.strictDayRemainingSeconds.toLong())} LEFT"
                    lockdownActive ->
                        "UNIVERSAL FOCUS • ${formatCountdownClock(remainingSec)}"
                    installedRules.isEmpty() ->
                        "NO SUPPORTED APPS INSTALLED"
                    else ->
                        "$enabledAppCount OF ${installedRules.size} INSTALLED GUARDED"
                },
                subtitleAccent = lockdownActive || state.isStrictDayToday,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                trailing = {
                    SettingsGearButton(
                        onClick = onOpenSettings,
                        hasSetupAlert = !state.accessibilityEnabled
                    )
                }
            )

            // Ultra-slim Accessibility setup nudge only when needed
            if (!state.accessibilityEnabled) {
                val nudgeInteraction = remember { MutableInteractionSource() }
                Surface(
                    onClick = {
                        AccessHapticEngine.tapLight()
                        onOpenSettings()
                    },
                    interactionSource = nudgeInteraction,
                    shape = RoundedCornerShape(999.dp),
                    color = colors.terracotta.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp)
                        .heightIn(min = 38.dp)
                        .tactilePressScale(nudgeInteraction)
                        .testTag("shield_setup_nudge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccessibilityNew,
                                contentDescription = "Setup needed",
                                tint = colors.terracotta,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Enable Scroll Shield in Settings",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.espresso,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "SETUP →",
                            style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.5.sp),
                            color = colors.terracotta
                        )
                    }
                }
            }

            // 1. SINGLE prominent button for Universal Focus Lock
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                if (lockdownActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AccessPrimaryPillButton(
                            text = "Universal Focus • ${formatCountdownClock(remainingSec)}",
                            icon = Icons.Rounded.Timer,
                            containerColor = colors.terracotta,
                            contentColor = colors.onTerracotta,
                            onClick = { showRadialDial = true },
                            modifier = Modifier.weight(1f),
                            testTag = "calibrate_dial_chip"
                        )
                        Surface(
                            onClick = onCancelFocusLockdown,
                            shape = CircleShape,
                            color = colors.card,
                            border = BorderStroke(0.75.dp, colors.hairline.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .size(54.dp)
                                .testTag("cancel_focus_lockdown_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "End Focus Lock early",
                                    tint = colors.espresso
                                )
                            }
                        }
                    }
                } else {
                    val label = when {
                        enabledAppCount == 1 -> "Focus Dial • 1 App"
                        enabledAppCount > 1 -> "Focus Dial • All $enabledAppCount Apps"
                        else -> "Focus Dial"
                    }
                    AccessPrimaryPillButton(
                        text = label,
                        icon = Icons.Rounded.Timer,
                        enabled = installedRules.isNotEmpty(),
                        containerColor = colors.matteBlack,
                        contentColor = colors.onMatteBlack,
                        onClick = { showRadialDial = true },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "calibrate_dial_chip"
                    )
                }
            }

            // 2. Full-page bottom-rising logo deck + PINNED stacking MK III breakdown sheet
            if (installedRules.isNotEmpty()) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val viewportH = maxHeight
                    val viewportHPx = with(density) { viewportH.toPx() }
                    val heroHeight = (viewportH - 108.dp).coerceAtLeast(380.dp)
                    val sheetPeekTopOffset = (heroHeight - 28.dp).coerceAtLeast(320.dp)
                    val dockedTopY = 82.dp
                    val stackTravelDp = (sheetPeekTopOffset - dockedTopY).coerceAtLeast(200.dp)
                    val stackTravelPx = with(density) { stackTravelDp.toPx() }.coerceAtLeast(1f)
                    // Pinned sheet frame sits crisply framed above the FloatingPillNavBar (all 4 corner rivets visible!)
                    val pinnedSheetHeight = (viewportH - dockedTopY - 100.dp).coerceAtLeast(360.dp)

                    fun animateSheetTo(target: Float) {
                        val clamped = target.coerceIn(0f, 1f)
                        AccessHapticEngine.dialDetent(if (clamped >= 0.5f) 0.85f else 0.15f)
                        AccessSoundEngine.playDialTick(if (clamped >= 0.5f) 0.65f else 0.45f)
                        scope.launch {
                            sheetProgress.animateTo(clamped, StarkMotionSpecs.InstrumentSpring)
                            if (clamped == 0f && innerScrollState.value > 0) {
                                innerScrollState.scrollTo(0)
                            }
                        }
                    }

                    val sheetNestedScroll = remember(stackTravelPx, innerScrollState, sheetProgress, scope) {
                        object : NestedScrollConnection {
                            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                                val dy = available.y
                                // Dragging UP raises the sheet first until pinned at 1f
                                if (dy < 0f && sheetProgress.value < 1f) {
                                    val remainingPx = (1f - sheetProgress.value) * stackTravelPx
                                    val consumePx = (-dy).coerceAtMost(remainingPx)
                                    val next = (sheetProgress.value + consumePx / stackTravelPx).coerceIn(0f, 1f)
                                    scope.launch { sheetProgress.snapTo(next) }
                                    return Offset(0f, -consumePx)
                                }
                                // Dragging DOWN past top of inner scroll lowers the sheet back to hero
                                if (dy > 0f && innerScrollState.value == 0 && sheetProgress.value > 0f) {
                                    val remainingPx = sheetProgress.value * stackTravelPx
                                    val consumePx = dy.coerceAtMost(remainingPx)
                                    val next = (sheetProgress.value - consumePx / stackTravelPx).coerceIn(0f, 1f)
                                    scope.launch { sheetProgress.snapTo(next) }
                                    return Offset(0f, consumePx)
                                }
                                return Offset.Zero
                            }

                            override suspend fun onPreFling(available: Velocity): Velocity {
                                val p = sheetProgress.value
                                if (p > 0.01f && p < 0.99f) {
                                    val target = when {
                                        available.y < -350f -> 1f
                                        available.y > 350f -> 0f
                                        p >= 0.35f -> 1f
                                        else -> 0f
                                    }
                                    AccessHapticEngine.dialDetent(if (target == 1f) 0.85f else 0.15f)
                                    sheetProgress.animateTo(target, StarkMotionSpecs.InstrumentSpring)
                                    if (target == 0f && innerScrollState.value > 0) {
                                        innerScrollState.scrollTo(0)
                                    }
                                    return available
                                }
                                return Velocity.Zero
                            }
                        }
                    }

                    val heroDragState = rememberDraggableState { delta ->
                        val next = (sheetProgress.value - delta / stackTravelPx).coerceIn(0f, 1f)
                        scope.launch { sheetProgress.snapTo(next) }
                    }

                    val deckRisePx = (1f - riseProgress.value) * viewportHPx * 0.96f
                    val deckScale = 0.95f + 0.05f * riseProgress.value
                    val deckAlpha = (riseProgress.value * 1.6f).coerceIn(0f, 1f)

                    HorizontalPager(
                        state = pagerState,
                        // Side padding exposes peeking edges of BOTH left & right neighbors on multi-app phones
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        pageSpacing = 12.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationY = deckRisePx
                                scaleX = deckScale
                                scaleY = deckScale
                                alpha = deckAlpha
                            }
                            .testTag("shield_emblem_pager")
                    ) { page ->
                        val rule = installedRules[page]
                        val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                        val absOffset = abs(pageOffset).coerceIn(0f, 1f)
                        val pageScale = 1f - (absOffset * 0.07f)
                        val pageAlpha = 1f - (absOffset * 0.30f)
                        val pageDropPx = absOffset * 26f

                        val stackP = sheetProgress.value.coerceIn(0f, 1f)
                        val currentSheetTopYDp = lerp(sheetPeekTopOffset, dockedTopY, stackP)
                        val isLocked = rule.shieldEnabled && (rule.strictLockdown || lockdownActive || state.isStrictDayToday)
                        val sharePct = if (allRulesTotalBlocked > 0) {
                            ((rule.blockedCount * 100f) / allRulesTotalBlocked).roundToInt()
                        } else 0
                        val shareText = if (rule.blockedCount > 0 && sharePct == 0) "<1%" else "$sharePct%"
                        val appRank = (allRulesSortedByBlocks.indexOfFirst { it.packageName == rule.packageName } + 1)
                            .coerceAtLeast(1)

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = pageScale
                                    scaleY = pageScale
                                    alpha = pageAlpha
                                    translationY = pageDropPx
                                }
                        ) {
                            // ── LAYER 0: STICKY FULL-PAGE BACKLIT LOGO ──
                            // Dragging vertically anywhere on the logo pulls the stacked sheet up!
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(heroHeight)
                                    .align(Alignment.TopCenter)
                                    .graphicsLayer {
                                        val shrink = 1f - (0.09f * stackP)
                                        scaleX = shrink
                                        scaleY = shrink
                                        translationY = -14.dp.toPx() * stackP
                                        alpha = 1f - (0.22f * stackP)
                                    }
                                    .draggable(
                                        orientation = Orientation.Vertical,
                                        state = heroDragState,
                                        onDragStopped = { velocity ->
                                            val target = when {
                                                velocity < -350f -> 1f
                                                velocity > 350f -> 0f
                                                sheetProgress.value >= 0.30f -> 1f
                                                else -> 0f
                                            }
                                            animateSheetTo(target)
                                        }
                                    )
                            ) {
                                SculpturalAppEmblem(
                                    rule = rule,
                                    isLocked = isLocked,
                                    pedestalSize = 158.dp,
                                    logoSize = 116.dp,
                                    pedestalCornerRadius = 38.dp,
                                    logoOffsetY = (-18).dp,
                                    modifier = Modifier.fillMaxSize()
                                )

                                // Top-left share & rank etched telemetry badge
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(16.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colors.frostedPill)
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = if (allRulesTotalBlocked > 0) "$shareText SHARE • #$appRank" else "GUARD #$appRank",
                                        style = AccessMonoStyles.TelemetrySmall,
                                        color = if (appRank == 1 && rule.blockedCount > 0) colors.terracotta else colors.espresso
                                    )
                                }

                                // Atmospheric depth scrim fades in behind the stacked sheet
                                if (stackP > 0.01f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(32.dp))
                                            .background(
                                                Color.Black.copy(
                                                    alpha = (if (colors.isDark) 0.44f else 0.22f) * stackP
                                                )
                                            )
                                    )
                                }
                            }

                            // Status pill + Scroll-up cue positioned directly above the sheet lip
                            val heroControlsAlpha = (1f - stackP * 2.5f).coerceIn(0f, 1f)
                            if (heroControlsAlpha > 0.02f) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(sheetPeekTopOffset)
                                        .padding(horizontal = 16.dp)
                                        .padding(bottom = 14.dp)
                                        .graphicsLayer { alpha = heroControlsAlpha },
                                    verticalArrangement = Arrangement.Bottom,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    val pillBg = if (isLocked) colors.matteBlack else colors.frostedPill
                                    val pillFg = if (isLocked) colors.onMatteBlack else colors.espresso
                                    val dotColor = when {
                                        isLocked -> colors.terracotta
                                        rule.shieldEnabled -> colors.sage
                                        else -> colors.stone
                                    }
                                    val statusWord = when {
                                        !rule.shieldEnabled -> "Paused"
                                        state.isStrictDayToday -> "Strict Day"
                                        lockdownActive -> "Focus Lock"
                                        rule.strictLockdown -> "Lockdown"
                                        else -> "Guarded"
                                    }

                                    val pillInteraction = remember { MutableInteractionSource() }
                                    Surface(
                                        onClick = { onTogglePlatformShield(rule.packageName) },
                                        interactionSource = pillInteraction,
                                        shape = RoundedCornerShape(999.dp),
                                        color = pillBg,
                                        shadowElevation = 8.dp,
                                        modifier = Modifier
                                            .heightIn(min = 46.dp)
                                            .tactilePressScale(pillInteraction)
                                            .testTag("emblem_status_pill_${rule.shortCode.lowercase()}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (isLocked) {
                                                PulsingStatusBeacon(color = dotColor, size = 7.dp)
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(dotColor)
                                                )
                                            }
                                            Text(
                                                text = "${rule.displayName} — $statusWord",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = pillFg,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { animateSheetTo(1f) }
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                            .graphicsLayer { translationY = chevronOffsetY },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowUp,
                                            contentDescription = "Stack ${rule.displayName} breakdown",
                                            tint = colors.terracotta,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "SCROLL UP FOR ${rule.shortCode} BREAKDOWN",
                                            style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 9.sp),
                                            color = colors.espresso.copy(alpha = 0.72f)
                                        )
                                    }
                                }
                            }

                            // ── LAYER 1: PINNED STACKED MK III BREAKDOWN SHEET ──
                            // Shell, handle, header, corner arcs & rivets stay PINNED once stacked;
                            // only the inner details scroll!
                            StarkPinnedBreakdownSheet(
                                rule = rule,
                                state = state,
                                totalRulesCount = allRulesSortedByBlocks.size,
                                allRulesTotalBlocked = allRulesTotalBlocked,
                                appRank = appRank,
                                stackProgress = stackP,
                                lockdownActive = lockdownActive,
                                innerScrollState = innerScrollState,
                                headerDragState = heroDragState,
                                onHeaderDragStopped = { velocity ->
                                    val target = when {
                                        velocity < -350f -> 1f
                                        velocity > 350f -> 0f
                                        sheetProgress.value >= 0.35f -> 1f
                                        else -> 0f
                                    }
                                    animateSheetTo(target)
                                },
                                onToggleSheet = { animateSheetTo(if (stackP > 0.5f) 0f else 1f) },
                                onToggleShield = { onTogglePlatformShield(rule.packageName) },
                                onToggleLockdown = { onTogglePlatformLockdown(rule.packageName) },
                                onBorrowClick = { borrowTargetRule = rule },
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .offset { IntOffset(0, currentSheetTopYDp.roundToPx()) }
                                    .height(pinnedSheetHeight)
                                    .nestedScroll(sheetNestedScroll)
                            )
                        }
                    }

                    // Tap peeking top logo band when stacked to glide smoothly back to full-page hero
                    if (sheetProgress.value > 0.80f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(dockedTopY)
                                .align(Alignment.TopCenter)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { animateSheetTo(0f) }
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    BentoCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = colors.sage,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "No short-video apps installed",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "Access automatically shows installed apps from Instagram, YouTube, TikTok, Facebook, Snapchat, X, and Reddit.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.taupe,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // Universal Focus Lock Curved Radial Dial Overlay
        AnimatedVisibility(
            visible = showRadialDial,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            CurvedRadialDialOverlay(
                initialMinutes = if (lockdownActive) state.userState.focusLockdownDurationMins.coerceIn(15, 240) else 120,
                guardedAppCount = enabledAppCount,
                onDismiss = { showRadialDial = false },
                onConfirm = { mins ->
                    showRadialDial = false
                    onStartFocusLockdown(mins)
                }
            )
        }

        // In-app 2× Vault Interest Impulse Borrow Modal
        borrowTargetRule?.let { targetRule ->
            ImpulseBorrowPopupDialog(
                platformPackageName = targetRule.packageName,
                platformName = targetRule.displayName,
                vaultBalanceMinutes = state.userState.vaultBalanceMinutes,
                isStrictDayToday = state.isStrictDayToday,
                isFocusLockdownActive = lockdownActive,
                onDismissStayFocused = { borrowTargetRule = null },
                onBorrowMinutes = { mins ->
                    onBorrowImpulse(targetRule.packageName, targetRule.displayName, mins) { success, _ ->
                        if (success) borrowTargetRule = null
                    }
                }
            )
        }
    }
}

/**
 * Pinned Stark-engineered MK III telemetry sheet shell.
 * When stacked (`stackProgress == 1f`), the outer titanium card, handle, header, corner rivets,
 * and progressive aerospace corner arcs remain pinned on screen while ONLY the inner details scroll.
 */
@Composable
private fun StarkPinnedBreakdownSheet(
    rule: MonitoredAppRuleEntity,
    state: AccessUiState,
    totalRulesCount: Int,
    allRulesTotalBlocked: Int,
    appRank: Int,
    stackProgress: Float,
    lockdownActive: Boolean,
    innerScrollState: androidx.compose.foundation.ScrollState,
    headerDragState: androidx.compose.foundation.gestures.DraggableState,
    onHeaderDragStopped: (Float) -> Unit,
    onToggleSheet: () -> Unit,
    onToggleShield: () -> Unit,
    onToggleLockdown: () -> Unit,
    onBorrowClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    val shareRatio = if (allRulesTotalBlocked > 0) {
        (rule.blockedCount.toFloat() / allRulesTotalBlocked.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val sharePctRounded = (shareRatio * 100f).roundToInt()
    val sharePctText = if (rule.blockedCount > 0 && sharePctRounded == 0) "<1%" else "$sharePctRounded%"
    val otherBlockedCount = (allRulesTotalBlocked - rule.blockedCount).coerceAtLeast(0)

    // Deep per-app telemetry computed strictly from real Room neural events & schedules
    val appEvents = remember(state.neuralState.recentEvents, rule.packageName) {
        state.neuralState.recentEvents.filter { ev ->
            val normEv = if (ev.targetPackage == "com.ss.android.ugc.trill") "com.zhiliaoapp.musically" else ev.targetPackage
            normEv == rule.packageName
        }
    }
    val blockedEvents = remember(appEvents) { appEvents.count { it.outcome == NeuralOutcome.BLOCKED.name } }
    val scrolledEvents = remember(appEvents) { appEvents.count { it.outcome == NeuralOutcome.SCROLLED.name } }
    val resistedEvents = remember(appEvents) { appEvents.count { it.outcome == NeuralOutcome.RESISTED.name } }
    val outOfPatternCount = remember(appEvents) { appEvents.count { it.isOutOfPattern } }
    val totalSignalOutcomes = blockedEvents + scrolledEvents + resistedEvents
    val resistRatePct = if (totalSignalOutcomes > 0) {
        (((blockedEvents + resistedEvents) * 100f) / totalSignalOutcomes).roundToInt()
    } else null
    val avgSessionSeconds = remember(appEvents) {
        val withDur = appEvents.filter { it.sessionDurationSeconds > 0 }
        if (withDur.isNotEmpty()) withDur.map { it.sessionDurationSeconds }.average().roundToInt() else 0
    }
    val avgUrgeIntensity = remember(appEvents) {
        if (appEvents.isNotEmpty()) appEvents.map { it.urgeIntensity }.average() else null
    }
    val peakDayLabel = remember(appEvents) {
        val dayKey = appEvents
            .filter { it.outcome == NeuralOutcome.BLOCKED.name || it.outcome == NeuralOutcome.SCROLLED.name }
            .groupingBy { it.dayOfWeek }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
        when (dayKey) {
            Calendar.SUNDAY -> "Sun"
            Calendar.MONDAY -> "Mon"
            Calendar.TUESDAY -> "Tue"
            Calendar.WEDNESDAY -> "Wed"
            Calendar.THURSDAY -> "Thu"
            Calendar.FRIDAY -> "Fri"
            Calendar.SATURDAY -> "Sat"
            else -> null
        }
    }
    val hourlyBuckets = remember(appEvents) {
        IntArray(24).also { arr ->
            appEvents.forEach { ev ->
                if (ev.hourOfDay in 0..23 &&
                    (ev.outcome == NeuralOutcome.BLOCKED.name || ev.outcome == NeuralOutcome.SCROLLED.name)
                ) {
                    arr[ev.hourOfDay]++
                }
            }
        }
    }
    val peakHourIdx = remember(hourlyBuckets) {
        val maxVal = hourlyBuckets.maxOrNull() ?: 0
        if (maxVal > 0) hourlyBuckets.indexOfFirst { it == maxVal } else -1
    }
    val peakHourLabel = remember(peakHourIdx) {
        if (peakHourIdx < 0) "Quiet" else when {
            peakHourIdx == 0 -> "12 AM"
            peakHourIdx < 12 -> "$peakHourIdx AM"
            peakHourIdx == 12 -> "12 PM"
            else -> "${peakHourIdx - 12} PM"
        }
    }
    val topContext = remember(appEvents) {
        appEvents
            .groupingBy { it.contextState }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.let { raw -> NeuralContextState.entries.firstOrNull { it.name == raw }?.shortLabel }
    }
    val topPlace = remember(appEvents) {
        appEvents
            .filter { it.placeTag != NeuralPlaceTag.UNTAGGED.name }
            .groupingBy { it.placeTag }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.let { raw -> NeuralPlaceTag.entries.firstOrNull { it.name == raw }?.label }
    }
    val topTrigger = remember(appEvents) {
        appEvents
            .filter { it.trigger != NeuralTrigger.AUTO_SIGNAL.name }
            .groupingBy { it.trigger }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.let { raw -> NeuralTrigger.entries.firstOrNull { it.name == raw }?.label }
    }
    val scheduledTodayMins = remember(state.schedules, rule.packageName) {
        state.schedules
            .filter { it.targetPackage == rule.packageName || it.targetPackage == "ALL" }
            .sumOf { it.durationMinutes }
    }

    // Staggered scroll-linked motion helpers
    fun localReveal(start: Float, end: Float): Float =
        ((stackProgress - start) / (end - start).coerceAtLeast(0.05f)).coerceIn(0f, 1f)

    val cardShape = RoundedCornerShape(30.dp)
    Surface(
        shape = cardShape,
        color = colors.card,
        border = BorderStroke(
            width = 0.85.dp,
            color = colors.terracotta.copy(alpha = 0.16f + 0.24f * stackProgress)
        ),
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = (10 + (14 * stackProgress)).dp,
                shape = cardShape,
                ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.58f else 0.20f),
                spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.65f else 0.24f)
            )
            .testTag("shield_detail_deck_${rule.shortCode.lowercase()}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    // Machined anodized horizontal micro-grain striations
                    val grainStep = 3.4.dp.toPx()
                    var gy = grainStep
                    var alt = false
                    val gLight = Color.White.copy(alpha = if (colors.isDark) 0.022f else 0.018f)
                    val gDark = Color.Black.copy(alpha = if (colors.isDark) 0.045f else 0.018f)
                    while (gy < size.height) {
                        drawLine(if (alt) gLight else gDark, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 0.7.dp.toPx())
                        alt = !alt
                        gy += grainStep
                    }
                    // Ambient corner radial glow intensifies subtly as sheet stacks on logo
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.terracotta.copy(alpha = (if (colors.isDark) 0.16f else 0.09f) * (0.4f + 0.6f * stackProgress)),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.16f, size.height * 0.06f),
                            radius = size.width * 0.78f
                        )
                    )
                    // 4 precision corner micro-rivets + progressive aerospace corner arcs (stay pinned!)
                    val rivOff = 13.dp.toPx()
                    val rivR = 1.8.dp.toPx()
                    val rivRim = if (colors.isDark) Color.White.copy(alpha = 0.36f) else colors.espresso.copy(alpha = 0.24f)
                    val rivCore = if (colors.isDark) Color(0xFF0F0D0C) else Color(0xFFD2CAC2)
                    listOf(
                        Offset(rivOff, rivOff),
                        Offset(size.width - rivOff, rivOff),
                        Offset(size.width - rivOff, size.height - rivOff),
                        Offset(rivOff, size.height - rivOff)
                    ).forEach { c ->
                        drawCircle(rivCore, rivR, c)
                        drawCircle(rivRim, rivR, c, style = Stroke(0.8.dp.toPx()))
                    }
                    val arcSweep = 18f + 38f * stackProgress
                    val arcPad = 5.dp.toPx()
                    val d = 44.dp.toPx()
                    val arcStroke = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                    val arcColor = colors.terracotta.copy(alpha = (if (colors.isDark) 0.48f else 0.36f) * (0.4f + 0.6f * stackProgress))
                    drawArc(arcColor, 192f, arcSweep, false, Offset(arcPad, arcPad), Size(d, d), style = arcStroke)
                    drawArc(arcColor, 288f, arcSweep, false, Offset(size.width - arcPad - d, arcPad), Size(d, d), style = arcStroke)
                    drawArc(arcColor, 14f, arcSweep, false, Offset(size.width - arcPad - d, size.height - arcPad - d), Size(d, d), style = arcStroke)
                    drawArc(arcColor, 108f, arcSweep, false, Offset(arcPad, size.height - arcPad - d), Size(d, d), style = arcStroke)
                }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // ── PINNED HEADER (Handle + Brand + Rank) — Drag up/down to stack or collapse! ──
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = headerDragState,
                            onDragStopped = { velocity -> onHeaderDragStopped(velocity) }
                        )
                        .padding(horizontal = 18.dp)
                        .padding(top = 10.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onToggleSheet
                            )
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.terracotta.copy(alpha = 0.55f + 0.35f * stackProgress))
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PlatformBrandIcon(
                            packageName = rule.packageName,
                            contentDescription = "${rule.displayName} logo",
                            size = 42.dp,
                            cornerRadius = 12.dp,
                            dimmed = !rule.shieldEnabled
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${rule.shortCode} • INTERCEPTION MK III",
                                style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.8.sp),
                                color = colors.terracotta
                            )
                            Text(
                                text = rule.displayName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.espresso,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = shortFormScopeCaption(rule.packageName),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.taupe,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.softSurface
                        ) {
                            Text(
                                text = "#$appRank OF $totalRulesCount",
                                style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.6.sp),
                                color = if (appRank == 1 && rule.blockedCount > 0) colors.terracotta else colors.espresso,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(
                    color = colors.stone.copy(alpha = 0.18f),
                    thickness = 0.75.dp,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )

                // ── SCROLLABLE INNER DETAILS VIEWPORT ──
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(innerScrollState)
                            .padding(horizontal = 18.dp)
                            .padding(top = 14.dp, bottom = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Hero Percentage Share Arc (clean, focused solely on this app!)
                        val pShare = localReveal(0.05f, 0.55f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = 0.55f + 0.45f * pShare
                                    translationY = (1f - pShare) * 18f
                                }
                                .clip(RoundedCornerShape(20.dp))
                                .background(colors.softSurface)
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            val animatedSweep = shareRatio * 360f * (0.35f + 0.65f * pShare)
                            Box(
                                modifier = Modifier.size(84.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val strokeW = 7.5.dp.toPx()
                                    drawArc(
                                        color = colors.stone.copy(alpha = if (colors.isDark) 0.28f else 0.22f),
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                                    )
                                    if (animatedSweep > 1f) {
                                        drawArc(
                                            color = colors.terracotta,
                                            startAngle = -90f,
                                            sweepAngle = animatedSweep,
                                            useCenter = false,
                                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = sharePctText,
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 20.sp
                                        ),
                                        color = if (rule.blockedCount > 0) colors.terracotta else colors.espresso
                                    )
                                    Text(
                                        text = "SHARE",
                                        style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 7.5.sp),
                                        color = colors.taupe
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "INTERCEPTION SHARE",
                                    style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.4.sp),
                                    color = colors.taupe
                                )
                                Text(
                                    text = if (allRulesTotalBlocked > 0) {
                                        "${rule.blockedCount} of $allRulesTotalBlocked blocks"
                                    } else {
                                        "0 blocks"
                                    },
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.espresso
                                )
                                if (allRulesTotalBlocked > 0) {
                                    Text(
                                        text = "$otherBlockedCount across other apps",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.taupe,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // 3-KPI Telemetry Strip
                        val pKpi = localReveal(0.18f, 0.72f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .graphicsLayer {
                                    alpha = 0.50f + 0.50f * pKpi
                                    translationY = (1f - pKpi) * 20f
                                },
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppMiniStatBox("DAILY CAP", "${rule.dailyCapMinutes}m", "limit", colors.terracotta, Modifier.weight(1f).fillMaxHeight())
                            AppMiniStatBox("PEAK HOUR", peakHourLabel, peakDayLabel ?: (topContext ?: ""), colors.espresso, Modifier.weight(1f).fillMaxHeight())
                            AppMiniStatBox("WINDOW", "${scheduledTodayMins}m", if (scheduledTodayMins > 0) "planned" else "locked", colors.sageInk, Modifier.weight(1f).fillMaxHeight())
                        }

                        // 24-Hour App Activity Histogram
                        val pHist = localReveal(0.28f, 0.88f)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = 0.48f + 0.52f * pHist
                                    translationY = (1f - pHist) * 22f
                                }
                                .clip(RoundedCornerShape(16.dp))
                                .background(colors.softSurface)
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("24H APP ACTIVITY", style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.8.sp), color = colors.espresso)
                                if (appEvents.isNotEmpty()) {
                                    Text(
                                        text = "${appEvents.size} SIGNALS",
                                        style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.8.sp),
                                        color = if (peakHourIdx >= 0) colors.terracotta else colors.taupe
                                    )
                                }
                            }

                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                            ) {
                                val maxCount = (hourlyBuckets.maxOrNull() ?: 0).coerceAtLeast(1)
                                val barCount = 24
                                val gap = 2.5.dp.toPx()
                                val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
                                val baselineY = size.height - 1.dp.toPx()

                                drawLine(
                                    color = colors.stone.copy(alpha = 0.35f),
                                    start = Offset(0f, baselineY),
                                    end = Offset(size.width, baselineY),
                                    strokeWidth = 1.dp.toPx()
                                )
                                for (h in 0 until barCount) {
                                    val count = hourlyBuckets[h]
                                    val ratio = if (count == 0) 0.08f else (count.toFloat() / maxCount.toFloat()).coerceIn(0.22f, 1f)
                                    val barH = ratio * (size.height - 6.dp.toPx()) * (0.45f + 0.55f * pHist)
                                    val x = h * (barW + gap)
                                    val barColor = when {
                                        h == peakHourIdx && count > 0 -> colors.terracotta
                                        count > 0 -> colors.espresso.copy(alpha = 0.72f)
                                        else -> colors.stone.copy(alpha = 0.28f)
                                    }
                                    drawRoundRect(
                                        color = barColor,
                                        topLeft = Offset(x, baselineY - barH),
                                        size = Size(barW, barH),
                                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                listOf("12A", "6A", "12P", "6P", "11P").forEach { lbl ->
                                    Text(lbl, style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.sp), color = colors.taupe)
                                }
                            }
                        }

                        // Signal Outcomes
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppMiniStatBox("BLOCKED", "$blockedEvents", "", colors.terracotta, Modifier.weight(1f).fillMaxHeight())
                            AppMiniStatBox("SCROLLED", "$scrolledEvents", if (avgSessionSeconds > 0) formatShortDur(avgSessionSeconds) else "", colors.espresso, Modifier.weight(1f).fillMaxHeight())
                            AppMiniStatBox(
                                "RESIST RATE",
                                if (resistRatePct != null) "$resistRatePct%" else "—",
                                if (resistedEvents > 0) "$resistedEvents resisted" else "",
                                colors.sageInk,
                                Modifier.weight(1f).fillMaxHeight()
                            )
                        }

                        if (appEvents.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.softSurface.copy(alpha = 0.7f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val patternParts = buildList {
                                    if (topContext != null) add("Mode: $topContext")
                                    if (topPlace != null) add("Place: $topPlace")
                                    if (topTrigger != null) add("Trigger: $topTrigger")
                                }
                                if (patternParts.isNotEmpty()) {
                                    Text(
                                        text = patternParts.joinToString(" • "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.espresso
                                    )
                                }
                                val metaParts = buildList {
                                    if (avgUrgeIntensity != null) add("Avg urge ${String.format(Locale.US, "%.1f", avgUrgeIntensity)}/5")
                                    if (peakDayLabel != null) add("Peak $peakDayLabel")
                                    if (outOfPatternCount > 0) add("$outOfPatternCount off-pattern")
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(
                                        text = metaParts.joinToString(" • "),
                                        style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.4.sp),
                                        color = colors.taupe
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = colors.stone.copy(alpha = 0.22f), thickness = 0.75.dp)

                        // Per-App Control Deck
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Accessibility Shield", style = MaterialTheme.typography.titleSmall, color = colors.espresso)
                                    Text("Watch ${shortFormScopeTag(rule.packageName).lowercase()}", style = MaterialTheme.typography.bodySmall, color = colors.taupe)
                                }
                                Switch(
                                    checked = rule.shieldEnabled,
                                    onCheckedChange = { onToggleShield() },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = colors.onTerracotta,
                                        checkedTrackColor = colors.terracotta,
                                        uncheckedThumbColor = colors.taupe,
                                        uncheckedTrackColor = colors.softSurface,
                                        uncheckedBorderColor = colors.stone.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier
                                        .semantics { contentDescription = "Toggle Accessibility blocking for ${rule.displayName}" }
                                        .testTag("sheet_shield_switch_${rule.shortCode.lowercase()}")
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Strict App Lockdown", style = MaterialTheme.typography.titleSmall, color = colors.espresso)
                                    Text("Seals this app even on schedule", style = MaterialTheme.typography.bodySmall, color = colors.taupe)
                                }
                                Switch(
                                    checked = rule.shieldEnabled && rule.strictLockdown,
                                    enabled = rule.shieldEnabled,
                                    onCheckedChange = { onToggleLockdown() },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = colors.onTerracotta,
                                        checkedTrackColor = colors.matteBlack,
                                        uncheckedThumbColor = colors.taupe,
                                        uncheckedTrackColor = colors.softSurface,
                                        uncheckedBorderColor = colors.stone.copy(alpha = 0.45f)
                                    ),
                                    modifier = Modifier.testTag("platform_lockdown_toggle")
                                )
                            }
                        }

                        // Quick 2× Vault Borrow Action for this app
                        AccessPrimaryPillButton(
                            text = if (lockdownActive) "Borrow Locked" else "Vault Borrow (2×)",
                            icon = if (lockdownActive) Icons.Rounded.Lock else Icons.Rounded.Bolt,
                            containerColor = if (lockdownActive) colors.softSurface else colors.terracotta,
                            contentColor = if (lockdownActive) colors.espresso else colors.onTerracotta,
                            onClick = onBorrowClick,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "impulse_borrow_button"
                        )
                    }

                    // Soft top/bottom edge fade inside the pinned scroll viewport
                    if (innerScrollState.value > 4) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(12.dp)
                                .align(Alignment.TopCenter)
                                .background(Brush.verticalGradient(listOf(colors.card, Color.Transparent)))
                        )
                    }
                    if (innerScrollState.value < innerScrollState.maxValue - 4) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                                .align(Alignment.BottomCenter)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, colors.card)))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppMiniStatBox(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = AccessTokens.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.softSurface)
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.sp),
            color = colors.taupe,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1
        )
        if (sub.isNotEmpty()) {
            Text(
                text = sub,
                style = AccessMonoStyles.TelemetrySmall.copy(fontSize = 8.sp),
                color = colors.taupe,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatShortDur(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 60) "${s / 60}m ${s % 60}s avg" else "${s}s avg"
}

private fun isAppPackageInstalled(pm: PackageManager, packageName: String): Boolean {
    val candidates = if (packageName == "com.zhiliaoapp.musically") {
        listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
    } else {
        listOf(packageName)
    }
    return candidates.any { pkg ->
        runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
    }
}

private fun shortFormScopeTag(packageName: String): String = when (packageName) {
    "com.instagram.android" -> "REELS ONLY"
    "com.google.android.youtube" -> "SHORTS ONLY"
    "com.zhiliaoapp.musically" -> "SHORT FEED"
    "com.facebook.katana" -> "REELS ONLY"
    "com.snapchat.android" -> "SPOTLIGHT ONLY"
    "com.twitter.android" -> "VIDEO FEED"
    "com.reddit.frontpage" -> "WATCH FEED"
    else -> "SHORT-FORM"
}

private fun shortFormScopeCaption(packageName: String): String = when (packageName) {
    "com.instagram.android" -> "Reels only • Feed & DMs open"
    "com.google.android.youtube" -> "Shorts only • Videos stay open"
    "com.zhiliaoapp.musically" -> "Short video feed only"
    "com.facebook.katana" -> "Reels only • Feed stays open"
    "com.snapchat.android" -> "Spotlight only • Chats open"
    "com.twitter.android" -> "Short video feed only"
    "com.reddit.frontpage" -> "Watch video feed only"
    else -> "Short-form video feeds only"
}

fun formatCountdownClock(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val h = safe / 3600L
    val m = (safe % 3600L) / 60L
    val s = safe % 60L
    return if (h > 0L) {
        "${h}:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    } else {
        "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    }
}
