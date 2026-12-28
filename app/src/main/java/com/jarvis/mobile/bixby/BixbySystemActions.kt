package com.jarvis.mobile.bixby

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.mobile.automation.JarvisAccessibilityService
import com.jarvis.mobile.automation.ShizukuManager
import kotlinx.coroutines.runBlocking
import java.util.Locale

/**
 * Bixby-style device/system actions — **Shizuku-first** (no AccessibilityService required,
 * so banking apps stay unblocked!), with graceful fallback to AccessibilityService when available.
 */
object BixbySystemActions {
    private const val TAG = "BixbySystemActions"

    fun performGlobalAction(actionRaw: String): Pair<Boolean, String> {
        val action = actionRaw.trim().lowercase(Locale.ROOT)

        // 1. Prefer Shizuku (avoids banking app AccessibilityService blocks)
        if (ShizukuManager.hasPermission()) {
            val shizukuRes = performViaShizuku(action, actionRaw)
            if (shizukuRes != null) return shizukuRes
        }

        // 2. Fallback to AccessibilityService only if user enabled it
        val service = JarvisAccessibilityService.activeInstance
            ?: return false to "Shizuku chưa sẵn sàng/chưa cấp quyền (và Trợ năng đang tắt để tránh bị app ngân hàng chặn). Hãy mở Shizuku rồi thử lại."

        val code = when (action) {
            "home", "trang chủ", "về màn hình chính" -> AccessibilityService.GLOBAL_ACTION_HOME
            "back", "quay lại" -> AccessibilityService.GLOBAL_ACTION_BACK
            "recents", "đa nhiệm", "ứng dụng gần đây" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications", "thông báo", "mở thông báo" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings", "cài đặt nhanh" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "power_dialog", "nút nguồn" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
            "split_screen", "chia đôi màn hình" -> AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
            "lock_screen", "khóa màn hình", "lock" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
                } else {
                    return false to "Thiết bị không hỗ trợ khóa màn hình."
                }
            }
            "screenshot", "chụp màn hình", "chụp ảnh màn hình" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
                } else {
                    return false to "Thiết bị không hỗ trợ chụp màn hình."
                }
            }
            else -> return false to "Không hỗ trợ thao tác hệ thống '$actionRaw'."
        }

        return try {
            val ok = service.performGlobalAction(code)
            if (ok) true to "Đã thực hiện: $actionRaw." else false to "Không thể thực hiện '$actionRaw' lúc này."
        } catch (e: Exception) {
            Log.e(TAG, "performGlobalAction failed: ${e.message}", e)
            false to "Lỗi khi thực hiện '$actionRaw': ${e.message}"
        }
    }

    private fun performViaShizuku(action: String, actionRaw: String): Pair<Boolean, String>? {
        return try {
            val res = runBlocking {
                when (action) {
                    "home", "trang chủ", "về màn hình chính" ->
                        ShizukuManager.execShellArgs("input", "keyevent", "KEYCODE_HOME")
                    "back", "quay lại" ->
                        ShizukuManager.execShellArgs("input", "keyevent", "KEYCODE_BACK")
                    "recents", "đa nhiệm", "ứng dụng gần đây" ->
                        ShizukuManager.execShellArgs("input", "keyevent", "KEYCODE_APP_SWITCH")
                    "lock_screen", "khóa màn hình", "lock" ->
                        ShizukuManager.execShellArgs("input", "keyevent", "KEYCODE_SLEEP")
                    "power_dialog", "nút nguồn" ->
                        ShizukuManager.execShellArgs("input", "keyevent", "--longpress", "KEYCODE_POWER")
                    "notifications", "thông báo", "mở thông báo" ->
                        ShizukuManager.execShellArgs("cmd", "statusbar", "expand-notifications")
                    "quick_settings", "cài đặt nhanh" ->
                        ShizukuManager.execShellArgs("cmd", "statusbar", "expand-settings")
                    "screenshot", "chụp màn hình", "chụp ảnh màn hình" -> {
                        val path = "/sdcard/Pictures/JARVIS_${System.currentTimeMillis()}.png"
                        ShizukuManager.execShell("screencap -p $path && am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://$path")
                    }
                    "wifi_on" -> ShizukuManager.execShellArgs("svc", "wifi", "enable")
                    "wifi_off" -> ShizukuManager.execShellArgs("svc", "wifi", "disable")
                    "bt_on", "bluetooth_on" -> ShizukuManager.execShellArgs("svc", "bluetooth", "enable")
                    "bt_off", "bluetooth_off" -> ShizukuManager.execShellArgs("svc", "bluetooth", "disable")
                    "data_on" -> ShizukuManager.execShellArgs("svc", "data", "enable")
                    "data_off" -> ShizukuManager.execShellArgs("svc", "data", "disable")
                    "dnd_on" -> ShizukuManager.execShellArgs("cmd", "notification", "set_dnd", "priority")
                    "dnd_off" -> ShizukuManager.execShellArgs("cmd", "notification", "set_dnd", "off")
                    else -> return@runBlocking null
                }
            } ?: return null

            if (res.isSuccess) {
                true to "Đã thực hiện qua Shizuku: $actionRaw."
            } else {
                Log.w(TAG, "Shizuku action '$action' failed: ${res.error}")
                false to "Shizuku không thực hiện được '$actionRaw': ${res.error}"
            }
        } catch (e: Exception) {
            Log.e(TAG, "performViaShizuku error: ${e.message}", e)
            null
        }
    }

    fun openDeepSettings(context: Context, pageRaw: String): Pair<Boolean, String> {
        val page = pageRaw.trim().lowercase(Locale.ROOT)
        val intentAction = when (page) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth", "bt" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "màn hình", "độ sáng" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "âm thanh", "chuông" -> Settings.ACTION_SOUND_SETTINGS
            "battery", "pin", "tiết kiệm pin" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "apps", "ứng dụng" -> Settings.ACTION_APPLICATION_SETTINGS
            "airplane", "máy bay" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "location", "vị trí", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "nfc" -> Settings.ACTION_NFC_SETTINGS
            "dnd", "không làm phiền" -> Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS
            "storage", "bộ nhớ" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "accessibility", "trợ năng" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "language", "ngôn ngữ" -> Settings.ACTION_LOCALE_SETTINGS
            "date", "ngày giờ" -> Settings.ACTION_DATE_SETTINGS
            "hotspot", "điểm phát sóng" -> "android.settings.TETHER_SETTINGS"
            "network", "mạng", "4g", "5g", "mobile_data" -> Settings.ACTION_DATA_ROAMING_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }

        return try {
            val intent = Intent(intentAction).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true to "Đã mở cài đặt $pageRaw."
        } catch (e: Exception) {
            Log.w(TAG, "openDeepSettings fallback for '$pageRaw': ${e.message}")
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            false to "Không mở trực tiếp được '$pageRaw', đã mở Cài đặt chung."
        }
    }

    fun setChannelVolume(
        context: Context,
        channelRaw: String,
        percent: Int? = null,
        direction: String? = null
    ): Pair<Boolean, String> {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false to "Không thể truy cập AudioManager."

        val ch = channelRaw.trim().lowercase(Locale.ROOT)
        val (stream, label) = when (ch) {
            "ring", "chuông", "cuộc gọi đến" -> AudioManager.STREAM_RING to "chuông"
            "alarm", "báo thức" -> AudioManager.STREAM_ALARM to "báo thức"
            "notification", "notif", "thông báo" -> AudioManager.STREAM_NOTIFICATION to "thông báo"
            "call", "voice", "đàm thoại" -> AudioManager.STREAM_VOICE_CALL to "đàm thoại"
            else -> AudioManager.STREAM_MUSIC to "media"
        }

        return try {
            val max = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
            when {
                percent != null -> {
                    val clamped = percent.coerceIn(0, 100)
                    val target = ((clamped / 100f) * max).toInt().coerceIn(0, max)
                    audioManager.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI)
                    true to "Đã đặt âm lượng $label ở mức $clamped%."
                }
                direction?.lowercase(Locale.ROOT) == "mute" -> {
                    audioManager.setStreamVolume(stream, 0, AudioManager.FLAG_SHOW_UI)
                    true to "Đã tắt tiếng kênh $label."
                }
                direction?.lowercase(Locale.ROOT) == "up" -> {
                    audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    true to "Đã tăng âm lượng $label."
                }
                direction?.lowercase(Locale.ROOT) == "down" -> {
                    audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    true to "Đã giảm âm lượng $label."
                }
                else -> {
                    val cur = audioManager.getStreamVolume(stream)
                    val curPct = (cur * 100) / max
                    true to "Âm lượng $label hiện tại là $curPct%."
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "setChannelVolume failed: ${e.message}", e)
            false to "Không thể chỉnh âm lượng $label (có thể do quyền DND): ${e.message}"
        }
    }

    fun dumpActiveScreenText(maxChars: Int = 2500): Pair<Boolean, String> {
        // 1. Prefer Shizuku uiautomator dump (works without AccessibilityService!)
        if (ShizukuManager.hasPermission()) {
            val xml = runBlocking {
                val res = ShizukuManager.execShell("uiautomator dump /data/local/tmp/jarvis_ui.xml >/dev/null && cat /data/local/tmp/jarvis_ui.xml")
                if (res.isSuccess) res.output else ""
            }
            if (xml.isNotBlank()) {
                val extracted = extractTextFromUiXml(xml, maxChars)
                if (extracted.isNotBlank()) {
                    return true to extracted
                }
            }
        }

        // 2. Fallback to AccessibilityService
        val service = JarvisAccessibilityService.activeInstance
            ?: return false to "Shizuku chưa sẵn sàng (và Trợ năng đang tắt) để đọc màn hình."

        val root = service.rootInActiveWindow
            ?: return false to "Không lấy được nội dung màn hình hiện tại."

        val sb = StringBuilder()
        val seen = HashSet<String>()
        collectVisibleText(root, sb, seen, maxChars)
        val result = sb.toString().trim()
        return if (result.isEmpty()) {
            false to "Màn hình hiện tại không có văn bản đọc được."
        } else {
            true to result
        }
    }

    private fun extractTextFromUiXml(xml: String, maxChars: Int): String {
        val regex = Regex("""(?:text|content-desc)="([^"]{2,})"""")
        val seen = LinkedHashSet<String>()
        val sb = StringBuilder()
        for (m in regex.findAll(xml)) {
            val t = m.groupValues[1].trim()
            if (t.isNotBlank() && seen.add(t)) {
                if (sb.isNotEmpty()) sb.append(" · ")
                sb.append(t)
                if (sb.length >= maxChars) break
            }
        }
        return sb.toString().trim()
    }

    fun setBrightness(context: Context, percent: Int): Pair<Boolean, String> {
        val clamped = percent.coerceIn(0, 100)
        val value = ((clamped / 100f) * 255f).toInt().coerceIn(1, 255)

        // 1. Prefer Shizuku (no WRITE_SETTINGS prompt needed)
        if (ShizukuManager.hasPermission()) {
            val res = runBlocking {
                ShizukuManager.execShell(
                    "settings put system screen_brightness_mode 0 && settings put system screen_brightness $value"
                )
            }
            if (res.isSuccess) {
                return true to "Đã đặt độ sáng màn hình ở mức $clamped% (Shizuku)."
            }
        }

        // 2. Fallback to Settings.System API
        return try {
            if (!Settings.System.canWrite(context)) {
                openDeepSettings(context, "display")
                return false to "Cần Shizuku hoặc quyền 'Chỉnh sửa cài đặt hệ thống' để đặt độ sáng tự động. Đã mở cài đặt Màn hình."
            }
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            true to "Đã đặt độ sáng màn hình ở mức $clamped%."
        } catch (e: Exception) {
            Log.e(TAG, "setBrightness failed: ${e.message}", e)
            false to "Không thể chỉnh độ sáng màn hình: ${e.message}"
        }
    }

    fun sendMessageIntent(
        context: Context,
        appRaw: String,
        recipient: String,
        message: String
    ): Pair<Boolean, String> {
        val app = appRaw.trim().lowercase(Locale.ROOT)
        return try {
            val intent = when {
                app.contains("sms") || app.contains("tin nhắn") || recipient.matches(Regex("""^[+0-9\s\-]{6,}$""")) -> {
                    Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:${recipient.trim()}")).apply {
                        putExtra("sms_body", message)
                    }
                }
                app.contains("zalo") -> {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        setPackage("com.zing.zalo")
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                }
                app.contains("mess") || app.contains("orca") -> {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        setPackage("com.facebook.orca")
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                }
                app.contains("whatsapp") -> {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        setPackage("com.whatsapp")
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                }
                else -> {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                }
            }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

            context.startActivity(intent)
            true to "Đã mở ứng dụng gửi tin nhắn${if (recipient.isNotBlank()) " tới $recipient" else ""} với nội dung \"$message\"."
        } catch (e: Exception) {
            Log.e(TAG, "sendMessageIntent failed: ${e.message}", e)
            false to "Không thể mở ứng dụng nhắn tin: ${e.message}"
        }
    }

    private fun collectVisibleText(
        node: AccessibilityNodeInfo?,
        sb: StringBuilder,
        seen: MutableSet<String>,
        maxChars: Int
    ) {
        if (node == null || sb.length >= maxChars) return
        val txt = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val candidate = if (txt.isNotBlank()) txt else desc
        if (candidate.isNotBlank() && candidate.length > 1 && seen.add(candidate)) {
            if (sb.isNotEmpty()) sb.append(" · ")
            sb.append(candidate)
        }
        for (i in 0 until node.childCount) {
            if (sb.length >= maxChars) break
            collectVisibleText(node.getChild(i), sb, seen, maxChars)
        }
    }
}
