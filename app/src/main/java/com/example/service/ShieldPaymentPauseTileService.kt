package com.example.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * 1-tap Android Quick Settings Tile ("Access Shield") for frictionless banking & UPI payments.
 * - Tap when Active: triggers ScrollShieldAccessibilityService.disableSelf() immediately so strict
 *   payment apps open without Accessibility warnings, and posts a tap-to-resume notification.
 * - Tap when Paused: jumps directly to Android Accessibility Settings so you can re-enable in 1 tap.
 */
class ShieldPaymentPauseTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val enabled = UsageStatsTracker.isAccessibilityServiceEnabled(applicationContext)
        if (enabled) {
            ScrollShieldAccessibilityService.requestPaymentPause(applicationContext)
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                label = "Access Shield"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    subtitle = "Paused • Tap to resume"
                }
                updateTile()
            }
        } else {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pending = PendingIntent.getActivity(
                    this,
                    103,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pending)
            } else {
                startActivityAndCollapseLegacy(intent)
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startActivityAndCollapseLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val enabled = UsageStatsTracker.isAccessibilityServiceEnabled(applicationContext)
        tile.label = "Access Shield"
        if (enabled) {
            tile.state = Tile.STATE_ACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "Active • Tap for Pay"
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "Paused • Tap to resume"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestTileRefresh(context: Context) {
            try {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, ShieldPaymentPauseTileService::class.java)
                )
            } catch (_: Exception) {
            }
        }
    }
}
