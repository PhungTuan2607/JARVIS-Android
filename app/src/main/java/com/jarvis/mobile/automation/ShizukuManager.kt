package com.jarvis.mobile.automation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

data class ShellResult(
    val exitCode: Int,
    val output: String,
    val error: String
) {
    val isSuccess: Boolean get() = exitCode == 0
}

enum class ShizukuStatus {
    NOT_INSTALLED,
    NOT_RUNNING,
    PERMISSION_DENIED,
    CONNECTED
}

object ShizukuManager {
    private const val TAG = "ShizukuManager"
    const val REQUEST_CODE_PERMISSION = 1001

    private val SHIZUKU_PACKAGES = listOf(
        "moe.shizuku.privileged.api",
        "rikka.shizuku",
        "dev.rikka.shizuku"
    )

    private var initialized = false
    private var appContext: Context? = null
    private val _statusFlow = MutableStateFlow(ShizukuStatus.NOT_RUNNING)
    val statusFlow: StateFlow<ShizukuStatus> = _statusFlow.asStateFlow()

    private val _lastErrorFlow = MutableStateFlow<String?>(null)
    val lastErrorFlow: StateFlow<String?> = _lastErrorFlow.asStateFlow()

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        Log.i(TAG, "Shizuku binder received")
        updateStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        Log.i(TAG, "Shizuku binder dead")
        updateStatus()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        Log.i(TAG, "Shizuku permission result requestCode=$requestCode grantResult=$grantResult")
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            Log.i(TAG, "Shizuku permission granted successfully!")
            _lastErrorFlow.value = null
        } else {
            Log.w(TAG, "Shizuku permission denied by user")
            _lastErrorFlow.value = "Người dùng chưa chấp thuận cấp quyền Shizuku."
        }
        updateStatus()
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        if (initialized) return
        initialized = true
        try {
            Shizuku.addBinderReceivedListener(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            Log.i(TAG, "ShizukuManager initialized & listeners registered")
        } catch (e: Exception) {
            Log.e(TAG, "Error registering Shizuku listeners: ${e.message}")
        }
        updateStatus()
    }

    fun isRunning(): Boolean {
        return try {
            val ping = Shizuku.pingBinder()
            Log.d(TAG, "isRunning (pingBinder): $ping")
            ping
        } catch (e: Exception) {
            Log.d(TAG, "isRunning (pingBinder) failed: ${e.message}")
            false
        }
    }

    fun hasPermission(): Boolean {
        if (!isRunning()) return false
        return try {
            val granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            Log.d(TAG, "hasPermission: $granted")
            granted
        } catch (e: Exception) {
            Log.d(TAG, "hasPermission failed: ${e.message}")
            false
        }
    }

    suspend fun testShellPermission(): ShellResult {
        if (!isRunning()) return ShellResult(-1, "", "Dịch vụ Shizuku chưa chạy")
        if (!hasPermission()) return ShellResult(-1, "", "Quyền Shizuku chưa được cấp")
        val res = execShell("id")
        Log.i(TAG, "testShellPermission output='${res.output}' err='${res.error}' exitCode=${res.exitCode}")
        return res
    }

    fun isInstalled(context: Context? = null): Boolean {
        if (isRunning()) return true
        val ctx = context ?: appContext ?: return false
        val pm = try { ctx.packageManager } catch (_: Exception) { null } ?: return false
        for (pkg in SHIZUKU_PACKAGES) {
            try {
                val info = pm.getPackageInfo(pkg, 0)
                Log.d(TAG, "isInstalled found package: $pkg (vName=${info.versionName})")
                return true
            } catch (e: Exception) {
                Log.d(TAG, "isInstalled package $pkg check failed: ${e.message}")
            }
        }
        return false
    }

    fun getStatus(context: Context? = null): ShizukuStatus {
        val ctx = context ?: appContext
        val running = isRunning()
        val perm = if (running) hasPermission() else false
        val installed = if (ctx != null) isInstalled(ctx) else false

        val status = when {
            running && perm -> ShizukuStatus.CONNECTED
            running && !perm -> ShizukuStatus.PERMISSION_DENIED
            installed -> ShizukuStatus.NOT_RUNNING
            else -> ShizukuStatus.NOT_INSTALLED
        }

        Log.i(TAG, "getStatus: running=$running perm=$perm installed=$installed -> status=$status")
        return status
    }

    fun updateStatus(context: Context? = null) {
        val ctx = context ?: appContext
        val newStatus = getStatus(ctx)
        Log.i(TAG, "updateStatus -> $newStatus")
        _statusFlow.value = newStatus
    }

    fun requestPermission(requestCode: Int = REQUEST_CODE_PERMISSION) {
        if (!isRunning()) {
            Log.w(TAG, "requestPermission called while Shizuku is not running")
            _lastErrorFlow.value = "Dịch vụ Shizuku chưa chạy. Vui lòng mở Shizuku và bật qua Wireless Debugging."
            appContext?.let { openShizukuApp(it) }
            return
        }
        try {
            Log.i(TAG, "Requesting Shizuku permission with requestCode=$requestCode")
            Shizuku.requestPermission(requestCode)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to request Shizuku permission: ${e.message}")
            _lastErrorFlow.value = "Lỗi khi xin quyền Shizuku: ${e.message}"
        }
    }

    fun openShizukuApp(context: Context) {
        val pm = try { context.packageManager } catch (_: Exception) { null }
        if (pm != null) {
            for (pkg in SHIZUKU_PACKAGES) {
                val intent = pm.getLaunchIntentForPackage(pkg)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    Log.i(TAG, "Opening installed Shizuku app: $pkg")
                    context.startActivity(intent)
                    return
                }
            }
        }
        Log.i(TAG, "Shizuku app not found locally. Opening Play Store / browser.")
        try {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=moe.shizuku.privileged.api")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(marketIntent)
        } catch (_: Exception) {
            try {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/introduction/")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
            } catch (_: Exception) {}
        }
    }

    fun newShizukuProcess(cmd: Array<String>, env: Array<String>? = null, dir: String? = null): Process {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        return method.invoke(null, cmd, env, dir) as Process
    }

    suspend fun execShell(command: String): ShellResult = withContext(Dispatchers.IO) {
        if (!hasPermission()) {
            return@withContext ShellResult(-1, "", "Quyền Shizuku chưa được cấp")
        }
        return@withContext try {
            val process = newShizukuProcess(arrayOf("sh", "-c", command))
            val stdoutBuilder = StringBuilder()
            val stderrBuilder = StringBuilder()

            val stdoutThread = Thread {
                try {
                    process.inputStream.bufferedReader().use { reader ->
                        val text = reader.readText()
                        stdoutBuilder.append(text)
                    }
                } catch (_: Exception) {}
            }
            val stderrThread = Thread {
                try {
                    process.errorStream.bufferedReader().use { reader ->
                        val text = reader.readText()
                        stderrBuilder.append(text)
                    }
                } catch (_: Exception) {}
            }

            stdoutThread.start()
            stderrThread.start()

            val exitCode = process.waitFor()

            stdoutThread.join(1000)
            stderrThread.join(1000)

            ShellResult(exitCode, stdoutBuilder.toString().trimEnd(), stderrBuilder.toString().trimEnd())
        } catch (e: Exception) {
            Log.e(TAG, "execShell failed for command: $command", e)
            ShellResult(-1, "", e.message.orEmpty())
        }
    }
}
