package com.jarvis.mobile.tools

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.util.Log
import androidx.room.withTransaction
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.security.SensitiveDataFilter
import com.jarvis.mobile.data.local.entity.ApprovalEntity
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.VocabularyEntity
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import com.jarvis.mobile.policy.Decision
import com.jarvis.mobile.policy.PolicyEngine
import com.jarvis.mobile.reminder.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

class ToolExecutor(
    val db: JarvisDatabase? = null,
    val context: Context? = null,
    private val clock: Clock = Clock.system(ZoneId.of("Asia/Ho_Chi_Minh")),
    private val policyEngine: PolicyEngine = PolicyEngine()
) {

    data class Todo(
        val id: Long,
        val title: String
    )

    data class ToolResult(
        val data: JSONObject
    )

    var onMemoryChanged: (() -> Unit)? = null
    var onVoiceProfileChanged: ((speed: Float, pitch: Float) -> Unit)? = null

    private val pendingSessionConfirmations = mutableSetOf<String>()
    private val todos = CopyOnWriteArrayList<Todo>()
    private val nextTodoId = AtomicLong(1L)

    suspend fun getRecentMemories(limit: Int): List<MemoryEntity> {
        return withContext(Dispatchers.IO) {
            db?.memoryDao()?.getRecentMemories(limit) ?: emptyList()
        }
    }

    suspend fun getCoreMemories(): List<MemoryEntity> {
        return withContext(Dispatchers.IO) {
            db?.memoryDao()?.getCoreMemories() ?: emptyList()
        }
    }

    fun sanitizeFtsQuery(query: String): String {
        val clean = query.replace(Regex("""[^\p{L}\p{N}\s]"""), " ").trim()
        val words = clean.split(Regex("""\s+""")).filter { it.length >= 2 }
        if (words.isEmpty()) return ""
        return words.joinToString(" OR ") { "$it*" }
    }

    suspend fun searchFtsMemories(query: String): List<MemoryEntity> {
        return withContext(Dispatchers.IO) {
            val sanitized = sanitizeFtsQuery(query)
            if (sanitized.isBlank() || db == null) {
                db?.memoryDao()?.search(query)?.filter { it.supersededBy.isEmpty() && it.confidence >= 0.4f } ?: emptyList()
            } else {
                try {
                    db.memoryDao().searchFts(sanitized)
                } catch (_: Exception) {
                    db.memoryDao().search(query).filter { it.supersededBy.isEmpty() && it.confidence >= 0.4f }
                }
            }
        }
    }

    suspend fun getVocabularyList(): List<VocabularyEntity> {
        return withContext(Dispatchers.IO) {
            val list = db?.vocabularyDao()?.getAll() ?: emptyList()
            if (list.isEmpty() && db != null) {
                val defaults = listOf(
                    VocabularyEntity(term = "Laravel", spokenForms = "la ra ven, lara ven", category = "tech"),
                    VocabularyEntity(term = "VS Code", spokenForms = "vi es cốt, vi ét cốt", category = "tech"),
                    VocabularyEntity(term = "MySQL", spokenForms = "mai ét ki u en, mai es ki el", category = "tech"),
                    VocabularyEntity(term = "API", spokenForms = "a pi i, ei pi ai", category = "tech"),
                    VocabularyEntity(term = "Commit", spokenForms = "co mit, com mit", category = "tech"),
                    VocabularyEntity(term = "Anh Nam", spokenForms = "anh nam", category = "names")
                )
                defaults.forEach { db.vocabularyDao().insert(it) }
                defaults
            } else {
                list
            }
        }
    }

    suspend fun getDefaultVoiceProfile(): VoiceProfileEntity? {
        return withContext(Dispatchers.IO) {
            db?.voiceProfileDao()?.getDefaultProfile()
        }
    }

    fun addSessionConfirmation(key: String) {
        pendingSessionConfirmations.add(key)
    }

    private var currentExecutionIsOwner = true

    fun clearSessionConfirmations() {
        pendingSessionConfirmations.clear()
    }

    suspend fun execute(
        name: String,
        args: JSONObject,
        speakerScore: Float = 1.0f,
        isOwner: Boolean = false,
        isSessionApproved: Boolean = false
    ): ToolResult {
        currentExecutionIsOwner = isOwner
        val keyArg = args.optString("key").trim()
        val isConfirmedArg = args.optBoolean("confirmed", false)
        val hasSessionConfirm = isSessionApproved || (if (keyArg.isNotBlank()) pendingSessionConfirmations.contains(keyArg) else false)

        val decision = policyEngine.evaluateWithSpeakerVerification(
            toolName = name,
            similarityScore = speakerScore,
            isOwner = isOwner,
            isPinVerified = false,
            isConfirmedArg = isConfirmedArg,
            hasSessionConfirmation = hasSessionConfirm
        )
        val riskCode = policyEngine.getRiskLevel(name)?.code ?: 4

        if (decision == Decision.DENY) {
            Log.w("ToolExecutor", "Policy denied tool=$name isOwner=$isOwner speakerScore=$speakerScore")
            val err = errorResult("Thao tác '$name' bị từ chối bởi Lớp Chính Sách An Toàn (Policy Engine).")
            logAction(name, args.toString(), riskCode, "DENY", err.data.toString())
            return err
        }

        if (decision == Decision.CONFIRM_REQUIRED) {
            val details = args.toString()
            val expiresAt = System.currentTimeMillis() + (10 * 60 * 1000L)

            val existing = withContext(Dispatchers.IO) {
                db?.approvalDao()?.getPendingActive()?.any { it.toolName == name && it.details == details } ?: false
            }

            if (!existing) {
                withContext(Dispatchers.IO) {
                    db?.approvalDao()?.insert(
                        ApprovalEntity(
                            toolName = name,
                            details = details,
                            expiresAt = expiresAt,
                            status = "PENDING"
                        )
                    )
                }
            }

            val promptMsg = when (name) {
                "forget_memory" -> "Cần xác nhận từ chủ nhân: Bạn có chắc chắn muốn xóa mục ghi nhớ '$keyArg' không?"
                "delete_todo" -> "Cần xác nhận từ chủ nhân: Bạn có chắc chắn muốn xóa việc cần làm '${args.optString("title")}' không?"
                else -> "Thao tác '$name' yêu cầu phê duyệt từ chủ nhân."
            }

            val res = ToolResult(
                JSONObject()
                    .put("success", false)
                    .put("requires_confirmation", true)
                    .put("toolName", name)
                    .put("args", args)
                    .put("message", promptMsg)
            )
            logAction(name, details, riskCode, "CONFIRM_REQUIRED", res.data.toString())
            return res
        }

        return when (name) {
            "get_current_time" -> {
                val zoneId = ZoneId.of("Asia/Ho_Chi_Minh")
                val now = ZonedDateTime.now(clock.withZone(zoneId))
                val dayOfWeekVi = when (now.dayOfWeek.value) {
                    1 -> "Thứ Hai"; 2 -> "Thứ Ba"; 3 -> "Thứ Tư"; 4 -> "Thứ Năm"; 5 -> "Thứ Sáu"; 6 -> "Thứ Bảy"; 7 -> "Chủ Nhật"; else -> ""
                }
                val hour = now.hour
                val minute = now.minute
                val ampmVi = if (hour < 12) "sáng" else if (hour < 18) "chiều" else "tối"
                val hour12 = if (hour % 12 == 0) 12 else hour % 12
                val minuteStr = if (minute == 0) "" else "$minute phút"

                val voiceMsg = "Bây giờ là $hour12 giờ $minuteStr $ampmVi, $dayOfWeekVi ngày ${now.dayOfMonth} tháng ${now.monthValue} năm ${now.year}."

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("isoTime", now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                        .put("dayOfWeek", dayOfWeekVi)
                        .put("message", voiceMsg)
                )
                logAction("get_current_time", voiceMsg, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "get_current_location" -> {
                val ctx = context
                if (ctx == null) {
                    val err = errorResult("Context không khả dụng để lấy vị trí.")
                    logAction("get_current_location", "", riskCode, "ERROR", err.data.toString())
                    return err
                }
                val locationManager = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                val isGpsEnabled = locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
                val isNetworkEnabled = locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true

                if (!isGpsEnabled && !isNetworkEnabled) {
                    val err = errorResult("Dịch vụ định vị vị trí (GPS) chưa được bật trên thiết bị.")
                    logAction("get_current_location", "", riskCode, "ERROR", err.data.toString())
                    return err
                }

                val lastLocation = try {
                    locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                        ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                } catch (_: SecurityException) {
                    null
                }

                if (lastLocation == null) {
                    val err = errorResult("Chưa thể lấy vị trí hiện tại. Vui lòng kiểm tra quyền vị trí của ứng dụng.")
                    logAction("get_current_location", "", riskCode, "ERROR", err.data.toString())
                    return err
                }

                val geocoder = Geocoder(ctx, Locale.getDefault())
                val addresses = try {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lastLocation.latitude, lastLocation.longitude, 1)
                } catch (_: Exception) {
                    null
                }

                val address = addresses?.firstOrNull()
                val cityName = address?.locality ?: address?.subAdminArea ?: address?.adminArea ?: "Vị trí hiện tại"
                val fullAddress = address?.getAddressLine(0) ?: cityName

                val voiceMsg = "Vị trí hiện tại của bạn là ở $cityName ($fullAddress)."
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("latitude", lastLocation.latitude)
                        .put("longitude", lastLocation.longitude)
                        .put("city_name", cityName)
                        .put("full_address", fullAddress)
                        .put("message", voiceMsg)
                )
                logAction("get_current_location", fullAddress, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "add_vocabulary" -> {
                if (!isOwner) {
                    val err = errorResult("Chỉ chủ nhân mới có quyền bổ sung từ vựng riêng.")
                    logAction("add_vocabulary", "guest_rejected", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val term = args.optString("term").trim()
                val spokenForms = args.optString("spokenForms").trim()
                val category = args.optString("category", "technical").trim()

                if (term.isBlank() || spokenForms.isBlank()) {
                    val err = errorResult("Thuật ngữ và các dạng phát âm không được để trống.")
                    logAction("add_vocabulary", term, riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val formsList = spokenForms.split(",").map { it.trim() }.filter { it.isNotBlank() }
                if (formsList.any { it.length < 2 }) {
                    val err = errorResult("Dạng phát âm quá ngắn (cần từ 2 ký tự trở lên).")
                    logAction("add_vocabulary", "too_short: $spokenForms", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val id = withContext(Dispatchers.IO) {
                    val existing = db?.vocabularyDao()?.getAll()?.find { it.term.equals(term, ignoreCase = true) }
                    if (existing != null) {
                        db.vocabularyDao().insert(
                            VocabularyEntity(
                                id = existing.id,
                                term = term,
                                spokenForms = spokenForms,
                                category = category
                            )
                        )
                        existing.id
                    } else {
                        db?.vocabularyDao()?.insert(
                            VocabularyEntity(
                                term = term,
                                spokenForms = spokenForms,
                                category = category
                            )
                        ) ?: -1L
                    }
                }

                val voiceMsg = "Đã học thuật ngữ mới '$term' với các dạng phát âm: '$spokenForms'."
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("id", id)
                        .put("term", term)
                        .put("spokenForms", spokenForms)
                        .put("message", voiceMsg)
                )
                logAction("add_vocabulary", "term=$term, forms=$spokenForms", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "list_vocabulary" -> {
                val items = withContext(Dispatchers.IO) {
                    db?.vocabularyDao()?.getAll().orEmpty()
                }

                val array = JSONArray()
                items.forEach { item ->
                    array.put(
                        JSONObject()
                            .put("id", item.id)
                            .put("term", item.term)
                            .put("spokenForms", item.spokenForms)
                            .put("category", item.category)
                    )
                }

                val voiceMsg = if (items.isEmpty()) "Danh sách từ vựng riêng hiện đang trống." else "Đã tìm thấy ${items.size} thuật ngữ trong từ vựng riêng."
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("count", items.size)
                        .put("vocabulary", array)
                        .put("message", voiceMsg)
                )
                logAction("list_vocabulary", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "get_battery_status" -> {
                val ctx = context
                if (ctx == null) {
                    val err = errorResult("Context không khả dụng.")
                    logAction("get_battery_status", "", riskCode, "ERROR", err.data.toString())
                    return err
                }
                val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { filter ->
                    ctx.registerReceiver(null, filter)
                }
                val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale.toFloat()).toInt() else 0

                val status = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                val chargePlug = batteryStatus?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1
                val plugType = when (chargePlug) {
                    BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                    BatteryManager.BATTERY_PLUGGED_AC -> "Sạc nguồn AC"
                    BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Sạc không dây"
                    else -> "Pin thiết bị"
                }

                val voiceMsg = "Dung lượng pin hiện tại là $batteryPct phần trăm. ${if (isCharging) "Thiết bị đang sạc qua $plugType." else "Thiết bị không sạc."}"
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("battery_percent", batteryPct)
                        .put("is_charging", isCharging)
                        .put("plug_type", plugType)
                        .put("message", voiceMsg)
                )
                logAction("get_battery_status", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "toggle_flashlight" -> {
                val ctx = context
                if (ctx == null) {
                    val err = errorResult("Context không khả dụng để bật đèn pin.")
                    logAction("toggle_flashlight", args.toString(), riskCode, "ERROR", err.data.toString())
                    return err
                }
                val enable = if (args.has("enable")) {
                    args.optBoolean("enable", true)
                } else {
                    when (args.optString("state", "toggle").lowercase()) {
                        "on", "enable", "bật" -> true
                        "off", "disable", "tắt" -> false
                        else -> true
                    }
                }
                val cameraManager = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                val cameraId = cameraManager?.cameraIdList?.firstOrNull()

                if (cameraManager == null || cameraId == null) {
                    val err = errorResult("Thiết bị không hỗ trợ đèn flash.")
                    logAction("toggle_flashlight", args.toString(), riskCode, "ERROR", err.data.toString())
                    return err
                }

                try {
                    cameraManager.setTorchMode(cameraId, enable)
                    val voiceMsg = if (enable) "Đã bật đèn flash thành công." else "Đã tắt đèn flash."
                    val res = ToolResult(
                        JSONObject()
                            .put("success", true)
                            .put("flashlight_enabled", enable)
                            .put("message", voiceMsg)
                    )
                    logAction("toggle_flashlight", args.toString(), riskCode, "ALLOWED", res.data.toString())
                    res
                } catch (e: Exception) {
                    val err = errorResult("Lỗi điều khiển đèn flash: ${e.message}")
                    logAction("toggle_flashlight", args.toString(), riskCode, "ERROR", err.data.toString())
                    err
                }
            }

            "get_device_info" -> {
                val ctx = context
                val activityManager = ctx?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val memoryInfo = ActivityManager.MemoryInfo()
                activityManager?.getMemoryInfo(memoryInfo)

                val totalRamMb = ((memoryInfo.totalMem) / (1024 * 1024)).toInt()
                val availRamMb = ((memoryInfo.availMem) / (1024 * 1024)).toInt()
                val androidVersion = Build.VERSION.RELEASE
                val deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"

                val voiceMsg = "Thiết bị $deviceModel đang chạy Android $androidVersion. Dung lượng RAM khả dụng là $availRamMb megabyte trên tổng số $totalRamMb megabyte."
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("device_model", deviceModel)
                        .put("android_version", androidVersion)
                        .put("total_ram_mb", totalRamMb)
                        .put("available_ram_mb", availRamMb)
                        .put("message", voiceMsg)
                )
                logAction("get_device_info", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "get_weather" -> {
                val location = args.optString("location").trim()

                if (location.isBlank() || location.length > 100) {
                    val err = errorResult("Địa điểm không hợp lệ.")
                    logAction("get_weather", location, riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val res = try {
                    withContext(Dispatchers.IO) {
                        ToolResult(getWeather(location))
                    }
                } catch (e: Exception) {
                    errorResult("Không thể lấy dữ liệu thời tiết: ${e.message ?: "Lỗi mạng"}")
                }
                logAction("get_weather", location, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "add_todo" -> {
                val title = args.optString("title").trim()

                if (title.isBlank() || title.length > 120) {
                    val err = errorResult("Nội dung việc cần làm không hợp lệ.")
                    logAction("add_todo", title, riskCode, "REJECTED", err.data.toString())
                    return err
                }

                if (SensitiveDataFilter.isSensitiveData(title)) {
                    val err = errorResult("Không thể tạo việc cần làm chứa thông tin nhạy cảm (mật khẩu/thẻ/mã OTP).")
                    logAction("add_todo", "[REDACTED_SENSITIVE]", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val id = withContext(Dispatchers.IO) {
                    db?.todoDao()?.insert(TodoEntity(title = title))
                        ?: nextTodoId.getAndIncrement().also {
                            todos.add(Todo(it, title))
                        }
                }

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("id", id)
                        .put("title", title)
                        .put("message", "Đã thêm việc '$title' vào danh sách cần làm.")
                )
                logAction("add_todo", title, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "list_todos" -> {
                val pendingList = withContext(Dispatchers.IO) {
                    db?.todoDao()?.getPending()?.map {
                        JSONObject().put("id", it.id).put("title", it.title)
                    } ?: todos.map {
                        JSONObject().put("id", it.id).put("title", it.title)
                    }
                }

                val array = JSONArray()
                pendingList.forEach { array.put(it) }

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("count", array.length())
                        .put("todos", array)
                        .put(
                            "message",
                            if (array.length() == 0) "Không có việc cần làm nào chưa hoàn thành."
                            else "Danh sách các việc cần làm chưa hoàn thành."
                        )
                )
                logAction("list_todos", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "complete_todo" -> {
                val idRaw = args.opt("id")
                val title = args.optString("title").trim()

                val idLong = when (idRaw) {
                    is Number -> idRaw.toLong()
                    is String -> idRaw.toLongOrNull() ?: -1L
                    null -> -1L
                    else -> -1L
                }

                var markedId = -1L
                withContext(Dispatchers.IO) {
                    if (idLong > 0L) {
                        val updated = db?.todoDao()?.markCompleted(idLong) ?: 0
                        if (updated > 0) {
                            markedId = idLong
                        } else if (db == null) {
                            val inMemMatch = todos.firstOrNull { it.id == idLong }
                            if (inMemMatch != null) {
                                todos.remove(inMemMatch)
                                markedId = inMemMatch.id
                            }
                        }
                    } else if (title.isNotBlank()) {
                        val pending = db?.todoDao()?.getPending()
                        val match = pending?.firstOrNull { it.title.contains(title, ignoreCase = true) }
                        if (match != null) {
                            db.todoDao().markCompleted(match.id)
                            markedId = match.id
                        } else {
                            val inMemMatch = todos.firstOrNull { it.title.contains(title, ignoreCase = true) }
                            if (inMemMatch != null) {
                                todos.remove(inMemMatch)
                                markedId = inMemMatch.id
                            }
                        }
                    }
                }

                val res = if (markedId > 0L) {
                    ToolResult(
                        JSONObject()
                            .put("success", true)
                            .put("id", markedId)
                            .put("message", "Đã đánh dấu hoàn thành việc cần làm.")
                    )
                } else {
                    errorResult("Không tìm thấy việc cần làm phù hợp để hoàn thành.")
                }

                logAction("complete_todo", "id=$idLong, title=$title", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "delete_todo" -> {
                val idRaw = args.opt("id")
                val title = args.optString("title").trim()

                val idLong = when (idRaw) {
                    is Number -> idRaw.toLong()
                    is String -> idRaw.toLongOrNull() ?: -1L
                    null -> -1L
                    else -> -1L
                }

                var deletedCount = 0
                if (db != null) {
                    withContext(Dispatchers.IO) {
                        if (idLong > 0L) {
                            deletedCount = db.todoDao().deleteById(idLong)
                        } else if (title.isNotBlank()) {
                            deletedCount = db.todoDao().deleteByTitle(title)
                        }
                    }
                } else {
                    val before = todos.size
                    if (idLong > 0L) {
                        todos.removeAll { it.id == idLong }
                    } else if (title.isNotBlank()) {
                        todos.removeAll { it.title.contains(title, ignoreCase = true) }
                    }
                    deletedCount = before - todos.size
                }

                val res = if (deletedCount > 0) {
                    ToolResult(
                        JSONObject()
                            .put("success", true)
                            .put("deletedCount", deletedCount)
                            .put("message", "Đã xóa việc cần làm khỏi danh sách.")
                    )
                } else {
                    errorResult("Không tìm thấy việc cần làm để xóa.")
                }

                logAction("delete_todo", "id=$idLong, title=$title", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "set_reminder" -> {
                val title = args.optString("title").ifBlank { args.optString("label").ifBlank { "Nhắc nhở J.A.R.V.I.S" } }.trim()
                val timeStr = args.optString("timeIso")
                    .ifBlank { args.optString("time").ifBlank { args.optString("timeString") } }
                val minutesOffset = args.optLong("minutesOffset", 0L)
                val explicitHour = if (args.has("hour")) args.optInt("hour", -1) else -1
                val explicitMinute = if (args.has("minute")) args.optInt("minute", -1) else -1

                val scheduler = ReminderScheduler(context, clock)
                val targetEpoch = scheduler.parseTargetTime(
                    timeInput = timeStr,
                    minutesOffset = minutesOffset,
                    explicitHour = explicitHour,
                    explicitMinute = explicitMinute
                )

                if (targetEpoch == null) {
                    val err = errorResult("Không thể xác định thời gian nhắc việc. Vui lòng nói rõ giờ hẹn (ví dụ: 'Nhắc tôi đi họp lúc 15 giờ').")
                    logAction("set_reminder", "parse_failed: $args", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val insertedId = withContext(Dispatchers.IO) {
                    db?.reminderDao()?.insert(
                        ReminderEntity(
                            title = title,
                            targetEpochMillis = targetEpoch,
                            isAlarm = false
                        )
                    ) ?: 0L
                }

                val scheduled = scheduler.scheduleReminder(id = insertedId, title = title, targetEpochMillis = targetEpoch, isAlarm = false)
                if (!scheduled) {
                    val err = errorResult("Chưa được cấp quyền SCHEDULE_EXACT_ALARM. Đã mở cài đặt để cấp quyền.")
                    logAction("set_reminder", "exact_alarm_denied", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val targetDateTime = ZonedDateTime.ofInstant(
                    Instant.ofEpochMilli(targetEpoch),
                    ZoneId.of("Asia/Ho_Chi_Minh")
                )
                val hour = targetDateTime.hour
                val minute = targetDateTime.minute
                val ampmVi = if (hour < 12) "sáng" else if (hour < 18) "chiều" else "tối"
                val hour12 = if (hour % 12 == 0) 12 else hour % 12
                val minuteStr = if (minute == 0) "" else " $minute phút"
                val targetStr = "$hour12 giờ$minuteStr $ampmVi"

                val voiceMsg = "Đã đặt nhắc việc '$title' vào lúc $targetStr."

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("title", title)
                        .put("scheduledTime", targetStr)
                        .put("message", voiceMsg)
                )
                logAction("set_reminder", "title=$title, time=$targetStr", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "set_alarm" -> {
                val label = args.optString("label")
                    .ifBlank { args.optString("message").ifBlank { args.optString("title", "Báo thức J.A.R.V.I.S") } }.trim()
                val timeStr = args.optString("timeIso")
                    .ifBlank { args.optString("time").ifBlank { args.optString("timeString") } }
                val explicitHour = if (args.has("hour")) args.optInt("hour", -1) else -1
                val explicitMinute = if (args.has("minute")) args.optInt("minute", -1) else -1

                val scheduler = ReminderScheduler(context, clock)
                val targetEpoch = scheduler.parseTargetTime(
                    timeInput = timeStr,
                    explicitHour = explicitHour,
                    explicitMinute = explicitMinute
                )

                if (targetEpoch == null) {
                    val err = errorResult("Không thể xác định giờ báo thức. Vui lòng nói rõ giờ hẹn (ví dụ: 'Đặt báo thức 7 giờ sáng').")
                    logAction("set_alarm", "parse_failed: $args", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val targetDateTime = ZonedDateTime.ofInstant(
                    Instant.ofEpochMilli(targetEpoch),
                    ZoneId.of("Asia/Ho_Chi_Minh")
                )

                val ctx = context
                var systemAlarmLaunched = false
                if (ctx != null) {
                    val systemAlarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, targetDateTime.hour)
                        putExtra(AlarmClock.EXTRA_MINUTES, targetDateTime.minute)
                        putExtra(AlarmClock.EXTRA_MESSAGE, label)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        ctx.startActivity(systemAlarmIntent)
                        systemAlarmLaunched = true
                    } catch (_: Exception) {}
                }

                val insertedId = withContext(Dispatchers.IO) {
                    db?.reminderDao()?.insert(
                        ReminderEntity(
                            title = label,
                            targetEpochMillis = targetEpoch,
                            isAlarm = true
                        )
                    ) ?: 0L
                }

                if (!systemAlarmLaunched) {
                    scheduler.scheduleReminder(id = insertedId, title = label, targetEpochMillis = targetEpoch, isAlarm = true)
                }

                val hour = targetDateTime.hour
                val minute = targetDateTime.minute
                val ampmVi = if (hour < 12) "sáng" else if (hour < 18) "chiều" else "tối"
                val hour12 = if (hour % 12 == 0) 12 else hour % 12
                val minuteStr = if (minute == 0) "" else " $minute phút"
                val targetStr = "$hour12 giờ$minuteStr $ampmVi"

                val voiceMsg = "Đã đặt báo thức '$label' cho bạn vào lúc $targetStr."

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("label", label)
                        .put("scheduledTime", targetStr)
                        .put("message", voiceMsg)
                )
                logAction("set_alarm", "label=$label, time=$targetStr", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "list_reminders" -> {
                val pending = withContext(Dispatchers.IO) {
                    db?.reminderDao()?.getPending() ?: emptyList()
                }

                val array = JSONArray()
                pending.forEach {
                    array.put(
                        JSONObject()
                            .put("id", it.id)
                            .put("title", it.title)
                            .put("isAlarm", it.isAlarm)
                            .put("targetEpochMillis", it.targetEpochMillis)
                    )
                }

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("count", array.length())
                        .put("reminders", array)
                        .put("message", if (array.length() == 0) "Hiện không có nhắc việc hoặc báo thức nào." else "Danh sách nhắc việc và báo thức đang đặt.")
                )
                logAction("list_reminders", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "cancel_reminder" -> {
                val idLong = args.optLong("id", -1L)
                var cancelled = false

                withContext(Dispatchers.IO) {
                    if (idLong > 0L) {
                        val pendingList = db?.reminderDao()?.getPending()
                        val item = pendingList?.firstOrNull { it.id == idLong }
                        if (item != null) {
                            ReminderScheduler(context, clock).cancelReminder(item.id)
                            db.reminderDao().markCompleted(item.id)
                            cancelled = true
                        }
                    }
                }

                val res = if (cancelled) {
                    ToolResult(
                        JSONObject()
                            .put("success", true)
                            .put("id", idLong)
                            .put("message", "Đã hủy nhắc việc thành công.")
                    )
                } else {
                    errorResult("Không tìm thấy nhắc việc để hủy.")
                }

                logAction("cancel_reminder", "id=$idLong", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "add_note" -> {
                val title = args.optString("title").trim()
                val content = args.optString("content").trim()

                if (title.isBlank() && content.isBlank()) {
                    val err = errorResult("Tiêu đề hoặc nội dung ghi chú không được trống.")
                    logAction("add_note", title, riskCode, "REJECTED", err.data.toString())
                    return err
                }

                if (SensitiveDataFilter.isSensitiveData(title) || SensitiveDataFilter.isSensitiveData(content)) {
                    val err = errorResult("Không thể tạo ghi chú chứa thông tin nhạy cảm (mật khẩu/thẻ/mã OTP).")
                    logAction("add_note", "[REDACTED_SENSITIVE]", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val noteId = withContext(Dispatchers.IO) {
                    db?.noteDao()?.insert(NoteEntity(title = title, content = content)) ?: -1L
                }

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("id", noteId)
                        .put("title", title)
                        .put("message", "Đã thêm ghi chú mới.")
                )
                logAction("add_note", title, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "list_notes" -> {
                val notesList = withContext(Dispatchers.IO) {
                    db?.noteDao()?.getAll()?.map {
                        JSONObject()
                            .put("id", it.id)
                            .put("title", it.title)
                            .put("content", it.content)
                    } ?: emptyList()
                }

                val array = JSONArray()
                notesList.forEach { array.put(it) }

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("count", array.length())
                        .put("notes", array)
                        .put(
                            "message",
                            if (array.length() == 0) "Chưa có ghi chú nào."
                            else "Danh sách các ghi chú đã lưu."
                        )
                )
                logAction("list_notes", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "remember" -> {
                if (db == null) {
                    Log.e("ToolExecutor", "CRITICAL: remember called with NULL db!")
                    return errorResult(
                        "Database not initialized",
                        code = "database_not_initialized",
                        retryable = true
                    )
                }

                if (!isOwner) {
                    val err = errorResult(
                        "Vui lòng xác thực giọng chủ nhân để lưu trí nhớ",
                        code = "needs_owner_auth"
                    )
                    logAction("remember", "", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                val key = args.optString("key").trim()
                val value = args.optString("value").trim()
                val type = args.optString("type", "fact").ifBlank { "fact" }
                val effectiveSource = "user_stated"
                val effectiveTier = "core"
                val effectiveConfidence = 0.9f
                val importance = args.optDouble("importance", 0.5).toFloat().coerceIn(0f, 1f)

                if (key.isBlank() || value.isBlank()) {
                    val err = errorResult("Khóa (key) và giá trị (value) ghi nhớ không được trống.")
                    logAction("remember", "$key -> $value", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                if (SensitiveDataFilter.isSensitiveData(key) || SensitiveDataFilter.isSensitiveData(value)) {
                    val err = errorResult("Không thể ghi nhớ thông tin nhạy cảm (mật khẩu/thẻ/mã OTP) để đảm bảo an toàn.")
                    logAction("remember", "[REDACTED_SENSITIVE]", riskCode, "REJECTED", err.data.toString())
                    return err
                }

                try {
                val existing = withContext(Dispatchers.IO) { db.memoryDao().getByKey(key) }

                // Ghi đè khóa cũ yêu cầu xác nhận cùng mức với xóa
                if (existing != null && !isSessionApproved) {
                    val details = args.toString()
                    val expiresAt = System.currentTimeMillis() + (10 * 60 * 1000L)
                    val existingPending = withContext(Dispatchers.IO) {
                        db.approvalDao().getPendingActive().any { it.toolName == "remember" && it.details == details }
                    }
                    if (!existingPending) {
                        withContext(Dispatchers.IO) {
                            db.approvalDao().insert(
                                ApprovalEntity(
                                    toolName = "remember",
                                    details = details,
                                    expiresAt = expiresAt,
                                    status = "PENDING"
                                )
                            )
                        }
                    }
                    val res = ToolResult(
                        JSONObject()
                            .put("success", false)
                            .put("requires_confirmation", true)
                            .put("toolName", "remember")
                            .put("args", args)
                            .put("message", "Cần xác nhận từ chủ nhân: Khóa '$key' đã tồn tại trong trí nhớ. Bạn có chắc chắn muốn ghi đè nội dung mới không?")
                    )
                    logAction("remember", details, riskCode, "CONFIRM_REQUIRED", res.data.toString())
                    return res
                }

                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        if (existing != null) {
                            val histKey = "$key@${existing.updatedAt}"
                            db.memoryDao().upsert(
                                existing.copy(
                                    key = histKey,
                                    supersededBy = key,
                                    updatedAt = existing.updatedAt
                                )
                            )
                            val finalTier = existing.tier
                            val finalImportance = existing.importance
                            val finalConfidence = effectiveConfidence

                            db.memoryDao().upsert(
                                MemoryEntity(
                                    key = key,
                                    value = value,
                                    type = type,
                                    confidence = finalConfidence,
                                    source = effectiveSource,
                                    tier = finalTier,
                                    importance = finalImportance,
                                    supersededBy = "",
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            db.memoryEventDao().insert(
                                MemoryEventEntity(
                                    memoryKey = key,
                                    action = "UPDATE_SUPERSEDE",
                                    reason = "Cũ: '${existing.value}' -> Mới: '$value' (Tool remember)"
                                )
                            )
                        } else {
                            db.memoryDao().upsert(
                                MemoryEntity(
                                    key = key,
                                    value = value,
                                    type = type,
                                    confidence = effectiveConfidence,
                                    source = effectiveSource,
                                    tier = effectiveTier,
                                    importance = importance,
                                    supersededBy = "",
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            db.memoryEventDao().insert(
                                MemoryEventEntity(
                                    memoryKey = key,
                                    action = "INSERT",
                                    reason = "Thêm trí nhớ mới"
                                )
                            )
                        }
                    }
                }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e("ToolExecutor", "remember failed while reading or writing memory (key=$key)", e)
                    return errorResult(
                        "Không thể lưu thông tin vào bộ nhớ: ${e.message ?: e.javaClass.simpleName}",
                        code = "memory_write_failed",
                        retryable = true
                    )
                }

                onMemoryChanged?.invoke()

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("key", key)
                        .put("value", value)
                        .put("type", type)
                        .put("source", effectiveSource)
                        .put("tier", effectiveTier)
                        .put("message", "Đã ghi nhớ thông tin thành công.")
                )
                logAction("remember", key, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "recall" -> {
                val query = args.optString("query").trim()
                val includeHistory = args.optBoolean("include_history", false)

                val results = withContext(Dispatchers.IO) {
                    val sanitized = sanitizeFtsQuery(query)
                    val mems = if (sanitized.isNotBlank() && db != null) {
                        try {
                            db.memoryDao().searchFtsWithHistory(sanitized, includeHistory)
                        } catch (_: Exception) {
                            db.memoryDao().searchWithHistory(query, includeHistory)
                        }
                    } else {
                        db?.memoryDao()?.searchWithHistory(query, includeHistory) ?: emptyList()
                    }

                    mems.take(10).map {
                        JSONObject()
                            .put("key", it.key)
                            .put("value", it.value)
                            .put("type", it.type)
                            .put("confidence", it.confidence.toDouble())
                            .put("source", it.source)
                            .put("tier", it.tier)
                            .put("supersededBy", it.supersededBy)
                    }
                }

                val array = JSONArray()
                results.forEach { array.put(it) }

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("query", query)
                        .put("include_history", includeHistory)
                        .put("count", array.length())
                        .put("memories", array)
                        .put(
                            "message",
                            if (array.length() == 0) "Không tìm thấy thông tin nào phù hợp với '$query'."
                            else "Tìm thấy các thông tin đã ghi nhớ."
                        )
                )
                logAction("recall", query, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "set_voice" -> {
                val speed = args.optDouble("speed", 1.0)
                val pitch = args.optDouble("pitch", 1.0)
                val nameArg = args.optString("name", "Mặc định").ifBlank { "Mặc định" }

                val speedFloat = speed.toFloat().coerceIn(0.5f, 2.0f)
                val pitchFloat = pitch.toFloat().coerceIn(0.5f, 2.0f)

                withContext(Dispatchers.IO) {
                    db?.voiceProfileDao()?.insert(
                        VoiceProfileEntity(
                            id = "default",
                            name = nameArg,
                            speed = speedFloat,
                            pitch = pitchFloat,
                            isDefault = true
                        )
                    )
                }

                onVoiceProfileChanged?.invoke(speedFloat, pitchFloat)

                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("speed", speedFloat.toDouble())
                        .put("pitch", pitchFloat.toDouble())
                        .put("message", "Đã cập nhật cấu hình giọng nói của JARVIS.")
                )
                logAction("set_voice", "speed=$speedFloat, pitch=$pitchFloat", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "forget_memory" -> {
                val key = args.optString("key").trim()

                val deletedCount = withContext(Dispatchers.IO) {
                    db?.memoryEventDao()?.insert(
                        MemoryEventEntity(
                            memoryKey = key,
                            action = "DELETE",
                            reason = "Đã xóa theo yêu cầu chủ nhân"
                        )
                    )
                    db?.memoryDao()?.deleteByKey(key) ?: 0
                }

                val res = if (deletedCount > 0) {
                    pendingSessionConfirmations.remove(key)
                    onMemoryChanged?.invoke()
                    ToolResult(
                        JSONObject()
                            .put("success", true)
                            .put("key", key)
                            .put("message", "Đã xóa thành công thông tin khỏi trí nhớ.")
                    )
                } else {
                    errorResult("Không tìm thấy thông tin để xóa.")
                }

                logAction("forget_memory", key, riskCode, "ALLOWED", res.data.toString())
                res
            }

            else -> {
                errorResult("Tool không được cấp quyền thực thi.")
            }
        }
    }

    suspend fun executeLatestPendingApproval(speakerScore: Float = 1.0f, isOwner: Boolean = false): ToolResult? {
        val latest = withContext(Dispatchers.IO) {
            db?.approvalDao()?.getPendingActive()?.firstOrNull()
        } ?: return null
        return executeApproved(latest.id, speakerScore, isOwner)
    }

    private suspend fun logAction(
        action: String,
        details: String,
        riskLevel: Int,
        decision: String,
        result: String,
        modelId: String = ""
    ) {
        try {
            withContext(Dispatchers.IO) {
                val actualUserId = if (currentExecutionIsOwner) "owner" else "unknown"
                val isPersonal = policyEngine.isPersonalDataTool(action) || action == "get_current_location"
                val safeDetails = if (isPersonal) "[REDACTED_PERSONAL_DATA]" else details
                val safeResult = if (isPersonal) "[REDACTED_PERSONAL_DATA]" else result

                db?.logDao()?.insert(
                    LogEntity(
                        userId = actualUserId,
                        action = action,
                        details = safeDetails,
                        riskLevel = riskLevel,
                        decision = decision,
                        result = safeResult,
                        timestamp = System.currentTimeMillis(),
                        promptVersion = "1.0.0",
                        modelId = modelId
                    )
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun getWeather(location: String): JSONObject {
        val encodedLocation = URLEncoder.encode(
            location,
            "UTF-8"
        )

        val geoUrl = URL(
            "https://geocoding-api.open-meteo.com/v1/search" +
                    "?name=$encodedLocation" +
                    "&count=1&language=vi&format=json"
        )

        val geo = requestJson(geoUrl)
        val results = geo.optJSONArray("results")

        if (results == null || results.length() == 0) {
            return JSONObject()
                .put("success", false)
                .put("message", "Không tìm thấy địa điểm $location.")
        }

        val place = results.getJSONObject(0)

        val latitude = place.getDouble("latitude")
        val longitude = place.getDouble("longitude")
        val placeName = place.optString("name", location)
        val country = place.optString("country", "")

        val forecastUrl = URL(
            "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$latitude" +
                    "&longitude=$longitude" +
                    "&current=temperature_2m,relative_humidity_2m," +
                    "apparent_temperature,precipitation,weather_code," +
                    "wind_speed_10m" +
                    "&timezone=auto"
        )

        val forecast = requestJson(forecastUrl)
        val current = forecast.optJSONObject("current")
            ?: throw IllegalStateException(
                "Không có dữ liệu thời tiết hiện tại."
            )

        val weatherCode = current.optInt("weather_code", -1)

        return JSONObject()
            .put("success", true)
            .put("location", "$placeName, $country")
            .put(
                "temperature_c",
                current.optDouble("temperature_2m")
            )
            .put(
                "feels_like_c",
                current.optDouble("apparent_temperature")
            )
            .put(
                "humidity_percent",
                current.optDouble("relative_humidity_2m")
            )
            .put(
                "precipitation_mm",
                current.optDouble("precipitation")
            )
            .put(
                "wind_speed_kmh",
                current.optDouble("wind_speed_10m")
            )
            .put("weather_code", weatherCode)
            .put(
                "weather_description",
                describeWeather(weatherCode)
            )
    }

    private fun requestJson(url: URL): JSONObject {
        val connection =
            url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty(
                "Accept",
                "application/json"
            )

            val status = connection.responseCode

            val stream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val body = stream?.bufferedReader()?.use {
                it.readText()
            }.orEmpty()

            if (status !in 200..299) {
                throw IllegalStateException(
                    "Weather API HTTP $status: $body"
                )
            }

            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun describeWeather(code: Int): String {
        return when (code) {
            0 -> "Trời quang"
            1, 2 -> "Ít mây"
            3 -> "Nhiều mây"
            45, 48 -> "Có sương mù"
            51, 53, 55 -> "Mưa phùn"
            56, 57 -> "Mưa phùn đóng băng"
            61, 63, 65 -> "Có mưa"
            66, 67 -> "Mưa đóng băng"
            71, 73, 75 -> "Có tuyết"
            77 -> "Có tuyết hạt"
            80, 81, 82 -> "Mưa rào"
            85, 86 -> "Mưa tuyết"
            95 -> "Có giông"
            96, 99 -> "Giông kèm mưa đá"
            else -> "Chưa xác định"
        }
    }

    private fun errorResult(message: String, code: String = "invalid_params", retryable: Boolean = false): ToolResult {
        val errObj = JSONObject()
            .put("code", code)
            .put("retryable", retryable)
            .put("message", message)
        return ToolResult(
            JSONObject()
                .put("ok", false)
                .put("success", false)
                .put("error", errObj)
                .put("message", message)
        )
    }

    suspend fun executeApproved(
        approvalId: Long,
        speakerScore: Float = 1.0f,
        isOwner: Boolean = false
    ): ToolResult {
        val approval = withContext(Dispatchers.IO) {
            db?.approvalDao()?.getById(approvalId)
        } ?: return errorResult("Không tìm thấy yêu cầu phê duyệt #$approvalId.")

        if (approval.status != "PENDING") {
            return errorResult("Yêu cầu #$approvalId đã ở trạng thái ${approval.status}.")
        }
        if (approval.expiresAt <= System.currentTimeMillis()) {
            withContext(Dispatchers.IO) { db?.approvalDao()?.updateStatus(approvalId, "EXPIRED") }
            return errorResult("Yêu cầu #$approvalId đã hết hạn.")
        }

        val parsedArgs = try {
            JSONObject(approval.details)
        } catch (_: Exception) {
            JSONObject()
        }

        val claimed = withContext(Dispatchers.IO) {
            db?.approvalDao()?.claimPending(approvalId) ?: 0
        }
        if (claimed != 1) {
            return errorResult("Yêu cầu #$approvalId đã được xử lý hoặc đã hết hạn.")
        }

        return execute(
            name = approval.toolName,
            args = parsedArgs,
            speakerScore = speakerScore,
            isOwner = isOwner,
            isSessionApproved = true
        )
    }

    suspend fun rejectApproval(approvalId: Long) {
        withContext(Dispatchers.IO) {
            db?.approvalDao()?.updateStatus(approvalId, "REJECTED")
        }
    }

    fun getTodos(): List<Todo> {
        return todos.toList()
    }
}
