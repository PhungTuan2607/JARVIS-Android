package com.jarvis.mobile.ui.home

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.mobile.automation.ShizukuManager

internal enum class BackgroundPermissionType {
    MICROPHONE,
    OVERLAY,
    NOTIFICATION_ACCESS,
    BATTERY_UNRESTRICTED,
    BACKGROUND_LOCATION,
    SHIZUKU,
}

internal data class BackgroundPermissionStatus(
    val type: BackgroundPermissionType,
    val label: String,
    val granted: Boolean,
)

/**
 * Tách logic kiểm tra quyền chạy nền và mở Cài đặt ra khỏi Composable WakePanel.
 */
internal object PermissionStatusHelper {
    fun readAll(context: Context): List<BackgroundPermissionStatus> {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasOverlay = Settings.canDrawOverlays(context)
        val hasBgLoc = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        val hasNotifAccess = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        )?.contains(context.packageName) == true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isBatteryFree = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        val hasShizuku = ShizukuManager.hasPermission()

        return listOf(
            BackgroundPermissionStatus(
                type = BackgroundPermissionType.MICROPHONE,
                label = "Micro (RECORD_AUDIO)",
                granted = hasMic,
            ),
            BackgroundPermissionStatus(
                type = BackgroundPermissionType.OVERLAY,
                label = "Hiển thị đè (Overlay / Face popup)",
                granted = hasOverlay,
            ),
            BackgroundPermissionStatus(
                type = BackgroundPermissionType.NOTIFICATION_ACCESS,
                label = "Truy cập thông báo",
                granted = hasNotifAccess,
            ),
            BackgroundPermissionStatus(
                type = BackgroundPermissionType.BATTERY_UNRESTRICTED,
                label = "Pin không hạn chế (qua đêm)",
                granted = isBatteryFree,
            ),
            BackgroundPermissionStatus(
                type = BackgroundPermissionType.BACKGROUND_LOCATION,
                label = "Vị trí chạy nền (Luôn cho phép)",
                granted = hasBgLoc,
            ),
            BackgroundPermissionStatus(
                type = BackgroundPermissionType.SHIZUKU,
                label = "Shizuku (không cần Trợ năng)",
                granted = hasShizuku,
            ),
        )
    }

    fun openSettings(context: Context, type: BackgroundPermissionType) {
        val packageUri = Uri.parse("package:${context.packageName}")
        val intent = when (type) {
            BackgroundPermissionType.MICROPHONE,
            BackgroundPermissionType.BACKGROUND_LOCATION -> Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                packageUri
            )
            BackgroundPermissionType.OVERLAY -> Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                packageUri
            )
            BackgroundPermissionType.NOTIFICATION_ACCESS -> Intent(
                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            )
            BackgroundPermissionType.BATTERY_UNRESTRICTED -> Intent(
                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
            )
            BackgroundPermissionType.SHIZUKU -> {
                ShizukuManager.openShizukuApp(context)
                return
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
