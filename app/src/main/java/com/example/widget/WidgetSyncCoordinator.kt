package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import com.example.R
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object WidgetSyncCoordinator {

    private val coordinatorHandler = CoroutineExceptionHandler { _, _ -> }
    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coordinatorHandler)
    private const val PREF_FILE = "access_widget_sync_meta"
    private const val KEY_LAST_PREVIEW_PUSH_MS = "last_preview_push_ms"
    private const val PREVIEW_REFRESH_MIN_INTERVAL_MS = 4L * 60L * 60L * 1000L // 4 hours (well under Android's ~2/hr quota)

    fun refreshAllWidgets(context: Context) {
        val appContext = context.applicationContext
        coordinatorScope.launch {
            refreshAllWidgetsNow(appContext)
        }
    }

    suspend fun refreshAllWidgetsNow(context: Context) {
        val appContext = context.applicationContext
        val manager = GlanceAppWidgetManager(appContext)
        refreshProvider(appContext, manager, MasterHubWidget())
        refreshProvider(appContext, manager, FocusRingWidget())
        refreshProvider(appContext, manager, NeuralPulseWidget())
        refreshProvider(appContext, manager, TimeVaultWidget())
    }

    private suspend inline fun <reified T : GlanceAppWidget> refreshProvider(
        context: Context,
        manager: GlanceAppWidgetManager,
        widget: T
    ) {
        try {
            val ids = manager.getGlanceIds(T::class.java)
            if (ids.isEmpty()) return
            for (glanceId in ids) {
                updateAppWidgetState(context, glanceId) { prefs ->
                    val nextRev = (prefs[AccessWidgetPrefs.KEY_REVISION] ?: 0) + 1
                    prefs[AccessWidgetPrefs.KEY_REVISION] = nextRev
                }
                widget.update(context, glanceId)
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Publishes live Android 15/16 generated widget picker previews via native
     * AppWidgetManager.setWidgetPreview() for both home screen and lock screen pickers.
     * Rate-limited to once every 4 hours to respect Android's system preview quota.
     */
    fun publishGeneratedPreviewsIfSupported(context: Context, force: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastPush = prefs.getLong(KEY_LAST_PREVIEW_PUSH_MS, 0L)
        if (!force && (now - lastPush) < PREVIEW_REFRESH_MIN_INTERVAL_MS) return

        coordinatorScope.launch {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return@launch
                val live = try {
                    AccessWidgetSnapshotLoader.loadSnapshot(appContext)
                } catch (_: Exception) {
                    AccessWidgetSnapshot.sampleForPreview()
                }
                val snap = if (live.totalAllowanceMinutes == 0 && live.vaultBalanceMinutes == 0) {
                    AccessWidgetSnapshot.sampleForPreview()
                } else {
                    live
                }
                val categories = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD

                val masterPreview = RemoteViews(appContext.packageName, R.layout.widget_preview_master_hub).apply {
                    setTextViewText(R.id.preview_master_header, "ACCESS • ${snap.shieldStatusLabel}")
                    setTextViewText(R.id.preview_master_streak, "${snap.currentStreak}D STREAK")
                    setTextViewText(R.id.preview_master_allowance, snap.heroAllowanceValue)
                    setTextViewText(R.id.preview_master_allowance_sub, snap.heroAllowanceCaption)
                    setTextViewText(R.id.preview_master_risk, "${snap.neuralRiskPercent}%")
                    setTextViewText(R.id.preview_master_vault_sub, "Vault ${snap.vaultBalanceMinutes}m")
                }
                appWidgetManager.setWidgetPreview(
                    ComponentName(appContext, MasterHubWidgetReceiver::class.java),
                    categories,
                    masterPreview
                )

                val focusPreview = RemoteViews(appContext.packageName, R.layout.widget_preview_focus_ring).apply {
                    setTextViewText(R.id.preview_focus_value, snap.heroAllowanceValue)
                }
                appWidgetManager.setWidgetPreview(
                    ComponentName(appContext, FocusRingWidgetReceiver::class.java),
                    categories,
                    focusPreview
                )

                val neuralPreview = RemoteViews(appContext.packageName, R.layout.widget_preview_neural_pulse).apply {
                    setTextViewText(R.id.preview_neural_value, "${snap.neuralRiskPercent}%")
                }
                appWidgetManager.setWidgetPreview(
                    ComponentName(appContext, NeuralPulseWidgetReceiver::class.java),
                    categories,
                    neuralPreview
                )

                val vaultPreview = RemoteViews(appContext.packageName, R.layout.widget_preview_time_vault).apply {
                    setTextViewText(R.id.preview_vault_value, "${snap.vaultBalanceMinutes}m")
                    setTextViewText(R.id.preview_vault_streak, "${snap.currentStreak}D")
                }
                appWidgetManager.setWidgetPreview(
                    ComponentName(appContext, TimeVaultWidgetReceiver::class.java),
                    categories,
                    vaultPreview
                )

                prefs.edit().putLong(KEY_LAST_PREVIEW_PUSH_MS, now).apply()
            } catch (_: Exception) {
            }
        }
    }

    fun requestPinWidget(context: Context, kind: AccessWidgetKind): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val appWidgetManager = AppWidgetManager.getInstance(context) ?: return false
        if (!appWidgetManager.isRequestPinAppWidgetSupported) return false
        val receiverClass = receiverClassFor(kind)
        val provider = ComponentName(context, receiverClass)
        return try {
            appWidgetManager.requestPinAppWidget(provider, null, null)
        } catch (_: Exception) {
            false
        }
    }

    fun resolveOwnedWidgetKindOrNull(context: Context, appWidgetId: Int): AccessWidgetKind? {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val info = AppWidgetManager.getInstance(context)?.getAppWidgetInfo(appWidgetId) ?: return null
        val provider = info.provider ?: return null
        if (provider.packageName != context.packageName) return null
        return when (provider.className) {
            MasterHubWidgetReceiver::class.java.name -> AccessWidgetKind.MASTER_HUB
            FocusRingWidgetReceiver::class.java.name -> AccessWidgetKind.FOCUS_RING
            NeuralPulseWidgetReceiver::class.java.name -> AccessWidgetKind.NEURAL_PULSE
            TimeVaultWidgetReceiver::class.java.name -> AccessWidgetKind.TIME_VAULT
            else -> null
        }
    }

    fun widgetInstanceFor(kind: AccessWidgetKind): GlanceAppWidget {
        return when (kind) {
            AccessWidgetKind.MASTER_HUB -> MasterHubWidget()
            AccessWidgetKind.FOCUS_RING -> FocusRingWidget()
            AccessWidgetKind.NEURAL_PULSE -> NeuralPulseWidget()
            AccessWidgetKind.TIME_VAULT -> TimeVaultWidget()
        }
    }

    private fun receiverClassFor(kind: AccessWidgetKind): Class<*> {
        return when (kind) {
            AccessWidgetKind.MASTER_HUB -> MasterHubWidgetReceiver::class.java
            AccessWidgetKind.FOCUS_RING -> FocusRingWidgetReceiver::class.java
            AccessWidgetKind.NEURAL_PULSE -> NeuralPulseWidgetReceiver::class.java
            AccessWidgetKind.TIME_VAULT -> TimeVaultWidgetReceiver::class.java
        }
    }
}
