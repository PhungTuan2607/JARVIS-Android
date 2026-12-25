package com.jarvis.mobile.automation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

object ShizukuActionExecutor {
    private const val TAG = "ShizukuActionExecutor"

    suspend fun execute(
        action: JarvisAction,
        scanResult: ScanResult,
        context: Context
    ): ActionResult {
        Log.d(TAG, "Executing Shizuku action: $action")
        return when (action) {
            is JarvisAction.OpenApp -> executeOpenApp(action.packageName, context)
            is JarvisAction.ClickNode -> executeClickNode(action.index, scanResult)
            is JarvisAction.ClickText -> executeClickText(action.text, scanResult)
            is JarvisAction.TypeText -> executeTypeText(action.index, action.text, scanResult, context)
            is JarvisAction.Scroll -> executeScroll(action.direction, scanResult)
            is JarvisAction.SystemBack -> executeSystemBack()
            is JarvisAction.SystemHome -> executeSystemHome()
            is JarvisAction.Wait -> executeWait(action.durationMs)
            is JarvisAction.Done -> ActionResult(true, "Hoàn thành: ${action.summary}")
        }
    }

    private val APP_ALIASES = mapOf(
        "facebook" to "com.facebook.katana",
        "fb" to "com.facebook.katana",
        "face" to "com.facebook.katana",
        "messenger" to "com.facebook.orca",
        "mess" to "com.facebook.orca",
        "mss" to "com.facebook.orca",
        "settings" to "com.android.settings",
        "cài đặt" to "com.android.settings"
    )

    private suspend fun executeOpenApp(packageName: String, context: Context): ActionResult {
        val raw = packageName.trim()
        val resolvedPkg = APP_ALIASES[raw.lowercase()] ?: raw
        if (!AutomationSecurity.isValidPackageName(resolvedPkg)) {
            Log.w(TAG, "OPEN_APP rejected invalid package '$resolvedPkg'")
            return ActionResult(false, "Tên gói ứng dụng không hợp lệ.")
        }
        if (AutomationSecurity.isPackageDenied(resolvedPkg)) {
            Log.w(TAG, "OPEN_APP denied sensitive package '$resolvedPkg'")
            return ActionResult(false, "Tôi không thể tự động điều khiển ứng dụng tài chính/hành chính ($resolvedPkg).")
        }
        return try {
            val pm = context.packageManager
            val intent = pm.getLaunchIntentForPackage(resolvedPkg)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                Log.i(TAG, "OPEN_APP input='$raw' resolvedPkg=$resolvedPkg method=intent result=ok")
                return ActionResult(true, "Đã mở ứng dụng $resolvedPkg")
            }

            // Shizuku shell resolve + launch fallback
            val resolveRes = ShizukuManager.execShellArgs("cmd", "package", "resolve-activity", "--brief", resolvedPkg)
            val component = if (resolveRes.isSuccess) {
                resolveRes.output.lineSequence()
                    .map { it.trim() }
                    .lastOrNull { AutomationSecurity.isValidComponentName(it) && !it.startsWith("priority=") }
            } else {
                null
            }

            val launchArgs = if (!component.isNullOrBlank()) {
                arrayOf("am", "start", "-n", component)
            } else {
                arrayOf("monkey", "-p", resolvedPkg, "-c", "android.intent.category.LAUNCHER", "1")
            }
            val res = ShizukuManager.execShellArgs(*launchArgs)
            if (res.isSuccess) {
                Log.i(TAG, "OPEN_APP input='$raw' resolvedPkg=$resolvedPkg method=shizuku result=ok")
                ActionResult(true, "Đã mở ứng dụng $resolvedPkg via Shizuku shell")
            } else if (!component.isNullOrBlank()) {
                val monkeyRes = ShizukuManager.execShellArgs("monkey", "-p", resolvedPkg, "-c", "android.intent.category.LAUNCHER", "1")
                if (monkeyRes.isSuccess) {
                    Log.i(TAG, "OPEN_APP input='$raw' resolvedPkg=$resolvedPkg method=shizuku result=ok")
                    ActionResult(true, "Đã mở ứng dụng $resolvedPkg via Shizuku shell")
                } else {
                    Log.w(TAG, "OPEN_APP input='$raw' resolvedPkg=$resolvedPkg method=shizuku result=failed(${monkeyRes.error})")
                    ActionResult(false, "Tôi không tìm thấy ứng dụng $raw trên thiết bị.")
                }
            } else {
                Log.w(TAG, "OPEN_APP input='$raw' resolvedPkg=$resolvedPkg method=shizuku result=failed(${res.error})")
                ActionResult(false, "Tôi không tìm thấy ứng dụng $raw trên thiết bị.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "OPEN_APP input='$raw' resolvedPkg=$resolvedPkg method=none result=error(${e.message})", e)
            ActionResult(false, "Tôi không tìm thấy ứng dụng $raw trên thiết bị.")
        }
    }

    private suspend fun executeClickNode(
        index: Int,
        scanResult: ScanResult
    ): ActionResult {
        val target = scanResult.nodes.firstOrNull { it.index == index }
            ?: return ActionResult(false, "Không tìm thấy node chỉ mục $index")

        val cx = target.bounds.centerX()
        val cy = target.bounds.centerY()
        val cmd = "input tap $cx $cy"
        val res = ShizukuManager.execShell(cmd)

        return if (res.isSuccess) {
            ActionResult(true, "Đã chạm tại ($cx, $cy) cho node [$index]")
        } else {
            ActionResult(false, "Không thể chạm node [$index]: ${res.error}")
        }
    }

    private suspend fun executeClickText(
        text: String,
        scanResult: ScanResult
    ): ActionResult {
        val match = scanResult.nodes.firstOrNull { snapshot ->
            snapshot.text.contains(text, ignoreCase = true) ||
                    snapshot.contentDescription.contains(text, ignoreCase = true)
        } ?: return ActionResult(false, "Không tìm thấy phần tử có văn bản '$text'")

        return executeClickNode(match.index, scanResult)
    }

    private suspend fun executeTypeText(
        index: Int,
        text: String,
        scanResult: ScanResult,
        context: Context
    ): ActionResult {
        val target = scanResult.nodes.firstOrNull { it.index == index }
            ?: scanResult.nodes.firstOrNull { it.isEditable }

        if (target != null) {
            val cx = target.bounds.centerX()
            val cy = target.bounds.centerY()
            ShizukuManager.execShell("input tap $cx $cy")
            delay(200L)
        }

        // Copy text to Android Clipboard for full Vietnamese/Unicode support
        val copySuccess = withContext(Dispatchers.Main) {
            try {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = ClipData.newPlainText("jarvis_input", text)
                clipboard?.setPrimaryClip(clip)
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set clipboard: ${e.message}")
                false
            }
        }

        if (copySuccess) {
            // Keycode 279 is KEYCODE_PASTE
            val pasteRes = ShizukuManager.execShell("input keyevent 279")
            if (pasteRes.isSuccess) {
                return ActionResult(true, "Đã dán văn bản '$text' vào ô nhập liệu")
            }
        }

        // Fallback: argv-only invocation, never interpolate text into a shell program.
        val inputArg = text.replace(" ", "%s")
        val typeRes = ShizukuManager.execShellArgs("input", "text", inputArg)
        return if (typeRes.isSuccess) {
            ActionResult(true, "Đã nhập văn bản vào ô [$index]")
        } else {
            ActionResult(false, "Không thể nhập văn bản vào ô [$index]: ${typeRes.error}")
        }
    }

    private suspend fun executeScroll(
        direction: ScrollDirection,
        scanResult: ScanResult
    ): ActionResult {
        // Determine screen bounds from nodes or fallback
        val maxRight = scanResult.nodes.maxOfOrNull { it.bounds.right } ?: 1080
        val maxBottom = scanResult.nodes.maxOfOrNull { it.bounds.bottom } ?: 2400

        val width = maxRight.coerceAtLeast(720)
        val height = maxBottom.coerceAtLeast(1280)

        val startX: Int
        val startY: Int
        val endX: Int
        val endY: Int

        when (direction) {
            ScrollDirection.DOWN -> {
                startX = width / 2
                startY = (height * 0.7f).toInt()
                endX = width / 2
                endY = (height * 0.3f).toInt()
            }
            ScrollDirection.UP -> {
                startX = width / 2
                startY = (height * 0.3f).toInt()
                endX = width / 2
                endY = (height * 0.7f).toInt()
            }
            ScrollDirection.RIGHT -> {
                startX = (width * 0.8f).toInt()
                startY = height / 2
                endX = (width * 0.2f).toInt()
                endY = height / 2
            }
            ScrollDirection.LEFT -> {
                startX = (width * 0.2f).toInt()
                startY = height / 2
                endX = (width * 0.8f).toInt()
                endY = height / 2
            }
        }

        val cmd = "input swipe $startX $startY $endX $endY 300"
        val res = ShizukuManager.execShell(cmd)

        return if (res.isSuccess) {
            ActionResult(true, "Đã cuộn $direction qua Shizuku")
        } else {
            ActionResult(false, "Không thể cuộn $direction: ${res.error}")
        }
    }

    private suspend fun executeSystemBack(): ActionResult {
        val res = ShizukuManager.execShell("input keyevent 4")
        return ActionResult(res.isSuccess, if (res.isSuccess) "Đã thực hiện Quay lại" else "Không thể Quay lại: ${res.error}")
    }

    private suspend fun executeSystemHome(): ActionResult {
        val res = ShizukuManager.execShell("input keyevent 3")
        return ActionResult(res.isSuccess, if (res.isSuccess) "Đã về Màn hình chính" else "Không thể về Màn hình chính: ${res.error}")
    }

    private suspend fun executeWait(durationMs: Long): ActionResult {
        delay(durationMs.coerceAtLeast(100L))
        return ActionResult(true, "Đã chờ ${durationMs}ms")
    }
}
