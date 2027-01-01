package com.example.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps Access home-screen widgets fresh across periodic alarms, reboots, app updates,
 * clock/timezone changes, and midnight date rollovers without requiring WorkManager or exact alarms.
 */
class AccessWidgetRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext
        val relevant = action == WidgetSyncCoordinator.ACTION_PERIODIC_REFRESH ||
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_DATE_CHANGED
        if (!relevant) return

        val pendingResult = goAsync()
        val handler = CoroutineExceptionHandler { _, _ -> }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
            try {
                withTimeoutOrNull(8_500L) {
                    WidgetSyncCoordinator.refreshAllWidgetsNow(appContext)
                    WidgetSyncCoordinator.publishGeneratedPreviewsIfSupported(appContext)
                }
            } finally {
                try {
                    pendingResult.finish()
                } catch (_: Exception) {
                }
            }
        }
    }
}
