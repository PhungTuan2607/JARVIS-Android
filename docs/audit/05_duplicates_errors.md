# PASS 5: Báo cáo Trùng lặp, Mã chết và Lỗi Tiềm ẩn (Duplicates & Errors)

Báo cáo phân tích chi tiết các điểm trùng lặp mã nguồn, chồng chéo kiến trúc, mã chết (Dead Code) và các lỗi rủi ro tiềm ẩn trong ứng dụng JARVIS Android.

---

## A. Trùng lặp và Chồng chéo Kiến trúc (Duplications & Overlaps)

### 1. Hai Interface STT song song (`SpeechToTextEngine` vs `SttEngine`)
- **Các file liên quan**: `voice/stt/SpeechToTextEngine.kt` (15 dòng) và `voice/stt/SttEngine.kt` (35 dòng).
- **Điểm giống nhau**: Cả hai đều là interface định nghĩa bộ nhận dạng giọng nói STT (`startListening`, `stopListening`, `Listener`).
- **Phân định sử dụng thực tế**:
  - `SpeechToTextEngine` được sử dụng bởi `VoiceManager.kt` và do `AndroidSpeechToText.kt` cài đặt (phục vụ luồng giao diện UI khi người dùng bấm mic).
  - `SttEngine` được sử dụng bởi `JarvisService.kt` và do `OfflineSttEngine.kt` cài đặt (phục vụ luồng chạy nền).
- **Mức tin cậy**: [Chắc chắn]

### 2. Ba Định nghĩa Trạng thái Phiên song song (`AssistantState`, `JarvisState`, `VoiceStatus`)
- **Các file liên quan**:
  - `domain/model/AssistantState.kt`: `enum class AssistantState { IDLE, LISTENING, THINKING, SPEAKING }`.
  - `voice/service/JarvisState.kt`: `sealed class JarvisState { Standby, Handoff, Listening, Thinking, Speaking, Muted, Error }`.
  - `voice/model/VoiceModels.kt`: `enum class VoiceStatus { IDLE, INITIALIZING, LISTENING, PROCESSING, SPEAKING, ERROR }`.
- **Điểm giống nhau**: Cả 3 enum/sealed class đều đại diện cho trạng thái vòng đời phiên giao tiếp của trợ lý (Idle/Standby -> Listening -> Thinking/Processing -> Speaking).
- **Phân định sử dụng thực tế**: `JarvisState` được dùng trong `JarvisService` và `HomeViewModel`; `AssistantState` dùng trong `JarvisViewModel`; `VoiceStatus` dùng trong `VoiceManager`. Cần hợp nhất về một nguồn trạng thái duy nhất theo thiết kế P2.2.
- **Mức tin cậy**: [Chắc chắn]

### 3. Hai ViewModel và Lớp UI Song song (`HomeViewModel` vs `JarvisViewModel`)
- **Các file liên quan**: `presentation/HomeViewModel.kt` (569 dòng) và `presentation/JarvisViewModel.kt` (565 dòng).
- **Điểm giống nhau**: Cả hai ViewModel đều cài đặt trùng lặp các logic: xuất/nhập sao lưu, quản lý từ vựng riêng, đăng ký mẫu giọng chủ nhân, tải nhật ký và tương tác với `LocalBrain`.
- **Phân định sử dụng thực tế**:
  - `HomeViewModel` là ViewModel **ĐANG SỬ DỤNG THỰC TẾ** bởi `MainActivity.kt` và `JarvisHomeScreen.kt`.
  - `JarvisViewModel` là ViewModel **MẤT NỐI / KHÔNG SỬ DỤNG** (chỉ xuất hiện trong tệp kiểm thử `JarvisViewModelTest.kt`).
- **Mức tin cậy**: [Chắc chắn]

### 4. Bốn Bộ phát hiện Wake Word (`OpenWakeWord`, `Porcupine`, `AudioRecord`, `Clap`)
- **Các file liên quan**: `voice/wakeword/OpenWakeWordDetector.kt`, `PorcupineWakeWordDetector.kt`, `AudioRecordWakeWordDetector.kt`, `ClapDetector.kt`.
- **Cơ chế chọn lúc chạy**:
  - `WakeWordDetectorFactory.kt` kiểm tra nếu có `PORCUPINE_ACCESS_KEY` thì tạo `PorcupineWakeWordDetector`, ngược lại dùng `OpenWakeWordDetector` (sử dụng ONNX `hey_jarvis.onnx`).
  - Trong `JarvisService.kt`, `ClapDetector` được chạy song song cùng `OpenWakeWordDetector` để nhận diện vỗ tay. `AudioRecordWakeWordDetector` không được tham chiếu trong Service.
- **Mức tin cậy**: [Chắc chắn]

### 5. Hai CSDL Room (`JarvisDatabase` vs `SpeakersDatabase`)
- **Các file liên quan**: `data/local/JarvisDatabase.kt` (`jarvis_database`) và `data/local/SpeakersDatabase.kt` (`speakers.db`).
- **Lý do tách CSDL**: `SpeakersDatabase` tách riêng để lưu vector embedding giọng nói chủ nhân, loại trừ khỏi Android Auto Backup và mã hóa dữ liệu blob bằng `SpeakerCipher` (Keystore).
- **Tính nhất quán**: `BackupManager.kt` chỉ sao lưu các bảng thuộc `JarvisDatabase`. Bảng `speakers` trong `SpeakersDatabase` không đưa vào bản sao lưu JSON (phù hợp với spec 8.1 quy định sao lưu mẫu giọng là tùy chọn).
- **Mức tin cậy**: [Chắc chắn]

### 6. Khai báo Tên Model Gemini ở Nhiều Nơi
- **Vấn đề**: Spec 4.6 & 9.2 yêu cầu tên model Gemini phải nằm ở **MỘT** nơi cấu hình duy nhất.
- **Thực tế trong code**:
  - Tên model khai báo trong `app/build.gradle.kts` (`gemini-3.8-flash`, `gemini-2.0-flash`).
  - Tên model bị ghi cứng làm default parameter trong `LocalBrain.kt` (`model = "gemini-3.5-flash-lite"`, `fallbackModel = "gemini-2.0-flash"`).
  - Tên model Live bị ghi cứng trong `GeminiLiveEngine.kt` (`"gemini-3.8-live"` / `"models/gemini-2.0-flash-exp"`).
- **Mức tin cậy**: [Chắc chắn]

### 7. Trùng lặp Logic Lưu trữ và Truy vấn
- **ToolExecutor vs Room**: `ToolExecutor.kt` vừa duy trì mảng `todos = CopyOnWriteArrayList<Todo>()` trong bộ nhớ RAM làm fallback, vừa gọi `db.todoDao()`.
- **Ghi nhật ký song song**: Vừa dùng `Log.d/Log.i/Log.e` của Android system, vừa ghi vào CSDL bảng `logs` (`LogEntity`).
- **Mức tin cậy**: [Chắc chắn]

---

## B. Bảng Báo cáo Lỗi và Rủi ro Tiềm ẩn (Errors & Risks)

| # | Mức độ | File:Dòng | Mô tả ngắn | Vì sao là lỗi / Rủi ro | Mức tin cậy |
|---|---|---|---|---|---|
| 1 | **CAO** | `voice/service/JarvisService.kt:569, 690` | Ép kiểu null `listeningTimeoutRunnable!!` và `thinkingTimeoutRunnable!!` | Sử dụng `!!` ép kiểu không an toàn. Nếu runnable bị cancel/null bất đồng bộ trước khi `postDelayed` gọi, ứng dụng sẽ bị crash `NullPointerException` dừng Foreground Service [JarvisService.kt:569] | [Chắc chắn] |
| 2 | **CAO** | `voice/service/JarvisService.kt:149` | `sttEngine = OfflineSttEngine(this)` cài đặt STT rảnh tay nền bị đứt | `OfflineSttEngine.kt` là khung giả lập chưa tích hợp thư viện STT offline thật (Vosk/Whisper). Sau wake word và verifier, luồng STT chạy nền luôn trả về văn bản rỗng làm báo lỗi "Tôi không nghe rõ câu lệnh" [JarvisService.kt:149, OfflineSttEngine.kt:110] | [Chắc chắn] |
| 3 | **TRUNG BÌNH** | `brain/LocalBrain.kt:510`, `reminder/AlarmReceiver.kt:37, 69`, `reminder/BootReceiver.kt:34`, `voice/service/JarvisService.kt:522`, `voice/stt/CustomVocabularyCorrector.kt:55` | Nuốt ngoại lệ trong các khối catch rỗng `catch (_: Exception) {}` | Rủi ro che giấu lỗi CSDL, lỗi khởi động lại báo thức sau khi reboot, lỗi ngắt mic và lỗi ghi nhận chi phí API mà không có log vết [LocalBrain.kt:510, AlarmReceiver.kt:37] | [Chắc chắn] |
| 4 | **TRUNG BÌNH** | `work/CleanupWorker.kt:18` | `CleanupWorker` thiếu logic bảo trì trí nhớ `memory_items` theo Spec 4.2 | `CleanupWorker` hiện chỉ dọn dẹp session chat hết hạn và quick calls. Chưa có logic gộp mục trùng, hạ `importance` mục >90 ngày không dùng, hay xóa mục `inferred` có `confidence < 0.3` [CleanupWorker.kt:18] | [Chắc chắn] |
| 5 | **TRUNG BÌNH** | `data/local/JarvisDatabase.kt:160` | CSDL `jarvis_database` không được mã hóa trên đĩa (Không dùng SQLCipher) | Spec 4.2 & 5.4 yêu cầu mã hóa CSDL chứa `memories` và nhật ký cá nhân. CSDL Room hiện dùng SQLite mặc định không mã hóa | [Chắc chắn] |
| 6 | **TRUNG BÌNH** | `tools/ToolExecutor.kt:874` | Tool `remember` chưa có bộ lọc chặn mật khẩu, khóa API, số thẻ ngân hàng | Spec 4.2 & 6.1 yêu cầu không ghi nhớ mật khẩu/số thẻ. Code hiện chưa có bộ lọc regex kiểm tra nội dung nhạy cảm trước khi lưu vào `MemoryEntity` | [Chắc chắn] |
| 7 | **TRUNG BÌNH** | `data/backup/BackupSerializer.kt:49` | Bảng `memory_events` không được đưa vào tệp sao lưu JSON | `BackupSerializer` sao lưu 6 bảng (`todos`, `notes`, `memories`, `vocabulary`, `voiceProfiles`, `logs`) nhưng bỏ qua `memory_events`, làm mất nhật ký lịch sử thay đổi trí nhớ khi khôi phục | [Chắc chắn] |
| 8 | **THẤP** | `data/local/entity/LogEntity.kt:8` | Bảng `logs` (`LogEntity`) thiếu cột `prompt_version` và `model_id` | Spec 4.1 & 4.6 yêu cầu ghi nhận `prompt_version` và `model_id` vào `action_logs` mỗi lượt để kiểm toán | [Chắc chắn] |
| 9 | **THẤP** | `presentation/JarvisViewModel.kt:52` | Class `JarvisViewModel` chứa 565 dòng mã chết không được sử dụng | Toàn bộ `JarvisViewModel` chứa 9+ hàm công khai bị mất nối hoàn toàn khỏi UI thực tế của ứng dụng, gây lãng phí dung lượng và dễ nhầm lẫn khi bảo trì | [Chắc chắn] |
| 10 | **THẤP** | `app/src/main/java/IntroRenderer.kt:1` | Tệp `IntroRenderer.kt` rỗng nằm ở root package | Tệp Kotlin không chứa mã nguồn (chỉ có dòng package) chưa được dọn dẹp | [Chắc chắn] |
| 11 | **THẤP** | `app/src/test/.../TwentyCommandsTest.kt.bak` & `.bak2` | File backup test cũ nằm trong cây thư mục test | Hai file backup mã nguồn test cũ (`.bak`, `.bak2`) còn tồn tại trong folder test | [Chắc chắn] |

---

## C. Đánh giá Độ phủ Kiểm thử (Testing Coverage Assessment)

- **Số lượng test `@Ignore`**: **0** (Không có test nào bị đánh dấu ngắt bỏ `@Ignore`).
- **Phụ thuộc thiết bị thật**:
  - 19 tệp Unit Test trong `app/src/test/java` chạy trực tiếp trên JVM, không cần thiết bị thật.
  - 2 tệp Instrumented Test trong `app/src/androidTest/java` (`TwentyCommandsAndroidTest.kt` và `JarvisMigrationTest.kt`) yêu cầu máy ảo/thiết bị thật để chạy.
- **Độ phủ tầng Trí nhớ**:
  - `MemorySystemTest.kt`, `MemoryGroundingTest.kt`, `TwentyCommandsTest.kt`, `TwentyCommandsAndroidTest.kt` đã kiểm thử khởi tạo `MemoryEntity`, quy tắc PolicyEngine cho memory, bám nguồn prompt và gọi tool `remember`/`recall`/`forget_memory`.
  - Chưa có unit test cho: `MemoryDao.getCoreMemories()`, tìm kiếm mâu thuẫn trí nhớ, lịch sử `memory_events` phức tạp.
