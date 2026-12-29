package com.example.widget

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.data.local.NeuralMaturityStage

enum class AccessWidgetKind(
    val id: String,
    val title: String,
    val subtitle: String,
    val sizeSpec: String,
    val defaultRoute: String
) {
    MASTER_HUB(
        id = "master_hub",
        title = "Access Master Hub",
        subtitle = "All telemetry + 1-tap Strict, 25m Focus & Pay Pause dock",
        sizeSpec = "4×2 → 5×4",
        defaultRoute = "today"
    ),
    FOCUS_RING(
        id = "focus_ring",
        title = "Scroll Allowance & Ring",
        subtitle = "Sculptural focus gauge, countdown & 25m Quick Focus",
        sizeSpec = "2×2 → 4×2",
        defaultRoute = "today"
    ),
    NEURAL_PULSE(
        id = "neural_pulse",
        title = "Neural Pulse & Shield",
        subtitle = "Live urge risk, 24h curve, driver insight & Pay Pause",
        sizeSpec = "2×2 → 4×2",
        defaultRoute = "neural"
    ),
    TIME_VAULT(
        id = "time_vault",
        title = "Time Vault & Streak",
        subtitle = "Saved + permanent minutes, streak & blocked urges",
        sizeSpec = "2×1 → 4×2",
        defaultRoute = "vault"
    )
}

enum class WidgetThemeStyle(val id: String, val label: String, val detail: String) {
    SIGNATURE_AUTO(
        id = "signature_auto",
        label = "Access Auto",
        detail = "Follows system Daylight Matte Stone & Nocturnal Basalt"
    ),
    DAYLIGHT(
        id = "daylight",
        label = "Daylight",
        detail = "Warm Matte Stone canvas & deep espresso ink"
    ),
    NOCTURNAL(
        id = "nocturnal",
        label = "Nocturnal",
        detail = "Smoked Basalt dark glass & ember terracotta"
    ),
    WALLPAPER_DYNAMIC(
        id = "wallpaper_dynamic",
        label = "Wallpaper",
        detail = "Android 16 Material You dynamic wallpaper colors"
    );

    companion object {
        fun fromId(raw: String?): WidgetThemeStyle {
            return entries.firstOrNull { it.id == raw } ?: SIGNATURE_AUTO
        }
    }
}

data class AccessWidgetConfig(
    val themeStyle: WidgetThemeStyle = WidgetThemeStyle.SIGNATURE_AUTO,
    val translucentGlass: Boolean = false,
    val showQuickActions: Boolean = true,
    val revision: Int = 0
)

object AccessWidgetPrefs {
    val KEY_THEME_STYLE = stringPreferencesKey("widget_theme_style")
    val KEY_TRANSLUCENT_GLASS = booleanPreferencesKey("widget_translucent_glass")
    val KEY_SHOW_QUICK_ACTIONS = booleanPreferencesKey("widget_show_quick_actions")
    val KEY_REVISION = intPreferencesKey("widget_revision")

    fun fromPreferences(prefs: Preferences): AccessWidgetConfig {
        return AccessWidgetConfig(
            themeStyle = WidgetThemeStyle.fromId(prefs[KEY_THEME_STYLE]),
            translucentGlass = prefs[KEY_TRANSLUCENT_GLASS] ?: false,
            showQuickActions = prefs[KEY_SHOW_QUICK_ACTIONS] ?: true,
            revision = prefs[KEY_REVISION] ?: 0
        )
    }
}

data class AccessWidgetSnapshot(
    val remainingAllowanceMinutes: Int,
    val totalAllowanceMinutes: Int,
    val scrolledMinutes: Int,
    val vaultBalanceMinutes: Int,
    val permanentVaultMinutes: Int,
    val expiringVaultMinutes: Int,
    val nextExpiryHoursLeft: Int,
    val currentStreak: Int,
    val blockedToday: Int,
    val strictModeEnabled: Boolean,
    val isStrictDayToday: Boolean,
    val strictDayRemainingMinutes: Int,
    val isFocusLockdownActive: Boolean,
    val focusLockdownRemainingMinutes: Int,
    val accessibilityEnabled: Boolean,
    val activeWindowLabel: String?,
    val neuralRiskPercent: Int,
    val neuralThresholdPercent: Int,
    val neuralStage: NeuralMaturityStage,
    val neuralAutoGuardActive: Boolean,
    val neuralTopDriver: String,
    val hourlyRiskCurve: List<Float>,
    val currentHourOfDay: Int
) {
    val allowanceProgressRemaining: Float
        get() = when {
            isFocusLockdownActive -> 1f
            isStrictDayToday -> (strictDayRemainingMinutes / 15f).coerceIn(0f, 1f)
            totalAllowanceMinutes <= 0 -> if (scrolledMinutes == 0) 1f else 0f
            else -> (remainingAllowanceMinutes.toFloat() / totalAllowanceMinutes.toFloat()).coerceIn(0f, 1f)
        }

    val heroAllowanceValue: String
        get() = when {
            isFocusLockdownActive -> "${focusLockdownRemainingMinutes}m"
            isStrictDayToday -> "${strictDayRemainingMinutes}m"
            totalAllowanceMinutes <= 0 && scrolledMinutes == 0 -> "SAFE"
            totalAllowanceMinutes <= 0 -> "${scrolledMinutes}m"
            else -> "${remainingAllowanceMinutes}m"
        }

    val heroAllowanceCenterLabel: String
        get() = when {
            isFocusLockdownActive -> "LOCK"
            isStrictDayToday -> "STRICT"
            totalAllowanceMinutes <= 0 && scrolledMinutes == 0 -> "SHIELDED"
            totalAllowanceMinutes <= 0 -> "USED"
            else -> "LEFT"
        }

    val heroAllowanceCaption: String
        get() = when {
            isFocusLockdownActive -> "Focus lock active"
            isStrictDayToday -> "Strict Day left"
            activeWindowLabel != null -> activeWindowLabel
            totalAllowanceMinutes <= 0 && scrolledMinutes == 0 -> "Reels & Shorts shielded"
            totalAllowanceMinutes <= 0 -> "No window today"
            else -> "left of ${totalAllowanceMinutes}m"
        }

    val nextExpiryLabel: String
        get() = when {
            nextExpiryHoursLeft <= 0 -> ""
            nextExpiryHoursLeft >= 24 -> {
                val days = nextExpiryHoursLeft / 24
                val remH = nextExpiryHoursLeft % 24
                if (remH > 0) "${days}d ${remH}h" else "${days}d"
            }
            else -> "${nextExpiryHoursLeft}h"
        }

    val shieldStatusLabel: String
        get() = when {
            !accessibilityEnabled -> "PAUSED FOR PAY"
            isFocusLockdownActive -> "LOCKED ${focusLockdownRemainingMinutes}M"
            isStrictDayToday -> "STRICT DAY"
            strictModeEnabled -> "STRICT ACTIVE"
            else -> "SHIELD ACTIVE"
        }

    val neuralStageBadge: String
        get() = when {
            neuralStage == NeuralMaturityStage.READY && neuralAutoGuardActive -> "V3 GUARD"
            neuralStage == NeuralMaturityStage.READY -> "PAUSED"
            neuralStage == NeuralMaturityStage.CALIBRATING -> "CALIBRATING"
            else -> "OBSERVING"
        }

    companion object {
        fun sampleForPreview(): AccessWidgetSnapshot {
            return AccessWidgetSnapshot(
                remainingAllowanceMinutes = 32,
                totalAllowanceMinutes = 45,
                scrolledMinutes = 13,
                vaultBalanceMinutes = 85,
                permanentVaultMinutes = 40,
                expiringVaultMinutes = 45,
                nextExpiryHoursLeft = 96,
                currentStreak = 7,
                blockedToday = 9,
                strictModeEnabled = true,
                isStrictDayToday = false,
                strictDayRemainingMinutes = 15,
                isFocusLockdownActive = false,
                focusLockdownRemainingMinutes = 0,
                accessibilityEnabled = true,
                activeWindowLabel = "Evening 8:00 PM",
                neuralRiskPercent = 24,
                neuralThresholdPercent = 65,
                neuralStage = NeuralMaturityStage.READY,
                neuralAutoGuardActive = true,
                neuralTopDriver = "Late-night drift",
                hourlyRiskCurve = listOf(
                    0.34f, 0.28f, 0.18f, 0.12f, 0.10f, 0.14f,
                    0.22f, 0.30f, 0.25f, 0.20f, 0.24f, 0.28f,
                    0.38f, 0.42f, 0.35f, 0.31f, 0.40f, 0.52f,
                    0.61f, 0.68f, 0.74f, 0.79f, 0.70f, 0.55f
                ),
                currentHourOfDay = 14
            )
        }
    }
}
