package com.jarvis.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.jarvis.mobile.presentation.HomeViewModel
import com.jarvis.mobile.ui.home.JarvisHomeScreen
import com.jarvis.mobile.ui.theme.JarvisTheme
import com.jarvis.mobile.work.CleanupWorker
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    private var onExportUriReady: ((Uri) -> Unit)? = null
    private var onImportUriReady: ((Uri) -> Unit)? = null

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        uri?.let { onExportUriReady?.invoke(it) }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { onImportUriReady?.invoke(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestMissingPermissions()
        scheduleCleanupWorker()
        setContent {
            JarvisTheme {
                val vm: HomeViewModel = viewModel()
                val uiState by vm.ui.collectAsState()
                var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
                var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
                var passwordInput by remember { mutableStateOf("") }

                onExportUriReady = { uri ->
                    passwordInput = ""
                    pendingExportUri = uri
                }
                onImportUriReady = { uri ->
                    passwordInput = ""
                    pendingImportUri = uri
                }

                LaunchedEffect(vm) {
                    vm.backupEvents.collect { event ->
                        when (event) {
                            is HomeViewModel.BackupEvent.RequestExport ->
                                exportBackupLauncher.launch(event.defaultFileName)
                            HomeViewModel.BackupEvent.RequestImport ->
                                importBackupLauncher.launch(arrayOf("*/*"))
                            is HomeViewModel.BackupEvent.Message ->
                                Toast.makeText(this@MainActivity, event.text, Toast.LENGTH_LONG).show()
                        }
                    }
                }

                JarvisHomeScreen(ui = uiState, actions = vm)

                val exportUri = pendingExportUri
                val importUri = pendingImportUri
                if (exportUri != null || importUri != null) {
                    val isExport = exportUri != null
                    AlertDialog(
                        onDismissRequest = {
                            pendingExportUri = null
                            pendingImportUri = null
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
                                    vm.exportBackupToUri(exportUri, pwd)
                                } else if (importUri != null) {
                                    vm.importBackupFromUri(importUri, pwd)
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
                            }) {
                                Text("Hủy")
                            }
                        }
                    )
                }
            }
        }
    }

    private fun scheduleCleanupWorker() {
        val request = PeriodicWorkRequestBuilder<CleanupWorker>(24, TimeUnit.HOURS).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "jarvis_cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun requestMissingPermissions() {
        val needed = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }
}
