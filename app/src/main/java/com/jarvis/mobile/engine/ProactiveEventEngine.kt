package com.jarvis.mobile.engine

import android.content.Context
import android.util.Log
import com.jarvis.mobile.core.di.AppContainer
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.domain.notification.NotificationCategory
import com.jarvis.mobile.domain.notification.NotificationSpeechFormatter
import com.jarvis.mobile.domain.proactive.EventImportanceScorer
import com.jarvis.mobile.domain.proactive.ProactiveDecision
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.voice.persona.VoicePersona
import com.jarvis.mobile.voice.service.JarvisService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

class ProactiveEventEngine(
    private val context: Context,
    private val db: JarvisDatabase? = null,
    private var brain: Brain? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    private val scope = CoroutineScope(ioDispatcher)
    private val lastEventTimes = ConcurrentHashMap<String, Long>()
    private val recentEventCounts = ConcurrentHashMap<String, Int>()
    private val groupedEvents = mutableListOf<Pair<Long, String>>()
    private var lastGroupFlushTime = 0L

    /** Bật bypass Cooldown để test liên tục nhiều sự kiện. */
    var isTestMode: Boolean = false

    companion object {
        private const val TAG = "ProactiveEventEngine"
        private const val DEFAULT_COOLDOWN_MS = 15 * 60 * 1000L // 15 phút

        @Volatile
        private var INSTANCE: ProactiveEventEngine? = null

        fun getInstance(context: Context, db: JarvisDatabase? = null, brain: Brain? = null, settingsRepository: SettingsRepository? = null): ProactiveEventEngine {
            val appCtx = runCatching { context.applicationContext ?: context }.getOrDefault(context)
            val repo = settingsRepository ?: runCatching { SettingsRepositoryImpl(appCtx) }.getOrNull()
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ProactiveEventEngine(appCtx, db, brain, repo).also { INSTANCE = it }
            }
        }
    }

    fun setBrain(brain: Brain) {
        this.brain = brain
    }

    private suspend fun logAudit(eventType: String, decision: String, details: String) {
        try {
            val database = db ?: try { JarvisDatabase.getInstance(context) } catch (_: Exception) { null }
            val logEntity = LogEntity(
                userId = "system",
                action = "PROACTIVE_$eventType",
                details = details,
                riskLevel = 0,
                decision = decision,
                result = "OK",
                timestamp = System.currentTimeMillis()
            )
            database?.logDao()?.insert(logEntity)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to write proactive audit log: ${e.message}")
        }
    }

    suspend fun getProactiveAuditLog(limit: Int = 20): List<LogEntity> = withContext(ioDispatcher) {
        val database = db ?: try { JarvisDatabase.getInstance(context) } catch (_: Exception) { null }
        database?.logDao()?.getProactiveLogs(limit).orEmpty()
    }

    fun onEventOccurred(eventType: String, value: String) {
        scope.launch {
            try {
                Log.d(TAG, "Event received: $eventType. Checking cooldown")
                val now = System.currentTimeMillis()

                if (eventType == "BLUETOOTH_DISCONNECTED") {
                    val lastConnectTime = lastEventTimes["BLUETOOTH_CONNECTED"] ?: 0L
                    if (!isTestMode && now - lastConnectTime < 2000L) {
                        Log.i(TAG, "BLUETOOTH_DISCONNECTED skipped: received within 2s of BLUETOOTH_CONNECTED (bounce)")
                        logAudit(eventType, "SKIPPED", "skipped: bluetooth connect/disconnect bounce (<2s)")
                        return@launch
                    }
                }

                val lastTime = lastEventTimes[eventType] ?: 0L
                val millisSinceLast = if (lastTime == 0L) Long.MAX_VALUE else (now - lastTime)
                val repeatCount = if (millisSinceLast < EventImportanceScorer.GROUP_WINDOW_MS) {
                    (recentEventCounts[eventType] ?: 0)
                } else {
                    0
                }
                val scored = EventImportanceScorer.score(
                    eventType = eventType,
                    value = value,
                    snapshot = null,
                    recentRepeatCount = repeatCount,
                    millisSinceLastSameType = millisSinceLast
                )

                if (!isTestMode && scored.decision == ProactiveDecision.SKIP) {
                    Log.d(TAG, "Event $eventType skipped: score=${scored.score} reason=${scored.reason}")
                    logAudit(eventType, "SKIPPED", "score=${scored.score} decision=SKIP reason=${scored.reason}")
                    return@launch
                }

                if (!isTestMode && scored.decision == ProactiveDecision.GROUP) {
                    val summaryToSpeak = synchronized(groupedEvents) {
                        groupedEvents.removeAll { now - it.first > EventImportanceScorer.GROUP_WINDOW_MS }
                        groupedEvents += now to eventType
                        if (groupedEvents.size >= 2 && now - lastGroupFlushTime >= EventImportanceScorer.GROUP_WINDOW_MS) {
                            lastGroupFlushTime = now
                            val types = groupedEvents.map { it.second }
                            groupedEvents.clear()
                            EventImportanceScorer.summarizeGroupedEvents(
                                types,
                                VoicePersona.resolveCapitalizedAddress(null, null)
                            )
                        } else {
                            null
                        }
                    }
                    logAudit(eventType, "GROUPED", "score=${scored.score} decision=GROUP reason=${scored.reason}")
                    if (!summaryToSpeak.isNullOrBlank()) {
                        JarvisService.speakProactiveMessage(context, summaryToSpeak)
                    }
                    return@launch
                }

                recentEventCounts[eventType] = repeatCount + 1

                val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val (quietStart, quietEnd) = try {
                    settingsRepository?.getQuietHours() ?: Pair(-1, -1)
                } catch (_: Exception) {
                    Pair(-1, -1)
                }

                val isCritical = eventType == "BATTERY_CRITICAL" ||
                        eventType == "THERMAL_CRITICAL" ||
                        (eventType == "BATTERY_LOW" && (value.toIntOrNull() ?: 100) < 5)

                if (!isCritical && isWithinQuietHours(quietStart, quietEnd, currentHour)) {
                    Log.i(TAG, "Event $eventType skipped: quiet hours ($quietStart:00 - $quietEnd:00)")
                    logAudit(eventType, "SKIPPED", "skipped: quiet hours")
                    return@launch
                }

                // Check Room DB for manual rules first
                val database = db ?: try { JarvisDatabase.getInstance(context) } catch (_: Exception) { null }
                val ruleDao = database?.proactiveRuleDao()
                val rules = ruleDao?.getEnabledRulesByEventType(eventType).orEmpty()

                var manualRuleMatched = false
                for (rule in rules) {
                    if (!evaluateCondition(rule.eventType, rule.condition, value)) continue
                    if (isWithinQuietHours(rule.quietHoursStart, rule.quietHoursEnd, currentHour)) continue
                    val ruleCooldownMs = rule.cooldownMinutes * 60 * 1000L
                    if (!isTestMode && now - rule.lastTriggeredAt < ruleCooldownMs) continue

                    ruleDao?.updateLastTriggeredAt(rule.id, now)
                    lastEventTimes[eventType] = now
                    manualRuleMatched = true
                    Log.i(TAG, "Proactive rule triggered: '${rule.name}'")
                    logAudit(eventType, "ALLOWED", "triggered: ${rule.actionSpeakText}")
                    JarvisService.speakProactiveMessage(context, rule.actionSpeakText)
                    break
                }

                if (manualRuleMatched) return@launch

                // Rate limiting check for Event-Triggered LLM Proactive Assistant
                lastEventTimes[eventType] = now
                Log.d(TAG, "Cooldown passed for $eventType, invoking Local LLM")

                val activeBrain = brain ?: try { AppContainer(context).brain } catch (_: Exception) { null }
                if (activeBrain == null) {
                    Log.w(TAG, "Brain instance not available for proactive event $eventType")
                    logAudit(eventType, "SKIPPED", "skipped: brain unavailable")
                    return@launch
                }

                // Auto-trigger any conditional Bixby Routine matching this system event
                runCatching {
                    val matchingRoutines = com.jarvis.mobile.bixby.BixbyQuickCommands.listAll(context)
                        .filter { it.enabled && it.conditionEvent.equals(eventType, ignoreCase = true) }
                    for (routine in matchingRoutines) {
                        Log.i(TAG, "Auto-running conditional routine '${routine.name}' on event=$eventType")
                        activeBrain.ask(
                            UserInput(
                                text = "Chạy lệnh nhanh ${routine.name}",
                                source = "ROUTINE",
                                channel = "background"
                            )
                        )
                    }
                }.onFailure { e ->
                    Log.w(TAG, "Conditional routine auto-trigger failed: ${e.message}")
                }

                val promptText = when (eventType) {
                    "BATTERY_LOW" -> "Hệ thống báo cáo: Pin đã tụt xuống $value%. Hãy phản hồi với tư cách quản gia để nhắc nhở chủ nhân."
                    "BATTERY_CRITICAL" -> "Hệ thống báo cáo khẩn cấp: Pin sắp cạn kiệt (chỉ còn $value%). Hãy phản hồi khẩn cấp với tư cách quản gia để yêu cầu cắm sạc ngay."
                    "NETWORK_LOST" -> "Hệ thống báo cáo: Mất kết nối Internet. Hãy phản hồi với tư cách quản gia để thông báo chủ nhân."
                    "THERMAL_HIGH" -> "Hệ thống báo cáo: Thiết bị đang bị quá nhiệt. Hãy phản hồi với tư cách quản gia để khuyên chủ nhân tạm nghỉ sử dụng."
                    "THERMAL_CRITICAL" -> "Hệ thống báo cáo khẩn cấp: Thiết bị quá nhiệt nghiêm trọng ($value). Hãy khuyên chủ nhân tắt ứng dụng và để máy nghỉ ngay."
                    "POWER_CONNECTED" -> "Hệ thống báo cáo: Thiết bị vừa được cắm sạc. Hãy phản hồi với tư cách quản gia."
                    "POWER_DISCONNECTED" -> "Hệ thống báo cáo: Thiết bị vừa ngắt kết nối sạc. Hãy phản hồi với tư cách quản gia."
                    "BLUETOOTH_CONNECTED" -> "Hệ thống báo cáo: Đã kết nối thiết bị tai nghe $value. Hãy phản hồi với tư cách quản gia."
                    "BLUETOOTH_DISCONNECTED" -> "Hệ thống báo cáo: Mất kết nối thiết bị Bluetooth $value. Hãy phản hồi với tư cách quản gia."
                    "CALENDAR_UPCOMING" -> "Hệ thống báo cáo: $value. Hãy phản hồi với tư cách quản gia để thông báo sự kiện sắp tới cho chủ nhân."
                    else -> "Hệ thống báo cáo: Sự kiện $eventType ($value). Hãy phản hồi ngắn gọn với tư cách quản gia."
                }

                val userInput = UserInput(
                    text = promptText,
                    source = "PROACTIVE",
                    channel = "background"
                )

                // Background notifications have no authenticated speaker context; do not
                // impersonate owner1 or disclose owner1's custom name to whoever is nearby.
                val addr = VoicePersona.resolveCapitalizedAddress(null, null)
                val title = VoicePersona.resolveOwnerTitle(null, null)
                val fallbackText = when (eventType) {
                    "BATTERY_LOW" -> "$addr, dung lượng pin đang ở mức $value%, xin $title lưu ý cắm sạc."
                    "BATTERY_CRITICAL" -> "$addr, dung lượng pin sắp cạn chỉ còn $value%, $title cần cắm sạc ngay lập tức."
                    "NETWORK_LOST" -> "$addr, thiết bị vừa mất kết nối mạng."
                    "THERMAL_HIGH" -> "$addr, thiết bị đang quá nhiệt, tôi khuyên $title nên tạm nghỉ sử dụng."
                    "THERMAL_CRITICAL" -> "$addr, thiết bị đang ở nhiệt độ rất cao, $title cần để máy nghỉ ngay."
                    "POWER_CONNECTED" -> "$addr, thiết bị đã được cắm sạc."
                    "POWER_DISCONNECTED" -> "$addr, thiết bị đã ngắt sạc."
                    "BLUETOOTH_CONNECTED" -> if (value == "bluetooth") "$addr, đã kết nối thành công với thiết bị Bluetooth." else "$addr, đã kết nối thành công với tai nghe $value."
                    "BLUETOOTH_DISCONNECTED" -> "$addr, thiết bị Bluetooth đã ngắt kết nối."
                    "CALENDAR_UPCOMING" -> "$addr, $value."
                    else -> "$addr, hệ thống vừa ghi nhận sự kiện $eventType."
                }

                Log.d(TAG, "Calling Brain.ask() for event $eventType")
                val reply = try {
                    activeBrain.ask(userInput)
                } catch (e: Exception) {
                    Log.d(TAG, "Brain.ask() failed for event $eventType: ${e.message}", e)
                    null
                }
                val replyText = reply?.text.orEmpty()
                Log.d(TAG, "Brain.ask() returned for event $eventType: isError=${reply?.isError}, hasText=${replyText.isNotBlank()}")

                val finalSpeakText = if (reply != null && !reply.isError && replyText.isNotBlank() && !replyText.contains("gián đoạn") && !replyText.contains("kết nối")) {
                    replyText
                } else {
                    Log.d(TAG, "Local LLM reply empty/error for event $eventType, using fallback text")
                    fallbackText
                }

                Log.i(TAG, "Proactive LLM reply ready for event $eventType (length=${finalSpeakText.length}, score=${scored.score})")
                val suggestionNote = if (scored.suggestionOnly && !scored.suggestedAction.isNullOrBlank()) {
                    " suggestion_only=${scored.suggestedAction}"
                } else {
                    ""
                }
                logAudit(eventType, "ALLOWED", "score=${scored.score} decision=SPEAK_NOW reason=${scored.reason}$suggestionNote triggered: $finalSpeakText")
                JarvisService.speakProactiveMessage(context, finalSpeakText)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing proactive event $eventType: ${e.message}", e)
            }
        }
    }

    fun onNotificationReceived(packageName: String, title: String, text: String) {
        scope.launch {
            try {
                Log.d(TAG, "Notification received from $packageName. Checking cooldown")
                val eventKey = "NOTIFICATION:$packageName"
                val now = System.currentTimeMillis()
                val lastTime = lastEventTimes[eventKey] ?: 0L

                if (!isTestMode && now - lastTime < DEFAULT_COOLDOWN_MS) {
                    Log.d(TAG, "Notification from $packageName skipped: within 15-minute cooldown")
                    logAudit("NOTIFICATION:$packageName", "SKIPPED", "skipped: cooldown")
                    return@launch
                }
                lastEventTimes[eventKey] = now
                Log.d(TAG, "Cooldown passed for notification from $packageName, invoking Local LLM")

                val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val (quietStart, quietEnd) = try {
                    settingsRepository?.getQuietHours() ?: Pair(-1, -1)
                } catch (_: Exception) {
                    Pair(-1, -1)
                }

                if (isWithinQuietHours(quietStart, quietEnd, currentHour)) {
                    Log.i(TAG, "Notification from $packageName skipped: quiet hours ($quietStart:00 - $quietEnd:00)")
                    logAudit("NOTIFICATION:$packageName", "SKIPPED", "skipped: quiet hours")
                    return@launch
                }

                val activeBrain = brain ?: try { AppContainer(context).brain } catch (_: Exception) { null }
                if (activeBrain == null) {
                    logAudit("NOTIFICATION:$packageName", "SKIPPED", "skipped: brain unavailable")
                    return@launch
                }

                val appName = when {
                    packageName.contains("zalo", ignoreCase = true) -> "Zalo"
                    packageName.contains("telegram", ignoreCase = true) -> "Telegram"
                    packageName.contains("orca", ignoreCase = true) || packageName.contains("messenger", ignoreCase = true) -> "Messenger"
                    packageName.contains("whatsapp", ignoreCase = true) -> "WhatsApp"
                    else -> packageName
                }

                val promptText = "Hệ thống báo cáo: Có thông báo mới từ ứng dụng $appName. Tiêu đề: $title. Nội dung: $text. Hãy phản hồi với tư cách quản gia để thông báo chủ nhân nếu đây là thông tin quan trọng."

                val userInput = UserInput(
                    text = promptText,
                    source = "PROACTIVE",
                    channel = "background"
                )

                val notifAddr = VoicePersona.resolveCapitalizedAddress(null, null)
                val fallbackText = "$notifAddr, có thông báo mới từ ứng dụng $appName."

                Log.d(TAG, "Calling Brain.ask() for notification from $packageName")
                val reply = try {
                    activeBrain.ask(userInput)
                } catch (e: Exception) {
                    Log.d(TAG, "Brain.ask() failed for notification from $packageName: ${e.message}", e)
                    null
                }
                Log.d(TAG, "Brain.ask() returned for notification from $packageName: isError=${reply?.isError}, hasText=${!reply?.text.isNullOrBlank()}")

                val finalSpeakText = if (reply != null && !reply.isError && reply.text.isNotBlank() && !reply.text.contains("Không thể kết nối")) {
                    reply.text
                } else {
                    fallbackText
                }

                Log.i(TAG, "Proactive notification reply ready from $packageName (length=${finalSpeakText.length})")
                logAudit("NOTIFICATION:$packageName", "ALLOWED", "triggered: $finalSpeakText")
                JarvisService.speakProactiveMessage(context, finalSpeakText)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing notification event from $packageName: ${e.message}", e)
            }
        }
    }

    fun onNotificationCategoryReceived(category: NotificationCategory, packageName: String, title: String, text: String) {
        scope.launch {
            try {
                if (category == NotificationCategory.ADVERTISEMENT) {
                    Log.i(TAG, "Notification from $packageName classified as ADVERTISEMENT -> skipped")
                    logAudit("NOTIFICATION:$packageName", "SKIPPED", "skipped: advertisement")
                    return@launch
                }

                val eventKey = "NOTIFICATION:$packageName:$category"
                val now = System.currentTimeMillis()
                val lastTime = lastEventTimes[eventKey] ?: 0L

                if (!isTestMode && now - lastTime < DEFAULT_COOLDOWN_MS) {
                    Log.d(TAG, "Notification from $packageName ($category) skipped: within 15-minute cooldown")
                    logAudit("NOTIFICATION:$packageName", "SKIPPED", "skipped: cooldown")
                    return@launch
                }
                lastEventTimes[eventKey] = now

                val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val (quietStart, quietEnd) = try {
                    settingsRepository?.getQuietHours() ?: Pair(-1, -1)
                } catch (_: Exception) {
                    Pair(-1, -1)
                }

                if (isWithinQuietHours(quietStart, quietEnd, currentHour)) {
                    Log.i(TAG, "Notification Category $category from $packageName skipped: quiet hours")
                    logAudit("NOTIFICATION:$packageName", "SKIPPED", "skipped: quiet hours")
                    return@launch
                }

                val verifiedOwnerId = JarvisService.activeInstance?.getVerifiedOwnerId()
                val isOwnerAuthenticated = verifiedOwnerId != null
                val addr = if (isOwnerAuthenticated) {
                    VoicePersona.resolveCapitalizedAddress(verifiedOwnerId, null)
                } else {
                    VoicePersona.resolveCapitalizedAddress(null, null)
                }
                val baseSpeakText = NotificationSpeechFormatter.formatSpeech(
                    category = category,
                    packageName = packageName,
                    title = title,
                    text = text,
                    isOwner = isOwnerAuthenticated,
                    address = addr
                )
                if (baseSpeakText == null) {
                    Log.i(TAG, "Notification Category $category from $packageName suppressed by formatter")
                    logAudit("NOTIFICATION:$packageName", "SKIPPED", "skipped: suppressed")
                    return@launch
                }

                // For verified owner real messages, try a fast 1-sentence natural butler paraphrase
                val activeBrain = brain
                val speakText = if (isOwnerAuthenticated && category == NotificationCategory.REAL_MESSAGE && activeBrain != null && text.isNotBlank()) {
                    val llmSummary = runCatching {
                        kotlinx.coroutines.withTimeoutOrNull(2500L) {
                            activeBrain.generatePlainText(
                                "Tóm tắt thông báo tin nhắn sau thành ĐÚNG 1 câu ngắn tự nhiên theo phong thái quản gia JARVIS " +
                                    "(xưng 'tôi', mở đầu bằng '$addr', không dùng từ 'ạ', không chép nguyên văn dài dòng, tối đa 22 từ). " +
                                    "Người gửi: '$title'. Nội dung: '$text'."
                            )
                        }
                    }.getOrNull()?.trim()
                    if (!llmSummary.isNullOrBlank()) llmSummary else baseSpeakText
                } else {
                    baseSpeakText
                }

                val modeLabel = if (isOwnerAuthenticated) "OWNER" else "GUEST"
                Log.i(TAG, "Notification Category $category mode=$modeLabel -> speaking (length=${speakText.length})")
                logAudit("NOTIFICATION:$packageName", "ALLOWED", "mode=$modeLabel triggered: $speakText")
                val appLabel = runCatching {
                    val pm = context.packageManager
                    pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
                }.getOrDefault(packageName.substringAfterLast('.'))
                JarvisService.showNotificationOverlay(
                    context = context,
                    category = category,
                    appLabel = appLabel,
                    title = title,
                    body = text,
                    speakText = speakText
                )
                JarvisService.speakProactiveMessage(context, speakText)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing notification category $category from $packageName: ${e.message}", e)
            }
        }
    }

    fun evaluateCondition(eventType: String, condition: String, value: String): Boolean {
        val cond = condition.trim()
        if (cond.isBlank()) return true
        if (eventType == "BATTERY_LOW") {
            val currentLevel = value.toIntOrNull() ?: return true
            if (cond.startsWith("<=")) {
                val threshold = cond.removePrefix("<=").trim().toIntOrNull() ?: 20
                return currentLevel <= threshold
            } else if (cond.startsWith("<")) {
                val threshold = cond.removePrefix("<").trim().toIntOrNull() ?: 20
                return currentLevel < threshold
            }
        }
        return true
    }

    fun isWithinQuietHours(startHour: Int, endHour: Int, currentHour: Int): Boolean {
        if (startHour < 0 || endHour < 0) return false
        if (startHour == 0 && endHour >= 23) return true
        return if (startHour < endHour) {
            currentHour in startHour until endHour
        } else if (startHour > endHour) {
            currentHour >= startHour || currentHour < endHour
        } else {
            false
        }
    }

    private suspend fun getOwnerName(ownerId: Int = 1): String? = withContext(ioDispatcher) {
        runCatching {
            SpeakersDatabase.getInstance(context).ownerTemplateDao().getTemplateById(ownerId)?.name
        }.getOrNull()
    }
}
