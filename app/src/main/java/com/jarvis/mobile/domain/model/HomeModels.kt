package com.jarvis.mobile.domain.model

import android.net.Uri
import com.jarvis.mobile.data.local.entity.DocumentEntity
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.ProposalHistoryEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.SystemHealthSnapshot
import com.jarvis.mobile.data.local.entity.TaskEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.local.entity.WorkflowEntity
import com.jarvis.mobile.voice.service.JarvisState
import org.json.JSONObject

/** Mẫu chủ nhân giọng nói (Multi-owner max 2). */
data class OwnerUiModel(
    val id: Int,
    val name: String,
    val isEnrolled: Boolean,
    val threshold: Float? = null
)

/** Một đoạn chat (session) trong Nhật ký. */
data class SessionSummary(
    val id: Long,
    val title: String,          // tiêu đề do Gemini tóm tắt; chưa có thì dùng câu hỏi đầu tiên
    val preview: String,        // tin cuối, đã có tiền tố "Bạn: " hoặc "JARVIS: "
    val startedAt: Long,
    val lastAt: Long,
    val messageCount: Int,
    val isCurrent: Boolean,
    val expiresAt: Long,        // lastAt + 30 ngày
)

/** Một lần "Gọi nhanh" (wake word khi đang ở app khác). Tự xóa sau 24 giờ. */
data class QuickCall(val id: Long, val question: String, val answer: String, val at: Long)

/** Một dòng nhật ký lệnh (tool) của hệ thống. */
data class ToolLogItem(
    val id: Long,
    val tool: String,
    val detail: String,
    val risk: Int,
    val decision: String,       // "ALLOWED", "DENIED", ...
    val at: Long,
)

data class GeminiUsage(val costUsd: Double, val callsToday: Int, val dailyLimit: Int, val avgLatencyMs: Long, val lastLatencyMs: Long = 0L)

data class DeviceHealthStatus(
    val batteryLevel: Int = 100,
    val isThermalThrottled: Boolean = false,
    val availableRamBytes: Long = 0L
)

data class ApprovalItem(
    val id: Long,
    val toolName: String,
    val details: String,
    val createdAt: Long,
    val expiresAt: Long
)

data class PendingBiometricAction(
    val toolName: String,
    val argsJson: String = "",
    val description: String = "",
    val rawArgs: JSONObject? = null,
    val message: String = ""
)

data class WakeSettings(
    val enabled: Boolean = false,
    val background: Boolean = false,
    val ownerOnly: Boolean = true,
    val liveMode: Boolean = false,    // Gemini Live Mode (Bidi-Streaming WebSocket API - Mục 3.10)
    val sensitivity: Float = 0.55f,   // 0 = ít nhầm, 1 = dễ gọi
    val headsetButton: Boolean = false,
    val alwaysOnBackground: Boolean = false,
    val guestModeEnabled: Boolean = false
)

data class VoiceOption(val id: String, val label: String)

data class VoiceSettings(
    val speak: Boolean = true,        // false = JARVIS chỉ trả lời bằng chữ
    val volume: Float = 0.7f,         // 0..1
    val rate: Float = 1.0f,           // 0.5..2.0
    val pitch: Float = 1.0f,          // 0.5..2.0
    val voiceId: String = "",
    val voices: List<VoiceOption> = emptyList(),
)

/** Nội dung đoạn chat đang xem trước trong Nhật ký. */
data class SessionPreview(val session: SessionSummary, val messages: List<ChatMessage>)

/** Toàn bộ dữ liệu màn hình chính. ViewModel tạo ra từ JarvisService + repository. */
data class HomeUiState(
    val state: JarvisState = JarvisState.Standby,
    val audioLevel: Float = 0f,
    val messages: List<ChatMessage> = emptyList(),     // tin của ĐOẠN HIỆN TẠI
    val partialText: String = "",
    val currentSession: SessionSummary? = null,
    val wake: WakeSettings = WakeSettings(),
    val voice: VoiceSettings = VoiceSettings(),
    val sessions: List<SessionSummary> = emptyList(),  // đã lọc theo ô tìm kiếm, mới nhất trước
    val searchQuery: String = "",
    val quickCalls: List<QuickCall> = emptyList(),
    val preview: SessionPreview? = null,
    val toolLogs: List<ToolLogItem> = emptyList(),
    val toolLogCount24h: Int = 0,
    val usage: GeminiUsage? = null,
    val pendingApprovals: List<ApprovalItem> = emptyList(),
    val isInteractingViaVoice: Boolean = false,
    val isVoiceMode: Boolean = false,
    val isWaitingForVoiceConfirm: Boolean = false,
    val memories: List<MemoryEntity> = emptyList(),
    val todos: List<TodoEntity> = emptyList(),
    val notes: List<NoteEntity> = emptyList(),
    val reminders: List<ReminderEntity> = emptyList(),
    val documents: List<DocumentEntity> = emptyList(),
    val tasks: List<TaskEntity> = emptyList(),
    val workflows: List<WorkflowEntity> = emptyList(),
    val selectedImageUri: Uri? = null,
    val isKnowledgeProcessing: Boolean = false,
    val isBackupProcessing: Boolean = false,
    val deviceHealth: DeviceHealthStatus = DeviceHealthStatus(),
    val allowedApps: Set<String> = setOf("com.zing.zalo", "com.facebook.orca", "org.telegram.messenger", "com.whatsapp"),
    val quietHours: Pair<Int, Int> = Pair(22, 7),
    val isCalendarTriggersEnabled: Boolean = true,
    val isAutomationConfirmationEnabled: Boolean = true,
    val automationMaxSteps: Int = 20,
    val isHealthConnectEnabled: Boolean = false,
    val isHealthConnectAvailable: Boolean = false,
    val isHealthConnectGranted: Boolean = false,
    val healthSummaryText: String? = null,
    val pendingBiometricAction: PendingBiometricAction? = null,
    val proactiveAuditLogs: List<LogEntity> = emptyList(),
    val healthSnapshot: SystemHealthSnapshot = SystemHealthSnapshot(),
    val ownerList: List<OwnerUiModel> = emptyList(),
    val sttEngine: SttEngineType = SttEngineType.AUTO
)

/** Mọi thao tác người dùng trên màn hình chính. */
interface HomeActions {
    fun onMic()
    fun onStopSpeaking()
    fun onSend(text: String)
    fun onSpeakMessage(text: String) {}
    fun onSwitchToLocalMode() {}
    fun onOpenOwnerVerification() {}
    fun onWakeChange(settings: WakeSettings)
    fun onVoiceChange(settings: VoiceSettings)
    fun onToggleGuestMode(enabled: Boolean) {}
    fun onToggleAllowedApp(packageName: String, isAllowed: Boolean) {}
    fun onUpdateQuietHours(startHour: Int, endHour: Int) {}
    fun onToggleCalendarTriggers(enabled: Boolean) {}
    fun onToggleAutomationConfirmation(enabled: Boolean) {}
    fun onUpdateAutomationMaxSteps(maxSteps: Int) {}
    fun onToggleHealthConnect(enabled: Boolean) {}
    fun onRefreshHealthConnectStatus() {}
    fun onBiometricAuthResult(success: Boolean) {}
    fun onBiometricSuccess() {}
    fun onBiometricCancel() {}
    fun onBiometricNotSupported() {}
    fun onVoiceProfileSelected(profileId: String) {}
    fun onSttEngineChange(engine: SttEngineType) {}
    fun onAddVocabulary(term: String, spokenForms: String, onResult: (String) -> Unit) {}
    fun onEnrollOwnerVoice(onResult: (String) -> Unit) {}
    fun onEnrollOwnerVoice(ownerId: Int, ownerName: String, onResult: (String) -> Unit) {}
    fun onOpenEnrollmentWizard(ownerId: Int, ownerName: String) {}
    fun onMeasureEnrollmentNoise() {}
    fun onProceedToEnrollmentSamples() {}
    fun onRecordEnrollmentSample(sampleIndex: Int) {}
    fun onNextEnrollmentSampleOrCalibrate() {}
    fun onRunEnrollmentCalibrationTest() {}
    fun onConfirmSaveEnrollment(onResult: (String) -> Unit) {}
    fun onDeleteOwnerVoice(ownerId: Int, onResult: (String) -> Unit) {}
    fun onCancelOwnerEnrollment() {}
    fun onNewSession()
    fun onSearch(query: String)
    fun onOpenPreview(sessionId: Long)
    fun onClosePreview()
    fun onResumeSession(sessionId: Long)
    fun onRenameSession(sessionId: Long, title: String)
    fun onDeleteSession(sessionId: Long)
    fun onEmergencyStop()
    fun onExportBackup(onComplete: () -> Unit = {}) { onComplete() }
    fun onRestoreBackup(onComplete: () -> Unit = {}) { onComplete() }
    fun onRunCleanupNow() {}
    fun onRunSelfDiagnosticsNow() {}
    fun onDeleteVoicePrint()
    fun onApproveAction(id: Long, onComplete: () -> Unit = {}) { onComplete() }
    fun onRejectAction(id: Long, onComplete: () -> Unit = {}) { onComplete() }
    fun onApproveProposal(proposalId: Long, onComplete: () -> Unit = {}) { onComplete() }
    fun onRejectProposal(proposalId: Long, onComplete: () -> Unit = {}) { onComplete() }
    fun onStartImplementation(proposalId: Long, onComplete: () -> Unit = {}) { onComplete() }
    fun onCompleteImplementation(proposalId: Long, onComplete: () -> Unit = {}) { onComplete() }
    fun onRollbackProposal(proposalId: Long, onComplete: () -> Unit = {}) { onComplete() }
    fun onGetProposalHistory(proposalId: Long, onResult: (List<ProposalHistoryEntity>) -> Unit = {}) {}
    fun onUpdateMemory(key: String, newValue: String, type: String, source: String) {}
    fun onDeleteMemory(key: String) {}
    fun onAddTodo(title: String) {}
    fun onCompleteTodo(id: Long) {}
    fun onDeleteTodo(id: Long) {}
    fun onAddNote(title: String, content: String) {}
    fun onDeleteNote(id: Long) {}
    fun onAddReminder(title: String, targetEpochMillis: Long, isAlarm: Boolean = false) {}
    fun onCompleteReminder(id: Long) {}
    fun onDeleteReminder(id: Long) {}
    fun onCancelTask(taskId: String) {}
    fun onDeleteTask(taskId: String) {}
    fun onClearFinishedTasks() {}
    fun onImportDocument(uri: Uri) {}
    fun onDeleteDocument(documentId: Long) {}
    fun onReindexDocument(documentId: Long, onResult: (Boolean) -> Unit = {}) {}
    fun onGetDocumentDetails(documentId: Long, onResult: (chunkCount: Int, totalSizeBytes: Long) -> Unit = { _, _ -> }) {}
    fun onSelectImage(uri: Uri?) {}
    fun onClearImage() {}
    fun onToggleWorkflow(id: String, isEnabled: Boolean) {}
    fun onDeleteWorkflow(id: String) {}
    fun onSaveNoteToUri(note: NoteEntity, uri: Uri, onResult: (Boolean) -> Unit = {}) {}
}
