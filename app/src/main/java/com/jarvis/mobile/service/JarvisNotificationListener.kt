package com.jarvis.mobile.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList

data class NotificationItem(
    val packageName: String,
    val title: String,
    val text: String,
    val time: Long
)

class JarvisNotificationListener : NotificationListenerService() {

    companion object {
        private const val TAG = "JarvisNotifListener"
        private const val MAX_NOTIFICATIONS = 10
        val recentNotifications = CopyOnWriteArrayList<NotificationItem>()

        fun getRecentNotifications(limit: Int = 5): List<NotificationItem> {
            Log.d(TAG, "getRecentNotifications: total in memory = ${recentNotifications.size}")
            return recentNotifications.take(limit)
        }

        fun addNotification(item: NotificationItem) {
            recentNotifications.add(0, item)
            while (recentNotifications.size > MAX_NOTIFICATIONS) {
                recentNotifications.removeAt(recentNotifications.lastIndex)
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val s = sbn ?: return
        val pkg = s.packageName ?: ""

        val extras = s.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

        if (title.isBlank() && text.isBlank()) return

        val item = NotificationItem(
            packageName = pkg,
            title = title,
            text = text,
            time = s.postTime
        )

        Log.d(TAG, "Notification posted from $pkg: title=$title, text=$text")
        addNotification(item)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
    }
}
