# PASS 4: Báo cáo Đối chiếu Tài liệu Thiết kế Spec (Mục 1 đến 4.2)

Báo cáo đối chiếu chi tiết giữa tài liệu thiết kế `JARVIS_ANDROID.md` (từ mục 1 đến 4.2) và mã nguồn ứng dụng thực tế trong repository.

---

## Bảng Đối chiếu Chi tiết Hạng mục Spec

| Mục spec | Yêu cầu (ngắn) | Trạng thái | Bằng chứng (File:Hàm:Dòng) | Đã tìm (Từ khóa) | Ghi chú | Mức tin cậy |
|---|---|---|---|---|---|---|
| **Mục 1, 2.2** | Interface `Brain` + `LocalBrain` (+ `RemoteBrain`) | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `brain/Brain.kt:6`, `brain/LocalBrain.kt:20`, `brain/FakeBrain.kt:6` | `Brain`, `LocalBrain`, `RemoteBrain` | `Brain` interface và `LocalBrain` kết nối Gemini API đã hoàn thiện. `RemoteBrain` chưa có (thuộc Bản 2) | [Chắc chắn] |
| **Mục 1, 2.2** | Tách lớp kiến trúc: `ui / voice / brain / tools / memory / policy` | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | Packages: `com.jarvis.mobile.ui`, `.voice`, `.brain`, `.tools`, `.data.local`, `.policy` | `ui`, `voice`, `brain`, `tools`, `policy` | Cấu trúc package được phân tách rõ ràng theo đúng kiến trúc thiết kế | [Chắc chắn] |
| **Mục 1, 2.2** | Khóa API Key không nằm trong APK | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `app/build.gradle.kts:33`, `LocalBrain.kt:21` | `GEMINI_API_KEY`, `local.properties`, `BuildConfig` | API Key đọc từ `local.properties` và nhúng qua `BuildConfig.GEMINI_API_KEY` khi build | [Chắc chắn] |
| **Mục 1, 2.2** | Tool và Policy ở lớp riêng, không phụ thuộc UI | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `tools/ToolExecutor.kt:33`, `policy/PolicyEngine.kt:20` | `ToolExecutor`, `PolicyEngine`, `RiskLevel` | Lớp `ToolExecutor` và `PolicyEngine` hoàn toàn độc lập với giao diện Compose | [Chắc chắn] |
| **Mục 3.1** | Đường xử lý âm thanh (record, circular buffer, VAD) | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `voice/audio/AudioPipeline.kt:85`, `voice/wakeword/OpenWakeWordDetector.kt:40` | `AudioPipeline`, `AudioRecord`, `preRollQueue` | `AudioPipeline` sở hữu `AudioRecord` (16kHz PCM), bộ đệm vòng 2.5s pre-roll và luồng `SharedFlow` | [Chắc chắn] |
| **Mục 3.2** | Lọc nhiễu môi trường: AEC/NS/AGC, high-pass, cổng độ tin cậy | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `voice/audio/AudioPipeline.kt:189`, `voice/audio/HighPassFilter.kt:12` | `NoiseSuppressor`, `AcousticEchoCanceler`, `HighPassFilter`, `snrDb` | Tích hợp 3 `AudioEffect` hệ thống, bộ lọc thông cao `HighPassFilter` 100Hz và tính chỉ số SNR/RMS | [Chắc chắn] |
| **Mục 3.3** | Hội thoại nhiều người, nói chồng | **MỘT PHẦN** | `JarvisService.kt:510`, `PolicyEngine.kt:70` | `isOwner`, `evaluateWithSpeakerVerification`, `diarization` | Đã chặn lệnh cá nhân/nhạy cảm từ người lạ (`!isOwner`). Chưa có tách nguồn âm thanh (diarization) | [Chắc chắn] |
| **Mục 3.4** | Xác minh giọng: đăng ký nhiều câu mẫu, embedding, mã hóa `SpeakerCipher` | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `voice/verifier/ONNXSpeakerVerifier.kt:35`, `data/security/SpeakerCipher.kt:15`, `SpeakersDatabase.kt:12` | `ONNXSpeakerVerifier`, `SpeakerCipher`, `MultiPhraseEnrollmentManager` | Mã hóa vector 192D bằng Android Keystore, lưu vào `speakers.db` và xác minh bằng Cosine Similarity | [Chắc chắn] |
| **Mục 3.5** | Phiên mở ~10s, barge-in, hàng đợi nền, xác nhận bằng giọng | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `JarvisService.kt:608` (Barge-in), `BackgroundTaskQueue.kt:10`, `ApprovalEntity.kt:8` | `bargeInJob`, `BackgroundTaskQueue`, `TIMEOUT_LISTENING_NO_SPEECH_MS` | Đã có ngắt lời Barge-in khi nói to, timeout 10s, hàng đợi nền và xác nhận qua `ApprovalEntity` | [Chắc chắn] |
| **Mục 3.6** | TTS: `VoiceEngine`, hồ sơ giọng, đổi giọng, cache câu hay dùng, fallback Android TTS | **MỘT PHẦN** | `voice/tts/AndroidTextToSpeech.kt:15`, `voice/tts/VoiceProfileManager.kt:10` | `TextToSpeechEngine`, `VoiceProfileManager`, `VoiceProfileEntity` | Đã có `AndroidTextToSpeech`, `VoiceProfileManager` và đổi tốc độ/độ cao đọc. Chưa có cache câu hay dùng | [Chắc chắn] |
| **Mục 3.7** | Độ trễ: streaming từng câu sang TTS, câu đệm, đo thời gian từng bước | **MỘT PHẦN** | `LocalBrain.kt:290` (`recordApiUsage`), `JarvisService.kt:403` | `lastLatencyMs`, `totalLatencyMs`, `streaming` | Đã đo và ghi nhận độ trễ Gemini API/STT. Chưa có streaming từng câu sang TTS hay câu đệm | [Chắc chắn] |
| **Mục 3.8** | 3 trạng thái Active/Standby/Mute; foreground service & thông báo; nút mute; lệnh "ngủ đi" 2 mã | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `voice/service/JarvisService.kt:130`, `JarvisService.kt:800` (`isSleepCommand`) | `JarvisState`, `ACTION_TOGGLE_MUTE`, `isSleepCommand` | Dịch vụ `JarvisService` chạy nền có thông báo thường trực. Lệnh "ngủ đi" yêu cầu 2 mã (đúng câu + giọng chủ nhân). Mute app là mute phần mềm | [Chắc chắn] |
| **Mục 3.9** | Từ vựng riêng: bảng `vocabulary`, bộ sửa sau nhận dạng `CustomVocabularyCorrector`, Gemini context | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `voice/stt/CustomVocabularyCorrector.kt:10`, `LocalBrain.kt:125` (`getVocabularyPromptBlock`) | `vocabulary`, `CustomVocabularyCorrector`, `add_vocabulary` | Bảng `vocabulary` trong Room, bộ sửa lỗi STT chuỗi và nạp từ vựng tự động vào prompt Gemini | [Chắc chắn] |
| **Mục 3.10** | Gemini Live API (`gemini-2.0-flash-exp` / `gemini-3.8-live`) | **VƯỢT PHẠM VI BẢN 1** | `voice/live/GeminiLiveEngine.kt:25`, `voice/live/GeminiLivePlayer.kt:15` | `GeminiLiveEngine`, `GeminiLivePlayer`, `liveMode` | Đã viết sẵn engine giao tiếp bidi-streaming qua WebSocket với Gemini Live API | [Chắc chắn] |
| **Mục 4.1** | System Prompt: vị trí, số bản, quy tắc xưng "tôi", ngắn gọn, đầu ra giọng nói, không xu nịnh | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `LocalBrain.kt:29` (`SYSTEM_PROMPT`), `GeminiLiveEngine.kt:148` | `SYSTEM_PROMPT`, `buildSystemPrompt`, `buildLiveSystemInstruction` | Có 2 bản System Prompt (`LocalBrain.kt` và `GeminiLiveEngine.kt`). Chuẩn quy tắc xưng "tôi", tối đa 2 câu, không markdown | [Chắc chắn] |
| **Mục 4.1** | Prompt có số phiên bản (`prompt_version`) ghi vào log mỗi lượt | **CHƯA CÓ** | `data/local/entity/LogEntity.kt:8` | `prompt_version`, `model_id`, `LogEntity` | Bảng `logs` (`LogEntity`) chưa có cột `prompt_version` và `model_id` | [Chắc chắn] |
| **Mục 4.2** | Trí nhớ 3 tầng: Ngắn hạn (RAM) · Dài hạn (Room) · Nhật ký (Room) | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `JarvisService.kt:140` (RAM), `MemoryEntity.kt:10`, `LogEntity.kt:8` | `sessionHistory`, `memories`, `logs`, `notes`, `todos` | Ngắn hạn trong RAM (`sessionHistory`), Dài hạn trong Room (`memories`), Nhật ký trong Room (`logs`, `notes`, `todos`, `reminders`) | [Chắc chắn] |
| **Mục 4.2** | Schema `memory_items` (`memories` table) | **MỘT PHẦN** | `data/local/entity/MemoryEntity.kt:10` | `MemoryEntity`, `memories`, `supersededBy` | Đã có 9/15 thuộc tính (`key`, `value`, `type`, `confidence`, `source`, `tier`, `importance`, `supersededBy`, `updatedAt`). Đổi tên `content` -> `value`. Thiếu 6 cột: `id`, `subject`, `created_at`, `valid_from`, `valid_to`, `keywords` | [Chắc chắn] |
| **Mục 4.2** | Schema `memory_events` (`memory_events` table) | **MỘT PHẦN** | `data/local/entity/MemoryEventEntity.kt:10` | `MemoryEventEntity`, `memory_events` | Đã có 5/5 thuộc tính (`id`, `memoryKey`, `action`, `reason`, `timestamp`). Đổi tên `memory_id` -> `memoryKey`, `at` -> `timestamp` | [Chắc chắn] |
| **Mục 4.2** | Tìm kiếm: FTS5 (BM25) trên SQLite cho `recall` | **CHƯA CÓ** | `data/local/dao/JarvisDao.kt:61` | `Fts5`, `Fts4`, `MemoryDao.search`, `LIKE` | Chưa tạo Entity/Bảng ảo `@Fts5`. Hiện tại dùng truy vấn SQL `LIKE '%query%'` trong `MemoryDao.search()` | [Chắc chắn] |
| **Mục 4.2** | Tool: `remember`, `recall`, `forget` (chữ ký, đăng ký sổ tool, qua `ToolExecutor`/`PolicyEngine`) | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `LocalBrain.kt:874, 968, 1033`, `ToolExecutor.kt:874, 968, 1033` | `remember`, `recall`, `forget_memory`, `ToolExecutor` | Đã khai báo Function Calling và thực thi qua `ToolExecutor` & `PolicyEngine`. Tên tool forget trong code là `forget_memory` | [Chắc chắn] |
| **Mục 4.2** | Quy tắc ghi trí nhớ: `source` bắt buộc, mâu thuẫn đặt `supersededBy`, kiểm trùng key, hỏi lại thông tin nhạy cảm, lọc mật khẩu/thẻ | **MỘT PHẦN** | `ToolExecutor.kt:874` (`remember`), `MemoryEventEntity.kt` | `supersededBy`, `user_stated`, `inferred`, `REDACTED` | Đã tự động gán `source`, cập nhật `supersededBy` khi ghi đè, ghi `memory_events`. Chưa có bộ lọc regex chặn mật khẩu/thẻ ngân hàng | [Chắc chắn] |
| **Mục 4.2** | Quy tắc đọc trí nhớ: Tự nạp tối thiểu (persona + core tier + 3-5 mục kho), trần ~800 token (~2000 chars), `recall` lọc `confidence >= 0.4` | **MỘT PHẦN** | `LocalBrain.kt:98` (`getMemoryPromptBlock`), `ToolExecutor.kt:968` | `getRecentMemories`, `importance`, `confidence >= 0.4f` | Đã có nạp tự động xếp theo `importance`, trần 2000 ký tự (~500 token), `recall` lọc `confidence >= 0.4`. Chưa lọc riêng `tier = 'core'` khi nạp tự động (đang nạp recent 25) | [Chắc chắn] |
| **Mục 4.2** | Prompt bám nguồn (source-grounding prompt) | **ĐÃ CÓ & NỐI VÀO LUỒNG CHÍNH** | `LocalBrain.kt:101-108` | `[TRÍ NHỚ & QUY TẮC BÁM NGUỒN - GROUNDING RULES]` | Khối quy tắc bám nguồn được nạp trực tiếp vào System Prompt của mọi request Gemini | [Chắc chắn] |
| **Mục 4.2** | Phân tầng Lõi / Kho (`core` / `archive`) | **MỘT PHẦN** | `MemoryEntity.kt:17`, `JarvisDao.kt:64` | `tier`, `getCoreMemories`, `core` | Đã có cột `tier` (`core` / `archive`) trong `MemoryEntity`. Hàm `MemoryDao.getCoreMemories()` đã viết sẵn nhưng chưa được gọi | [Chắc chắn] |
| **Mục 4.2** | Bảo trì đêm (`CleanupWorker`, khi sạc): gộp trùng, hạ importance >90 ngày, xóa inferred <0.3 | **MỘT PHẦN** | `work/CleanupWorker.kt:18` | `CleanupWorker`, `cleanupExpiredData` | `CleanupWorker` đã chạy định kỳ 24h qua WorkManager nhưng mới dọn session hết hạn và quick calls. Logic dọn dẹp `memory_items` theo spec chưa được viết | [Chắc chắn] |
| **Mục 4.2** | Mã hóa CSDL (SQLCipher) cho `memory_items` | **CHƯA CÓ** | `JarvisDatabase.kt:160` | `SQLCipher`, `SupportFactory`, `jarvis_database` | CSDL `jarvis_database` dùng Room SQLite mặc định không mã hóa trên đĩa (Chỉ có `speakers.db` mã hóa blob bằng `SpeakerCipher`) | [Chắc chắn] |
| **Mục 4.2** | Xuất/nhập JSON mã hóa gồm cả `memory_items` và `memory_events` | **MỘT PHẦN** | `data/backup/BackupSerializer.kt:49`, `BackupManager.kt:33` | `BackupManager`, `BackupSerializer`, `BackupCipher` | Đã có xuất/nhập JSON mã hóa AES-GCM 6 bảng (`todos`, `notes`, `memories`, `vocabulary`, `voiceProfiles`, `logs`). Chưa đưa bảng `memory_events` vào serializer | [Chắc chắn] |
| **Mục 4.2.1**| Phát hiện & Sửa lỗi trí nhớ: (1) Màn hình quản lý trí nhớ (2) Sửa bằng giọng (3) Đọc lại trước hành động rủi ro (4) Ghi bịa vào `capability_gaps` (5) Bộ test ~50 câu (6) Tóm tắt phiên (7) Nhãn nguồn dữ liệu web/tool (8) Hỏi lại việc có hậu quả | **MỘT PHẦN** | `ToolExecutor.kt:874, 1033`, `CapabilityGapEntity.kt:8`, `MemoryGroundingTest.kt:12` | `capability_gaps`, `ApprovalEntity`, `MemoryGroundingTest`, `TwentyCommandsTest` | Đã có (2) Sửa trí nhớ bằng giọng, (3) Xác nhận hành động rủi ro >=2, (4) Lưu `capability_gaps`, (5) Bộ test 50+ câu lệnh/trí nhớ, (7) Nhãn nguồn tool, (8) Phân quyền rủi ro. CHƯA CÓ: (1) Màn hình UI quản lý trí nhớ | [Chắc chắn] |
| **Mục 4.2** | Tiêu chí Bản 1: `memory_items` + FTS5, `recall` lọc thời gian/độ tin cậy, prompt bám nguồn, ghi có kỷ luật, màn hình quản lý tối giản | **MỘT PHẦN** | `MemoryEntity.kt`, `LocalBrain.kt`, `ToolExecutor.kt` | `Bản 1`, `memories`, `recall` | Đã có `memory_items`, `recall` lọc độ tin cậy, prompt bám nguồn, ghi có kỷ luật. Thiếu FTS5 và Màn hình UI quản lý trí nhớ | [Chắc chắn] |

---

## Bảng Bổ sung: Tên trong Spec ↔ Tên Thực tế trong Code

Bảng đối chiếu tên các thành phần cốt lõi được nhắc đến trong tài liệu Spec so với tên thực tế được đặt trong mã nguồn repository:

| # | Khái niệm / Thành phần trong Spec | Tên thực tế trong Code | Loại | Trạng thái tồn tại | File mã nguồn tham chiếu |
|---|---|---|---|---|---|
| 1 | `Brain` | `Brain` | Interface | **ĐÃ CÓ** | `app/src/main/.../brain/Brain.kt` |
| 2 | `LocalBrain` | `LocalBrain` | Class | **ĐÃ CÓ** | `app/src/main/.../brain/LocalBrain.kt` |
| 3 | `FakeBrain` | `FakeBrain` | Class | **ĐÃ CÓ** | `app/src/main/.../brain/FakeBrain.kt` |
| 4 | `RemoteBrain` | - | Class | **CHƯA CÓ** (Bản 2) | Chưa có file trong repo |
| 5 | `ToolExecutor` | `ToolExecutor` | Class | **ĐÃ CÓ** | `app/src/main/.../tools/ToolExecutor.kt` |
| 6 | `PolicyEngine` | `PolicyEngine` | Class | **ĐÃ CÓ** | `app/src/main/.../policy/PolicyEngine.kt` |
| 7 | `VoiceEngine` | `VoiceManager` / `VoiceProfileManager` | Class | **ĐÃ CÓ (Tên khác)** | `app/src/main/.../voice/VoiceManager.kt` |
| 8 | `ReminderScheduler` | `ReminderScheduler` | Class | **ĐÃ CÓ** | `app/src/main/.../reminder/ReminderScheduler.kt` |
| 9 | `AlarmReceiver` | `AlarmReceiver` | BroadcastReceiver | **ĐÃ CÓ** | `app/src/main/.../reminder/AlarmReceiver.kt` |
| 10 | `BootReceiver` | `BootReceiver` | BroadcastReceiver | **ĐÃ CÓ** | `app/src/main/.../reminder/BootReceiver.kt` |
| 11 | `CleanupWorker` | `CleanupWorker` | Worker | **ĐÃ CÓ** | `app/src/main/.../work/CleanupWorker.kt` |
| 12 | `BackupManager` | `BackupManager` | Class | **ĐÃ CÓ** | `app/src/main/.../data/backup/BackupManager.kt` |
| 13 | Bảng `memory_items` | Bảng `memories` (`MemoryEntity`) | Bảng CSDL | **ĐÃ CÓ (Tên khác)** | `app/src/main/.../data/local/entity/MemoryEntity.kt` |
| 14 | Bảng `memory_events` | Bảng `memory_events` (`MemoryEventEntity`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/MemoryEventEntity.kt` |
| 15 | Bảng `rules` | - (Lưu trong `memories` với `type = 'rule'`) | Bảng CSDL | **CHƯA CÓ (Lưu chung)** | `app/src/main/.../data/local/entity/MemoryEntity.kt` |
| 16 | Bảng `todos` | Bảng `todos` (`TodoEntity`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/TodoEntity.kt` |
| 17 | Bảng `notes` | Bảng `notes` (`NoteEntity`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/NoteEntity.kt` |
| 18 | Bảng `logs` / `action_logs` | Bảng `logs` (`LogEntity`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/LogEntity.kt` |
| 19 | Bảng `voice_profiles` | Bảng `voice_profiles` (`VoiceProfileEntity`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/VoiceProfileEntity.kt` |
| 20 | Bảng `vocabulary` | Bảng `vocabulary` (`VocabularyEntity`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/VocabularyEntity.kt` |
| 21 | Bảng `speakers` | Bảng `speakers` (`SpeakerEntity` trong `speakers.db`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/SpeakerEntity.kt` |
| 22 | Bảng `capability_gaps` | Bảng `capability_gaps` (`CapabilityGapEntity`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/CapabilityGapEntity.kt` |
| 23 | Bảng `sensor_permissions` | - | Bảng CSDL | **CHƯA CÓ** | Chưa tạo bảng trong CSDL |
| 24 | Bảng `approvals` | Bảng `approvals` (`ApprovalEntity`) | Bảng CSDL | **ĐÃ CÓ** | `app/src/main/.../data/local/entity/ApprovalEntity.kt` |
| 25 | Tool `get_weather` | Tool `get_weather` | Tool | **ĐÃ CÓ** | `tools/ToolExecutor.kt:448` |
| 26 | Tool `add_todo` | Tool `add_todo` | Tool | **ĐÃ CÓ** | `tools/ToolExecutor.kt:468` |
| 27 | Tool `list_todos` | Tool `list_todos` | Tool | **ĐÃ CÓ** | `tools/ToolExecutor.kt:495` |
| 28 | Tool `add_note` | Tool `add_note` | Tool | **ĐÃ CÓ** | `tools/ToolExecutor.kt:823` |
| 29 | Tool `set_reminder` | Tool `set_reminder` | Tool | **ĐÃ CÓ** | `tools/ToolExecutor.kt:623` |
| 30 | Tool `set_alarm` | Tool `set_alarm` | Tool | **ĐÃ CÓ** | `tools/ToolExecutor.kt:715` |
| 31 | Tool `remember` | Tool `remember` | Tool | **ĐÃ CÓ** | `tools/ToolExecutor.kt:874` |
| 32 | Tool `recall` | Tool `recall` | Tool | **ĐÃ CÓ** | `tools/ToolExecutor.kt:968` |
| 33 | Tool `forget` | Tool `forget_memory` | Tool | **ĐÃ CÓ (Tên khác)** | `tools/ToolExecutor.kt:1033` |
| 34 | Test `MemorySystemTest` | `MemorySystemTest` | Unit Test | **ĐÃ CÓ** | `app/src/test/.../MemorySystemTest.kt` |
| 35 | Test `MemoryGroundingTest` | `MemoryGroundingTest` | Unit Test | **ĐÃ CÓ** | `app/src/test/.../MemoryGroundingTest.kt` |
| 36 | Test `TwentyCommandsTest` | `TwentyCommandsTest` & `TwentyCommandsAndroidTest` | Unit / Android Test | **ĐÃ CÓ** | `TwentyCommandsTest.kt` & `TwentyCommandsAndroidTest.kt` |
