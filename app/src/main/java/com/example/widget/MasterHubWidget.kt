package com.example.widget

import android.content.Context
import android.graphics.Bitmap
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
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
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

class MasterHubWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MasterHubWidget()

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

class MasterHubWidget : GlanceAppWidget() {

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
            MasterHubContent(context = context, snapshot = snapshot, config = config)
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        applySafeWidgetFallback(context, appWidgetId, R.layout.widget_preview_master_hub)
    }
}

@Composable
private fun MasterHubContent(
    context: Context,
    snapshot: AccessWidgetSnapshot,
    config: AccessWidgetConfig
) {
    val size = LocalSize.current
    val isTall = size.height >= 220.dp
    val isExtraTall = size.height >= 295.dp
    val highRisk = snapshot.neuralRiskPercent >= snapshot.neuralThresholdPercent

    val canvasColors = AccessWidgetThemeResolver.resolveCanvasColors(
        context = context,
        config = config,
        highRisk = highRisk,
        locked = snapshot.isFocusLockdownActive || snapshot.isStrictDayToday
    )
    val ringBitmap: Bitmap = AccessWidgetGraphics.renderFocusRingBitmap(
        progress = snapshot.allowanceProgressRemaining,
        trackColor = canvasColors.trackColor,
        accentStartColor = canvasColors.accentStart,
        accentEndColor = canvasColors.accentEnd,
        tickColor = canvasColors.tickColor,
        sizePx = 200
    )
    val sparkBitmap: Bitmap? = if (isTall) {
        AccessWidgetGraphics.renderNeuralSparklineBitmap(
            hourlyCurve = snapshot.hourlyRiskCurve,
            threshold = snapshot.neuralThresholdPercent / 100f,
            currentHour = snapshot.currentHourOfDay,
            lineColor = canvasColors.sparkLine,
            fillTopColor = canvasColors.sparkFillTop,
            thresholdColor = canvasColors.thresholdLine,
            dotOuterColor = canvasColors.dotOuter,
            widthPx = 300,
            heightPx = 88
        )
    } else {
        null
    }

    val vaultBitmap: Bitmap? = if (isTall) {
        AccessWidgetGraphics.renderVaultChamberBitmap(
            saved7dMinutes = snapshot.expiringVaultMinutes,
            permanentMinutes = snapshot.permanentVaultMinutes,
            widthPx = 280,
            heightPx = 56
        )
    } else {
        null
    }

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
            padding = if (isTall) 13.dp else 10.dp
        ) {
            // Top editorial header bar
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(AccessWidgetDeepLinks.openTabAction(localContext, "today")),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = GlanceModifier.defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ACCESS",
                        style = TextStyle(
                            color = palette.primaryText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    StatusPillBadge(
                        text = snapshot.shieldStatusLabel,
                        backgroundColor = if (!snapshot.accessibilityEnabled || snapshot.isFocusLockdownActive || snapshot.isStrictDayToday) {
                            palette.accent
                        } else {
                            palette.softSurface
                        },
                        contentColor = if (!snapshot.accessibilityEnabled || snapshot.isFocusLockdownActive || snapshot.isStrictDayToday) {
                            palette.onAccent
                        } else {
                            palette.sage
                        }
                    )
                }

                StatusPillBadge(
                    text = "${snapshot.currentStreak}D",
                    iconRes = R.drawable.ic_widget_streak,
                    backgroundColor = palette.card,
                    contentColor = palette.accent
                )
            }

            Spacer(modifier = GlanceModifier.height(if (isTall) 9.dp else 7.dp))

            // Primary Hero Bento Row: Focus Ring + Neural Pulse
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Card: Sculptural Focus Ring & Allowance
                BentoTile(
                    palette = palette,
                    padding = if (isTall) 11.dp else 9.dp,
                    onClick = AccessWidgetDeepLinks.openTabAction(localContext, "today"),
                    modifier = GlanceModifier
                        .defaultWeight()
                        .fillMaxHeight()
                ) {
                    TelemetryMicroLabel(
                        text = if (snapshot.isFocusLockdownActive) "FOCUS LOCK" else "ALLOWANCE",
                        color = palette.secondaryText
                    )
                    Spacer(modifier = GlanceModifier.height(4.dp))
                    Box(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .defaultWeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        val ringDp = when {
                            isExtraTall -> 92.dp
                            isTall -> 78.dp
                            else -> 62.dp
                        }
                        Image(
                            provider = ImageProvider(ringBitmap),
                            contentDescription = "Focus ring progress",
                            contentScale = ContentScale.Fit,
                            modifier = GlanceModifier.size(ringDp)
                        )
                        val reactorInk = GlanceColorProvider(WarmAlabaster)
                        val reactorMuted = GlanceColorProvider(WarmAlabaster.copy(alpha = 0.72f))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = snapshot.heroAllowanceValue,
                                style = TextStyle(
                                    color = reactorInk,
                                    fontSize = if (isTall) (if (snapshot.heroAllowanceValue.length >= 4) 14.sp else 18.sp) else (if (snapshot.heroAllowanceValue.length >= 4) 11.5.sp else 15.sp),
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                            if (isTall) {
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
                    }
                    Text(
                        text = snapshot.heroAllowanceCaption,
                        style = TextStyle(
                            color = palette.secondaryText,
                            fontSize = 10.sp
                        ),
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.width(8.dp))

                // Right Card: Neural Urge Pulse (+ Sparkline on Tall, Vault combo on Compact 4x2)
                BentoTile(
                    palette = palette,
                    padding = if (isTall) 11.dp else 9.dp,
                    onClick = AccessWidgetDeepLinks.openTabAction(localContext, "neural"),
                    modifier = GlanceModifier
                        .defaultWeight()
                        .fillMaxHeight()
                ) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TelemetryMicroLabel(
                            text = "NEURAL",
                            color = palette.secondaryText
                        )
                        Spacer(modifier = GlanceModifier.defaultWeight())
                        Text(
                            text = snapshot.neuralStageBadge,
                            style = TextStyle(
                                color = riskTint,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            ),
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "${snapshot.neuralRiskPercent}%",
                            style = TextStyle(
                                color = riskTint,
                                fontSize = if (isTall) 24.sp else 20.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        Spacer(modifier = GlanceModifier.width(4.dp))
                        Text(
                            text = "urge",
                            style = TextStyle(
                                color = palette.secondaryText,
                                fontSize = 10.sp
                            ),
                            maxLines = 1
                        )
                    }

                    if (sparkBitmap != null) {
                        Spacer(modifier = GlanceModifier.height(4.dp))
                        Image(
                            provider = ImageProvider(sparkBitmap),
                            contentDescription = "24 hour urge curve",
                            contentScale = ContentScale.FillBounds,
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .defaultWeight()
                        )
                        Spacer(modifier = GlanceModifier.height(2.dp))
                        Text(
                            text = snapshot.neuralTopDriver,
                            style = TextStyle(
                                color = palette.secondaryText,
                                fontSize = 10.sp
                            ),
                            maxLines = 1
                        )
                    } else {
                        Spacer(modifier = GlanceModifier.defaultWeight())
                        Row(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .cornerRadius(12.dp)
                                .background(palette.softSurface)
                                .clickable(AccessWidgetDeepLinks.openTabAction(localContext, "vault"))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                provider = ImageProvider(R.drawable.ic_widget_vault),
                                contentDescription = "Time Vault",
                                colorFilter = ColorFilter.tint(palette.accent),
                                modifier = GlanceModifier.size(12.dp)
                            )
                            Spacer(modifier = GlanceModifier.width(4.dp))
                            Text(
                                text = "Vault ${snapshot.vaultBalanceMinutes}m",
                                style = TextStyle(
                                    color = palette.primaryText,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Secondary Bento Row (shown on 4x3 / 4x4+ sizes)
            if (isTall) {
                Spacer(modifier = GlanceModifier.height(8.dp))
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BentoTile(
                        palette = palette,
                        padding = 10.dp,
                        onClick = AccessWidgetDeepLinks.openTabAction(localContext, "vault"),
                        modifier = GlanceModifier.defaultWeight()
                    ) {
                        Row(
                            modifier = GlanceModifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                provider = ImageProvider(R.drawable.ic_widget_vault),
                                contentDescription = "Time Vault",
                                colorFilter = ColorFilter.tint(palette.accent),
                                modifier = GlanceModifier.size(15.dp)
                            )
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Column(modifier = GlanceModifier.defaultWeight()) {
                                TelemetryMicroLabel(text = "TIME VAULT", color = palette.secondaryText)
                                Text(
                                    text = "${snapshot.vaultBalanceMinutes}m saved",
                                    style = TextStyle(
                                        color = palette.primaryText,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                        if (vaultBitmap != null) {
                            Spacer(modifier = GlanceModifier.height(4.dp))
                            Image(
                                provider = ImageProvider(vaultBitmap),
                                contentDescription = "Time Vault chambers",
                                contentScale = ContentScale.FillBounds,
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .height(if (isExtraTall) 28.dp else 22.dp)
                            )
                        }
                        if (isExtraTall) {
                            Spacer(modifier = GlanceModifier.height(3.dp))
                            Text(
                                text = "${snapshot.permanentVaultMinutes}m perm • ${snapshot.expiringVaultMinutes}m 7d",
                                style = TextStyle(
                                    color = palette.secondaryText,
                                    fontSize = 9.5.sp
                                ),
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = GlanceModifier.width(8.dp))

                    BentoTile(
                        palette = palette,
                        padding = 10.dp,
                        onClick = AccessWidgetDeepLinks.openTabAction(localContext, "shield"),
                        modifier = GlanceModifier.defaultWeight()
                    ) {
                        Row(
                            modifier = GlanceModifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                provider = ImageProvider(R.drawable.ic_widget_shield),
                                contentDescription = "Blocked Urges",
                                colorFilter = ColorFilter.tint(palette.sage),
                                modifier = GlanceModifier.size(15.dp)
                            )
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Column(modifier = GlanceModifier.defaultWeight()) {
                                TelemetryMicroLabel(text = "INTERCEPTED", color = palette.secondaryText)
                                Text(
                                    text = "${snapshot.blockedToday} today",
                                    style = TextStyle(
                                        color = palette.primaryText,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                        if (isExtraTall) {
                            Spacer(modifier = GlanceModifier.height(3.dp))
                            Text(
                                text = "${snapshot.scrolledMinutes}m scrolled • ${snapshot.currentStreak}d rhythm",
                                style = TextStyle(
                                    color = palette.secondaryText,
                                    fontSize = 9.5.sp
                                ),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Interactive 1-Tap Action Dock
            if (config.showQuickActions) {
                Spacer(modifier = GlanceModifier.height(if (isTall) 9.dp else 7.dp))
                WidgetQuickActionDock(
                    snapshot = snapshot,
                    palette = palette,
                    compact = !isTall
                )
            }
        }
    }
}
