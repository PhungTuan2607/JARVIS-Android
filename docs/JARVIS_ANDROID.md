# Dự án JARVIS: Android — Tài liệu thiết kế ứng dụng (SDD)

> **File này chỉ về app Android.** Server, model tự host, PC, nhà thông minh, kính, sandbox, tự học và 3 agent nằm ở `JARVIS_SYSTEM.md`.
> **Cấu trúc:** 6 phần theo tài liệu thiết kế chuẩn (P1 Tổng quan · P2 Chức năng · P3 UI/UX · P4 Kiến trúc & kỹ thuật · P5 Phi chức năng · P6 Kiểm thử & triển khai). Đây là dự án cá nhân một người dùng, nên các phần của mẫu chuẩn chỉ dành cho nhóm nhiều người, backend hay thương mại (DAU, retention, tài liệu API chi tiết, khả năng mở rộng theo tải) được rút gọn hoặc ghi "không áp dụng".
> **Số mục gốc của spec (`JARVIS_PROJECT.md`) giữ nguyên trong tiêu đề** (ví dụ "3.4 Xác minh giọng", "8.1 Sao lưu"), nên "(6.1)", "(4.7)", "(8.1)" trong code, prompt, checklist vẫn tìm được bằng tên mục. Nội dung đã dời vị trí; xem Bản đồ bên dưới. Số mục dạng **P1.1, P2.3...** là mục của cấu trúc SDD, khác với số mục gốc. Mục **FS-0 đến FS-6** (trong P2.3) là đặc tả chức năng theo module, thêm mới; các mục gốc 3, 4, 5, 6 vẫn là nơi chứa quy tắc chi tiết.
> Mức tin cậy: **[Chắc chắn]** có trong spec hoặc trong cây thư mục repo; **[Có khả năng cao]** suy từ tên file; **[Ước đoán]** cần mở code; **[CHƯA CÓ]** chưa có tài liệu, không tự bịa.
> Các mục đánh dấu **(BẢN NHÁP)** sẽ được xem lại sau khi build xong các giai đoạn đầu.
> **Quy tắc cho agent:** không viết code cho thứ chỉ có ở file System khi chưa tới bản đó. Khi code và tài liệu khác nhau, sửa tài liệu theo code (nếu code đúng) hoặc sửa code theo tài liệu (nếu code sai), và ghi lại lý do.

## Bản đồ mục

| Mục gốc của spec | Nằm ở |
|---|---|
| 0 Ranh giới Android ↔ System | P4.2 |
| 1 Tầm nhìn & nguyên tắc | P1.1 |
| 2.2 Giai đoạn Android, `Brain`, cấu trúc code | P4.2 |
| 3 (3.1-3.10) Voice | P2.3 |
| FS-0 đến FS-6 Đặc tả chức năng theo module (mới) | P2.3 |
| 4.1-4.4, 4.6, 4.7, 4.8 (lớp ngoài); 4.5 (bước 1) | P2.3 |
| 5 Mục 1; 5.4 nhóm 6, 8, 11, 12, 14 | P2.3 |
| 6.1, 6.6, 6.7 Quyền, hộp duyệt, cảm biến | P5.2 |
| 8 (offline, chi phí, riêng tư) | P5.2 |
| 8.1 Sao lưu; 8.3 Tầng CSDL | P4.3 |
| 8.2 Màn hình hoạt động | P3.5 |
| 9 (bảng công nghệ) | P4.1 |
| 9.2 Công cụ Gemini | P4.4 |
| 9.1 Repo tham khảo | P4.5 |
| 10.1 Định nghĩa Bản 1 | P1.3 |
| 10 (giai đoạn 0-5), 10.2, 10.3 Lộ trình | P6.2 |
| 11 Rủi ro | P5.5 |
| 12 Bộ kiểm thử | P6.1 |
| 13 Việc cần làm | P6.3 |
| Phần A cũ (hiện trạng repo, use case, màn hình, kiến trúc tầng, dữ liệu, trạng thái, nghiệm thu) | P1.5, P2.1, P2.2, P3.1, P4.2, P4.3, P5.1, P5.4, P6.3 |
| 2.1 Sơ đồ đích; 4.5 (phần lớn); 4.8 lớp trong; 5 Mục 2-3; 5.4 nhóm 1-5, 7, 9, 10, 13, 15; 5.5; 5.6; 6.2-6.5; 7; 9.3; 10 giai đoạn 6-10; mục 14 và 15 mới | File System |

**Quy ước tên:** "Executor" trong 4.7 là **cổng chạy tool trong code**, không phải model Executor (Qwen) ở file System.

## P1. Tổng quan dự án

### P1.1 Mục tiêu và bối cảnh

#### 1. Tầm nhìn & nguyên tắc thiết kế

1. **Tách "bộ não" khỏi "thiết bị".** Điện thoại, Telegram bot, kính EDITH, PC chỉ là các *client/tay chân* dùng chung một bộ noá.
2. **Quản gia, không phải người xu nịnh.** Jarvis nói thẳng khi chủ nhân sai hoặc yêu cầu nguy hiểm, nêu lý do, đưa phương án tốt hơn; sau khi đã cảnh báo mà việc nằm trong quyền chủ nhân thì thực hiện. Từ chối khi có lý do chính đáng, không từ chối bừa.
3. **Tự đề xuất, người phê duyệt.** Jarvis được học và đề xuất cải tiến, nhưng việc đổi quyền hạn/code lõi của chính nó cần người duyệt.
4. **An toàn nằm ở code, không nhờ AI "tự giác".** Quy tắc quyền hạn, xác nhận hai bước, ngắt mic là logic/phần cứng cứng.
5. **Làm nhỏ, chạy được, rồi mở rộng.** Mỗi giai đoạn phải dùng được hằng ngày.
6. **Mặc định cấm, chỉ mở thứ cần.**

### P1.2 Đối tượng người dùng

- **Người dùng chính:** chủ nhân, một người; app là trợ lý cá nhân, quyền điều khiển gắn với danh tính chủ nhân (1, 6.1) [Chắc chắn].
- **Người dùng phụ:** người khác nói trong phạm vi micro; không có quyền điều khiển, lệnh từ người lạ bị chặn hoặc hỏi lại (3.3, 3.4, 6.1) [Chắc chắn].

### P1.3 Phạm vi (MVP và ngoài phạm vi)

| Mốc | Gồm giai đoạn | Mô tả |
|---|---|---|
| **Bản 1** | 1-2 | Trợ lý cá nhân cơ bản trên Android, dùng được hằng ngày |
| **Bản 1.5** | 3-4 | Rảnh tay: lọc ồn, wake word, xác minh giọng, đổi giọng |

**Bản 1 làm gì:**
- Bấm nút để nói (chưa cần wake word), hoặc gõ chữ.
- Hỏi thời tiết; thêm/đọc việc cần làm; đặt nhắc việc/báo thức; `remember`/`recall`/`forget_memory`.
- Tính cách Jarvis (system prompt), trả lời bằng giọng nói với **một** giọng TTS.
- Trí nhớ 3 tầng cục bộ (Room + FTS4), log hành động, màn hình hoạt động tối giản, hộp duyệt tối giản (6.6), xuất/nhập JSON mã hóa (8.1), từ vựng riêng cơ bản (3.9).
- Lớp chính sách đơn giản (làm luôn / xác nhận); một người dùng duy nhất là chủ nhân.

### P1.5 Hiện trạng triển khai (Cập nhật sau Củng cố)

| Khối | File trong repo | Mục spec |
|---|---|---|
| Bộ nào | `brain/Brain.kt`, `LocalBrain.kt`, `FakeBrain.kt`, `domain/model/BrainModels.kt` | 2.2, 4.6 |
| Chính sách, tool | `policy/PolicyEngine.kt`, `tools/ToolExecutor.kt`, `data/security/SensitiveDataFilter.kt` | 4.3, 4.7, 6.1 |
| Âm thanh vào | `voice/audio/` (AudioPipeline, HighPassFilter, AudioFocusManager, SilentAudioKeeper) | 3.1, 3.2 |
| Wake word (P1.5) | `voice/wakeword/` (OpenWakeWord, Porcupine, AudioRecord, Clap, `WakeWordDetector`); `assets/oww/hey_jarvis.onnx` | 3.5, 3.8 |
| Xác minh giọng | `voice/verifier/` (ONNXSpeakerVerifier, SpeakerVerifier, MultiPhraseEnrollmentManager), `data/security/SpeakerCipher.kt` | 3.4 |
| STT | `voice/stt/` (AndroidSpeechToText, ServiceSttEngine, CustomVocabularyCorrector, SpeechToTextEngine) | 3.1, 3.9 |
| TTS | `voice/tts/` (AndroidTextToSpeech, TextToSpeechEngine, VoiceProfileManager) | 3.6 |
| Dịch vụ nền | `voice/service/` (JarvisService, BackgroundTaskQueue, JarvisState) | 3.8 |
| Nhắc nhở | `reminder/` (ReminderScheduler, AlarmReceiver, BootReceiver) | 5 Mục 1 |
| Sao lưu & Mã hóa | `data/backup/` (BackupManager, BackupCipher, BackupSerializer), `data/security/DatabasePassphraseManager.kt` (SQLCipher Keystore) | 8.1, 5.4 |
| Dữ liệu | `data/local/` (JarvisDatabase v10, SpeakersDatabase, 13 DAO, 16 entity), `app/schemas/` | 4.2, 8.3 |
| Giao diện | `presentation/HomeViewModel.kt`, `ui/home/` (JarvisHomeScreen, LogPanel + MemoryTab, Panels), `ui/components/VoiceOrb.kt` | 8.2, 4.2 |
| Kiểm thử | 21 file unit test, 3 androidTest (TwentyCommandsAndroidTest, JarvisMigrationTest, MemorySuiteAndroidTest) | 12 |

## P2. Yêu cầu chức năng

### P2.1 Use case

| ID | Use case | Bản | Module | Mục spec | Trạng thái trong cây |
|---|---|---|---|---|---|
| UC1 | Trò chuyện bằng giọng: wake word → nói → trả lời bằng giọng | 1 (bấm nút để nói); 1.5 (wake word, rảnh tay) | FS-1, FS-6.1 | 3 | Đã có (VoiceManager, ServiceSttEngine) |
| UC2 | Trò chuyện bằng chữ, xem lịch sử | 1 | FS-1 | 2.2 | `ChatMessageEntity`, `ChatRepository`, `JarvisHomeScreen` |
| UC3 | Quản lý việc cần làm và ghi chú (add/list todo, add note) | 1 | FS-2.2 | 5 Mục 1 | `TodoEntity`, `NoteEntity` |
| UC4 | Đặt nhắc, báo thức | 1 | FS-2.3 | 5 Mục 1 | `ReminderEntity`, `reminder/*` |
| UC5 | Ghi nhớ, nhắc lại, quên thông tin (`remember`/`recall`/`forget_memory`) | 1 | FS-3.1, FS-3.2, FS-3.3 | 4.2 | `MemoryEntity`, `MemoryFtsEntity` (FTS4), `MemoryEventEntity` |
| UC6 | Đăng ký giọng chủ nhân | 1.5 | 3.4 | 3.4 | `MultiPhraseEnrollmentManager`, `SpeakerEntity` |
| UC7 | Duyệt hoặc từ chối mục trong hộp duyệt | 1 | FS-4.5 | 6.6 | `ApprovalEntity`, `LogPanel.kt` |
| UC8 | Sao lưu và khôi phục JSON mã hóa (`sessions` & `messages`) | 1 | FS-3.5 | 8.1 | `data/backup/*` (backupFormat: 3) |
| UC9 | Mã hóa CSDL SQLite bằng SQLCipher | 1 | FS-5.4 | 4.2 | `DatabasePassphraseManager.kt` |
| UC10 | Lệnh dừng khẩn cấp "dừng lại" chấp nhận từ bất kỳ ai | 1 | FS-4.4 | 6.1 | `JarvisService.kt`, `HomeViewModel.kt` |

### P3.1 Giao diện người dùng

- **Màn hình chính (`JarvisHomeScreen.kt`)**: Tích hợp các Panel điều khiển (`WakePanel`, `VoicePanel`, `NewChatPanel`, `KeyboardPanel`, `LogPanel`).
- **Tab Quản lý Trí nhớ (`MemoryTab` trong `LogPanel.kt`)**: Cho phép xem, sửa, xóa, lọc theo loại/nguồn/độ tin cậy và xem riêng mục `inferred`. Mọi thao tác sửa/xóa đi qua cổng ghi chung `memory_events`.

### P4.8 Model Gemini & Ngày Ngừng Hỗ Trợ

- **Model chính lúc chạy**: `gemini-3.5-flash-lite` (khai báo `BuildConfig.GEMINI_MODEL`).
- **Model dự phòng khi bị lỗi rate limit 429**: `gemini-3.1-flash-lite` (khai báo `BuildConfig.GEMINI_FALLBACK_MODEL`).
  - *Ghi chú bổ sung*: Ngày ngừng hỗ trợ sớm nhất của `gemini-3.1-flash-lite` theo công bố từ Google là **07/05/2027**.
- **Chế độ Live Mode (Bản 2)**: Sử dụng `gemini-2.0-flash-exp` / `gemini-3.8-live`, hiện đã ẩn công tắc trên UI qua cờ `BuildConfig.ENABLE_LIVE_MODE = false`.

### P5.4 Cấu trúc CSDL Trí nhớ Thực tế

```
memories(key TEXT PRIMARY KEY, value TEXT,
         type TEXT,               -- fact | preference | rule | convention
         confidence REAL,         -- 0..1
         source TEXT,             -- user_stated | user_confirmed | inferred | tool_result
         tier TEXT,               -- core | archive
         importance REAL,         -- 0..1
         supersededBy TEXT,       -- Con trỏ tới khóa trí nhớ mới hơn nếu đã thay thế
         updatedAt INTEGER)       -- Thời điểm cập nhật cuối cùng (Epoch ms)
memories_fts(key TEXT, value TEXT, tokenize=unicode61) -- Bảng ảo FTS4 tìm kiếm BM25
memory_events(id INTEGER PRIMARY KEY AUTOINCREMENT, memoryKey TEXT, action TEXT, reason TEXT, timestamp INTEGER) -- Nhật ký thay đổi
```
