package com.jarvis.mobile.service

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.jarvis.mobile.core.di.AppContainer
import com.jarvis.mobile.domain.notification.NotificationCategory
import com.jarvis.mobile.domain.notification.NotificationClassifier
import com.jarvis.mobile.engine.ProactiveEventEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class NotificationItem(
    val packageName: String,
    val title: String,
    val text: String,
    val time: Long
)

class JarvisNotificationListener : NotificationListenerService() {

    private val classifier = NotificationClassifier()
    private val scope = CoroutineScope(Dispatchers.IO)

    companion object {
        private const val TAG = "JarvisNotifListener"
        private const val MAX_NOTIFICATIONS = 10
        val recentNotifications = CopyOnWriteArrayList<NotificationItem>()

        private val processedHistory = ConcurrentHashMap<String, Long>()
        private val lastMessageTextByNotifId = ConcurrentHashMap<String, String>()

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
        val notif = s.notification ?: return
        val extras = notif.extras ?: return

        // BƯỚC 1 & 2: Bộ lọc Anti-Bubble & System Overlay
        if (pkg == "android") {
            Log.v(TAG, "Skipping system android overlay notification")
            return
        }

        if (pkg == "com.facebook.orca" && s.id == 20001) {
            Log.v(TAG, "Skipping Messenger Chat Bubbles status notification ID 20001")
            return
        }

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val lowerTitle = rawTitle.lowercase()
        val lowerText = rawText.lowercase()

        if (lowerTitle.contains("bong bóng chat") || lowerTitle == "messenger") {
            Log.v(TAG, "Skipping Chat Bubble / Generic Messenger title notification: '$rawTitle'")
            return
        }

        if (lowerText == "1 cuộc trò chuyện" ||
            lowerText == "bắt đầu cuộc trò chuyện" ||
            lowerText.contains("cuộc trò chuyện")
        ) {
            Log.v(TAG, "Skipping Chat Bubble status text notification: '$rawText'")
            return
        }

        // BƯỚC 3: Dọn dẹp Log (sử dụng Log.v)
        val hasMessagingStyle = extras.containsKey("android.messages")
        Log.v("NOTIF_DEBUG", "==== NEW NOTIFICATION ====")
        Log.v("NOTIF_DEBUG", "Package: $pkg | ID: ${s.id} | Tag: ${s.tag}")
        Log.v("NOTIF_DEBUG", "Title: $rawTitle | Text: $rawText")
        Log.v("NOTIF_DEBUG", "Has MessagingStyle: $hasMessagingStyle")
        if (hasMessagingStyle) {
            val messagesParcelable = extras.getParcelableArray("android.messages")
            Log.v("NOTIF_DEBUG", "MessagingStyle messages count: ${messagesParcelable?.size ?: 0}")
        }
        Log.v("NOTIF_DEBUG", "===========================")

        // Bỏ qua Group Summary
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            Log.v(TAG, "Skipping GROUP_SUMMARY notification from $pkg")
            return
        }

        val title = rawTitle
        var text = rawText

        // Lấy tin nhắn mới nhất từ MessagingStyle nếu có
        if (hasMessagingStyle) {
            val messagesArray = extras.getParcelableArray("android.messages")
            if (messagesArray != null && messagesArray.isNotEmpty()) {
                val lastMsg = messagesArray.last()
                if (lastMsg is Bundle) {
                    val msgText = lastMsg.getCharSequence("text")?.toString().orEmpty().trim()
                    if (msgText.isNotBlank()) text = msgText
                }
            }
        }

        if (title.isBlank() && text.isBlank()) return

        // Xử lý dựa trên ID thông báo và nội dung tin nhắn
        val notifIdKey = "$pkg:${s.id}:${s.tag}"
        val latestContent = "$title:$text"
        val lastTextForId = lastMessageTextByNotifId[notifIdKey]

        if (lastTextForId != null && lastTextForId == latestContent) {
            Log.v(TAG, "Skipping bubble/UI update for notifIdKey $notifIdKey with unchanged content: '$latestContent'")
            return
        }

        // Deduplication Filter (5s window)
        val now = System.currentTimeMillis()
        val notifKey = "$pkg:$title:$text"
        val lastProcessed = processedHistory[notifKey] ?: 0L
        if (now - lastProcessed < 5000L) {
            Log.v(TAG, "Skipping duplicate notification within 5s window from $pkg")
            return
        }

        // Cập nhật timestamp và nội dung gần nhất
        lastMessageTextByNotifId[notifIdKey] = latestContent
        processedHistory[notifKey] = now
        if (processedHistory.size > 100) {
            val oldTime = now - 60_000L
            processedHistory.entries.removeIf { it.value < oldTime }
        }

        val item = NotificationItem(
            packageName = pkg,
            title = title,
            text = text,
            time = if (s.postTime > 0) s.postTime else now
        )

        Log.d(TAG, "Notification posted from $pkg: title=$title, text=$text")
        addNotification(item)

        scope.launch {
            try {
                val appContainer = AppContainer(applicationContext)
                val allowedApps = appContainer.settingsRepository.getAllowedApps()

                val lowerPkg = pkg.lowercase()
                val isAllowed = allowedApps.isEmpty() || allowedApps.contains("*") || allowedApps.any { allowed ->
                    allowed.isNotBlank() && lowerPkg.contains(allowed.lowercase())
                }
                if (!isAllowed) {
                    Log.v(TAG, "Notification from $pkg skipped: not in allowed apps list $allowedApps")
                    return@launch
                }

                var category = classifier.quickClassify(pkg, title, text)
                if (category == NotificationCategory.UNKNOWN) {
                    category = classifier.classifyWithLLM("$title $text", appContainer.brain)
                }

                if (category == NotificationCategory.ADVERTISEMENT) {
                    Log.i(TAG, "Notification from $pkg classified as ADVERTISEMENT -> skipped")
                    return@launch
                }

                ProactiveEventEngine.getInstance(applicationContext).onNotificationCategoryReceived(
                    category = category,
                    packageName = pkg,
                    title = title,
                    text = text
                )
            } catch (e: Exception) {
                Log.e(TAG, "Error processing notification from $pkg: ${e.message}", e)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
    }
}
