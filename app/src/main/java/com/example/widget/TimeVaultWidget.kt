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
import androidx.glance.ColorFilter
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
import com.example.R

class TimeVaultWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TimeVaultWidget()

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

class TimeVaultWidget : GlanceAppWidget() {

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
            TimeVaultWidgetContent(snapshot = snapshot, config = config)
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        applySafeWidgetFallback(context, appWidgetId, R.layout.widget_preview_time_vault)
    }
}

@Composable
private fun TimeVaultWidgetContent(
    snapshot: AccessWidgetSnapshot,
    config: AccessWidgetConfig
) {
    val size = LocalSize.current
    val isStrip = size.height < 105.dp
    val isWide = size.width >= 225.dp
    val chamberBitmap = if (!isStrip) {
        AccessWidgetGraphics.renderVaultChamberBitmap(
            saved7dMinutes = snapshot.expiringVaultMinutes,
            permanentMinutes = snapshot.permanentVaultMinutes,
            widthPx = 300,
            heightPx = 60
        )
    } else {
        null
    }

    GlanceTheme {
        val palette = AccessWidgetThemeResolver.resolvePalette(config)
        val localContext = LocalContext.current

        WidgetRootShell(
            palette = palette,
            padding = if (isStrip) 10.dp else 12.dp,
            onClick = AccessWidgetDeepLinks.openTabAction(localContext, "vault")
        ) {
            if (isStrip) {
                // 2x1 / 4x1 Ultra-clean horizontal Vault & Streak capsule
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_vault),
                        contentDescription = "Time Vault",
                        colorFilter = ColorFilter.tint(palette.accent),
                        modifier = GlanceModifier.size(18.dp)
                    )
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        TelemetryMicroLabel(text = "TIME VAULT", color = palette.secondaryText)
                        Text(
                            text = "${snapshot.vaultBalanceMinutes}m",
                            style = TextStyle(
                                color = palette.primaryText,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                    if (isWide) {
                        StatusPillBadge(
                            text = "${snapshot.blockedToday} BLOCKED",
                            backgroundColor = palette.card,
                            contentColor = palette.sage
                        )
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                    StatusPillBadge(
                        text = "${snapshot.currentStreak}D",
                        iconRes = R.drawable.ic_widget_streak,
                        backgroundColor = palette.accent,
                        contentColor = palette.onAccent
                    )
                }
            } else if (!isWide) {
                // 2x2 Vault & Streak Bento
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryMicroLabel(text = "TIME VAULT", color = palette.secondaryText)
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    StatusPillBadge(
                        text = "${snapshot.currentStreak}D",
                        iconRes = R.drawable.ic_widget_streak,
                        backgroundColor = palette.accent,
                        contentColor = palette.onAccent
                    )
                }

                Spacer(modifier = GlanceModifier.height(6.dp))

                BentoTile(
                    palette = palette,
                    padding = 10.dp,
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                ) {
                    Text(
                        text = "${snapshot.vaultBalanceMinutes}m",
                        style = TextStyle(
                            color = palette.primaryText,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(
                        text = "${snapshot.permanentVaultMinutes}m perm • ${snapshot.expiringVaultMinutes}m 7d",
                        style = TextStyle(
                            color = palette.secondaryText,
                            fontSize = 9.5.sp
                        ),
                        maxLines = 1
                    )
                    if (chamberBitmap != null) {
                        Spacer(modifier = GlanceModifier.height(6.dp))
                        Image(
                            provider = ImageProvider(chamberBitmap),
                            contentDescription = "Time Vault storage chambers",
                            contentScale = ContentScale.FillBounds,
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .height(28.dp)
                        )
                    }
                    Spacer(modifier = GlanceModifier.defaultWeight())
                    Text(
                        text = "${snapshot.blockedToday} urges intercepted",
                        style = TextStyle(
                            color = palette.sage,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                }
            } else {
                // 3x2 / 4x2 Dual Bento Vault + Momentum
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BentoTile(
                        palette = palette,
                        padding = 11.dp,
                        onClick = AccessWidgetDeepLinks.openTabAction(localContext, "vault"),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxHeight()
                    ) {
                        TelemetryMicroLabel(text = "TIME VAULT", color = palette.secondaryText)
                        Spacer(modifier = GlanceModifier.height(4.dp))
                        Text(
                            text = "${snapshot.vaultBalanceMinutes}m",
                            style = TextStyle(
                                color = palette.primaryText,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        if (chamberBitmap != null) {
                            Spacer(modifier = GlanceModifier.height(6.dp))
                            Image(
                                provider = ImageProvider(chamberBitmap),
                                contentDescription = "Time Vault storage chambers",
                                contentScale = ContentScale.FillBounds,
                                modifier = GlanceModifier
                                    .fillMaxWidth()
                                    .height(30.dp)
                            )
                        }
                        Spacer(modifier = GlanceModifier.defaultWeight())
                        val expiryText = if (snapshot.nextExpiryLabel.isNotBlank()) {
                            "${snapshot.permanentVaultMinutes}m perm • ${snapshot.nextExpiryLabel} left"
                        } else {
                            "${snapshot.permanentVaultMinutes}m permanent"
                        }
                        Text(
                            text = expiryText,
                            style = TextStyle(
                                color = palette.secondaryText,
                                fontSize = 10.sp
                            ),
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = GlanceModifier.width(8.dp))

                    BentoTile(
                        palette = palette,
                        padding = 11.dp,
                        onClick = AccessWidgetDeepLinks.openTabAction(localContext, "shield"),
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxHeight()
                    ) {
                        Row(
                            modifier = GlanceModifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TelemetryMicroLabel(text = "STREAK", color = palette.secondaryText)
                            Spacer(modifier = GlanceModifier.defaultWeight())
                            Image(
                                provider = ImageProvider(R.drawable.ic_widget_streak),
                                contentDescription = "Streak",
                                colorFilter = ColorFilter.tint(palette.accent),
                                modifier = GlanceModifier.size(14.dp)
                            )
                        }
                        Spacer(modifier = GlanceModifier.height(2.dp))
                        Text(
                            text = "${snapshot.currentStreak} days",
                            style = TextStyle(
                                color = palette.primaryText,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        Text(
                            text = "${snapshot.blockedToday} urges blocked today",
                            style = TextStyle(
                                color = palette.sage,
                                fontSize = 10.sp
                            ),
                            maxLines = 1
                        )
                        if (config.showQuickActions) {
                            Spacer(modifier = GlanceModifier.defaultWeight())
                            WidgetActionPill(
                                label = if (snapshot.accessibilityEnabled) "Pay Pause" else "Resume",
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
                    }
                }
            }
        }
    }
}
