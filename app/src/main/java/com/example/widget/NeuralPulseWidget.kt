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
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.R

class NeuralPulseWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NeuralPulseWidget()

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

class NeuralPulseWidget : GlanceAppWidget() {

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
            NeuralPulseWidgetContent(context = context, snapshot = snapshot, config = config)
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        applySafeWidgetFallback(context, appWidgetId, R.layout.widget_preview_neural_pulse)
    }
}

@Composable
private fun NeuralPulseWidgetContent(
    context: Context,
    snapshot: AccessWidgetSnapshot,
    config: AccessWidgetConfig
) {
    val size = LocalSize.current
    val isWide = size.width >= 225.dp
    val highRisk = snapshot.neuralRiskPercent >= snapshot.neuralThresholdPercent
    val canvasColors = AccessWidgetThemeResolver.resolveCanvasColors(
        context = context,
        config = config,
        highRisk = highRisk,
        locked = snapshot.isStrictDayToday
    )
    val sparkBitmap = AccessWidgetGraphics.renderNeuralSparklineBitmap(
        hourlyCurve = snapshot.hourlyRiskCurve,
        threshold = snapshot.neuralThresholdPercent / 100f,
        currentHour = snapshot.currentHourOfDay,
        lineColor = canvasColors.sparkLine,
        fillTopColor = canvasColors.sparkFillTop,
        thresholdColor = canvasColors.thresholdLine,
        dotOuterColor = canvasColors.dotOuter,
        widthPx = if (isWide) 320 else 220,
        heightPx = 86
    )

    GlanceTheme {
        val palette = AccessWidgetThemeResolver.resolvePalette(config)
        val localContext = LocalContext.current
        val riskTint = when {
            highRisk -> palette.accent
            snapshot.neuralRiskPercent >= 40 -> palette.copper
            else -> palette.sage
        }

        WidgetRootShell(
            palette = palette,
            padding = 12.dp,
            onClick = AccessWidgetDeepLinks.openTabAction(localContext, "neural")
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelemetryMicroLabel(text = "NEURAL PULSE", color = palette.secondaryText)
                Spacer(modifier = GlanceModifier.defaultWeight())
                StatusPillBadge(
                    text = if (isWide) snapshot.shieldStatusLabel else snapshot.neuralStageBadge,
                    backgroundColor = if (!snapshot.accessibilityEnabled) palette.accent else palette.softSurface,
                    contentColor = if (!snapshot.accessibilityEnabled) palette.onAccent else riskTint
                )
            }

            Spacer(modifier = GlanceModifier.height(4.dp))

            if (!isWide) {
                // 2x2 Compact Neural Pulse + Pay Pause
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "${snapshot.neuralRiskPercent}%",
                        style = TextStyle(
                            color = riskTint,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    Text(
                        text = "risk",
                        style = TextStyle(
                            color = palette.secondaryText,
                            fontSize = 10.sp
                        )
                    )
                }

                Image(
                    provider = ImageProvider(sparkBitmap),
                    contentDescription = "24 hour neural urge curve",
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                )

                if (config.showQuickActions) {
                    Spacer(modifier = GlanceModifier.height(4.dp))
                    WidgetActionPill(
                        label = if (snapshot.accessibilityEnabled) "Pay Pause" else "Resume Shield",
                        iconRes = R.drawable.ic_widget_pay,
                        active = !snapshot.accessibilityEnabled,
                        palette = palette,
                        onClick = if (snapshot.accessibilityEnabled) {
                            actionRunCallback<TogglePaymentPauseAction>()
                        } else {
                            AccessWidgetDeepLinks.openAccessibilitySettingsAction()
                        },
                        compact = true,
                        modifier = GlanceModifier.fillMaxWidth()
                    )
                }
            } else {
                // 3x2 / 4x2 Wide Neural Pulse + 24h Curve + Dual Controls
                BentoTile(
                    palette = palette,
                    padding = 9.dp,
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                ) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = GlanceModifier.width(86.dp)) {
                            Text(
                                text = "${snapshot.neuralRiskPercent}%",
                                style = TextStyle(
                                    color = riskTint,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                            Text(
                                text = snapshot.neuralTopDriver,
                                style = TextStyle(
                                    color = palette.secondaryText,
                                    fontSize = 9.5.sp
                                ),
                                maxLines = 2
                            )
                        }
                        Spacer(modifier = GlanceModifier.width(8.dp))
                        Image(
                            provider = ImageProvider(sparkBitmap),
                            contentDescription = "24 hour neural urge risk curve",
                            contentScale = ContentScale.FillBounds,
                            modifier = GlanceModifier
                                .defaultWeight()
                                .height(62.dp)
                        )
                    }
                }

                if (config.showQuickActions) {
                    Spacer(modifier = GlanceModifier.height(7.dp))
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
                            label = if (snapshot.accessibilityEnabled) "Pay Pause" else "Resume Shield",
                            iconRes = R.drawable.ic_widget_pay,
                            active = !snapshot.accessibilityEnabled,
                            palette = palette,
                            onClick = if (snapshot.accessibilityEnabled) {
                                actionRunCallback<TogglePaymentPauseAction>()
                            } else {
                                AccessWidgetDeepLinks.openAccessibilitySettingsAction()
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
