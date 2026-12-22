package com.jarvis.mobile.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay

object ActionExecutor {
    private const val TAG = "ActionExecutor"

    suspend fun execute(
        action: JarvisAction,
        scanResult: ScanResult,
        service: AccessibilityService,
        context: Context
    ): ActionResult {
        Log.d(TAG, "Executing action: $action")
        return when (action) {
            is JarvisAction.OpenApp -> executeOpenApp(action.packageName, context)
            is JarvisAction.ClickNode -> executeClickNode(action.index, scanResult, service)
            is JarvisAction.ClickText -> executeClickText(action.text, scanResult, service)
            is JarvisAction.TypeText -> executeTypeText(action.index, action.text, scanResult, service)
            is JarvisAction.Scroll -> executeScroll(action.direction, scanResult, service)
            is JarvisAction.SystemBack -> executeSystemBack(service)
            is JarvisAction.SystemHome -> executeSystemHome(service)
            is JarvisAction.Wait -> executeWait(action.durationMs)
            is JarvisAction.Done -> ActionResult(true, "Hoàn thành: ${action.summary}")
        }
    }

    private fun executeOpenApp(packageName: String, context: Context): ActionResult {
        return try {
            val pm = context.packageManager
            val intent = pm.getLaunchIntentForPackage(packageName)
                ?: return ActionResult(false, "Không tìm thấy ứng dụng có gói: $packageName")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            ActionResult(true, "Đã mở ứng dụng $packageName")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open app: $packageName", e)
            ActionResult(false, "Lỗi khi mở ứng dụng: ${e.message}")
        }
    }

    private fun executeClickNode(
        index: Int,
        scanResult: ScanResult,
        service: AccessibilityService
    ): ActionResult {
        val target = scanResult.nodes.firstOrNull { it.index == index }
            ?: return ActionResult(false, "Không tìm thấy node chỉ mục $index")

        val nodeInfo = target.nodeInfo
        if (nodeInfo != null && nodeInfo.isClickable) {
            val success = nodeInfo.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (success) {
                return ActionResult(true, "Đã nhấp vào node [$index]")
            }
        }

        // Parent click fallback
        var parent = nodeInfo?.parent
        while (parent != null) {
            if (parent.isClickable) {
                if (parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return ActionResult(true, "Đã nhấp vào node cha của [$index]")
                }
            }
            parent = parent.parent
        }

        // Gesture tap fallback
        val centerX = target.bounds.exactCenterX()
        val centerY = target.bounds.exactCenterY()
        val gestureSuccess = dispatchGestureTap(service, centerX, centerY)
        return if (gestureSuccess) {
            ActionResult(true, "Đã thực hiện chạm tại vị trí ($centerX, $centerY) cho node [$index]")
        } else {
            ActionResult(false, "Không thể nhấp vào node [$index]")
        }
    }

    private fun executeClickText(
        text: String,
        scanResult: ScanResult,
        service: AccessibilityService
    ): ActionResult {
        val match = scanResult.nodes.firstOrNull { snapshot ->
            snapshot.text.contains(text, ignoreCase = true) ||
                    snapshot.contentDescription.contains(text, ignoreCase = true)
        } ?: return ActionResult(false, "Không tìm thấy phần tử có văn bản '$text'")

        return executeClickNode(match.index, scanResult, service)
    }

    private fun executeTypeText(
        index: Int,
        text: String,
        scanResult: ScanResult,
        service: AccessibilityService
    ): ActionResult {
        val target = scanResult.nodes.firstOrNull { it.index == index }
            ?: scanResult.nodes.firstOrNull { it.isEditable }
            ?: return ActionResult(false, "Không tìm thấy ô nhập văn bản tại chỉ mục $index")

        val nodeInfo = target.nodeInfo ?: return ActionResult(false, "NodeInfo rỗng cho ô nhập liệu $index")

        // Focus field
        nodeInfo.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val setSuccess = nodeInfo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        if (setSuccess) {
            // Set selection caret at end
            val selArgs = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, text.length)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, text.length)
            }
            nodeInfo.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            return ActionResult(true, "Đã nhập văn bản vào ô [$index]")
        }

        return ActionResult(false, "Không thể thiết lập văn bản cho ô [$index]")
    }

    private fun executeScroll(
        direction: ScrollDirection,
        scanResult: ScanResult,
        service: AccessibilityService
    ): ActionResult {
        val scrollableNode = scanResult.nodes.firstOrNull { it.isScrollable }?.nodeInfo

        if (scrollableNode != null) {
            val action = when (direction) {
                ScrollDirection.DOWN, ScrollDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                ScrollDirection.UP, ScrollDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            val scrollSuccess = scrollableNode.performAction(action)
            if (scrollSuccess) {
                return ActionResult(true, "Đã cuộn $direction trên danh sách")
            }
        }

        // Gesture swipe fallback
        val gestureSuccess = dispatchGestureSwipe(service, direction)
        return if (gestureSuccess) {
            ActionResult(true, "Đã thực hiện vuốt $direction trên màn hình")
        } else {
            ActionResult(false, "Không thể cuộn màn hình")
        }
    }

    private fun executeSystemBack(service: AccessibilityService): ActionResult {
        val success = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        return ActionResult(success, if (success) "Đã thực hiện Quay lại" else "Không thể thực hiện Quay lại")
    }

    private fun executeSystemHome(service: AccessibilityService): ActionResult {
        val success = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        return ActionResult(success, if (success) "Đã về Màn hình chính" else "Không thể về Màn hình chính")
    }

    private suspend fun executeWait(durationMs: Long): ActionResult {
        delay(durationMs.coerceAtLeast(100L))
        return ActionResult(true, "Đã chờ ${durationMs}ms")
    }

    fun dispatchGestureTap(service: AccessibilityService, x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(x, y)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 50)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return service.dispatchGesture(gesture, null, null)
    }

    fun dispatchGestureSwipe(service: AccessibilityService, direction: ScrollDirection): Boolean {
        val displayMetrics = service.resources.displayMetrics
        val width = displayMetrics.widthPixels
        val height = displayMetrics.heightPixels

        val startX: Float
        val startY: Float
        val endX: Float
        val endY: Float

        when (direction) {
            ScrollDirection.DOWN -> {
                startX = width / 2f
                startY = height * 0.7f
                endX = width / 2f
                endY = height * 0.3f
            }
            ScrollDirection.UP -> {
                startX = width / 2f
                startY = height * 0.3f
                endX = width / 2f
                endY = height * 0.7f
            }
            ScrollDirection.RIGHT -> {
                startX = width * 0.8f
                startY = height / 2f
                endX = width * 0.2f
                endY = height / 2f
            }
            ScrollDirection.LEFT -> {
                startX = width * 0.2f
                startY = height / 2f
                endX = width * 0.8f
                endY = height / 2f
            }
        }

        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 300)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return service.dispatchGesture(gesture, null, null)
    }
}
