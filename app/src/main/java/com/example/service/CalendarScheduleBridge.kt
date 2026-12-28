package com.example.service

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ImportedCalendarWindow(
    val eventId: Long,
    val title: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val durationMinutes: Int,
    val daysOfWeekMask: Int
)

data class ImportedStrictPeriod(
    val eventId: Long,
    val label: String,
    val startDateKey: String,
    val endDateKey: String
)

object CalendarScheduleBridge {

    const val CALENDAR_TAG = "#AccessScroll"
    const val STRICT_CALENDAR_TAG = "#AccessStrict"
    const val MASK_MON = 1 shl 0
    const val MASK_TUE = 1 shl 1
    const val MASK_WED = 1 shl 2
    const val MASK_THU = 1 shl 3
    const val MASK_FRI = 1 shl 4
    const val MASK_SAT = 1 shl 5
    const val MASK_SUN = 1 shl 6
    const val MASK_WEEKDAYS = MASK_MON or MASK_TUE or MASK_WED or MASK_THU or MASK_FRI
    const val MASK_WEEKENDS = MASK_SAT or MASK_SUN
    const val MASK_EVERY_DAY = MASK_WEEKDAYS or MASK_WEEKENDS

    fun hasCalendarPermissions(context: Context): Boolean {
        val read = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        val write = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        return read && write
    }

    fun hasReadCalendarPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun calendarDayToBit(calendarDayOfWeek: Int): Int = when (calendarDayOfWeek) {
        Calendar.MONDAY -> MASK_MON
        Calendar.TUESDAY -> MASK_TUE
        Calendar.WEDNESDAY -> MASK_WED
        Calendar.THURSDAY -> MASK_THU
        Calendar.FRIDAY -> MASK_FRI
        Calendar.SATURDAY -> MASK_SAT
        Calendar.SUNDAY -> MASK_SUN
        else -> 0
    }

    fun isTodayIncludedInMask(daysOfWeekMask: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (daysOfWeekMask == 0) return false
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val todayBit = calendarDayToBit(cal.get(Calendar.DAY_OF_WEEK))
        return (daysOfWeekMask and todayBit) != 0
    }

    fun buildRrule(daysOfWeekMask: Int): String? {
        if (daysOfWeekMask == 0) return null
        val codes = buildList {
            if ((daysOfWeekMask and MASK_MON) != 0) add("MO")
            if ((daysOfWeekMask and MASK_TUE) != 0) add("TU")
            if ((daysOfWeekMask and MASK_WED) != 0) add("WE")
            if ((daysOfWeekMask and MASK_THU) != 0) add("TH")
            if ((daysOfWeekMask and MASK_FRI) != 0) add("FR")
            if ((daysOfWeekMask and MASK_SAT) != 0) add("SA")
            if ((daysOfWeekMask and MASK_SUN) != 0) add("SU")
        }
        if (codes.isEmpty()) return null
        return "FREQ=WEEKLY;BYDAY=${codes.joinToString(",")}"
    }

    fun parseRruleToMask(rrule: String?): Int {
        if (rrule.isNullOrBlank()) return 0
        val upper = rrule.uppercase()
        if (upper.contains("FREQ=DAILY")) return MASK_EVERY_DAY
        val byDayPart = upper.substringAfter("BYDAY=", "").substringBefore(";")
        if (byDayPart.isBlank()) return 0
        var mask = 0
        if (byDayPart.contains("MO")) mask = mask or MASK_MON
        if (byDayPart.contains("TU")) mask = mask or MASK_TUE
        if (byDayPart.contains("WE")) mask = mask or MASK_WED
        if (byDayPart.contains("TH")) mask = mask or MASK_THU
        if (byDayPart.contains("FR")) mask = mask or MASK_FRI
        if (byDayPart.contains("SA")) mask = mask or MASK_SAT
        if (byDayPart.contains("SU")) mask = mask or MASK_SUN
        return mask
    }

    fun formatDaysSummary(daysOfWeekMask: Int): String {
        return when (daysOfWeekMask) {
            0 -> "ONE-TIME"
            MASK_WEEKDAYS -> "MON–FRI"
            MASK_WEEKENDS -> "SAT–SUN"
            MASK_EVERY_DAY -> "EVERY DAY"
            else -> buildList {
                if ((daysOfWeekMask and MASK_MON) != 0) add("Mon")
                if ((daysOfWeekMask and MASK_TUE) != 0) add("Tue")
                if ((daysOfWeekMask and MASK_WED) != 0) add("Wed")
                if ((daysOfWeekMask and MASK_THU) != 0) add("Thu")
                if ((daysOfWeekMask and MASK_FRI) != 0) add("Fri")
                if ((daysOfWeekMask and MASK_SAT) != 0) add("Sat")
                if ((daysOfWeekMask and MASK_SUN) != 0) add("Sun")
            }.joinToString(" · ")
        }
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val clamped = ((minuteOfDay % 1440) + 1440) % 1440
        val hour24 = clamped / 60
        val min = clamped % 60
        val amPm = if (hour24 >= 12) "PM" else "AM"
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return "$hour12:${min.toString().padStart(2, '0')} $amPm"
    }

    fun insertScheduleEvent(
        context: Context,
        title: String,
        targetName: String,
        startEpochMs: Long,
        durationMinutes: Int,
        daysOfWeekMask: Int,
        isVaultFunded: Boolean
    ): Long {
        if (!hasCalendarPermissions(context)) return -1L
        val calendarId = findPrimaryWritableCalendarId(context) ?: return -1L

        return try {
            val rrule = buildRrule(daysOfWeekMask)
            val sourceDesc = if (isVaultFunded) "Time Vault bonus window" else "Recurring/Daily scroll window"
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, title)
                put(
                    CalendarContract.Events.DESCRIPTION,
                    "Scheduled by Access ($CALENDAR_TAG) • $targetName • $sourceDesc (${durationMinutes}m). Unused Reels & Shorts time automatically banks into your Time Vault (7-day expiry)."
                )
                put(CalendarContract.Events.DTSTART, startEpochMs)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                if (rrule != null) {
                    put(CalendarContract.Events.RRULE, rrule)
                    put(CalendarContract.Events.DURATION, "PT${durationMinutes}M")
                } else {
                    put(CalendarContract.Events.DTEND, startEpochMs + durationMinutes * 60_000L)
                }
            }
            val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            uri?.lastPathSegment?.toLongOrNull() ?: -1L
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("CalendarBridge", "Failed to insert Calendar event: ${e.message}")
            }
            -1L
        }
    }

    /**
     * Inserts an all-day `#AccessStrict` Lock-In Period event spanning `startDateKey..endDateKey` (inclusive)
     * into the user's Android Calendar app.
     */
    fun insertStrictPeriodEvent(
        context: Context,
        label: String,
        startDateKey: String,
        endDateKey: String
    ): Long {
        if (!hasCalendarPermissions(context)) return -1L
        val calendarId = findPrimaryWritableCalendarId(context) ?: return -1L

        return try {
            val startUtcMs = dateKeyToUtcMidnightMs(startDateKey)
            val endExclusiveUtcMs = dateKeyToUtcMidnightMs(endDateKey) + 86_400_000L
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, "Access Lock-In • $label")
                put(
                    CalendarContract.Events.DESCRIPTION,
                    "Strict Lock-In Period ($STRICT_CALENDAR_TAG) • 15m/day shared unscheduled allowance across distracting apps • Time Vault locked • +20m permanent Vault reward per Strict Day."
                )
                put(CalendarContract.Events.DTSTART, startUtcMs)
                put(CalendarContract.Events.DTEND, endExclusiveUtcMs)
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
            }
            val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            uri?.lastPathSegment?.toLongOrNull() ?: -1L
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("CalendarBridge", "Failed to insert Strict Lock-In event: ${e.message}")
            }
            -1L
        }
    }

    fun queryAccessEventsFromCalendar(context: Context): List<ImportedCalendarWindow> {
        if (!hasReadCalendarPermission(context)) return emptyList()
        val result = mutableListOf<ImportedCalendarWindow>()
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION,
            CalendarContract.Events.RRULE
        )
        val selection =
            "(${CalendarContract.Events.DELETED} IS NULL OR ${CalendarContract.Events.DELETED} = 0) AND " +
                "(${CalendarContract.Events.TITLE} LIKE ? OR ${CalendarContract.Events.DESCRIPTION} LIKE ?)"
        val selectionArgs = arrayOf("%Access Scroll%", "%$CALENDAR_TAG%")

        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Events.DTSTART} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CalendarContract.Events._ID)
                val titleIdx = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                val startIdx = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
                val endIdx = cursor.getColumnIndex(CalendarContract.Events.DTEND)
                val durIdx = cursor.getColumnIndex(CalendarContract.Events.DURATION)
                val rruleIdx = cursor.getColumnIndex(CalendarContract.Events.RRULE)

                while (cursor.moveToNext()) {
                    val eventId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val title = if (titleIdx >= 0) cursor.getString(titleIdx) ?: "Access Scroll" else "Access Scroll"
                    val startMs = if (startIdx >= 0) cursor.getLong(startIdx) else continue
                    val rawEndMs = if (endIdx >= 0) cursor.getLong(endIdx) else 0L
                    val rawDuration = if (durIdx >= 0) cursor.getString(durIdx) else null
                    val rrule = if (rruleIdx >= 0) cursor.getString(rruleIdx) else null

                    val durationMins = when {
                        !rawDuration.isNullOrBlank() -> parseIsoDurationMinutes(rawDuration)
                        rawEndMs > startMs -> ((rawEndMs - startMs) / 60_000L).toInt()
                        else -> 30
                    }.coerceIn(5, 480)

                    val startCal = Calendar.getInstance().apply { timeInMillis = startMs }
                    val startMinuteOfDay = startCal.get(Calendar.HOUR_OF_DAY) * 60 + startCal.get(Calendar.MINUTE)
                    val endMinuteOfDay = (startMinuteOfDay + durationMins).coerceAtMost(1439)
                    val mask = parseRruleToMask(rrule)

                    result.add(
                        ImportedCalendarWindow(
                            eventId = eventId,
                            title = title,
                            startEpochMs = startMs,
                            endEpochMs = startMs + durationMins * 60_000L,
                            startMinuteOfDay = startMinuteOfDay,
                            endMinuteOfDay = endMinuteOfDay,
                            durationMinutes = durationMins,
                            daysOfWeekMask = mask
                        )
                    )
                }
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("CalendarBridge", "Failed to query Calendar events: ${e.message}")
            }
        }
        return result
    }

    /**
     * Reads `#AccessStrict` / `Access Lock-In` all-day or multi-day events directly from Android Calendar.
     */
    fun queryStrictPeriodsFromCalendar(context: Context): List<ImportedStrictPeriod> {
        if (!hasReadCalendarPermission(context)) return emptyList()
        val result = mutableListOf<ImportedStrictPeriod>()
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.ALL_DAY
        )
        val selection =
            "(${CalendarContract.Events.DELETED} IS NULL OR ${CalendarContract.Events.DELETED} = 0) AND " +
                "(${CalendarContract.Events.TITLE} LIKE ? OR ${CalendarContract.Events.DESCRIPTION} LIKE ?)"
        val selectionArgs = arrayOf("%Access Lock-In%", "%$STRICT_CALENDAR_TAG%")

        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Events.DTSTART} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CalendarContract.Events._ID)
                val titleIdx = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                val startIdx = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
                val endIdx = cursor.getColumnIndex(CalendarContract.Events.DTEND)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Events.ALL_DAY)

                while (cursor.moveToNext()) {
                    val eventId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val rawTitle = if (titleIdx >= 0) cursor.getString(titleIdx) ?: "Strict Lock-In" else "Strict Lock-In"
                    val startMs = if (startIdx >= 0) cursor.getLong(startIdx) else continue
                    val rawEndMs = if (endIdx >= 0) cursor.getLong(endIdx) else startMs + 86_400_000L
                    val isAllDay = if (allDayIdx >= 0) cursor.getInt(allDayIdx) == 1 else false

                    val tz = if (isAllDay) TimeZone.getTimeZone("UTC") else TimeZone.getDefault()
                    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
                    val startKey = fmt.format(Date(startMs))
                    val inclusiveEndMs = if (isAllDay && rawEndMs > startMs) {
                        rawEndMs - 1_000L
                    } else {
                        maxOf(startMs, rawEndMs)
                    }
                    val endKey = fmt.format(Date(inclusiveEndMs))
                    val cleanLabel = rawTitle
                        .removePrefix("Access Lock-In • ")
                        .removePrefix("Access Lock-In - ")
                        .ifBlank { "Strict Lock-In" }
                        .take(40)

                    result.add(
                        ImportedStrictPeriod(
                            eventId = eventId,
                            label = cleanLabel,
                            startDateKey = startKey,
                            endDateKey = if (endKey < startKey) startKey else endKey
                        )
                    )
                }
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("CalendarBridge", "Failed to query Strict Lock-In Calendar events: ${e.message}")
            }
        }
        return result
    }

    fun openEventInCalendarApp(
        context: Context,
        calendarEventId: Long,
        title: String,
        startEpochMs: Long,
        durationMinutes: Int,
        daysOfWeekMask: Int
    ) {
        val intent = if (calendarEventId > 0L) {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, calendarEventId)
            Intent(Intent.ACTION_VIEW).setData(uri)
        } else {
            Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, title)
                putExtra(
                    CalendarContract.Events.DESCRIPTION,
                    "Scheduled by Access ($CALENDAR_TAG). Unused Reels & Shorts time banks to Time Vault."
                )
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startEpochMs)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startEpochMs + durationMinutes * 60_000L)
                buildRrule(daysOfWeekMask)?.let { putExtra(CalendarContract.Events.RRULE, it) }
            }
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("CalendarBridge", "No Calendar app available to handle intent: ${e.message}")
            }
        }
    }

    fun openStrictPeriodInCalendarApp(
        context: Context,
        calendarEventId: Long,
        label: String,
        startDateKey: String,
        endDateKey: String
    ) {
        val intent = if (calendarEventId > 0L) {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, calendarEventId)
            Intent(Intent.ACTION_VIEW).setData(uri)
        } else {
            Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, "Access Lock-In • $label")
                putExtra(
                    CalendarContract.Events.DESCRIPTION,
                    "Strict Lock-In Period ($STRICT_CALENDAR_TAG). 15m shared cap • Vault locked • +20m/day Vault bonus."
                )
                putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, dateKeyToUtcMidnightMs(startDateKey))
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, dateKeyToUtcMidnightMs(endDateKey) + 86_400_000L)
            }
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("CalendarBridge", "No Calendar app available to handle Strict Period intent: ${e.message}")
            }
        }
    }

    fun deleteScheduleEvent(context: Context, calendarEventId: Long): Boolean {
        if (calendarEventId <= 0L || !hasCalendarPermissions(context)) return false
        return try {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, calendarEventId)
            context.contentResolver.delete(uri, null, null) > 0
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("CalendarBridge", "Failed to delete Calendar event: ${e.message}")
            }
            false
        }
    }

    private fun dateKeyToUtcMidnightMs(dateKey: String): Long {
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            fmt.parse(dateKey)?.time ?: System.currentTimeMillis()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }

    private fun findPrimaryWritableCalendarId(context: Context): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val args = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())

        var fallbackId: Long? = null
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CalendarContract.Calendars._ID)
                val primaryIdx = cursor.getColumnIndex(CalendarContract.Calendars.IS_PRIMARY)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val isPrimary = if (primaryIdx >= 0) cursor.getInt(primaryIdx) == 1 else false
                    if (isPrimary) return id
                    if (fallbackId == null) fallbackId = id
                }
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("CalendarBridge", "Unable to locate writable Calendar: ${e.message}")
            }
        }
        return fallbackId
    }

    private fun parseIsoDurationMinutes(iso: String): Int {
        val upper = iso.uppercase()
        val hours = Regex("(\\d+)H").find(upper)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val mins = Regex("(\\d+)M").find(upper)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val secs = Regex("(\\d+)S").find(upper)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val total = hours * 60 + mins + (secs / 60)
        return if (total > 0) total else 30
    }
}
