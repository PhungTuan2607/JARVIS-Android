package com.jarvis.mobile

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.lifecycleScope
import androidx.fragment.app.FragmentActivity
import com.jarvis.mobile.presentation.HomeViewModel
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.reminder.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jarvis.mobile.ui.home.JarvisHomeScreen
import com.jarvis.mobile.ui.theme.JarvisTheme
import com.jarvis.mobile.voice.service.JarvisService
import com.jarvis.mobile.voice.service.JarvisState

class MainActivity : FragmentActivity() {

    companion object {
        @Volatile
        var isForegroundVisible: Boolean = false
    }

    private var showMicPermissionRationale by mutableStateOf(false)
    private var showFsiPermissionRationale by mutableStateOf(false)
    private var returningFromAppSettings = false

    private fun checkFsiPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            val canUseFsi = notificationManager?.canUseFullScreenIntent() == true
            val preferences = getSharedPreferences("jarvis_permissions", MODE_PRIVATE)
            val askedFsi = preferences.getBoolean("asked_fsi_guide", false) || preferences.getBoolean("fsi_requested", false)
            if (!canUseFsi && !askedFsi) {
                showFsiPermissionRationale = true
            }
        }
    }

    private fun startJarvisServiceIfPermitted() {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Log.i("MainActivity", "RECORD_AUDIO not granted yet. Skip starting JarvisService.")
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val settingsRepo = SettingsRepositoryImpl(applicationContext)
            val wakeEnabled = settingsRepo.isWakeEnabled()
            val userMuted = settingsRepo.isUserMuted()
            if (!wakeEnabled || userMuted) {
                Log.i("MainActivity", "Skip starting JarvisService (wakeEnabled=$wakeEnabled, userMuted=$userMuted)")
                return@launch
            }
            withContext(Dispatchers.Main) {
                val intent = Intent(this@MainActivity, JarvisService::class.java).apply { action = JarvisService.ACTION_START }
                ContextCompat.startForegroundService(this@MainActivity, intent)
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true
        showMicPermissionRationale = !micGranted
        if (micGranted) {
            startJarvisServiceIfPermitted()
        } else {
            Toast.makeText(
                this,
                "Cần quyền Micro để bật Wake Word. Bạn có thể dùng chế độ nhập chữ.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private var onExportUriReady: ((Uri) -> Unit)? = null
    private var onImportUriReady: ((Uri) -> Unit)? = null
    private var onExportCancelled: (() -> Unit)? = null
    private var onImportCancelled: (() -> Unit)? = null

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) onExportUriReady?.invoke(uri) else onExportCancelled?.invoke()
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportUriReady?.invoke(uri) else onImportCancelled?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        requestMissingPermissions()
        startJarvisServiceIfPermitted()
        checkFsiPermission()
        setContent {
            JarvisTheme {
                val vm: HomeViewModel = viewModel()
                val uiState by vm.ui.collectAsState()
                val isOwner by vm.isOwner.collectAsState()
                val enrollmentState by vm.enrollmentState.collectAsState()
                val wizardState by vm.wizardState.collectAsState()
                val isOwnerVoiceEnrolled by vm.isOwnerVoiceEnrolled.collectAsState()
                var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
                var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
                var passwordInput by remember { mutableStateOf("") }
                var pendingBackupCompletion by remember { mutableStateOf<(() -> Unit)?>(null) }
                var backupResultMessage by remember { mutableStateOf<String?>(null) }

                fun finishBackupRequest() {
                    pendingBackupCompletion?.invoke()
                    pendingBackupCompletion = null
                    onExportCancelled = null
                    onImportCancelled = null
                }

                LaunchedEffect(uiState.state) {
                    val state = uiState.state
                    if (state is JarvisState.Error && state.message.startsWith("Không thể mở DB.")) {
                        Toast.makeText(this@MainActivity, state.message, Toast.LENGTH_LONG).show()
                    }
                }

                onExportUriReady = { uri ->
                    onExportCancelled = null
                    passwordInput = ""
                    pendingExportUri = uri
                }
                onImportUriReady = { uri ->
                    onImportCancelled = null
                    passwordInput = ""
                    pendingImportUri = uri
                }

                LaunchedEffect(vm) {
                    vm.backupEvents.collect { event ->
                        when (event) {
                            is HomeViewModel.BackupEvent.RequestExport -> {
                                pendingBackupCompletion = event.onComplete
                                onExportCancelled = ::finishBackupRequest
                                exportBackupLauncher.launch(event.defaultFileName)
                            }
                            is HomeViewModel.BackupEvent.RequestImport -> {
                                pendingBackupCompletion = event.onComplete
                                onImportCancelled = ::finishBackupRequest
                                importBackupLauncher.launch(arrayOf("*/*"))
                            }
                            is HomeViewModel.BackupEvent.Message -> backupResultMessage = event.text
                        }
                    }
                }

                JarvisHomeScreen(
                    ui = uiState,
                    actions = vm,
                    isOwnerSessionActive = isOwner,
                    enrollmentState = enrollmentState,
                    wizardState = wizardState,
                    isOwnerVoiceEnrolled = isOwnerVoiceEnrolled
                )

                if (showMicPermissionRationale) {
                    AlertDialog(
                        onDismissRequest = { showMicPermissionRationale = false },
                        title = { Text("Quyền Micro") },
                        text = { Text("JARVIS cần quyền Micro để nghe lệnh. Vui lòng cấp quyền trong Cài đặt.") },
                        confirmButton = {
                            TextButton(onClick = {
                                showMicPermissionRationale = false
                                returningFromAppSettings = true
                                startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.fromParts("package", packageName, null)
                                    }
                                )
                            }) { Text("Mở Cài đặt") }
                        },
                        dismissButton = {
                            TextButton(onClick = { showMicPermissionRationale = false }) { Text("Để sau") }
                        }
                    )
                }

                if (showFsiPermissionRationale) {
                    AlertDialog(
                        onDismissRequest = {
                            showFsiPermissionRationale = false
                            getSharedPreferences("jarvis_permissions", MODE_PRIVATE)
                                .edit()
                                .putBoolean("asked_fsi_guide", true)
                                .putBoolean("fsi_requested", true)
                                .apply()
                        },
                        title = { Text("Quyền Mở màn hình gọi") },
                        text = { Text("Để JARVIS tự mở màn hình gọi khi bạn xác nhận bằng giọng, vui lòng cấp quyền Full-screen Intent trong Cài đặt.") },
                        confirmButton = {
                            TextButton(onClick = {
                                showFsiPermissionRationale = false
                                getSharedPreferences("jarvis_permissions", MODE_PRIVATE)
                                    .edit()
                                    .putBoolean("asked_fsi_guide", true)
                                    .putBoolean("fsi_requested", true)
                                    .apply()
                                try {
                                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                            data = Uri.fromParts("package", packageName, null)
                                        }
                                    } else {
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", packageName, null)
                                        }
                                    }
                                    startActivity(intent)
                                } catch (e: Exception) {
                                    Log.w("MainActivity", "Failed to launch ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT: ${e.message}")
                                }
                            }) { Text("Mở Cài đặt") }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                showFsiPermissionRationale = false
                                getSharedPreferences("jarvis_permissions", MODE_PRIVATE)
                                    .edit()
                                    .putBoolean("asked_fsi_guide", true)
                                    .putBoolean("fsi_requested", true)
                                    .apply()
                            }) { Text("Để sau") }
                        }
                    )
                }

                if (uiState.isBackupProcessing) {
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text("Sao lưu dữ liệu") },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                CircularProgressIndicator()
                                Text("Đang mã hóa và sao lưu...")
                            }
                        },
                        confirmButton = {}
                    )
                }

                if (!uiState.isBackupProcessing) backupResultMessage?.let { message ->
                    AlertDialog(
                        onDismissRequest = { backupResultMessage = null },
                        title = { Text("Kết quả") },
                        text = { Text(message) },
                        confirmButton = {
                            TextButton(onClick = { backupResultMessage = null }) { Text("Đóng") }
                        }
                    )
                }

                val exportUri = pendingExportUri
                val importUri = pendingImportUri
                if (exportUri != null || importUri != null) {
                    val isExport = exportUri != null
                    AlertDialog(
                        onDismissRequest = {
                            pendingExportUri = null
                            pendingImportUri = null
                            finishBackupRequest()
                        },
                        title = { Text(if (isExport) "Mật khẩu sao lưu" else "Mật khẩu khôi phục") },
                        text = {
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it },
                                label = { Text("Nhập mật khẩu") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val pwd = passwordInput
                                if (exportUri != null) {
                                    vm.exportBackupToUri(exportUri, pwd, onComplete = ::finishBackupRequest)
                                } else if (importUri != null) {
                                    vm.importBackupFromUri(importUri, pwd, onComplete = ::finishBackupRequest)
                                }
                                pendingExportUri = null
                                pendingImportUri = null
                            }) {
                                Text(if (isExport) "Xuất" else "Khôi phục")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                pendingExportUri = null
                                pendingImportUri = null
                                finishBackupRequest()
                            }) {
                                Text("Hủy")
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isForegroundVisible = true
        if (returningFromAppSettings) {
            returningFromAppSettings = false
            val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            showMicPermissionRationale = !micGranted
            if (micGranted) {
                startJarvisServiceIfPermitted()
            } else {
                Toast.makeText(
                    this,
                    "Cần quyền Micro để bật Wake Word. Bạn có thể dùng chế độ nhập chữ.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
        reschedulePendingReminders()
    }

    override fun onPause() {
        isForegroundVisible = false
        super.onPause()
    }

    private fun reschedulePendingReminders() {
        val scheduler = ReminderScheduler(applicationContext)
        if (!scheduler.canScheduleExactAlarms()) return

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val reminders = JarvisDatabase.getInstance(applicationContext).reminderDao().getPending()
                val now = System.currentTimeMillis()
                var failedCount = 0
                reminders.filter { it.targetEpochMillis > now }.forEach { reminder ->
                    if (!scheduler.scheduleReminder(
                            id = reminder.id,
                            title = reminder.title,
                            targetEpochMillis = reminder.targetEpochMillis,
                            isAlarm = reminder.isAlarm
                        )
                    ) {
                        failedCount++
                    }
                }
                if (failedCount > 0) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MainActivity, "Một số lời nhắc chưa thể đặt báo thức.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MainActivity, "Không thể khôi phục các lời nhắc đã lưu.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun requestMissingPermissions() {
        val preferences = getSharedPreferences("jarvis_permissions", MODE_PRIVATE)
        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val micPreviouslyRequested = preferences.getBoolean("record_audio_requested", false)

        if (!micGranted && micPreviouslyRequested) {
            showMicPermissionRationale = true
            return
        }

        val needed = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED &&
                !(it == Manifest.permission.RECORD_AUDIO && micPreviouslyRequested)
        }

        if (needed.isNotEmpty()) {
            if (Manifest.permission.RECORD_AUDIO in needed) {
                preferences.edit().putBoolean("record_audio_requested", true).apply()
            }
            permissionLauncher.launch(needed.toTypedArray())
        }
    }
}
