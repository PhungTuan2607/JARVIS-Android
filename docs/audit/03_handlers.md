# PASS 3: Báo cáo Bảng Handler và Chuỗi Luồng Xử lý (Handlers & Flow Chains)

Báo cáo kiểm toán chi tiết về các điểm vào (Entry Points), sơ đồ chuỗi luồng xử lý (Flow Chains), bộ não runtime, mã chết (Dead Code) và quản lý tài nguyên/vòng đời ứng dụng.

---

## 1. Bảng Kiểm kê Điểm vào (Entry Points)

| # | File:Hàm điểm vào | Nơi gọi (File:Dòng) | Gọi tiếp đến đâu | Đích cuối cùng | Bằng chứng / Ghi chú |
|---|---|---|---|---|---|
| 1 | `MainActivity.kt:onCreate` | Hệ điều hành Android (Activity Lifecycle) | `requestMissingPermissions()`, `scheduleCleanupWorker()`, `setContent { JarvisHomeScreen }` | Khởi tạo ứng dụng, đăng ký WorkManager và render giao diện Compose | [MainActivity.kt:53] |
| 2 | `MainActivity.kt:requestMissingPermissions` | `MainActivity.kt:54` | `permissionLauncher.launch(...)` | Hộp thoại hệ thống xin quyền Micro, Location, Notifications | [MainActivity.kt:143] |
| 3 | `MainActivity.kt:scheduleCleanupWorker` | `MainActivity.kt:55` | `WorkManager.enqueueUniquePeriodicWork(...)` | Đăng ký tác vụ dọn dẹp định kỳ `CleanupWorker` (24h) | [MainActivity.kt:135] |
| 4 | `HomeViewModel.kt:onMic` | `JarvisHomeScreen.kt:543` | `voiceController.startListening()` / `stopListening()` | Bắt đầu/dừng thu âm STT trong `VoiceManager` / `AndroidSpeechToText` | [HomeViewModel.kt:280] |
| 5 | `HomeViewModel.kt:onStopSpeaking` | `JarvisHomeScreen.kt:312` | `voiceController.stopListening()`, `voiceController.speak("")` | Dừng phát âm thanh TTS ngay lập tức qua `AndroidTextToSpeech.stop()` | [HomeViewModel.kt:289] |
| 6 | `HomeViewModel.kt:onSend` | `Panels.kt:244` / `HomeViewModel.onTextRecognized` | `ChatRepository.addMessageOrQuickCall()`, `LocalBrain.ask()`, `voiceController.speak()` | Gửi câu hỏi tới Gemini API, ghi CSDL và đọc câu trả lời qua TTS | [HomeViewModel.kt:295] |
| 7 | `HomeViewModel.kt:onWakeChange` | `Panels.kt:93-112` | `SettingsRepository.saveWakeSettings()`, `Intent(JarvisService)` | Lưu cài đặt DataStore và khởi chạy/dừng `JarvisService` | [HomeViewModel.kt:364] |
| 8 | `HomeViewModel.kt:onVoiceChange` | `Panels.kt:122-138` | `SettingsRepository.saveVoiceSettings()`, `voiceController.setVoiceProfile()` | Lưu cài đặt DataStore và cập nhật tốc độ/độ cao đọc `AndroidTextToSpeech` | [HomeViewModel.kt:380] |
| 9 | `HomeViewModel.kt:onAddVocabulary` | `Panels.kt:163` | `ToolExecutor.execute("add_vocabulary")` | Thêm thuật ngữ và dạng phát âm vào bảng `vocabulary` trong Room CSDL | [HomeViewModel.kt:388] |
| 10 | `HomeViewModel.kt:onEnrollOwnerVoice` | `Panels.kt:178` | Trả về thông báo tĩnh (Có comment `// TODO (Bản 1.5)`) | [ĐỨT] Không gọi luồng thu âm mẫu giọng hay CSDL | [HomeViewModel.kt:403] |
| 11 | `HomeViewModel.kt:onNewSession` | `Panels.kt:206` / `LogPanel.kt:164` | `ChatRepository.startNewSession()` | Tạo và lưu `SessionEntity` mới trong CSDL | [HomeViewModel.kt:412] |
| 12 | `HomeViewModel.kt:onSearch` | `LogPanel.kt:135` | `ChatRepository.getAllSessions(query)` | Truy vấn lọc danh sách đoạn chat từ `ChatDao.searchSessions()` | [HomeViewModel.kt:426] |
| 13 | `HomeViewModel.kt:onOpenPreview` | `LogPanel.kt:152` | `ChatRepository.getSessionPreview(sessionId)` | Tải lịch sử tin nhắn của phiên chat từ `ChatDao` | [HomeViewModel.kt:435] |
| 14 | `HomeViewModel.kt:onClosePreview` | `LogPanel.kt:293` | Cập nhật `_ui.value = copy(preview = null)` | Đóng giao diện xem trước đoạn chat | [HomeViewModel.kt:444] |
| 15 | `HomeViewModel.kt:onResumeSession` | `LogPanel.kt:318` | `ChatRepository.resumeSession(sessionId)` | Đặt phiên được chọn làm phiên hoạt động hiện tại trong CSDL | [HomeViewModel.kt:448] |
| 16 | `HomeViewModel.kt:onRenameSession` | `LogPanel.kt:359` | `ChatRepository.renameSession(sessionId, title)` | Cập nhật tiêu đề phiên chat trong CSDL Room | [HomeViewModel.kt:463] |
| 17 | `HomeViewModel.kt:onDeleteSession` | `LogPanel.kt:365` | `ChatRepository.deleteSession(sessionId)` | Xóa phiên chat khỏi CSDL Room | [HomeViewModel.kt:476] |
| 18 | `HomeViewModel.kt:onEmergencyStop` | `LogPanel.kt:410` | `sendMessageJob.cancel()`, `voiceController.stopListening()`, `boundService.setWakeWordEnabled(false)` | Hủy tác vụ gửi tin, dừng TTS/STT, tắt service wake word và về `Standby` | [HomeViewModel.kt:491] |
| 19 | `HomeViewModel.kt:onExportBackup` | `LogPanel.kt:416` | `_backupEvents.tryEmit(RequestExport)` | Kích hoạt launcher SAF tạo tệp trên `MainActivity` | [HomeViewModel.kt:501] |
| 20 | `HomeViewModel.kt:onRestoreBackup` | `LogPanel.kt:417` | `_backupEvents.tryEmit(RequestImport)` | Kích hoạt launcher SAF mở tệp trên `MainActivity` | [HomeViewModel.kt:506] |
| 21 | `HomeViewModel.kt:exportBackupToUri` | `MainActivity.kt:111` | `BackupManager.exportBackup()` | Mã hóa AES-GCM và ghi dữ liệu CSDL ra tệp sao lưu Uri | [HomeViewModel.kt:510] |
| 22 | `HomeViewModel.kt:importBackupFromUri` | `MainActivity.kt:111` | `BackupManager.importBackup()` | Giải mã tệp sao lưu và ghi đè dữ liệu vào các bảng CSDL Room | [HomeViewModel.kt:527] |
| 23 | `HomeViewModel.kt:onDeleteVoicePrint` | `LogPanel.kt:468` | `SpeakersDatabase.speakerDao().deleteOwnerSpeaker()` | Xóa mẫu giọng chủ nhân khỏi CSDL `speakers.db` | [HomeViewModel.kt:552] |
| 24 | `HomeViewModel.kt:onApproveAction` | `LogPanel.kt:435` | `ToolExecutor.executeApproved(id)` | Thực thi tool được duyệt và đổi trạng thái approval sang `'APPROVED'` | [HomeViewModel.kt:564] |
| 25 | `HomeViewModel.kt:onRejectAction` | `LogPanel.kt:434` | `ToolExecutor.rejectApproval(id)` | Đổi trạng thái approval sang `'REJECTED'` trong CSDL | [HomeViewModel.kt:577] |
| 26 | `JarvisService.kt:onStartCommand` | Hệ điều hành Android (Service Intent) | `startForegroundNotification()`, `transitionToStandby()` / `transitionToMuted()` | Quản lý vòng đời dịch vụ chạy nền, thông báo thường trực và máy trạng thái | [JarvisService.kt:252] |
| 27 | `JarvisService.kt:setWakeWordEnabled` | `JarvisService.kt:265` / `HomeViewModel.kt:495` | `OpenWakeWordDetector` / `ClapDetector` `startListening()` / `stopListening()` | Bật/Tắt bộ lắng nghe từ kích hoạt Wake word và vỗ tay | [JarvisService.kt:224] |
| 28 | `JarvisService.kt:transitionToHandoff` | `OpenWakeWordDetector`, `ClapDetector`, `MediaSessionCompat` | `ONNXSpeakerVerifier.verifySpeaker()`, `transitionToListening()` | Dừng detector, xác minh mẫu giọng bằng ONNX và chuyển sang nghe câu lệnh | [JarvisService.kt:387] |
| 29 | `JarvisService.kt:transitionToListening` | `JarvisService.kt:418` | `OfflineSttEngine.startListening()` | Bắt đầu nhận dạng STT giọng nói kèm timeout không có tiếng nói 10 giây | [JarvisService.kt:426] |
| 30 | `JarvisService.kt:transitionToThinking` | `sttEngine.onFinalResult` callback | `LocalBrain.ask()`, `ToolExecutor.execute()`, `ChatRepository.addMessageOrQuickCall()` | Lọc quyền người lạ, gọi Gemini API, thực thi tool và lưu lịch sử CSDL | [JarvisService.kt:503] |
| 31 | `JarvisService.kt:transitionToSpeaking` | `JarvisService.kt:586` | `AndroidTextToSpeech.speak()`, `AudioPipeline.pcmFlow` (Barge-in) | Đọc câu trả lời bằng TTS và theo dõi âm lượng để ngắt lời nếu người dùng nói chen | [JarvisService.kt:600] |
| 32 | `AlarmReceiver.kt:onReceive` | Hệ điều hành Android (`AlarmManager` Broadcast) | `ReminderDao.markCompleted()`, `NotificationManager.notify()` | Cập nhật trạng thái hoàn thành nhắc nhở và hiển thị thông báo báo thức | [AlarmReceiver.kt:22] |
| 33 | `BootReceiver.kt:onReceive` | Hệ điều hành Android (`BOOT_COMPLETED` Broadcast) | `ReminderDao.getPending()`, `ReminderScheduler.scheduleReminder()` | Đăng ký lại toàn bộ lịch báo thức/nhắc việc vào `AlarmManager` sau khi khởi động máy | [BootReceiver.kt:12] |
| 34 | `CleanupWorker.kt:doWork` | Hệ điều hành Android (`WorkManager` Job) | `ChatRepository.cleanupExpiredData()` -> `ChatDao.deleteExpiredSessions()` & `deleteOldQuickCalls()` | Dọn dẹp các phiên chat >30 ngày và cuộc gọi nhanh >24 giờ | [CleanupWorker.kt:18] |

---

## 2. Các Luồng Chính (Main Flow Chains)

### Luồng 1: Bấm nói / Gõ chữ -> STT -> Xử lý văn bản -> `Brain.ask` -> Trả lời -> TTS
```
[Thao tác người dùng]
  │
  ├──► Gõ chữ: KeyboardPanel (Panels.kt:244) -> HomeViewModel.onSend(text)
  │      │
  │      └──► HomeViewModel.onSend() (HomeViewModel.kt:295)
  │             ├──► ChatRepository.addMessageOrQuickCall() (ChatRepository.kt:80) -> Room CSDL (messages/quick_calls)
  │             ├──► LocalBrain.ask(UserInput) (LocalBrain.kt:130)
  │             │      ├──► Nạp System Prompt + TimeBlock + MemoryBlock + VocabBlock
  │             │      ├──► Gửi HTTP POST tới Gemini API (https://generativelanguage.googleapis.com)
  │             │      ├──► Xử lý Function Calling (nếu Gemini đề xuất tool -> ToolExecutor.execute() -> lặp tối đa 3 lượt)
  │             │      └──► Trả về BrainReply(text)
  │             ├──► Ghi phản hồi vào CSDL qua ChatRepository
  │             └──► Nếu voice.speak = true: JarvisVoiceController.speak(replyText) -> AndroidTextToSpeech.speak()
  │
  └──► Bấm nói: Core Mic Button (JarvisHomeScreen.kt:543) -> HomeViewModel.onMic()
         │
         ├──► VoiceManager.startListening() / JarvisVoiceController.startListening()
         │      └──► AndroidSpeechToText.startListening() (AndroidSpeechToText.kt:50)
         │             └──► SpeechRecognizer callback onResults -> VoiceManager.onTextRecognized()
         │                    └──► HomeViewModel.onTextRecognized() (HomeViewModel.kt:265)
         │                           └──► HomeViewModel.onSend(cleanText) [Nối tiếp luồng trên]
```
- **Đánh giá**: **[HOÀN CHỈNH / KHÔNG ĐỨT]**. Luồng tương tác trực tiếp chạy hoàn chỉnh từ UI -> STT -> LocalBrain -> Gemini API -> Tool -> CSDL -> TTS.

---

### Luồng 2: Wake word -> Xác minh giọng -> Vào phiên -> Giữ phiên mở -> Về Standby
```
[Khởi chạy JarvisService]
  JarvisService.onStartCommand(ACTION_START) -> transitionToStandby() (JarvisService.kt:338)
    │
    ├──► AudioPipeline.start() (AudioPipeline.kt:85) -> Mở AudioRecord mic (16kHz PCM)
    ├──► OpenWakeWordDetector.startListening() & ClapDetector.startListening()
    │
    └──► [Phát hiện "Hey Jarvis" hoặc vỗ tay 2 lần]
           │
           └──► JarvisService.transitionToHandoff(detectedMs, startMs, source, score) (JarvisService.kt:387)
                  │
                  ├──► Dừng WakeWordDetector & ClapDetector
                  ├──► Dừng AudioPipeline
                  ├──► ONNXSpeakerVerifier.verifySpeaker(preRollChunks) (JarvisService.kt:403)
                  │      └──► Trích xuất vector 192D qua embedding_model.onnx, so sánh Cosine Similarity với mẫu giọng trong speakers.db -> Trả về (isOwner, similarityScore)
                  │
                  └──► JarvisService.transitionToListening(startTimestampMs) (JarvisService.kt:426)
                         │
                         ├──► AudioFocusManager.requestFocus()
                         ├──► OfflineSttEngine.startListening()
                         │      │
                         │      └──► [ĐỨT!] OfflineSttEngine.kt là khung giả lập chưa có bộ nhận dạng offline thật (như Vosk/Whisper local).
                         │           Mã nguồn OfflineSttEngine.kt chứa loop đọc PCM giả định và trả về văn bản rỗng hoặc timeout!
                         │           Khi SttEngine trả về văn bản rỗng -> JarvisService gọi handleVoiceError("Không nhận diện được nội dung") -> TTS đọc "Tôi không nghe rõ câu lệnh" -> transitionToStandby().
                         │
                         └──► (Nếu nhận diện được văn bản) -> transitionToThinking(cleanText) (JarvisService.kt:503)
                                │
                                ├──► Lọc người lạ: Nếu !isOwner và câu hỏi cá nhân -> Bị chặn ("Từ chối: Chưa xác minh giọng chủ nhân")
                                ├──► LocalBrain.ask(prompt, speakerScore, isOwner) -> Gemini API
                                ├──► ChatRepository.addMessageOrQuickCall() -> Ghi CSDL
                                ├──► transitionToSpeaking(replyText) -> AndroidTextToSpeech.speak()
                                └──► TTS hoàn thành -> mainHandler.postDelayed(TTS_AUDIO_TAIL_DELAY_MS) -> transitionToStandby()
```
- **Đánh giá điểm ĐỨT**: **[ĐỨT tại OfflineSttEngine]**. Trong `JarvisService.kt`, nhận dạng STT sau Wake word được giao cho `OfflineSttEngine` (`JarvisService.kt:149`). `OfflineSttEngine.kt` chưa tích hợp engine STT offline thật, dẫn đến sau wake word & verifier, luồng STT chạy nền không nhận dạng được câu lệnh rảnh tay.

---

### Luồng 3: `remember` / `recall` / `forget` từ lệnh của model tới Room
```
LocalBrain.ask() (Gemini API trả về Function Call)
  │
  ├──► (1) remember(key, value, type)
  │      │
  │      └──► ToolExecutor.execute("remember", args) (ToolExecutor.kt:874)
  │             ├──► PolicyEngine.evaluateWithSpeakerVerification("remember") -> LEVEL_1_MILD -> ALLOW
  │             ├──► Kiểm tra trùng key: Nếu key đã tồn tại trong DB và !isSessionApproved -> [CẦN XÁC NHẬN] -> Tạo ApprovalEntity ('PENDING') trong approvals table -> Trả về requires_confirmation = true
  │             └──► Nếu key mới hoặc đã approved:
  │                    ├──► MemoryEventDao.insert(MemoryEventEntity(action="INSERT"/"UPDATE"))
  │                    ├──► MemoryDao.upsert(MemoryEntity(key, value, type, source, tier, importance))
  │                    └──► Ghi LogEntity vào logDao (với nội dung cá nhân được mã hóa REDACTED)
  │
  ├──► (2) recall(query)
  │      │
  │      └──► ToolExecutor.execute("recall", args) (ToolExecutor.kt:968)
  │             ├──► PolicyEngine.evaluateWithSpeakerVerification("recall") -> LEVEL_0_VIEW -> ALLOW (Nếu không phải chủ nhân -> DENY)
  │             ├──► MemoryDao.search(query) -> Lọc `supersededBy.isEmpty()` & `confidence >= 0.4f` -> Trả về top 5 MemoryEntity
  │             └──► Ghi LogEntity vào logDao
  │
  └──► (3) forget_memory(key)
         │
         └──► ToolExecutor.execute("forget_memory", args) (ToolExecutor.kt:1033)
                ├──► PolicyEngine.evaluateWithSpeakerVerification("forget_memory") -> LEVEL_2_SENSITIVE
                │      ├──► Nếu chưa có session confirmation / PIN -> CONFIRM_REQUIRED -> Tạo ApprovalEntity ('PENDING') -> Trả về prompt xác nhận
                │      └──► Nếu đã confirm (isSessionApproved = true) -> ALLOW
                └──► Khi ALLOW:
                       ├──► MemoryEventDao.insert(MemoryEventEntity(action="DELETE"))
                       ├──► MemoryDao.deleteByKey(key)
                       └──► Ghi LogEntity vào logDao
```
- **Đánh giá**: **[HOÀN CHỈNH / KHÔNG ĐỨT]**. Luồng đi qua đúng `PolicyEngine` đánh giá rủi ro (Level 0-2), phân quyền người nói (Owner vs Guest), tạo `ApprovalEntity` khi cần xác nhận, ghi nhật ký `memory_events` và lưu/xóa trong `JarvisDatabase`.

---

### Luồng 4: Todo / Note / Reminder / Alarm
```
LocalBrain.ask() (Gemini API đề xuất tool)
  │
  ├──► (1) add_todo / complete_todo / delete_todo:
  │      ToolExecutor.execute() -> PolicyEngine -> TodoDao.insert() / markCompleted() / deleteById() / deleteByTitle()
  │
  ├──► (2) add_note / list_notes:
  │      ToolExecutor.execute() -> PolicyEngine -> NoteDao.insert() / getAll()
  │
  └──► (3) set_reminder / set_alarm:
         │
         └──► ToolExecutor.execute("set_reminder" / "set_alarm", args) (ToolExecutor.kt:623, 715)
                ├──► PolicyEngine.evaluateWithSpeakerVerification() -> LEVEL_1_MILD -> ALLOW
                ├──► ReminderScheduler.parseTargetTime() -> Phân tích cú pháp giờ Việt Nam ("7 giờ sáng", "12 giờ đêm"...) thành targetEpochMillis
                ├──► ReminderDao.insert(ReminderEntity(title, targetEpochMillis, isAlarm)) -> Lưu vào CSDL
                ├──► ReminderScheduler.scheduleReminder() (ReminderScheduler.kt:149)
                │      ├──► Kiểm tra AlarmManager.canScheduleExactAlarms() (Nếu thiếu quyền -> Mở Cài đặt hệ thống `openExactAlarmSettings()`)
                │      └──► AlarmManager.setAlarmClock() hoặc setExactAndAllowWhileIdle() -> Đăng ký PendingIntent tới AlarmReceiver
                │
                └──► [Tới giờ hẹn] -> AlarmReceiver.onReceive(context, intent) (AlarmReceiver.kt:22)
                       ├──► ReminderDao.markCompleted(reminderId) (chạy qua CoroutineScope goAsync())
                       ├──► Tạo NotificationChannel "jarvis_reminders_channel" (Importance High, Vibrate)
                       └──► NotificationManager.notify() -> Hiển thị thông báo nhắc nhở / báo thức trên thanh trạng thái
```
- **Đánh giá**: **[HOÀN CHỈNH / KHÔNG ĐỨT]**. Luồng từ lệnh AI -> ToolExecutor -> ReminderScheduler -> AlarmManager -> AlarmReceiver -> CSDL & Thông báo. `BootReceiver` lắng nghe đăng ký lại toàn bộ lịch hẹn sau khi khởi động máy.

---

### Luồng 5: Nạp trí nhớ vào Prompt đầu phiên
```
LocalBrain.ask(input: UserInput) (LocalBrain.kt:130)
  │
  ├──► LocalBrain.getMemoryPromptBlock() (LocalBrain.kt:98)
  │      ├──► Đọc cache `cachedMemoryPromptBlock` (Nếu có -> dùng lại)
  │      ├──► Lấy 25 mục trí nhớ gần nhất từ CSDL qua `ToolExecutor.getRecentMemories(25)` -> `MemoryDao.getRecentMemories(25)`
  │      ├──► Sắp xếp ưu tiên: `importance DESC`, sau đó `updatedAt DESC`
  │      ├──► Xây dựng khối văn bản `[TRÍ NHỚ & QUY TẮC BÁM NGUỒN - GROUNDING RULES]`
  │      ├──► Duyệt từng mục memory: Định dạng dòng `- [type|conf|source|tier] key: value`
  │      ├──► Áp dụng giới hạn độ dài khối prompt trí nhớ: Nếu tổng độ dài chuỗi > 2000 ký tự -> Cắt dừng (break)
  │      └──► Thêm đuôi `[HẾT TRÍ NHỚ]` và lưu vào cache `cachedMemoryPromptBlock`
  │
  └──► Ghép System Prompt: SYSTEM_PROMPT + TimeBlock + MemoryBlock + VocabBlock -> Gửi cho Gemini API trong HTTP POST Body
```
- **Đánh giá**: **[MỘT PHẦN / CHƯA ĐỦ SPEC 4.2]**.
  - Đã có: Nạp trí nhớ tự động, xếp hạng theo `importance` + `updatedAt`, bọc nhãn nguồn `[type|conf|source|tier]`, trần ký tự (2000 ký tự ~ 500 token), quy tắc bám nguồn (grounding rules).
  - Điểm thiếu: Chưa phân tầng Lõi (`core`) thật sự lúc nạp tự động (đang dùng `getRecentMemories(25)` lấy cả core lẫn archive thay vì lọc `tier = 'core'`). Hàm `MemoryDao.getCoreMemories()` đã được viết trong DAO nhưng không được gọi! Chưa có FTS5 BM25 hay Vector RRF cho `recall`.

---

### Luồng 6: Sao lưu / Khôi phục (Backup / Restore)
```
[Màn hình SystemTab (LogPanel.kt:416, 417)]
  │
  ├──► Nút "Xuất sao lưu": HomeViewModel.onExportBackup() -> BackupEvent.RequestExport
  │      │
  │      └──► MainActivity launcher: exportBackupLauncher.launch("jarvis_backup_...jvb") -> SAF CreateDocument
  │             └──► Người dùng chọn Uri -> Mở AlertDialog nhập mật khẩu
  │                    └──► TextButton "Xuất": HomeViewModel.exportBackupToUri(uri, password)
  │                           └──► BackupManager.exportBackup(password, includeLogs) (BackupManager.kt:33)
  │                                  ├──► Đọc dữ liệu 6 bảng từ JarvisDatabase (todos, notes, memories, vocabulary, voiceProfiles, logs)
  │                                  ├──► BackupSerializer.serialize(data) -> Chuỗi JSON có cấu trúc (backupFormat: 1)
  │                                  ├──► BackupCipher.encrypt(json, password) -> Dẫn xuất khóa PBKDF2HmacSHA256, mã hóa AES-128-GCM
  │                                  └──► Ghi mảng bytes ra ContentResolver OutputStream của Uri
  │
  └──► Nút "Khôi phục": HomeViewModel.onRestoreBackup() -> BackupEvent.RequestImport
         │
         └──► MainActivity launcher: importBackupLauncher.launch() -> SAF OpenDocument
                └──► Người dùng chọn Uri -> Mở AlertDialog nhập mật khẩu
                       └──► TextButton "Khôi phục": HomeViewModel.importBackupFromUri(uri, password)
                              └──► BackupManager.importBackup(bytes, password) (BackupManager.kt:50)
                                     ├──► BackupCipher.decrypt(bytes, password) -> Giải mã AES-GCM (nếu sai mật khẩu -> BackupResult.WrongPassword)
                                     ├──► BackupSerializer.deserialize(json) -> Phân tích JSON & kiểm tra phiên bản backupFormat (nếu v > 1 -> UnsupportedVersion)
                                     ├──► Xóa dữ liệu cũ và chèn dữ liệu mới vào 6 bảng CSDL Room
                                     └──► Tải lại dữ liệu UI -> Báo số bản ghi đã khôi phục
```
- **Đánh giá**: **[HOÀN CHỈNH / KHÔNG ĐỨT]**. Luồng sao lưu/khôi phục mã hóa chuẩn bảo mật AES-GCM, mã hóa/giải mã PBKDF2, hỗ trợ 6 bảng dữ liệu CSDL.

---

### Luồng 7: Dọn đêm / Bảo trì trí nhớ (`CleanupWorker`)
```
[Khởi động ứng dụng]
  MainActivity.onCreate() -> scheduleCleanupWorker() (MainActivity.kt:137)
    │
    └──► WorkManager.enqueueUniquePeriodicWork("jarvis_cleanup", KEEP, PeriodicWorkRequest<CleanupWorker>(24, HOURS))
           │
           └──► [Định kỳ 24 giờ một lần (hoặc hệ thống trigger khi sạc)]
                  │
                  └──► CleanupWorker.doWork() (CleanupWorker.kt:18)
                         │
                         └──► ChatRepository.cleanupExpiredData() (ChatRepository.kt:265)
                                ├──► ChatDao.deleteExpiredSessions(now) -> Xóa các session hết hạn (> 30 ngày)
                                └──► ChatDao.deleteOldQuickCalls(now - 24h) -> Xóa các câu gọi nhanh > 24 giờ
```
- **Đánh giá điểm ĐỨT / THIẾU**: **[MỘT PHẦN / THIẾU LOGIC TRÍ NHỚ]**.
  - `CleanupWorker` có lịch chạy thật (WorkManager 24h periodic).
  - Tuy nhiên, `CleanupWorker` **chỉ dọn dẹp các phiên chat hết hạn và quick calls** trong `ChatDao`.
  - **[THIẾU LOGIC BẢO TRÌ TRÍ NHỚ THEO SPEC 4.2]**: Chưa có logic gộp mục trùng, hạ `importance` các mục lâu không dùng (> 90 ngày), hay xóa các mục `inferred` có `confidence < 0.3` trong `memory_items` như spec 4.2 yêu cầu!

---

## 3. Bộ não Thực sự Dùng lúc Chạy (Runtime Brain Selection)

1. **LocalBrain vs FakeBrain**:
   - `LocalBrain` là triển khai chính được sử dụng lúc ứng dụng chạy thật.
   - Trong `HomeViewModel.kt:53`, `brain` được khởi tạo:
     `brain = brainOverride ?: LocalBrain(apiKey = BuildConfig.GEMINI_API_KEY, model = BuildConfig.GEMINI_MODEL, thinkingLevel = BuildConfig.GEMINI_THINKING_LEVEL, toolExecutor = toolExecutor)`
   - Trong `JarvisViewModel.kt:76`, `brain` cũng được khởi tạo tương tự với `LocalBrain`.
   - `FakeBrain` chỉ được dùng khi truyền `brainOverride` trong Unit Tests (`LocalBrainTest.kt`, `JarvisViewModelTest.kt`) hoặc khi không có API Key.
2. **Có đường nào để `FakeBrain` chạy ngoài test không?**
   - Trong mã nguồn sản phẩm (`main`), `FakeBrain` **không được tự động fallback hay chọn lúc runtime**. Nếu không có mạng hoặc sai API Key, `LocalBrain` tự xử lý bằng cách bắt lỗi `IOException`/`HttpException` và trả về thông báo lỗi thân thiện (`BrainReply("Hiện tại kết nối tới máy chủ AI đang gián đoạn...")`), chứ không chuyển sang `FakeBrain`.
   - Vì vậy, `FakeBrain` chỉ chạy duy nhất trong các tệp kiểm thử Unit Test.

---

## 4. Hàm Mồ côi / Mã Chết (Orphan Functions & Dead Code)

| # | File:Tên | Loại | Không có tham chiếu từ đâu | Bằng chứng / Ghi chú |
|---|---|---|---|---|
| 1 | `JarvisViewModel.kt` (Toàn bộ class) | Class (ViewModel) | Không được `MainActivity` hay bất kỳ Composable/Activity nào khởi tạo hay sử dụng trong `main` | Mã chết hoàn toàn trong sản phẩm (chỉ được gọi trong test `JarvisViewModelTest.kt`) [JarvisViewModel.kt:52] |
| 2 | `JarvisViewModel.kt:toggleLiveMode` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:125] |
| 3 | `JarvisViewModel.kt:toggleGuestMode` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:149] |
| 4 | `JarvisViewModel.kt:loadVocabulary` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:153] |
| 5 | `JarvisViewModel.kt:toggleWakeWordService` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:338] |
| 6 | `JarvisViewModel.kt:setVoiceSpeedPitch` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:387] |
| 7 | `JarvisViewModel.kt:deleteOwnerSpeaker` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:398] |
| 8 | `JarvisViewModel.kt:enrollOwnerSpeaker` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:412] |
| 9 | `JarvisViewModel.kt:enrollOwnerSpeakerMultiPhrase` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:446] |
| 10 | `JarvisViewModel.kt:testTts` | Public Function | Không có UI gọi | Lớp ViewModel mất nối [JarvisViewModel.kt:479] |
| 11 | `MemoryDao.getCoreMemories()` | DAO Function | Không có gọi từ main hay test | Hàm DAO mất nối [JarvisDao.kt:64] |
| 12 | `CapabilityGapDao.clearAll()` | DAO Function | Không có gọi từ main hay test | Hàm DAO mất nối [JarvisDao.kt:91] |
| 13 | `ApprovalDao.clearAll()` | DAO Function | Không có gọi từ main hay test | Hàm DAO mất nối [JarvisDao.kt:208] |
| 14 | `SpeakerDao.getAllSpeakers()` | DAO Function | Không có gọi từ main | Hàm DAO mất nối [SpeakerDao.kt:16] |
| 15 | `SpeakerDao.deleteAllSpeakers()` | DAO Function | Không có gọi từ main hay test | Hàm DAO mất nối [SpeakerDao.kt:25] |
| 16 | `IntroRenderer.kt` | Kotlin File | Không chứa mã nguồn nào (chỉ có package rỗng) | Tệp thừa trong cây nguồn [IntroRenderer.kt:1] |
| 17 | `TwentyCommandsTest.kt.bak` | Test File | File backup trong folder test | File rác không biên dịch [app/src/test/.../TwentyCommandsTest.kt.bak] |
| 18 | `TwentyCommandsTest.kt.bak2` | Test File | File backup v2 trong folder test | File rác không biên dịch [app/src/test/.../TwentyCommandsTest.kt.bak2] |

---

## 5. Xử lý Vòng đời và Tài nguyên (Lifecycle & Resource Management)

| Tài nguyên / Engine | Nơi tạo (File:Dòng) | Nơi giải phóng (File:Dòng) | Coroutine Scope sử dụng | Đánh giá rủi ro rò rỉ (Memory Leaks) |
|---|---|---|---|---|
| `AudioRecord` (Micro) | `AudioPipeline.kt:88` | `AudioPipeline.kt:225` (`audioRecord?.release()`) | `CoroutineScope(Dispatchers.IO)` trong `AudioPipeline` | **AN TOÀN**: Khởi tạo và dừng/giải phóng đầy đủ khi service dừng hoặc hủy [AudioPipeline.kt:225] |
| `AudioEffect` (`NoiseSuppressor`, `AcousticEchoCanceler`, `AutomaticGainControl`) | `AudioPipeline.kt:189-204` | `AudioPipeline.kt:214-222` (`release()`) | `CoroutineScope(Dispatchers.IO)` | **AN TOÀN**: Tách rời và giải phóng hiệu ứng âm thanh đầy đủ [AudioPipeline.kt:214] |
| `MediaSessionCompat` (Bluetooth Headset) | `JarvisService.kt:839` | `JarvisService.kt:884` (`mediaSession?.release()`) | Service Main Looper / Callbacks | **AN TOÀN**: Giải phóng trong `JarvisService.onDestroy()` [JarvisService.kt:884] |
| `TextToSpeech` (Android TTS) | `AndroidTextToSpeech.kt:25` | `JarvisService.kt:886` (`tts?.shutdown()`) | `MainHandler` / Service Scope | **AN TOÀN**: Đã shutdown TTS engine trong Service `onDestroy()` [JarvisService.kt:886] |
| `SpeechRecognizer` (Android STT) | `AndroidSpeechToText.kt:30` | `VoiceManager.kt:151` (`stt.destroy()`) | `MainLooper` | **AN TOÀN**: Đã destroy `SpeechRecognizer` [VoiceManager.kt:151] |
| `OrtEnvironment` (ONNX Verifier & WakeWord) | `ONNXSpeakerVerifier.kt:35` / `OpenWakeWordDetector.kt:40` | `release()` trong detector/verifier | `Dispatchers.IO` | **AN TOÀN**: Đã close ONNX session và environment |
| `SilentAudioKeeper` | `JarvisService.kt:134` | `JarvisService.kt:883` (`silentKeeper?.stop()`) | Thread riêng biệt | **AN TOÀN**: Đã dừng thread phát âm im lặng [JarvisService.kt:883] |

### Đánh giá Coroutine Scope & Mẫu rò rỉ:
- **GlobalScope**: Trong toàn bộ dự án **KHÔNG CÓ** bất kỳ dòng code nào sử dụng `GlobalScope`.
- **Service Scope**: `JarvisService` sử dụng `private val scope = CoroutineScope(Dispatchers.Main + Job())` và đã gọi `scope.cancel()` đầy đủ trong `onDestroy()`.
- **ViewModel Scope**: `HomeViewModel` sử dụng `viewModelScope`, tự động hủy khi ViewModel cleared.
- **BroadcastReceiver Async**: `AlarmReceiver` và `BootReceiver` sử dụng `goAsync()` kèm `CoroutineScope(Dispatchers.IO).launch { ... try { ... } finally { pendingResult.finish() } }` giúp xử lý DB bất đồng bộ trong BroadcastReceiver an toàn, không bị ANR.
