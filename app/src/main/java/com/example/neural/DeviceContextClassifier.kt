package com.example.neural

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import com.example.data.local.NeuralContextState
import java.util.ArrayDeque
import java.util.Calendar

data class LiveDeviceContext(
    val contextState: NeuralContextState = NeuralContextState.MIDDAY_BREAK,
    val isCharging: Boolean = false,
    val batteryPercent: Int = 100,
    val appSwitchesLast5m: Int = 0,
    val isInteractive: Boolean = true,
    val isDndActive: Boolean = false
) {
    val signalBadges: List<String>
        get() = buildList {
            if (isCharging) add("Charging") else add("Battery ${batteryPercent}%")
            when {
                appSwitchesLast5m >= 4 -> add("$appSwitchesLast5m switches / 5m")
                appSwitchesLast5m > 0 -> add("$appSwitchesLast5m switch${if (appSwitchesLast5m == 1) "" else "es"} / 5m")
                else -> add("Steady focus")
            }
            if (isDndActive) add("DND")
        }
}

/**
 * Zero-GPS behavioral & device-state context classifier.
 * Uses only zero-permission system signals (BatteryManager, PowerManager, DND state,
 * clock time/weekday, and observed foreground app-switch cadence).
 */
object DeviceContextClassifier {

    private const val SWITCH_WINDOW_MS = 5L * 60_000L
    private const val MIN_SWITCH_DEBOUNCE_MS = 1_500L

    private val lock = Any()
    private val recentSwitches = ArrayDeque<Long>()
    private var lastObservedPackage: String? = null
    private var lastSwitchRecordedMs: Long = 0L

    fun recordAppSwitch(packageName: String, nowMs: Long = System.currentTimeMillis()) {
        if (packageName.isBlank()) return
        synchronized(lock) {
            pruneOldSwitchesLocked(nowMs)
            if (packageName != lastObservedPackage && (nowMs - lastSwitchRecordedMs) >= MIN_SWITCH_DEBOUNCE_MS) {
                lastObservedPackage = packageName
                lastSwitchRecordedMs = nowMs
                recentSwitches.addLast(nowMs)
            }
        }
    }

    fun getAppSwitchCountLast5m(nowMs: Long = System.currentTimeMillis()): Int {
        synchronized(lock) {
            pruneOldSwitchesLocked(nowMs)
            return recentSwitches.size
        }
    }

    fun captureLiveContext(
        context: Context,
        gapMinutes: Float,
        nowMs: Long = System.currentTimeMillis()
    ): LiveDeviceContext {
        val batteryIntent = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
            null
        }
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = plugged != 0 ||
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) {
            ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
        } else {
            100
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isInteractive = pm?.isInteractive ?: true

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val isDndActive = try {
            val filter = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
            filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        } catch (_: Exception) {
            false
        }

        val switches5m = getAppSwitchCountLast5m(nowMs)
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val dow = cal.get(Calendar.DAY_OF_WEEK)

        val inferred = inferContextState(
            hourOfDay = hour,
            dayOfWeek = dow,
            isCharging = isCharging,
            appSwitchCount5m = switches5m,
            gapMinutes = gapMinutes,
            isDndActive = isDndActive
        )

        return LiveDeviceContext(
            contextState = inferred,
            isCharging = isCharging,
            batteryPercent = batteryPct,
            appSwitchesLast5m = switches5m,
            isInteractive = isInteractive,
            isDndActive = isDndActive
        )
    }

    /**
     * Pure-Kotlin deterministic behavioral context classifier shared between live sensors,
     * 7-day UsageStats history bootstrapping, and JVM unit tests.
     */
    fun inferContextState(
        hourOfDay: Int,
        dayOfWeek: Int,
        isCharging: Boolean,
        appSwitchCount5m: Int,
        gapMinutes: Float,
        isDndActive: Boolean = false
    ): NeuralContextState {
        val isLateNight = hourOfDay >= 22 || hourOfDay <= 4
        val isWeekday = dayOfWeek != Calendar.SATURDAY && dayOfWeek != Calendar.SUNDAY

        return when {
            isLateNight && isCharging -> NeuralContextState.LATE_NIGHT_CHARGING
            appSwitchCount5m >= 4 -> NeuralContextState.RAPID_APP_HOPPING
            gapMinutes in 0.5f..20f -> NeuralContextState.POST_SESSION_REBOUND
            hourOfDay in 5..8 -> NeuralContextState.MORNING_WAKEUP
            hourOfDay >= 20 || hourOfDay <= 4 -> NeuralContextState.EVENING_WINDDOWN
            isWeekday && hourOfDay in 9..17 && (isDndActive || appSwitchCount5m <= 1) ->
                NeuralContextState.WORK_FOCUS
            else -> NeuralContextState.MIDDAY_BREAK
        }
    }

    private fun pruneOldSwitchesLocked(nowMs: Long) {
        val cutoff = nowMs - SWITCH_WINDOW_MS
        while (recentSwitches.isNotEmpty() && recentSwitches.first() < cutoff) {
            recentSwitches.removeFirst()
        }
    }
}
