package com.example.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.ColorInt
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.glance.GlanceTheme
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider as GlanceColorProvider
import com.example.ui.theme.CopperHighlight
import com.example.ui.theme.DarkCopperHighlight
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

data class AccessWidgetPalette(
    val canvas: GlanceColorProvider,
    val card: GlanceColorProvider,
    val softSurface: GlanceColorProvider,
    val primaryText: GlanceColorProvider,
    val secondaryText: GlanceColorProvider,
    val accent: GlanceColorProvider,
    val onAccent: GlanceColorProvider,
    val sage: GlanceColorProvider,
    val copper: GlanceColorProvider,
    val activePillBg: GlanceColorProvider,
    val activePillFg: GlanceColorProvider,
    val inactivePillBg: GlanceColorProvider,
    val inactivePillFg: GlanceColorProvider
)

data class WidgetCanvasColors(
    @ColorInt val trackColor: Int,
    @ColorInt val accentStart: Int,
    @ColorInt val accentEnd: Int,
    @ColorInt val tickColor: Int,
    @ColorInt val sparkLine: Int,
    @ColorInt val sparkFillTop: Int,
    @ColorInt val thresholdLine: Int,
    @ColorInt val dotOuter: Int
)

object AccessWidgetThemeResolver {

    @Composable
    fun resolvePalette(config: AccessWidgetConfig): AccessWidgetPalette {
        val alphaCanvas = if (config.translucentGlass) 0.82f else 1f
        val alphaCard = if (config.translucentGlass) 0.88f else 1f
        val alphaSoft = if (config.translucentGlass) 0.84f else 1f

        return when (config.themeStyle) {
            WidgetThemeStyle.SIGNATURE_AUTO -> AccessWidgetPalette(
                canvas = ColorProvider(
                    day = MatteStoneCanvas.copy(alpha = alphaCanvas),
                    night = SmokedBasaltCanvas.copy(alpha = alphaCanvas)
                ),
                card = ColorProvider(
                    day = PureWhiteCard.copy(alpha = alphaCard),
                    night = RoastedEspressoCard.copy(alpha = alphaCard)
                ),
                softSurface = ColorProvider(
                    day = SoftStoneSurface.copy(alpha = alphaSoft),
                    night = DarkSoftSurface.copy(alpha = alphaSoft)
                ),
                primaryText = ColorProvider(day = DeepEspresso, night = WarmAlabaster),
                secondaryText = ColorProvider(day = EarthyTaupe, night = WarmAshTaupe),
                accent = ColorProvider(day = TerracottaAccent, night = EmberTerracotta),
                onAccent = ColorProvider(day = PureWhiteCard, night = SmokedBasaltCanvas),
                sage = ColorProvider(day = SoftSageInk, night = DarkSoftSage),
                copper = ColorProvider(day = CopperHighlight, night = DarkCopperHighlight),
                activePillBg = ColorProvider(day = MatteBlackAnchor, night = EmberTerracotta),
                activePillFg = ColorProvider(day = PureWhiteCard, night = SmokedBasaltCanvas),
                inactivePillBg = ColorProvider(
                    day = SoftStoneSurface.copy(alpha = alphaSoft),
                    night = DarkSoftSurface.copy(alpha = alphaSoft)
                ),
                inactivePillFg = ColorProvider(day = DeepEspresso, night = WarmAlabaster)
            )

            WidgetThemeStyle.DAYLIGHT -> AccessWidgetPalette(
                canvas = GlanceColorProvider(MatteStoneCanvas.copy(alpha = alphaCanvas)),
                card = GlanceColorProvider(PureWhiteCard.copy(alpha = alphaCard)),
                softSurface = GlanceColorProvider(SoftStoneSurface.copy(alpha = alphaSoft)),
                primaryText = GlanceColorProvider(DeepEspresso),
                secondaryText = GlanceColorProvider(EarthyTaupe),
                accent = GlanceColorProvider(TerracottaAccent),
                onAccent = GlanceColorProvider(PureWhiteCard),
                sage = GlanceColorProvider(SoftSageInk),
                copper = GlanceColorProvider(CopperHighlight),
                activePillBg = GlanceColorProvider(MatteBlackAnchor),
                activePillFg = GlanceColorProvider(PureWhiteCard),
                inactivePillBg = GlanceColorProvider(SoftStoneSurface.copy(alpha = alphaSoft)),
                inactivePillFg = GlanceColorProvider(DeepEspresso)
            )

            WidgetThemeStyle.NOCTURNAL -> AccessWidgetPalette(
                canvas = GlanceColorProvider(SmokedBasaltCanvas.copy(alpha = alphaCanvas)),
                card = GlanceColorProvider(RoastedEspressoCard.copy(alpha = alphaCard)),
                softSurface = GlanceColorProvider(DarkSoftSurface.copy(alpha = alphaSoft)),
                primaryText = GlanceColorProvider(WarmAlabaster),
                secondaryText = GlanceColorProvider(WarmAshTaupe),
                accent = GlanceColorProvider(EmberTerracotta),
                onAccent = GlanceColorProvider(SmokedBasaltCanvas),
                sage = GlanceColorProvider(DarkSoftSage),
                copper = GlanceColorProvider(DarkCopperHighlight),
                activePillBg = GlanceColorProvider(EmberTerracotta),
                activePillFg = GlanceColorProvider(SmokedBasaltCanvas),
                inactivePillBg = GlanceColorProvider(DarkSoftSurface.copy(alpha = alphaSoft)),
                inactivePillFg = GlanceColorProvider(WarmAlabaster)
            )

            WidgetThemeStyle.WALLPAPER_DYNAMIC -> {
                val c = GlanceTheme.colors
                AccessWidgetPalette(
                    canvas = c.widgetBackground,
                    card = c.surface,
                    softSurface = c.secondaryContainer,
                    primaryText = c.onSurface,
                    secondaryText = c.onSurfaceVariant,
                    accent = c.primary,
                    onAccent = c.onPrimary,
                    sage = c.tertiary,
                    copper = c.secondary,
                    activePillBg = c.primary,
                    activePillFg = c.onPrimary,
                    inactivePillBg = c.secondaryContainer,
                    inactivePillFg = c.onSecondaryContainer
                )
            }
        }
    }

    fun resolveCanvasColors(
        context: Context,
        config: AccessWidgetConfig,
        highRisk: Boolean,
        locked: Boolean
    ): WidgetCanvasColors {
        val systemNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val dark = when (config.themeStyle) {
            WidgetThemeStyle.DAYLIGHT -> false
            WidgetThemeStyle.NOCTURNAL -> true
            WidgetThemeStyle.SIGNATURE_AUTO, WidgetThemeStyle.WALLPAPER_DYNAMIC -> systemNight
        }

        if (config.themeStyle == WidgetThemeStyle.WALLPAPER_DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val accent = context.getColor(
                if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
            )
            val accent2 = context.getColor(
                if (dark) android.R.color.system_accent2_300 else android.R.color.system_accent2_500
            )
            val track = context.getColor(
                if (dark) android.R.color.system_neutral2_700 else android.R.color.system_neutral2_200
            )
            val surface = context.getColor(
                if (dark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_50
            )
            val tick = (track and 0x00FFFFFF) or 0xAA000000.toInt()
            val fillTop = (accent and 0x00FFFFFF) or 0x48000000
            val thresh = (accent2 and 0x00FFFFFF) or 0x99000000.toInt()
            return WidgetCanvasColors(
                trackColor = track,
                accentStart = accent,
                accentEnd = accent2,
                tickColor = tick,
                sparkLine = accent,
                sparkFillTop = fillTop,
                thresholdLine = thresh,
                dotOuter = surface
            )
        }

        val track = if (dark) Color(0xFF2F2A27).toArgb() else Color(0xFFE0DDD9).toArgb()
        val tick = if (dark) Color(0xFF4C443F).toArgb() else Color(0xFFC4BDB7).toArgb()
        val dotOuter = if (dark) RoastedEspressoCard.toArgb() else PureWhiteCard.toArgb()

        val ringStart = when {
            locked -> if (dark) EmberTerracotta.toArgb() else TerracottaAccent.toArgb()
            highRisk -> if (dark) EmberTerracotta.toArgb() else TerracottaAccent.toArgb()
            else -> if (dark) DarkSoftSage.toArgb() else SoftSage.toArgb()
        }
        val ringEnd = when {
            locked -> if (dark) DarkCopperHighlight.toArgb() else CopperHighlight.toArgb()
            highRisk -> if (dark) DarkCopperHighlight.toArgb() else CopperHighlight.toArgb()
            else -> if (dark) DarkCopperHighlight.toArgb() else CopperHighlight.toArgb()
        }
        val sparkLine = if (highRisk) {
            if (dark) EmberTerracotta.toArgb() else TerracottaAccent.toArgb()
        } else {
            if (dark) DarkSoftSage.toArgb() else SoftSage.toArgb()
        }
        val sparkFillTop = (sparkLine and 0x00FFFFFF) or 0x4D000000
        val thresholdLine = if (dark) Color(0x88C86D5B).toArgb() else Color(0x88AC5F4F).toArgb()

        return WidgetCanvasColors(
            trackColor = track,
            accentStart = ringStart,
            accentEnd = ringEnd,
            tickColor = tick,
            sparkLine = sparkLine,
            sparkFillTop = sparkFillTop,
            thresholdLine = thresholdLine,
            dotOuter = dotOuter
        )
    }
}
