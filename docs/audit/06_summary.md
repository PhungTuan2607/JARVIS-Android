# PASS 6: Báo cáo Tổng hợp Kiểm toán Mã nguồn JARVIS Android

Báo cáo tổng hợp toàn bộ kết quả kiểm toán từ PASS 1 đến PASS 5 đối chiếu ứng dụng JARVIS Android với tài liệu thiết kế `JARVIS_ANDROID.md` (từ mục 1 đến 4.2).

---

## A. Tổng quan Số liệu Kiểm toán

| Chỉ số | Số lượng | Ghi chú |
|---|---|---|
| **Tổng số file mã nguồn Kotlin (`.kt`)** | **107** | 84 trong `app/src/main`, 21 trong `app/src/test` (gồm 2 file .bak), 2 trong `app/src/androidTest` |
| **Activity / Service / Receiver / Worker** | **6** | 1 Activity (`MainActivity`), 1 Service (`JarvisService`), 3 Receivers (`AlarmReceiver`, `BootReceiver`, `MediaButtonReceiver`), 1 Worker (`CleanupWorker`) |
| **Màn hình UI Composable cấp cao** | **1** | `JarvisHomeScreen.kt` (Tích hợp 5 panels: `WakePanel`, `VoicePanel`, `NewChatPanel`, `KeyboardPanel`, `LogPanel`) |
| **Bảng CSDL Entity (`@Entity`)** | **15** | 14 bảng trong `JarvisDatabase`, 1 bảng trong `SpeakersDatabase` |
| **DAO (`@Dao`)** | **13** | 11 DAO trong `JarvisDao.kt`, 1 DAO trong `ChatDao.kt`, 1 DAO trong `SpeakerDao.kt` |
| **Hàm DAO không có nơi gọi (Uncalled)** | **5** | `MemoryDao.getCoreMemories`, `CapabilityGapDao.clearAll`, `ApprovalDao.clearAll`, `SpeakerDao.getAllSpeakers`, `SpeakerDao.deleteAllSpeakers` |
| **Tổng số phần tử tương tác UI** | **47** | 25 WIRED, 1 PARTIAL, 0 DUMMY, 21 STATE-ONLY |
| **Số tệp kiểm thử (Test files)** | **23** | 19 unit test Kotlin, 2 backup test (.bak), 2 instrumented test |
| **Tổng số hàm test (`@Test`)** | **61** | 59 unit test functions, 2 instrumented test functions. 0 test bị `@Ignore` |

---

## B. Danh mục ĐÃ CÓ và ĐÃ NỐI VÀO LUỒNG CHÍNH

1. **Kiến trúc & Nguyên tắc cốt lõi (Mục 1, 2.2)**:
   - Interface `Brain` và lớp triển khai `LocalBrain` kết nối Gemini API (REST/OkHttp).
   - Tách lớp kiến trúc rõ ràng: `ui / voice / brain / tools / data.local (memory) / policy`.
   - API Key đọc từ `local.properties` qua `BuildConfig.GEMINI_API_KEY`, không nhúng trong APK.
   - `ToolExecutor` và `PolicyEngine` nằm ở package riêng, hoàn toàn độc lập với UI.
2. **Đường xử lý Âm thanh & Giọng nói (Mục 3)**:
   - `AudioPipeline` quản lý `AudioRecord` (16kHz PCM), bộ đệm vòng 2.5s pre-roll, luồng `SharedFlow`.
   - Lọc nhiễu với 3 `AudioEffect` (`NoiseSuppressor`, `AcousticEchoCanceler`, `AutomaticGainControl`), `HighPassFilter` 100Hz và đo SNR/RMS.
   - Bắt từ kích hoạt "Hey Jarvis" qua openWakeWord ONNX (`hey_jarvis.onnx`), vỗ tay 2 lần (`ClapDetector`).
   - Xác minh giọng nói chủ nhân qua `ONNXSpeakerVerifier` (vector 192D, Cosine Similarity) và mã hóa Keystore `SpeakerCipher` cho `speakers.db`.
   - Trạng thái chạy nền với `JarvisService` (Foreground Service type `microphone`), lệnh ngủ đi 2 mã xác thực (`isSleepCommand` + speaker verification).
   - Sửa lỗi nhận dạng STT bằng từ vựng riêng `vocabulary` (`CustomVocabularyCorrector`).
3. **Công cụ Trợ lý Cá nhân (Mục 5 Mục 1)**:
   - Đã cài đặt 18+ tools trong `ToolExecutor`: xem giờ/ngày, địa điểm/thời tiết (`Open-Meteo`), CRUD việc cần làm (`todos`), ghi chú (`notes`), đặt nhắc việc/báo thức (`AlarmManager`), thêm/xem từ vựng riêng, xem pin, bật đèn pin, xem cấu hình thiết bị.
4. **Hệ thống Trí nhớ 3 Tầng (Mục 4.2)**:
   - Tầng Ngắn hạn trong RAM (`sessionHistory`), Dài hạn trong Room (`memories`), Nhật ký trong Room (`logs`, `notes`, `todos`, `reminders`, `memory_events`).
   - Tự động nạp trí nhớ vào System Prompt có bọc nhãn nguồn `[type|conf|source|tier]`, có trần độ dài (~500 token) và quy tắc bám nguồn (`[GROUNDING RULES]`).
   - Các tool `remember`, `recall`, `forget_memory` được đăng ký và thực thi qua `ToolExecutor`.
5. **An toàn & Phân quyền (Mục 6.1, 6.6)**:
   - `PolicyEngine` đánh giá rủi ro Level 0-4 và phân quyền theo xác minh người nói (Owner vs Guest).
   - Thao tác nhạy cảm tạo `ApprovalEntity` chờ duyệt trong CSDL. Nút "DỪNG KHẨN CẤP" dừng ngay lập tức mọi tác vụ.
6. **Sao lưu & Khôi phục (Mục 8.1)**:
   - `BackupManager` sao lưu/khôi phục CSDL ra tệp JSON mã hóa AES-GCM (khóa PBKDF2) qua SAF Document Launchers.

---

## C. Danh mục CÓ FILE NHƯNG CHƯA NỐI (Mất nối / Bị ngắt luồng)

1. **Class `JarvisViewModel.kt` (565 dòng)**:
   - Chứa 9+ hàm công khai (`toggleLiveMode`, `toggleGuestMode`, `loadVocabulary`, `toggleWakeWordService`, `setVoiceSpeedPitch`, `deleteOwnerSpeaker`, `enrollOwnerSpeaker`...) hoàn toàn không được `MainActivity` hay bất kỳ UI Composable nào trong sản phẩm sử dụng.
2. **Engine `voice/stt/OfflineSttEngine.kt` (110 dòng)**:
   - Được `JarvisService.kt:149` khởi tạo cho luồng STT rảnh tay nền, nhưng `OfflineSttEngine.kt` là khung giả lập chưa có thư viện STT offline thật (như Vosk/Whisper). Dẫn đến sau wake word, luồng STT chạy nền luôn trả về văn bản rỗng và báo lỗi "Tôi không nghe rõ câu lệnh".
3. **Engine `voice/live/GeminiLiveEngine.kt` (287 dòng) & `GeminiLivePlayer.kt` (91 dòng)**:
   - Đã viết sẵn engine giao tiếp bidi-streaming qua WebSocket với Gemini Live API (`gemini-2.0-flash-exp`/`gemini-3.8-live`), nhưng tính năng này thuộc mốc phát hành sau (vượt phạm vi Bản 1).
4. **Class `voice/verifier/MultiPhraseEnrollmentManager.kt` (75 dòng)**:
   - Chứa logic tính vector embedding trung bình từ nhiều câu thu âm mẫu, nhưng nút "Đăng ký mẫu giọng mới" (`Panels.kt:178`) chỉ trả về chuỗi thông báo tĩnh chưa kích hoạt luồng này.
5. **Hàm DAO `MemoryDao.getCoreMemories()` (`JarvisDao.kt:64`)**:
   - Viết sẵn hàm lấy danh sách trí nhớ tầng lõi (`tier = 'core'`) nhưng `LocalBrain.kt` chưa gọi (đang gọi `getRecentMemories(25)`).

---

## D. Danh mục CHƯA CÓ (Spec yêu cầu nhưng không tìm thấy)

### D.1 Màn hình Giao diện (UI Screens)
1. **Màn hình Quản lý Trí nhớ** (Spec 4.2 & 4.2.1): Màn hình xem, sửa, xóa các mục `memories`, lọc theo loại/nguồn/độ tin cậy và xem các mục `inferred` để duyệt.
2. **Màn hình Cài đặt Quyền và Cảm biến** (Spec 6.7 & 5.8): Màn hình quản lý bảng `sensor_permissions` và công tắc một chạm "tắt tất cả cảm biến".
3. **Màn hình Hộp duyệt riêng (Approval Inbox)** (Spec 6.6): Màn hình/Hộp thư riêng biệt cho danh sách `approvals`.

### D.2 Bảng & Cột CSDL
1. Bảng `sensor_permissions` (Spec 6.7).
2. Bảng `rules` riêng (Spec 4.2 - hiện lưu chung trong `memories` với `type = 'rule'`).
3. Bảng ảo FTS5 (`@Fts5`) cho truy vấn `recall` bằng BM25 (Spec 4.2 - hiện dùng SQL `LIKE`).
4. Các cột còn thiếu trong `MemoryEntity`: `id` (Long), `subject`, `created_at`, `valid_from`, `valid_to`, `keywords`, `last_accessed`, `access_count`.
5. Các cột còn thiếu trong `LogEntity`: `prompt_version`, `model_id`.

### D.3 Hàm / Tool / Logic
1. Bộ lọc regex chặn mật khẩu, API key, số thẻ ngân hàng trong tool `remember` (Spec 4.2 & 6.1).
2. Mã hóa file CSDL `jarvis_database` bằng SQLCipher trên đĩa (Spec 4.2 & 5.4).
3. Logic bảo trì trí nhớ trong `CleanupWorker` (gộp trùng, hạ importance >90 ngày, xóa inferred <0.3).
4. Đưa bảng `memory_events` vào tệp sao lưu `BackupSerializer.kt` (Spec 8.1).
5. Nút Mute phần mềm / Mute cứng riêng biệt trên Top Bar UI chính (Spec 3.8).
6. Streaming từng câu sang TTS và câu đệm khi tool chạy lâu (Spec 3.7).

---

## E. Nút và Handler

- **Thống kê**: Tổng số 47 phần tử tương tác UI (25 **WIRED**, 1 **PARTIAL**, 0 **DUMMY**, 21 **STATE-ONLY**, 14 **ORPHAN**).
- **Chi tiết**: Xem báo cáo chi tiết từng phần tử tương tác tại [`docs/audit/02_ui_buttons.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/02_ui_buttons.md).
- **Điểm PARTIAL duy nhất**: Nút "Đăng ký mẫu giọng mới" (`Panels.kt:178`) trả về thông báo tĩnh chưa có luồng thu âm thật.

---

## F. Trùng lặp và Chồng chéo Kiến trúc

- **Chi tiết**: Xem báo cáo chi tiết tại [`docs/audit/05_duplicates_errors.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/05_duplicates_errors.md).
- **Tóm tắt**:
  1. Tồn tại 2 interface STT song song (`SpeechToTextEngine` và `SttEngine`).
  2. Tồn tại 3 định nghĩa trạng thái phiên song song (`AssistantState`, `JarvisState`, `VoiceStatus`).
  3. Tồn tại 2 ViewModel song song (`HomeViewModel` dùng thật và `JarvisViewModel` mã chết).
  4. Tên model Gemini bị ghi cứng ở nhiều nơi (`build.gradle.kts`, `LocalBrain.kt`, `GeminiLiveEngine.kt`).

---

## G. Lỗi và Rủi ro Tiềm ẩn (Theo Mức độ Nghiêm trọng)

- **Chi tiết**: Xem báo cáo chi tiết tại [`docs/audit/05_duplicates_errors.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/05_duplicates_errors.md).
- **Tóm tắt**:
  - **MỨC ĐỘ CAO**: Ép kiểu null `!!` ở `JarvisService.kt:569, 690` (`listeningTimeoutRunnable!!`, `thinkingTimeoutRunnable!!`) có rủi ro văng ứng dụng NPE; `OfflineSttEngine.kt` là khung giả lập làm đứt luồng STT rảnh tay chạy nền.
  - **MỨC ĐỘ TRUNG BÌNH**: Nuốt ngoại lệ trong các khối `catch (_: Exception) {}` ở 10+ vị trí; `CleanupWorker` thiếu logic dọn dẹp trí nhớ theo Spec 4.2; CSDL Room chưa mã hóa bằng SQLCipher; Tool `remember` chưa chặn mật khẩu/thẻ ngân hàng; `BackupSerializer` bỏ quên bảng `memory_events`.
  - **MỨC ĐỘ THẤP**: Bảng `logs` thiếu cột `prompt_version` và `model_id`; class `JarvisViewModel.kt` thừa 565 dòng mã chết; tệp `IntroRenderer.kt` rỗng; tệp `.bak` thừa trong folder test.

---

## H. Các Điểm KHÁC SPEC (So sánh Hai phía)

| # | Hạng mục | Quy định trong Spec `JARVIS_ANDROID.md` | Thực tế triển khai trong Code Repository |
|---|---|---|---|
| 1 | **Tên Tool Xóa Trí nhớ** | Spec 4.2 yêu cầu tên tool là `forget(id)` dùng ID số của mục trí nhớ. | Code cài đặt tên tool là `forget_memory(key)` dùng khóa chuỗi (`key`). |
| 2 | **Cấu trúc Bảng Trí nhớ** | Spec 4.2 yêu cầu bảng `memory_items` có khóa chính `id` (Long) + `subject` (String). | Code cài đặt bảng tên `memories` có khóa chính `key` (String). |
| 3 | **Tên Bảng Nhật ký Hành động** | Spec 6.1 yêu cầu tên bảng là `action_logs`. | Code cài đặt tên bảng là `logs` (`LogEntity`). |
| 4 | **Tên các thuộc tính Bảng** | Spec 4.2 yêu cầu các cột `content`, `superseded_by`, `memory_id`, `at`. | Code đặt tên là `value`, `supersededBy`, `memoryKey`, `timestamp`. |
| 5 | **Khai báo Tên Model Gemini** | Spec 4.6 yêu cầu tên model Gemini phải nằm ở **MỘT** nơi cấu hình duy nhất. | Code khai báo mặc định ở `build.gradle.kts` và hardcode tham số mặc định ở `LocalBrain.kt` (`gemini-3.5-flash-lite`, `gemini-2.0-flash`) và `GeminiLiveEngine.kt`. |
| 6 | **Mã hóa CSDL trên Đĩa** | Spec 4.2 & 5.4 yêu cầu mã hóa CSDL bằng SQLCipher. | Code dùng Room SQLite mặc định không mã hóa trên đĩa. |
| 7 | **Tìm kiếm Trí nhớ `recall`** | Spec 4.2 yêu cầu FTS5 BM25 cho truy vấn `recall`. | Code dùng truy vấn SQL `LIKE '%query%'` trong `MemoryDao.search()`. |
| 8 | **Giao diện Quản lý Trí nhớ** | Spec 4.2 & 4.2.1 yêu cầu màn hình UI quản lý trí nhớ tối giản. | Code chưa xây dựng màn hình UI quản lý trí nhớ. |

---

## I. Đề xuất Thứ tự Xử lý (Gợi ý Định hướng)

1. **Nhóm 1: Chặn tiến độ & Sửa lỗi Crash / Đứt luồng**:
   - Sửa các điểm ép kiểu `!!` trong `JarvisService.kt:569, 690` thành kiểm tra null an toàn để chống NPE crash service.
   - Khôi phục luồng STT rảnh tay chạy nền bằng cách kết nối `JarvisService` với engine STT hoạt động được (`AndroidSpeechToText` hoặc tích hợp Vosk/Whisper NDK thật).
   - Dọn dẹp class mã chết `JarvisViewModel.kt` để tránh nhầm lẫn khi bảo trì.
2. **Nhóm 2: Ảnh hưởng Trực tiếp Người dùng & Đúng Spec Bản 1**:
   - Xây dựng Màn hình UI Quản lý Trí nhớ (xem/sửa/xóa/lọc `memories`).
   - Nối nút "Đăng ký mẫu giọng mới" (`Panels.kt:178`) với luồng thu âm 3 câu mẫu của `MultiPhraseEnrollmentManager`.
   - Bổ sung bộ lọc regex chặn mật khẩu/thẻ ngân hàng trong tool `remember`.
   - Đưa bảng `memory_events` vào tệp sao lưu `BackupSerializer.kt`.
   - Bổ sung logic bảo trì trí nhớ vào `CleanupWorker.kt` (gộp trùng, hạ importance, dọn inferred <0.3).
3. **Nhóm 3: Dọn dẹp & Tối ưu Kiến trúc**:
   - Hợp nhất 2 interface STT (`SpeechToTextEngine` & `SttEngine`) và 3 model trạng thái (`AssistantState`, `JarvisState`, `VoiceStatus`).
   - Gom hằng số tên model Gemini về duy nhất `BuildConfig` / DataStore.
   - Xóa tệp rỗng `IntroRenderer.kt` và các tệp `.bak` trong thư mục test.
   - Bổ sung cột `prompt_version` và `model_id` vào `LogEntity`.

---

## J. Câu hỏi cho Chủ dự án (Tối đa 10 câu)

1. Dự án muốn giữ kiến trúc 1 ViewModel (`HomeViewModel`) duy nhất và xóa bỏ `JarvisViewModel.kt` hay muốn hợp nhất hai ViewModel?
2. Bảng `memories` hiện đang dùng `key` làm khóa chính, chủ dự án có muốn refactor sang `id` (Long) + `subject` theo đúng spec 4.2 không?
3. Tên tool `forget_memory` nên đổi về `forget(id)` hay cập nhật tài liệu spec theo tên `forget_memory(key)`?
4. Luồng STT rảnh tay nền trong `JarvisService` nên chuyển sang dùng `AndroidSpeechToText` (cần mạng/Google) hay sẽ tích hợp Vosk/Whisper NDK offline?
5. Màn hình Quản lý Trí nhớ (xem/sửa/xóa `memories`) nên làm thành một Panel mới trong `JarvisHomeScreen` hay thành một Dialog/Screen riêng?
6. CSDL `jarvis_database` có cần tích hợp thư viện SQLCipher để mã hóa toàn bộ tệp SQLite trên đĩa ngay ở Bản 1 không?
7. Cấu hình tên model Gemini có nên gom về duy nhất `BuildConfig` / DataStore và loại bỏ hoàn toàn các chuỗi hardcode trong `LocalBrain.kt` không?
8. Bảng `memory_events` có cần bổ sung vào tệp sao lưu JSON trong `BackupSerializer` không?
9. Luồng đăng ký mẫu giọng chủ nhân ("Đăng ký mẫu giọng mới") có cần xây dựng giao diện thu âm 3 câu mẫu ngay hay để dành cho Bản 1.5?
10. Tác vụ dọn đêm `CleanupWorker` có cần bổ sung ngay logic bảo trì trí nhớ (hạ importance, dọn inferred <0.3) hay chưa?

---

## K. Phụ lục: Từ khóa và Đường dẫn Đã Dùng

- **Từ khóa đã dùng để đối chiếu**: `Brain`, `LocalBrain`, `FakeBrain`, `ToolExecutor`, `PolicyEngine`, `VoiceManager`, `ReminderScheduler`, `AlarmReceiver`, `BootReceiver`, `CleanupWorker`, `BackupManager`, `memories`, `memory_events`, `todos`, `notes`, `logs`, `voice_profiles`, `vocabulary`, `speakers`, `capability_gaps`, `approvals`, `remember`, `recall`, `forget_memory`, `get_weather`, `add_todo`, `list_todos`, `add_note`, `set_reminder`, `set_alarm`, `get_current_time`, `get_current_location`, `add_vocabulary`, `list_vocabulary`, `get_battery_status`, `toggle_flashlight`, `get_device_info`, `MemorySystemTest`, `MemoryGroundingTest`, `TwentyCommandsTest`, `TwentyCommandsAndroidTest`.
- **Thư mục chứa các tệp báo cáo audit**:
  1. [`docs/audit/01_inventory.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/01_inventory.md)
  2. [`docs/audit/02_ui_buttons.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/02_ui_buttons.md)
  3. [`docs/audit/03_handlers.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/03_handlers.md)
  4. [`docs/audit/04_spec_crosscheck.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/04_spec_crosscheck.md)
  5. [`docs/audit/05_duplicates_errors.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/05_duplicates_errors.md)
  6. [`docs/audit/06_summary.md`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/06_summary.md)

---

KẾT THÚC KIỂM TOÁN. Chưa sửa bất kỳ file nguồn nào.
