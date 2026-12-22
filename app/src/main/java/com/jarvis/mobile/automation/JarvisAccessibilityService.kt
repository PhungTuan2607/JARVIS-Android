package com.jarvis.mobile.automation

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicLong

/**
 * Android AccessibilityService implementation for J.A.R.V.I.S.
 * Responsible for UI inspection and user gesture execution.
 */
class JarvisAccessibilityService : AccessibilityService() {

    @Volatile
    var lastPackageName: String = ""
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        Log.i(TAG, "JarvisAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                screenRevision.incrementAndGet()
                event.packageName?.let {
                    if (it.isNotBlank()) {
                        lastPackageName = it.toString()
                    }
                }
            }
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "JarvisAccessibilityService interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(TAG, "JarvisAccessibilityService unbinding")
        activeInstance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Log.i(TAG, "JarvisAccessibilityService destroyed")
        activeInstance = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "JarvisAccessService"

        @Volatile
        var activeInstance: JarvisAccessibilityService? = null

        val screenRevision = AtomicLong(0L)

        fun isServiceEnabled(context: Context): Boolean {
            if (activeInstance != null) return true
            val expectedServiceName = "${context.packageName}/${JarvisAccessibilityService::class.java.canonicalName}"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val colonSplitter = TextUtils.SimpleStringSplitter(':')
            colonSplitter.setString(enabledServices)
            while (colonSplitter.hasNext()) {
                val componentName = colonSplitter.next()
                if (componentName.equals(expectedServiceName, ignoreCase = true)) {
                    return true
                }
            }
            return false
        }
    }
}

suspend fun JarvisAccessibilityService.awaitRevisionChange(fromRev: Long, timeoutMs: Long = 3000L): Boolean {
    val startTime = System.currentTimeMillis()
    while (System.currentTimeMillis() - startTime < timeoutMs) {
        if (JarvisAccessibilityService.screenRevision.get() > fromRev) {
            return true
        }
        delay(100L)
    }
    return JarvisAccessibilityService.screenRevision.get() > fromRev
}
