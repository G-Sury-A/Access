package com.example.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as GlanceColorProvider
import com.example.R
import com.example.ui.theme.WarmAlabaster

class FocusRingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FocusRingWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetSyncCoordinator.scheduleNextRefresh(context)
        WidgetSyncCoordinator.refreshAllWidgets(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        if (!WidgetSyncCoordinator.hasAnyWidgets(context)) {
            WidgetSyncCoordinator.cancelScheduledRefresh(context)
        }
    }
}

class FocusRingWidget : GlanceAppWidget() {

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialSnapshot = AccessWidgetSnapshotLoader.loadSnapshot(context)
        provideContent {
            val prefs = currentState<Preferences>()
            val config = AccessWidgetPrefs.fromPreferences(prefs)
            var snapshot by remember { mutableStateOf(initialSnapshot) }
            val loadedRevision = remember { mutableIntStateOf(config.revision) }
            LaunchedEffect(config.revision) {
                if (config.revision != loadedRevision.intValue) {
                    snapshot = AccessWidgetSnapshotLoader.loadSnapshot(context)
                    loadedRevision.intValue = config.revision
                }
            }
            FocusRingWidgetContent(context = context, snapshot = snapshot, config = config)
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        applySafeWidgetFallback(context, appWidgetId, R.layout.widget_preview_focus_ring)
    }
}

@Composable
private fun FocusRingWidgetContent(
    context: Context,
    snapshot: AccessWidgetSnapshot,
    config: AccessWidgetConfig
) {
    val size = LocalSize.current
    val isWide = size.width >= 225.dp
    val canvasColors = AccessWidgetThemeResolver.resolveCanvasColors(
        context = context,
        config = config,
        highRisk = snapshot.allowanceProgressRemaining < 0.25f,
        locked = snapshot.isFocusLockdownActive || snapshot.isStrictDayToday
    )
    val ringBitmap = AccessWidgetGraphics.renderFocusRingBitmap(
        progress = snapshot.allowanceProgressRemaining,
        trackColor = canvasColors.trackColor,
        accentStartColor = canvasColors.accentStart,
        accentEndColor = canvasColors.accentEnd,
        tickColor = canvasColors.tickColor,
        sizePx = 216
    )

    GlanceTheme {
        val palette = AccessWidgetThemeResolver.resolvePalette(config)
        val localContext = LocalContext.current

        WidgetRootShell(
            palette = palette,
            padding = 12.dp,
            onClick = AccessWidgetDeepLinks.openTabAction(localContext, "today")
        ) {
            if (!isWide) {
                // 2x2 Sculptural Focus Ring Card
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryMicroLabel(
                        text = if (snapshot.isFocusLockdownActive) "LOCKED" else "FOCUS RING",
                        color = palette.secondaryText
                    )
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    Text(
                        text = if (snapshot.strictModeEnabled) "STRICT" else "CALM",
                        style = TextStyle(
                            color = if (snapshot.strictModeEnabled) palette.accent else palette.sage,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    )
                }

                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        provider = ImageProvider(ringBitmap),
                        contentDescription = "Daily allowance focus ring",
                        contentScale = ContentScale.Fit,
                        modifier = GlanceModifier.size(88.dp)
                    )
                    val reactorInk = GlanceColorProvider(WarmAlabaster)
                    val reactorMuted = GlanceColorProvider(WarmAlabaster.copy(alpha = 0.72f))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = snapshot.heroAllowanceValue,
                            style = TextStyle(
                                color = reactorInk,
                                fontSize = if (snapshot.heroAllowanceValue.length >= 4) 15.sp else 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        Text(
                            text = snapshot.heroAllowanceCenterLabel,
                            style = TextStyle(
                                color = reactorMuted,
                                fontSize = 7.sp,
                                fontFamily = FontFamily.Monospace
                            ),
                            maxLines = 1
                        )
                    }
                }

                if (config.showQuickActions) {
                    WidgetActionPill(
                        label = if (snapshot.isFocusLockdownActive) {
                            "${snapshot.focusLockdownRemainingMinutes}m Active"
                        } else {
                            "25m Focus"
                        },
                        iconRes = R.drawable.ic_widget_focus,
                        active = snapshot.isFocusLockdownActive,
                        palette = palette,
                        onClick = if (snapshot.isFocusLockdownActive) {
                            AccessWidgetDeepLinks.openTabAction(localContext, "shield")
                        } else {
                            actionRunCallback<ToggleQuickFocusAction>()
                        },
                        compact = true,
                        modifier = GlanceModifier.fillMaxWidth()
                    )
                }
            } else {
                // 3x2 / 4x2 Expanded Focus Cockpit
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BentoTile(
                        palette = palette,
                        padding = 8.dp,
                        modifier = GlanceModifier
                            .width(108.dp)
                            .fillMaxHeight()
                    ) {
                        Box(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .defaultWeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                provider = ImageProvider(ringBitmap),
                                contentDescription = "Focus ring",
                                contentScale = ContentScale.Fit,
                                modifier = GlanceModifier.size(86.dp)
                            )
                            val reactorInk = GlanceColorProvider(WarmAlabaster)
                            val reactorMuted = GlanceColorProvider(WarmAlabaster.copy(alpha = 0.72f))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = snapshot.heroAllowanceValue,
                                    style = TextStyle(
                                        color = reactorInk,
                                        fontSize = if (snapshot.heroAllowanceValue.length >= 4) 13.5.sp else 17.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1
                                )
                                Text(
                                    text = snapshot.heroAllowanceCenterLabel,
                                    style = TextStyle(
                                        color = reactorMuted,
                                        fontSize = 6.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Spacer(modifier = GlanceModifier.width(10.dp))

                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxHeight(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TelemetryMicroLabel(text = "SCROLL ALLOWANCE", color = palette.secondaryText)
                        Spacer(modifier = GlanceModifier.height(3.dp))
                        Text(
                            text = snapshot.heroAllowanceCaption,
                            style = TextStyle(
                                color = palette.primaryText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        Spacer(modifier = GlanceModifier.height(2.dp))
                        Text(
                            text = "${snapshot.scrolledMinutes}m scrolled • ${snapshot.blockedToday} urges blocked",
                            style = TextStyle(
                                color = palette.secondaryText,
                                fontSize = 10.5.sp
                            ),
                            maxLines = 1
                        )
                        if (config.showQuickActions) {
                            Spacer(modifier = GlanceModifier.defaultWeight())
                            Row(modifier = GlanceModifier.fillMaxWidth()) {
                                WidgetActionPill(
                                    label = if (snapshot.strictModeEnabled) "Strict On" else "Strict",
                                    iconRes = R.drawable.ic_widget_shield,
                                    active = snapshot.strictModeEnabled,
                                    palette = palette,
                                    onClick = actionRunCallback<ToggleStrictModeAction>(),
                                    compact = true,
                                    modifier = GlanceModifier.defaultWeight()
                                )
                                Spacer(modifier = GlanceModifier.width(6.dp))
                                WidgetActionPill(
                                    label = if (snapshot.isFocusLockdownActive) {
                                        "${snapshot.focusLockdownRemainingMinutes}m"
                                    } else {
                                        "25m Lock"
                                    },
                                    iconRes = R.drawable.ic_widget_focus,
                                    active = snapshot.isFocusLockdownActive,
                                    palette = palette,
                                    onClick = if (snapshot.isFocusLockdownActive) {
                                        AccessWidgetDeepLinks.openTabAction(localContext, "shield")
                                    } else {
                                        actionRunCallback<ToggleQuickFocusAction>()
                                    },
                                    compact = true,
                                    modifier = GlanceModifier.defaultWeight()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
