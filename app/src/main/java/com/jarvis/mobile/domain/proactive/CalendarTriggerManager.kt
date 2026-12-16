package com.jarvis.mobile.domain.proactive

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.jarvis.mobile.engine.ProactiveEventEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CalendarTriggerManager(
    private val context: Context,
    private val proactiveEngine: ProactiveEventEngine
) {
    companion object {
        private const val TAG = "CalendarTriggerManager"
        private const val PREF_NAME = "calendar_reminders"
        private const val SEVEN_DAYS_MS = 7 * 24 * 60 * 60 * 1000L
        private const val THIRTY_MINUTES_MS = 30 * 60 * 1000L
    }

    suspend fun checkUpcomingEvents() = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Skipped: calendar permission not granted")
            return@withContext
        }

        val now = System.currentTimeMillis()
        val upcomingLimit = now + THIRTY_MINUTES_MS
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) ?: return@withContext

        Log.i(TAG, "checkUpcomingEvents START — now=$now, limit=$upcomingLimit, prefsSize=${prefs.all.size}")

        // Cleanup keys older than 7 days
        val allEntries = prefs.all.orEmpty()
        val editor = prefs.edit()
        if (editor != null) {
            allEntries.forEach { (key, value) ->
                val timestamp = (value as? Long) ?: 0L
                if (now - timestamp > SEVEN_DAYS_MS) {
                    editor.remove(key)
                }
            }
            editor.apply()
        }

        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

        // 1. First try querying CalendarContract.Instances (expands recurring events + single events in window [now, now+30m])
        var handledCount = 0
        try {
            val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(builder, now)
            ContentUris.appendId(builder, upcomingLimit)

            val instancesProjection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN
            )

            val cursor = context.contentResolver.query(
                builder.build(),
                instancesProjection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )

            cursor?.use { c ->
                Log.i(TAG, "Instances query returned ${c.count} events in window [now, +30m]")
                val idIdx = c.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                val titleIdx = c.getColumnIndex(CalendarContract.Instances.TITLE)
                val beginIdx = c.getColumnIndex(CalendarContract.Instances.BEGIN)

                while (c.moveToNext()) {
                    val eventId = if (idIdx >= 0) c.getLong(idIdx) else -1L
                    val rawTitle = if (titleIdx >= 0) c.getString(titleIdx) else null
                    val title = if (!rawTitle.isNullOrBlank()) rawTitle.trim() else ""
                    val dtStart = if (beginIdx >= 0) c.getLong(beginIdx) else 0L

                    if (eventId == -1L || dtStart <= 0L) continue

                    val key = "${eventId}_${dtStart}"
                    val alreadyNotified = prefs.contains(key)
                    Log.i(TAG, "Instance found: id=$eventId, title='$title', begin=$dtStart, key=$key, alreadyNotified=$alreadyNotified")

                    if (!alreadyNotified) {
                        val formattedTime = timeFormat.format(Date(dtStart))
                        val message = if (title.isNotBlank()) "Sự kiện '$title' sẽ bắt đầu lúc $formattedTime" else "Có sự kiện sẽ bắt đầu lúc $formattedTime"
                        Log.i(TAG, "Triggering CALENDAR_UPCOMING: $message")
                        proactiveEngine.onEventOccurred("CALENDAR_UPCOMING", message)
                        prefs.edit().putLong(key, now).apply()
                    }
                    handledCount++
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query calendar instances: ${e.message}", e)
        }

        if (handledCount > 0) return@withContext

        // 2. Fallback to CalendarContract.Events query if Instances returned 0 rows
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART
        )
        val selection = "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ? AND (${CalendarContract.Events.DELETED} = 0 OR ${CalendarContract.Events.DELETED} IS NULL)"
        val selectionArgs = arrayOf(now.toString(), upcomingLimit.toString())
        val sortOrder = "${CalendarContract.Events.DTSTART} ASC"

        try {
            val cursor = context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )

            if (cursor == null) {
                Log.w(TAG, "Events query returned NULL cursor")
            } else {
                cursor.use { c ->
                    Log.i(TAG, "Events query returned ${c.count} events in window [now, +30m]")
                    val idIdx = c.getColumnIndex(CalendarContract.Events._ID)
                    val titleIdx = c.getColumnIndex(CalendarContract.Events.TITLE)
                    val startIdx = c.getColumnIndex(CalendarContract.Events.DTSTART)

                    while (c.moveToNext()) {
                        val eventId = if (idIdx >= 0) c.getLong(idIdx) else -1L
                        val rawTitle = if (titleIdx >= 0) c.getString(titleIdx) else null
                        val title = if (!rawTitle.isNullOrBlank()) rawTitle.trim() else ""
                        val dtStart = if (startIdx >= 0) c.getLong(startIdx) else 0L

                        if (eventId == -1L || dtStart <= 0L) continue

                        val key = "${eventId}_${dtStart}"
                        val alreadyNotified = prefs.contains(key)
                        Log.i(TAG, "Event found: id=$eventId, title='$title', start=$dtStart, key=$key, alreadyNotified=$alreadyNotified")

                        if (!alreadyNotified) {
                            val formattedTime = timeFormat.format(Date(dtStart))
                            val message = if (title.isNotBlank()) "Sự kiện '$title' sẽ bắt đầu lúc $formattedTime" else "Có sự kiện sẽ bắt đầu lúc $formattedTime"
                            Log.i(TAG, "Triggering CALENDAR_UPCOMING: $message")
                            proactiveEngine.onEventOccurred("CALENDAR_UPCOMING", message)
                            prefs.edit().putLong(key, now).apply()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query calendar events fallback: ${e.message}", e)
        }
    }
}
