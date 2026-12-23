package com.jarvis.mobile.automation

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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

    @Volatile
    var pausedForBank: Boolean = false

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
                    val pkg = it.toString()
                    if (pkg.isNotBlank()) {
                        lastPackageName = pkg
                        checkAndHandleBankPackage(pkg)
                    }
                }
            }
        }
    }

    private fun checkAndHandleBankPackage(packageName: String) {
        if (AutomationSecurity.isPackageDenied(packageName)) {
            if (!pausedForBank) {
                pausedForBank = true
                Log.w(TAG, "Bank/Gov app detected ($packageName). Pausing accessibility service.")
                if (hasWriteSecureSettings(this)) {
                    disableAccessibilityService(this)
                } else {
                    Log.w(TAG, "WRITE_SECURE_SETTINGS permission not granted. Prompting user to temporarily disable accessibility for bank app.")
                }
            }
        } else {
            if (pausedForBank) {
                pausedForBank = false
                Log.i(TAG, "Left bank/gov app ($packageName). Re-enabling accessibility service.")
                if (hasWriteSecureSettings(this)) {
                    enableAccessibilityService(this)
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

        fun hasWriteSecureSettings(context: Context): Boolean {
            return context.checkCallingOrSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
        }

        fun disableAccessibilityService(context: Context) {
            if (!hasWriteSecureSettings(context)) return
            try {
                val expectedServiceName = "${context.packageName}/${JarvisAccessibilityService::class.java.canonicalName}"
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: ""
                val servicesList = enabledServices.split(":").filter { it.isNotBlank() && !it.equals(expectedServiceName, ignoreCase = true) }
                val newEnabledServices = servicesList.joinToString(":")
                Settings.Secure.putString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    newEnabledServices
                )
                Log.i(TAG, "Disabled accessibility service via WRITE_SECURE_SETTINGS")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to disable accessibility service: ${e.message}")
            }
        }

        fun enableAccessibilityService(context: Context) {
            if (!hasWriteSecureSettings(context)) return
            try {
                val expectedServiceName = "${context.packageName}/${JarvisAccessibilityService::class.java.canonicalName}"
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: ""
                val servicesList = enabledServices.split(":").filter { it.isNotBlank() }.toMutableList()
                if (!servicesList.any { it.equals(expectedServiceName, ignoreCase = true) }) {
                    servicesList.add(expectedServiceName)
                    val newEnabledServices = servicesList.joinToString(":")
                    Settings.Secure.putString(
                        context.contentResolver,
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        newEnabledServices
                    )
                    Settings.Secure.putInt(
                        context.contentResolver,
                        Settings.Secure.ACCESSIBILITY_ENABLED,
                        1
                    )
                    Log.i(TAG, "Enabled accessibility service via WRITE_SECURE_SETTINGS")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to enable accessibility service: ${e.message}")
            }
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
