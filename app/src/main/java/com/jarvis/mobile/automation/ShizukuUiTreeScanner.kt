package com.jarvis.mobile.automation

import android.graphics.Rect
import android.util.Log
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

object ShizukuUiTreeScanner {
    private const val TAG = "ShizukuUiTreeScanner"
    private const val MAX_NODES = 80
    private const val DUMP_CMD = "uiautomator dump /data/local/tmp/jarvis_ui.xml && cat /data/local/tmp/jarvis_ui.xml"
    private val TOP_RESUMED_REGEX = Regex("""topResumedActivity=.*?\s([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+""")
    private val CURRENT_FOCUS_REGEX = Regex("""mCurrentFocus=.*?\s([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+""")
    private val FOCUSED_APP_REGEX = Regex("""mFocusedApp=.*?\s([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+""")

    internal fun parseForegroundPackage(dumpsysOutput: String): String {
        val candidates = listOf(TOP_RESUMED_REGEX, CURRENT_FOCUS_REGEX, FOCUSED_APP_REGEX)
        for (regex in candidates) {
            val match = regex.find(dumpsysOutput) ?: continue
            val pkg = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (pkg.isNotBlank()) return pkg
        }
        return ""
    }

    private suspend fun resolveForegroundPackage(): String {
        val activityDump = ShizukuManager.execShellArgs("dumpsys", "activity", "activities")
        if (activityDump.isSuccess) {
            val fromActivity = parseForegroundPackage(activityDump.output)
            if (fromActivity.isNotBlank()) return fromActivity
        }
        val windowDump = ShizukuManager.execShellArgs("dumpsys", "window", "windows")
        if (windowDump.isSuccess) {
            return parseForegroundPackage(windowDump.output)
        }
        return ""
    }

    suspend fun scan(): ScanResult {
        // Resolve the real foreground package separately from the UI XML. The first node in a
        // uiautomator dump can belong to SystemUI/IME/a system overlay and must never be trusted
        // as the app under automation.
        val foregroundPackage = resolveForegroundPackage()
        val shellRes = ShizukuManager.execShell(DUMP_CMD)
        if (!shellRes.isSuccess && shellRes.output.isBlank()) {
            Log.e(TAG, "Failed to dump UI via Shizuku: ${shellRes.error}")
            return ScanResult(
                snapshotText = "<empty_ui_tree message=\"Không thể lấy giao diện màn hình qua Shizuku: ${shellRes.error}\" />",
                nodes = emptyList(),
                windowPackage = ""
            )
        }

        val rawOutput = shellRes.output
        val xmlStartIndex = rawOutput.indexOf("<?xml").let { if (it >= 0) it else rawOutput.indexOf("<hierarchy") }

        if (xmlStartIndex < 0) {
            Log.e(TAG, "No XML found in uiautomator dump output: $rawOutput")
            return ScanResult(
                snapshotText = "<empty_ui_tree message=\"Màn hình rỗng hoặc uiautomator dump lỗi\" />",
                nodes = emptyList(),
                windowPackage = ""
            )
        }

        val xmlText = rawOutput.substring(xmlStartIndex)
        return parseXml(xmlText, activePackage = foregroundPackage)
    }

    fun parseXml(xmlText: String, activePackage: String? = null): ScanResult {
        val rawNodes = mutableListOf<RawShizukuNode>()
        var detectedWindowPackage = ""

        try {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = false
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(InputSource(StringReader(xmlText)))
            val nodeList = doc.getElementsByTagName("node")

            for (i in 0 until nodeList.length) {
                val element = nodeList.item(i) as? Element ?: continue
                val pkg = element.getAttribute("package").trim()
                if (pkg.isNotBlank() && detectedWindowPackage.isBlank()) {
                    detectedWindowPackage = pkg
                }

                val text = element.getAttribute("text").trim()
                val desc = element.getAttribute("content-desc").trim()
                val boundsStr = element.getAttribute("bounds").trim()
                val isClickable = element.getAttribute("clickable").equals("true", ignoreCase = true)
                val isScrollable = element.getAttribute("scrollable").equals("true", ignoreCase = true)
                val resourceId = element.getAttribute("resource-id").ifBlank { null }
                val className = element.getAttribute("class").trim()

                val isEditable = className.contains("EditText", ignoreCase = true) || className.contains("Edit", ignoreCase = true)
                val bounds = parseBounds(boundsStr)

                rawNodes.add(
                    RawShizukuNode(
                        text = text,
                        contentDescription = desc,
                        bounds = bounds,
                        boundsStr = boundsStr,
                        isClickable = isClickable,
                        isEditable = isEditable,
                        isScrollable = isScrollable,
                        resourceId = resourceId,
                        className = className
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing UI XML: ${e.message}", e)
        }

        val filteredNodes = rawNodes.filter { isImportantNode(it) }.take(MAX_NODES)

        val nodes = mutableListOf<NodeSnapshot>()
        val sb = StringBuilder()

        for ((index, holder) in filteredNodes.withIndex()) {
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
                nodeInfo = null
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
            windowPackage = activePackage?.trim().orEmpty().ifBlank {
                if (activePackage != null) "" else detectedWindowPackage
            }
        )
    }

    private fun parseBounds(boundsStr: String): Rect {
        val regex = Regex("""\[(\d+),(\d+)\]\[(\d+),(\d+)\]""")
        val match = regex.find(boundsStr) ?: return Rect()
        val (x1, y1, x2, y2) = match.destructured
        return Rect(x1.toInt(), y1.toInt(), x2.toInt(), y2.toInt())
    }

    private fun isImportantNode(node: RawShizukuNode): Boolean {
        val hasValidBounds = node.boundsStr.isNotBlank() && node.boundsStr != "[0,0][0,0]"
        if (!hasValidBounds) {
            return false
        }
        val hasLabel = node.text.isNotBlank() || node.contentDescription.isNotBlank()
        val isInteractive = node.isClickable || node.isEditable || node.isScrollable
        return hasLabel || isInteractive
    }

    private data class RawShizukuNode(
        val text: String,
        val contentDescription: String,
        val bounds: Rect,
        val boundsStr: String,
        val isClickable: Boolean,
        val isEditable: Boolean,
        val isScrollable: Boolean,
        val resourceId: String?,
        val className: String
    )
}
