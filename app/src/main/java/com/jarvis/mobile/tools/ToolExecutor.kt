package com.jarvis.mobile.tools

import com.jarvis.mobile.voice.persona.VoicePersona
import com.jarvis.mobile.automation.JarvisAccessibilityService
import com.jarvis.mobile.automation.AutomationPlanner
import com.jarvis.mobile.JarvisApplication

import android.Manifest
import android.R
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import com.jarvis.mobile.automation.AutomationSecurity
import com.jarvis.mobile.automation.ShizukuManager
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.local.entity.OwnerConversationEntity
import com.jarvis.mobile.data.local.entity.OwnerMemoryEntity
import com.jarvis.mobile.data.local.entity.OwnerPreferenceEntity
import com.jarvis.mobile.data.local.entity.OwnerTemplateEntity
import com.jarvis.mobile.domain.health.HealthConnectManager
import com.jarvis.mobile.domain.health.HealthConnectUnavailableException
import com.jarvis.mobile.domain.health.HealthPermissionMissingException
import com.jarvis.mobile.domain.health.HealthMonitor
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.data.security.SensitiveDataFilter
import com.jarvis.mobile.data.local.entity.ApprovalEntity
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.ProactiveRuleEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.VocabularyEntity
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import com.jarvis.mobile.data.local.entity.WorkflowEntity
import com.jarvis.mobile.domain.model.MemoryProvenance
import com.jarvis.mobile.domain.model.MemoryType
import com.jarvis.mobile.domain.workflow.WorkflowGraph
import com.jarvis.mobile.policy.Decision
import com.jarvis.mobile.policy.PolicyEngine
import com.jarvis.mobile.policy.RiskLevel
import com.jarvis.mobile.reminder.ReminderScheduler
import com.jarvis.mobile.reminder.TimerReceiver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import com.jarvis.mobile.data.search.GeminiEmbeddingProvider
import com.jarvis.mobile.data.search.TavilySearchProvider
import com.jarvis.mobile.domain.search.KnowledgeBaseManager
import com.jarvis.mobile.domain.search.SearchOrchestrator
import com.jarvis.mobile.domain.task.TaskManager
import com.jarvis.mobile.service.JarvisNotificationListener
import com.jarvis.mobile.voice.audio.AudioRouteManager
import com.jarvis.mobile.voice.audio.AudioRouteState
import com.jarvis.mobile.voice.service.JarvisService
import com.jarvis.mobile.work.WorkflowScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

class ToolExecutor(
    val db: JarvisDatabase? = null,
    val context: Context? = null,
    private val clock: Clock = Clock.system(ZoneId.of("Asia/Ho_Chi_Minh")),
    val policyEngine: PolicyEngine = PolicyEngine(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    val searchOrchestrator: SearchOrchestrator = SearchOrchestrator(listOf(TavilySearchProvider(ioDispatcher = ioDispatcher))),
    private val knowledgeBaseManager: KnowledgeBaseManager = KnowledgeBaseManager(
        documentDao = db?.documentDao(),
        documentChunkDao = db?.documentChunkDao(),
        embeddingProvider = GeminiEmbeddingProvider(ioDispatcher = ioDispatcher),
        ioDispatcher = ioDispatcher
    ),
    val taskManager: TaskManager = TaskManager(taskDao = db?.taskDao()),
    val settingsRepository: SettingsRepository? = null
) {

    companion object {
        private val AUTOMATION_TIME_REGEX = Regex("^([0-1]?[0-9]|2[0-3]):[0-5][0-9]$")
        private const val CALL_CHANNEL_ID = "jarvis_call_channel"
        private const val CALL_NOTIFICATION_ID_BASE = 3000
        private const val TAG = "ToolExecutor"
        const val OWNER_REVERIFY_TTL_MS = 60_000L
        val LEVEL_2_SENSITIVE_REVERIFY_TOOLS = setOf(
            "send_email",
            "place_call",
            "delete_note",
            "toggle_setting",
            "forget_memory",
            "delete_todo",
            "create_event",
            "delete_calendar_event",
            "update_event",
            "create_workflow",
            "create_workflow_graph",
            "delete_workflow",
            "create_automation",
            "delete_automation",
            "delete_proactive_rule",
            "read_health_summary"
        )
    }

    fun requiresSensitiveReverify(
        toolName: String,
        ownerVerifiedAtElapsedMs: Long,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        val riskLevel = policyEngine.getRiskLevel(toolName)
        val isSensitive = toolName in LEVEL_2_SENSITIVE_REVERIFY_TOOLS ||
            (riskLevel != null && riskLevel.code >= RiskLevel.LEVEL_2_SENSITIVE.code)
        if (!isSensitive) return false
        // A voice owner session without a verification timestamp is not fresh enough to prove
        // re-authentication. Missing evidence must request verification, never bypass it.
        if (ownerVerifiedAtElapsedMs <= 0L) return true
        val ageMs = nowElapsedMs - ownerVerifiedAtElapsedMs
        return ageMs < 0L || ageMs > OWNER_REVERIFY_TTL_MS
    }

    data class Todo(
        val id: Long,
        val title: String
    )

    data class ToolResult(
        val data: JSONObject
    )

    var onMemoryChanged: (() -> Unit)? = null
    var onVoiceProfileChanged: ((speed: Float, pitch: Float) -> Unit)? = null
    var lastWebSearchUrl: String = ""

    suspend fun getOwnerPreferences(ownerId: Int): List<OwnerPreferenceEntity> = withContext(ioDispatcher) {
        db?.ownerPreferencesDao()?.getPreferencesForOwner(ownerId).orEmpty()
    }

    suspend fun getOwnerMemories(ownerId: Int): List<OwnerMemoryEntity> = withContext(ioDispatcher) {
        db?.ownerMemoryDao()?.getMemoriesForOwner(ownerId).orEmpty()
    }

    suspend fun saveOwnerPreference(ownerId: Int, key: String, value: String) = withContext(ioDispatcher) {
        db?.ownerPreferencesDao()?.insertPreference(OwnerPreferenceEntity(ownerId, key, value))
    }

    suspend fun saveOwnerMemory(ownerId: Int, content: String) = withContext(ioDispatcher) {
        db?.ownerMemoryDao()?.insertMemory(OwnerMemoryEntity(ownerId = ownerId, content = content))
    }

    suspend fun saveOwnerConversation(ownerId: Int, role: String, content: String) = withContext(ioDispatcher) {
        val database = db ?: context?.let { JarvisDatabase.getInstance(it) }
        database?.ownerConversationDao()?.insertConversation(
            OwnerConversationEntity(ownerId = ownerId, role = role, content = content)
        )
        database?.ownerConversationDao()?.trimExcessOwnerHistory(ownerId, 200)
    }

    suspend fun getRecentOwnerConversation(ownerId: Int, minTimestampMs: Long): List<OwnerConversationEntity> = withContext(ioDispatcher) {
        val database = db ?: context?.let { JarvisDatabase.getInstance(it) }
        database?.ownerConversationDao()?.getRecentHistory(ownerId, minTimestampMs, 200).orEmpty()
    }

    suspend fun purgeOldOwnerConversations() = withContext(ioDispatcher) {
        val sevenDaysAgo = System.currentTimeMillis() - 7 * 24 * 3600 * 1000L
        val database = db ?: context?.let { JarvisDatabase.getInstance(it) }
        database?.ownerConversationDao()?.deleteOldHistory(sevenDaysAgo)
    }

    suspend fun getOwnerTemplates(): List<OwnerTemplateEntity> = withContext(ioDispatcher) {
        val ctx = context
        if (ctx != null) {
            try {
                val speakersDb = SpeakersDatabase.getInstance(ctx)
                var templates = speakersDb.ownerTemplateDao().getAllTemplates()
                if (templates.isEmpty()) {
                    val legacy = speakersDb.speakerDao().getOwnerSpeaker()
                    if (legacy != null) {
                        val migrated = OwnerTemplateEntity(
                            id = 1,
                            name = legacy.name,
                            embedding = legacy.embeddingBlob,
                            backend = "UNKNOWN",
                            dimension = 0,
                            metadataTrusted = false
                        )
                        speakersDb.ownerTemplateDao().insertTemplate(migrated)
                        templates = listOf(migrated)
                    }
                }
                templates
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }

    private val pendingSessionConfirmations = mutableSetOf<String>()
    private val todos = CopyOnWriteArrayList<Todo>()
    private val nextTodoId = AtomicLong(1L)

    suspend fun getRecentMemories(limit: Int): List<MemoryEntity> {
        return withContext(ioDispatcher) {
            db?.memoryDao()?.getRecentMemories(limit) ?: emptyList()
        }
    }

    suspend fun getCoreMemories(): List<MemoryEntity> {
        return withContext(ioDispatcher) {
            db?.memoryDao()?.getCoreMemories() ?: emptyList()
        }
    }

    suspend fun getCoreMemoriesForOwner(ownerId: Int): List<MemoryEntity> {
        return withContext(ioDispatcher) {
            db?.memoryDao()?.getCoreMemoriesForOwner(ownerId) ?: emptyList()
        }
    }

    fun sanitizeFtsQuery(query: String): String {
        val clean = query.replace(Regex("""[^\p{L}\p{N}\s]"""), " ").trim()
        val words = clean.split(Regex("""\s+""")).filter { it.length >= 2 }
        if (words.isEmpty()) return ""
        return words.joinToString(" OR ") { "$it*" }
    }

    suspend fun searchFtsMemories(query: String): List<MemoryEntity> {
        return withContext(ioDispatcher) {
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

    suspend fun searchFtsMemoriesForOwner(query: String, ownerId: Int): List<MemoryEntity> {
        return withContext(ioDispatcher) {
            val sanitized = sanitizeFtsQuery(query)
            val dao = db?.memoryDao() ?: return@withContext emptyList()
            val results = if (sanitized.isBlank()) {
                dao.searchWithHistoryForOwner(query, ownerId, includeHistory = false)
            } else {
                try {
                    dao.searchFtsWithHistoryForOwner(sanitized, ownerId, includeHistory = false)
                } catch (_: Exception) {
                    dao.searchWithHistoryForOwner(query, ownerId, includeHistory = false)
                }
            }
            results.filter { it.supersededBy.isEmpty() && it.confidence >= 0.4f }
        }
    }

    private fun ownerMemoryKey(ownerId: Int, rawKey: String): String = "owner:$ownerId:$rawKey"

    private fun displayMemoryKey(storedKey: String): String =
        storedKey.replace(Regex("^owner:\\d+:"), "")

    suspend fun getVocabularyList(): List<VocabularyEntity> {
        return withContext(ioDispatcher) {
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
        return withContext(ioDispatcher) {
            db?.voiceProfileDao()?.getDefaultProfile()
        }
    }

    fun computeArgsHash(toolName: String, args: JSONObject): String {
        val canonical = canonicalizeJson(args, excludeKeys = setOf("confirmed"))
        val payload = "$toolName:$canonical"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun canonicalizeJson(obj: JSONObject, excludeKeys: Set<String> = emptySet()): String {
        val sortedKeys = obj.keys().asSequence().filterNot { it in excludeKeys }.sorted().toList()
        return sortedKeys.joinToString(prefix = "{", postfix = "}", separator = ",") { k ->
            val v = obj.opt(k)
            val serialized = when (v) {
                is JSONObject -> canonicalizeJson(v)
                is JSONArray -> (0 until v.length()).joinToString(prefix = "[", postfix = "]", separator = ",") { idx ->
                    val item = v.opt(idx)
                    if (item is JSONObject) canonicalizeJson(item) else JSONObject.quote(item?.toString() ?: "null")
                }
                else -> JSONObject.quote(v?.toString() ?: "null")
            }
            "${JSONObject.quote(k)}:$serialized"
        }
    }

    fun addSessionConfirmation(toolName: String, args: JSONObject) {
        val keyArg = args.optString("key").trim()
        val argsHash = computeArgsHash(toolName, args)
        val token = if (keyArg.isNotBlank()) "$keyArg:$argsHash" else argsHash
        pendingSessionConfirmations.add(token)
    }

    fun addSessionConfirmation(key: String) {
        pendingSessionConfirmations.add(key)
    }

    @Volatile
    private var currentExecutionIsOwner = false

    @Volatile
    private var currentExecutionOwnerId: Int? = null

    fun clearSessionConfirmations() {
        pendingSessionConfirmations.clear()
    }

    suspend fun executeAfterBiometric(
        name: String,
        args: JSONObject,
        speakerScore: Float = 1.0f,
        isOwner: Boolean = true
    ): ToolResult {
        return execute(
            name = name,
            args = args,
            speakerScore = speakerScore,
            isOwner = isOwner,
            isSessionApproved = true,
            isVoiceInput = false,
            isBiometricVerified = true
        )
    }

    /**
     * Thực thi một công cụ (Tool) theo tên và các tham số truyền vào.
     * 
     * Luồng phân quyền:
     * 1. Đánh giá mức độ rủi ro qua `PolicyEngine`.
     * 2. Nếu `Decision.DENY`: Từ chối thực thi và ghi nhật ký hệ thống.
     * 3. Nếu `Decision.CONFIRM_REQUIRED`:
     *    - Nếu là lệnh văn bản (`isVoiceInput == false`): Lưu `ApprovalEntity` vào Room CSDL (`approvals`) để hiển thị Popup UI.
     *    - Nếu là lệnh thoại (`isVoiceInput == true`): Bỏ qua chèn CSDL, chỉ trả về `requires_confirmation = true` in-memory
     *      để `JarvisService` hỏi xin phép qua TTS và lắng nghe phản hồi thoại.
     * 
     * @param isVoiceInput Đánh dấu câu lệnh xuất phát từ luồng thoại (Voice Mode).
     */
    private suspend fun checkSensitiveReverify(
        name: String,
        args: JSONObject,
        isOwner: Boolean,
        isVoiceInput: Boolean,
        isBiometricVerified: Boolean,
        ownerVerifiedAtElapsedMs: Long,
        currentElapsedMs: Long
    ): ToolResult? {
        if (!isOwner || !isVoiceInput || isBiometricVerified) return null
        if (!requiresSensitiveReverify(name, ownerVerifiedAtElapsedMs, currentElapsedMs)) return null
        val ageSec = (currentElapsedMs - ownerVerifiedAtElapsedMs) / 1000L
        Log.w(TAG, "Sensitive tool '$name' requires voice re-verification (owner auth age=${ageSec}s > ${OWNER_REVERIFY_TTL_MS / 1000L}s)")
        val promptMsg = "Thao tác nhạy cảm '$name' cần xác minh lại giọng nói chủ nhân trước khi thực thi."
        val res = ToolResult(
            JSONObject()
                .put("success", false)
                .put("requires_confirmation", true)
                .put("requires_reverify", true)
                .put("toolName", name)
                .put("args", args)
                .put("message", promptMsg)
        )
        logAction(name, args.toString(), policyEngine.getRiskLevel(name)?.code ?: 2, "REVERIFY_REQUIRED", res.data.toString())
        return res
    }

    suspend fun execute(
        name: String,
        args: JSONObject,
        speakerScore: Float = 1.0f,
        isOwner: Boolean = false,
        isSessionApproved: Boolean = false,
        isVoiceInput: Boolean = false,
        isBiometricVerified: Boolean = false,
        ownerVerifiedAtElapsedMs: Long = 0L,
        currentElapsedMs: Long = SystemClock.elapsedRealtime(),
        ownerId: Int? = null
    ): ToolResult {
        checkSensitiveReverify(
            name, args, isOwner, isVoiceInput, isBiometricVerified, ownerVerifiedAtElapsedMs, currentElapsedMs
        )?.let { return it }
        return executeInternal(
            name = name,
            args = args,
            speakerScore = speakerScore,
            isOwner = isOwner,
            isSessionApproved = isSessionApproved,
            isVoiceInput = isVoiceInput,
            isBiometricVerified = isBiometricVerified,
            ownerId = ownerId
        )
    }

    private suspend fun executeInternal(
        name: String,
        args: JSONObject,
        speakerScore: Float = 1.0f,
        isOwner: Boolean = false,
        isSessionApproved: Boolean = false,
        isVoiceInput: Boolean = false,
        isBiometricVerified: Boolean = false,
        ownerId: Int? = null
    ): ToolResult {
        currentExecutionIsOwner = isOwner
        currentExecutionOwnerId = ownerId
        val keyArg = args.optString("key").trim()
        val isConfirmedArg = args.optBoolean("confirmed", false)
        val argsHash = computeArgsHash(name, args)
        val expectedToken = if (keyArg.isNotBlank()) "$keyArg:$argsHash" else argsHash
        val hasTamperedKey = keyArg.isNotBlank() &&
            pendingSessionConfirmations.any { it.startsWith("$keyArg:") && it != expectedToken }
        if (hasTamperedKey && !isSessionApproved) {
            Log.w("ToolExecutor", "Approval argsHash mismatch for tool=$name key=$keyArg")
            val err = errorResult("Tham số thao tác '$name' không khớp với yêu cầu đã phê duyệt.")
            logAction(name, args.toString(), policyEngine.getRiskLevel(name)?.code ?: 4, "DENY", err.data.toString())
            return err
        }
        val hasSessionConfirm = isSessionApproved || pendingSessionConfirmations.contains(expectedToken)

        val decision = policyEngine.evaluateWithSpeakerVerification(
            toolName = name,
            similarityScore = speakerScore,
            isOwner = isOwner,
            isPinVerified = isBiometricVerified,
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
        if (decision == Decision.TWO_FACTOR) {
            val details = args.toString()
            val promptMsg = "Thao tác mức độ rủi ro cao '$name' yêu cầu xác thực sinh trắc học (vân tay/khuôn mặt hoặc mã PIN) từ chủ nhân."
            val res = ToolResult(
                JSONObject()
                    .put("success", false)
                    .put("requires_confirmation", true)
                    .put("requires_biometric", true)
                    .put("toolName", name)
                    .put("args", args)
                    .put("message", promptMsg)
            )
            logAction(name, details, riskCode, "TWO_FACTOR_REQUIRED", res.data.toString())
            return res
        }


        if (name == "create_workflow_graph") {
            validateWorkflowGraphArgs(args)?.let { err ->
                logAction(name, args.toString(), riskCode, "ERROR", err.data.toString())
                return err
            }
            val rawGraph = extractGraphJsonString(args)
            if (SensitiveDataFilter.isSensitiveData(rawGraph)) {
                val err = errorResult("Không thể lưu tự động hóa chứa thông tin nhạy cảm (mật khẩu, mã OTP, thẻ tín dụng, API key).")
                logAction(name, "[REDACTED_SENSITIVE]", riskCode, "DENY", err.data.toString())
                return err
            }
        }

        if (name == "create_automation" || name == "create_workflow") {
            validateAutomationArgs(args)?.let { err ->
                logAction(name, args.toString(), riskCode, "ERROR", err.data.toString())
                return err
            }
            val nameArg = args.optString("name", args.optString("title", "")).trim()
            val promptArg = args.optString("prompt", "").trim()
            val rawToolArgsArg = args.optString("toolArgs", "{}").trim()
            if (SensitiveDataFilter.isSensitiveData(nameArg) ||
                SensitiveDataFilter.isSensitiveData(promptArg) ||
                SensitiveDataFilter.isSensitiveData(rawToolArgsArg)
            ) {
                val err = errorResult("Không thể lưu tự động hóa chứa thông tin nhạy cảm (mật khẩu, mã OTP, thẻ tín dụng, API key).")
                logAction(name, "[REDACTED_SENSITIVE]", riskCode, "DENY", err.data.toString())
                return err
            }
        }

        if (decision == Decision.CONFIRM_REQUIRED) {
            val details = args.toString()
            val expiresAt = System.currentTimeMillis() + (10 * 60 * 1000L)
            val sourceVal = if (isVoiceInput) "voice" else "text"

            // CHỈ lưu DB khi KHÔNG phải voice input
            if (!isVoiceInput) {
                Log.i("ToolExecutor", "CONFIRM_REQUIRED via text: inserting ApprovalEntity for UI popup")
                val existing = withContext(ioDispatcher) {
                    db?.approvalDao()?.getPendingActive()?.any { it.toolName == name && it.details == details } ?: false
                }

                if (!existing) {
                    withContext(ioDispatcher) {
                        db?.approvalDao()?.insert(
                            ApprovalEntity(
                                toolName = name,
                                details = details,
                                expiresAt = expiresAt,
                                status = "PENDING",
                                source = sourceVal
                            )
                        )
                    }
                }
            } else {
                Log.i("ToolExecutor", "CONFIRM_REQUIRED via voice: skipping DB insert (prevent popup)")
            }

            val parsedGraphForPrompt = if (name == "create_workflow_graph") {
                runCatching { WorkflowGraph.fromJson(extractGraphJsonString(args)) }.getOrNull()
            } else null
            val nameArg = parsedGraphForPrompt?.name?.ifBlank { null }
                ?: args.optString("name", args.optString("title", "")).trim()
            val timeArg = parsedGraphForPrompt?.triggerValue?.ifBlank { null }
                ?: args.optString("time", args.optString("triggerTime", "08:00")).trim()
            val owner1Name = getOwnerTemplates().firstOrNull { it.id == 1 }?.name
            val addr = VoicePersona.resolveCapitalizedAddress(1, owner1Name)
            val promptMsg = when (name) {
                "forget_memory" -> "$addr, ngài có chắc chắn muốn xóa mục ghi nhớ '$keyArg' không?"
                "delete_todo" -> "$addr, ngài có chắc chắn muốn xóa việc cần làm '${args.optString("title")}' không?"
                "place_call" -> "$addr, ngài có chắc chắn muốn gọi tới số '${args.optString("phoneNumber")}' không?"
                "send_email" -> "$addr, ngài có chắc chắn muốn soạn email tới '${args.optString("to")}' không?"
                "create_event" -> "$addr, ngài có chắc chắn muốn tạo sự kiện '${args.optString("title")}' không?"
                "delete_calendar_event" -> "$addr, ngài có chắc chắn muốn hủy sự kiện '${args.optString("title")}' không?"
                "delete_note" -> "$addr, ngài có chắc chắn muốn xóa ghi chú '${args.optString("title").ifBlank { "#${args.optLong("note_id", -1L)}" }}' không?"
                "update_event" -> "$addr, ngài có chắc chắn muốn cập nhật sự kiện lịch #${args.optLong("event_id", -1L)} không?"
                "create_automation", "create_workflow", "create_workflow_graph" -> "$addr, ngài có chắc muốn tạo tự động hóa '$nameArg' vào lúc $timeArg không?"
                "delete_automation", "delete_workflow" -> "$addr, ngài có chắc muốn xóa tự động hóa '$nameArg' không?"
                else -> "$addr, thao tác này yêu cầu xác nhận từ ngài."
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
            "get_system_health" -> {
                val res = executeGetSystemHealth()
                logAction("get_system_health", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "list_improvement_proposals" -> {
                val statusArg = args.optString("status", "PENDING").trim()
                val res = executeListImprovementProposals(statusArg)
                logAction("list_improvement_proposals", statusArg, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "report_missing_capability" -> {
                val description = args.optString("description", "").trim()
                val suggestedName = args.optString("suggestedToolName", "missing_tool").trim()
                val res = executeReportMissingCapability(description, suggestedName)
                logAction("report_missing_capability", description, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "web_search" -> {
                val query = args.optString("query", "").trim()
                if (query.isEmpty()) {
                    val err = errorResult("Thiếu từ khóa tìm kiếm (query).")
                    logAction("web_search", "", riskCode, "ERROR", err.data.toString())
                    err
                } else {
                    val res = executeWebSearch(query)
                    logAction("web_search", query, riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                    res
                }
            }

            "knowledge_search" -> {
                val query = args.optString("query", "").trim()
                if (query.isEmpty()) {
                    val err = errorResult("Thiếu từ khóa tìm kiếm (query).")
                    logAction("knowledge_search", "", riskCode, "ERROR", err.data.toString())
                    err
                } else {
                    val res = executeKnowledgeSearch(query)
                    logAction("knowledge_search", query, riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                    res
                }
            }

            "execute_long_task" -> {
                val title = args.optString("title", "Tác vụ nghiên cứu ngầm").trim()
                val res = executeLongTask(title)
                logAction("execute_long_task", title, riskCode, "ALLOWED", res.data.toString())
                res
            }

            "read_notifications" -> {
                val res = executeReadNotifications()
                logAction("read_notifications", "", riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                res
            }

            "test_biometric_action" -> {
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("message", "Test biometric action executed")
                )
                logAction("test_biometric_action", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "delete_all_memories" -> {
                val count = withContext(ioDispatcher) {
                    val current = db?.memoryDao()?.getAll()?.size ?: 0
                    db?.memoryDao()?.deleteAll()
                    current
                }
                val msg = "Đã xóa toàn bộ $count mục trí nhớ của hệ thống."
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("deletedCount", count)
                        .put("message", msg)
                )
                logAction("delete_all_memories", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "wipe_data" -> {
                withContext(ioDispatcher) {
                    db?.clearAllTables()
                }
                val msg = "Đã xóa toàn bộ dữ liệu ứng dụng."
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("message", msg)
                )
                logAction("wipe_data", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "export_master_key" -> {
                val msg = "Khóa chính MASTER_KEY: [REDACTED_SECURE_KEY]"
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("message", msg)
                )
                logAction("export_master_key", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "read_health_summary" -> {
                val metric = args.optString("metric", "all").trim()
                val range = args.optString("range", "24h").trim()
                val res = executeReadHealthSummary(metric, range)
                logAction("read_health_summary", "metric=$metric, range=$range", riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                res
            }

            "create_automation", "create_workflow" -> {
                validateAutomationArgs(args)?.let { err ->
                    logAction(name, args.toString(), riskCode, "ERROR", err.data.toString())
                    return err
                }
                val nameArg = args.optString("name", args.optString("title", "Tự động hóa")).trim()
                    .ifBlank { "Tự động hóa" }
                val timeArg = args.optString("time", args.optString("triggerTime", "")).trim()
                val toolNameArg = args.optString("toolName", "web_search").trim()
                val rawToolArgsArg = args.optString("toolArgs", "{}").trim()
                val promptArg = args.optString("prompt", "").trim()
                if (SensitiveDataFilter.isSensitiveData(nameArg) ||
                    SensitiveDataFilter.isSensitiveData(promptArg) ||
                    SensitiveDataFilter.isSensitiveData(rawToolArgsArg)
                ) {
                    val err = errorResult("Không thể lưu tự động hóa chứa thông tin nhạy cảm (mật khẩu, mã OTP, thẻ tín dụng, API key).")
                    logAction(name, "[REDACTED_SENSITIVE]", riskCode, "DENY", err.data.toString())
                    return err
                }
                val effectivePrompt = if (promptArg.isNotEmpty()) promptArg else toolNameArg
                val normalizedToolArgs = normalizeAutomationToolArgs(
                    toolName = toolNameArg,
                    rawToolArgs = rawToolArgsArg,
                    fallbackName = nameArg,
                    fallbackTime = timeArg
                )
                val graphJsonArg = args.optString("graphJson", "").trim().takeIf { it.isNotEmpty() }
                val res = executeCreateWorkflow(nameArg, timeArg, effectivePrompt, toolNameArg, normalizedToolArgs, graphJsonArg)
                logAction(name, nameArg, riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                res
            }

            "create_workflow_graph" -> {
                validateWorkflowGraphArgs(args)?.let { err ->
                    logAction(name, args.toString(), riskCode, "ERROR", err.data.toString())
                    return err
                }
                val rawGraph = extractGraphJsonString(args)
                if (SensitiveDataFilter.isSensitiveData(rawGraph)) {
                    val err = errorResult("Không thể lưu tự động hóa chứa thông tin nhạy cảm (mật khẩu, mã OTP, thẻ tín dụng, API key).")
                    logAction(name, "[REDACTED_SENSITIVE]", riskCode, "DENY", err.data.toString())
                    return err
                }
                val res = executeCreateWorkflowGraph(rawGraph)
                logAction(name, res.data.optString("name", "WorkflowGraph"), riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                res
            }

            "list_automations", "list_workflows" -> {
                val res = executeListWorkflows()
                logAction(name, "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "delete_automation", "delete_workflow" -> {
                val nameOrId = args.optString("name", args.optString("id", "")).trim()
                if (nameOrId.isEmpty()) {
                    val err = errorResult("Thiếu tên hoặc ID tự động hóa cần xóa.")
                    logAction(name, "", riskCode, "ERROR", err.data.toString())
                    err
                } else {
                    val res = executeDeleteWorkflow(nameOrId)
                    logAction(name, nameOrId, riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                    res
                }
            }

            "create_proactive_rule" -> {
                val nameArg = args.optString("name", "Quy tắc tự động").trim().ifBlank { "Quy tắc tự động" }
                val eventTypeArg = args.optString("eventType", "BATTERY_LOW").trim()
                val conditionArg = args.optString("condition", "").trim()
                val actionSpeakTextArg = args.optString("actionSpeakText", "").trim()
                val cooldownArg = args.optInt("cooldownMinutes", 15)
                val quietStartArg = args.optInt("quietHoursStart", -1)
                val quietEndArg = args.optInt("quietHoursEnd", -1)

                val res = executeCreateProactiveRule(
                    name = nameArg,
                    eventType = eventTypeArg,
                    condition = conditionArg,
                    actionSpeakText = actionSpeakTextArg,
                    cooldownMinutes = cooldownArg,
                    quietHoursStart = quietStartArg,
                    quietHoursEnd = quietEndArg
                )
                logAction("create_proactive_rule", nameArg, riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                res
            }

            "list_proactive_rules" -> {
                val res = executeListProactiveRules()
                logAction("list_proactive_rules", "", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "delete_proactive_rule" -> {
                val nameOrId = args.optString("name", args.optString("id", "")).trim()
                val res = executeDeleteProactiveRule(nameOrId)
                logAction("delete_proactive_rule", nameOrId, riskCode, if (res.data.optBoolean("success", false)) "ALLOWED" else "ERROR", res.data.toString())
                res
            }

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
                    val err = errorResult("Xin lỗi quý khách, tính năng này cần xác thực chủ nhân.")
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

                val id = withContext(ioDispatcher) {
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
                val items = withContext(ioDispatcher) {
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

            "control_media" -> {
                executeControlMedia(args.optString("action").trim(), riskCode)
            }

            "bixby_system_action" -> {
                val action = args.optString("action").trim()
                val settingsPage = args.optString("settings_page").trim()
                val (ok, msg) = if (settingsPage.isNotBlank()) {
                    val ctx = context ?: return errorResult("Context không khả dụng.")
                    com.jarvis.mobile.bixby.BixbySystemActions.openDeepSettings(ctx, settingsPage)
                } else {
                    com.jarvis.mobile.bixby.BixbySystemActions.performGlobalAction(action)
                }
                ToolResult(JSONObject().put("ok", ok).put("success", ok).put("answer", msg).put("message", msg))
            }

            "set_channel_volume" -> {
                val ctx = context ?: return errorResult("Context không khả dụng.")
                val channel = args.optString("channel", "media")
                val percent = if (args.has("percent")) args.optInt("percent") else null
                val direction = args.optString("direction").ifBlank { null }
                val (ok, msg) = com.jarvis.mobile.bixby.BixbySystemActions.setChannelVolume(ctx, channel, percent, direction)
                ToolResult(JSONObject().put("ok", ok).put("success", ok).put("answer", msg).put("message", msg))
            }

            "read_screen_content" -> {
                val (ok, text) = com.jarvis.mobile.bixby.BixbySystemActions.dumpActiveScreenText()
                ToolResult(JSONObject().put("ok", ok).put("success", ok).put("content", text).put("answer", text))
            }

            "set_brightness" -> {
                val ctx = context ?: return errorResult("Context không khả dụng.")
                val percent = args.optInt("percent", 50)
                val (ok, msg) = com.jarvis.mobile.bixby.BixbySystemActions.setBrightness(ctx, percent)
                ToolResult(JSONObject().put("ok", ok).put("success", ok).put("answer", msg).put("message", msg))
            }

            "send_message" -> {
                val ctx = context ?: return errorResult("Context không khả dụng.")
                val app = args.optString("app", "sms")
                val recipient = args.optString("recipient", "").trim()
                val message = args.optString("message", "").trim()
                if (message.isBlank()) return errorResult("Thiếu nội dung tin nhắn cần gửi.")
                val (ok, msg) = com.jarvis.mobile.bixby.BixbySystemActions.sendMessageIntent(ctx, app, recipient, message)
                ToolResult(JSONObject().put("ok", ok).put("success", ok).put("answer", msg).put("message", msg))
            }

            "reply_notification" -> {
                val ctx = context ?: return errorResult("Context không khả dụng.")
                val sender = args.optString("sender").trim()
                val message = args.optString("message").trim()
                if (message.isBlank()) return errorResult("Thiếu nội dung tin nhắn cần trả lời.")
                val (ok, msg) = com.jarvis.mobile.service.JarvisNotificationListener.replyToNotification(ctx, sender, message)
                ToolResult(JSONObject().put("ok", ok).put("success", ok).put("answer", msg).put("message", msg))
            }

            "list_quick_commands" -> {
                val ctx = context ?: return errorResult("Context không khả dụng.")
                val routines = com.jarvis.mobile.bixby.BixbyQuickCommands.listAll(ctx)
                val summary = if (routines.isEmpty()) {
                    "Chưa có lệnh nhanh nào."
                } else {
                    routines.joinToString("; ") { "${it.name} (nói: \"${it.triggerPhrase}\", ${it.steps.size} bước)" }
                }
                ToolResult(JSONObject().put("ok", true).put("success", true).put("count", routines.size).put("answer", summary))
            }

            "run_quick_command" -> {
                val ctx = context ?: return errorResult("Context không khả dụng.")
                val query = args.optString("name", args.optString("phrase")).trim()
                val routine = com.jarvis.mobile.bixby.BixbyQuickCommands.findByNameOrPhrase(ctx, query)
                    ?: return errorResult("Không tìm thấy lệnh nhanh '$query'.")
                val outputs = mutableListOf<String>()
                for (step in routine.steps) {
                    val stepArgs = runCatching { JSONObject(step.argsJson) }.getOrDefault(JSONObject())
                    val r = execute(step.tool, stepArgs, isOwner = isOwner, isSessionApproved = true)
                    val ans = r.data.optString("answer", r.data.optString("message", ""))
                    if (ans.isNotBlank()) outputs.add(ans)
                }
                val summary = "Đã chạy lệnh nhanh '${routine.name}': " + outputs.joinToString(" · ")
                ToolResult(JSONObject().put("ok", true).put("success", true).put("answer", summary).put("message", summary))
            }

            "save_quick_command" -> {
                val ctx = context ?: return errorResult("Context không khả dụng.")
                val name = args.optString("name").trim()
                val phrase = args.optString("trigger_phrase", name).trim()
                val stepsArr = args.optJSONArray("steps") ?: org.json.JSONArray()
                val steps = (0 until stepsArr.length()).mapNotNull { i ->
                    val o = stepsArr.optJSONObject(i) ?: return@mapNotNull null
                    val t = o.optString("tool").trim()
                    if (t.isBlank()) null else com.jarvis.mobile.bixby.QuickCommandStep(t, o.optString("args", "{}"))
                }
                if (name.isBlank() || steps.isEmpty()) return errorResult("Cần tên lệnh nhanh và ít nhất 1 bước.")
                com.jarvis.mobile.bixby.BixbyQuickCommands.upsert(
                    ctx,
                    com.jarvis.mobile.bixby.QuickCommandRoutine(name, phrase, args.optString("condition_event", ""), steps)
                )
                val msg = "Đã lưu lệnh nhanh '$name' (nói: \"$phrase\", ${steps.size} bước)."
                ToolResult(JSONObject().put("ok", true).put("success", true).put("answer", msg).put("message", msg))
            }

            "delete_quick_command" -> {
                val ctx = context ?: return errorResult("Context không khả dụng.")
                val name = args.optString("name", args.optString("phrase")).trim()
                val ok = com.jarvis.mobile.bixby.BixbyQuickCommands.delete(ctx, name)
                val msg = if (ok) "Đã xóa lệnh nhanh '$name'." else "Không tìm thấy lệnh nhanh '$name'."
                ToolResult(JSONObject().put("ok", ok).put("success", ok).put("answer", msg).put("message", msg))
            }

            "open_app" -> {
                executeOpenApp(args, riskCode)
            }

            "open_and_search", "search_in_app" -> {
                executeOpenAndSearch(args, riskCode)
            }

            "run_automation", "automate_device" -> {
                executeRunAutomation(args, riskCode)
            }

            "send_email" -> {
                executeSendEmail(args, riskCode)
            }

            "toggle_setting" -> {
                executeToggleSetting(args, riskCode)
            }

            "set_timer" -> {
                executeSetTimer(args, riskCode)
            }

            "toggle_flashlight" -> {
                val enable = if (args.has("enable")) {
                    args.optBoolean("enable", true)
                } else {
                    when (args.optString("state", "toggle").lowercase()) {
                        "on", "enable", "bật" -> true
                        "off", "disable", "tắt" -> false
                        else -> true
                    }
                }
                Log.i(TAG, "Flashlight-Dedup: toggle_flashlight (deprecated) delegating to handleFlashlightToggle(enable=$enable)")
                val res = handleFlashlightToggle(enable)
                val ok = res.data.optBoolean("success", false)
                logAction("toggle_flashlight", args.toString(), riskCode, if (ok) "ALLOWED" else "ERROR", res.data.toString())
                res
            }

            "find_contact" -> {
                val contactName = args.optString("name").trim()
                if (contactName.isBlank()) {
                    val err = errorResult("Vui lòng cung cấp tên liên hệ cần tìm.")
                    logAction("find_contact", args.toString(), riskCode, "ERROR", err.data.toString())
                    return err
                }
                findContact(contactName, riskCode)
            }

            "place_call" -> {
                val phoneNumber = args.optString("phoneNumber").trim()
                if (phoneNumber.isBlank()) {
                    val err = errorResult("Vui lòng cung cấp số điện thoại cần gọi.")
                    logAction("place_call", args.toString(), riskCode, "ERROR", err.data.toString())
                    return err
                }
                placeCall(phoneNumber, riskCode)
            }

            "get_events" -> {
                val startTimeMs = args.optLong("startTimeMs", -1L)
                val endTimeMs = args.optLong("endTimeMs", -1L)
                if (startTimeMs <= 0L || endTimeMs <= 0L || endTimeMs < startTimeMs) {
                    val err = errorResult("Khoảng thời gian Unix Timestamp (ms) không hợp lệ.")
                    logAction("get_events", args.toString(), riskCode, "ERROR", err.data.toString())
                    return err
                }
                getEvents(startTimeMs, endTimeMs, riskCode)
            }

            "create_event" -> {
                val title = args.optString("title").trim()
                val startTimeMs = args.optLong("startTimeMs", -1L)
                val endTimeMs = args.optLong("endTimeMs", -1L)
                if (title.isBlank() || startTimeMs <= 0L || endTimeMs <= 0L || endTimeMs < startTimeMs) {
                    val err = errorResult("Thông tin tiêu đề hoặc thời gian sự kiện không hợp lệ.")
                    logAction("create_event", args.toString(), riskCode, "ERROR", err.data.toString())
                    return err
                }
                createEvent(title, startTimeMs, endTimeMs, riskCode)
            }

            "delete_calendar_event" -> {
                val title = args.optString("title").trim()
                val startTimeMs = args.optLong("startTimeMs", -1L)
                if (title.isBlank() && startTimeMs <= 0L) {
                    val err = errorResult("Vui lòng cung cấp tiêu đề hoặc thời gian sự kiện cần hủy.")
                    logAction("delete_calendar_event", args.toString(), riskCode, "REJECTED", err.data.toString())
                    return err
                }
                deleteCalendarEvent(title, startTimeMs, riskCode)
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
                    withContext(ioDispatcher) {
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

                val id = withContext(ioDispatcher) {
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
                val pendingList = withContext(ioDispatcher) {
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
                withContext(ioDispatcher) {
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

                val res = try {
                    var deletedCount = 0
                    if (db != null) {
                        withContext(ioDispatcher) {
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

                    if (deletedCount > 0) {
                        ToolResult(
                            JSONObject()
                                .put("success", true)
                                .put("deletedCount", deletedCount)
                                .put("title", title)
                                .put("message", "Đã xóa việc cần làm khỏi danh sách.")
                        )
                    } else {
                        errorResult("Không tìm thấy việc cần làm để xóa.")
                    }
                } catch (e: Exception) {
                    errorResult("Lỗi khi xóa việc cần làm: ${e.message}")
                }

                logAction("delete_todo", "id=$idLong, title=$title", riskCode, "ALLOWED", res.data.toString())
                res
            }

            "set_reminder" -> {
                val title = args.optString("title").ifBlank { args.optString("label").ifBlank { "Nhắc nhở J.A.R.V.I.S" } }.trim()
                val timeStr = args.optString("timeIso")
                    .ifBlank { args.optString("time") }
                    .ifBlank { args.optString("reminderTime") }
                    .ifBlank { args.optString("triggerTime") }
                    .ifBlank { args.optString("timeStr") }
                    .ifBlank { args.optString("timeString") }
                val minutesOffset = args.optLong("minutesOffset", 0L)
                val explicitHour = if (args.has("hour")) args.optInt("hour", -1) else -1
                val explicitMinute = if (args.has("minute")) args.optInt("minute", -1) else -1

                val scheduler = ReminderScheduler(context, clock)
                val parsedEpoch = scheduler.parseTargetTime(
                    timeInput = timeStr,
                    minutesOffset = minutesOffset,
                    explicitHour = explicitHour,
                    explicitMinute = explicitMinute
                )

                val targetEpoch = parsedEpoch ?: run {
                    Log.w("ToolExecutor", "set_reminder missing/invalid time ('$timeStr'); falling back to current time + 1 minute.")
                    clock.millis() + 60_000L
                }

                val insertedId = withContext(ioDispatcher) {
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
                ) ?: run {
                    Log.w("ToolExecutor", "set_alarm missing/invalid time ('$timeStr'); auto-assigning current time + 1 minute.")
                    clock.millis() + 60_000L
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

                val insertedId = withContext(ioDispatcher) {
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
                val pending = withContext(ioDispatcher) {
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
                val title = args.optString("title").trim().takeIf { it.isNotBlank() }
                val timeMs = args.optLong("timeMs", -1L).takeIf { it > 0L }

                val res = try {
                    var cancelledItem: ReminderEntity? = null
                    withContext(ioDispatcher) {
                        val pendingList = db?.reminderDao()?.getPending().orEmpty()
                        val match = when {
                            idLong > 0L -> pendingList.firstOrNull { it.id == idLong }
                            timeMs != null && title != null -> {
                                val toleranceMs = 5 * 60_000L
                                pendingList
                                    .filter {
                                        kotlin.math.abs(it.targetEpochMillis - timeMs) <= toleranceMs &&
                                            it.title.contains(title, ignoreCase = true)
                                    }
                                    .minByOrNull { kotlin.math.abs(it.targetEpochMillis - timeMs) }
                                    ?: pendingList
                                        .filter { kotlin.math.abs(it.targetEpochMillis - timeMs) <= toleranceMs }
                                        .minByOrNull { kotlin.math.abs(it.targetEpochMillis - timeMs) }
                                    ?: pendingList.firstOrNull { it.title.contains(title, ignoreCase = true) }
                            }
                            timeMs != null -> {
                                val toleranceMs = 5 * 60_000L
                                pendingList
                                    .filter { kotlin.math.abs(it.targetEpochMillis - timeMs) <= toleranceMs }
                                    .minByOrNull { kotlin.math.abs(it.targetEpochMillis - timeMs) }
                            }
                            title != null -> {
                                pendingList.firstOrNull { it.title.contains(title, ignoreCase = true) }
                            }
                            else -> null
                        }

                        if (match != null) {
                            ReminderScheduler(context, clock).cancelReminder(match.id)
                            db?.reminderDao()?.deleteById(match.id)
                            cancelledItem = match
                        }
                    }

                    val item = cancelledItem
                    if (item != null) {
                        ToolResult(
                            JSONObject()
                                .put("success", true)
                                .put("id", item.id)
                                .put("title", item.title)
                                .put("targetEpochMillis", item.targetEpochMillis)
                                .put("message", "Đã hủy '${item.title}' thành công.")
                        )
                    } else {
                        errorResult("Không tìm thấy nhắc việc hoặc báo thức phù hợp để hủy.")
                    }
                } catch (e: Exception) {
                    errorResult("Lỗi khi hủy nhắc việc/báo thức: ${e.message}")
                }

                logAction(
                    "cancel_reminder",
                    "id=$idLong, title=${title.orEmpty()}, timeMs=${timeMs ?: -1L}",
                    riskCode,
                    "ALLOWED",
                    res.data.toString()
                )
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

                val noteId = withContext(ioDispatcher) {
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
                val notesList = withContext(ioDispatcher) {
                    db?.noteDao()?.getAll()?.first()?.map {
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

            "delete_note" -> {
                executeDeleteNote(args, riskCode)
            }

            "update_note" -> {
                executeUpdateNote(args, riskCode)
            }

            "update_event" -> {
                executeUpdateEvent(args, riskCode)
            }

            "remember" -> executeRemember(args, riskCode, isOwner, isSessionApproved)

            "recall" -> executeRecall(args, riskCode, isOwner)

            "recall_by_type" -> executeRecallByType(args, riskCode, isOwner)

            "set_voice" -> {
                val speed = args.optDouble("speed", 1.0)
                val pitch = args.optDouble("pitch", 1.0)
                val nameArg = args.optString("name", "Mặc định").ifBlank { "Mặc định" }

                val speedFloat = speed.toFloat().coerceIn(0.5f, 2.0f)
                val pitchFloat = pitch.toFloat().coerceIn(0.5f, 2.0f)

                withContext(ioDispatcher) {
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

            "forget_memory" -> executeForgetMemory(args, riskCode, isOwner)

            else -> {
                errorResult("Tool không được cấp quyền thực thi.")
            }
        }
    }

    private suspend fun executeRemember(
        args: JSONObject,
        riskCode: Int,
        isOwner: Boolean,
        isSessionApproved: Boolean
    ): ToolResult {
        if (db == null) {
            Log.e("ToolExecutor", "CRITICAL: remember called with NULL db!")
            return errorResult("Database not initialized", code = "database_not_initialized", retryable = true)
        }
        val ownerId = currentExecutionOwnerId
        if (!isOwner || ownerId == null) {
            val err = errorResult(
                "Xin lỗi quý khách, tính năng này cần xác thực chủ nhân và danh tính owner.",
                code = "needs_owner_auth"
            )
            logAction("remember", "", riskCode, "REJECTED", err.data.toString())
            return err
        }
        val rawKey = args.optString("key").trim()
        val key = ownerMemoryKey(ownerId, rawKey)
        val value = args.optString("value").trim()
        val rawType = args.optString("type", "fact").ifBlank { "fact" }
        val type = MemoryType.fromValue(rawType).value
        val happenedAt = if (args.has("happenedAt") && !args.isNull("happenedAt")) args.optLong("happenedAt") else null
        val effectiveSource = "user_stated"
        val effectiveTier = "core"
        val effectiveConfidence = 0.9f
        val importance = args.optDouble("importance", 0.5).toFloat().coerceIn(0f, 1f)
        val rawProvenance = args.optString("provenance").trim()
        val rawProvenanceDetail = args.optString("provenanceDetail").trim()
        val (effectiveProvenance, effectiveProvenanceDetail) = when {
            rawProvenance.isNotBlank() -> rawProvenance to rawProvenanceDetail
            lastWebSearchUrl.isNotBlank() ->
                MemoryProvenance.WEB.value to rawProvenanceDetail.ifBlank { lastWebSearchUrl }
            args.optString("source") == "inferred" -> MemoryProvenance.INFERRED.value to rawProvenanceDetail
            else -> MemoryProvenance.USER_STATED.value to rawProvenanceDetail
        }
        if (rawKey.isBlank() || value.isBlank()) {
            val err = errorResult("Khóa (key) và giá trị (value) ghi nhớ không được trống.")
            logAction("remember", "$rawKey -> $value", riskCode, "REJECTED", err.data.toString())
            return err
        }
        if (SensitiveDataFilter.isSensitiveData(rawKey) || SensitiveDataFilter.isSensitiveData(value)) {
            val err = errorResult("Không thể ghi nhớ thông tin nhạy cảm (mật khẩu/thẻ/mã OTP) để đảm bảo an toàn.")
            logAction("remember", "[REDACTED_SENSITIVE]", riskCode, "REJECTED", err.data.toString())
            return err
        }
        try {
            val existing = withContext(ioDispatcher) { db.memoryDao().getByKey(key) }
            if (existing != null && !isSessionApproved) {
                val details = args.toString()
                val expiresAt = System.currentTimeMillis() + (10 * 60 * 1000L)
                val existingPending = withContext(ioDispatcher) {
                    db.approvalDao().getPendingActive().any { it.toolName == "remember" && it.details == details }
                }
                if (!existingPending) {
                    withContext(ioDispatcher) {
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
                        .put("message", "Cần xác nhận từ chủ nhân: Khóa '$rawKey' đã tồn tại trong trí nhớ. Bạn có chắc chắn muốn ghi đè nội dung mới không?")
                )
                logAction("remember", details, riskCode, "CONFIRM_REQUIRED", res.data.toString())
                return res
            }
            withContext(ioDispatcher) {
                db.withTransaction {
                    if (existing != null) {
                        val histKey = "$key@${existing.updatedAt}"
                        db.memoryDao().upsert(
                            existing.copy(key = histKey, supersededBy = key, updatedAt = existing.updatedAt)
                        )
                        db.memoryDao().upsert(
                            MemoryEntity(
                                key = key,
                                value = value,
                                type = type,
                                confidence = effectiveConfidence,
                                source = effectiveSource,
                                tier = existing.tier,
                                importance = existing.importance,
                                supersededBy = "",
                                provenance = effectiveProvenance,
                                provenanceDetail = effectiveProvenanceDetail,
                                updatedAt = System.currentTimeMillis(),
                                happenedAt = happenedAt,
                                ownerId = ownerId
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
                                provenance = effectiveProvenance,
                                provenanceDetail = effectiveProvenanceDetail,
                                updatedAt = System.currentTimeMillis(),
                                happenedAt = happenedAt,
                                ownerId = ownerId
                            )
                        )
                        db.memoryEventDao().insert(
                            MemoryEventEntity(memoryKey = key, action = "INSERT", reason = "Thêm trí nhớ mới")
                        )
                    }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e("ToolExecutor", "remember failed while reading or writing memory (key=$rawKey)", e)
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
                .put("key", rawKey)
                .put("value", value)
                .put("type", type)
                .put("source", effectiveSource)
                .put("tier", effectiveTier)
                .put("message", "Đã ghi nhớ thông tin thành công.")
        )
        logAction("remember", rawKey, riskCode, "ALLOWED", res.data.toString())
        return res
    }

    private suspend fun executeRecall(args: JSONObject, riskCode: Int, isOwner: Boolean): ToolResult {
        val query = args.optString("query").trim()
        val includeHistory = args.optBoolean("include_history", false)
        val ownerId = currentExecutionOwnerId
        if (!isOwner || ownerId == null) {
            val err = errorResult(
                "Cần xác thực chủ nhân và danh tính owner để truy hồi trí nhớ.",
                code = "needs_owner_auth"
            )
            logAction("recall", query, riskCode, "REJECTED", err.data.toString())
            return err
        }
        val results = withContext(ioDispatcher) {
            val sanitized = sanitizeFtsQuery(query)
            val mems = if (sanitized.isNotBlank() && db != null) {
                try {
                    db.memoryDao().searchFtsWithHistoryForOwner(sanitized, ownerId, includeHistory)
                } catch (_: Exception) {
                    db.memoryDao().searchWithHistoryForOwner(query, ownerId, includeHistory)
                }
            } else {
                db?.memoryDao()?.searchWithHistoryForOwner(query, ownerId, includeHistory) ?: emptyList()
            }
            mems.take(10).map {
                JSONObject()
                    .put("key", displayMemoryKey(it.key))
                    .put("value", it.value)
                    .put("type", it.type)
                    .put("confidence", it.confidence.toDouble())
                    .put("source", it.source)
                    .put("tier", it.tier)
                    .put("supersededBy", displayMemoryKey(it.supersededBy))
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
        return res
    }

    private suspend fun executeRecallByType(args: JSONObject, riskCode: Int, isOwner: Boolean): ToolResult {
        val query = args.optString("query").trim()
        val rawType = args.optString("type").trim()
        val type = if (rawType.isNotBlank()) MemoryType.fromValue(rawType) else null
        val ownerId = currentExecutionOwnerId
        if (!isOwner || ownerId == null) {
            val err = errorResult(
                "Cần xác thực chủ nhân và danh tính owner để truy hồi trí nhớ.",
                code = "needs_owner_auth"
            )
            logAction("recall_by_type", "$query [$rawType]", riskCode, "REJECTED", err.data.toString())
            return err
        }
        val results = withContext(ioDispatcher) {
            if (db == null) emptyList()
            else db.memoryDao().searchByTypeForOwner(query, type?.value, ownerId)
        }
        val array = JSONArray()
        results.forEach { m ->
            array.put(
                JSONObject()
                    .put("key", displayMemoryKey(m.key))
                    .put("value", m.value)
                    .put("type", m.type)
                    .put("confidence", m.confidence.toDouble())
                    .put("source", m.source)
                    .put("provenance", m.provenance)
                    .put("happenedAt", m.happenedAt)
                    .put("updatedAt", m.updatedAt)
            )
        }
        val res = ToolResult(
            JSONObject()
                .put("success", true)
                .put("query", query)
                .put("type", type?.value ?: "all")
                .put("count", array.length())
                .put("memories", array)
                .put(
                    "message",
                    if (array.length() == 0) "Không tìm thấy trí nhớ nào thuộc loại ${type?.value ?: "tất cả"} phù hợp với '$query'."
                    else "Tìm thấy ${array.length()} trí nhớ."
                )
        )
        logAction("recall_by_type", "$query [$rawType]", riskCode, "ALLOWED", res.data.toString())
        return res
    }

    private suspend fun executeForgetMemory(args: JSONObject, riskCode: Int, isOwner: Boolean): ToolResult {
        val rawKey = args.optString("key").trim()
        val ownerId = currentExecutionOwnerId
        if (!isOwner || ownerId == null) {
            val err = errorResult(
                "Cần xác thực chủ nhân và danh tính owner để xóa trí nhớ.",
                code = "needs_owner_auth"
            )
            logAction("forget_memory", rawKey, riskCode, "REJECTED", err.data.toString())
            return err
        }
        val key = ownerMemoryKey(ownerId, rawKey)
        val deletedCount = withContext(ioDispatcher) {
            db?.memoryEventDao()?.insert(
                MemoryEventEntity(memoryKey = key, action = "DELETE", reason = "Đã xóa theo yêu cầu chủ nhân")
            )
            db?.memoryDao()?.deleteByKey(key) ?: 0
        }
        val res = if (deletedCount > 0) {
            pendingSessionConfirmations.removeAll { it == rawKey || it.startsWith("$rawKey:") }
            onMemoryChanged?.invoke()
            ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("key", rawKey)
                    .put("message", "Đã xóa thành công thông tin khỏi trí nhớ.")
            )
        } else {
            errorResult("Không tìm thấy thông tin để xóa.")
        }
        logAction("forget_memory", rawKey, riskCode, "ALLOWED", res.data.toString())
        return res
    }

    suspend fun executeLatestPendingApproval(speakerScore: Float = 1.0f, isOwner: Boolean = false): ToolResult? {
        val latest = withContext(ioDispatcher) {
            val active = db?.approvalDao()?.getPendingActive() ?: emptyList()
            active.firstOrNull { it.source == "voice" } ?: active.firstOrNull()
        } ?: return null
        return executeApproved(latest.id, speakerScore, isOwner)
    }

    suspend fun rejectLatestPendingApproval() {
        val latest = withContext(ioDispatcher) {
            db?.approvalDao()?.getPendingActive()?.firstOrNull()
        } ?: return
        rejectApproval(latest.id)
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
            withContext(ioDispatcher) {
                val actualUserId = if (currentExecutionIsOwner) "owner" else "unknown"
                val isPersonal = policyEngine.isPersonalDataTool(action) || action == "get_current_location"
                var safeDetails = if (isPersonal) "[REDACTED_PERSONAL_DATA]" else details
                var safeResult = if (isPersonal) "[REDACTED_PERSONAL_DATA]" else result

                if (SensitiveDataFilter.isSensitiveData(safeDetails)) {
                    safeDetails = "[REDACTED_SENSITIVE]"
                }
                if (SensitiveDataFilter.isSensitiveData(safeResult)) {
                    safeResult = "[REDACTED_SENSITIVE]"
                }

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

    private suspend fun findContact(name: String, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để truy cập danh bạ.")
            logAction("find_contact", name, riskCode, "ERROR", err.data.toString())
            return err
        }

        val hasPermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            val err = errorResult("Tôi không có quyền đọc danh bạ, ngài vui lòng cấp quyền trong Cài đặt.")
            logAction("find_contact", name, riskCode, "ERROR", err.data.toString())
            return err
        }

        val contacts = withContext(ioDispatcher) {
            val results = mutableListOf<Pair<String, String>>()
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"
            val selectionArgs = arrayOf("%$name%", "%$name%")
            val sortOrder = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"

            runCatching {
                ctx.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    while (cursor.moveToNext() && results.size < 5) {
                        val displayName = if (nameIndex >= 0) cursor.getString(nameIndex).orEmpty().trim() else ""
                        val number = if (numberIndex >= 0) cursor.getString(numberIndex).orEmpty().trim() else ""
                        if (displayName.isNotEmpty() && number.isNotEmpty()) {
                            results.add(displayName to number)
                        }
                    }
                }
            }.onFailure { e ->
                Log.e(TAG, "find_contact query='$name' error=${e.message}", e)
            }
            results
        }

        Log.i(TAG, "find_contact query='$name' rows=${contacts.size}")

        if (contacts.isEmpty()) {
            val err = errorResult("Không tìm thấy liên hệ nào phù hợp với '$name'.")
            logAction("find_contact", name, riskCode, "ERROR", err.data.toString())
            return err
        }

        val contactsJson = JSONArray()
        contacts.forEach { (displayName, number) ->
            contactsJson.put(
                JSONObject()
                    .put("name", displayName)
                    .put("phoneNumber", number)
            )
        }
        val summary = contacts.joinToString("; ") { "${it.first}: ${it.second}" }
        val res = ToolResult(
            JSONObject()
                .put("success", true)
                .put("contacts", contactsJson)
                .put("message", "Tìm thấy ${contacts.size} liên hệ: $summary")
        )
        logAction("find_contact", name, riskCode, "ALLOWED", res.data.toString())
        return res
    }



    private suspend fun placeCall(phoneNumber: String, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để thực hiện cuộc gọi.")
            logAction("place_call", phoneNumber, riskCode, "ERROR", err.data.toString())
            return err
        }

        val hasPermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            val err = errorResult("Chưa được cấp quyền gọi điện (CALL_PHONE). Vui lòng cấp quyền cho ứng dụng.")
            logAction("place_call", phoneNumber, riskCode, "ERROR", err.data.toString())
            return err
        }

        // Route Bluetooth SCO audio for telephony call if headset connected
        try {
            AudioRouteManager.getInstance(ctx).applyForState(AudioRouteState.CALL)
            Log.i(TAG, "placeCall: AudioRouteManager.applyForState(CALL)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to set bluetooth communication device for call: ${e.message}")
        }

        // Try TelecomManager.placeCall first
        try {
            val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (tm != null) {
                tm.placeCall(Uri.parse("tel:$phoneNumber"), Bundle())
                Log.i(TAG, "placeCall via TelecomManager succeeded for $phoneNumber")
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("phoneNumber", phoneNumber)
                        .put("via_telecom_manager", true)
                        .put("message", "Đang thực hiện cuộc gọi tới $phoneNumber.")
                )
                logAction("place_call", phoneNumber, riskCode, "ALLOWED", res.data.toString())
                return res
            }
        } catch (e: Exception) {
            Log.w(TAG, "TelecomManager.placeCall failed, falling back to FSI notification: ${e.message}")
        }

        return try {
            val callIntent = Intent(Intent.ACTION_CALL).apply {
                data = Uri.parse("tel:$phoneNumber")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pendingIntent = PendingIntent.getActivity(
                ctx,
                phoneNumber.hashCode(),
                callIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CALL_CHANNEL_ID,
                    "J.A.R.V.I.S Call Triggers",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Thông báo thực hiện cuộc gọi từ J.A.R.V.I.S"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm?.createNotificationChannel(channel)
            }

            val canUseFsi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                nm?.canUseFullScreenIntent() == true
            } else {
                true
            }

            if (!canUseFsi) {
                Log.w(TAG, "canUseFullScreenIntent() is false. FULL_SCREEN_INTENT permission denied on Android 14+.")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val defaultChannel = NotificationChannel(
                        "jarvis_default_channel",
                        "Hệ thống J.A.R.V.I.S",
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                    nm?.createNotificationChannel(defaultChannel)
                }

                val guideIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                        data = Uri.parse("package:${ctx.packageName}")
                    }
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${ctx.packageName}")
                    }
                }
                val guidePendingIntent = PendingIntent.getActivity(
                    ctx,
                    1001,
                    guideIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )

                val guideBuilder = NotificationCompat.Builder(ctx, "jarvis_default_channel")
                    .setSmallIcon(R.drawable.ic_menu_call)
                    .setContentTitle("Yêu cầu quyền màn hình khóa")
                    .setContentText("Cấp quyền Full-screen Intent để JARVIS tự mở màn hình gọi")
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(guidePendingIntent)
                    .setAutoCancel(true)

                nm?.notify(3001, guideBuilder.build())
            }

            val builder = NotificationCompat.Builder(ctx, CALL_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_menu_call)
                .setContentTitle("Cuộc gọi đến")
                .setContentText("Đang thực hiện cuộc gọi tới $phoneNumber")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)

            if (canUseFsi) {
                builder.setFullScreenIntent(pendingIntent, true)
            }

            val notifId = CALL_NOTIFICATION_ID_BASE + (phoneNumber.hashCode() and 0x0FFF)
            NotificationManagerCompat.from(ctx).notify(notifId, builder.build())
            Log.i(TAG, "placeCall: posted full-screen notification (canUseFsi=$canUseFsi)")

            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("phoneNumber", phoneNumber)
                    .put("via_full_screen_intent", true)
                    .put("message", "Đang thực hiện cuộc gọi tới $phoneNumber.")
            )
            logAction("place_call", phoneNumber, riskCode, "ALLOWED", res.data.toString())
            res
        } catch (e: SecurityException) {
            val err = errorResult("Không có quyền thực hiện cuộc gọi: ${e.message}")
            logAction("place_call", phoneNumber, riskCode, "ERROR", err.data.toString())
            err
        } catch (e: Exception) {
            val err = errorResult("Lỗi khi thực hiện cuộc gọi: ${e.message}")
            logAction("place_call", phoneNumber, riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private suspend fun getEvents(startTimeMs: Long, endTimeMs: Long, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để truy cập lịch.")
            logAction("get_events", "$startTimeMs-$endTimeMs", riskCode, "ERROR", err.data.toString())
            return err
        }

        val hasPermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            val err = errorResult("Chưa được cấp quyền đọc Lịch (READ_CALENDAR). Vui lòng cấp quyền cho ứng dụng.")
            logAction("get_events", "$startTimeMs-$endTimeMs", riskCode, "ERROR", err.data.toString())
            return err
        }

        return try {
            val events = withContext(ioDispatcher) {
                val results = mutableListOf<Pair<String, Long>>()
                val projection = arrayOf(
                    CalendarContract.Events.TITLE,
                    CalendarContract.Events.DTSTART
                )
                val selection =
                    "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
                val selectionArgs = arrayOf(startTimeMs.toString(), endTimeMs.toString())
                val sortOrder = "${CalendarContract.Events.DTSTART} ASC"

                ctx.contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val titleIndex = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                    val dtStartIndex = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
                    while (cursor.moveToNext() && results.size < 5) {
                        val eventTitle = if (titleIndex >= 0) {
                            cursor.getString(titleIndex).orEmpty().trim().ifBlank { "Không có tiêu đề" }
                        } else {
                            "Không có tiêu đề"
                        }
                        val dtStart = if (dtStartIndex >= 0) cursor.getLong(dtStartIndex) else 0L
                        if (dtStart > 0L) {
                            results.add(eventTitle to dtStart)
                        }
                    }
                }
                results
            }

            if (events.isEmpty()) {
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("events", JSONArray())
                        .put("message", "Không có lịch hẹn nào trong thời gian này")
                )
                logAction("get_events", "$startTimeMs-$endTimeMs", riskCode, "ALLOWED", res.data.toString())
                return res
            }

            val formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
                .withZone(ZoneId.of("Asia/Ho_Chi_Minh"))
            val eventsJson = JSONArray()
            val formattedList = events.map { (eventTitle, dtStart) ->
                val timeStr = formatter.format(Instant.ofEpochMilli(dtStart))
                eventsJson.put(
                    JSONObject()
                        .put("title", eventTitle)
                        .put("startTime", timeStr)
                        .put("startTimeMs", dtStart)
                )
                "$eventTitle - $timeStr"
            }

            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("events", eventsJson)
                    .put("message", formattedList.joinToString("\n"))
            )
            logAction("get_events", "$startTimeMs-$endTimeMs", riskCode, "ALLOWED", res.data.toString())
            res
        } catch (e: SecurityException) {
            val err = errorResult("Chưa được cấp quyền đọc Lịch (READ_CALENDAR): ${e.message}")
            logAction("get_events", "$startTimeMs-$endTimeMs", riskCode, "ERROR", err.data.toString())
            err
        } catch (e: Exception) {
            val err = errorResult("Lỗi khi đọc lịch hẹn: ${e.message}")
            logAction("get_events", "$startTimeMs-$endTimeMs", riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private suspend fun createEvent(
        title: String,
        startTimeMs: Long,
        endTimeMs: Long,
        riskCode: Int
    ): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để tạo sự kiện lịch.")
            logAction("create_event", title, riskCode, "ERROR", err.data.toString())
            return err
        }

        val hasReadPermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        val hasWritePermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.WRITE_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasReadPermission || !hasWritePermission) {
            val err = errorResult("Chưa được cấp quyền đọc/ghi Lịch (READ_CALENDAR, WRITE_CALENDAR). Vui lòng cấp quyền cho ứng dụng.")
            logAction("create_event", title, riskCode, "ERROR", err.data.toString())
            return err
        }

        return try {
            val calendarId = withContext(ioDispatcher) {
                var selectedId: Long? = null
                val projection = arrayOf(
                    CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.IS_PRIMARY
                )
                val selection =
                    "${CalendarContract.Calendars.VISIBLE} = 1 AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
                val selectionArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
                val sortOrder = "${CalendarContract.Calendars.IS_PRIMARY} DESC, ${CalendarContract.Calendars._ID} ASC"

                ctx.contentResolver.query(
                    CalendarContract.Calendars.CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder
                )?.use { cursor ->
                    val idIndex = cursor.getColumnIndex(CalendarContract.Calendars._ID)
                    if (cursor.moveToFirst() && idIndex >= 0) {
                        selectedId = cursor.getLong(idIndex)
                    }
                }
                selectedId
            }

            if (calendarId == null) {
                val err = errorResult("Không tìm thấy lịch khả dụng để ghi sự kiện.")
                logAction("create_event", title, riskCode, "ERROR", err.data.toString())
                return err
            }

            val insertedUri = withContext(ioDispatcher) {
                val values = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calendarId)
                    put(CalendarContract.Events.TITLE, title)
                    put(CalendarContract.Events.DTSTART, startTimeMs)
                    put(CalendarContract.Events.DTEND, endTimeMs)
                    put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                }
                ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            }

            if (insertedUri == null) {
                val err = errorResult("Không thể lưu sự kiện '$title' vào lịch.")
                logAction("create_event", title, riskCode, "ERROR", err.data.toString())
                return err
            }

            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("eventUri", insertedUri.toString())
                    .put("calendarId", calendarId)
                    .put("title", title)
                    .put("startTimeMs", startTimeMs)
                    .put("endTimeMs", endTimeMs)
                    .put("message", "Đã tạo sự kiện '$title' vào lịch thành công.")
            )
            logAction("create_event", title, riskCode, "ALLOWED", res.data.toString())
            res
        } catch (e: SecurityException) {
            val err = errorResult("Chưa được cấp quyền Lịch (READ_CALENDAR / WRITE_CALENDAR): ${e.message}")
            logAction("create_event", title, riskCode, "ERROR", err.data.toString())
            err
        } catch (e: Exception) {
            val err = errorResult("Lỗi khi tạo sự kiện lịch: ${e.message}")
            logAction("create_event", title, riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private suspend fun deleteCalendarEvent(
        title: String,
        startTimeMs: Long,
        riskCode: Int
    ): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để hủy sự kiện lịch.")
            logAction("delete_calendar_event", title, riskCode, "ERROR", err.data.toString())
            return err
        }

        val hasReadPermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        val hasWritePermission = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.WRITE_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasReadPermission || !hasWritePermission) {
            val err = errorResult("Chưa được cấp quyền đọc/ghi Lịch (READ_CALENDAR, WRITE_CALENDAR). Vui lòng cấp quyền cho ứng dụng.")
            logAction("delete_calendar_event", title, riskCode, "ERROR", err.data.toString())
            return err
        }

        return try {
            val deletedEvent: Pair<Long, String>? = withContext(ioDispatcher) {
                val projection = arrayOf(
                    CalendarContract.Events._ID,
                    CalendarContract.Events.TITLE,
                    CalendarContract.Events.DTSTART
                )
                val selectionParts = mutableListOf("${CalendarContract.Events.DELETED} != 1")
                val selectionArgs = mutableListOf<String>()
                if (title.isNotBlank()) {
                    selectionParts.add("${CalendarContract.Events.TITLE} LIKE ?")
                    selectionArgs.add("%$title%")
                }
                if (startTimeMs > 0L) {
                    val windowMs = 15 * 60_000L
                    selectionParts.add("${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?")
                    selectionArgs.add((startTimeMs - windowMs).toString())
                    selectionArgs.add((startTimeMs + windowMs).toString())
                }

                var matchedId: Long? = null
                var matchedTitle: String? = null
                ctx.contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    projection,
                    selectionParts.joinToString(" AND "),
                    selectionArgs.toTypedArray(),
                    "${CalendarContract.Events.DTSTART} ASC"
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(CalendarContract.Events._ID)
                    val titleIdx = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                    if (cursor.moveToFirst() && idIdx >= 0) {
                        matchedId = cursor.getLong(idIdx)
                        matchedTitle = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty() else title
                    }
                }

                if (matchedId != null) {
                    val deleteUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, matchedId)
                    val rows = ctx.contentResolver.delete(deleteUri, null, null)
                    if (rows > 0) Pair(matchedId, matchedTitle.orEmpty().ifBlank { title }) else null
                } else {
                    null
                }
            }

            if (deletedEvent == null) {
                val err = errorResult("Không tìm thấy sự kiện lịch phù hợp để hủy.")
                logAction("delete_calendar_event", "title=$title, startTimeMs=$startTimeMs", riskCode, "ERROR", err.data.toString())
                return err
            }

            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("eventId", deletedEvent.first)
                    .put("title", deletedEvent.second)
                    .put("message", "Đã hủy sự kiện '${deletedEvent.second}' khỏi lịch thành công.")
            )
            logAction("delete_calendar_event", deletedEvent.second, riskCode, "ALLOWED", res.data.toString())
            res
        } catch (e: SecurityException) {
            val err = errorResult("Chưa được cấp quyền Lịch (READ_CALENDAR / WRITE_CALENDAR): ${e.message}")
            logAction("delete_calendar_event", title, riskCode, "ERROR", err.data.toString())
            err
        } catch (e: Exception) {
            val err = errorResult("Lỗi khi hủy sự kiện lịch: ${e.message}")
            logAction("delete_calendar_event", title, riskCode, "ERROR", err.data.toString())
            err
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
        isOwner: Boolean = false,
        ownerId: Int? = null,
        ownerVerifiedAtElapsedMs: Long = 0L
    ): ToolResult {
        val approval = withContext(ioDispatcher) {
            db?.approvalDao()?.getById(approvalId)
        } ?: return errorResult("Không tìm thấy yêu cầu phê duyệt #$approvalId.")

        if (approval.status != "PENDING") {
            return errorResult("Yêu cầu #$approvalId đã ở trạng thái ${approval.status}.")
        }
        if (approval.expiresAt <= System.currentTimeMillis()) {
            withContext(ioDispatcher) { db?.approvalDao()?.updateStatus(approvalId, "EXPIRED") }
            return errorResult("Yêu cầu #$approvalId đã hết hạn.")
        }

        val parsedArgs = try {
            JSONObject(approval.details)
        } catch (_: Exception) {
            JSONObject()
        }

        val claimed = withContext(ioDispatcher) {
            db?.approvalDao()?.claimPending(approvalId) ?: 0
        }
        if (claimed != 1) {
            return errorResult("Yêu cầu #$approvalId đã được xử lý hoặc đã hết hạn.")
        }

        addSessionConfirmation(approval.toolName, parsedArgs)

        return execute(
            name = approval.toolName,
            args = parsedArgs,
            speakerScore = speakerScore,
            isOwner = isOwner,
            isSessionApproved = true,
            ownerVerifiedAtElapsedMs = ownerVerifiedAtElapsedMs,
            ownerId = ownerId
        )
    }

    suspend fun rejectApproval(approvalId: Long) {
        withContext(ioDispatcher) {
            db?.approvalDao()?.updateStatus(approvalId, "REJECTED")
        }
    }

    fun getTodos(): List<Todo> {
        return todos.toList()
    }

    private suspend fun executeWebSearch(query: String): ToolResult = withContext(ioDispatcher) {
        try {
            val results = searchOrchestrator.search(query)
            if (results.isEmpty()) {
                return@withContext errorResult("Không tìm thấy kết quả phù hợp cho \"$query\".")
            }

            val firstUrl = results.firstOrNull { it.url.isNotBlank() }?.url.orEmpty()
            if (firstUrl.isNotEmpty()) {
                lastWebSearchUrl = firstUrl
            }

            val resultsArray = JSONArray()
            results.forEachIndexed { index, res ->
                resultsArray.put(
                    JSONObject()
                        .put("index", index + 1)
                        .put("sourceId", res.sourceId)
                        .put("title", res.title)
                        .put("url", res.url)
                        .put("snippet", res.snippet)
                        .put("publishedAt", res.publishedAt ?: "")
                        .put("provider", res.provider)
                )
            }

            val summary = results.mapIndexed { index, res ->
                val tag = "[${index + 1}]"
                if (res.url.isNotBlank()) {
                    "$tag ${res.title} (${res.url}): ${res.snippet}"
                } else {
                    "$tag ${res.title}: ${res.snippet}"
                }
            }.joinToString("\n\n")

            ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("query", query)
                    .put("results", resultsArray)
                    .put("answer", summary)
                    .put("message", summary)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ToolExecutor", "SearchOrchestrator web_search error: ${e.message}")
            errorResult("Không thể tìm kiếm lúc này", code = "network_error")
        }
    }

    private suspend fun executeKnowledgeSearch(query: String): ToolResult = withContext(ioDispatcher) {
        try {
            val currentUserId = if (currentExecutionIsOwner) "owner" else "guest"
            Log.d("ToolExecutor", "executeKnowledgeSearch START (queryChars=${query.length}, user=$currentUserId)")

            val totalChunks = knowledgeBaseManager.getTotalChunkCount()
            val accessibleChunkCount = knowledgeBaseManager.countAccessibleChunks(currentUserId)

            if (totalChunks > 0 && accessibleChunkCount == 0) {
                return@withContext errorResult("Không có tài liệu phù hợp với quyền truy cập hiện tại.")
            }

            val results = knowledgeBaseManager.searchKnowledge(query, limit = 3, currentUserId = currentUserId)
            if (results.isEmpty()) {
                if (totalChunks > 0 && accessibleChunkCount == 0) {
                    return@withContext errorResult("Không có tài liệu phù hợp với quyền truy cập hiện tại.")
                }
                Log.d("ToolExecutor", "executeKnowledgeSearch: empty results")
                return@withContext errorResult("Không tìm thấy thông tin phù hợp trong tài liệu cho \"$query\".")
            }

            val resultsArray = JSONArray()
            results.forEachIndexed { index, content ->
                resultsArray.put(
                    JSONObject()
                        .put("index", index + 1)
                        .put("content", content)
                )
            }

            val summary = "Dưới đây là các đoạn thông tin liên quan tìm thấy trong tài liệu cá nhân:\n\n" +
                results.mapIndexed { index, content ->
                    "- [Đoạn ${index + 1}]: $content"
                }.joinToString("\n\n")

            Log.d("ToolExecutor", "executeKnowledgeSearch END: returning ${results.size} chunks")

            ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("query", query)
                    .put("results", resultsArray)
                    .put("answer", summary)
                    .put("message", summary)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ToolExecutor", "knowledge_search error: ${e.message}")
            errorResult("Không thể tra cứu tài liệu lúc này", code = "search_error")
        }
    }

    private suspend fun executeLongTask(title: String): ToolResult = withContext(ioDispatcher) {
        val taskId = taskManager.createTask(title)
        CoroutineScope(ioDispatcher).launch {
            try {
                taskManager.updateTask(taskId, "RUNNING", 0)
                for (i in 1..5) {
                    delay(2000)
                    val progress = i * 20
                    taskManager.updateTask(taskId, "RUNNING", progress)
                }
                taskManager.updateTask(taskId, "SUCCEEDED", 100, "Đã hoàn thành tác vụ giả lập")
            } catch (e: Exception) {
                Log.w("ToolExecutor", "executeLongTask $taskId failed: ${e.message}")
                taskManager.updateTask(taskId, "FAILED", 0, "Lỗi: ${e.message}")
            }
        }

        val msg = "Đã khởi tạo tác vụ ngầm '$title' (ID: $taskId). Tiến độ có thể được theo dõi trong tab Tác vụ."
        ToolResult(
            JSONObject()
                .put("success", true)
                .put("taskId", taskId)
                .put("answer", msg)
                .put("message", msg)
        )
    }

    private suspend fun executeReadNotifications(): ToolResult = withContext(ioDispatcher) {
        val notifications = JarvisNotificationListener.getRecentNotifications(5)
        Log.d("ToolExecutor", "executeReadNotifications: found ${notifications.size} recent notifications")
        if (notifications.isEmpty()) {
            return@withContext errorResult("Hiện tại không có thông báo mới nào trên thiết bị (hoặc chưa cấp quyền đọc thông báo). Người dùng có thể bấm nút 'Cấp quyền đọc thông báo' trong phần Hệ thống.")
        }

        val jsonArray = JSONArray()
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())

        notifications.forEach { notif ->
            jsonArray.put(
                JSONObject()
                    .put("package", notif.packageName)
                    .put("title", notif.title)
                    .put("text", notif.text)
                    .put("time", sdf.format(Date(notif.time)))
            )
        }

        val summary = "Các thông báo gần đây trên thiết bị:\n\n" + notifications.mapIndexed { index, notif ->
            val timeStr = sdf.format(Date(notif.time))
            "[${index + 1}] (${notif.packageName} - $timeStr) ${notif.title}: ${notif.text}"
        }.joinToString("\n")

        ToolResult(
            JSONObject()
                .put("success", true)
                .put("notifications", jsonArray)
                .put("answer", summary)
                .put("message", summary)
        )
    }

    private suspend fun executeReadHealthSummary(metric: String = "all", range: String = "24h"): ToolResult = withContext(ioDispatcher) {
        val ctx = context
        if (ctx == null) {
            return@withContext errorResult("Thiếu Android Context để truy cập Health Connect.")
        }

        val settings = settingsRepository ?: try { SettingsRepositoryImpl(ctx) } catch (_: Exception) { null }
        val isEnabled = settings?.isHealthConnectEnabled() ?: false
        if (!isEnabled) {
            return@withContext errorResult("Người dùng chưa bật tính năng đọc sức khỏe trong Cài đặt.")
        }

        val manager = HealthConnectManager(ctx)
        if (!manager.isAvailable()) {
            return@withContext errorResult("Health Connect không khả dụng trên thiết bị này.")
        }

        if (!manager.hasPermissions()) {
            return@withContext errorResult("Ứng dụng chưa được cấp quyền đọc dữ liệu từ Health Connect. Vui lòng mở Trung tâm Quyền riêng tư trong app để cấp quyền.")
        }

        try {
            val steps = if (metric == "all" || metric == "steps") manager.readStepsLast24h() else null
            val avgHeartRate = if (metric == "all" || metric == "heart_rate") manager.readAvgHeartRateLast24h() else null
            val sleepDuration = if (metric == "all" || metric == "sleep") manager.readSleepLast24h() else null

            val sleepMins = sleepDuration?.toMinutes()
            val hours = if (sleepMins != null) sleepMins / 60 else 0
            val mins = if (sleepMins != null) sleepMins % 60 else 0
            val sleepFormatted = if (sleepMins != null) {
                if (hours > 0) "${hours}h${mins}m" else "${mins}m"
            } else null

            val resultJson = JSONObject()
                .put("success", true)
                .put("steps", steps ?: JSONObject.NULL)
                .put("avgHeartRate", avgHeartRate?.let { String.format(Locale.US, "%.1f", it).toDouble() } ?: JSONObject.NULL)
                .put("sleepDurationMinutes", sleepMins ?: JSONObject.NULL)
                .put("sleepDurationFormatted", sleepFormatted ?: JSONObject.NULL)
                .put("source", "Health Connect")
                .put("message", "Đã đọc thành công dữ liệu sức khỏe từ Health Connect.")

            ToolResult(resultJson)
        } catch (e: HealthConnectUnavailableException) {
            errorResult(e.message ?: "Health Connect không khả dụng trên thiết bị này.")
        } catch (e: HealthPermissionMissingException) {
            errorResult(e.message ?: "Ứng dụng chưa được cấp quyền đọc dữ liệu từ Health Connect.")
        } catch (e: Exception) {
            Log.e("ToolExecutor", "Lỗi khi đọc dữ liệu Health Connect", e)
            errorResult("Không thể đọc dữ liệu sức khỏe: ${e.localizedMessage}")
        }
    }

    private fun validateAutomationArgs(args: JSONObject): ToolResult? {
        val timeArg = args.optString("time", args.optString("triggerTime", "")).trim()
        if (timeArg.isBlank() || !AUTOMATION_TIME_REGEX.matches(timeArg)) {
            return errorResult("Thiếu hoặc sai định dạng giờ (HH:mm). Vui lòng hỏi lại user.")
        }
        val hour = timeArg.substringBefore(":").toIntOrNull()
        if (hour != null && hour < 8) {
            val contextHint = (args.optString("prompt", "") + " " + args.optString("name", "")).lowercase()
            if (!contextHint.contains("sáng") && !contextHint.contains("đêm") && !contextHint.contains("khuya")) {
                Log.w("ToolExecutor", "Time parsed as '$timeArg' (< 08:00) without explicit morning/night context; verify 24h format.")
            }
        }
        return null
    }

    private fun normalizeAutomationToolArgs(
        toolName: String,
        rawToolArgs: String,
        fallbackName: String,
        fallbackTime: String
    ): String {
        val json = try {
            if (rawToolArgs.isNotBlank()) JSONObject(rawToolArgs) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        if (toolName == "set_reminder") {
            if (json.optString("title").isBlank() && json.optString("label").isBlank()) {
                json.put("title", fallbackName)
            }
            val mappedTime = json.optString("timeIso")
                .ifBlank { json.optString("time") }
                .ifBlank { json.optString("reminderTime") }
                .ifBlank { json.optString("triggerTime") }
                .ifBlank { json.optString("timeStr") }
                .ifBlank { json.optString("timeString") }
                .ifBlank { fallbackTime }
                .trim()
            if (json.optString("timeIso").isBlank() && json.optString("time").isBlank()) {
                json.put("time", mappedTime)
            }
            if (!json.has("reminderTime")) {
                json.put("reminderTime", mappedTime)
            }
        }
        return json.toString()
    }

    private fun extractGraphJsonString(args: JSONObject): String {
        val raw = args.opt("graphJson")
        return when (raw) {
            is JSONObject -> raw.toString()
            is String -> raw.trim()
            else -> args.toString()
        }
    }

    private fun validateWorkflowGraphArgs(args: JSONObject): ToolResult? {
        val rawGraph = extractGraphJsonString(args)
        if (rawGraph.isBlank()) {
            return errorResult("Thiếu dữ liệu JSON mô tả đồ thị quy trình (graphJson).")
        }
        val graph = try {
            WorkflowGraph.fromJson(rawGraph)
        } catch (e: Exception) {
            return errorResult("JSON đồ thị quy trình không hợp lệ: ${e.message}")
        }
        if (graph.steps.isEmpty()) {
            return errorResult("Đồ thị quy trình phải có ít nhất 1 bước (steps).")
        }
        if (graph.triggerType == "time" && (graph.triggerValue.isBlank() || !AUTOMATION_TIME_REGEX.matches(graph.triggerValue.trim()))) {
            return errorResult("Thiếu hoặc sai định dạng giờ (HH:mm) trong triggerValue. Vui lòng hỏi lại user.")
        }
        if (graph.triggerType == "time") {
            val hour = graph.triggerValue.trim().substringBefore(":").toIntOrNull()
            if (hour != null && hour < 8 && !graph.name.lowercase().contains("sáng") && !graph.name.lowercase().contains("đêm")) {
                Log.w("ToolExecutor", "WorkflowGraph triggerValue parsed as '${graph.triggerValue}' (< 08:00) without explicit morning/night context; verify 24h format.")
            }
        }
        return null
    }

    private suspend fun executeCreateWorkflowGraph(rawGraphJson: String): ToolResult = withContext(ioDispatcher) {
        val graph = try {
            WorkflowGraph.fromJson(rawGraphJson)
        } catch (e: Exception) {
            return@withContext errorResult("Không thể phân tích JSON đồ thị quy trình: ${e.message}")
        }
        val normalizedName = graph.name.ifBlank { "Quy trình đồ thị" }
        val normalizedTrigger = graph.triggerValue.ifBlank { "08:00" }
        val firstStep = graph.steps.firstOrNull()
        val storedGraph = graph.copy(name = normalizedName, triggerValue = normalizedTrigger)
        val workflow = WorkflowEntity(
            id = storedGraph.id,
            name = normalizedName,
            triggerTime = normalizedTrigger,
            cronExpression = normalizedTrigger,
            toolName = firstStep?.toolName ?: "web_search",
            toolArgs = firstStep?.args ?: "{}",
            promptTemplate = "WorkflowGraph (${storedGraph.steps.size} bước)",
            graphJson = storedGraph.toJson(),
            isEnabled = true
        )
        db?.workflowDao()?.insertWorkflow(workflow)
        context?.let { ctx ->
            WorkflowScheduler.schedule(ctx, workflow)
        }

        val msg = "Đã tạo quy trình tự động hóa có điều kiện '$normalizedName' (${storedGraph.steps.size} bước) chạy vào lúc $normalizedTrigger hàng ngày."
        ToolResult(
            JSONObject()
                .put("success", true)
                .put("workflowId", workflow.id)
                .put("name", normalizedName)
                .put("answer", msg)
                .put("message", msg)
        )
    }

    private suspend fun executeCreateWorkflow(
        name: String,
        time: String,
        prompt: String,
        toolName: String = "web_search",
        toolArgs: String = "{}",
        graphJson: String? = null
    ): ToolResult = withContext(ioDispatcher) {
        val workflow = WorkflowEntity(
            name = name,
            triggerTime = time,
            cronExpression = time,
            toolName = toolName,
            toolArgs = toolArgs,
            promptTemplate = prompt,
            graphJson = graphJson,
            isEnabled = true
        )
        db?.workflowDao()?.insertWorkflow(workflow)
        context?.let { ctx ->
            WorkflowScheduler.schedule(ctx, workflow)
        }

        val msg = "Đã tạo quy trình tự động hóa '$name' chạy vào lúc $time hàng ngày."
        ToolResult(
            JSONObject()
                .put("success", true)
                .put("workflowId", workflow.id)
                .put("answer", msg)
                .put("message", msg)
        )
    }

    private suspend fun executeListWorkflows(): ToolResult = withContext(ioDispatcher) {
        val list = db?.workflowDao()?.getAllWorkflows().orEmpty()
        if (list.isEmpty()) {
            return@withContext errorResult("Chưa có quy trình tự động hóa nào.")
        }

        val jsonArray = JSONArray()
        list.forEach { wf ->
            jsonArray.put(
                JSONObject()
                    .put("id", wf.id)
                    .put("name", wf.name)
                    .put("time", wf.cronExpression)
                    .put("prompt", wf.promptTemplate)
                    .put("isEnabled", wf.isEnabled)
            )
        }

        val summary = "Danh sách các tự động hóa:\n\n" + list.mapIndexed { index, wf ->
            val statusStr = if (wf.isEnabled) "Bật" else "Tắt"
            "[${index + 1}] ${wf.name} (${wf.cronExpression} - $statusStr): ${wf.promptTemplate}"
        }.joinToString("\n")

        ToolResult(
            JSONObject()
                .put("success", true)
                .put("workflows", jsonArray)
                .put("answer", summary)
                .put("message", summary)
        )
    }

    private suspend fun executeDeleteWorkflow(nameOrId: String): ToolResult = withContext(ioDispatcher) {
        val dao = db?.workflowDao()
        val target = dao?.getWorkflowById(nameOrId) ?: dao?.getWorkflowByName(nameOrId)
        if (target == null) {
            return@withContext errorResult("Không tìm thấy tự động hóa '$nameOrId'.")
        }

        dao?.deleteWorkflow(target.id)
        context?.let { ctx ->
            WorkflowScheduler.cancel(ctx, target.id)
        }

        val msg = "Đã xóa quy trình tự động hóa '${target.name}'."
        ToolResult(
            JSONObject()
                .put("success", true)
                .put("answer", msg)
                .put("message", msg)
        )
    }

    private suspend fun executeCreateProactiveRule(
        name: String,
        eventType: String,
        condition: String,
        actionSpeakText: String,
        cooldownMinutes: Int,
        quietHoursStart: Int,
        quietHoursEnd: Int
    ): ToolResult = withContext(ioDispatcher) {
        if (name.isBlank() || actionSpeakText.isBlank()) {
            return@withContext errorResult("Thiếu tên quy tắc hoặc nội dung phát âm.")
        }
        val validEventType = eventType.uppercase().ifBlank { "BATTERY_LOW" }
        val rule = ProactiveRuleEntity(
            id = UUID.randomUUID().toString(),
            name = name,
            eventType = validEventType,
            condition = condition,
            actionSpeakText = actionSpeakText,
            isEnabled = true,
            lastTriggeredAt = 0L,
            cooldownMinutes = if (cooldownMinutes > 0) cooldownMinutes else 15,
            quietHoursStart = quietHoursStart,
            quietHoursEnd = quietHoursEnd
        )
        db?.proactiveRuleDao()?.insertRule(rule)
        val msg = "Đã tạo quy tắc tự động '$name'."
        ToolResult(
            JSONObject()
                .put("success", true)
                .put("ok", true)
                .put("id", rule.id)
                .put("name", name)
                .put("answer", msg)
                .put("message", msg)
        )
    }

    private suspend fun executeListProactiveRules(): ToolResult = withContext(ioDispatcher) {
        val rules = db?.proactiveRuleDao()?.getAllRules().orEmpty()
        val arr = JSONArray()
        for (r in rules) {
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("eventType", r.eventType)
                    .put("condition", r.condition)
                    .put("actionSpeakText", r.actionSpeakText)
                    .put("isEnabled", r.isEnabled)
                    .put("cooldownMinutes", r.cooldownMinutes)
                    .put("quietHoursStart", r.quietHoursStart)
                    .put("quietHoursEnd", r.quietHoursEnd)
            )
        }
        val msg = if (rules.isEmpty()) "Không có quy tắc tự động nào." else "Tìm thấy ${rules.size} quy tắc tự động."
        ToolResult(
            JSONObject()
                .put("success", true)
                .put("rules", arr)
                .put("answer", msg)
                .put("message", msg)
        )
    }

    private suspend fun executeDeleteProactiveRule(nameOrId: String): ToolResult = withContext(ioDispatcher) {
        if (nameOrId.isBlank()) {
            return@withContext errorResult("Thiếu tên hoặc ID quy tắc tự động cần xóa.")
        }
        val dao = db?.proactiveRuleDao()
        val count = dao?.deleteRuleByNameOrId(nameOrId) ?: 0
        val data = JSONObject()
        if (count > 0) {
            val msg = "Đã xóa quy tắc tự động '$nameOrId'."
            data.put("success", true)
                .put("ok", true)
                .put("answer", msg)
                .put("message", msg)
        } else {
            val msg = "Không tìm thấy quy tắc tự động nào phù hợp với '$nameOrId'."
            data.put("success", false)
                .put("ok", false)
                .put("answer", msg)
                .put("message", msg)
        }
        ToolResult(data)
    }

    private suspend fun executeControlMedia(rawAction: String, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để điều khiển media.")
            logAction("control_media", rawAction, riskCode, "ERROR", err.data.toString())
            return err
        }
        val action = rawAction.lowercase()
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager == null) {
            val err = errorResult("Không thể truy cập AudioManager.")
            logAction("control_media", action, riskCode, "ERROR", err.data.toString())
            return err
        }

        return try {
            val msg = when (action) {
                "play", "resume" -> {
                    dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY)
                    "Đã gửi lệnh phát media."
                }
                "pause" -> {
                    dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PAUSE)
                    "Đã tạm dừng media."
                }
                "next", "skip" -> {
                    dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_NEXT)
                    "Đã chuyển sang bài tiếp theo."
                }
                "previous", "prev" -> {
                    dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                    "Đã quay lại bài trước."
                }
                "stop" -> {
                    dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_STOP)
                    "Đã dừng phát media."
                }
                "volume_up", "up" -> {
                    audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI
                    )
                    "Đã tăng âm lượng media."
                }
                "volume_down", "down" -> {
                    audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI
                    )
                    "Đã giảm âm lượng media."
                }
                "mute" -> {
                    audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_MUTE,
                        AudioManager.FLAG_SHOW_UI
                    )
                    "Đã tắt tiếng media."
                }
                else -> {
                    val err = errorResult("Hành động media không hợp lệ: '$rawAction'. Hỗ trợ: play, pause, next, previous, stop, volume_up, volume_down, mute.")
                    logAction("control_media", rawAction, riskCode, "REJECTED", err.data.toString())
                    return err
                }
            }
            Log.i(TAG, "control_media action=$action success")
            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("action", action)
                    .put("message", msg)
            )
            logAction("control_media", action, riskCode, "ALLOWED", res.data.toString())
            res
        } catch (e: Exception) {
            Log.e(TAG, "control_media failed action=$action: ${e.message}", e)
            val err = errorResult("Lỗi điều khiển media: ${e.message}")
            logAction("control_media", action, riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private fun dispatchMediaKey(audioManager: AudioManager, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private suspend fun executeOpenApp(args: JSONObject, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để mở ứng dụng.")
            logAction("open_app", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }

        val appNameRaw = args.optString("app_name", args.optString("name", "")).trim()
        val query = args.optString("query", "").trim()
        val hasCoords = args.has("lat") && args.has("lng")

        if (appNameRaw.isBlank() && query.isBlank() && !hasCoords) {
            val err = errorResult("Thiếu tên ứng dụng (app_name).")
            logAction("open_app", args.toString(), riskCode, "REJECTED", err.data.toString())
            return err
        }

        val normalized = appNameRaw.lowercase()
        return try {
            // Compound redirect: if caller passed both app_name and query, use open_and_search deep links first
            if (query.isNotBlank() && !hasCoords) {
                return executeOpenAndSearch(args, riskCode)
            }

            // Maps navigation branch
            if ((normalized == "maps" || normalized == "google maps" || normalized == "bản đồ") && (query.isNotBlank() || hasCoords)) {
                val uri = if (hasCoords) {
                    val lat = args.optDouble("lat")
                    val lng = args.optDouble("lng")
                    Uri.parse("google.navigation:q=$lat,$lng")
                } else {
                    Uri.parse("google.navigation:q=${Uri.encode(query)}")
                }
                val navIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    setPackage("com.google.android.apps.maps")
                }
                val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chosen = if (navIntent.resolveActivity(ctx.packageManager) != null) navIntent else fallbackIntent
                ctx.startActivity(chosen)
                Log.i(TAG, "open_app maps navigation uri=$uri")
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("app_name", appNameRaw)
                        .put("navigation_uri", uri.toString())
                        .put("message", "Đang mở chỉ đường tới ${if (query.isNotBlank()) query else "tọa độ đã chọn"}.")
                )
                logAction("open_app", "$appNameRaw:$uri", riskCode, "ALLOWED", res.data.toString())
                return res
            }

            val knownPackages = mapOf(
                "youtube" to "com.google.android.youtube",
                "yt" to "com.google.android.youtube",
                "google" to "com.google.android.googlequicksearchbox",
                "play store" to "com.android.vending",
                "ch play" to "com.android.vending",
                "maps" to "com.google.android.apps.maps",
                "google maps" to "com.google.android.apps.maps",
                "bản đồ" to "com.google.android.apps.maps",
                "zalo" to "com.zing.zalo",
                "facebook" to "com.facebook.katana",
                "fb" to "com.facebook.katana",
                "face" to "com.facebook.katana",
                "messenger" to "com.facebook.orca",
                "mess" to "com.facebook.orca",
                "mss" to "com.facebook.orca",
                "telegram" to "org.telegram.messenger",
                "whatsapp" to "com.whatsapp",
                "chrome" to "com.android.chrome",
                "gmail" to "com.google.android.gm",
                "spotify" to "com.spotify.music",
                "settings" to "com.android.settings",
                "cài đặt" to "com.android.settings"
            )

            val pm = ctx.packageManager
            var resolvedPkg = knownPackages[normalized]
            var resolveMethod = "alias"
            var resolvedLabel = appNameRaw

            if (resolvedPkg == null) {
                val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
                val candidates = pm.queryIntentActivities(mainIntent, 0)

                // Priority 1: Exact label match
                var match = candidates.firstOrNull { info ->
                    info.loadLabel(pm).toString().trim().lowercase() == normalized
                }
                if (match != null) {
                    resolveMethod = "exact_label"
                } else {
                    // Priority 2: StartsWith label match
                    match = candidates.firstOrNull { info ->
                        info.loadLabel(pm).toString().trim().lowercase().startsWith(normalized)
                    }
                    if (match != null) {
                        resolveMethod = "startswith_label"
                    } else {
                        // Priority 3: Contains fallback
                        match = candidates.firstOrNull { info ->
                            val label = info.loadLabel(pm).toString().trim().lowercase()
                            label.contains(normalized) || info.activityInfo.packageName.lowercase().contains(normalized)
                        }
                        if (match != null) resolveMethod = "contains_fallback"
                    }
                }

                if (match != null) {
                    resolvedPkg = match.activityInfo.packageName
                    resolvedLabel = match.loadLabel(pm).toString()
                }
            } else {
                val appInfo = runCatching { pm.getApplicationInfo(resolvedPkg, 0) }.getOrNull()
                if (appInfo != null) {
                    resolvedLabel = pm.getApplicationLabel(appInfo).toString()
                }
            }

            // Shizuku shell fallback for package resolution if PackageManager cannot see it
            val shizukuAvailable = ShizukuManager.hasPermission()
            if (resolvedPkg == null && shizukuAvailable) {
                val listRes = ShizukuManager.execShellArgs("pm", "list", "packages")
                if (listRes.isSuccess) {
                    val matchedLine = listRes.output.lineSequence()
                        .map { it.removePrefix("package:").trim() }
                        .firstOrNull {
                            AutomationSecurity.isValidPackageName(it) && it.lowercase().contains(normalized)
                        }
                    if (matchedLine != null) {
                        resolvedPkg = matchedLine
                        resolveMethod = "shizuku_pm_list"
                    }
                }
            }

            var launchIntent = resolvedPkg?.let { pm.getLaunchIntentForPackage(it) }
            var resolvedComponent: String? = null
            if (launchIntent == null && resolvedPkg != null && shizukuAvailable && AutomationSecurity.isValidPackageName(resolvedPkg)) {
                val resolveRes = ShizukuManager.execShellArgs("cmd", "package", "resolve-activity", "--brief", resolvedPkg)
                if (resolveRes.isSuccess) {
                    resolvedComponent = resolveRes.output.lineSequence()
                        .map { it.trim() }
                        .lastOrNull { AutomationSecurity.isValidComponentName(it) && !it.startsWith("priority=") }
                }
            }

            if (resolvedPkg == null || (launchIntent == null && !shizukuAvailable)) {
                val msg = "Tôi không tìm thấy ứng dụng $appNameRaw trên thiết bị."
                val err = errorResult(msg)
                Log.w(TAG, "OPEN_APP input='$appNameRaw' resolvedPkg=${resolvedPkg ?: "null"} method=none result=not_found")
                logAction("open_app", appNameRaw, riskCode, "ERROR", err.data.toString())
                return err
            }

            val targetPackage = resolvedPkg

            // Sensitive/financial apps are a hard deny for tool-driven launch. Never rely on
            // disabling Accessibility as the only barrier while Shizuku shell remains available.
            if (AutomationSecurity.isPackageDenied(targetPackage)) {
                val err = errorResult("Tôi không thể tự động mở ứng dụng tài chính/hành chính ($targetPackage). Ngài vui lòng tự mở ứng dụng.")
                Log.w(TAG, "OPEN_APP denied sensitive package=$targetPackage")
                logAction("open_app", appNameRaw, riskCode, "DENY", err.data.toString())
                return err
            }

            var launched = false
            var launchMethod = "none"
            var launchError = ""

            if (launchIntent != null) {
                try {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(launchIntent)
                    launched = true
                    launchMethod = "intent"
                } catch (e: Exception) {
                    launchError = e.message.orEmpty()
                    Log.w(TAG, "OPEN_APP intent launch failed for '$targetPackage': ${e.message}")
                }
            }

            if (!launched && shizukuAvailable) {
                val launchArgs = if (!resolvedComponent.isNullOrBlank() && AutomationSecurity.isValidComponentName(resolvedComponent)) {
                    arrayOf("am", "start", "-n", resolvedComponent)
                } else {
                    arrayOf("monkey", "-p", targetPackage, "-c", "android.intent.category.LAUNCHER", "1")
                }
                val shellRes = ShizukuManager.execShellArgs(*launchArgs)
                if (shellRes.isSuccess) {
                    launched = true
                    launchMethod = "shizuku"
                } else {
                    // Fallback to monkey if am start failed
                    val monkeyRes = if (!resolvedComponent.isNullOrBlank()) {
                        ShizukuManager.execShellArgs("monkey", "-p", targetPackage, "-c", "android.intent.category.LAUNCHER", "1")
                    } else {
                        shellRes
                    }
                    if (monkeyRes.isSuccess) {
                        launched = true
                        launchMethod = "shizuku"
                    } else {
                        launchError = monkeyRes.error.ifBlank { monkeyRes.output }
                    }
                }
            }

            if (!launched) {
                val msg = "Tôi không tìm thấy ứng dụng $appNameRaw trên thiết bị."
                val err = errorResult(msg)
                Log.w(TAG, "OPEN_APP input='$appNameRaw' resolvedPkg=$targetPackage method=$launchMethod result=failed($launchError)")
                logAction("open_app", appNameRaw, riskCode, "ERROR", err.data.toString())
                return err
            }

            Log.i(TAG, "OPEN_APP input='$appNameRaw' resolvedPkg=$targetPackage method=$launchMethod result=ok (resolve=$resolveMethod, label=$resolvedLabel)")
            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("app_name", resolvedLabel)
                    .put("package", targetPackage)
                    .put("method", launchMethod)
                    .put("message", "Đã mở ứng dụng $resolvedLabel.")
            )
            logAction("open_app", resolvedLabel, riskCode, "ALLOWED", res.data.toString())
            res
        } catch (e: Exception) {
            Log.e(TAG, "OPEN_APP input='$appNameRaw' resolvedPkg=null method=none result=error(${e.message})", e)
            val err = errorResult("Tôi không tìm thấy ứng dụng $appNameRaw trên thiết bị.")
            logAction("open_app", appNameRaw, riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private suspend fun executeOpenAndSearch(args: JSONObject, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để mở và tìm kiếm.")
            logAction("open_and_search", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }

        val appNameRaw = args.optString("app_name", args.optString("app", "google")).trim()
        val query = args.optString("query", args.optString("q", "")).trim()
        if (query.isBlank()) {
            return executeOpenApp(JSONObject().put("app_name", appNameRaw), riskCode)
        }

        val normalized = appNameRaw.lowercase()
        val encoded = Uri.encode(query)

        fun tryStartIntent(intent: Intent): Boolean {
            return try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "OPEN_AND_SEARCH intent failed for app='$appNameRaw': ${e.message}")
                false
            }
        }

        val deepLinkIntents: List<Intent> = when {
            normalized in setOf("google", "chrome", "trình duyệt", "web", "browser") -> listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded")).apply {
                    if (normalized == "chrome") setPackage("com.android.chrome")
                },
                Intent(Intent.ACTION_WEB_SEARCH).apply {
                    putExtra(android.app.SearchManager.QUERY, query)
                },
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded"))
            )
            normalized in setOf("youtube", "yt") -> listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                    setPackage("com.google.android.youtube")
                },
                Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube://results?search_query=$encoded")),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded"))
            )
            normalized in setOf("maps", "google maps", "bản đồ") -> listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).apply {
                    setPackage("com.google.android.apps.maps")
                },
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded"))
            )
            normalized in setOf("play store", "ch play", "playstore", "store") -> listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$encoded")),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=$encoded"))
            )
            normalized in setOf("facebook", "fb", "face") -> listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse("fb://search/?query=$encoded")),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.facebook.com/search/top?q=$encoded"))
            )
            else -> emptyList()
        }

        for (intent in deepLinkIntents) {
            if (tryStartIntent(intent)) {
                Log.i(TAG, "OPEN_AND_SEARCH app=$appNameRaw query='$query' method=intent result=ok")
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("app_name", appNameRaw)
                        .put("query", query)
                        .put("method", "intent")
                        .put("message", "Đã mở $appNameRaw và tìm kiếm $query.")
                )
                logAction("open_and_search", "$appNameRaw:$query", riskCode, "ALLOWED", res.data.toString())
                return res
            }
        }

        // Shizuku shell ACTION_VIEW fallback for deep link URLs
        if (ShizukuManager.hasPermission() && deepLinkIntents.isNotEmpty()) {
            val uriStr = deepLinkIntents.first().dataString
            if (!uriStr.isNullOrBlank()) {
                val shellRes = ShizukuManager.execShellArgs(
                    "am", "start", "-a", "android.intent.action.VIEW", "-d", uriStr
                )
                if (shellRes.isSuccess) {
                    Log.i(TAG, "OPEN_AND_SEARCH app=$appNameRaw query='$query' method=shizuku result=ok")
                    val res = ToolResult(
                        JSONObject()
                            .put("success", true)
                            .put("app_name", appNameRaw)
                            .put("query", query)
                            .put("method", "shizuku")
                            .put("message", "Đã mở $appNameRaw và tìm kiếm $query.")
                    )
                    logAction("open_and_search", "$appNameRaw:$query", riskCode, "ALLOWED", res.data.toString())
                    return res
                }
            }
        }

        // Automation UI fallback for apps without deep link (e.g., Zalo, Messenger)
        if (ShizukuManager.hasPermission() || JarvisAccessibilityService.activeInstance != null) {
            Log.i(TAG, "OPEN_AND_SEARCH app=$appNameRaw query='$query' method=automation result=starting")
            return executeRunAutomation(
                JSONObject().put("command", "Mở $appNameRaw và tìm kiếm $query"),
                riskCode
            )
        }

        // Clear guidance instead of generic "blocked"
        val msg = "Ứng dụng $appNameRaw chưa hỗ trợ tìm kiếm trực tiếp; ngài vui lòng bật Shizuku để tôi thao tác tìm '$query'."
        Log.w(TAG, "OPEN_AND_SEARCH app=$appNameRaw query='$query' method=none result=need_shizuku")
        val err = errorResult(msg)
        logAction("open_and_search", "$appNameRaw:$query", riskCode, "ERROR", err.data.toString())
        return err
    }

    private suspend fun executeRunAutomation(args: JSONObject, riskCode: Int): ToolResult {
        val command = args.optString("command").ifBlank { args.optString("prompt") }
        if (command.isBlank()) {
            val err = errorResult("Thiếu câu lệnh tự động hóa (command).")
            logAction("run_automation", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }

        val ctx = context ?: return errorResult("Context không khả dụng.")

        val shizukuReady = ShizukuManager.hasPermission()
        val accessibilityReady = JarvisAccessibilityService.activeInstance != null
        val isShareOrPost = isShareOrPostCommand(command)

        // Share fallback is still a user-visible automation action and must pass explicit
        // confirmation. No service/mic/STT means deny, not "assume yes".
        if (!shizukuReady && !accessibilityReady && isShareOrPost) {
            val confirmed = JarvisService.activeInstance?.requestAutomationVoiceConfirmation(
                "mở màn hình chia sẻ cho nội dung này"
            ) ?: false
            if (!confirmed) {
                val err = errorResult("Chưa có xác nhận rõ ràng cho thao tác chia sẻ/đăng bài. Tôi chưa mở ứng dụng nào.")
                logAction("run_automation", "share_fallback:$command", riskCode, "DENY", err.data.toString())
                return err
            }
            return executeShareFallback(ctx, command, riskCode)
        }

        val appContainer = (ctx.applicationContext as? JarvisApplication)?.container
        val modelRouter = appContainer?.modelRouter
            ?: return errorResult("ModelRouter không khả dụng cho tự động hóa.")

        val settingsRepo = appContainer.settingsRepository
        val confirmationEnabled = settingsRepo.isAutomationConfirmationEnabled()
        val maxSteps = settingsRepo.getAutomationMaxSteps()

        val planner = AutomationPlanner(modelRouter, ctx, maxStepsLimit = maxSteps)
        val resultMessage = planner.runAutomationLoop(
            userCommand = command,
            confirmationEnabled = confirmationEnabled,
            maxSteps = maxSteps,
            onConfirmationRequired = { actionText ->
                val service = JarvisService.activeInstance
                if (service != null) {
                    service.requestAutomationVoiceConfirmation(actionText)
                } else {
                    Log.w(TAG, "Automation confirmation denied: JarvisService is not active")
                    false
                }
            }
        )

        val success = !resultMessage.contains("Lỗi") && !resultMessage.contains("không hoàn thành")
        val res = ToolResult(
            JSONObject()
                .put("success", success)
                .put("message", resultMessage)
        )
        logAction("run_automation", command, riskCode, if (success) "ALLOWED" else "ERROR", res.data.toString())
        return res
    }

    private fun isShareOrPostCommand(command: String): Boolean {
        val normalized = command.lowercase()
        if (normalized.contains("đăng nhập") ||
            normalized.contains("đăng ký") ||
            normalized.contains("đăng xuất")
        ) return false
        return Regex("""(^|\s)(đăng\s+bài|đăng\s+status|đăng|post|share|chia\s+sẻ)(\s|$)""")
            .containsMatchIn(normalized)
    }

    private suspend fun executeShareFallback(ctx: Context, command: String, riskCode: Int): ToolResult {
        val lower = command.lowercase()
        val targetPkg: String? = when {
            lower.contains("facebook") || Regex("""\bfb\b|\bface\b""").containsMatchIn(lower) -> "com.facebook.katana"
            lower.contains("zalo") -> "com.zing.zalo"
            lower.contains("messenger") || Regex("""\bmess\b|\bmss\b""").containsMatchIn(lower) -> "com.facebook.orca"
            else -> null
        }

        val cleanedText = command
            .replace(Regex("""^(hãy\s+|giúp tôi\s+)?(mở\s+(facebook|fb|face|zalo|messenger|mess|mss)\s*(và|rồi)?\s*)?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^(đăng bài|đăng status|đăng|post|chia sẻ|share)\s*(lên\s+(facebook|fb|face|zalo|messenger|mess|mss)\s*)?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*(lên|vào|trên|qua)\s+(facebook|fb|face|zalo|messenger|mess|mss)\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^["'“”]+|["'“”]+$"""), "")
            .trim()

        val shareContent = cleanedText.ifBlank { command.trim() }

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareContent)
            if (targetPkg != null) {
                setPackage(targetPkg)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        var usedTarget = targetPkg ?: "chooser"
        var launched = try {
            ctx.startActivity(sendIntent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "SHARE_FALLBACK direct package=$targetPkg failed: ${e.message}")
            false
        }

        if (!launched) {
            usedTarget = "chooser"
            val chooserIntent = Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, shareContent)
                },
                "Chia sẻ nội dung"
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            launched = try {
                ctx.startActivity(chooserIntent)
                true
            } catch (e: Exception) {
                Log.e(TAG, "SHARE_FALLBACK chooser failed: ${e.message}", e)
                false
            }
        }

        val resultTag = if (launched) "ok" else "failed"
        Log.i(TAG, "SHARE_FALLBACK app=$usedTarget textLen=${shareContent.length} result=$resultTag")

        return if (launched) {
            val msg = "Tôi đã mở màn hình chia sẻ và soạn sẵn nội dung. Nội dung CHƯA được đăng; ngài cần kiểm tra và bấm Đăng/Gửi."
            val res = ToolResult(
                JSONObject()
                    .put("success", false)
                    .put("requires_user_action", true)
                    .put("completed", false)
                    .put("app", usedTarget)
                    .put("text_length", shareContent.length)
                    .put("method", "action_send")
                    .put("message", msg)
            )
            logAction("run_automation", "share_fallback:$usedTarget", riskCode, "PENDING_USER_ACTION", res.data.toString())
            res
        } else {
            val err = errorResult("Không thể mở màn hình chia sẻ cho nội dung này.")
            logAction("run_automation", "share_fallback:$usedTarget", riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private suspend fun executeSendEmail(args: JSONObject, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để mở ứng dụng email.")
            logAction("send_email", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }

        val to = args.optString("to", "").trim()
        val subject = args.optString("subject", "").trim()
        val body = args.optString("body", "").trim()

        if (to.isBlank()) {
            val err = errorResult("Thiếu địa chỉ email người nhận (to).")
            logAction("send_email", args.toString(), riskCode, "REJECTED", err.data.toString())
            return err
        }

        return try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:${Uri.encode(to)}")
                putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
                if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
                if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(ctx.packageManager) == null) {
                val err = errorResult("Không tìm thấy ứng dụng email trên thiết bị.")
                logAction("send_email", to, riskCode, "ERROR", err.data.toString())
                return err
            }
            ctx.startActivity(intent)
            Log.i(TAG, "send_email intent launched to=$to subject='$subject'")
            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("to", to)
                    .put("subject", subject)
                    .put("message", "Đã mở ứng dụng email để soạn thư gửi tới $to.")
            )
            logAction("send_email", "$to | $subject", riskCode, "ALLOWED", res.data.toString())
            res
        } catch (e: Exception) {
            Log.e(TAG, "send_email failed: ${e.message}", e)
            val err = errorResult("Không thể mở ứng dụng email: ${e.message}")
            logAction("send_email", to, riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private fun handleFlashlightToggle(enable: Boolean): ToolResult {
        val ctx = context ?: return errorResult("Context không khả dụng để bật đèn pin.")
        val cameraManager = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val cameraId = cameraManager?.cameraIdList?.firstOrNull()
        if (cameraManager == null || cameraId == null) {
            return errorResult("Thiết bị không hỗ trợ đèn flash.")
        }
        return try {
            cameraManager.setTorchMode(cameraId, enable)
            Log.i(TAG, "Flashlight-Dedup: handleFlashlightToggle enable=$enable success")
            ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("setting", "flashlight")
                    .put("value", if (enable) "on" else "off")
                    .put("flashlight_enabled", enable)
                    .put("message", if (enable) "Đã bật đèn flash thành công." else "Đã tắt đèn flash.")
            )
        } catch (e: Exception) {
            Log.e(TAG, "Flashlight-Dedup: handleFlashlightToggle failed: ${e.message}", e)
            errorResult("Lỗi điều khiển đèn flash: ${e.message}")
        }
    }

    private suspend fun executeToggleSetting(args: JSONObject, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để thay đổi cài đặt hệ thống.")
            logAction("toggle_setting", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }

        val setting = args.optString("setting", "").trim().lowercase()
        val valueRaw = args.optString("value", "").trim().lowercase()

        if (setting.isBlank()) {
            val err = errorResult("Thiếu tên cài đặt (setting). Hỗ trợ: wifi, bt, flashlight, dnd, brightness, volume.")
            logAction("toggle_setting", args.toString(), riskCode, "REJECTED", err.data.toString())
            return err
        }

        return try {
            val res = when (setting) {
                "flashlight", "flash", "đèn pin" -> {
                    val enable = when (valueRaw) {
                        "off", "disable", "tắt", "false", "0" -> false
                        else -> true
                    }
                    handleFlashlightToggle(enable)
                }
                "wifi" -> {
                    val panelIntent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(panelIntent)
                    ToolResult(
                        JSONObject()
                            .put("success", true)
                            .put("setting", "wifi")
                            .put("opened_settings", true)
                            .put("message", "Android 10+ không cho ứng dụng bật/tắt Wi-Fi trực tiếp; đã mở cài đặt Wi-Fi.")
                    )
                }
                "bt", "bluetooth" -> {
                    val intent = if (valueRaw == "on" || valueRaw == "enable" || valueRaw == "bật") {
                        Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE)
                    } else {
                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    }.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(intent)
                    ToolResult(
                        JSONObject()
                            .put("success", true)
                            .put("setting", "bluetooth")
                            .put("opened_settings", true)
                            .put("message", "Đã mở cài đặt Bluetooth.")
                    )
                }
                "dnd", "do_not_disturb", "không làm phiền" -> {
                    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    if (nm == null) {
                        errorResult("Không thể truy cập NotificationManager.")
                    } else if (!nm.isNotificationPolicyAccessGranted) {
                        errorResult("Chưa được cấp quyền Không làm phiền (Notification Policy Access). Vui lòng cấp quyền trong Cài đặt.")
                    } else {
                        val enable = valueRaw != "off" && valueRaw != "disable" && valueRaw != "tắt" && valueRaw != "false" && valueRaw != "0"
                        val filter = if (enable) {
                            NotificationManager.INTERRUPTION_FILTER_PRIORITY
                        } else {
                            NotificationManager.INTERRUPTION_FILTER_ALL
                        }
                        nm.setInterruptionFilter(filter)
                        ToolResult(
                            JSONObject()
                                .put("success", true)
                                .put("setting", "dnd")
                                .put("value", if (enable) "on" else "off")
                                .put("message", if (enable) "Đã bật chế độ Không làm phiền." else "Đã tắt chế độ Không làm phiền.")
                        )
                    }
                }
                "brightness", "độ sáng" -> {
                    if (!Settings.System.canWrite(ctx)) {
                        errorResult("Chưa được cấp quyền thay đổi cài đặt hệ thống (WRITE_SETTINGS). Vui lòng cấp quyền trong Cài đặt.")
                    } else {
                        val parsed = valueRaw.toIntOrNull()
                        val targetBrightness = when {
                            parsed != null -> ((parsed.coerceIn(0, 100) * 255) / 100)
                            valueRaw == "max" || valueRaw == "high" -> 255
                            valueRaw == "min" || valueRaw == "low" -> 25
                            else -> 128
                        }
                        Settings.System.putInt(
                            ctx.contentResolver,
                            Settings.System.SCREEN_BRIGHTNESS,
                            targetBrightness
                        )
                        ToolResult(
                            JSONObject()
                                .put("success", true)
                                .put("setting", "brightness")
                                .put("brightness_value", targetBrightness)
                                .put("message", "Đã đặt độ sáng màn hình (${(targetBrightness * 100) / 255}%).")
                        )
                    }
                }
                "volume", "âm lượng" -> {
                    val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    if (audioManager == null) {
                        errorResult("Không thể truy cập AudioManager.")
                    } else {
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val parsed = valueRaw.toIntOrNull()
                        val targetVol = when {
                            parsed != null -> ((parsed.coerceIn(0, 100) * maxVol) / 100)
                            valueRaw == "off" || valueRaw == "mute" || valueRaw == "tắt" -> 0
                            valueRaw == "max" || valueRaw == "high" -> maxVol
                            valueRaw == "on" || valueRaw == "medium" -> (maxVol / 2).coerceAtLeast(1)
                            else -> audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        }
                        audioManager.setStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            targetVol.coerceIn(0, maxVol),
                            AudioManager.FLAG_SHOW_UI
                        )
                        ToolResult(
                            JSONObject()
                                .put("success", true)
                                .put("setting", "volume")
                                .put("volume_index", targetVol)
                                .put("max_volume", maxVol)
                                .put("message", "Đã điều chỉnh âm lượng media ($targetVol/$maxVol).")
                        )
                    }
                }
                else -> {
                    errorResult("Cài đặt không hợp lệ: '$setting'. Hỗ trợ: wifi, bt, flashlight, dnd, brightness, volume.")
                }
            }
            val ok = res.data.optBoolean("success", false)
            Log.i(TAG, "toggle_setting setting=$setting value=$valueRaw success=$ok")
            logAction("toggle_setting", "$setting=$valueRaw", riskCode, if (ok) "ALLOWED" else "ERROR", res.data.toString())
            res
        } catch (e: SecurityException) {
            Log.w(TAG, "toggle_setting permission error for $setting: ${e.message}")
            val err = errorResult("Thiếu quyền để thay đổi cài đặt '$setting': ${e.message}")
            logAction("toggle_setting", "$setting=$valueRaw", riskCode, "ERROR", err.data.toString())
            err
        } catch (e: Exception) {
            Log.e(TAG, "toggle_setting failed for $setting: ${e.message}", e)
            val err = errorResult("Lỗi khi thay đổi cài đặt '$setting': ${e.message}")
            logAction("toggle_setting", "$setting=$valueRaw", riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private suspend fun executeSetTimer(args: JSONObject, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để đặt hẹn giờ.")
            logAction("set_timer", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }

        val label = args.optString("label", "").trim()
        val durationSeconds = if (args.has("duration_seconds") && args.optInt("duration_seconds", 0) > 0) {
            args.optInt("duration_seconds", 0)
        } else {
            parseDurationSeconds(args.optString("duration_str", args.optString("duration", "")))
        }

        if (durationSeconds <= 0) {
            val err = errorResult("Thời lượng hẹn giờ không hợp lệ. Vui lòng cung cấp duration_seconds hoặc duration_str (ví dụ: '5 phút', '1 giờ 30 phút').")
            logAction("set_timer", args.toString(), riskCode, "REJECTED", err.data.toString())
            return err
        }

        val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (alarmManager == null) {
            val err = errorResult("Không thể truy cập AlarmManager.")
            logAction("set_timer", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }

        return try {
            val triggerAtMs = clock.millis() + durationSeconds * 1000L
            val requestCode = (triggerAtMs % Int.MAX_VALUE).toInt()
            val intent = Intent(ctx, TimerReceiver::class.java).apply {
                putExtra(TimerReceiver.EXTRA_LABEL, label)
                putExtra(TimerReceiver.EXTRA_DURATION_SECONDS, durationSeconds)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                ctx,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
            }

            val humanDuration = formatDurationVi(durationSeconds)
            val msg = if (label.isNotBlank()) {
                "Đã đặt hẹn giờ '$label' trong $humanDuration."
            } else {
                "Đã đặt hẹn giờ $humanDuration."
            }
            Log.i(TAG, "set_timer duration=${durationSeconds}s label='$label' exact=$canExact")
            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("duration_seconds", durationSeconds)
                    .put("label", label)
                    .put("trigger_at_ms", triggerAtMs)
                    .put("exact", canExact)
                    .put("message", msg)
            )
            logAction("set_timer", "${durationSeconds}s label=$label", riskCode, "ALLOWED", res.data.toString())
            res
        } catch (e: Exception) {
            Log.e(TAG, "set_timer failed: ${e.message}", e)
            val err = errorResult("Không thể đặt hẹn giờ: ${e.message}")
            logAction("set_timer", args.toString(), riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private fun parseDurationSeconds(raw: String): Int {
        val text = raw.trim().lowercase()
        if (text.isBlank()) return 0
        text.toIntOrNull()?.let { return it }

        var total = 0
        val hourRegex = Regex("""(\d+)\s*(giờ|h|hour|hours)""")
        val minRegex = Regex("""(\d+)\s*(phút|p|m|min|minute|minutes)""")
        val secRegex = Regex("""(\d+)\s*(giây|s|sec|second|seconds)""")

        hourRegex.findAll(text).forEach { total += it.groupValues[1].toInt() * 3600 }
        minRegex.findAll(text).forEach { total += it.groupValues[1].toInt() * 60 }
        secRegex.findAll(text).forEach { total += it.groupValues[1].toInt() }
        return total
    }

    private fun formatDurationVi(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts.add("$h giờ")
        if (m > 0) parts.add("$m phút")
        if (s > 0) parts.add("$s giây")
        return parts.joinToString(" ").ifBlank { "$seconds giây" }
    }

    private suspend fun executeDeleteNote(args: JSONObject, riskCode: Int): ToolResult {
        val database = db
        if (database == null) {
            val err = errorResult("Database không khả dụng để xóa ghi chú.")
            logAction("delete_note", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }
        val noteId = args.optLong("note_id", args.optLong("id", -1L))
        val title = args.optString("title", "").trim()
        if (noteId <= 0L && title.isBlank()) {
            val err = errorResult("Cần cung cấp note_id hoặc title để xóa ghi chú.")
            logAction("delete_note", args.toString(), riskCode, "REJECTED", err.data.toString())
            return err
        }

        val deletedCount = withContext(ioDispatcher) {
            if (noteId > 0L) database.noteDao().deleteById(noteId)
            else database.noteDao().deleteByTitle(title)
        }

        return if (deletedCount > 0) {
            Log.i(TAG, "delete_note deleted=$deletedCount id=$noteId title='$title'")
            val res = ToolResult(
                JSONObject()
                    .put("success", true)
                    .put("deleted_count", deletedCount)
                    .put("message", "Đã xóa $deletedCount ghi chú.")
            )
            logAction("delete_note", "id=$noteId title=$title", riskCode, "ALLOWED", res.data.toString())
            res
        } else {
            val err = errorResult("Không tìm thấy ghi chú phù hợp để xóa.")
            logAction("delete_note", "id=$noteId title=$title", riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private suspend fun executeUpdateNote(args: JSONObject, riskCode: Int): ToolResult {
        val database = db
        if (database == null) {
            val err = errorResult("Database không khả dụng để cập nhật ghi chú.")
            logAction("update_note", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }
        val noteId = args.optLong("note_id", args.optLong("id", -1L))
        if (noteId <= 0L) {
            val err = errorResult("Thiếu note_id hợp lệ để cập nhật ghi chú.")
            logAction("update_note", args.toString(), riskCode, "REJECTED", err.data.toString())
            return err
        }
        val existing = withContext(ioDispatcher) { database.noteDao().getById(noteId) }
        if (existing == null) {
            val err = errorResult("Không tìm thấy ghi chú với ID $noteId.")
            logAction("update_note", "id=$noteId", riskCode, "ERROR", err.data.toString())
            return err
        }

        val newTitle = if (args.has("new_title")) args.optString("new_title").trim() else existing.title
        val newContent = if (args.has("new_content")) args.optString("new_content").trim() else existing.content
        if (SensitiveDataFilter.isSensitiveData(newTitle) || SensitiveDataFilter.isSensitiveData(newContent)) {
            val err = errorResult("Không thể cập nhật ghi chú chứa thông tin nhạy cảm (mật khẩu/thẻ/mã OTP).")
            logAction("update_note", "[REDACTED_SENSITIVE]", riskCode, "REJECTED", err.data.toString())
            return err
        }

        val updated = withContext(ioDispatcher) {
            database.noteDao().updateById(noteId, newTitle, newContent)
        }
        Log.i(TAG, "update_note id=$noteId updated=$updated")
        val res = ToolResult(
            JSONObject()
                .put("success", updated > 0)
                .put("note_id", noteId)
                .put("title", newTitle)
                .put("content", newContent)
                .put("message", if (updated > 0) "Đã cập nhật ghi chú #$noteId." else "Không có thay đổi.")
        )
        logAction("update_note", "id=$noteId title=$newTitle", riskCode, "ALLOWED", res.data.toString())
        return res
    }

    private suspend fun executeUpdateEvent(args: JSONObject, riskCode: Int): ToolResult {
        val ctx = context
        if (ctx == null) {
            val err = errorResult("Context không khả dụng để cập nhật sự kiện lịch.")
            logAction("update_event", args.toString(), riskCode, "ERROR", err.data.toString())
            return err
        }
        val eventId = args.optLong("event_id", args.optLong("id", -1L))
        if (eventId <= 0L) {
            val err = errorResult("Thiếu event_id hợp lệ để cập nhật sự kiện lịch.")
            logAction("update_event", args.toString(), riskCode, "REJECTED", err.data.toString())
            return err
        }
        val hasRead = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val hasWrite = ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (!hasRead || !hasWrite) {
            val err = errorResult("Chưa được cấp quyền đọc/ghi Lịch (READ_CALENDAR, WRITE_CALENDAR).")
            logAction("update_event", "id=$eventId", riskCode, "ERROR", err.data.toString())
            return err
        }

        val values = ContentValues()
        if (args.has("new_title")) {
            val newTitle = args.optString("new_title").trim()
            if (newTitle.isNotBlank()) values.put(CalendarContract.Events.TITLE, newTitle)
        }
        if (args.has("new_location")) {
            values.put(CalendarContract.Events.EVENT_LOCATION, args.optString("new_location").trim())
        }
        if (args.has("new_time")) {
            val rawTime = args.optString("new_time").trim()
            val newStartMs = rawTime.toLongOrNull()
                ?: runCatching { ZonedDateTime.parse(rawTime).toInstant().toEpochMilli() }.getOrNull()
                ?: ReminderScheduler(ctx, clock).parseTargetTime(rawTime)
            if (newStartMs != null && newStartMs > 0L) {
                values.put(CalendarContract.Events.DTSTART, newStartMs)
                values.put(CalendarContract.Events.DTEND, newStartMs + 3600_000L)
            }
        }
        if (values.size() == 0) {
            val err = errorResult("Không có trường nào để cập nhật (new_title, new_time, new_location).")
            logAction("update_event", "id=$eventId", riskCode, "REJECTED", err.data.toString())
            return err
        }

        return try {
            val rows = withContext(ioDispatcher) {
                val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
                ctx.contentResolver.update(uri, values, null, null)
            }
            if (rows > 0) {
                Log.i(TAG, "update_event id=$eventId rows=$rows")
                val res = ToolResult(
                    JSONObject()
                        .put("success", true)
                        .put("event_id", eventId)
                        .put("updated_rows", rows)
                        .put("message", "Đã cập nhật sự kiện lịch #$eventId.")
                )
                logAction("update_event", "id=$eventId", riskCode, "ALLOWED", res.data.toString())
                res
            } else {
                val err = errorResult("Không tìm thấy sự kiện lịch với ID $eventId.")
                logAction("update_event", "id=$eventId", riskCode, "ERROR", err.data.toString())
                err
            }
        } catch (e: Exception) {
            Log.e(TAG, "update_event failed id=$eventId: ${e.message}", e)
            val err = errorResult("Lỗi khi cập nhật sự kiện lịch: ${e.message}")
            logAction("update_event", "id=$eventId", riskCode, "ERROR", err.data.toString())
            err
        }
    }

    private suspend fun executeGetSystemHealth(): ToolResult = withContext(ioDispatcher) {
        val database = db ?: return@withContext errorResult("CSDL không khả dụng.")
        val ctx = context ?: return@withContext errorResult("Context không khả dụng.")
        val monitor = HealthMonitor(ctx, database)
        val snapshot = monitor.collectSnapshot()
        val openGaps = database.capabilityGapDao().getRecent(50)

        val gapsArray = JSONArray()
        for (gap in openGaps) {
            gapsArray.put(
                JSONObject()
                    .put("id", gap.id)
                    .put("capabilityName", gap.capabilityName)
                    .put("description", gap.description)
                    .put("frequency", gap.frequency)
                    .put("lastOccurredAt", gap.lastOccurredAt)
                    .put("severity", gap.severity)
            )
        }

        val snapshotJson = JSONObject()
            .put("id", snapshot.id)
            .put("timestamp", snapshot.timestamp)
            .put("ramUsedMb", snapshot.ramUsedMb)
            .put("ramTotalMb", snapshot.ramTotalMb)
            .put("batteryPercent", snapshot.batteryPercent)
            .put("thermalStatus", snapshot.thermalStatus)
            .put("networkStatus", snapshot.networkStatus)
            .put("activeProvider", snapshot.activeProvider)
            .put("errorRate", snapshot.errorRate)
            .put("lastError", snapshot.lastError)
            .put("healthStatus", snapshot.healthStatus.name)

        val data = JSONObject()
            .put("success", true)
            .put("snapshot", snapshotJson)
            .put("openGaps", gapsArray)
            .put("message", "Sức khỏe hệ thống: ${snapshot.healthStatus.name}. Số gap đang mở: ${openGaps.size}.")
        ToolResult(data)
    }

    private suspend fun executeListImprovementProposals(statusArg: String): ToolResult = withContext(ioDispatcher) {
        val database = db ?: return@withContext errorResult("CSDL không khả dụng.")
        val statusFilter = if (statusArg.isBlank()) "PENDING" else statusArg.uppercase()
        val proposals = if (statusFilter == "ALL") {
            database.improvementProposalDao().getAll()
        } else {
            database.improvementProposalDao().getByStatus(statusFilter)
        }

        val proposalsArray = JSONArray()
        for (p in proposals) {
            proposalsArray.put(
                JSONObject()
                    .put("id", p.id)
                    .put("title", p.title)
                    .put("description", p.description)
                    .put("evidenceJson", p.evidenceJson)
                    .put("impact", p.impact)
                    .put("cost", p.cost)
                    .put("requiredPermissions", p.requiredPermissions)
                    .put("testPlan", p.testPlan)
                    .put("rollbackPlan", p.rollbackPlan)
                    .put("status", p.status)
                    .put("createdAt", p.createdAt)
                    .put("reviewedAt", p.reviewedAt)
            )
        }

        val msg = "Tìm thấy ${proposals.size} đề xuất cải tiến (status=$statusFilter)."
        val data = JSONObject()
            .put("success", true)
            .put("statusFilter", statusFilter)
            .put("proposals", proposalsArray)
            .put("answer", msg)
            .put("message", msg)
        ToolResult(data)
    }

    private suspend fun executeReportMissingCapability(description: String, suggestedToolName: String): ToolResult = withContext(ioDispatcher) {
        val database = db ?: return@withContext errorResult("CSDL không khả dụng.")
        val capabilityName = when {
            suggestedToolName.isNotBlank() && suggestedToolName != "missing_tool" && suggestedToolName != "missing_feature" -> suggestedToolName
            description.contains("ảnh", ignoreCase = true) || description.contains("chụp", ignoreCase = true) -> "take_photo"
            else -> "missing_feature"
        }
        Log.d("ToolExecutor", "Prompt-Update: report_missing_capability mapped to '$capabilityName'")
        val desc = if (description.isNotBlank()) description.take(200) else "Yêu cầu tính năng chưa hỗ trợ '$capabilityName'"

        val dao = database.capabilityGapDao()
        val existing = dao.getByName(capabilityName)
        val now = System.currentTimeMillis()
        val newFreq = (existing?.frequency ?: 0) + 1
        val severity = when {
            newFreq > 10 -> "CRITICAL"
            newFreq >= 6 -> "HIGH"
            newFreq >= 3 -> "MEDIUM"
            else -> "LOW"
        }

        val gap = CapabilityGapEntity(
            id = existing?.id ?: 0L,
            capabilityName = capabilityName,
            description = desc,
            frequency = newFreq,
            lastOccurredAt = now,
            severity = severity
        )

        dao.insert(gap)
        Log.d("CapabilityGap", "Detected missing capability: $capabilityName, freq=${gap.frequency}")
        val msg = "Đã ghi nhận yêu cầu thiếu năng lực '$capabilityName'."
        val data = JSONObject()
            .put("success", true)
            .put("ok", true)
            .put("capabilityName", capabilityName)
            .put("frequency", newFreq)
            .put("severity", severity)
            .put("answer", msg)
            .put("message", msg)
        ToolResult(data)
    }
}
