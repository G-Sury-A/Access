package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.example.data.local.AccessPreferences
import com.example.ui.screens.BentoCard
import com.example.ui.theme.AccessMonoStyles
import com.example.ui.theme.AccessTheme
import com.example.ui.theme.AccessThemeMode
import com.example.ui.theme.AccessTokens
import com.example.ui.theme.DarkSoftSage
import com.example.ui.theme.DarkSoftSurface
import com.example.ui.theme.DeepEspresso
import com.example.ui.theme.EarthyTaupe
import com.example.ui.theme.EmberTerracotta
import com.example.ui.theme.MatteBlackAnchor
import com.example.ui.theme.MatteStoneCanvas
import com.example.ui.theme.PureWhiteCard
import com.example.ui.theme.RoastedEspressoCard
import com.example.ui.theme.SmokedBasaltCanvas
import com.example.ui.theme.SoftSage
import com.example.ui.theme.SoftSageInk
import com.example.ui.theme.SoftStoneSurface
import com.example.ui.theme.TerracottaAccent
import com.example.ui.theme.WarmAlabaster
import com.example.ui.theme.WarmAshTaupe
import kotlinx.coroutines.launch

/**
 * Per-widget live Jetpack Compose Customizer triggered when placing or long-press → Reconfiguring
 * any Access widget on Android 12–16.
 */
class AccessWidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        // Default to CANCELED if user backs out before applying
        setResult(
            RESULT_CANCELED,
            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        )

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val kind = WidgetSyncCoordinator.resolveOwnedWidgetKindOrNull(this, appWidgetId)
        if (kind == null) {
            finish()
            return
        }

        setContent {
            var appThemeMode by remember { mutableStateOf(AccessThemeMode.SYSTEM) }
            LaunchedEffect(Unit) {
                appThemeMode = AccessPreferences(applicationContext).getThemeModeSnapshot()
            }

            AccessTheme(themeMode = appThemeMode) {
                AccessWidgetCustomizerScreen(
                    appWidgetId = appWidgetId,
                    kind = kind,
                    onCancel = { finish() },
                    onApplied = {
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        )
                        finish()
                    }
                )
            }
        }
    }
}

@Composable
private fun AccessWidgetCustomizerScreen(
    appWidgetId: Int,
    kind: AccessWidgetKind,
    onCancel: () -> Unit,
    onApplied: () -> Unit
) {
    val colors = AccessTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var themeStyle by remember { mutableStateOf(WidgetThemeStyle.SIGNATURE_AUTO) }
    var translucentGlass by remember { mutableStateOf(false) }
    var showQuickActions by remember { mutableStateOf(true) }
    var snapshot by remember { mutableStateOf(AccessWidgetSnapshot.sampleForPreview()) }
    var isSaving by remember { mutableStateOf(false) }

    LaunchedEffect(appWidgetId) {
        snapshot = try {
            AccessWidgetSnapshotLoader.loadSnapshot(context)
        } catch (_: Exception) {
            AccessWidgetSnapshot.sampleForPreview()
        }
        try {
            val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)
            val existingPrefs = getAppWidgetState(
                context = context,
                definition = PreferencesGlanceStateDefinition,
                glanceId = glanceId
            )
            val cfg = AccessWidgetPrefs.fromPreferences(existingPrefs)
            themeStyle = cfg.themeStyle
            translucentGlass = cfg.translucentGlass
            showQuickActions = cfg.showQuickActions
        } catch (_: Exception) {
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Customize Widget",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.espresso
                        )
                        Text(
                            text = "${kind.title.uppercase()} • ${kind.sizeSpec}",
                            style = AccessMonoStyles.TelemetrySmall,
                            color = colors.taupe
                        )
                    }
                    Surface(
                        onClick = onCancel,
                        shape = CircleShape,
                        color = colors.card,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("widget_config_close_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close",
                                tint = colors.espresso,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Live Interactive Preview Stage
            item {
                LiveWidgetPreviewStage(
                    kind = kind,
                    snapshot = snapshot,
                    themeStyle = themeStyle,
                    translucentGlass = translucentGlass,
                    showQuickActions = showQuickActions
                )
            }

            // Theme Style Selector
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "WIDGET THEME",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = themeStyle.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.espresso
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    val pairs = WidgetThemeStyle.entries.chunked(2)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pairs.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { option ->
                                    val selected = option == themeStyle
                                    val icon = when (option) {
                                        WidgetThemeStyle.SIGNATURE_AUTO -> Icons.Rounded.SettingsBrightness
                                        WidgetThemeStyle.DAYLIGHT -> Icons.Rounded.LightMode
                                        WidgetThemeStyle.NOCTURNAL -> Icons.Rounded.DarkMode
                                        WidgetThemeStyle.WALLPAPER_DYNAMIC -> Icons.Rounded.Palette
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(if (selected) colors.matteBlack else colors.softSurface)
                                            .clickable { themeStyle = option }
                                            .padding(horizontal = 12.dp, vertical = 12.dp)
                                            .testTag("widget_theme_${option.id}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = option.label,
                                            tint = if (selected) colors.onMatteBlack else colors.taupe,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (selected) colors.onMatteBlack else colors.espresso
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Surface Finish & Quick Controls
            item {
                BentoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "SURFACE & INTERACTION",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = colors.taupe
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Frosted Translucent Glass",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "Let your home screen wallpaper breathe softly behind the bento canvas",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = translucentGlass,
                            onCheckedChange = { translucentGlass = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.onMatteBlack,
                                checkedTrackColor = colors.matteBlack,
                                uncheckedThumbColor = colors.espresso,
                                uncheckedTrackColor = colors.softSurface
                            ),
                            modifier = Modifier.testTag("widget_config_glass_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "1-Tap Action Controls",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.espresso
                            )
                            Text(
                                text = "Show Strict Mode, 25m Focus Lock & Pause for Pay pills directly on the widget",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.taupe
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = showQuickActions,
                            onCheckedChange = { showQuickActions = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.onMatteBlack,
                                checkedTrackColor = colors.matteBlack,
                                uncheckedThumbColor = colors.espresso,
                                uncheckedTrackColor = colors.softSurface
                            ),
                            modifier = Modifier.testTag("widget_config_actions_switch")
                        )
                    }
                }
            }

            // Apply CTA
            item {
                Button(
                    onClick = {
                        if (isSaving) return@Button
                        isSaving = true
                        scope.launch {
                            try {
                                val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)
                                updateAppWidgetState(context, glanceId) { prefs ->
                                    prefs[AccessWidgetPrefs.KEY_THEME_STYLE] = themeStyle.id
                                    prefs[AccessWidgetPrefs.KEY_TRANSLUCENT_GLASS] = translucentGlass
                                    prefs[AccessWidgetPrefs.KEY_SHOW_QUICK_ACTIONS] = showQuickActions
                                    prefs[AccessWidgetPrefs.KEY_REVISION] =
                                        (prefs[AccessWidgetPrefs.KEY_REVISION] ?: 0) + 1
                                }
                                WidgetSyncCoordinator.widgetInstanceFor(kind).update(context, glanceId)
                            } catch (_: Exception) {
                            } finally {
                                onApplied()
                            }
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.matteBlack,
                        contentColor = colors.onMatteBlack
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("widget_config_apply_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isSaving) "Applying…" else "Apply to Home Screen",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveWidgetPreviewStage(
    kind: AccessWidgetKind,
    snapshot: AccessWidgetSnapshot,
    themeStyle: WidgetThemeStyle,
    translucentGlass: Boolean,
    showQuickActions: Boolean
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeStyle) {
        WidgetThemeStyle.DAYLIGHT -> false
        WidgetThemeStyle.NOCTURNAL -> true
        WidgetThemeStyle.SIGNATURE_AUTO, WidgetThemeStyle.WALLPAPER_DYNAMIC -> systemDark
    }

    val dynamicScheme = if (themeStyle == WidgetThemeStyle.WALLPAPER_DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }

    val alphaCanvas = if (translucentGlass) 0.80f else 1f
    val alphaCard = if (translucentGlass) 0.86f else 1f

    val bgCanvas = when {
        dynamicScheme != null -> dynamicScheme.surfaceVariant.copy(alpha = alphaCanvas)
        useDark -> SmokedBasaltCanvas.copy(alpha = alphaCanvas)
        else -> MatteStoneCanvas.copy(alpha = alphaCanvas)
    }
    val cardBg = when {
        dynamicScheme != null -> dynamicScheme.surface.copy(alpha = alphaCard)
        useDark -> RoastedEspressoCard.copy(alpha = alphaCard)
        else -> PureWhiteCard.copy(alpha = alphaCard)
    }
    val softBg = when {
        dynamicScheme != null -> dynamicScheme.secondaryContainer.copy(alpha = alphaCard)
        useDark -> DarkSoftSurface.copy(alpha = alphaCard)
        else -> SoftStoneSurface.copy(alpha = alphaCard)
    }
    val inkPrimary = when {
        dynamicScheme != null -> dynamicScheme.onSurface
        useDark -> WarmAlabaster
        else -> DeepEspresso
    }
    val inkSecondary = when {
        dynamicScheme != null -> dynamicScheme.onSurfaceVariant
        useDark -> WarmAshTaupe
        else -> EarthyTaupe
    }
    val accent = when {
        dynamicScheme != null -> dynamicScheme.primary
        useDark -> EmberTerracotta
        else -> TerracottaAccent
    }
    val onAccent = when {
        dynamicScheme != null -> dynamicScheme.onPrimary
        useDark -> SmokedBasaltCanvas
        else -> PureWhiteCard
    }
    val sage = when {
        dynamicScheme != null -> dynamicScheme.tertiary
        useDark -> DarkSoftSage
        else -> SoftSageInk
    }
    val pillActiveBg = when {
        dynamicScheme != null -> dynamicScheme.primary
        useDark -> EmberTerracotta
        else -> MatteBlackAnchor
    }

    // Subtle simulated wallpaper backdrop so Frosted Glass translucency is immediately visible
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(30.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF3A2D28),
                        Color(0xFF6B534A),
                        Color(0xFF2B2624)
                    )
                )
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(bgCanvas)
                .border(1.dp, inkSecondary.copy(alpha = 0.14f), RoundedCornerShape(26.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = when (kind) {
                            AccessWidgetKind.MASTER_HUB -> "ACCESS • ${snapshot.shieldStatusLabel}"
                            AccessWidgetKind.FOCUS_RING -> "FOCUS RING • ${snapshot.shieldStatusLabel}"
                            AccessWidgetKind.NEURAL_PULSE -> "NEURAL PULSE • ${snapshot.neuralStageBadge}"
                            AccessWidgetKind.TIME_VAULT -> "TIME VAULT • ${snapshot.currentStreak}D STREAK"
                        },
                        style = AccessMonoStyles.TelemetrySmall,
                        color = inkSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(cardBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "${snapshot.currentStreak}D",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = accent
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Left preview tile: Focus Ring or Vault
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(cardBg)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (kind == AccessWidgetKind.TIME_VAULT) "TIME VAULT" else "ALLOWANCE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = inkSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (kind == AccessWidgetKind.TIME_VAULT) {
                        Text(
                            text = "${snapshot.vaultBalanceMinutes}m",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = inkPrimary
                        )
                        Text(
                            text = "${snapshot.permanentVaultMinutes}m perm",
                            style = MaterialTheme.typography.bodySmall,
                            color = inkSecondary
                        )
                    } else {
                        Box(
                            modifier = Modifier.size(66.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val stroke = 8.dp.toPx()
                                drawArc(
                                    color = inkSecondary.copy(alpha = 0.22f),
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                                    topLeft = Offset(stroke / 2f, stroke / 2f),
                                    size = Size(size.width - stroke, size.height - stroke)
                                )
                                drawArc(
                                    color = sage,
                                    startAngle = -90f,
                                    sweepAngle = 360f * snapshot.allowanceProgressRemaining.coerceAtLeast(0.15f),
                                    useCenter = false,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                                    topLeft = Offset(stroke / 2f, stroke / 2f),
                                    size = Size(size.width - stroke, size.height - stroke)
                                )
                            }
                            Text(
                                text = snapshot.heroAllowanceValue,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = inkPrimary
                            )
                        }
                    }
                }

                // Right preview tile: Neural Curve
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(cardBg)
                        .padding(12.dp)
                ) {
                    Text(
                        text = "NEURAL PULSE",
                        style = AccessMonoStyles.TelemetrySmall,
                        color = inkSecondary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${snapshot.neuralRiskPercent}%",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (snapshot.neuralRiskPercent >= snapshot.neuralThresholdPercent) accent else sage
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                    ) {
                        val pts = snapshot.hourlyRiskCurve.ifEmpty { List(12) { 0.3f } }
                        val path = Path()
                        pts.forEachIndexed { idx, v ->
                            val x = idx.toFloat() / (pts.size - 1).coerceAtLeast(1) * size.width
                            val y = (1f - v.coerceIn(0f, 1f)) * size.height
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = accent,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            }

            if (showQuickActions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        Triple("Strict", snapshot.strictModeEnabled, pillActiveBg),
                        Triple("25m Lock", snapshot.isFocusLockdownActive, pillActiveBg),
                        Triple("Pay Pause", !snapshot.accessibilityEnabled, pillActiveBg)
                    ).forEach { (label, active, activeColor) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) activeColor else softBg)
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) onAccent else inkPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
