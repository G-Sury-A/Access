package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class AccessThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

@Immutable
data class AccessExtendedColors(
    val isDark: Boolean = false,
    val canvas: Color = MatteStoneCanvas,
    val card: Color = PureWhiteCard,
    val cardTopHighlight: Color = Color.Transparent,
    val espresso: Color = DeepEspresso,
    val taupe: Color = EarthyTaupe,
    val stone: Color = MutedStone,
    val terracotta: Color = TerracottaAccent,
    val accentGlow: Color = Color(0x28AC5F4F),
    val onTerracotta: Color = PureWhiteCard,
    val matteBlack: Color = MatteBlackAnchor,
    val onMatteBlack: Color = PureWhiteCard,
    val warmBronze: Color = WarmBronze,
    val frostedTaupe: Color = FrostedTaupe,
    val lavender: Color = MutedLavender,
    val lavenderInk: Color = MutedLavenderInk,
    val sage: Color = SoftSage,
    val sageInk: Color = SoftSageInk,
    val hairline: Color = Color(0x1F2B1B16),
    val reticleTick: Color = Color(0x382B1B16),
    val heatLow: Color = BlushHeatLow,
    val heatMid: Color = BlushHeatMid,
    val softSurface: Color = SoftStoneSurface,
    val frostedPill: Color = FrostedWhitePill,
    val copper: Color = CopperHighlight
)

private val AccessLightExtendedColors = AccessExtendedColors(
    isDark = false,
    canvas = MatteStoneCanvas,
    card = PureWhiteCard,
    cardTopHighlight = Color.Transparent,
    espresso = DeepEspresso,
    taupe = EarthyTaupe,
    stone = MutedStone,
    terracotta = TerracottaAccent,
    accentGlow = Color(0x28AC5F4F),
    onTerracotta = PureWhiteCard,
    matteBlack = MatteBlackAnchor,
    onMatteBlack = PureWhiteCard,
    warmBronze = WarmBronze,
    frostedTaupe = FrostedTaupe,
    lavender = MutedLavender,
    lavenderInk = MutedLavenderInk,
    sage = SoftSage,
    sageInk = SoftSageInk,
    hairline = Color(0x1F2B1B16),
    reticleTick = Color(0x382B1B16),
    heatLow = BlushHeatLow,
    heatMid = BlushHeatMid,
    softSurface = SoftStoneSurface,
    frostedPill = FrostedWhitePill,
    copper = CopperHighlight
)

private val AccessDarkExtendedColors = AccessExtendedColors(
    isDark = true,
    canvas = SmokedBasaltCanvas,
    card = RoastedEspressoCard,
    cardTopHighlight = CardTopEdgeHighlight,
    espresso = WarmAlabaster,
    taupe = WarmAshTaupe,
    stone = MutedCharcoalStone,
    terracotta = EmberTerracotta,
    accentGlow = EmberTerracottaGlow,
    onTerracotta = SmokedBasaltCanvas, // 5.6:1 AA on Ember Terracotta
    matteBlack = WarmAlabaster,
    onMatteBlack = SmokedBasaltCanvas,
    warmBronze = DeepBurntUmber,
    frostedTaupe = Color(0xFF1F1916),
    lavender = DarkMutedLavender,
    lavenderInk = DarkMutedLavender,
    sage = DarkSoftSage,
    sageInk = DarkSoftSage,
    hairline = Color(0x1EF3EFEA),
    reticleTick = Color(0x33F3EFEA),
    heatLow = DarkHeatLow,
    heatMid = DarkHeatMid,
    softSurface = DarkSoftSurface,
    frostedPill = FrostedSmokedGlass,
    copper = DarkCopperHighlight
)

val LocalAccessColors = staticCompositionLocalOf { AccessLightExtendedColors }

private val AccessLightColorScheme = lightColorScheme(
    primary = TerracottaAccent,
    onPrimary = PureWhiteCard,
    primaryContainer = BlushHeatLow,
    onPrimaryContainer = DeepEspresso,
    secondary = EarthyTaupe,
    onSecondary = PureWhiteCard,
    secondaryContainer = SoftStoneSurface,
    onSecondaryContainer = DeepEspresso,
    tertiary = MutedLavender,
    onTertiary = PureWhiteCard,
    background = MatteStoneCanvas,
    onBackground = DeepEspresso,
    surface = PureWhiteCard,
    onSurface = DeepEspresso,
    surfaceVariant = SoftStoneSurface,
    onSurfaceVariant = EarthyTaupe,
    outline = MutedStone,
    outlineVariant = Color(0xFFD5D2CE),
    inverseSurface = MatteBlackAnchor,
    inverseOnSurface = PureWhiteCard
)

private val AccessDarkColorScheme = darkColorScheme(
    primary = EmberTerracotta,
    onPrimary = WarmAlabaster,
    primaryContainer = DeepBurntUmber,
    onPrimaryContainer = WarmAlabaster,
    secondary = WarmAshTaupe,
    onSecondary = SmokedBasaltCanvas,
    secondaryContainer = DarkSoftSurface,
    onSecondaryContainer = WarmAlabaster,
    tertiary = DarkMutedLavender,
    onTertiary = SmokedBasaltCanvas,
    background = SmokedBasaltCanvas,
    onBackground = WarmAlabaster,
    surface = RoastedEspressoCard,
    onSurface = WarmAlabaster,
    surfaceVariant = DarkSoftSurface,
    onSurfaceVariant = WarmAshTaupe,
    outline = MutedCharcoalStone,
    outlineVariant = CardTopEdgeHighlight,
    inverseSurface = WarmAlabaster,
    inverseOnSurface = SmokedBasaltCanvas
)

private val AccessShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun AccessTheme(
    themeMode: AccessThemeMode = AccessThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AccessThemeMode.SYSTEM -> isSystemInDarkTheme()
        AccessThemeMode.LIGHT -> false
        AccessThemeMode.DARK -> true
    }
    val extendedColors = if (isDark) AccessDarkExtendedColors else AccessLightExtendedColors
    val colorScheme = if (isDark) AccessDarkColorScheme else AccessLightColorScheme

    CompositionLocalProvider(LocalAccessColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AccessTypography,
            shapes = AccessShapes,
            content = content
        )
    }
}

object AccessTokens {
    val colors: AccessExtendedColors
        @Composable get() = LocalAccessColors.current
}
