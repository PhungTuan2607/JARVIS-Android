package com.jarvis.mobile.service

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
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
        private val replyActions = CopyOnWriteArrayList<Triple<NotificationItem, Notification.Action, RemoteInput>>()

        fun replyToNotification(context: Context, senderQuery: String, replyText: String): Pair<Boolean, String> {
            val q = senderQuery.trim().lowercase()
            val entry = replyActions.firstOrNull { (item, _, _) ->
                q.isBlank() ||
                    item.title.lowercase().contains(q) ||
                    item.packageName.lowercase().contains(q)
            } ?: return false to "Không tìm thấy thông báo nào có thể trả lời cho '$senderQuery'."

            val (item, action, remoteInput) = entry
            return try {
                val intent = Intent()
                val bundle = Bundle().apply {
                    putCharSequence(remoteInput.resultKey, replyText)
                }
                RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
                action.actionIntent.send(context, 0, intent)
                Log.i(TAG, "Hands-free reply sent to ${item.title} (${item.packageName})")
                true to "Đã trả lời ${item.title}: \"$replyText\"."
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send RemoteInput reply: ${e.message}", e)
                false to "Không thể gửi trả lời cho ${item.title}: ${e.message}"
            }
        }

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

        internal fun isPackageAllowed(packageName: String, allowedApps: Set<String>): Boolean {
            val lowerPkg = packageName.trim().lowercase()
            if (lowerPkg.isBlank()) return false
            if (lowerPkg == "com.android.shell") return true
            if (allowedApps.contains("*")) return true
            return allowedApps.any { raw ->
                val allowed = raw.trim().lowercase()
                allowed.isNotBlank() && (lowerPkg == allowed || lowerPkg.startsWith("$allowed."))
            }
        }

        fun openNotificationAccessSettings(context: Context) {
            try {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open notification listener settings: ${e.message}")
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.i(TAG, "JarvisNotificationListener connected and ready.")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val s = sbn ?: return
        val pkg = s.packageName ?: ""
        val notif = s.notification ?: return
        val extras = notif.extras ?: return

        // 1. Skip System Android Overlay
        if (pkg == "android" || pkg == "com.android.systemui") {
            Log.v(TAG, "Skipping system overlay notification from $pkg")
            return
        }

        // 2. Skip Messenger Chat Bubbles status indicator (ID 20001 or bubble text)
        if (pkg == "com.facebook.orca" && s.id == 20001) {
            Log.v(TAG, "Skipping Messenger Chat Bubbles status notification ID 20001")
            return
        }

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val lowerText = rawText.lowercase()

        if (lowerText == "1 cuộc trò chuyện" || lowerText == "bắt đầu cuộc trò chuyện") {
            Log.v(TAG, "Skipping Chat Bubble status text notification: '$rawText'")
            return
        }

        // 3. Group Summary Check
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            Log.v(TAG, "Skipping GROUP_SUMMARY notification from $pkg")
            return
        }

        // 3b. Skip Android promo / recommendation categories
        if (notif.category == Notification.CATEGORY_PROMO || notif.category == Notification.CATEGORY_RECOMMENDATION) {
            Log.i(TAG, "NOTIF_RECEIVED pkg=$pkg category=${notif.category} decision=SKIP reason=System promo category")
            return
        }

        val title = rawTitle
        var text = rawText

        // Extract latest message from MessagingStyle if available
        val hasMessagingStyle = extras.containsKey("android.messages")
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

        // 4. Deduplication Filter (3s window)
        val notifIdKey = "$pkg:${s.id}:${s.tag}"
        val latestContent = "$title:$text"
        val lastTextForId = lastMessageTextByNotifId[notifIdKey]

        if (lastTextForId != null && lastTextForId == latestContent) {
            Log.v(TAG, "Skipping duplicate notification for $notifIdKey with unchanged content: '$latestContent'")
            return
        }

        val now = System.currentTimeMillis()
        val notifKey = "$pkg:$title:$text"
        val lastProcessed = processedHistory[notifKey] ?: 0L
        if (now - lastProcessed < 3000L) {
            Log.v(TAG, "Skipping duplicate notification within 3s window from $pkg")
            return
        }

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

        addNotification(item)

        // Store RemoteInput action for hands-free reply (Bixby-style)
        val replyPair = notif.actions?.firstNotNullOfOrNull { act ->
            val ri = act.remoteInputs?.firstOrNull()
            if (ri != null && act.actionIntent != null) act to ri else null
        }
        if (replyPair != null) {
            replyActions.removeAll { it.first.packageName == pkg && it.first.title == title }
            replyActions.add(0, Triple(item, replyPair.first, replyPair.second))
            while (replyActions.size > MAX_NOTIFICATIONS) {
                replyActions.removeAt(replyActions.lastIndex)
            }
        }

        scope.launch {
            try {
                val appContainer = AppContainer(applicationContext)
                val allowedApps = appContainer.settingsRepository.getAllowedApps()

                // An explicitly empty allow-list means "no app is allowed", never "all apps".
                val isAllowed = isPackageAllowed(pkg, allowedApps)

                if (!isAllowed) {
                    Log.i(TAG, "NOTIF_RECEIVED pkg=$pkg class=UNKNOWN decision=SKIP reason=Not in allowed apps list ($allowedApps)")
                    return@launch
                }

                val category = classifier.quickClassify(pkg, title, text)

                if (category == NotificationCategory.ADVERTISEMENT) {
                    Log.i(TAG, "NOTIF_RECEIVED pkg=$pkg class=ADVERTISEMENT decision=SKIP reason=Ad / promo keyword detected")
                    return@launch
                }

                val decision = "SPEAK"
                val reason = when (category) {
                    NotificationCategory.TRANSACTION_IN -> "Credit transaction (+)"
                    NotificationCategory.TRANSACTION_OUT -> "Debit transaction (-)"
                    NotificationCategory.REAL_MESSAGE -> "Real message from $pkg"
                    else -> "App notification from $pkg"
                }

                Log.i(TAG, "NOTIF_RECEIVED pkg=$pkg class=$category decision=$decision reason=$reason")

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
