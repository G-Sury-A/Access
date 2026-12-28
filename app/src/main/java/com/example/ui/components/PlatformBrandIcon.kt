package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AccessTokens

@DrawableRes
fun platformBrandDrawableRes(packageNameOrLabel: String): Int {
    val key = packageNameOrLabel.trim().lowercase()
    return when {
        key == "com.instagram.android" || "instagram" in key -> R.drawable.ic_brand_instagram
        key == "com.google.android.youtube" || "youtube" in key -> R.drawable.ic_brand_youtube
        key == "com.zhiliaoapp.musically" || key == "com.ss.android.ugc.trill" || "tiktok" in key -> R.drawable.ic_brand_tiktok
        key == "com.facebook.katana" || "facebook" in key -> R.drawable.ic_brand_facebook
        key == "com.snapchat.android" || "snapchat" in key -> R.drawable.ic_brand_snapchat
        key == "com.twitter.android" || key == "x" || key == "x feed" || "twitter" in key -> R.drawable.ic_brand_x
        key == "com.reddit.frontpage" || "reddit" in key -> R.drawable.ic_brand_reddit
        else -> R.drawable.img_access_launcher_pro
    }
}

fun platformBrandGlowColor(packageName: String): Color = when (packageName) {
    "com.instagram.android" -> Color(0xFFD62976)
    "com.google.android.youtube" -> Color(0xFFFF0000)
    "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" -> Color(0xFFFE2C55)
    "com.facebook.katana" -> Color(0xFF1877F2)
    "com.snapchat.android" -> Color(0xFFE6C800)
    "com.twitter.android" -> Color(0xFF7B7672)
    "com.reddit.frontpage" -> Color(0xFFFF4500)
    else -> Color(0xFFD16B55)
}

fun platformBrandSecondaryGlow(packageName: String): Color = when (packageName) {
    "com.instagram.android" -> Color(0xFFFA7E1E)
    "com.google.android.youtube" -> Color(0xFFC42020)
    "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" -> Color(0xFF25F4EE)
    "com.facebook.katana" -> Color(0xFF3B82F6)
    "com.snapchat.android" -> Color(0xFFFFFC00)
    "com.twitter.android" -> Color(0xFF3C3836)
    "com.reddit.frontpage" -> Color(0xFFFF7A33)
    else -> Color(0xFF9E5A49)
}

fun platformShortFormBadgeLabel(packageName: String): String = when (packageName) {
    "com.instagram.android" -> "REELS"
    "com.google.android.youtube" -> "SHORTS"
    "com.zhiliaoapp.musically", "com.ss.android.ugc.trill" -> "SHORT FEED"
    "com.facebook.katana" -> "REELS"
    "com.snapchat.android" -> "SPOTLIGHT"
    "com.twitter.android" -> "VIDEO FEED"
    "com.reddit.frontpage" -> "WATCH FEED"
    else -> "ALL SHORT-FORM"
}

/**
 * Crisp squircle container displaying the official brand logo for any supported app
 * (or the Access shield icon for "ALL"). Includes subtle hairline framing so both
 * light-tile (YouTube, Snapchat) and dark-tile (TikTok, X) logos stay razor sharp
 * across Warm Matte Daylight and Nocturnal Smoked Basalt themes.
 */
@Composable
fun PlatformBrandIcon(
    packageName: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    size: Dp = 38.dp,
    cornerRadius: Dp = 11.dp,
    dimmed: Boolean = false
) {
    val colors = AccessTokens.colors
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    Box(
        modifier = modifier
            .size(size)
            .alpha(if (dimmed) 0.42f else 1f)
            .clip(shape)
            .border(width = 0.75.dp, color = borderColor, shape = shape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = platformBrandDrawableRes(packageName)),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}
