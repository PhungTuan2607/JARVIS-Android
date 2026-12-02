package com.jarvis.mobile.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderScheduler(
    private val context: Context?,
    private val clock: Clock = Clock.system(ZoneId.of("Asia/Ho_Chi_Minh"))
) {

    fun canScheduleExactAlarms(): Boolean {
        val ctx = context ?: return true
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun openExactAlarmSettings() {
        val ctx = context ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${ctx.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private fun adjustHourWithModifier(rawHour: Int, modifier: String): Int {
        var h = rawHour
        val mod = modifier.lowercase()
        when (mod) {
            "trưa" -> {
                if (h in 1..11) h += 12
            }
            "chiều", "tối", "pm" -> {
                if (h < 12) h += 12
            }
            "đêm" -> {
                if (h == 12) h = 0
            }
            "sáng", "am" -> {
                if (h == 12) h = 0
            }
        }
        return h.coerceIn(0, 23)
    }

    /**
     * Parses target alarm/reminder time from multiple formats:
     * - Direct hour/minute integers
     * - Relative minutes offset
     * - ISO-8601 string
     * - "HH:mm" / "H:m" (e.g. "07:30", "19:00", "7:30 AM")
     * - Vietnamese format ("7h30", "7 giờ sáng", "7h", "19 giờ", "12 giờ đêm", "1 giờ trưa")
     */
    fun parseTargetTime(
        timeInput: String?,
        minutesOffset: Long = 0L,
        explicitHour: Int = -1,
        explicitMinute: Int = -1
    ): Long? {
        val zoneId = ZoneId.of("Asia/Ho_Chi_Minh")
        val now = ZonedDateTime.now(clock.withZone(zoneId))

        // 1. Direct explicit hour and minute integers
        if (explicitHour in 0..23) {
            val min = if (explicitMinute in 0..59) explicitMinute else 0
            var target = now.withHour(explicitHour).withMinute(min).withSecond(0).withNano(0)
            if (target.isBefore(now)) {
                target = target.plusDays(1)
            }
            return target.toInstant().toEpochMilli()
        }

        // 2. Relative minutes offset
        if (minutesOffset > 0L) {
            return now.plusMinutes(minutesOffset).toInstant().toEpochMilli()
        }

        val input = timeInput?.trim().orEmpty()
        if (input.isBlank()) return null

        // 3. ISO-8601 ZonedDateTime parse
        try {
            val zdt = ZonedDateTime.parse(input)
            return zdt.toInstant().toEpochMilli()
        } catch (_: Exception) {}

        // 4. "HH:mm" or "H:m" (e.g., "07:30", "19:00", "7:30 AM")
        val timeColonRegex = Regex("""(\d{1,2}):(\d{2})(?:\s*(AM|PM|sáng|trưa|chiều|tối|đêm))?""", RegexOption.IGNORE_CASE)
        val colonMatch = timeColonRegex.find(input)
        if (colonMatch != null) {
            val rawHour = colonMatch.groupValues[1].toInt()
            val minute = colonMatch.groupValues[2].toInt()
            val ampm = colonMatch.groupValues[3]
            val hour = adjustHourWithModifier(rawHour, ampm)

            var target = now.withHour(hour).withMinute(minute.coerceIn(0, 59)).withSecond(0).withNano(0)
            if (target.isBefore(now)) {
                target = target.plusDays(1)
            }
            return target.toInstant().toEpochMilli()
        }

        // 5. "7h30", "7h", "19h30", "7 giờ 30 phút", "7 giờ sáng", "7 giờ tối", "12 giờ đêm", "1 giờ trưa"
        val timeVietnameseRegex = Regex("""(\d{1,2})\s*(?:h|giờ)\s*(\d{1,2})?\s*(?:phút)?\s*(sáng|trưa|chiều|tối|đêm)?""", RegexOption.IGNORE_CASE)
        val vnMatch = timeVietnameseRegex.find(input)
        if (vnMatch != null) {
            val rawHour = vnMatch.groupValues[1].toInt()
            val minuteStr = vnMatch.groupValues[2]
            val minute = if (minuteStr.isNotBlank()) minuteStr.toInt() else 0
            val modifier = vnMatch.groupValues[3]
            val hour = adjustHourWithModifier(rawHour, modifier)

            var target = now.withHour(hour).withMinute(minute.coerceIn(0, 59)).withSecond(0).withNano(0)
            if (target.isBefore(now)) {
                target = target.plusDays(1)
            }
            return target.toInstant().toEpochMilli()
        }

        // 6. Pure digits like "700" -> 7:00, "1930" -> 19:30
        if (input.matches(Regex("""\d{3,4}"""))) {
            val num = input.toInt()
            val hour = num / 100
            val minute = num % 100
            var target = now.withHour(hour.coerceIn(0, 23)).withMinute(minute.coerceIn(0, 59)).withSecond(0).withNano(0)
            if (target.isBefore(now)) {
                target = target.plusDays(1)
            }
            return target.toInstant().toEpochMilli()
        }

        return null
    }

    fun scheduleReminder(id: Long, title: String, targetEpochMillis: Long, isAlarm: Boolean = false): Boolean {
        if (!canScheduleExactAlarms()) {
            openExactAlarmSettings()
            return false
        }

        val ctx = context ?: return false
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false

        val intent = Intent(ctx, AlarmReceiver::class.java).apply {
            putExtra(AlarmReceiver.EXTRA_ID, id)
            putExtra(AlarmReceiver.EXTRA_TITLE, if (isAlarm) "Báo thức J.A.R.V.I.S" else "Nhắc nhở J.A.R.V.I.S")
            putExtra(AlarmReceiver.EXTRA_MESSAGE, title)
        }

        val requestCode = (id % Int.MAX_VALUE).toInt()

        val pendingIntent = PendingIntent.getBroadcast(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return try {
            if (isAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val clockInfo = AlarmManager.AlarmClockInfo(targetEpochMillis, pendingIntent)
                alarmManager.setAlarmClock(clockInfo, pendingIntent)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetEpochMillis, pendingIntent)
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, targetEpochMillis, pendingIntent)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun cancelReminder(id: Long): Boolean {
        val ctx = context ?: return false
        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false

        val intent = Intent(ctx, AlarmReceiver::class.java)
        val requestCode = (id % Int.MAX_VALUE).toInt()

        val pendingIntent = PendingIntent.getBroadcast(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )

        return if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
            true
        } else {
            false
        }
    }
}
