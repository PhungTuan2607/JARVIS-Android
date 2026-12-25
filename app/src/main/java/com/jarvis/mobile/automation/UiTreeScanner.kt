package com.jarvis.mobile.automation

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

data class NodeSnapshot(
    val index: Int,
    val text: String,
    val contentDescription: String,
    val bounds: Rect,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val resourceId: String? = null,
    val className: String = "",
    val nodeInfo: AccessibilityNodeInfo? = null
)

data class ScanResult(
    val snapshotText: String,
    val nodes: List<NodeSnapshot>,
    val windowPackage: String
)

object UiTreeScanner {
    private const val TAG = "UiTreeScanner"
    private const val MAX_NODES = 80

    fun scan(service: AccessibilityService): ScanResult {
        val root = try {
            service.rootInActiveWindow
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get rootInActiveWindow", e)
            null
        }

        if (root == null) {
            return ScanResult(
                snapshotText = "<empty_ui_tree message=\"Màn hình rỗng hoặc không lấy được rootInActiveWindow\" />",
                nodes = emptyList(),
                windowPackage = ""
            )
        }

        // rootInActiveWindow.packageName is authoritative. lastPackageName is only a fallback
        // when the root does not expose a package, never an override for another app's window.
        val rootPackage = root.packageName?.toString().orEmpty().trim()
        val windowPackage = rootPackage.ifBlank {
            if (service is JarvisAccessibilityService) service.lastPackageName.trim() else ""
        }
        return scanNode(root, windowPackage)
    }

    fun scanNode(root: AccessibilityNodeInfo, windowPackage: String = ""): ScanResult {
        val rawList = mutableListOf<RawNodeHolder>()
        collectNodes(root, rawList)

        val pkg = root.packageName?.toString().orEmpty().trim().ifBlank { windowPackage.trim() }

        val filteredHolders = rawList.filter { isImportantNode(it) }.take(MAX_NODES)

        val nodes = mutableListOf<NodeSnapshot>()
        val sb = StringBuilder()

        for ((index, holder) in filteredHolders.withIndex()) {
            val snapshot = NodeSnapshot(
                index = index,
                text = holder.text,
                contentDescription = holder.contentDescription,
                bounds = holder.bounds,
                isClickable = holder.isClickable,
                isEditable = holder.isEditable,
                isScrollable = holder.isScrollable,
                resourceId = holder.resourceId,
                className = holder.className,
                nodeInfo = holder.nodeInfo
            )
            nodes.add(snapshot)

            val typeName = holder.className.substringAfterLast('.')
            val labelStr = buildString {
                if (holder.text.isNotBlank()) append(" text=\"${holder.text}\"")
                if (holder.contentDescription.isNotBlank()) append(" desc=\"${holder.contentDescription}\"")
            }
            val flags = buildString {
                if (holder.isClickable) append(" clickable")
                if (holder.isEditable) append(" editable")
                if (holder.isScrollable) append(" scrollable")
            }

            sb.append("[").append(index).append("] ")
                .append(if (typeName.isNotBlank()) typeName else "View")
                .append(labelStr)
                .append(" bounds=[").append(holder.bounds.left).append(",").append(holder.bounds.top)
                .append(",").append(holder.bounds.right).append(",").append(holder.bounds.bottom).append("]")
                .append(flags)
                .append("\n")
        }

        val snapshotText = if (sb.isEmpty()) {
            "<empty_ui_tree message=\"Không tìm thấy phần tử UI tương tác được trên màn hình\" />"
        } else {
            sb.toString().trimEnd()
        }

        return ScanResult(
            snapshotText = snapshotText,
            nodes = nodes,
            windowPackage = pkg
        )
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, list: MutableList<RawNodeHolder>) {
        if (node == null) return
        if (!node.isVisibleToUser) return

        val bounds = Rect()
        node.getBoundsInScreen(bounds)

        val holder = RawNodeHolder(
            text = node.text?.toString()?.trim().orEmpty(),
            contentDescription = node.contentDescription?.toString()?.trim().orEmpty(),
            bounds = bounds,
            isClickable = node.isClickable,
            isEditable = node.isEditable,
            isScrollable = node.isScrollable,
            resourceId = node.viewIdResourceName,
            className = node.className?.toString().orEmpty(),
            nodeInfo = node
        )
        list.add(holder)

        for (i in 0 until node.childCount) {
            val child = try {
                node.getChild(i)
            } catch (e: Exception) {
                null
            }
            if (child != null) {
                collectNodes(child, list)
            }
        }
    }

    private fun isImportantNode(holder: RawNodeHolder): Boolean {
        if (holder.bounds.isEmpty || holder.bounds.width() <= 0 || holder.bounds.height() <= 0) {
            return false
        }
        val hasLabel = holder.text.isNotBlank() || holder.contentDescription.isNotBlank()
        val isInteractive = holder.isClickable || holder.isEditable || holder.isScrollable
        return hasLabel || isInteractive
    }

    private data class RawNodeHolder(
        val text: String,
        val contentDescription: String,
        val bounds: Rect,
        val isClickable: Boolean,
        val isEditable: Boolean,
        val isScrollable: Boolean,
        val resourceId: String?,
        val className: String,
        val nodeInfo: AccessibilityNodeInfo
    )
}
