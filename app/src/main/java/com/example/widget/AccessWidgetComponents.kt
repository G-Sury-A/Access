package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.R

@Composable
fun WidgetRootShell(
    palette: AccessWidgetPalette,
    padding: Dp = 12.dp,
    onClick: Action? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val radiusRes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        android.R.dimen.system_app_widget_background_radius
    } else {
        R.dimen.widget_fallback_radius
    }
    var modifier = GlanceModifier
        .fillMaxSize()
        .appWidgetBackground()
        .cornerRadius(radiusRes)
        .background(palette.canvas)
    if (onClick != null) {
        modifier = modifier.clickable(onClick)
    }
    Column(
        modifier = modifier.padding(padding),
        content = content
    )
}

@Composable
fun BentoTile(
    palette: AccessWidgetPalette,
    modifier: GlanceModifier = GlanceModifier,
    padding: Dp = 10.dp,
    onClick: Action? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var tileMod = modifier
        .cornerRadius(18.dp)
        .background(palette.card)
    if (onClick != null) {
        tileMod = tileMod.clickable(onClick)
    }
    Column(
        modifier = tileMod.padding(padding),
        content = content
    )
}

@Composable
fun TelemetryMicroLabel(
    text: String,
    color: ColorProvider,
    maxLines: Int = 1
) {
    Text(
        text = text.uppercase(),
        style = TextStyle(
            color = color,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace
        ),
        maxLines = maxLines
    )
}

@Composable
fun StatusPillBadge(
    text: String,
    backgroundColor: ColorProvider,
    contentColor: ColorProvider,
    @DrawableRes iconRes: Int? = null
) {
    Row(
        modifier = GlanceModifier
            .cornerRadius(999.dp)
            .background(backgroundColor)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconRes != null) {
            Image(
                provider = ImageProvider(iconRes),
                contentDescription = null,
                colorFilter = ColorFilter.tint(contentColor),
                modifier = GlanceModifier.size(11.dp)
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
        }
        Text(
            text = text,
            style = TextStyle(
                color = contentColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            ),
            maxLines = 1
        )
    }
}

@Composable
fun WidgetActionPill(
    label: String,
    @DrawableRes iconRes: Int,
    active: Boolean,
    palette: AccessWidgetPalette,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    compact: Boolean = false
) {
    val bg = if (active) palette.activePillBg else palette.inactivePillBg
    val fg = if (active) palette.activePillFg else palette.inactivePillFg
    Row(
        modifier = modifier
            .cornerRadius(999.dp)
            .background(bg)
            .clickable(onClick)
            .padding(
                horizontal = if (compact) 8.dp else 10.dp,
                vertical = if (compact) 7.dp else 9.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = label,
            colorFilter = ColorFilter.tint(fg),
            modifier = GlanceModifier.size(if (compact) 13.dp else 14.dp)
        )
        Spacer(modifier = GlanceModifier.width(4.dp))
        Text(
            text = label,
            style = TextStyle(
                color = fg,
                fontSize = if (compact) 10.sp else 11.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
    }
}

@Composable
fun WidgetQuickActionDock(
    snapshot: AccessWidgetSnapshot,
    palette: AccessWidgetPalette,
    compact: Boolean = false
) {
    val localContext = LocalContext.current
    val focusAction = if (snapshot.isFocusLockdownActive) {
        AccessWidgetDeepLinks.openTabAction(localContext, "shield")
    } else {
        actionRunCallback<ToggleQuickFocusAction>()
    }
    val payPauseAction = if (snapshot.accessibilityEnabled) {
        actionRunCallback<TogglePaymentPauseAction>()
    } else {
        AccessWidgetDeepLinks.openAccessibilitySettingsAction()
    }

    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WidgetActionPill(
            label = if (snapshot.strictModeEnabled) "Strict On" else "Strict",
            iconRes = R.drawable.ic_widget_shield,
            active = snapshot.strictModeEnabled,
            palette = palette,
            onClick = actionRunCallback<ToggleStrictModeAction>(),
            compact = compact,
            modifier = GlanceModifier.defaultWeight()
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        WidgetActionPill(
            label = if (snapshot.isFocusLockdownActive) {
                "${snapshot.focusLockdownRemainingMinutes}m Lock"
            } else {
                "25m Lock"
            },
            iconRes = R.drawable.ic_widget_focus,
            active = snapshot.isFocusLockdownActive,
            palette = palette,
            onClick = focusAction,
            compact = compact,
            modifier = GlanceModifier.defaultWeight()
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        WidgetActionPill(
            label = if (snapshot.accessibilityEnabled) "Pay Pause" else "Resume",
            iconRes = R.drawable.ic_widget_pay,
            active = !snapshot.accessibilityEnabled,
            palette = palette,
            onClick = payPauseAction,
            compact = compact,
            modifier = GlanceModifier.defaultWeight()
        )
    }
}

fun applySafeWidgetFallback(
    context: Context,
    appWidgetId: Int,
    layoutRes: Int
) {
    try {
        val fallback = RemoteViews(context.packageName, layoutRes)
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, fallback)
    } catch (_: Exception) {
    }
}
