package com.jarvis.mobile.data.context

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.domain.context.AudioRoute
import com.jarvis.mobile.domain.context.ContextSnapshot
import com.jarvis.mobile.domain.context.ContextSnapshotProvider
import com.jarvis.mobile.domain.context.NextCalendarEvent
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.domain.system.SystemHealthMonitor
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Android implementation of [ContextSnapshotProvider] reusing existing managers and repositories.
 * Never performs network calls and never throws: missing permissions or failing sources yield null.
 */
class AndroidContextSnapshotProvider(
    private val context: Context,
    private val db: JarvisDatabase? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val systemHealthMonitor: SystemHealthMonitor = SystemHealthMonitor(context),
    private val clock: Clock = Clock.system(ZoneId.of("Asia/Ho_Chi_Minh"))
) : ContextSnapshotProvider {

    companion object {
        private const val TWO_HOURS_MS = 2 * 60 * 60 * 1000L
        private const val THREE_HOURS_MS = 3 * 60 * 60 * 1000L
        private const val NEXT_EVENT_WINDOW_MS = 24 * 60 * 60 * 1000L
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }

    override suspend fun getSnapshot(): ContextSnapshot {
        val zoneId = ZoneId.of("Asia/Ho_Chi_Minh")
        val nowZdt = runCatching { ZonedDateTime.now(clock.withZone(zoneId)) }.getOrNull()
        val nowMillis = nowZdt?.toInstant()?.toEpochMilli()

        val batteryInfo = runCatching { systemHealthMonitor.getBatteryStatus(context) }.getOrNull()
        val audioRoute = runCatching { readAudioRoute() }.getOrNull()
        val nextEvent = if (nowMillis != null) {
            runCatching { readNextCalendarEvent(nowMillis) }.getOrNull()
        } else {
            null
        }
        val upcomingReminders2h = if (nowMillis != null) {
            runCatching { countUpcomingReminders2h(nowMillis) }.getOrNull()
        } else {
            null
        }
        val database = db
        val overdueTodoCount = if (nowMillis != null && database != null) {
            runCatching { database.todoDao().countOverdue(nowMillis) }.getOrNull()
        } else {
            null
        }
        val repo = settingsRepository
        val cachedWeather = if (nowMillis != null && repo != null) {
            runCatching {
                repo.getWeatherCache()?.takeIf { (_, _, updatedAt) ->
                    updatedAt <= nowMillis && (nowMillis - updatedAt) <= THREE_HOURS_MS
                }
            }.getOrNull()
        } else {
            null
        }
        val isQuietHours = if (nowZdt != null && repo != null) {
            runCatching {
                val (start, end) = repo.getQuietHours()
                ContextSnapshot.isWithinQuietHours(start, end, nowZdt.hour)
            }.getOrNull()
        } else {
            null
        }

        return ContextSnapshot(
            timestampMillis = nowMillis,
            timeFormatted = nowZdt?.format(TIME_FORMATTER),
            partOfDay = nowZdt?.let { ContextSnapshot.partOfDayForHour(it.hour) },
            dayOfWeek = nowZdt?.let { ContextSnapshot.dayOfWeekVi(it.dayOfWeek.value) },
            batteryPercent = batteryInfo?.first,
            isCharging = batteryInfo?.second,
            audioRoute = audioRoute,
            nextEvent = nextEvent,
            overdueTodoCount = overdueTodoCount,
            upcomingRemindersCount2h = upcomingReminders2h,
            isQuietHours = isQuietHours,
            weatherTempC = cachedWeather?.first,
            weatherSummary = cachedWeather?.second?.takeIf { it.isNotBlank() }
        )
    }

    private fun readAudioRoute(): AudioRoute? {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        if (outputs.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            }
        ) {
            return AudioRoute.BLUETOOTH
        }
        if (outputs.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
        ) {
            return AudioRoute.HEADSET
        }
        return AudioRoute.SPEAKER
    }

    private fun readNextCalendarEvent(nowMillis: Long): NextCalendarEvent? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, nowMillis)
        ContentUris.appendId(builder, nowMillis + NEXT_EVENT_WINDOW_MS)

        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN
        )
        val cursor = context.contentResolver.query(
            builder.build(),
            projection,
            null,
            null,
            "${CalendarContract.Instances.BEGIN} ASC"
        ) ?: return null

        cursor.use { c ->
            val titleIdx = c.getColumnIndex(CalendarContract.Instances.TITLE)
            val beginIdx = c.getColumnIndex(CalendarContract.Instances.BEGIN)
            while (c.moveToNext()) {
                val begin = if (beginIdx >= 0) c.getLong(beginIdx) else -1L
                if (begin < nowMillis) continue
                val title = (if (titleIdx >= 0) c.getString(titleIdx) else null)?.trim().orEmpty()
                val minutesUntil = ((begin - nowMillis) / 60_000L).toInt().coerceAtLeast(0)
                return NextCalendarEvent(title = title, minutesUntil = minutesUntil)
            }
        }
        return null
    }

    private suspend fun countUpcomingReminders2h(nowMillis: Long): Int? {
        val database = db ?: return null
        val limit = nowMillis + TWO_HOURS_MS
        val pending = database.reminderDao().getPending()
        return pending.count { it.targetEpochMillis in nowMillis..limit }
    }
}
