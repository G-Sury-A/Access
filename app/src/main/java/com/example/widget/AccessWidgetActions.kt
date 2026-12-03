package com.example.widget

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.glance.GlanceId
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionStartActivity
import com.example.MainActivity
import com.example.domain.AccessRepository
import com.example.service.ScrollShieldAccessibilityService
import com.example.service.UsageStatsTracker
import kotlinx.coroutines.delay

object AccessWidgetDeepLinks {
    const val EXTRA_TARGET_TAB = "com.example.extra.WIDGET_TARGET_TAB"

    fun openTabAction(context: Context, tabRoute: String): Action {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_TARGET_TAB, tabRoute)
        }
        return actionStartActivity(intent)
    }

    fun openAccessibilitySettingsAction(): Action {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return actionStartActivity(intent)
    }
}

/**
 * 1-tap home-screen toggle for global Strict Mode.
 * Zero-argument constructor preserved via ProGuard for Glance RunCallbackAction.
 */
class ToggleStrictModeAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val repo = AccessRepository(context.applicationContext)
        repo.ensureInitialized()
        repo.toggleGlobalStrictMode()
        WidgetSyncCoordinator.refreshAllWidgetsNow(context.applicationContext)
    }
}

/**
 * 1-tap home-screen trigger for a 25-minute Quick Focus Lockdown.
 * When already active, widgets bind directly to AccessWidgetDeepLinks.openTabAction(context, "shield")
 * so Android 14–16 Background Activity Launch (BAL) rules are always honored.
 */
class ToggleQuickFocusAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val appContext = context.applicationContext
        val repo = AccessRepository(appContext)
        repo.ensureInitialized()
        repo.checkAndCompleteExpiredFocusLockdown()
        val snapshot = AccessWidgetSnapshotLoader.loadSnapshot(appContext)
        if (!snapshot.isFocusLockdownActive) {
            repo.startFocusLockdown(25)
        }
        WidgetSyncCoordinator.refreshAllWidgetsNow(appContext)
    }
}

/**
 * 1-tap home-screen Pause for Payment Apps.
 * - When Scroll Shield is active: calls disableSelf() immediately and posts the tap-to-resume notification.
 * - When Scroll Shield is paused: widgets bind directly to AccessWidgetDeepLinks.openAccessibilitySettingsAction()
 *   so Android 14–16 Background Activity Launch (BAL) rules are always honored.
 */
class TogglePaymentPauseAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val appContext = context.applicationContext
        if (UsageStatsTracker.isAccessibilityServiceEnabled(appContext)) {
            ScrollShieldAccessibilityService.requestPaymentPause(appContext)
            delay(300L)
        }
        WidgetSyncCoordinator.refreshAllWidgetsNow(appContext)
    }
}

/**
 * Lightweight on-demand snapshot refresh action.
 */
class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        WidgetSyncCoordinator.refreshAllWidgetsNow(context.applicationContext)
    }
}
