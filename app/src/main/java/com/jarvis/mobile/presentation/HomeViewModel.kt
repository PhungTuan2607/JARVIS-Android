package com.jarvis.mobile.presentation

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.brain.LocalBrain
import com.jarvis.mobile.data.backup.BackupManager
import com.jarvis.mobile.data.backup.BackupResult
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.local.entity.ApiUsageEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.SpeakerEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import com.jarvis.mobile.data.repository.ChatRepositoryImpl
import com.jarvis.mobile.data.repository.MemoryRepositoryImpl
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.data.repository.UsageRepositoryImpl
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.data.security.SpeakerCipher
import com.jarvis.mobile.data.security.DatabaseCorruptedException
import com.jarvis.mobile.domain.model.ApprovalItem
import com.jarvis.mobile.domain.model.GeminiUsage
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import com.jarvis.mobile.domain.model.SessionPreview
import com.jarvis.mobile.domain.model.ToolLogItem
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.domain.model.VoiceOption
import com.jarvis.mobile.domain.model.VoiceSettings
import com.jarvis.mobile.domain.model.WakeSettings
import com.jarvis.mobile.domain.repository.ChatRepository
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.tools.ToolExecutor
import com.jarvis.mobile.voice.VoiceManager
import com.jarvis.mobile.voice.model.VoiceState
import com.jarvis.mobile.voice.model.VoiceStatus
import com.jarvis.mobile.voice.service.JarvisService
import com.jarvis.mobile.voice.service.JarvisState
import com.jarvis.mobile.voice.stt.AndroidSpeechToText
import com.jarvis.mobile.voice.tts.AndroidTextToSpeech
import com.jarvis.mobile.voice.tts.VoiceProfileManager
import com.jarvis.mobile.voice.verifier.MultiPhraseEnrollmentManager
import com.jarvis.mobile.voice.verifier.ONNXSpeakerVerifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONObject
import java.time.LocalDate

class HomeViewModel @JvmOverloads constructor(
    application: Application,
    brainOverride: Brain? = null,
    voiceControllerOverride: JarvisVoiceController? = null,
    toolExecutorOverride: ToolExecutor? = null,
    dbOverride: JarvisDatabase? = null,
    chatRepoOverride: ChatRepository? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val ownerSessionOverride: (() -> Boolean)? = null,
    private val bindServiceToViewModel: Boolean = true
) : AndroidViewModel(application), HomeActions {

    sealed interface EnrollmentUiState {
        data object Idle : EnrollmentUiState
        data class Recording(val phraseIndex: Int, val total: Int) : EnrollmentUiState
        data object Processing : EnrollmentUiState
        data class Success(val message: String) : EnrollmentUiState
        data class Error(val message: String) : EnrollmentUiState
    }

    companion object {
        private const val TAG = "HomeViewModel"
    }

    sealed class BackupEvent {
        data class RequestExport(val defaultFileName: String, val onComplete: () -> Unit) : BackupEvent()
        data class RequestImport(val onComplete: () -> Unit) : BackupEvent()
        data class Message(val text: String) : BackupEvent()
    }

    private var databaseInitializationFailed = false
    private var databaseInitializationError = "Database not initialized"
    private val db: JarvisDatabase? = dbOverride ?: try {
        JarvisDatabase.getInstance(application)
    } catch (e: DatabaseCorruptedException) {
        databaseInitializationFailed = true
        databaseInitializationError = "Không thể mở DB. Vui lòng khôi phục từ backup hoặc xoá dữ liệu app."
        Log.e("DatabaseInit", databaseInitializationError, e)
        null
    } catch (e: Exception) {
        databaseInitializationFailed = true
        Log.e(TAG, "Database initialization failed", e)
        null
    }
    private val chatRepo: ChatRepository? = chatRepoOverride ?: db?.let { ChatRepositoryImpl(it) }
    private val settingsRepo: SettingsRepository? = try { SettingsRepositoryImpl(application) } catch (_: Exception) { null }
    private val memoryRepo = db?.let { MemoryRepositoryImpl(it) }
    private val usageRepo = db?.let { UsageRepositoryImpl(it) }

    private val toolExecutor = toolExecutorOverride ?: ToolExecutor(
        db = db,
        context = application
    )

    private val brain: Brain = brainOverride ?: LocalBrain(
        apiKey = BuildConfig.GEMINI_API_KEY,
        model = BuildConfig.GEMINI_MODEL,
        thinkingLevel = BuildConfig.GEMINI_THINKING_LEVEL,
        toolExecutor = toolExecutor,
        settingsRepository = settingsRepo,
        memoryRepository = memoryRepo,
        usageRepository = usageRepo
    )

    private val voiceController: JarvisVoiceController =
        voiceControllerOverride ?: createVoiceController(application)

    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()
    private val _isOwner = MutableStateFlow(false)
    val isOwner: StateFlow<Boolean> = _isOwner.asStateFlow()
    private val _enrollmentState = MutableStateFlow<EnrollmentUiState>(EnrollmentUiState.Idle)
    val enrollmentState: StateFlow<EnrollmentUiState> = _enrollmentState.asStateFlow()
    private val _isOwnerVoiceEnrolled = MutableStateFlow(false)
    val isOwnerVoiceEnrolled: StateFlow<Boolean> = _isOwnerVoiceEnrolled.asStateFlow()
    private val _todos = MutableStateFlow<List<TodoEntity>>(emptyList())
    val todos: StateFlow<List<TodoEntity>> = _todos.asStateFlow()
    private val _notes = MutableStateFlow<List<NoteEntity>>(emptyList())
    val notes: StateFlow<List<NoteEntity>> = _notes.asStateFlow()
    private val _reminders = MutableStateFlow<List<ReminderEntity>>(emptyList())
    val reminders: StateFlow<List<ReminderEntity>> = _reminders.asStateFlow()

    private val _backupEvents = MutableSharedFlow<BackupEvent>(extraBufferCapacity = 4)
    val backupEvents: SharedFlow<BackupEvent> = _backupEvents.asSharedFlow()

    private var sendMessageJob: Job? = null
    private var ownerEnrollmentJob: Job? = null
    private var serviceStateJob: Job? = null
    private var serviceAudioJob: Job? = null
    private var serviceConvJob: Job? = null
    private var boundService: JarvisService? = null
    private var isServiceBound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? JarvisService.LocalBinder ?: return
            val s = binder.getService()
            boundService = s
            isServiceBound = true

            serviceStateJob?.cancel()
            serviceStateJob = viewModelScope.launch {
                s.state.collect { svcState ->
                    _ui.value = _ui.value.copy(state = svcState)
                }
            }

            serviceAudioJob?.cancel()
            serviceAudioJob = viewModelScope.launch {
                s.audioLevel.collect { level ->
                    _ui.value = _ui.value.copy(audioLevel = level)
                }
            }

            serviceConvJob?.cancel()
            serviceConvJob = viewModelScope.launch {
                s.conversationVersion.collect { version ->
                    if (version > 0L) {
                        loadInitialData()
                    }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
            isServiceBound = false
            serviceStateJob?.cancel()
            serviceAudioJob?.cancel()
            serviceConvJob?.cancel()
        }
    }

    init {
        if (databaseInitializationFailed) {
            _ui.value = _ui.value.copy(state = JarvisState.Error(databaseInitializationError))
        }
        voiceController.initialize()
        observeSettings()
        loadInitialData()
        observeTasks()
        if (bindServiceToViewModel) bindJarvisService()
        viewModelScope.launch(Dispatchers.IO) {
            _isOwnerVoiceEnrolled.value = try {
                SpeakersDatabase.getInstance(getApplication()).speakerDao().getOwnerSpeaker() != null
            } catch (e: Exception) {
                Log.e(TAG, "Unable to read owner voice enrollment status", e)
                false
            }
        }
        viewModelScope.launch {
            while (isActive) {
                _isOwner.value = isOwnerSessionAuthenticated()
                delay(1_000)
            }
        }
    }

    private fun isOwnerSessionAuthenticated(): Boolean = try {
        ownerSessionOverride?.invoke() ?: (boundService?.isOwnerSessionAuthenticated() == true)
    } catch (_: Exception) {
        false
    }

    private fun bindJarvisService() {
        try {
            val app = getApplication<Application>()
            val intent = Intent(app, JarvisService::class.java)
            app.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to bind JarvisService: ${e.message}")
        }
    }

    private fun observeSettings() {
        val availableProfiles = VoiceProfileManager.getAvailableProfiles().map {
            VoiceOption(it.id, it.name)
        }
        _ui.value = _ui.value.copy(
            voice = _ui.value.voice.copy(voices = availableProfiles)
        )
        settingsRepo?.let { repo ->
            viewModelScope.launch {
                repo.wakeSettingsFlow.collect { wake ->
                    _ui.value = _ui.value.copy(wake = wake)
                }
            }
            viewModelScope.launch {
                repo.voiceSettingsFlow.collect { voice ->
                    _ui.value = _ui.value.copy(
                        voice = voice.copy(voices = availableProfiles)
                    )
                    voiceController.setVoiceProfile(voice.rate, voice.pitch)
                }
            }
        }
    }

    fun loadInitialData() {
        viewModelScope.launch(ioDispatcher) {
            val database = db ?: return@launch
            val repo = chatRepo ?: return@launch
            val messages = repo.getActiveSessionMessages()
            val sessions = repo.getAllSessions(_ui.value.searchQuery)
            val currentSummary = sessions.firstOrNull { it.isCurrent }
            val quickCalls = repo.getRecentQuickCalls()
            val logs = database.logDao().getRecent(50).map {
                ToolLogItem(
                    id = it.id,
                    tool = it.action,
                    detail = it.details,
                    risk = it.riskLevel,
                    decision = it.decision,
                    at = it.timestamp
                )
            }
            val logCount24h = logs.count { it.at >= System.currentTimeMillis() - (24L * 60 * 60 * 1000) }
            val todayStr = LocalDate.now().toString()
            val usageEntity = database.apiUsageDao().getByDate(todayStr)
            val geminiUsage = usageEntity?.toGeminiUsage() ?: GeminiUsage(0.0, 0, BuildConfig.GEMINI_DAILY_CALL_CAP, 0)

            database.approvalDao().expireOld()
            val pendingApprovals = database.approvalDao().getPendingActive().map {
                ApprovalItem(
                    id = it.id,
                    toolName = it.toolName,
                    details = it.details,
                    createdAt = it.createdAt,
                    expiresAt = it.expiresAt
                )
            }
            val memories = database.memoryDao().getAll()

            withContext(mainDispatcher) {
                _ui.value = _ui.value.copy(
                    messages = messages,
                    sessions = sessions,
                    currentSession = currentSummary,
                    quickCalls = quickCalls,
                    toolLogs = logs,
                    toolLogCount24h = logCount24h,
                    usage = geminiUsage,
                    pendingApprovals = pendingApprovals,
                    memories = memories
                )
            }
        }
    }

    private fun observeTasks() {
        val database = db ?: return
        viewModelScope.launch {
            database.todoDao().getAll().collect { list ->
                _todos.value = list
                _ui.value = _ui.value.copy(todos = list)
            }
        }
        viewModelScope.launch {
            database.noteDao().getAll().collect { list ->
                _notes.value = list
                _ui.value = _ui.value.copy(notes = list)
            }
        }
        viewModelScope.launch {
            database.reminderDao().getAll().collect { list ->
                _reminders.value = list
                _ui.value = _ui.value.copy(reminders = list)
            }
        }
    }

    private fun ApiUsageEntity.toGeminiUsage() = GeminiUsage(
        costUsd = estimatedCostUsd,
        callsToday = callCount,
        dailyLimit = BuildConfig.GEMINI_DAILY_CALL_CAP,
        avgLatencyMs = if (callCount > 0) totalLatencyMs / callCount else 0L,
        lastLatencyMs = lastLatencyMs
    )

    private fun createVoiceController(application: Application): JarvisVoiceController {
        val manager = VoiceManager(
            stt = AndroidSpeechToText(application.applicationContext),
            tts = AndroidTextToSpeech(application.applicationContext),
            onStateChanged = ::onVoiceStateChanged,
            onTextRecognized = ::onTextRecognized
        )

        return object : JarvisVoiceController {
            override fun initialize() { manager.initialize() }
            override fun startListening() { manager.startListening() }
            override fun stopListening() { manager.stopListening() }
            override fun speak(text: String) { manager.speak(text) }
            override fun setVoiceProfile(speed: Float, pitch: Float) { manager.setVoiceProfile(speed, pitch) }
            override fun release() { manager.release() }
        }
    }

    private fun onVoiceStateChanged(voiceState: VoiceState) {
        val jarvisState = when (voiceState.status) {
            VoiceStatus.IDLE, VoiceStatus.INITIALIZING -> JarvisState.Standby
            VoiceStatus.LISTENING -> JarvisState.Listening(voiceState.partialText)
            VoiceStatus.PROCESSING -> JarvisState.Thinking("")
            VoiceStatus.SPEAKING -> JarvisState.Speaking("")
            VoiceStatus.ERROR -> JarvisState.Error(voiceState.errorMessage ?: "Lỗi hệ thống")
        }

        _ui.value = _ui.value.copy(
            state = jarvisState,
            partialText = voiceState.partialText
        )
    }

    private fun onTextRecognized(text: String) {
        val clean = text.trim()
        if (clean.isNotBlank()) {
            onSend(clean)
        }
    }

    override fun onMic() {
        val current = _ui.value.state
        if (current is JarvisState.Listening) {
            voiceController.stopListening()
        } else {
            voiceController.startListening()
        }
    }

    override fun onStopSpeaking() {
        voiceController.stopListening()
        voiceController.speak("")
        _ui.value = _ui.value.copy(state = JarvisState.Standby)
    }

    override fun onSend(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return

        if (JarvisService.isEmergencyStopCommand(clean)) {
            onEmergencyStop()
            return
        }

        _ui.value = _ui.value.copy(
            state = JarvisState.Thinking(""),
            partialText = ""
        )

        sendMessageJob?.cancel()
        sendMessageJob = viewModelScope.launch(ioDispatcher) {
            try {
                val todayStr = LocalDate.now().toString()
                val usageBefore = db?.apiUsageDao()?.getByDate(todayStr)
                if (usageBefore != null && usageBefore.callCount >= BuildConfig.GEMINI_DAILY_CALL_CAP) {
                    val capMsg = "Đã đạt giới hạn ${BuildConfig.GEMINI_DAILY_CALL_CAP} lượt gọi Gemini hôm nay. Vui lòng thử lại vào ngày mai."
                    chatRepo?.addMessageOrQuickCall(
                        question = clean,
                        answer = capMsg,
                        isForeground = true
                    )
                    val updatedMessages = chatRepo?.getActiveSessionMessages() ?: emptyList()
                    withContext(mainDispatcher) {
                        _ui.value = _ui.value.copy(
                            state = JarvisState.Error(capMsg),
                            messages = updatedMessages,
                            usage = usageBefore.toGeminiUsage()
                        )
                    }
                    return@launch
                }

                val sttEndTime = System.currentTimeMillis()
                Log.i("JARVIS_TIMING", "1. STT_END: $sttEndTime")

                val geminiStartTime = System.currentTimeMillis()
                Log.i("JARVIS_TIMING", "2. GEMINI_START: $geminiStartTime")

                val isOwner = isOwnerSessionAuthenticated()
                _isOwner.value = isOwner
                Log.i(TAG, "Submitting text input (isOwner=$isOwner, serviceBound=$isServiceBound)")
                Log.d("BRAIN_DEBUG", "1. Bắt đầu gọi ask")
                val reply = withTimeout(15_000L) {
                    brain.ask(
                        UserInput(
                            text = clean,
                            isOwner = isOwner
                        )
                    )
                }
                val replyText = reply.text
                val geminiEndTime = System.currentTimeMillis()
                val geminiLatency = geminiEndTime - geminiStartTime
                Log.i("JARVIS_TIMING", "3. GEMINI_END: $geminiEndTime (Latency: ${geminiLatency}ms)")

                val ttsStartTime = System.currentTimeMillis()
                val totalTurnLatency = ttsStartTime - sttEndTime
                Log.i("JARVIS_TIMING", "4. TTS_START: $ttsStartTime | TOTAL_TURN_LATENCY: ${totalTurnLatency}ms")

                chatRepo?.addMessageOrQuickCall(
                    question = clean,
                    answer = replyText,
                    isForeground = true
                )

                val activeSession = chatRepo?.getOrCreateActiveSession()
                if (activeSession != null && !activeSession.titleGenerated) {
                    val msgCount = chatRepo.getActiveSessionMessages().size
                    if (msgCount >= 4) {
                        try {
                            val titlePrompt = "Hãy tóm tắt chủ đề chính của câu hỏi sau thành một tiêu đề ngắn dưới 6 từ bằng tiếng Việt. Không dùng dấu ngoặc hay ký tự đặc biệt: \"$clean\""
                            val titleReply = brain.ask(UserInput(text = titlePrompt))
                            val generatedTitle = titleReply.text.trim().removeSurrounding("\"")
                            if (generatedTitle.isNotBlank() && generatedTitle.length <= 40) {
                                chatRepo.renameSession(activeSession.id, generatedTitle)
                            }
                        } catch (_: Exception) {
                        }
                    }
                }

                val updatedMessages = chatRepo?.getActiveSessionMessages() ?: emptyList()
                val updatedSessions = chatRepo?.getAllSessions(_ui.value.searchQuery) ?: emptyList()
                val currentSummary = updatedSessions.firstOrNull { it.isCurrent }
                val updatedMemories = db?.memoryDao()?.getAll() ?: _ui.value.memories
                val updatedUsage = db?.apiUsageDao()?.getByDate(todayStr)?.toGeminiUsage() ?: _ui.value.usage
                db?.approvalDao()?.expireOld()
                val pendingApprovals = db?.approvalDao()?.getPendingActive()?.map {
                    ApprovalItem(it.id, it.toolName, it.details, it.createdAt, it.expiresAt)
                } ?: emptyList()

                val targetState = when {
                    reply.requiresConfirmation -> JarvisState.WaitingApproval(reply.pendingActionName.orEmpty(), replyText)
                    reply.isError && (replyText.contains("kết nối") || replyText.contains("Offline") || replyText.contains("mạng")) -> JarvisState.Offline
                    reply.isError -> JarvisState.Error(replyText)
                    replyText.contains("bộ não dự phòng") || replyText.contains("Local LLM") -> JarvisState.LocalOnly(replyText)
                    else -> JarvisState.Speaking(replyText)
                }

                withContext(mainDispatcher) {
                    _ui.value = _ui.value.copy(
                        state = targetState,
                        messages = updatedMessages,
                        sessions = updatedSessions,
                        currentSession = currentSummary,
                        memories = updatedMemories,
                        usage = updatedUsage,
                        pendingApprovals = pendingApprovals
                    )
                    if (!reply.isError && _ui.value.voice.speak) {
                        voiceController.speak(replyText)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "brain.ask timed out after 15000ms")
                withContext(mainDispatcher) {
                    _ui.value = _ui.value.copy(
                        state = JarvisState.Error("Không thể kết nối, vui lòng thử lại")
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "onSend error: ${e.message}", e)
                withContext(mainDispatcher) {
                    _ui.value = _ui.value.copy(
                        state = JarvisState.Error(e.message ?: "Lỗi xử lý tin nhắn")
                    )
                }
            } finally {
                withContext(kotlinx.coroutines.NonCancellable + mainDispatcher) {
                    if (_ui.value.state is JarvisState.Thinking) {
                        _ui.value = _ui.value.copy(state = JarvisState.Standby)
                    }
                }
            }
        }
    }

    override fun onWakeChange(settings: WakeSettings) {
        _ui.value = _ui.value.copy(wake = settings)
        viewModelScope.launch {
            settingsRepo?.saveWakeSettings(settings)
            val intent = Intent(getApplication(), JarvisService::class.java).apply {
                action = if (settings.enabled) JarvisService.ACTION_START else JarvisService.ACTION_STOP
            }
            try {
                if (settings.enabled) {
                    getApplication<Application>().startForegroundService(intent)
                } else {
                    getApplication<Application>().startService(intent)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error toggling wake service: ${e.message}")
            }
        }
    }

    override fun onVoiceChange(settings: VoiceSettings) {
        _ui.value = _ui.value.copy(voice = settings)
        viewModelScope.launch {
            settingsRepo?.saveVoiceSettings(settings)
            voiceController.setVoiceProfile(settings.rate, settings.pitch)
        }
    }

    override fun onVoiceProfileSelected(profileId: String) {
        applyVoiceProfile(profileId)
    }

    fun applyVoiceProfile(profileId: String) {
        val profile = VoiceProfileManager.getAvailableProfiles().find { it.id == profileId } ?: return
        val newVoiceSettings = _ui.value.voice.copy(
            voiceId = profile.id,
            rate = profile.speed,
            pitch = profile.pitch
        )
        onVoiceChange(newVoiceSettings)
    }

    override fun onAddVocabulary(term: String, spokenForms: String, onResult: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val args = JSONObject()
                    .put("term", term)
                    .put("spokenForms", spokenForms)
                    .put("category", "custom")
                val res = toolExecutor.execute("add_vocabulary", args)
                val msg = res.data.optString("message", "Đã thêm từ vựng thành công")
                withContext(Dispatchers.Main) { onResult(msg) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult("Lỗi thêm từ vựng: ${e.message}") }
            }
        }
    }

    override fun onEnrollOwnerVoice(onResult: (String) -> Unit) {
        if (ownerEnrollmentJob?.isActive == true) return
        ownerEnrollmentJob = viewModelScope.launch(Dispatchers.Main) {
            val service = boundService
            if (service == null) {
                val message = "Service chưa kết nối"
                _enrollmentState.value = EnrollmentUiState.Error(message)
                onResult(message)
                return@launch
            }

            val phrases = mutableListOf<List<ByteArray>>()
            try {
                for (phraseIndex in 1..3) {
                    _enrollmentState.value = EnrollmentUiState.Recording(phraseIndex, 3)
                    phrases += service.captureEnrollmentPhrase(durationMs = 2500L)
                }

                _enrollmentState.value = EnrollmentUiState.Processing
                val context = getApplication<Application>().applicationContext
                val speakersDb = SpeakersDatabase.getInstance(context)
                val verifier = ONNXSpeakerVerifier(
                    context = context,
                    speakersDb = speakersDb,
                    cipher = SpeakerCipher()
                )
                val manager = MultiPhraseEnrollmentManager(verifier)
                val enrolled = manager.enrollOwnerMultiPhrase(
                    context = context,
                    speakersDb = speakersDb,
                    phrasesPcmList = phrases,
                    speakerName = "Chủ nhân"
                )

                if (enrolled) {
                    val message = "Đã đăng ký mẫu giọng chủ nhân"
                    Log.i("EnrollmentManager", "Owner speaker profile saved")
                    _isOwnerVoiceEnrolled.value = true
                    _enrollmentState.value = EnrollmentUiState.Success(message)
                    onResult(message)
                } else {
                    val message = "Đăng ký thất bại, vui lòng thử lại"
                    _enrollmentState.value = EnrollmentUiState.Error(message)
                    onResult(message)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                _enrollmentState.value = EnrollmentUiState.Idle
                throw cancelled
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() } ?: "Không thể thu mẫu giọng"
                Log.e(TAG, "Owner voice enrollment failed: $message", e)
                _enrollmentState.value = EnrollmentUiState.Error(message)
                onResult(message)
            }
        }
    }

    override fun onCancelOwnerEnrollment() {
        ownerEnrollmentJob?.cancel()
        ownerEnrollmentJob = null
        _enrollmentState.value = EnrollmentUiState.Idle
    }

    override fun onNewSession() {
        viewModelScope.launch(Dispatchers.IO) {
            val repo = chatRepo ?: return@launch
            repo.startNewSession()
            val messages = repo.getActiveSessionMessages()
            val sessions = repo.getAllSessions(_ui.value.searchQuery)
            val currentSummary = sessions.firstOrNull { it.isCurrent }
            withContext(Dispatchers.Main) {
                _ui.value = _ui.value.copy(
                    messages = messages,
                    sessions = sessions,
                    currentSession = currentSummary
                )
            }
        }
    }

    override fun onSearch(query: String) {
        _ui.value = _ui.value.copy(searchQuery = query)
        viewModelScope.launch(Dispatchers.IO) {
            val repo = chatRepo ?: return@launch
            val sessions = repo.getAllSessions(query)
            withContext(Dispatchers.Main) {
                _ui.value = _ui.value.copy(sessions = sessions)
            }
        }
    }

    override fun onOpenPreview(sessionId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val repo = chatRepo ?: return@launch
            val preview = repo.getSessionPreview(sessionId)
            withContext(Dispatchers.Main) {
                _ui.value = _ui.value.copy(preview = preview)
            }
        }
    }

    override fun onClosePreview() {
        _ui.value = _ui.value.copy(preview = null)
    }

    override fun onResumeSession(sessionId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val repo = chatRepo ?: return@launch
            val messages = repo.resumeSession(sessionId)
            val sessions = repo.getAllSessions(_ui.value.searchQuery)
            val currentSummary = sessions.firstOrNull { it.isCurrent }
            withContext(Dispatchers.Main) {
                _ui.value = _ui.value.copy(
                    preview = null,
                    messages = messages,
                    sessions = sessions,
                    currentSession = currentSummary
                )
            }
        }
    }

    override fun onRenameSession(sessionId: Long, title: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val repo = chatRepo ?: return@launch
            repo.renameSession(sessionId, title)
            val sessions = repo.getAllSessions(_ui.value.searchQuery)
            val currentSummary = sessions.firstOrNull { it.isCurrent }
            withContext(Dispatchers.Main) {
                _ui.value = _ui.value.copy(
                    sessions = sessions,
                    currentSession = currentSummary
                )
            }
        }
    }

    override fun onDeleteSession(sessionId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val repo = chatRepo ?: return@launch
            repo.deleteSession(sessionId)
            val messages = repo.getActiveSessionMessages()
            val sessions = repo.getAllSessions(_ui.value.searchQuery)
            val currentSummary = sessions.firstOrNull { it.isCurrent }
            withContext(Dispatchers.Main) {
                _ui.value = _ui.value.copy(
                    preview = null,
                    messages = messages,
                    sessions = sessions,
                    currentSession = currentSummary
                )
            }
        }
    }

    override fun onEmergencyStop() {
        sendMessageJob?.cancel()
        voiceController.stopListening()
        voiceController.speak("")
        boundService?.setWakeWordEnabled(false)
        _ui.value = _ui.value.copy(
            state = JarvisState.Standby,
            partialText = ""
        )
    }

    override fun onExportBackup(onComplete: () -> Unit) {
        val fileName = "jarvis_backup_${LocalDate.now()}.jvb"
        if (!_backupEvents.tryEmit(BackupEvent.RequestExport(fileName, onComplete))) onComplete()
    }

    override fun onRestoreBackup(onComplete: () -> Unit) {
        if (!_backupEvents.tryEmit(BackupEvent.RequestImport(onComplete))) onComplete()
    }

    fun exportBackupToUri(uri: Uri, password: String, includeLogs: Boolean = false, onComplete: () -> Unit = {}) {
        val database = db ?: run { onComplete(); return }
        if (password.isBlank()) {
            _backupEvents.tryEmit(BackupEvent.Message("Mật khẩu sao lưu không được để trống."))
            onComplete()
            return
        }
        _ui.value = _ui.value.copy(isBackupProcessing = true)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bytes = BackupManager(database).exportBackup(password, includeLogs)
                val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Không mở được tệp đích")
                out.use { it.write(bytes) }
                _backupEvents.tryEmit(BackupEvent.Message("Đã xuất sao lưu thành công (${bytes.size} bytes)."))
            } catch (e: Exception) {
                Log.e(TAG, "exportBackupToUri error: ${e.message}", e)
                _backupEvents.tryEmit(BackupEvent.Message("Lỗi xuất sao lưu: ${e.message}"))
            } finally {
                withContext(mainDispatcher) {
                    _ui.value = _ui.value.copy(isBackupProcessing = false)
                    onComplete()
                }
            }
        }
    }

    fun importBackupFromUri(uri: Uri, password: String, onComplete: () -> Unit = {}) {
        val database = db ?: run { onComplete(); return }
        if (password.isBlank()) {
            _backupEvents.tryEmit(BackupEvent.Message("Vui lòng nhập mật khẩu giải mã."))
            onComplete()
            return
        }
        _ui.value = _ui.value.copy(isBackupProcessing = true)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val input = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Không đọc được tệp sao lưu")
                val bytes = input.use { it.readBytes() }
                val msg = when (val res = BackupManager(database).importBackup(bytes, password)) {
                    is BackupResult.Success -> {
                        loadInitialData()
                        val total = res.counts.values.sum()
                        "Đã khôi phục thành công $total bản ghi."
                    }
                    BackupResult.WrongPassword -> "Sai mật khẩu giải mã bản sao lưu."
                    BackupResult.InvalidFormat -> "Định dạng tệp sao lưu không hợp lệ."
                    BackupResult.UnsupportedVersion -> "Phiên bản tệp sao lưu không được hỗ trợ."
                    is BackupResult.Error -> res.message
                }
                _backupEvents.tryEmit(BackupEvent.Message(msg))
            } catch (e: Exception) {
                Log.e(TAG, "importBackupFromUri error: ${e.message}", e)
                _backupEvents.tryEmit(BackupEvent.Message("Lỗi khôi phục: ${e.message}"))
            } finally {
                withContext(mainDispatcher) {
                    _ui.value = _ui.value.copy(isBackupProcessing = false)
                    onComplete()
                }
            }
        }
    }

    override fun onDeleteVoicePrint() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val speakersDb = SpeakersDatabase.getInstance(context)
                speakersDb.speakerDao().deleteOwnerSpeaker()
                Log.i(TAG, "Owner voice print deleted")
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting voice print: ${e.message}", e)
            }
        }
    }

    override fun onCompleteTodo(id: Long) {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.todoDao()?.markCompleted(id)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to complete Todo $id", e)
            }
        }
    }

    override fun onDeleteTodo(id: Long) {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.todoDao()?.deleteById(id)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to delete Todo $id", e)
            }
        }
    }

    override fun onApproveAction(id: Long, onComplete: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = toolExecutor.executeApproved(
                    id,
                    isOwner = isOwnerSessionAuthenticated()
                )
                val msg = res.data.optString("message", "Đã thực thi thao tác phê duyệt.")
                _backupEvents.tryEmit(BackupEvent.Message(msg))
                loadInitialData()
            } catch (e: Exception) {
                Log.e(TAG, "onApproveAction error: ${e.message}", e)
                _backupEvents.tryEmit(BackupEvent.Message("Lỗi phê duyệt: ${e.message}"))
            } finally {
                withContext(mainDispatcher) { onComplete() }
            }
        }
    }

    override fun onRejectAction(id: Long, onComplete: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                toolExecutor.rejectApproval(id)
                loadInitialData()
            } catch (e: Exception) {
                Log.e(TAG, "onRejectAction error: ${e.message}", e)
            } finally {
                withContext(mainDispatcher) { onComplete() }
            }
        }
    }

    override fun onUpdateMemory(key: String, newValue: String, type: String, source: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                chatRepo?.updateMemory(key, newValue, type, source)
                (brain as? LocalBrain)?.clearMemoryCache()
                loadInitialData()
            } catch (e: Exception) {
                Log.e(TAG, "onUpdateMemory error: ${e.message}", e)
            }
        }
    }

    override fun onDeleteMemory(key: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                chatRepo?.deleteMemory(key, "Xóa từ giao diện quản lý trí nhớ")
                (brain as? LocalBrain)?.clearMemoryCache()
                loadInitialData()
            } catch (e: Exception) {
                Log.e(TAG, "onDeleteMemory error: ${e.message}", e)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (isServiceBound) {
            try {
                getApplication<Application>().unbindService(serviceConnection)
            } catch (_: Exception) {}
            isServiceBound = false
        }
        voiceController.release()
    }
}
