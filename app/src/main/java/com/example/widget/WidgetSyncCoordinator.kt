package com.example.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import com.example.R
import com.example.data.local.AccessDatabase
import com.example.data.local.ScheduleStatus
import com.example.service.CalendarScheduleBridge
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean

object WidgetSyncCoordinator {

    const val ACTION_PERIODIC_REFRESH = "com.example.action.REFRESH_ACCESS_WIDGETS"
    private const val REFRESH_ALARM_REQUEST_CODE = 7401

    private val coordinatorHandler = CoroutineExceptionHandler { _, _ -> }
    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coordinatorHandler)
    private val refreshMutex = Mutex()
    private val refreshPending = AtomicBoolean(false)

    private const val PREF_FILE = "access_widget_sync_meta"
    private const val KEY_LAST_PREVIEW_PUSH_MS = "last_preview_push_ms"
    private const val PREVIEW_REFRESH_MIN_INTERVAL_MS = 4L * 60L * 60L * 1000L // 4 hours (well under Android's ~2/hr quota)
    private val KEY_LAST_UPDATED_MS = longPreferencesKey("widget_last_updated_ms")

    fun refreshAllWidgets(context: Context) {
        val appContext = context.applicationContext
        refreshPending.set(true)
        coordinatorScope.launch {
            drainPendingRefreshes(appContext)
        }
    }

    suspend fun refreshAllWidgetsNow(context: Context) {
        val appContext = context.applicationContext
        refreshPending.set(true)
        drainPendingRefreshes(appContext)
    }

    private suspend fun drainPendingRefreshes(appContext: Context) {
        if (!refreshMutex.tryLock()) {
            // Another coroutine is already refreshing; it will loop once more because refreshPending is true.
            return
        }
        try {
            while (refreshPending.getAndSet(false)) {
                val manager = GlanceAppWidgetManager(appContext)
                val nowMs = System.currentTimeMillis()
                var anyWidgets = false
                anyWidgets = refreshProvider(appContext, manager, MasterHubWidget(), nowMs) || anyWidgets
                anyWidgets = refreshProvider(appContext, manager, FocusRingWidget(), nowMs) || anyWidgets
                anyWidgets = refreshProvider(appContext, manager, NeuralPulseWidget(), nowMs) || anyWidgets
                anyWidgets = refreshProvider(appContext, manager, TimeVaultWidget(), nowMs) || anyWidgets

                if (anyWidgets) {
                    scheduleNextRefreshInternal(appContext, nowMs)
                } else {
                    cancelScheduledRefresh(appContext)
                }
            }
        } finally {
            refreshMutex.unlock()
        }
    }

    private suspend inline fun <reified T : GlanceAppWidget> refreshProvider(
        context: Context,
        manager: GlanceAppWidgetManager,
        widget: T,
        nowMs: Long
    ): Boolean {
        return try {
            val ids = manager.getGlanceIds(T::class.java)
            if (ids.isEmpty()) return false
            for (glanceId in ids) {
                updateAppWidgetState(context, glanceId) { prefs ->
                    val nextRev = (prefs[AccessWidgetPrefs.KEY_REVISION] ?: 0) + 1
                    prefs[AccessWidgetPrefs.KEY_REVISION] = nextRev
                    prefs[KEY_LAST_UPDATED_MS] = nowMs
                }
                widget.update(context, glanceId)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hasAnyWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        return listOf(
            MasterHubWidgetReceiver::class.java,
            FocusRingWidgetReceiver::class.java,
            NeuralPulseWidgetReceiver::class.java,
            TimeVaultWidgetReceiver::class.java
        ).any { receiver ->
            val ids = runCatching {
                manager.getAppWidgetIds(ComponentName(context, receiver))
            }.getOrNull()
            ids != null && ids.isNotEmpty()
        }
    }

    fun scheduleNextRefresh(context: Context) {
        val appContext = context.applicationContext
        coordinatorScope.launch {
            if (hasAnyWidgets(appContext)) {
                scheduleNextRefreshInternal(appContext, System.currentTimeMillis())
            } else {
                cancelScheduledRefresh(appContext)
            }
        }
    }

    private suspend fun scheduleNextRefreshInternal(appContext: Context, nowMs: Long) {
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pendingIntent = buildRefreshPendingIntent(appContext)

        var focusLockUntil = 0L
        val boundaries = mutableListOf<Long>()
        try {
            val db = AccessDatabase.getInstance(appContext)
            val dao = db.accessDao()
            focusLockUntil = dao.getUserStateSnapshot()?.focusLockdownUntilMs ?: 0L
            val schedules = dao.getSchedulesSnapshot()
            val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
            val startOfTodayMs = (cal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

            for (sched in schedules) {
                if (sched.daysOfWeekMask != 0) {
                    if (CalendarScheduleBridge.isTodayIncludedInMask(sched.daysOfWeekMask, nowMs)) {
                        boundaries.add(startOfTodayMs + sched.startMinuteOfDay * 60_000L)
                        boundaries.add(startOfTodayMs + sched.endMinuteOfDay * 60_000L)
                    }
                } else if (sched.status == ScheduleStatus.UPCOMING.name || sched.status == ScheduleStatus.ACTIVE.name) {
                    boundaries.add(sched.startEpochMs)
                    boundaries.add(sched.startEpochMs + sched.durationMinutes * 60_000L)
                }
            }
            // Midnight rollover boundary
            boundaries.add(startOfTodayMs + 24L * 60L * 60_000L)
        } catch (_: Exception) {
        }

        val triggerAtMs = AccessWidgetScheduleHelper.computeNextRefreshAtMs(
            nowMs = nowMs,
            focusLockdownUntilMs = focusLockUntil,
            upcomingBoundaryEpochMs = boundaries
        )

        try {
            // Inexact RTC alarm — requires no SCHEDULE_EXACT_ALARM permission and never needlessly wakes CPU from sleep
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, triggerAtMs, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.RTC, triggerAtMs, pendingIntent)
            }
        } catch (_: Exception) {
        }
    }

    fun cancelScheduledRefresh(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching {
            alarmManager.cancel(buildRefreshPendingIntent(context.applicationContext))
        }
    }

    private fun buildRefreshPendingIntent(appContext: Context): PendingIntent {
        val intent = Intent(appContext, AccessWidgetRefreshReceiver::class.java).apply {
            action = ACTION_PERIODIC_REFRESH
        }
        return PendingIntent.getBroadcast(
            appContext,
            REFRESH_ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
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
