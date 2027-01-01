package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.service.AccessHapticEngine
import com.example.update.AppUpdateCheckResult
import com.example.update.AppUpdateChecker
import com.example.update.AppUpdateInfo
import kotlinx.coroutines.launch
import com.example.ui.components.AccessConceptLegendSheetContent
import com.example.ui.components.AccessOnboardingTourOverlay
import com.example.ui.components.FloatingPillNavBar
import com.example.ui.components.PulsingStatusBeacon
import com.example.ui.components.StarkMotionSpecs
import com.example.ui.components.hudCornerBrackets
import com.example.ui.components.rememberReducedMotion
import com.example.ui.screens.CloudSyncSheetContent
import com.example.ui.screens.InsightsRewardsScreen
import com.example.ui.screens.NeuralEngineScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ShieldControlScreen
import com.example.ui.screens.TimeVaultScreen
import com.example.ui.screens.TodayDashboardScreen
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTheme
import com.example.ui.theme.AccessThemeMode
import com.example.ui.theme.AccessTokens
import com.example.ui.theme.MatteStoneCanvas
import com.example.ui.theme.SmokedBasaltCanvas
import com.example.viewmodel.AccessDestination
import com.example.viewmodel.AccessViewModel
import com.example.widget.AccessWidgetDeepLinks
import com.example.widget.WidgetSyncCoordinator
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val pendingWidgetTabState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingWidgetTabState.value = intent?.getStringExtra(AccessWidgetDeepLinks.EXTRA_TARGET_TAB)
        setContent {
            AccessRootHost(
                activity = this,
                pendingWidgetTab = pendingWidgetTabState.value,
                onConsumeWidgetTab = { pendingWidgetTabState.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(AccessWidgetDeepLinks.EXTRA_TARGET_TAB)?.let { target ->
            pendingWidgetTabState.value = target
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccessRootHost(
    activity: ComponentActivity,
    pendingWidgetTab: String? = null,
    onConsumeWidgetTab: () -> Unit = {},
    viewModel: AccessViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val isDark = when (state.prefs.themeMode) {
        AccessThemeMode.SYSTEM -> systemDark
        AccessThemeMode.LIGHT -> false
        AccessThemeMode.DARK -> true
    }

    // Dynamically sync status & navigation bar edge-to-edge colors with Nocturnal Dark vs Daylight mode
    DisposableEffect(isDark) {
        val barColor = if (isDark) SmokedBasaltCanvas.toArgb() else MatteStoneCanvas.toArgb()
        val style = if (isDark) {
            SystemBarStyle.dark(barColor)
        } else {
            SystemBarStyle.light(barColor, barColor)
        }
        activity.enableEdgeToEdge(
            statusBarStyle = style,
            navigationBarStyle = style
        )
        onDispose {}
    }

    AccessTheme(themeMode = state.prefs.themeMode) {
        AccessRootApp(
            viewModel = viewModel,
            pendingWidgetTab = pendingWidgetTab,
            onConsumeWidgetTab = onConsumeWidgetTab
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccessRootApp(
    viewModel: AccessViewModel,
    pendingWidgetTab: String? = null,
    onConsumeWidgetTab: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val colors = AccessTokens.colors

    var currentDestination by rememberSaveable { mutableStateOf(AccessDestination.TODAY) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showSyncSheet by rememberSaveable { mutableStateOf(false) }
    var showConceptGuide by rememberSaveable { mutableStateOf(false) }
    var forceReplayTour by rememberSaveable { mutableStateOf(false) }

    // Honor home-screen widget deep links (Today / Shield / Neural / Vault)
    LaunchedEffect(pendingWidgetTab) {
        if (!pendingWidgetTab.isNullOrBlank()) {
            AccessDestination.entries.firstOrNull { it.route == pendingWidgetTab }?.let { target ->
                showSettings = false
                currentDestination = target
            }
            onConsumeWidgetTab()
        }
    }

    // Request notification permission cleanly on API 33+ for calm shield intervention alerts
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {}
    )
    LaunchedEffect(Unit) {
        WidgetSyncCoordinator.publishGeneratedPreviewsIfSupported(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val coroutineScope = rememberCoroutineScope()
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var updateStatusText by remember { mutableStateOf("v${BuildConfig.VERSION_NAME} • Tap to check GitHub Releases") }
    var isCheckingUpdate by remember { mutableStateOf(false) }

    fun runUpdateCheck(force: Boolean) {
        if (isCheckingUpdate) return
        isCheckingUpdate = true
        coroutineScope.launch {
            when (val res = AppUpdateChecker.checkForUpdate(context, force = force)) {
                is AppUpdateCheckResult.UpdateAvailable -> {
                    availableUpdate = res.info
                    updateStatusText = "Update available: v${res.info.latestVersion}"
                }
                AppUpdateCheckResult.UpToDate -> {
                    if (force) updateStatusText = "You're up to date (v${BuildConfig.VERSION_NAME})"
                }
                AppUpdateCheckResult.Skipped -> Unit
                AppUpdateCheckResult.Throttled -> Unit
                is AppUpdateCheckResult.Error -> {
                    if (force) updateStatusText = "Check failed — try again later"
                }
            }
            isCheckingUpdate = false
        }
    }

    LaunchedEffect(Unit) {
        runUpdateCheck(force = false)
    }

    // Pause ViewModel background tick when app is backgrounded to preserve battery
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        viewModel.setAppForeground(true)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.setAppForeground(false)
    }

    // Refresh real UsageStats, Calendar & Accessibility Service state whenever returning from System Settings
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshSystemPermissions(context)
        WidgetSyncCoordinator.refreshAllWidgets(context)
    }

    // Auto-dismiss calm status banner after 3.2 seconds
    LaunchedEffect(state.feedbackMessage) {
        if (state.feedbackMessage != null) {
            delay(3200L)
            viewModel.clearFeedback()
        }
    }

    // Predictive back handling: close Settings first, otherwise return to Today tab
    BackHandler(enabled = !showSettings && currentDestination != AccessDestination.TODAY) {
        AccessHapticEngine.tabSelect()
        currentDestination = AccessDestination.TODAY
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (showSettings) {
            SettingsScreen(
                state = state,
                onBack = { showSettings = false },
                onSelectThemeMode = viewModel::setThemeMode,
                onOpenVault = {
                    showSettings = false
                    currentDestination = AccessDestination.VAULT
                },
                onToggleAutoFreeze = viewModel::toggleAutoFreeze,
                onToggleAutoPauseForPayments = viewModel::toggleAutoPauseForPayments,
                onToggleSoundEffects = viewModel::toggleSoundEffects,
                onToggleHaptics = viewModel::toggleHaptics,
                onSetNeuralAutoGuardPaused = viewModel::setNeuralAutoGuardPaused,
                onResetNeuralModel = viewModel::resetNeuralModel,
                onPauseShieldForPayment = { viewModel.pauseShieldForPayment(context) },
                onPinWidget = { kind -> viewModel.requestPinWidget(context, kind) },
                onCalendarPermissionResult = { granted ->
                    viewModel.onCalendarPermissionResult(context, granted)
                },
                onSyncCalendar = { viewModel.syncFromDeviceCalendar() },
                onOpenSyncSheet = { showSyncSheet = true },
                updateStatusText = updateStatusText,
                isCheckingUpdate = isCheckingUpdate,
                onCheckForUpdates = { runUpdateCheck(force = true) },
                onOpenGuide = { showConceptGuide = true }
            )
        } else {
            val reducedMotion = rememberReducedMotion()
            AnimatedContent(
                targetState = currentDestination,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(120)) togetherWith fadeOut(tween(100))
                    } else {
                        val forward = AccessDestination.entries.indexOf(targetState) >=
                            AccessDestination.entries.indexOf(initialState)
                        val dir = if (forward) 1 else -1
                        (fadeIn(tween(240, easing = StarkMotionSpecs.PrecisionEaseOut)) +
                            slideInHorizontally(
                                animationSpec = StarkMotionSpecs.GlideIntOffsetSpring,
                                initialOffsetX = { fullWidth -> dir * (fullWidth / 16) }
                            ) +
                            scaleIn(
                                initialScale = 0.97f,
                                animationSpec = tween(260, easing = StarkMotionSpecs.PrecisionEaseOut)
                            )) togetherWith
                            (fadeOut(tween(160)) +
                                slideOutHorizontally(
                                    animationSpec = StarkMotionSpecs.GlideIntOffsetSpring,
                                    targetOffsetX = { fullWidth -> -dir * (fullWidth / 22) }
                                ) +
                                scaleOut(targetScale = 0.985f, animationSpec = tween(160)))
                    }
                },
                label = "access_destination_motion"
            ) { destination ->
                when (destination) {
                    AccessDestination.TODAY -> TodayDashboardScreen(
                        state = state,
                        onSelectDate = viewModel::selectDate,
                        onSelectCategory = viewModel::selectCategory,
                        onToggleStrictMode = viewModel::toggleGlobalStrictMode,
                        onOpenSettings = { showSettings = true },
                        onNavigateToVault = { currentDestination = AccessDestination.VAULT },
                        onNavigateToShield = { currentDestination = AccessDestination.SHIELD },
                        onNavigateToNeural = { currentDestination = AccessDestination.NEURAL },
                        onOpenGuide = { showConceptGuide = true }
                    )

                    AccessDestination.SHIELD -> ShieldControlScreen(
                        state = state,
                        onTogglePlatformShield = viewModel::togglePlatformShield,
                        onTogglePlatformLockdown = viewModel::togglePlatformStrictLockdown,
                        onStartFocusLockdown = viewModel::startFocusLockdownFromDial,
                        onCancelFocusLockdown = viewModel::cancelFocusLockdownEarly,
                        onBorrowImpulse = viewModel::borrowImpulseMinutes,
                        onOpenSettings = { showSettings = true }
                    )

                    AccessDestination.VAULT -> TimeVaultScreen(
                        state = state,
                        onCalendarPermissionResult = { granted ->
                            viewModel.onCalendarPermissionResult(context, granted)
                        },
                        onSyncCalendar = { viewModel.syncFromDeviceCalendar() },
                        onCreateCalendarSchedule = viewModel::createCalendarSchedule,
                        onStartVaultWindowNow = viewModel::startVaultWindowNow,
                        onEndWindowEarly = viewModel::endWindowEarlyAndBank,
                        onDeleteSchedule = viewModel::deleteSchedule,
                        onCreateStrictPeriod = viewModel::createStrictPeriod,
                        onDeleteStrictPeriod = viewModel::deleteStrictPeriod,
                        onOpenSettings = { showSettings = true }
                    )

                    AccessDestination.NEURAL -> {
                        val voicePreview by viewModel.voicePreviewMessage.collectAsStateWithLifecycle()
                        val voiceSummary by viewModel.voiceBanditSummary.collectAsStateWithLifecycle()
                        NeuralEngineScreen(
                            neuralState = state.neuralState,
                            usageAccessEnabled = state.usageAccessEnabled,
                            onQuickCheckIn = viewModel::logQuickCheckIn,
                            onDeleteEvent = viewModel::deleteNeuralEvent,
                            onOpenSettings = { showSettings = true },
                            voiceIntensity = state.prefs.voiceIntensity,
                            voicePreview = voicePreview,
                            voiceBanditSummary = voiceSummary,
                            onSelectVoiceIntensity = viewModel::setVoiceIntensity,
                            onNextVoicePreview = { viewModel.previewNextFriendVoice() },
                            onRateVoice = viewModel::rateFriendVoice
                        )
                    }

                    AccessDestination.INSIGHTS -> InsightsRewardsScreen(
                        state = state,
                        onClaimAchievement = viewModel::claimAchievement,
                        onRedeemStreakFreeze = viewModel::redeemStreakFreeze,
                        onOpenSettings = { showSettings = true }
                    )
                }
            }

            // Floating centered 5-tab pill navigation bar
            FloatingPillNavBar(
                current = currentDestination,
                onSelect = { currentDestination = it },
                unclaimedRewardCount = state.unclaimedAchievementCount,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Calm floating feedback pill at top with pulsing telemetry beacon
        AnimatedVisibility(
            visible = state.feedbackMessage != null,
            enter = fadeIn(tween(200, easing = StarkMotionSpecs.PrecisionEaseOut)) +
                slideInVertically(animationSpec = StarkMotionSpecs.GlideIntOffsetSpring) { -it } +
                scaleIn(initialScale = 0.94f, animationSpec = tween(220)),
            exit = fadeOut(tween(150)) + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp, start = 20.dp, end = 20.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.matteBlack,
                shadowElevation = 10.dp,
                modifier = Modifier.hudCornerBrackets(
                    color = colors.onMatteBlack.copy(alpha = 0.22f),
                    length = 5.dp,
                    strokeWidth = 0.75.dp,
                    inset = 6.dp
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    PulsingStatusBeacon(
                        color = colors.terracotta,
                        size = 6.dp
                    )
                    Text(
                        text = state.feedbackMessage ?: "",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.onMatteBlack
                    )
                }
            }
        }
    }

    if (showSyncSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSyncSheet = false },
            sheetState = sheetState,
            containerColor = colors.card,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        ) {
            CloudSyncSheetContent(
                state = state,
                onSignedIn = viewModel::onGoogleSignedIn,
                onSignedOut = viewModel::onGoogleSignedOut,
                onTriggerSync = viewModel::triggerCloudSync
            )
        }
    }

    if (showConceptGuide) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showConceptGuide = false },
            sheetState = sheetState,
            containerColor = colors.card,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
        ) {
            AccessConceptLegendSheetContent(
                onReplayTour = {
                    showConceptGuide = false
                    forceReplayTour = true
                },
                onClose = { showConceptGuide = false }
            )
        }
    }

    if (forceReplayTour || (state.prefs.prefsLoaded && !state.prefs.onboardingCompleted)) {
        AccessOnboardingTourOverlay(
            onFinish = {
                forceReplayTour = false
                viewModel.completeOnboarding()
            }
        )
    }

    availableUpdate?.let { update ->
        AlertDialog(
            onDismissRequest = { availableUpdate = null },
            containerColor = colors.card,
            title = {
                Text(
                    text = "Update Available • v${update.latestVersion}",
                    color = colors.espresso
                )
            },
            text = {
                val notes = update.releaseNotes.ifBlank {
                    "A newer version of Access is ready to install."
                }
                Text(
                    text = "You're on v${BuildConfig.VERSION_NAME}.\n\n$notes",
                    color = colors.taupe
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        AccessHapticEngine.tapLight()
                        AppUpdateChecker.openUpdateLink(context, update)
                        availableUpdate = null
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.matteBlack,
                        contentColor = colors.onMatteBlack
                    )
                ) {
                    Text("Update Now")
                }
            },
            dismissButton = {
                androidx.compose.foundation.layout.Row {
                    TextButton(
                        onClick = {
                            AppUpdateChecker.skipVersion(context, update.tagName)
                            availableUpdate = null
                        }
                    ) {
                        Text("Skip Version", color = colors.taupe)
                    }
                    TextButton(onClick = { availableUpdate = null }) {
                        Text("Later", color = colors.espresso)
                    }
                }
            }
        )
    }
}
