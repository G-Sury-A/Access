package com.example.service

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import java.util.ArrayDeque
import java.util.Calendar

data class HistoricalUsageSignal(
    val timestampMs: Long,
    val packageName: String,
    val durationSeconds: Int,
    val isUrge: Boolean,
    val isCalmWindow: Boolean,
    val appSwitchCount5m: Int,
    val gapMinutes: Float
)

object UsageStatsTracker {

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expectedComponent = ComponentName(context, ScrollShieldAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentStr = splitter.next()
            val enabledComponent = ComponentName.unflattenFromString(componentStr)
            if (enabledComponent != null && enabledComponent == expectedComponent) {
                return true
            }
        }
        return false
    }

    fun openUsageAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startSettingsWithFallback(context, intent)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startSettingsWithFallback(context, intent)
    }

    private fun startSettingsWithFallback(context: Context, primaryIntent: Intent) {
        try {
            context.startActivity(primaryIntent)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (_: Exception) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
    }

    /**
     * Queries real foreground minutes today for the monitored social packages.
     * Returns a map of packageName -> foregroundMinutes.
     */
    fun queryTodayUsageMinutes(context: Context, packages: Set<String>): Map<String, Int> {
        if (!hasUsageStatsPermission(context)) return emptyMap()
        val usageStatsManager =
            context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startTime = cal.timeInMillis
        val endTime = System.currentTimeMillis()
        val stats = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            startTime,
            endTime
        ) ?: return emptyMap()

        val result = mutableMapOf<String, Long>()
        for (stat in stats) {
            if (stat.packageName in packages) {
                val prev = result[stat.packageName] ?: 0L
                result[stat.packageName] = prev + stat.totalTimeInForeground
            }
        }
        return result.mapValues { (_, ms) -> (ms / 60_000L).toInt() }
    }

    /**
     * One-time cold-start history scanner over the past [daysBack] days using UsageStatsManager.
     * Extracts real distracting app sessions (urge >= 60s, quick resist < 45s) and clean active
     * non-distracting hours (calm) alongside real 5-minute app-switch density and inter-visit gaps.
     */
    fun queryHistoricalUsageSignals(
        context: Context,
        monitoredPackages: Set<String>,
        daysBack: Int = 7,
        maxSignals: Int = 120
    ): List<HistoricalUsageSignal> {
        if (!hasUsageStatsPermission(context) || monitoredPackages.isEmpty()) return emptyList()
        val usageStatsManager =
            context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyList()

        val endTime = System.currentTimeMillis()
        val startTime = endTime - daysBack.toLong() * 24L * 60L * 60_000L
        val usageEvents = try {
            usageStatsManager.queryEvents(startTime, endTime)
        } catch (_: Exception) {
            return emptyList()
        } ?: return emptyList()

        val event = UsageEvents.Event()
        val activeStartByPkg = HashMap<String, Long>()
        val switchWindow = ArrayDeque<Long>()
        val signals = mutableListOf<HistoricalUsageSignal>()

        // Track hourly activity buckets (epochHour -> nonDistractingMs, hadDistractingVisit, sampleTs, switches)
        data class HourBucket(
            var nonDistractingMs: Long = 0L,
            var hadDistracting: Boolean = false,
            var lastActiveTs: Long = 0L,
            var lastSwitchCount: Int = 0
        )
        val hourBuckets = LinkedHashMap<Long, HourBucket>()

        var lastPkg: String? = null
        var lastUrgeTs = 0L

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val rawPkg = event.packageName ?: continue
            val pkg = if (rawPkg == "com.ss.android.ugc.trill") "com.zhiliaoapp.musically" else rawPkg
            val ts = event.timeStamp
            if (ts <= 0L) continue

            val isResumed = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                @Suppress("DEPRECATION") (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
            val isPaused = event.eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
                @Suppress("DEPRECATION") (event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND)

            if (isResumed) {
                while (switchWindow.isNotEmpty() && switchWindow.first() < ts - 5L * 60_000L) {
                    switchWindow.removeFirst()
                }
                if (pkg != lastPkg) {
                    switchWindow.addLast(ts)
                    lastPkg = pkg
                }
                activeStartByPkg[pkg] = ts
                val hourKey = ts / 3_600_000L
                val bucket = hourBuckets.getOrPut(hourKey) { HourBucket() }
                if (pkg in monitoredPackages) {
                    bucket.hadDistracting = true
                } else {
                    bucket.lastActiveTs = ts
                    bucket.lastSwitchCount = switchWindow.size
                }
            } else if (isPaused) {
                val started = activeStartByPkg.remove(pkg) ?: continue
                val durMs = (ts - started).coerceIn(0L, 2L * 3_600_000L)
                val durSec = (durMs / 1000L).toInt()
                val hourKey = started / 3_600_000L
                val bucket = hourBuckets.getOrPut(hourKey) { HourBucket() }

                if (pkg in monitoredPackages) {
                    bucket.hadDistracting = true
                    if (durSec >= 10) {
                        val gapMins = if (lastUrgeTs > 0L) {
                            ((started - lastUrgeTs).coerceAtLeast(0L) / 60_000f)
                        } else {
                            180f
                        }
                        val isUrge = durSec >= 60
                        if (isUrge) lastUrgeTs = ts
                        if (isUrge || durSec < 45) {
                            signals.add(
                                HistoricalUsageSignal(
                                    timestampMs = started,
                                    packageName = pkg,
                                    durationSeconds = durSec,
                                    isUrge = isUrge,
                                    isCalmWindow = false,
                                    appSwitchCount5m = switchWindow.size,
                                    gapMinutes = gapMins
                                )
                            )
                        }
                    }
                } else if (pkg != context.packageName && !pkg.contains("launcher")) {
                    bucket.nonDistractingMs += durMs
                    bucket.lastActiveTs = ts
                    bucket.lastSwitchCount = switchWindow.size
                }
            }
        }

        // Convert clean active non-distracting hours (>= 10 min active, 0 distracting opens) into Calm signals
        for ((_, bucket) in hourBuckets) {
            if (!bucket.hadDistracting && bucket.nonDistractingMs >= 10L * 60_000L && bucket.lastActiveTs > 0L) {
                signals.add(
                    HistoricalUsageSignal(
                        timestampMs = bucket.lastActiveTs,
                        packageName = "",
                        durationSeconds = (bucket.nonDistractingMs / 1000L).toInt().coerceAtMost(3600),
                        isUrge = false,
                        isCalmWindow = true,
                        appSwitchCount5m = bucket.lastSwitchCount,
                        gapMinutes = 180f
                    )
                )
            }
        }

        val sorted = signals.sortedBy { it.timestampMs }
        if (sorted.size <= maxSignals) return sorted

        // Keep most recent balanced slice up to maxSignals
        val urges = sorted.filter { it.isUrge }
        val calms = sorted.filter { !it.isUrge }
        val half = maxSignals / 2
        val pickedUrges = urges.takeLast(half)
        val pickedCalms = calms.takeLast(maxSignals - pickedUrges.size)
        return (pickedUrges + pickedCalms).sortedBy { it.timestampMs }
    }
}
