package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.neural.VoiceIntensity
import com.example.ui.theme.AccessThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.accessDataStore by preferencesDataStore(name = "access_preferences")

data class AccessPrefsSnapshot(
    val autoFreezeEnabled: Boolean = true,
    val autoPauseForPayments: Boolean = true,
    val soundEffectsEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val lastCloudSyncMs: Long = 0L,
    val lastNeuralCloudSyncMs: Long = 0L,
    val setupBannerDismissed: Boolean = false,
    val themeMode: AccessThemeMode = AccessThemeMode.SYSTEM,
    val voiceIntensity: VoiceIntensity = VoiceIntensity.FULL,
    val onboardingCompleted: Boolean = false,
    val prefsLoaded: Boolean = false
)

class AccessPreferences(private val context: Context) {

    private object Keys {
        val AUTO_FREEZE = booleanPreferencesKey("auto_freeze_enabled")
        val AUTO_PAUSE_PAYMENTS = booleanPreferencesKey("auto_pause_for_payments")
        val SOUND_EFFECTS = booleanPreferencesKey("sound_effects_enabled")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val LAST_CLOUD_SYNC = longPreferencesKey("last_cloud_sync_ms")
        val LAST_NEURAL_CLOUD_SYNC = longPreferencesKey("last_neural_cloud_sync_ms")
        val SETUP_DISMISSED = booleanPreferencesKey("setup_banner_dismissed")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val VOICE_INTENSITY = stringPreferencesKey("friend_voice_intensity")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }

    val prefsFlow: Flow<AccessPrefsSnapshot> = context.accessDataStore.data.map { prefs ->
        val rawTheme = prefs[Keys.THEME_MODE]
        val parsedTheme = AccessThemeMode.entries.firstOrNull { it.name == rawTheme }
            ?: AccessThemeMode.SYSTEM
        val rawVoice = prefs[Keys.VOICE_INTENSITY]
        val parsedVoice = VoiceIntensity.entries.firstOrNull { it.name == rawVoice }
            ?: VoiceIntensity.FULL
        AccessPrefsSnapshot(
            autoFreezeEnabled = prefs[Keys.AUTO_FREEZE] ?: true,
            autoPauseForPayments = prefs[Keys.AUTO_PAUSE_PAYMENTS] ?: true,
            soundEffectsEnabled = prefs[Keys.SOUND_EFFECTS] ?: true,
            hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
            lastCloudSyncMs = prefs[Keys.LAST_CLOUD_SYNC] ?: 0L,
            lastNeuralCloudSyncMs = prefs[Keys.LAST_NEURAL_CLOUD_SYNC] ?: 0L,
            setupBannerDismissed = prefs[Keys.SETUP_DISMISSED] ?: false,
            themeMode = parsedTheme,
            voiceIntensity = parsedVoice,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            prefsLoaded = true
        )
    }

    suspend fun getThemeModeSnapshot(): AccessThemeMode {
        return prefsFlow.first().themeMode
    }

    suspend fun getLastNeuralCloudSyncMs(): Long {
        return prefsFlow.first().lastNeuralCloudSyncMs
    }

    suspend fun setAutoFreezeEnabled(enabled: Boolean) {
        context.accessDataStore.edit { it[Keys.AUTO_FREEZE] = enabled }
    }

    suspend fun setAutoPauseForPayments(enabled: Boolean) {
        context.accessDataStore.edit { it[Keys.AUTO_PAUSE_PAYMENTS] = enabled }
    }

    suspend fun setSoundEffectsEnabled(enabled: Boolean) {
        context.accessDataStore.edit { it[Keys.SOUND_EFFECTS] = enabled }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.accessDataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setLastCloudSyncMs(epochMs: Long) {
        context.accessDataStore.edit { it[Keys.LAST_CLOUD_SYNC] = epochMs }
    }

    suspend fun setLastNeuralCloudSyncMs(epochMs: Long) {
        context.accessDataStore.edit { it[Keys.LAST_NEURAL_CLOUD_SYNC] = epochMs }
    }

    suspend fun setSetupBannerDismissed(dismissed: Boolean) {
        context.accessDataStore.edit { it[Keys.SETUP_DISMISSED] = dismissed }
    }

    suspend fun setThemeMode(mode: AccessThemeMode) {
        context.accessDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun getVoiceIntensitySnapshot(): VoiceIntensity {
        return prefsFlow.first().voiceIntensity
    }

    suspend fun setVoiceIntensity(intensity: VoiceIntensity) {
        context.accessDataStore.edit { it[Keys.VOICE_INTENSITY] = intensity.name }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.accessDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }
}
