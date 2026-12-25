package com.jarvis.mobile.automation

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
    NEED_SYNC,
    CONNECTED
}

object ShizukuManager {
    private const val TAG = "ShizukuDebug"
    const val REQUEST_CODE_PERMISSION = 1001
    private const val PREFS_NAME = "shizuku_prefs"
    private const val KEY_REQUESTED_VIA_DIALOG = "shizuku_requested_via_dialog"

    private val SHIZUKU_PACKAGES = listOf(
        "moe.shizuku.privileged.api",
        "rikka.shizuku",
        "dev.rikka.shizuku"
    )

    private var initialized = false
    private var appContext: Context? = null
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _statusFlow = MutableStateFlow(ShizukuStatus.NOT_RUNNING)
    val statusFlow: StateFlow<ShizukuStatus> = _statusFlow.asStateFlow()

    private val _lastErrorFlow = MutableStateFlow<String?>(null)
    val lastErrorFlow: StateFlow<String?> = _lastErrorFlow.asStateFlow()

    private val _requestedViaDialogFlow = MutableStateFlow(false)
    val requestedViaDialogFlow: StateFlow<Boolean> = _requestedViaDialogFlow.asStateFlow()

    private fun getPrefs(context: Context? = null): SharedPreferences? {
        val ctx = context ?: appContext ?: return null
        return try {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=prefs] Failed to getSharedPreferences: ${t.message}", t)
            null
        }
    }

    fun isRequestedViaDialog(context: Context? = null): Boolean {
        val prefs = getPrefs(context) ?: return _requestedViaDialogFlow.value
        val value = prefs.getBoolean(KEY_REQUESTED_VIA_DIALOG, false)
        _requestedViaDialogFlow.value = value
        return value
    }

    fun setRequestedViaDialog(value: Boolean, context: Context? = null) {
        _requestedViaDialogFlow.value = value
        getPrefs(context)?.edit()?.putBoolean(KEY_REQUESTED_VIA_DIALOG, value)?.apply()
        Log.i(TAG, "[stage=prefs] setRequestedViaDialog = $value")
    }

    fun getContextStateSummary(context: Context? = null): String {
        val ctx = context ?: appContext
        val pkgName = ctx?.packageName ?: "unknown"
        val myUid = Process.myUid()
        val myPid = Process.myPid()
        val apiLevel = Build.VERSION.SDK_INT
        val requestedViaDialog = isRequestedViaDialog(ctx)

        var pingBinder = false
        var pingError: String? = null
        try {
            pingBinder = Shizuku.pingBinder()
        } catch (t: Throwable) {
            pingError = "${t.javaClass.name}: ${t.message}"
        }

        var permCode = -999
        var checkPermError: String? = null
        if (pingBinder) {
            try {
                permCode = Shizuku.checkSelfPermission()
            } catch (t: Throwable) {
                checkPermError = "${t.javaClass.name}: ${t.message}"
            }
        }
        val permGranted = (permCode == PackageManager.PERMISSION_GRANTED)

        var isPreV11Val: Boolean? = null
        var isPreV11Error: String? = null
        if (pingBinder) {
            try {
                isPreV11Val = Shizuku.isPreV11()
            } catch (t: Throwable) {
                isPreV11Error = "${t.javaClass.name}: ${t.message}"
            }
        }

        var rationaleVal: Boolean? = null
        var rationaleError: String? = null
        if (pingBinder) {
            try {
                rationaleVal = Shizuku.shouldShowRequestPermissionRationale()
            } catch (t: Throwable) {
                rationaleError = "${t.javaClass.name}: ${t.message}"
            }
        }

        var versionVal: Int? = null
        var versionError: String? = null
        if (pingBinder) {
            try {
                versionVal = Shizuku.getVersion()
            } catch (t: Throwable) {
                versionError = "${t.javaClass.name}: ${t.message}"
            }
        }

        var uidVal: Int? = null
        var uidError: String? = null
        if (pingBinder) {
            try {
                uidVal = Shizuku.getUid()
            } catch (t: Throwable) {
                uidError = "${t.javaClass.name}: ${t.message}"
            }
        }

        return "pkg=$pkgName uid=$myUid pid=$myPid apiLevel=$apiLevel pingBinder=$pingBinder" +
                (if (pingError != null) " (pingError=$pingError)" else "") +
                " permCode=$permCode permGranted=$permGranted requestedViaDialog=$requestedViaDialog" +
                (if (checkPermError != null) " (checkPermErr=$checkPermError)" else "") +
                " isPreV11=$isPreV11Val" +
                (if (isPreV11Error != null) " (isPreV11Err=$isPreV11Error)" else "") +
                " rationale=$rationaleVal" +
                (if (rationaleError != null) " (rationaleErr=$rationaleError)" else "") +
                " shizukuVer=$versionVal" +
                (if (versionError != null) " (verErr=$versionError)" else "") +
                " shizukuUid=$uidVal" +
                (if (uidError != null) " (uidErr=$uidError)" else "")
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        Log.i(TAG, "[stage=binderReceived] Shizuku binder received listener triggered. ${getContextStateSummary()}")
        updateStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        Log.i(TAG, "[stage=binderDead] Shizuku binder dead listener triggered. ${getContextStateSummary()}")
        _lastErrorFlow.value = "Shizuku đã ngắt kết nối. Cần Wi-Fi/hotspot hoặc cáp ADB 1 lần để khởi động lại; sau đó dùng 5G bình thường tới khi reboot."
        updateStatus()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        val isGranted = (grantResult == PackageManager.PERMISSION_GRANTED)
        Log.i(TAG, "[stage=permissionResult] requestCode=$requestCode, grantResult=$grantResult (${if (isGranted) "GRANTED" else "DENIED"}). ${getContextStateSummary()}")
        if (isGranted) {
            Log.i(TAG, "[stage=permissionResult] Shizuku permission granted via dialog successfully!")
            setRequestedViaDialog(true)
            _lastErrorFlow.value = null
            _statusFlow.value = ShizukuStatus.CONNECTED
            updateStatus()
            ioScope.launch {
                val res = execShell("id")
                Log.i(TAG, "[stage=execShell] Post-grant check exitCode=${res.exitCode}, stdout='${res.output}', stderr='${res.error}'")
            }
        } else {
            val errMessage = "Người dùng hoặc hệ thống chưa chấp thuận cấp quyền Shizuku (grantResult=$grantResult)."
            Log.w(TAG, "[stage=permissionResult] $errMessage ${getContextStateSummary()}")
            setRequestedViaDialog(false)
            _lastErrorFlow.value = errMessage
            updateStatus()
        }
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        isRequestedViaDialog(appContext)
        val summary = getContextStateSummary(appContext)
        Log.i(TAG, "[stage=init] Initializing ShizukuManager... $summary")

        if (initialized) {
            Log.d(TAG, "[stage=init] ShizukuManager is already initialized. Skipping listener registration.")
            updateStatus()
            return
        }
        initialized = true

        try {
            Shizuku.addBinderReceivedListener(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            Log.i(TAG, "[stage=init] Registered Shizuku listeners successfully.")
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=init] Error registering Shizuku listeners: ${t.javaClass.name}: ${t.message} (cause=${t.cause?.message})", t)
            _lastErrorFlow.value = "Lỗi khi đăng ký Shizuku listeners: ${t.message}"
        }
        updateStatus()
    }

    fun isRunning(): Boolean {
        return try {
            val ping = Shizuku.pingBinder()
            Log.i(TAG, "[stage=ping] Shizuku.pingBinder() returned $ping. ${getContextStateSummary()}")
            ping
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=ping] Shizuku.pingBinder() failed: ${t.javaClass.name}: ${t.message} (cause=${t.cause?.message}). ${getContextStateSummary()}", t)
            _lastErrorFlow.value = "Không thể ping Shizuku binder [${t.javaClass.simpleName}]: ${t.message}"
            false
        }
    }

    fun hasPermission(): Boolean {
        if (!isRunning()) {
            Log.d(TAG, "[stage=checkPerm] hasPermission returning false because isRunning() is false.")
            return false
        }
        return try {
            val permCode = Shizuku.checkSelfPermission()
            val granted = (permCode == PackageManager.PERMISSION_GRANTED)
            if (!granted) {
                setRequestedViaDialog(false)
            }
            val isPreV11 = try { Shizuku.isPreV11().toString() } catch (t: Throwable) { "Error: ${t.message}" }
            val rationale = try { Shizuku.shouldShowRequestPermissionRationale().toString() } catch (t: Throwable) { "Error: ${t.message}" }
            Log.i(TAG, "[stage=checkPerm] Shizuku.checkSelfPermission() returned $permCode (granted=$granted), isPreV11=$isPreV11, rationale=$rationale. ${getContextStateSummary()}")
            granted
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=checkPerm] Shizuku.checkSelfPermission() failed: ${t.javaClass.name}: ${t.message} (cause=${t.cause?.message}). ${getContextStateSummary()}", t)
            _lastErrorFlow.value = "Lỗi khi kiểm tra quyền Shizuku [${t.javaClass.simpleName}]: ${t.message}"
            false
        }
    }

    suspend fun testShellPermission(): ShellResult {
        Log.i(TAG, "[stage=execShell_test] Starting testShellPermission with command 'sh -c id'... ${getContextStateSummary()}")
        if (!isRunning()) {
            val errStr = "Dịch vụ Shizuku chưa chạy (pingBinder=false)"
            Log.w(TAG, "[stage=execShell_test] Failed: $errStr")
            _lastErrorFlow.value = errStr
            return ShellResult(-1, "", errStr)
        }
        if (!hasPermission()) {
            val errStr = "Quyền Shizuku chưa được cấp (checkSelfPermission != PERMISSION_GRANTED)"
            Log.w(TAG, "[stage=execShell_test] Failed: $errStr")
            _lastErrorFlow.value = errStr
            return ShellResult(-1, "", errStr)
        }

        val res = execShell("id")
        Log.i(TAG, "[stage=execShell_test] Finished execShell('id'): exitCode=${res.exitCode}, stdout='${res.output}', stderr='${res.error}'. ${getContextStateSummary()}")
        if (res.isSuccess) {
            _lastErrorFlow.value = null
        } else {
            _lastErrorFlow.value = "Thử nghiệm Shizuku shell thất bại (exitCode=${res.exitCode}): ${res.error.ifBlank { res.output }}"
        }
        return res
    }

    fun isInstalled(context: Context? = null): Boolean {
        if (isRunning()) {
            Log.d(TAG, "[stage=isInstalled] returns true because isRunning() is true.")
            return true
        }
        val ctx = context ?: appContext
        if (ctx == null) {
            Log.w(TAG, "[stage=isInstalled] Context is null. Cannot check package installation.")
            return false
        }
        val pm = try {
            ctx.packageManager
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=isInstalled] Failed to obtain packageManager: ${t.javaClass.name}: ${t.message}", t)
            null
        } ?: return false

        for (pkg in SHIZUKU_PACKAGES) {
            try {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkg, 0)
                @Suppress("DEPRECATION")
                Log.i(TAG, "[stage=isInstalled] Found installed Shizuku package: $pkg (vName=${info.versionName}, vCode=${info.versionCode})")
                return true
            } catch (t: Throwable) {
                Log.d(TAG, "[stage=isInstalled] Package $pkg check result: ${t.javaClass.name}: ${t.message}")
            }
        }
        Log.i(TAG, "[stage=isInstalled] None of Shizuku packages found installed.")
        return false
    }

    fun getStatus(context: Context? = null): ShizukuStatus {
        val ctx = context ?: appContext
        val running = isRunning()
        val perm = if (running) hasPermission() else false
        val requestedViaDialog = isRequestedViaDialog(ctx)
        val installed = if (ctx != null) isInstalled(ctx) else false

        val status = when {
            running && perm && requestedViaDialog -> ShizukuStatus.CONNECTED
            running && perm && !requestedViaDialog -> ShizukuStatus.NEED_SYNC
            running && !perm -> ShizukuStatus.PERMISSION_DENIED
            installed -> ShizukuStatus.NOT_RUNNING
            else -> ShizukuStatus.NOT_INSTALLED
        }

        Log.i(TAG, "[stage=getStatus] Evaluated status=$status (running=$running, perm=$perm, requestedViaDialog=$requestedViaDialog, installed=$installed). ${getContextStateSummary(ctx)}")
        return status
    }

    fun updateStatus(context: Context? = null) {
        val ctx = context ?: appContext
        val newStatus = getStatus(ctx)
        Log.i(TAG, "[stage=updateStatus] Status updated to $newStatus. ${getContextStateSummary(ctx)}")
        _statusFlow.value = newStatus
    }

    fun resetPermissionSync(context: Context? = null) {
        setRequestedViaDialog(false, context)
        _lastErrorFlow.value = null
        Log.i(TAG, "[stage=resetSync] Cleared local requestedViaDialog flag and refreshing status.")
        updateStatus(context)
    }

    private fun ensurePermissionListenerRegistered() {
        try {
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {
            // Listener may not have been registered yet.
        }
        try {
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            Log.d(TAG, "[stage=requestPerm] Permission result listener registered.")
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=requestPerm] Failed to register permission listener: ${t.javaClass.name}: ${t.message}", t)
        }
    }

    fun requestPermission(requestCode: Int = REQUEST_CODE_PERMISSION) {
        requestPermissionForce(requestCode)
    }

    fun requestPermissionForce(requestCode: Int = REQUEST_CODE_PERMISSION) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Log.i(TAG, "[stage=requestPerm] requestPermissionForce called on background thread '${Thread.currentThread().name}'. Dispatching to Main Thread Handler...")
            Handler(Looper.getMainLooper()).post {
                requestPermissionForce(requestCode)
            }
            return
        }

        ensurePermissionListenerRegistered()
        Log.i(TAG, "[stage=requestPerm] Calling requestPermission(requestCode=$requestCode) on Main thread. ${getContextStateSummary()}")

        if (!isRunning()) {
            val errStr = "Shizuku chưa chạy"
            Log.w(TAG, "[stage=requestPerm] $errStr (pingBinder=false). Opening Shizuku app. ${getContextStateSummary()}")
            _lastErrorFlow.value = errStr
            appContext?.let { openShizukuApp(it) }
            return
        }

        try {
            Log.i(TAG, "[stage=requestPerm] Invoking Shizuku.requestPermission($requestCode) (forced, ignoring cached state)...")
            Shizuku.requestPermission(requestCode)
            Log.i(TAG, "[stage=requestPerm] Shizuku.requestPermission($requestCode) executed without immediate exception.")
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=requestPerm] Shizuku.requestPermission($requestCode) threw exception: ${t.javaClass.name}: ${t.message} (cause=${t.cause?.message}). ${getContextStateSummary()}", t)
            val errText = "Lỗi xin quyền Shizuku [${t.javaClass.simpleName}]: ${t.message}"
            _lastErrorFlow.value = errText
        }
    }

    fun openShizukuApp(context: Context) {
        Log.i(TAG, "[stage=openApp] openShizukuApp called. ${getContextStateSummary(context)}")
        val pm = try {
            context.packageManager
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=openApp] Failed to get packageManager: ${t.javaClass.name}: ${t.message}", t)
            null
        }

        if (pm != null) {
            for (pkg in SHIZUKU_PACKAGES) {
                try {
                    val intent = pm.getLaunchIntentForPackage(pkg)
                    if (intent != null) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        Log.i(TAG, "[stage=openApp] Found launch intent for package: $pkg. Launching activity...")
                        context.startActivity(intent)
                        Log.i(TAG, "[stage=openApp] Successfully launched Shizuku app ($pkg).")
                        return
                    } else {
                        Log.d(TAG, "[stage=openApp] Launch intent for package $pkg is null")
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "[stage=openApp] Failed launch intent or startActivity for $pkg: ${t.javaClass.name}: ${t.message}", t)
                }
            }
        }

        Log.i(TAG, "[stage=openApp] Shizuku app not found locally. Opening Play Store / browser.")
        try {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=moe.shizuku.privileged.api")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(marketIntent)
            Log.i(TAG, "[stage=openApp] Play Store intent launched.")
        } catch (t1: Throwable) {
            Log.e(TAG, "[stage=openApp] Play Store launch failed: ${t1.javaClass.name}: ${t1.message}", t1)
            try {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/introduction/")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
                Log.i(TAG, "[stage=openApp] Browser intent launched.")
            } catch (t2: Throwable) {
                Log.e(TAG, "[stage=openApp] Browser launch failed: ${t2.javaClass.name}: ${t2.message}", t2)
                _lastErrorFlow.value = "Không thể mở ứng dụng Shizuku hay trình duyệt: ${t2.message}"
            }
        }
    }

    fun newShizukuProcess(cmd: Array<String>, env: Array<String>? = null, dir: String? = null): java.lang.Process {
        Log.i(TAG, "[stage=newProcess] Creating new Shizuku process for cmd=${cmd.joinToString(" ")}. ${getContextStateSummary()}")
        return try {
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            val proc = method.invoke(null, cmd, env, dir) as java.lang.Process
            Log.i(TAG, "[stage=newProcess] Process created successfully: $proc")
            proc
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=newProcess] Reflection newProcess failed: ${t.javaClass.name}: ${t.message} (cause=${t.cause?.message}). ${getContextStateSummary()}", t)
            throw t
        }
    }

    /**
     * Builds a shell invocation whose untrusted arguments are passed as positional parameters,
     * never concatenated into the shell program text. The only script text is the constant
     * `exec "$@"`, so metacharacters in [args] cannot become shell operators.
     */
    internal fun buildSafeArgvInvocation(args: Array<out String>): Array<String> =
        arrayOf("sh", "-c", "exec \"\$@\"", "sh", *args)

    suspend fun execShellArgs(vararg args: String): ShellResult {
        if (args.isEmpty()) return ShellResult(-1, "", "Empty shell command")
        if (args.any { it.contains('\u0000') }) return ShellResult(-1, "", "Invalid NUL in shell argument")
        val display = args.joinToString(" ") {
            if (it.length > 120) it.take(120) + "…" else it
        }
        return execProcess(buildSafeArgvInvocation(args), display)
    }

    suspend fun execShell(command: String): ShellResult {
        return execProcess(arrayOf("sh", "-c", command), command)
    }

    private suspend fun execProcess(cmd: Array<String>, displayCommand: String): ShellResult = withContext(Dispatchers.IO) {
        Log.i(TAG, "[stage=execShell] execProcess called for command '$displayCommand'. ${getContextStateSummary()}")
        if (!hasPermission()) {
            val msg = "Quyền Shizuku chưa được cấp"
            Log.w(TAG, "[stage=execShell] Cannot execute command '$displayCommand': $msg. ${getContextStateSummary()}")
            _lastErrorFlow.value = "Không thể thực thi lệnh shell: $msg"
            return@withContext ShellResult(-1, "", msg)
        }

        return@withContext try {
            val process = newShizukuProcess(cmd)
            val stdoutBuilder = StringBuilder()
            val stderrBuilder = StringBuilder()

            val stdoutThread = Thread {
                try {
                    process.inputStream.bufferedReader().use { reader ->
                        val text = reader.readText()
                        stdoutBuilder.append(text)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "[stage=execShell] Exception reading stdout for '$displayCommand': ${t.javaClass.name}: ${t.message}", t)
                }
            }
            val stderrThread = Thread {
                try {
                    process.errorStream.bufferedReader().use { reader ->
                        val text = reader.readText()
                        stderrBuilder.append(text)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "[stage=execShell] Exception reading stderr for '$displayCommand': ${t.javaClass.name}: ${t.message}", t)
                }
            }

            stdoutThread.start()
            stderrThread.start()

            val exitCode = process.waitFor()

            stdoutThread.join(1000)
            stderrThread.join(1000)

            val outStr = stdoutBuilder.toString().trimEnd()
            val errStr = stderrBuilder.toString().trimEnd()

            Log.i(TAG, "[stage=execShell] Command '$displayCommand' completed with exitCode=$exitCode. stdout='$outStr', stderr='$errStr'. ${getContextStateSummary()}")
            if (exitCode != 0) {
                _lastErrorFlow.value = "Lỗi lệnh shell '$displayCommand' (code $exitCode): ${errStr.ifBlank { outStr }}"
            }
            ShellResult(exitCode, outStr, errStr)
        } catch (t: Throwable) {
            Log.e(TAG, "[stage=execShell] Exception executing command '$displayCommand': ${t.javaClass.name}: ${t.message} (cause=${t.cause?.message}). ${getContextStateSummary()}", t)
            val errText = "Lỗi Shizuku execShell [${t.javaClass.simpleName}]: ${t.message}"
            _lastErrorFlow.value = errText
            ShellResult(-1, "", errText)
        }
    }
}
