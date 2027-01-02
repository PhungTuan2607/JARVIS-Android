package com.jarvis.mobile.presentation

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.brain.LocalBrain
import com.jarvis.mobile.data.backup.BackupManager
import com.jarvis.mobile.data.backup.BackupResult
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.data.local.entity.ApiUsageEntity
import com.jarvis.mobile.data.local.entity.DocumentEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.OwnerTemplateEntity
import com.jarvis.mobile.data.local.entity.ProposalHistoryEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.SpeakerEntity
import com.jarvis.mobile.data.local.entity.SystemHealthSnapshot
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.VoiceProfileEntity
import com.jarvis.mobile.data.search.GeminiEmbeddingProvider
import com.jarvis.mobile.domain.search.KnowledgeBaseManager
import com.jarvis.mobile.domain.search.ResearchOrchestrator
import com.jarvis.mobile.data.repository.ChatRepositoryImpl
import com.jarvis.mobile.data.repository.MemoryRepositoryImpl
import com.jarvis.mobile.data.repository.SettingsRepositoryImpl
import com.jarvis.mobile.data.repository.UsageRepositoryImpl
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.data.security.SpeakerCipher
import com.jarvis.mobile.data.security.DatabaseCorruptedException
import com.jarvis.mobile.domain.health.HealthConnectManager
import com.jarvis.mobile.domain.health.HealthMonitor
import com.jarvis.mobile.domain.health.ProposalGenerator
import com.jarvis.mobile.domain.health.ProposalManager
import com.jarvis.mobile.domain.model.ApprovalItem
import com.jarvis.mobile.domain.model.DeviceHealthStatus
import com.jarvis.mobile.domain.model.OwnerUiModel
import com.jarvis.mobile.domain.model.GeminiUsage
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import com.jarvis.mobile.domain.model.PendingBiometricAction
import com.jarvis.mobile.domain.model.SessionPreview
import com.jarvis.mobile.domain.model.ToolLogItem
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.domain.model.VoiceOption
import com.jarvis.mobile.domain.model.VoiceSettings
import com.jarvis.mobile.domain.model.WakeSettings
import com.jarvis.mobile.domain.repository.ChatRepository
import com.jarvis.mobile.domain.repository.SettingsRepository
import com.jarvis.mobile.domain.system.SystemHealthMonitor
import com.jarvis.mobile.engine.ProactiveEventEngine
import com.jarvis.mobile.tools.ToolExecutor
import android.media.AudioAttributes
import android.media.AudioManager
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.voice.persona.VoicePersona
import com.jarvis.mobile.voice.audio.AudioFocusManager
import com.jarvis.mobile.voice.service.JarvisService
import com.jarvis.mobile.voice.service.JarvisState
import com.jarvis.mobile.voice.stt.AndroidSpeechToText
import com.jarvis.mobile.voice.stt.SttEngine
import com.jarvis.mobile.voice.tts.AndroidTextToSpeech
import com.jarvis.mobile.voice.tts.TextToSpeechEngine
import com.jarvis.mobile.voice.tts.VoiceProfileManager
import com.jarvis.mobile.voice.verifier.MultiPhraseEnrollmentManager
import com.jarvis.mobile.voice.verifier.ONNXSpeakerVerifier
import com.jarvis.mobile.work.WorkflowScheduler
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
import java.io.ByteArrayOutputStream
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
    private val ownerIdOverride: (() -> Int?)? = null,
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
    private val chatRepo: ChatRepository? = chatRepoOverride
        ?: (application as? com.jarvis.mobile.JarvisApplication)?.container?.chatRepository
        ?: db?.let { ChatRepositoryImpl(it) }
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

    private val knowledgeBaseManager: KnowledgeBaseManager by lazy {
        KnowledgeBaseManager(
            documentDao = db?.documentDao(),
            documentChunkDao = db?.documentChunkDao(),
            embeddingProvider = GeminiEmbeddingProvider(apiKey = BuildConfig.GEMINI_API_KEY, ioDispatcher = ioDispatcher),
            ioDispatcher = ioDispatcher
        )
    }

    private val _ui = MutableStateFlow(HomeUiState())
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()
    private val _isOwner = MutableStateFlow(false)
    val isOwner: StateFlow<Boolean> = _isOwner.asStateFlow()
    private val _enrollmentState = MutableStateFlow<EnrollmentUiState>(EnrollmentUiState.Idle)
    val enrollmentState: StateFlow<EnrollmentUiState> = _enrollmentState.asStateFlow()
    private val _wizardState = MutableStateFlow(com.jarvis.mobile.ui.home.EnrollmentWizardUiState())
    val wizardState: StateFlow<com.jarvis.mobile.ui.home.EnrollmentWizardUiState> = _wizardState.asStateFlow()
    private val wizardSamplePcms = mutableMapOf<Int, List<ByteArray>>()
    private var wizardTestWakePcm: List<ByteArray>? = null
    private var wizardVerifier: ONNXSpeakerVerifier? = null
    private val _isOwnerVoiceEnrolled = MutableStateFlow(false)
    val isOwnerVoiceEnrolled: StateFlow<Boolean> = _isOwnerVoiceEnrolled.asStateFlow()
    private val _ownerList = MutableStateFlow<List<OwnerUiModel>>(emptyList())
    val ownerList: StateFlow<List<OwnerUiModel>> = _ownerList.asStateFlow()
    private val _todos = MutableStateFlow<List<TodoEntity>>(emptyList())
    val todos: StateFlow<List<TodoEntity>> = _todos.asStateFlow()
    private val _notes = MutableStateFlow<List<NoteEntity>>(emptyList())
    val notes: StateFlow<List<NoteEntity>> = _notes.asStateFlow()
    private val _reminders = MutableStateFlow<List<ReminderEntity>>(emptyList())
    val reminders: StateFlow<List<ReminderEntity>> = _reminders.asStateFlow()
    private val _deviceHealth = MutableStateFlow(DeviceHealthStatus())
    val deviceHealth: StateFlow<DeviceHealthStatus> = _deviceHealth.asStateFlow()
    private val systemHealthMonitor = SystemHealthMonitor(application.applicationContext)
    val healthSnapshotFlow: StateFlow<SystemHealthSnapshot> = systemHealthMonitor.healthSnapshotFlow

    private val _backupEvents = MutableSharedFlow<BackupEvent>(extraBufferCapacity = 4)
    val backupEvents: SharedFlow<BackupEvent> = _backupEvents.asSharedFlow()

    private var sendMessageJob: Job? = null
    private var ownerEnrollmentJob: Job? = null
    private var serviceStateJob: Job? = null
    private var serviceAudioJob: Job? = null
    private var serviceConvJob: Job? = null
    private var serviceVoiceInteractionJob: Job? = null
    private var serviceVoiceModeJob: Job? = null
    private var isLocalVoiceInteraction = false
    private var serviceVoiceMode = false
    private var rawPendingApprovals: List<ApprovalItem> = emptyList()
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

            serviceVoiceInteractionJob?.cancel()
            serviceVoiceInteractionJob = viewModelScope.launch {
                s.isInteractingViaVoice.collect { viaVoice ->
                    _ui.value = _ui.value.copy(
                        isInteractingViaVoice = viaVoice || isLocalVoiceInteraction
                    )
                }
            }

            serviceVoiceModeJob?.cancel()
            serviceVoiceModeJob = viewModelScope.launch {
                s.isVoiceMode.collect { voiceMode ->
                    serviceVoiceMode = voiceMode
                    _ui.value = _ui.value.copy(
                        isVoiceMode = effectiveVoiceMode(),
                        pendingApprovals = visiblePendingApprovals()
                    )
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
            isServiceBound = false
            serviceStateJob?.cancel()
            serviceAudioJob?.cancel()
            serviceConvJob?.cancel()
            serviceVoiceInteractionJob?.cancel()
            serviceVoiceModeJob?.cancel()
            serviceVoiceMode = false
            _ui.value = _ui.value.copy(
                isInteractingViaVoice = isLocalVoiceInteraction,
                isVoiceMode = effectiveVoiceMode(),
                pendingApprovals = visiblePendingApprovals()
            )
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
        loadOwnerList()
        viewModelScope.launch {
            while (isActive) {
                _isOwner.value = isOwnerSessionAuthenticated()
                delay(1_000)
            }
        }
        systemHealthMonitor.startMonitoring(viewModelScope)
        viewModelScope.launch {
            systemHealthMonitor.healthSnapshotFlow.collect { snapshot ->
                val health = DeviceHealthStatus(
                    batteryLevel = snapshot.batteryPercent,
                    isThermalThrottled = snapshot.thermalStatus >= 4,
                    availableRamBytes = snapshot.ramTotalMb - snapshot.ramUsedMb
                )
                _deviceHealth.value = health
                _ui.value = _ui.value.copy(
                    deviceHealth = health,
                    healthSnapshot = snapshot
                )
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
                    voiceController.setVolume(voice.volume)
                    voiceController.setVoiceProfile(voice.rate, voice.pitch)
                }
            }
            viewModelScope.launch {
                repo.allowedAppsFlow.collect { apps ->
                    _ui.value = _ui.value.copy(allowedApps = apps)
                }
            }
            viewModelScope.launch {
                repo.healthConnectEnabledFlow.collect { enabled ->
                    _ui.value = _ui.value.copy(isHealthConnectEnabled = enabled)
                    refreshHealthConnectStatus()
                }
            }
            viewModelScope.launch {
                repo.sttEngineFlow.collect { stt ->
                    _ui.value = _ui.value.copy(sttEngine = stt)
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
            val pendingApprovals = database.approvalDao().getPendingActive()
                .filter { it.source == "text" }
                .map {
                    ApprovalItem(
                        id = it.id,
                        toolName = it.toolName,
                        details = it.details,
                        createdAt = it.createdAt,
                        expiresAt = it.expiresAt
                    )
                }
            val memories = database.memoryDao().getValidMemories()
            val documents = database.documentDao().getAllDocuments()
            val quietHours = settingsRepo?.getQuietHours() ?: Pair(22, 7)
            refreshHealthConnectStatus()
            val isCalendarTriggersEnabled = settingsRepo?.isCalendarTriggersEnabled() ?: true
            val isAutomationConfirmationEnabled = settingsRepo?.isAutomationConfirmationEnabled() ?: true
            val automationMaxSteps = settingsRepo?.getAutomationMaxSteps() ?: 20
            val proactiveLogs = ProactiveEventEngine.getInstance(getApplication()).getProactiveAuditLog(10)

            withContext(mainDispatcher) {
                rawPendingApprovals = pendingApprovals
                _ui.value = _ui.value.copy(
                    messages = messages,
                    sessions = sessions,
                    currentSession = currentSummary,
                    quickCalls = quickCalls,
                    toolLogs = logs,
                    toolLogCount24h = logCount24h,
                    usage = geminiUsage,
                    pendingApprovals = visiblePendingApprovals(),
                    isVoiceMode = effectiveVoiceMode(),
                    memories = memories,
                    documents = documents,
                    quietHours = quietHours,
                    isCalendarTriggersEnabled = isCalendarTriggersEnabled,
                    isAutomationConfirmationEnabled = isAutomationConfirmationEnabled,
                    automationMaxSteps = automationMaxSteps,
                    proactiveAuditLogs = proactiveLogs
                )
            }
        }
    }

    private fun observeTasks() {
        val database = db ?: return
        viewModelScope.launch {
            database.taskDao().observeAllTasks().collect { list ->
                _ui.value = _ui.value.copy(tasks = list)
            }
        }
        viewModelScope.launch {
            database.workflowDao().observeAllWorkflows().collect { list ->
                _ui.value = _ui.value.copy(workflows = list)
            }
        }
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

    private val audioFocusManager: AudioFocusManager? by lazy {
        runCatching { AudioFocusManager.getInstance(getApplication<Application>().applicationContext) }.getOrNull()
    }
    @Volatile
    private var localTtsFocusRequested = false

    /**
     * Fallback voice controller khi chưa bind được `JarvisService`.
     * Phát thẳng `JarvisState` làm nguồn trạng thái duy nhất (loại bỏ VoiceManager/VoiceState song song).
     */
    private fun createVoiceController(application: Application): JarvisVoiceController {
        val stt = AndroidSpeechToText(application.applicationContext)
        val tts = AndroidTextToSpeech(application.applicationContext)

        return object : JarvisVoiceController {
            override fun initialize() {
                onJarvisVoiceStateChanged(JarvisState.Standby)
                tts.initialize(object : TextToSpeechEngine.Listener {
                    override fun onInitialized(success: Boolean) {
                        onJarvisVoiceStateChanged(
                            if (success) JarvisState.Standby else JarvisState.Error("TTS initialization failed")
                        )
                    }
                    override fun onSpeechStarted() = onJarvisVoiceStateChanged(JarvisState.Speaking(""))
                    override fun onSpeechCompleted() = onJarvisVoiceStateChanged(JarvisState.Standby)
                    override fun onError(message: String) = onJarvisVoiceStateChanged(JarvisState.Error(message))
                })
            }

            override fun startListening() {
                tts.stop()
                onJarvisVoiceStateChanged(JarvisState.Listening(""))
                stt.startListening(object : SttEngine.Listener {
                    override fun onReady() = onJarvisVoiceStateChanged(JarvisState.Listening(""))
                    override fun onPartialResult(text: String) = onJarvisVoiceStateChanged(JarvisState.Listening(text), text)
                    override fun onEndOfSpeech() {}
                    override fun onFinalResult(text: String) {
                        onJarvisVoiceStateChanged(JarvisState.Thinking(text), text)
                        onTextRecognized(text)
                    }
                    override fun onError(message: String) = onJarvisVoiceStateChanged(JarvisState.Error(message))
                })
            }

            override fun stopListening() {
                stt.stopListening()
                onJarvisVoiceStateChanged(JarvisState.Standby)
            }

            override fun speak(text: String) {
                if (text.isNotBlank()) {
                    localTtsFocusRequested = audioFocusManager?.requestFocus(
                        usage = AudioAttributes.USAGE_MEDIA,
                        focusGain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                    ) == true
                    tts.speak(text)
                } else {
                    tts.stop()
                    onJarvisVoiceStateChanged(JarvisState.Standby)
                }
            }

            override fun setVoiceProfile(speed: Float, pitch: Float) {
                tts.setSpeechRate(speed)
                tts.setPitch(pitch)
            }
            override fun setVolume(volume: Float) = tts.setVolume(volume)

            override fun release() {
                if (localTtsFocusRequested) {
                    localTtsFocusRequested = false
                    audioFocusManager?.abandonFocus()
                }
                stt.destroy()
                tts.shutdown()
            }
        }
    }

    /**
     * Kiểm tra xem hiện tại có luồng tương tác bằng giọng nói đang hoạt động hay không.
     */
    private fun isVoiceInteractionActive(): Boolean {
        return isLocalVoiceInteraction || (boundService?.isInteractingViaVoice?.value == true)
    }

    /**
     * Xác định ứng dụng có đang ở Chế độ Giọng nói (Voice Mode) hay không.
     * 
     * Tại sao cần hàm này?
     * Tổng hợp trạng thái Voice Mode từ nhiều nguồn:
     * - `serviceVoiceMode`: Cờ thủ công bật từ ViewModel/UI.
     * - `boundService?.isVoiceMode?.value`: Cờ Voice Mode chạy ngầm từ JarvisService (khi nhận từ khóa).
     * - `isLocalVoiceInteraction`: Tương tác thoại ngắn từ nút Mic trên màn hình.
     * - `_ui.value.state is JarvisState.WaitingApproval`: Trạng thái đang chờ phê duyệt bằng giọng nói.
     * 
     * Khi hàm này trả về `true`, ứng dụng sẽ chặn hoàn toàn các Popup UI không cần thiết.
     */
    private fun effectiveVoiceMode(): Boolean {
        return serviceVoiceMode ||
                (boundService?.isVoiceMode?.value == true) ||
                (boundService?.isWaitingForVoiceConfirm?.value == true) ||
                isLocalVoiceInteraction ||
                _ui.value.isWaitingForVoiceConfirm ||
                _ui.value.state is JarvisState.WaitingApproval
    }

    /**
     * Lọc danh sách các yêu cầu phê duyệt hiển thị trên giao diện.
     * 
     * Tại sao cần hàm này?
     * Nếu ứng dụng đang ở Voice Mode (`effectiveVoiceMode() == true`), hàm trả về `emptyList()`
     * để ẩn hoàn toàn các Dialog/Popup phê duyệt trên UI, nhường luồng xác nhận cho TTS và Microphone.
     * Ngược lại, ở chế độ nhập liệu bằng văn bản (Text Mode), trả về danh sách `rawPendingApprovals` từ CSDL.
     */
    private fun visiblePendingApprovals(): List<ApprovalItem> {
        return if (effectiveVoiceMode()) emptyList() else rawPendingApprovals
    }

    internal fun setVoiceMode(enabled: Boolean) {
        serviceVoiceMode = enabled
        _ui.value = _ui.value.copy(
            isVoiceMode = effectiveVoiceMode(),
            pendingApprovals = visiblePendingApprovals()
        )
    }

    internal fun setPendingApprovalsForTest(items: List<ApprovalItem>) {
        rawPendingApprovals = items
        _ui.value = _ui.value.copy(
            pendingApprovals = visiblePendingApprovals(),
            isVoiceMode = effectiveVoiceMode()
        )
    }

    private fun onJarvisVoiceStateChanged(jarvisState: JarvisState, partialText: String = "") {
        when (jarvisState) {
            is JarvisState.Listening, is JarvisState.Thinking, is JarvisState.Speaking -> {
                isLocalVoiceInteraction = true
            }
            is JarvisState.Standby, is JarvisState.Error -> {
                if (localTtsFocusRequested) {
                    localTtsFocusRequested = false
                    audioFocusManager?.abandonFocus()
                }
                if (_ui.value.state !is JarvisState.Thinking && _ui.value.state !is JarvisState.WaitingApproval) {
                    isLocalVoiceInteraction = false
                }
                runCatching { boundService?.resumeFromExternalStt() }
            }
            else -> {}
        }

        _ui.value = _ui.value.copy(
            state = jarvisState,
            partialText = partialText,
            isInteractingViaVoice = isVoiceInteractionActive(),
            isVoiceMode = effectiveVoiceMode(),
            pendingApprovals = visiblePendingApprovals()
        )
    }

    private fun onTextRecognized(text: String) {
        runCatching { boundService?.resumeFromExternalStt() }
        val clean = text.trim()
        if (clean.isNotBlank()) {
            sendInternal(clean, viaVoice = true)
        }
    }

    override fun onMic() {
        val service = boundService
        if (service != null) {
            val current = _ui.value.state
            if (current is JarvisState.Listening) {
                runCatching { service.stopSpeakingOrListening() }
            } else {
                isLocalVoiceInteraction = true
                service.startManualVoiceInteraction()
            }
        } else {
            val current = _ui.value.state
            if (current is JarvisState.Listening) {
                runCatching { voiceController.stopListening() }
            } else {
                isLocalVoiceInteraction = true
                _ui.value = _ui.value.copy(
                    isInteractingViaVoice = true,
                    isVoiceMode = effectiveVoiceMode(),
                    pendingApprovals = visiblePendingApprovals()
                )
                runCatching { voiceController.startListening() }
            }
        }
    }

    override fun onStopSpeaking() {
        isLocalVoiceInteraction = false
        runCatching { voiceController.stopListening() }
        runCatching { voiceController.speak("") }
        runCatching { boundService?.resumeFromExternalStt() }
        _ui.value = _ui.value.copy(
            state = JarvisState.Standby,
            isInteractingViaVoice = isVoiceInteractionActive(),
            isVoiceMode = effectiveVoiceMode(),
            pendingApprovals = visiblePendingApprovals()
        )
    }

    override fun onSpeakMessage(text: String) {
        val clean = AndroidTextToSpeech.stripMarkdown(text).trim()
        if (clean.isBlank()) return
        runCatching { voiceController.speak(clean) }
    }

    override fun onSwitchToLocalMode() {
        isLocalVoiceInteraction = false
        _ui.value = _ui.value.copy(
            state = JarvisState.LocalOnly(),
            isInteractingViaVoice = false,
            isVoiceMode = effectiveVoiceMode(),
            pendingApprovals = visiblePendingApprovals()
        )
    }

    override fun onOpenOwnerVerification() {
        val app = getApplication<Application>()
        runCatching {
            val intent = com.jarvis.mobile.security.FaceVerifyActivity.createVerifyIntent(
                context = app,
                detectedMs = System.currentTimeMillis()
            )
            app.startActivity(intent)
        }.onFailure {
            val service = boundService
            if (service != null) {
                isLocalVoiceInteraction = true
                runCatching { service.startManualVoiceInteraction() }
            } else {
                onMic()
            }
        }
    }

    override fun onSelectImage(uri: Uri?) {
        _ui.value = _ui.value.copy(selectedImageUri = uri)
    }

    override fun onClearImage() {
        _ui.value = _ui.value.copy(selectedImageUri = null)
    }

    private fun compressImageFromUri(uri: Uri): ByteArray? {
        return try {
            val contentResolver = getApplication<Application>().contentResolver
            val inputStream = contentResolver.openInputStream(uri) ?: return null
            val originalBitmap = BitmapFactory.decodeStream(inputStream)
            inputStream.close()
            if (originalBitmap == null) return null

            val maxDim = 1024
            val width = originalBitmap.width
            val height = originalBitmap.height
            val scaledBitmap = if (width > maxDim || height > maxDim) {
                val ratio = width.toFloat() / height.toFloat()
                val (targetW, targetH) = if (ratio > 1) {
                    maxDim to (maxDim / ratio).toInt()
                } else {
                    (maxDim * ratio).toInt() to maxDim
                }
                Bitmap.createScaledBitmap(originalBitmap, targetW, targetH, true)
            } else {
                originalBitmap
            }

            val baos = ByteArrayOutputStream()
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 80, baos)
            baos.toByteArray()
        } catch (e: Exception) {
            Log.e(TAG, "compressImageFromUri error: ${e.message}", e)
            null
        }
    }

    override fun onSend(text: String) {
        sendInternal(text, viaVoice = false)
    }

    private fun sendInternal(text: String, viaVoice: Boolean) {
        val clean = text.trim()
        val imageUri = _ui.value.selectedImageUri
        if (clean.isBlank() && imageUri == null) return

        if (clean.isNotBlank() && JarvisService.isEmergencyStopCommand(clean)) {
            onEmergencyStop()
            return
        }

        val imageData = if (imageUri != null) {
            compressImageFromUri(imageUri)
        } else null

        isLocalVoiceInteraction = viaVoice
        val initialStatus = if (ResearchOrchestrator.isResearchIntent(clean)) "Đang nghiên cứu sâu..." else ""
        (brain as? LocalBrain)?.onStatusUpdate = { status ->
            _ui.value = _ui.value.copy(state = JarvisState.Thinking(status))
        }
        _ui.value = _ui.value.copy(
            state = JarvisState.Thinking(initialStatus),
            partialText = "",
            selectedImageUri = null,
            isInteractingViaVoice = isVoiceInteractionActive(),
            isVoiceMode = effectiveVoiceMode(),
            pendingApprovals = visiblePendingApprovals()
        )

        sendMessageJob?.cancel()
        sendMessageJob = viewModelScope.launch(ioDispatcher) {
            try {
                // Intercept text confirmation / rejection if there are pending active approvals
                db?.approvalDao()?.expireOld()
                val activePending = db?.approvalDao()?.getPendingActive() ?: emptyList()
                if (activePending.isNotEmpty()) {
                    val isConfirming = JarvisService.isUserConfirming(clean)
                    val isRejecting = JarvisService.isUserRejecting(clean)

                    if (isConfirming) {
                        val isOwner = isOwnerSessionAuthenticated()
                        _isOwner.value = isOwner
                        val result = toolExecutor.executeLatestPendingApproval(speakerScore = 1.0f, isOwner = isOwner)
                        val resultMsg = result?.data?.optString("message", result.data.optString("answer", "Đã xác nhận và thực thi thao tác."))
                            ?: "Đã xác nhận và thực thi thao tác."

                        chatRepo?.addMessageOrQuickCall(
                            question = clean,
                            answer = resultMsg,
                            isForeground = true
                        )

                        val updatedMessages = chatRepo?.getActiveSessionMessages() ?: emptyList()
                        val updatedSessions = chatRepo?.getAllSessions(_ui.value.searchQuery) ?: emptyList()
                        val pending = db?.approvalDao()?.getPendingActive()
                            ?.filter { it.source == "text" }
                            ?.map { ApprovalItem(it.id, it.toolName, it.details, it.createdAt, it.expiresAt) } ?: emptyList()

                        withContext(mainDispatcher) {
                            _ui.value = _ui.value.copy(
                                state = JarvisState.Standby,
                                messages = updatedMessages,
                                sessions = updatedSessions,
                                pendingApprovals = pending
                            )
                        }
                        return@launch
                    } else if (isRejecting) {
                        toolExecutor.rejectLatestPendingApproval()
                        val resultMsg = "Đã hủy thao tác phê duyệt."

                        chatRepo?.addMessageOrQuickCall(
                            question = clean,
                            answer = resultMsg,
                            isForeground = true
                        )

                        val updatedMessages = chatRepo?.getActiveSessionMessages() ?: emptyList()
                        val updatedSessions = chatRepo?.getAllSessions(_ui.value.searchQuery) ?: emptyList()
                        val pending = db?.approvalDao()?.getPendingActive()
                            ?.filter { it.source == "text" }
                            ?.map { ApprovalItem(it.id, it.toolName, it.details, it.createdAt, it.expiresAt) } ?: emptyList()

                        withContext(mainDispatcher) {
                            _ui.value = _ui.value.copy(
                                state = JarvisState.Standby,
                                messages = updatedMessages,
                                sessions = updatedSessions,
                                pendingApprovals = pending
                            )
                        }
                        return@launch
                    }
                }

                val promptText = if (clean.isNotBlank()) clean else "Hãy phân tích bức ảnh này."
                val todayStr = LocalDate.now().toString()
                val usageBefore = db?.apiUsageDao()?.getByDate(todayStr)
                if (usageBefore != null && usageBefore.callCount >= BuildConfig.GEMINI_DAILY_CALL_CAP) {
                    val capMsg = "Đã đạt giới hạn ${BuildConfig.GEMINI_DAILY_CALL_CAP} lượt gọi Gemini hôm nay. Vui lòng thử lại vào ngày mai."
                    chatRepo?.addMessageOrQuickCall(
                        question = promptText,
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

                val serviceOwner = isOwnerSessionAuthenticated()
                val trustedBtFallback = if (!serviceOwner) {
                    com.jarvis.mobile.security.TrustedBluetoothHelper
                        .getConnectedTrustedDeviceName(getApplication()) != null
                } else false
                val isOwner = serviceOwner || trustedBtFallback
                val authenticatedOwnerId = when {
                    serviceOwner -> boundService?.getVerifiedOwnerId() ?: ownerIdOverride?.invoke()
                    trustedBtFallback -> 1
                    else -> null
                }
                val authenticatedAt = if (isOwner) boundService?.getOwnerVerifiedAtElapsedMs() ?: 0L else 0L
                _isOwner.value = isOwner
                Log.i(TAG, "Submitting text input (isOwner=$isOwner, serviceBound=$isServiceBound)")
                Log.d("BRAIN_DEBUG", "1. Bắt đầu gọi ask")
                val reply = withTimeout(90_000L) {
                    brain.ask(
                        UserInput(
                            text = promptText,
                            isOwner = isOwner,
                            ownerId = authenticatedOwnerId,
                            ownerVerifiedAtElapsedMs = authenticatedAt,
                            imageData = imageData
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
                            val generatedTitle = brain.generatePlainText(titlePrompt).trim().removeSurrounding("\"")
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
                val updatedMemories = db?.memoryDao()?.getValidMemories() ?: _ui.value.memories
                val updatedUsage = db?.apiUsageDao()?.getByDate(todayStr)?.toGeminiUsage() ?: _ui.value.usage
                db?.approvalDao()?.expireOld()
                val pendingApprovals = db?.approvalDao()?.getPendingActive()
                    ?.filter { it.source == "text" }
                    ?.map {
                        ApprovalItem(it.id, it.toolName, it.details, it.createdAt, it.expiresAt)
                    } ?: emptyList()

                val pendingBioAction = if (reply.requiresBiometric && reply.pendingActionName != null) {
                    val argsStr = reply.pendingArgs?.toString().orEmpty()
                    PendingBiometricAction(
                        toolName = reply.pendingActionName,
                        argsJson = argsStr,
                        description = replyText,
                        rawArgs = reply.pendingArgs,
                        message = replyText
                    )
                } else null

                val targetState = when {
                    reply.requiresBiometric -> JarvisState.WaitingApproval(reply.pendingActionName.orEmpty(), replyText)
                    reply.requiresConfirmation -> JarvisState.WaitingApproval(reply.pendingActionName.orEmpty(), replyText)
                    reply.isError && (replyText.contains("kết nối") || replyText.contains("Offline") || replyText.contains("mạng")) -> JarvisState.Offline
                    reply.isError -> JarvisState.Error(replyText)
                    reply.isLocalOnly || replyText.contains("Local LLM") -> JarvisState.LocalOnly(replyText)
                    else -> JarvisState.Speaking(replyText)
                }

                withContext(mainDispatcher) {
                    rawPendingApprovals = pendingApprovals
                    _ui.value = _ui.value.copy(
                        state = targetState,
                        messages = updatedMessages,
                        sessions = updatedSessions,
                        currentSession = currentSummary,
                        memories = updatedMemories,
                        usage = updatedUsage,
                        pendingApprovals = visiblePendingApprovals(),
                        pendingBiometricAction = pendingBioAction,
                        isInteractingViaVoice = isVoiceInteractionActive(),
                        isVoiceMode = effectiveVoiceMode()
                    )
                    if (!reply.isError && _ui.value.voice.speak) {
                        voiceController.speak(replyText)
                    } else if (!viaVoice) {
                        isLocalVoiceInteraction = false
                        _ui.value = _ui.value.copy(
                            isInteractingViaVoice = isVoiceInteractionActive(),
                            isVoiceMode = effectiveVoiceMode(),
                            pendingApprovals = visiblePendingApprovals()
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.w(TAG, "brain.ask timed out after 90000ms")
                withContext(mainDispatcher) {
                    _ui.value = _ui.value.copy(
                        state = JarvisState.Error("Quá trình nghiên cứu mất quá nhiều thời gian, vui lòng thử lại sau.")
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

    override fun onToggleGuestMode(enabled: Boolean) {
        val updated = _ui.value.wake.copy(guestModeEnabled = enabled)
        onWakeChange(updated)
    }

    override fun onWakeChange(settings: WakeSettings) {
        val previousEnabled = _ui.value.wake.enabled
        _ui.value = _ui.value.copy(wake = settings)
        viewModelScope.launch {
            settingsRepo?.saveWakeSettings(settings)
            settingsRepo?.saveUserMuted(!settings.enabled)
            val hasMic = ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!hasMic && settings.enabled) {
                Log.w(TAG, "RECORD_AUDIO not granted. Cannot start JarvisService in onWakeChange.")
                return@launch
            }
            if (previousEnabled != settings.enabled) {
                boundService?.setWakeWordEnabled(settings.enabled)
            }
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
            voiceController.setVolume(settings.volume)
            voiceController.setVoiceProfile(settings.rate, settings.pitch)
        }
    }

    override fun onVoiceProfileSelected(profileId: String) {
        applyVoiceProfile(profileId)
    }

    override fun onSttEngineChange(engine: SttEngineType) {
        _ui.value = _ui.value.copy(sttEngine = engine)
        viewModelScope.launch {
            settingsRepo?.saveSttEngine(engine)
        }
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

    override fun onToggleAllowedApp(packageName: String, isAllowed: Boolean) {
        val current = _ui.value.allowedApps.toMutableSet()
        if (isAllowed) {
            current.add(packageName)
        } else {
            current.remove(packageName)
        }
        _ui.value = _ui.value.copy(allowedApps = current)
        settingsRepo?.let { repo ->
            viewModelScope.launch {
                repo.setAllowedApps(current)
            }
        }
    }

    override fun onUpdateQuietHours(startHour: Int, endHour: Int) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepo?.saveQuietHours(startHour, endHour)
            loadInitialData()
        }
    }

    override fun onToggleCalendarTriggers(enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepo?.saveCalendarTriggersEnabled(enabled)
            loadInitialData()
        }
    }

    override fun onToggleAutomationConfirmation(enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepo?.saveAutomationConfirmationEnabled(enabled)
            loadInitialData()
        }
    }

    override fun onUpdateAutomationMaxSteps(maxSteps: Int) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepo?.saveAutomationMaxSteps(maxSteps)
            loadInitialData()
        }
    }

    fun refreshHealthConnectStatus() {
        viewModelScope.launch(ioDispatcher) {
            val manager = HealthConnectManager(getApplication())
            val available = manager.isAvailable()
            val granted = if (available) manager.hasPermissions() else false
            val summary = if (available && granted && _ui.value.isHealthConnectEnabled) {
                runCatching { manager.readHealthSummary() }.getOrNull()
            } else null

            val summaryText = summary?.let { s ->
                val items = mutableListOf<String>()
                s.steps?.let { items.add("Bước chân 24h: ${"%,d".format(it)}") }
                s.avgHeartRate?.let { items.add("Nhịp tim TB: ${"%.0f".format(it)} bpm") }
                s.sleepDurationFormatted?.let { items.add("Ngủ: $it") }
                if (items.isNotEmpty()) items.joinToString(" | ") else null
            }

            _ui.value = _ui.value.copy(
                isHealthConnectAvailable = available,
                isHealthConnectGranted = granted,
                healthSummaryText = summaryText
            )
        }
    }

    override fun onToggleHealthConnect(enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            settingsRepo?.saveHealthConnectEnabled(enabled)
            refreshHealthConnectStatus()
        }
    }

    override fun onRefreshHealthConnectStatus() {
        refreshHealthConnectStatus()
    }

    override fun onBiometricAuthResult(success: Boolean) {
        if (success) {
            onBiometricSuccess()
        } else {
            onBiometricCancel()
        }
    }

    override fun onBiometricSuccess() {
        val action = _ui.value.pendingBiometricAction ?: return
        viewModelScope.launch(ioDispatcher) {
            _ui.value = _ui.value.copy(pendingBiometricAction = null)
            boundService?.grantOwnerSessionFromBiometric(ownerId = 1)
            val isOwner = isOwnerSessionAuthenticated()
            _isOwner.value = isOwner
            val targetArgs = action.rawArgs ?: try { JSONObject(action.argsJson) } catch (_: Exception) { JSONObject() }
            val result = toolExecutor.executeAfterBiometric(
                name = action.toolName,
                args = targetArgs,
                isOwner = isOwner
            )
            val resultMsg = result.data.optString("message", result.data.optString("answer", "Đã xác thực sinh trắc học và thực thi thành công."))
            chatRepo?.addMessageOrQuickCall(
                question = action.message,
                answer = resultMsg,
                isForeground = true
            )
            val updatedMessages = chatRepo?.getActiveSessionMessages() ?: emptyList()
            val updatedSessions = chatRepo?.getAllSessions(_ui.value.searchQuery) ?: emptyList()
            withContext(mainDispatcher) {
                _ui.value = _ui.value.copy(
                    state = JarvisState.Standby,
                    messages = updatedMessages,
                    sessions = updatedSessions
                )
            }
            loadInitialData()
        }
    }

    override fun onBiometricCancel() {
        val action = _ui.value.pendingBiometricAction
        viewModelScope.launch(ioDispatcher) {
            _ui.value = _ui.value.copy(pendingBiometricAction = null)
            val msg = "Đã hủy thao tác do không xác thực được sinh trắc học."
            if (action != null) {
                chatRepo?.addMessageOrQuickCall(
                    question = action.message,
                    answer = msg,
                    isForeground = true
                )
            }
            val updatedMessages = chatRepo?.getActiveSessionMessages() ?: emptyList()
            val updatedSessions = chatRepo?.getAllSessions(_ui.value.searchQuery) ?: emptyList()
            withContext(mainDispatcher) {
                _ui.value = _ui.value.copy(
                    state = JarvisState.Standby,
                    messages = updatedMessages,
                    sessions = updatedSessions
                )
            }
        }
    }

    override fun onBiometricNotSupported() {
        val action = _ui.value.pendingBiometricAction
        viewModelScope.launch(ioDispatcher) {
            _ui.value = _ui.value.copy(pendingBiometricAction = null)
            val msg = "Thiết bị chưa cài khóa màn hình/sinh trắc học. Vui lòng thiết lập trong Cài đặt Android."
            if (action != null) {
                chatRepo?.addMessageOrQuickCall(
                    question = action.message,
                    answer = msg,
                    isForeground = true
                )
            }
            val updatedMessages = chatRepo?.getActiveSessionMessages() ?: emptyList()
            val updatedSessions = chatRepo?.getAllSessions(_ui.value.searchQuery) ?: emptyList()
            withContext(mainDispatcher) {
                _ui.value = _ui.value.copy(
                    state = JarvisState.Standby,
                    messages = updatedMessages,
                    sessions = updatedSessions
                )
            }
        }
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

    fun loadOwnerList() {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            try {
                val db = SpeakersDatabase.getInstance(context)
                var templates = db.ownerTemplateDao().getAllTemplates()
                if (templates.isEmpty()) {
                    val legacy = db.speakerDao().getOwnerSpeaker()
                    if (legacy != null) {
                        val migrated = OwnerTemplateEntity(
                            id = 1,
                            name = legacy.name,
                            embedding = legacy.embeddingBlob,
                            createdAt = legacy.createdAt,
                            backend = "UNKNOWN",
                            dimension = 0,
                            metadataTrusted = false
                        )
                        db.ownerTemplateDao().insertTemplate(migrated)
                        templates = listOf(migrated)
                    }
                }
                val list = mutableListOf<OwnerUiModel>()
                val t1 = templates.find { it.id == 1 }
                val isT1Valid = t1 != null && t1.metadataTrusted &&
                    ((t1.backend == "CAMPP" && t1.dimension == 192) ||
                        (t1.backend == "ECAPA" && t1.dimension == 192) ||
                        (t1.backend == "MFCC" && t1.dimension == 26))
                val t1DefaultName = VoicePersona.resolveOwnerTitle(1, null).replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                list.add(OwnerUiModel(id = 1, name = t1?.name?.ifBlank { null } ?: t1DefaultName, isEnrolled = isT1Valid, threshold = t1?.thresholdOverride))

                val t2 = templates.find { it.id == 2 }
                val isT2Valid = t2 != null && t2.metadataTrusted &&
                    ((t2.backend == "CAMPP" && t2.dimension == 192) ||
                        (t2.backend == "ECAPA" && t2.dimension == 192) ||
                        (t2.backend == "MFCC" && t2.dimension == 26))
                val t2DefaultName = VoicePersona.resolveOwnerTitle(2, null).replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                if (t2 != null || list.any { it.isEnrolled }) {
                    list.add(OwnerUiModel(id = 2, name = t2?.name?.ifBlank { null } ?: t2DefaultName, isEnrolled = isT2Valid, threshold = t2?.thresholdOverride))
                }

                _ownerList.value = list
                _ui.value = _ui.value.copy(ownerList = list)
                _isOwnerVoiceEnrolled.value = isT1Valid || isT2Valid
            } catch (e: Exception) {
                Log.e(TAG, "Unable to read owner templates list", e)
            }
        }
    }

    override fun onEnrollOwnerVoice(onResult: (String) -> Unit) {
        onEnrollOwnerVoice(ownerId = 1, ownerName = "Hồ sơ 1", onResult = onResult)
    }

    override fun onEnrollOwnerVoice(ownerId: Int, ownerName: String, onResult: (String) -> Unit) {
        if (ownerEnrollmentJob?.isActive == true) return

        val currentEnrolled = _ownerList.value.filter { it.isEnrolled }
        if (currentEnrolled.isNotEmpty() && !isOwnerSessionAuthenticated()) {
            val msg = "Cần xác minh danh tính hiện tại trước khi thêm hoặc thay đổi mẫu giọng!"
            _enrollmentState.value = EnrollmentUiState.Error(msg)
            onResult(msg)
            return
        }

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
                    speakerName = ownerName.ifBlank { "Hồ sơ $ownerId" },
                    ownerId = ownerId
                )

                if (enrolled) {
                    val message = "Đã đăng ký mẫu giọng cho $ownerName"
                    Log.i("EnrollmentManager", "Owner $ownerId speaker profile saved")
                    _enrollmentState.value = EnrollmentUiState.Success(message)
                    loadOwnerList()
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

    override fun onDeleteOwnerVoice(ownerId: Int, onResult: (String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val currentEnrolled = _ownerList.value.filter { it.isEnrolled }
            if (currentEnrolled.isNotEmpty() && !isOwnerSessionAuthenticated()) {
                val msg = "Cần xác minh danh tính hiện tại trước khi xóa mẫu giọng!"
                withContext(Dispatchers.Main) { onResult(msg) }
                return@launch
            }

            try {
                val context = getApplication<Application>()
                val db = SpeakersDatabase.getInstance(context)
                db.ownerTemplateDao().deleteTemplateById(ownerId)
                if (ownerId == 1) {
                    db.speakerDao().deleteOwnerSpeaker()
                }
                loadOwnerList()
                withContext(Dispatchers.Main) { onResult("Đã xóa mẫu giọng Owner $ownerId") }
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting owner template: ${e.message}", e)
                withContext(Dispatchers.Main) { onResult("Lỗi xóa mẫu giọng: ${e.message}") }
            }
        }
    }

    override fun onCancelOwnerEnrollment() {
        ownerEnrollmentJob?.cancel()
        ownerEnrollmentJob = null
        _enrollmentState.value = EnrollmentUiState.Idle
        resetEnrollmentWizard(ownerId = _wizardState.value.ownerId, ownerName = _wizardState.value.ownerName)
    }

    override fun onOpenEnrollmentWizard(ownerId: Int, ownerName: String) {
        resetEnrollmentWizard(ownerId, ownerName)
        onMeasureEnrollmentNoise()
    }

    private fun resetEnrollmentWizard(ownerId: Int, ownerName: String) {
        wizardSamplePcms.clear()
        wizardTestWakePcm = null
        _wizardState.value = com.jarvis.mobile.ui.home.EnrollmentWizardUiState(
            step = com.jarvis.mobile.ui.home.EnrollmentWizardStep.NOISE_CHECK,
            ownerId = ownerId,
            ownerName = ownerName.ifBlank { "Hồ sơ $ownerId" }
        )
    }

    override fun onMeasureEnrollmentNoise() {
        if (ownerEnrollmentJob?.isActive == true) return
        ownerEnrollmentJob = viewModelScope.launch(Dispatchers.Main) {
            val service = boundService ?: run {
                _wizardState.value = _wizardState.value.copy(errorMessage = "Service chưa kết nối")
                return@launch
            }
            _wizardState.value = _wizardState.value.copy(isBusy = true, errorMessage = null)
            try {
                val floorRms = service.measureAmbientNoiseFloor(durationMs = 1500L) { db ->
                    _wizardState.value = _wizardState.value.copy(liveDbfs = db)
                }
                val floorDb = com.jarvis.mobile.voice.verifier.EnrollmentQualityEvaluator.computeDbfs(floorRms)
                val env = com.jarvis.mobile.voice.verifier.EnrollmentQualityEvaluator.evaluateNoiseEnvironment(floorRms)
                _wizardState.value = _wizardState.value.copy(
                    isBusy = false,
                    noiseFloorRms = floorRms,
                    noiseFloorDbfs = floorDb,
                    noiseEnv = env,
                    hasCheckedNoise = true
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _wizardState.value = _wizardState.value.copy(
                    isBusy = false,
                    errorMessage = e.message ?: "Không thể đo độ ồn nền"
                )
            }
        }
    }

    override fun onProceedToEnrollmentSamples() {
        _wizardState.value = _wizardState.value.copy(
            step = com.jarvis.mobile.ui.home.EnrollmentWizardStep.RECORDING_SAMPLES,
            currentSampleIndex = 0,
            errorMessage = null
        )
    }

    override fun onRecordEnrollmentSample(sampleIndex: Int) {
        if (ownerEnrollmentJob?.isActive == true) return
        val currentEnrolled = _ownerList.value.filter { it.isEnrolled }
        if (currentEnrolled.isNotEmpty() && !isOwnerSessionAuthenticated()) {
            _wizardState.value = _wizardState.value.copy(
                errorMessage = "Cần xác minh danh tính hiện tại (hoặc xóa mẫu cũ) trước khi ghi lại."
            )
            return
        }
        ownerEnrollmentJob = viewModelScope.launch(Dispatchers.Main) {
            val service = boundService ?: run {
                _wizardState.value = _wizardState.value.copy(errorMessage = "Service chưa kết nối")
                return@launch
            }
            _wizardState.value = _wizardState.value.copy(
                isBusy = true,
                currentSampleIndex = sampleIndex,
                liveDbfs = -96.0,
                errorMessage = null
            )
            try {
                val chunks = service.captureEnrollmentPhrase(durationMs = 2600L) { db ->
                    _wizardState.value = _wizardState.value.copy(liveDbfs = db)
                }
                val quality = com.jarvis.mobile.voice.verifier.EnrollmentQualityEvaluator.evaluatePhraseAudio(
                    chunks = chunks,
                    noiseFloorRms = _wizardState.value.noiseFloorRms
                )
                if (quality.accepted) {
                    wizardSamplePcms[sampleIndex] = chunks
                } else {
                    wizardSamplePcms.remove(sampleIndex)
                }
                val sampleResult = com.jarvis.mobile.ui.home.EnrollmentSampleResult(
                    index = sampleIndex,
                    accepted = quality.accepted,
                    avgDbfs = quality.avgDbfs,
                    peakDbfs = quality.peakDbfs,
                    snrDb = quality.snrDb,
                    durationMs = quality.durationMs,
                    isClipping = quality.isClipping,
                    issue = quality.issue
                )
                _wizardState.value = _wizardState.value.copy(
                    isBusy = false,
                    sampleResults = _wizardState.value.sampleResults + (sampleIndex to sampleResult)
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _wizardState.value = _wizardState.value.copy(
                    isBusy = false,
                    errorMessage = e.message ?: "Không thể thu mẫu giọng"
                )
            }
        }
    }

    override fun onNextEnrollmentSampleOrCalibrate() {
        val nextIdx = _wizardState.value.currentSampleIndex + 1
        if (nextIdx >= com.jarvis.mobile.ui.home.DEFAULT_ENROLLMENT_PROMPTS.size) {
            _wizardState.value = _wizardState.value.copy(
                step = com.jarvis.mobile.ui.home.EnrollmentWizardStep.CALIBRATION_TEST,
                calibrationScore = null,
                recommendedThreshold = null,
                errorMessage = null
            )
        } else {
            _wizardState.value = _wizardState.value.copy(
                currentSampleIndex = nextIdx,
                liveDbfs = -96.0,
                errorMessage = null
            )
        }
    }

    override fun onRunEnrollmentCalibrationTest() {
        if (ownerEnrollmentJob?.isActive == true) return
        ownerEnrollmentJob = viewModelScope.launch(Dispatchers.Main) {
            val service = boundService ?: run {
                _wizardState.value = _wizardState.value.copy(errorMessage = "Service chưa kết nối")
                return@launch
            }
            val orderedPcms = (0 until com.jarvis.mobile.ui.home.DEFAULT_ENROLLMENT_PROMPTS.size)
                .mapNotNull { wizardSamplePcms[it] }
            if (orderedPcms.size < com.jarvis.mobile.ui.home.DEFAULT_ENROLLMENT_PROMPTS.size) {
                _wizardState.value = _wizardState.value.copy(errorMessage = "Chưa thu đủ 5 mẫu hợp lệ.")
                return@launch
            }
            _wizardState.value = _wizardState.value.copy(isBusy = true, liveDbfs = -96.0, errorMessage = null)
            try {
                val testChunks = service.captureEnrollmentPhrase(durationMs = 2200L) { db ->
                    _wizardState.value = _wizardState.value.copy(liveDbfs = db)
                }
                val quality = com.jarvis.mobile.voice.verifier.EnrollmentQualityEvaluator.evaluatePhraseAudio(
                    chunks = testChunks,
                    noiseFloorRms = _wizardState.value.noiseFloorRms
                )
                if (!quality.accepted) {
                    _wizardState.value = _wizardState.value.copy(
                        isBusy = false,
                        errorMessage = "Câu test chưa rõ (${quality.issue}). Vui lòng thử lại."
                    )
                    return@launch
                }
                val context = getApplication<Application>().applicationContext
                val speakersDb = SpeakersDatabase.getInstance(context)
                val verifier = wizardVerifier ?: ONNXSpeakerVerifier(
                    context = context,
                    speakersDb = speakersDb,
                    cipher = SpeakerCipher()
                ).also { wizardVerifier = it }
                val manager = MultiPhraseEnrollmentManager(verifier)
                val preview = manager.previewCalibration(orderedPcms, testChunks)
                if (preview == null) {
                    _wizardState.value = _wizardState.value.copy(
                        isBusy = false,
                        errorMessage = "Không thể trích xuất vector CAM++. Vui lòng thử lại."
                    )
                    return@launch
                }
                wizardTestWakePcm = testChunks
                _wizardState.value = _wizardState.value.copy(
                    isBusy = false,
                    calibrationScore = preview.wakeSimilarity,
                    recommendedThreshold = preview.recommendedThreshold
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _wizardState.value = _wizardState.value.copy(
                    isBusy = false,
                    errorMessage = e.message ?: "Lỗi khi đo hiệu chỉnh"
                )
            }
        }
    }

    override fun onConfirmSaveEnrollment(onResult: (String) -> Unit) {
        if (ownerEnrollmentJob?.isActive == true) return
        ownerEnrollmentJob = viewModelScope.launch(Dispatchers.Main) {
            val orderedPcms = (0 until com.jarvis.mobile.ui.home.DEFAULT_ENROLLMENT_PROMPTS.size)
                .mapNotNull { wizardSamplePcms[it] }
            val threshold = _wizardState.value.recommendedThreshold
            if (orderedPcms.size < com.jarvis.mobile.ui.home.DEFAULT_ENROLLMENT_PROMPTS.size || threshold == null) {
                _wizardState.value = _wizardState.value.copy(errorMessage = "Thiếu dữ liệu hiệu chỉnh.")
                return@launch
            }
            _wizardState.value = _wizardState.value.copy(isBusy = true, errorMessage = null)
            try {
                val context = getApplication<Application>().applicationContext
                val speakersDb = SpeakersDatabase.getInstance(context)
                val verifier = wizardVerifier ?: ONNXSpeakerVerifier(
                    context = context,
                    speakersDb = speakersDb,
                    cipher = SpeakerCipher()
                ).also { wizardVerifier = it }
                val manager = MultiPhraseEnrollmentManager(verifier)
                val saved = manager.enrollOwnerMultiPhrase(
                    context = context,
                    speakersDb = speakersDb,
                    phrasesPcmList = orderedPcms,
                    speakerName = _wizardState.value.ownerName,
                    ownerId = _wizardState.value.ownerId,
                    thresholdOverride = threshold,
                    noiseFloorRms = _wizardState.value.noiseFloorRms
                )
                if (saved) {
                    val msg = "Đã lưu 5 mẫu giọng cho ${_wizardState.value.ownerName} (ngưỡng ${String.format(java.util.Locale.US, "%.2f", threshold)})"
                    _wizardState.value = _wizardState.value.copy(
                        isBusy = false,
                        step = com.jarvis.mobile.ui.home.EnrollmentWizardStep.COMPLETED,
                        successMessage = msg
                    )
                    loadOwnerList()
                    onResult(msg)
                } else {
                    val msg = "Không thể lưu mẫu giọng (độ tương đồng giữa các mẫu chưa ổn định). Vui lòng ghi lại."
                    _wizardState.value = _wizardState.value.copy(isBusy = false, errorMessage = msg)
                    onResult(msg)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Lỗi lưu mẫu giọng"
                _wizardState.value = _wizardState.value.copy(isBusy = false, errorMessage = msg)
                onResult(msg)
            }
        }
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

    override fun onRunCleanupNow() {
        viewModelScope.launch {
            val appContext = getApplication<Application>().applicationContext
            val repo = settingsRepo ?: SettingsRepositoryImpl(appContext)
            repo.runCleanupNow(appContext)
        }
    }

    override fun onRunSelfDiagnosticsNow() {
        viewModelScope.launch(ioDispatcher) {
            try {
                Log.d("HealthMonitor", "Bắt đầu chạy chẩn đoán thủ công (SelfImprovementWorker)...")
                val appContext = getApplication<Application>().applicationContext
                val database = db ?: JarvisDatabase.getInstance(appContext)
                val healthMonitor = HealthMonitor(appContext, database)

                val snapshot = healthMonitor.collectSnapshot()
                Log.d("HealthMonitor", "Snapshot: status=${snapshot.healthStatus}, battery=${snapshot.batteryPercent}%, thermal=${snapshot.thermalStatus}")

                val gaps = healthMonitor.detectCapabilityGaps()
                Log.d("CapabilityGap", "Found ${gaps.size} gaps")

                if (gaps.isNotEmpty()) {
                    val proposalGenerator = ProposalGenerator(healthMonitor, modelRouter = null, proposalDao = database.improvementProposalDao())
                    val proposals = proposalGenerator.generateProposals(gaps)
                    Log.d("ProposalGenerator", "Generated ${proposals.size} proposals")
                } else {
                    Log.d("ProposalGenerator", "No gaps found, skipped proposal generation.")
                }
            } catch (e: Exception) {
                Log.e("HealthMonitor", "Lỗi khi chạy chẩn đoán thủ công: ${e.message}", e)
            }
        }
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
        onDeleteOwnerVoice(1) {}
    }

    override fun onAddTodo(title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.todoDao()?.insert(TodoEntity(title = clean))
            } catch (e: Exception) {
                Log.e(TAG, "Unable to add Todo", e)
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

    override fun onAddNote(title: String, content: String) {
        val cleanTitle = title.trim()
        val cleanContent = content.trim()
        if (cleanTitle.isEmpty() && cleanContent.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.noteDao()?.insert(
                    NoteEntity(
                        title = cleanTitle.ifEmpty { "Ghi chú" },
                        content = cleanContent
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Unable to add Note", e)
            }
        }
    }

    override fun onDeleteNote(id: Long) {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.noteDao()?.deleteById(id)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to delete Note $id", e)
            }
        }
    }

    override fun onAddReminder(title: String, targetEpochMillis: Long, isAlarm: Boolean) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            try {
                val id = db?.reminderDao()?.insert(
                    ReminderEntity(
                        title = cleanTitle,
                        targetEpochMillis = targetEpochMillis,
                        isAlarm = isAlarm
                    )
                ) ?: return@launch
                val scheduler = com.jarvis.mobile.reminder.ReminderScheduler(getApplication())
                if (scheduler.canScheduleExactAlarms()) {
                    scheduler.scheduleReminder(
                        id = id,
                        title = cleanTitle,
                        targetEpochMillis = targetEpochMillis,
                        isAlarm = isAlarm
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Unable to add Reminder", e)
            }
        }
    }

    override fun onCompleteReminder(id: Long) {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.reminderDao()?.markCompleted(id)
                com.jarvis.mobile.reminder.ReminderScheduler(getApplication()).cancelReminder(id)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to complete Reminder $id", e)
            }
        }
    }

    override fun onDeleteReminder(id: Long) {
        viewModelScope.launch(ioDispatcher) {
            try {
                com.jarvis.mobile.reminder.ReminderScheduler(getApplication()).cancelReminder(id)
                db?.reminderDao()?.deleteById(id)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to delete Reminder $id", e)
            }
        }
    }

    override fun onCancelTask(taskId: String) {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.taskDao()?.updateTaskStatus(
                    taskId = taskId,
                    status = "CANCELLED",
                    progress = 0,
                    result = "Đã hủy bởi người dùng"
                )
            } catch (e: Exception) {
                Log.e(TAG, "Unable to cancel Task $taskId", e)
            }
        }
    }

    override fun onDeleteTask(taskId: String) {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.taskDao()?.deleteTaskById(taskId)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to delete Task $taskId", e)
            }
        }
    }

    override fun onClearFinishedTasks() {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.taskDao()?.clearFinishedTasks()
            } catch (e: Exception) {
                Log.e(TAG, "Unable to clear finished tasks", e)
            }
        }
    }

    override fun onApproveAction(id: Long, onComplete: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val isOwner = isOwnerSessionAuthenticated()
                val res = toolExecutor.executeApproved(
                    id,
                    isOwner = isOwner,
                    ownerId = if (isOwner) {
                        boundService?.getVerifiedOwnerId() ?: ownerIdOverride?.invoke()
                    } else null,
                    ownerVerifiedAtElapsedMs = if (isOwner) {
                        boundService?.getOwnerVerifiedAtElapsedMs() ?: 0L
                    } else 0L
                )
                val isSuccess = res.data.optBoolean("success", false) || res.data.optBoolean("ok", false)
                if (isSuccess) {
                    val waitingTask = db?.taskDao()?.getAllTasks()
                        ?.firstOrNull { it.status == "WAITING_APPROVAL" }
                    if (waitingTask != null) {
                        db?.taskDao()?.updateTaskStatus(
                            taskId = waitingTask.id,
                            status = "SUCCEEDED",
                            progress = 100,
                            result = "Đã thực thi qua UI"
                        )
                    }
                    withContext(mainDispatcher) {
                        _ui.value = _ui.value.copy(state = JarvisState.Standby)
                    }
                }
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

    override fun onImportDocument(uri: Uri) {
        viewModelScope.launch(ioDispatcher) {
            _ui.value = _ui.value.copy(isKnowledgeProcessing = true)
            try {
                val app = getApplication<Application>()
                val contentResolver = app.contentResolver
                val rawMime = contentResolver.getType(uri).orEmpty().lowercase()
                val fileName = getFileNameFromUri(uri).orEmpty()
                val title = fileName.ifBlank { "Tài liệu ${System.currentTimeMillis()}" }

                val isPdf = rawMime == "application/pdf" || fileName.endsWith(".pdf", ignoreCase = true)
                val isImage = rawMime.startsWith("image/") ||
                        fileName.endsWith(".png", ignoreCase = true) ||
                        fileName.endsWith(".jpg", ignoreCase = true) ||
                        fileName.endsWith(".jpeg", ignoreCase = true) ||
                        fileName.endsWith(".webp", ignoreCase = true)

                when {
                    isPdf -> {
                        knowledgeBaseManager.ingestPdf(app, uri, title)
                    }
                    isImage -> {
                        knowledgeBaseManager.ingestImage(app, uri, title)
                    }
                    else -> {
                        val content = contentResolver.openInputStream(uri)?.use { stream ->
                            stream.bufferedReader(Charsets.UTF_8).readText()
                        }.orEmpty()

                        if (content.isBlank()) {
                            Log.w(TAG, "Import document failed: empty content from $uri")
                        } else {
                            knowledgeBaseManager.ingestDocument(title, content, uri.toString(), "text/plain")
                        }
                    }
                }
                loadInitialData()
            } catch (e: Exception) {
                Log.e(TAG, "Error importing document from $uri: ${e.message}", e)
            } finally {
                _ui.value = _ui.value.copy(isKnowledgeProcessing = false)
            }
        }
    }

    private fun getFileNameFromUri(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        return try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1 && cursor.moveToFirst()) {
                    cursor.getString(nameIndex)
                } else null
            }
        } catch (e: Exception) {
            uri.lastPathSegment
        }
    }

    override fun onDeleteDocument(documentId: Long) {
        viewModelScope.launch(ioDispatcher) {
            try {
                knowledgeBaseManager.deleteDocument(documentId)
                loadInitialData()
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting document $documentId: ${e.message}", e)
            }
        }
    }

    override fun onApproveProposal(proposalId: Long, onComplete: () -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val manager = db?.let { ProposalManager(it) }
            manager?.approveProposal(proposalId)
            loadInitialData()
            withContext(mainDispatcher) { onComplete() }
        }
    }

    override fun onRejectProposal(proposalId: Long, onComplete: () -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val manager = db?.let { ProposalManager(it) }
            manager?.rejectProposal(proposalId)
            loadInitialData()
            withContext(mainDispatcher) { onComplete() }
        }
    }

    override fun onStartImplementation(proposalId: Long, onComplete: () -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val manager = db?.let { ProposalManager(it) }
            manager?.startImplementation(proposalId)
            loadInitialData()
            withContext(mainDispatcher) { onComplete() }
        }
    }

    override fun onCompleteImplementation(proposalId: Long, onComplete: () -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val manager = db?.let { ProposalManager(it) }
            manager?.completeImplementation(proposalId)
            loadInitialData()
            withContext(mainDispatcher) { onComplete() }
        }
    }

    override fun onRollbackProposal(proposalId: Long, onComplete: () -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val manager = db?.let { ProposalManager(it) }
            manager?.rollbackProposal(proposalId)
            loadInitialData()
            withContext(mainDispatcher) { onComplete() }
        }
    }

    override fun onGetProposalHistory(proposalId: Long, onResult: (List<ProposalHistoryEntity>) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val manager = db?.let { ProposalManager(it) }
            val history = manager?.getProposalHistory(proposalId).orEmpty()
            withContext(mainDispatcher) { onResult(history) }
        }
    }

    override fun onReindexDocument(documentId: Long, onResult: (Boolean) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            _ui.value = _ui.value.copy(isKnowledgeProcessing = true)
            val success = try {
                val app = getApplication<Application>()
                knowledgeBaseManager.reindexDocument(documentId, app)
            } catch (e: Exception) {
                Log.e(TAG, "Error reindexing document $documentId: ${e.message}", e)
                false
            } finally {
                _ui.value = _ui.value.copy(isKnowledgeProcessing = false)
            }
            loadInitialData()
            withContext(mainDispatcher) {
                onResult(success)
            }
        }
    }

    override fun onGetDocumentDetails(documentId: Long, onResult: (chunkCount: Int, totalSizeBytes: Long) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val count = knowledgeBaseManager.getDocumentChunkCount(documentId)
            val size = knowledgeBaseManager.getDocumentTotalSize(documentId)
            withContext(mainDispatcher) {
                onResult(count, size)
            }
        }
    }

    override fun onToggleWorkflow(id: String, isEnabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.workflowDao()?.updateEnabledStatus(id, isEnabled)
                val wf = db?.workflowDao()?.getWorkflowById(id)
                if (wf != null) {
                    if (isEnabled) {
                        WorkflowScheduler.schedule(getApplication(), wf)
                    } else {
                        WorkflowScheduler.cancel(getApplication(), id)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "onToggleWorkflow error: ${e.message}", e)
            }
        }
    }

    override fun onDeleteWorkflow(id: String) {
        viewModelScope.launch(ioDispatcher) {
            try {
                db?.workflowDao()?.deleteWorkflow(id)
                WorkflowScheduler.cancel(getApplication(), id)
            } catch (e: Exception) {
                Log.e(TAG, "onDeleteWorkflow error: ${e.message}", e)
            }
        }
    }

    override fun onSaveNoteToUri(note: NoteEntity, uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            var success = false
            try {
                val resolver = getApplication<Application>().contentResolver
                resolver.openOutputStream(uri)?.use { stream ->
                    val textToSave = "${note.title}\n\n${note.content}"
                    stream.write(textToSave.toByteArray(Charsets.UTF_8))
                }
                success = true
            } catch (e: Exception) {
                Log.e(TAG, "onSaveNoteToUri error: ${e.message}", e)
            }
            withContext(mainDispatcher) {
                onResult(success)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        systemHealthMonitor.stopMonitoring()
        if (isServiceBound) {
            try {
                getApplication<Application>().unbindService(serviceConnection)
            } catch (_: Exception) {}
            isServiceBound = false
        }
        voiceController.release()
    }
}
