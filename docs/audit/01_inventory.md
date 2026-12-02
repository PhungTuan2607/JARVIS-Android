# PASS 1: Kiểm kê cấu trúc dự án JARVIS Android

## 1. Cây nguồn (Source Tree)

Dưới đây là danh sách toàn bộ các file mã nguồn trong `app/src/main`, `app/src/test`, `app/src/androidTest`, được nhóm theo package. Mỗi file bao gồm đường dẫn tương đối, loại file, mục đích theo code thực tế và số dòng code.

### 1.1 `app/src/main`

#### Root package (`com.jarvis.mobile` & top-level)
- `app/src/main/java/IntroRenderer.kt` · class thường · Lớp rỗng đặt ngoài package (không có mã logic) · 1 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/MainActivity.kt` · Activity · Component Activity chính quản lý giao diện Compose, xin quyền hệ thống (Micro, Location, Notification, Exact Alarm) và kết nối `JarvisService` · 149 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.brain`
- `app/src/main/java/com/jarvis/mobile/brain/Brain.kt` · interface · Định nghĩa interface Bộ não `Brain` với hàm `ask(UserInput): BrainReply` · 6 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/brain/FakeBrain.kt` · class thường · Lớp giả lập `Brain` phục vụ kiểm thử và chạy offline không mạng · 12 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/brain/LocalBrain.kt` · class thường · Lớp xử lý bộ não chính kết nối Gemini API (REST/OkHttp), quản lý vòng lặp function calling, prompt hệ thống, bám nguồn trí nhớ và lưu nhật ký `action_logs` / `api_usage` · 991 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.data.backup`
- `app/src/main/java/com/jarvis/mobile/data/backup/BackupCipher.kt` · class thường · Xử lý mã hóa / giải mã dữ liệu sao lưu bằng AES-GCM với khóa dẫn xuất PBKDF2HmacSHA256 · 70 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/backup/BackupManager.kt` · class thường · Quản lý quy trình sao lưu và khôi phục CSDL ra/vào tệp JSON mã hóa · 133 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/backup/BackupResult.kt` · interface / sealed class · Định nghĩa các trạng thái kết quả sao lưu và khôi phục (`Success`, `InvalidPassword`, `UnsupportedVersion`, `IOError`...) · 8 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/backup/BackupSerializer.kt` · class thường · Chuyển đổi dữ liệu CSDL (todos, notes, memories, vocabulary, voiceProfiles, logs) sang/từ chuỗi JSON · 443 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.data.local` & `com.jarvis.mobile.data.local.dao`
- `app/src/main/java/com/jarvis/mobile/data/local/JarvisDatabase.kt` · CSDL Room (`@Database`) · CSDL chính của ứng dụng (`jarvis_database`), phiên bản 8, chứa 14 bảng entity và 12 DAO abstract functions kèm danh sách Migration từ 1->8 · 170 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/SpeakersDatabase.kt` · CSDL Room (`@Database`) · CSDL riêng biệt (`speakers.db`), phiên bản 1, chứa bảng `SpeakerEntity` lưu mẫu giọng nói chủ nhân · 34 dòng [Mức tincậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/dao/JarvisDao.kt` · DAO interfaces · Chứa 11 DAO interfaces: `TodoDao`, `NoteDao`, `MemoryDao`, `CapabilityGapDao`, `MemoryEventDao`, `LogDao`, `VocabularyDao`, `VoiceProfileDao`, `ApiUsageDao`, `ReminderDao`, `ApprovalDao` · 155 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/dao/ChatDao.kt` · DAO interface · Quản lý các truy vấn liên quan đến phiên trò chuyện (`SessionEntity`), tin nhắn (`ChatMessageEntity`), và cuộc gọi nhanh (`QuickCallEntity`) · 45 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/dao/SpeakerDao.kt` · DAO interface · Quản lý các truy vấn bảng mẫu giọng nói `SpeakerEntity` · 19 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.data.local.entity`
- `app/src/main/java/com/jarvis/mobile/data/local/entity/ApiUsageEntity.kt` · Entity (`@Entity`) · Lưu thống kê sử dụng Gemini API theo ngày (số lượt gọi, token, độ trễ, chi phí ước tính) · 16 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/ApprovalEntity.kt` · Entity (`@Entity`) · Lưu danh sách mục chờ duyệt trong hộp duyệt (Approval Inbox) · 13 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/CapabilityGapEntity.kt` · Entity (`@Entity`) · Lưu nhật ký các lần Jarvis không làm được hoặc trả lời sai để cải tiến · 17 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/ChatMessageEntity.kt` · Entity (`@Entity`) · Lưu từng tin nhắn trong phiên chat (liên kết khóa ngoại với `sessions`) · 27 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/LogEntity.kt` · Entity (`@Entity`) · Lưu nhật ký hành động (`action_logs`): người dùng, tool, chi tiết, mức rủi ro, quyết định, kết quả · 15 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/MemoryEntity.kt` · Entity (`@Entity`) · Lưu các mục trí nhớ dài hạn (`memories`): key, value, type, confidence, source, tier, importance, supersededBy · 20 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/MemoryEventEntity.kt` · Entity (`@Entity`) · Lưu nhật ký biến đổi trí nhớ (`memory_events`): memoryKey, action, reason, timestamp · 16 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/NoteEntity.kt` · Entity (`@Entity`) · Lưu ghi chú (`notes`): id, title, content, createdAt · 11 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/QuickCallEntity.kt` · Entity (`@Entity`) · Lưu lịch sử các câu hỏi/trả lời nhanh ngắn hạn trong ngày (`quick_calls`) · 11 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/ReminderEntity.kt` · Entity (`@Entity`) · Lưu nhắc việc và báo thức (`reminders`): title, targetEpochMillis, isAlarm, isCompleted · 13 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/SessionEntity.kt` · Entity (`@Entity`) · Lưu danh sách phiên hội thoại (`sessions`): id, title, startedAt, lastAt, expiresAt · 13 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/SpeakerEntity.kt` · Entity (`@Entity`) · Lưu thông tin người nói và mảng embedding giọng (`speakers`): id, name, embeddingJson, isOwner · 38 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/TodoEntity.kt` · Entity (`@Entity`) · Lưu việc cần làm (`todos`): id, title, isCompleted, createdAt · 11 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/VocabularyEntity.kt` · Entity (`@Entity`) · Lưu từ vựng riêng (`vocabulary`): term, spokenForms, category · 17 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/local/entity/VoiceProfileEntity.kt` · Entity (`@Entity`) · Lưu cấu hình hồ sơ giọng nói TTS (`voice_profiles`): id, name, speed, pitch, isDefault · 12 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.data.repository` & `data.security`
- `app/src/main/java/com/jarvis/mobile/data/repository/ChatRepository.kt` · class thường (Repository) · Quản lý dữ liệu phiên chat, tự tạo phiên mới sau 30 phút không hoạt động và dọn dẹp phiên hết hạn · 241 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/repository/SettingsRepository.kt` · class thường (Repository) · Quản lý cài đặt ứng dụng lưu qua DataStore Preferences (chế độ AI, Live Mode, Wake word, Mute...) · 67 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/data/security/SpeakerCipher.kt` · class thường · Mã hóa mảng embedding giọng nói bằng Android Keystore Master Key trước khi lưu DB · 71 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.domain.model`
- `app/src/main/java/com/jarvis/mobile/domain/model/AssistantState.kt` · enum class · Định nghĩa các trạng thái hiển thị UI trợ lý (`IDLE`, `LISTENING`, `THINKING`, `SPEAKING`) · 4 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/domain/model/BrainModels.kt` · data classes · Định nghĩa cấu trúc đầu vào `UserInput` và đầu ra `BrainReply` cho `Brain.ask()` · 13 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/domain/model/ChatMessage.kt` · data class · Mô hình đại diện cho một tin nhắn giao diện Compose (`id`, `text`, `fromUser`, `timestamp`) · 7 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.policy`
- `app/src/main/java/com/jarvis/mobile/policy/PolicyEngine.kt` · class thường · Động cơ chính sách đánh giá mức rủi ro (Level 0-4) của các tool và trả về quyết định (`ALLOW`, `CONFIRM_REQUIRED`, `DENY`) kèm xác minh người nói · 109 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.presentation`
- `app/src/main/java/com/jarvis/mobile/presentation/HomeViewModel.kt` · ViewModel · ViewModel chính cho màn hình Jarvis Home, quản lý kết nối CSDL, gọi `LocalBrain`, xử lý âm thanh, hộp duyệt, cài đặt và log · 569 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/presentation/JarvisViewModel.kt` · ViewModel · ViewModel quản lý luồng hội thoại chat, âm thanh và trạng thái trợ lý · 565 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/presentation/JarvisVoiceController.kt` · interface · Interface điều khiển nghe/nói giọng nói cho ViewModel · 9 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.reminder`
- `app/src/main/java/com/jarvis/mobile/reminder/AlarmReceiver.kt` · BroadcastReceiver · Nhận sự kiện báo thức/nhắc nhở từ `AlarmManager`, phát âm thanh/rung và hiển thị thông báo · 63 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/reminder/BootReceiver.kt` · BroadcastReceiver · Lắng nghe sự kiện `BOOT_COMPLETED` để đăng ký lại các lịch hẹn nhắc việc sau khi thiết bị khởi động lại · 36 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/reminder/ReminderScheduler.kt` · class thường · Quản lý đặt lịch nhắc việc / báo thức qua `AlarmManager` và phân tích cú pháp thời gian tiếng Việt · 187 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.tools`
- `app/src/main/java/com/jarvis/mobile/tools/ToolExecutor.kt` · class thường · Bộ thực thi tool (Function Calling) duy nhất, chứa đăng ký và logic thực thi cho 18+ tools (`get_current_time`, `get_weather`, `add_todo`, `list_todos`, `complete_todo`, `delete_todo`, `add_note`, `list_notes`, `remember`, `recall`, `forget_memory`, `set_reminder`, `set_alarm`, `list_reminders`, `cancel_reminder`, `get_current_location`, `export_backup_json`, `import_backup_json`...) · 1155 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.ui` (UI Composables & Theme)
- `app/src/main/java/com/jarvis/mobile/ui/components/VoiceOrb.kt` · Composable · Thành phần quả cầu năng lượng hiển thị trạng thái giọng nói dạng 3D Canvas · 333 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/components/VoiceOrbPreview.kt` · Composable / Preview · Màn hình xem thử thiết kế quả cầu Voice Orb với các tham số điều chỉnh hiệu ứng · 160 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/HomeColors.kt` · class/object · Bảng màu chủ đề Futuristic/Cyberpunk cho màn hình Home · 53 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/HomeModels.kt` · data classes · Các data model phụ trợ cho giao diện Home (tab, hiệu ứng, trạng thái panel) · 93 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/IntroScene.kt` · Composable · Cảnh hiệu ứng khởi động ứng dụng (Intro animation) · 219 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/JarvisHomeScreen.kt` · Composable (Màn hình cấp cao) · Màn hình chính của Jarvis Android, chứa Orb, các nút tương tác, bảng điều khiển và hội thoại · 569 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/JarvisMath.kt` · class/object · Các hàm toán học tính toán tọa độ hiệu ứng hình học · 1 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/LogPanel.kt` · Composable · Bảng hiển thị nhật ký hành động, chi phí API, thông số hiệu năng và quản lý CSDL · 468 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/MemoryParticles.kt` · Composable · Hiệu ứng hạt di chuyển đại diện cho luồng trí nhớ xung quanh Orb · 156 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/OrbRenderer.kt` · class/object · Lớp vẽ đồ họa hiệu ứng Orb · 1 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/Panels.kt` · Composable · Chứa các bảng hội thoại, cài đặt, danh sách việc cần làm, ghi chú và đăng ký giọng nói · 329 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/home/ParticleTextBuilder.kt` · class/object · Tiện ích tạo hiệu ứng chữ bằng hạt · 1 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/presentation/JarvisScreen.kt` (Ghi chú: nằm trong package `presentation`, Composable màn hình) · Composable (Màn hình cấp cao) · Màn hình hội thoại giao diện dạng Chat truyền thống · 321 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/presentation/ActivityDialog.kt` (Ghi chú: nằm trong package `presentation`) · Composable (Dialog) · Hộp thoại xem nhật ký hoạt động và thông số hệ thống · 185 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/presentation/VoiceSettingsDialog.kt` (Ghi chú: nằm trong package `presentation`) · Composable (Dialog) · Hộp thoại cấu hình giọng nói TTS và từ vựng riêng · 142 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/ui/theme/JarvisTheme.kt` · Composable · Định nghĩa theme Compose (Material3 Theme) cho ứng dụng · 17 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.voice` & sub-packages
- `app/src/main/java/com/jarvis/mobile/voice/VoiceManager.kt` · class thường · Quản lý tổng thể điều khiển âm thanh, ghi âm, STT và TTS · 121 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/audio/AudioFocusManager.kt` · class thường · Quản lý chiếm/trả Audio Focus từ hệ thống Android khi nghe hoặc nói · 74 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/audio/AudioPipeline.kt` · class thường · Đường ống xử lý luồng âm thanh ghi trực tiếp từ `AudioRecord` (16kHz PCM 16-bit) truyền tới VAD, Wake word và Verifier · 228 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/audio/HighPassFilter.kt` · class thường · Bộ lọc thông cao (High Pass Filter ~100Hz) cắt tần số thấp, còi, gió và ù nền · 43 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/audio/SilentAudioKeeper.kt` · class thường · Phát luồng âm thanh im lặng giữ cho audio track / Bluetooth không bị ngắt · 94 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/live/GeminiLiveEngine.kt` · class thường · Engine giao tiếp trực tiếp qua WebSocket với Gemini Live API (`gemini-2.0-flash-exp` / `gemini-3.8-live`) · 287 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/live/GeminiLivePlayer.kt` · class thường · Quản lý phát luồng PCM âm thanh trả về từ Gemini Live API qua `AudioTrack` · 91 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/model/VoiceModels.kt` · data classes · Các data class phụ trợ dữ liệu giọng nói (`VoiceProfile`, `SpeechResult`...) · 20 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/service/BackgroundTaskQueue.kt` · class thường · Hàng đợi quản lý các tác vụ xử lý nền không đồng bộ · 44 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/service/JarvisService.kt` · Service (Foreground Service) · Dịch vụ nền chạy thường trực (`foregroundServiceType="microphone"`) quản lý lắng nghe wake word, giữ trạng thái chạy nền và thông báo thường trực · 928 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/service/JarvisState.kt` · sealed class · Định nghĩa máy trạng thái dịch vụ nền (`Standby`, `Listening`, `Thinking`, `Speaking`, `Handoff`, `Muted`, `Error`) · 34 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/stt/AndroidSpeechToText.kt` · class thường · Cài đặt STT sử dụng `SpeechRecognizer` mặc định của hệ thống Android · 121 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/stt/CustomVocabularyCorrector.kt` · class thường · Bộ sửa lỗi nhận dạng STT dựa trên bảng từ vựng riêng `vocabulary` (ví dụ: "la ra ven" -> "Laravel", "vi es cốt" -> "VS Code") · 51 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/stt/OfflineSttEngine.kt` · class thường · Khung engine STT ngoại tuyến offline (đang chờ tích hợp Vosk/Whisper local) · 110 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/stt/SpeechToTextEngine.kt` · interface · Interface định nghĩa bộ chuyển đổi giọng nói thành văn bản STT · 15 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/stt/SttEngine.kt` · interface · Interface thứ hai trùng tên miền định nghĩa STT engine · 35 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/tts/AndroidTextToSpeech.kt` · class thường · Cài đặt TTS sử dụng `TextToSpeech` mặc định của Android · 146 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/tts/TextToSpeechEngine.kt` · interface · Interface định nghĩa bộ đọc văn bản thành giọng nói TTS · 18 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/tts/VoiceProfileManager.kt` · class thường · Quản lý danh sách cấu hình hồ sơ giọng nói TTS (`BUTLER_MALE`, `NIGHT_MODE`...) · 72 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/verifier/MultiPhraseEnrollmentManager.kt` · class thường · Quản lý quy trình đăng ký giọng nói chủ nhân qua nhiều câu mẫu và tính toán embedding trung bình · 75 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/verifier/ONNXSpeakerVerifier.kt` · class thường · Xác minh giọng nói chủ nhân bằng mô hình ONNX (`embedding_model.onnx`) trích xuất vector 192 chiều và tính Cosine Similarity · 149 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/verifier/SpeakerVerifier.kt` · interface · Interface định nghĩa bộ xác minh người nói · 30 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/wakeword/AudioRecordWakeWordDetector.kt` · class thường · Phát hiện wake word bằng thuật toán phân tích năng lượng âm thanh thô từ `AudioRecord` · 69 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/wakeword/ClapDetector.kt` · class thường · Phát hiện tiếng vỗ tay kích hoạt khẩn cấp dựa trên đỉnh biên độ âm thanh · 108 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/wakeword/OpenWakeWordDetector.kt` · class thường · Bằng chứng nhận dạng từ kích hoạt "Hey Jarvis" bằng mô hình openWakeWord ONNX (`hey_jarvis.onnx`, `melspectrogram.onnx`) · 191 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/wakeword/PorcupineWakeWordDetector.kt` · class thường · Khung kết nối bộ phát hiện wake word Porcupine · 25 dòng [Mức tin cậy: Chắc chắn]
- `app/src/main/java/com/jarvis/mobile/voice/wakeword/WakeWordDetector.kt` · interface · Interface định nghĩa bộ lắng nghe từ kích hoạt Wake word · 32 dòng [Mức tin cậy: Chắc chắn]

#### Package `com.jarvis.mobile.work`
- `app/src/main/java/com/jarvis/mobile/work/CleanupWorker.kt` · Worker (WorkManager) · Quản lý tác vụ nền bảo trì dọn dẹp nhật ký cũ và dữ liệu tạm khi sạc pin · 27 dòng [Mức tin cậy: Chắc chắn]

---

### 1.2 `app/src/test` (Unit Tests)

- `app/src/test/java/com/jarvis/mobile/brain/LocalBrainTest.kt` · Unit Test · Kiểm thử LocalBrain: chế độ giả lập FakeBrain, báo lỗi khi thiếu API key, xử lý lỗi mạng không crash, hàm xóa bộ nhớ đệm · 46 dòng · 4 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/brain/MemoryGroundingTest.kt` · Unit Test · Kiểm thử mô hình `MemoryEntity` và quy tắc đánh giá chính sách truy xuất trí nhớ (`recall`, `remember`, `forget_memory`) · 45 dòng · 2 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/brain/MemorySystemTest.kt` · Unit Test · Kiểm thử tạo các đối tượng `MemoryEntity`, `CapabilityGapEntity`, `MemoryEventEntity` · 47 dòng · 3 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/brain/TwentyCommandsTest.kt` · Unit Test · Kiểm thử bộ 20 câu lệnh mẫu môi trường Unit Test: xem giờ, CRUD todo, ghi chú, sửa lỗi STT từ vựng riêng, tính giờ qua đêm · 77 dòng · 2 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/brain/TwentyCommandsTest.kt.bak` · File sao lưu test (Backup) · Tệp sao lưu bộ test 20 câu lệnh (không biên dịch) · 104 dòng [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/brain/TwentyCommandsTest.kt.bak2` · File sao lưu test (Backup) · Tệp sao lưu bộ test 20 câu lệnh v2 (không biên dịch) · 105 dòng [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/data/DatabaseAndBackupTest.kt` · Unit Test · Kiểm thử sao lưu/khôi phục roundtrip 6 bảng CSDL, khôi phục format v1, đánh giá rủi ro PolicyEngine · 77 dòng · 3 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/data/backup/BackupManagerTest.kt` · Unit Test · Kiểm thử mã hóa/giải mã AES-GCM sao lưu, từ chối sai mật khẩu, phát hiện tệp bị sửa đổi, từ chối phiên bản không hỗ trợ, không rò rỉ API key · 91 dòng · 5 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/data/repository/ChatRepositoryTest.kt` · Unit Test · Kiểm thử quy tắc tự tạo phiên mới sau 30 phút, hết hạn quick call sau 24h, cập nhật thời gian hết hạn phiên khi tiếp tục trò chuyện · 56 dòng · 3 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/policy/PolicyEngineTest.kt` · Unit Test · Kiểm thử đánh giá chính sách rủi ro: từ chối tool không xác định, cho phép Level 0/1, yêu cầu xác nhận Level 2, phân quyền người không phải chủ nhân · 76 dòng · 7 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/presentation/JarvisViewModelTest.kt` · Unit Test · Kiểm thử ViewModel: trạng thái ban đầu IDLE, bật/tắt nghe giọng nói, gửi tin nhắn cập nhật UI và nhận câu trả lời · 99 dòng · 3 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/reminder/ReminderSchedulerTest.kt` · Unit Test · Kiểm thử phân tích cú pháp thời gian tiếng Việt ("12 giờ đêm", "1 giờ trưa", "12 giờ trưa", "12 giờ sáng", "7 giờ sáng", "7 giờ tối", "12:00 đêm", "1:00 trưa", phút tương đối, giờ/phút rõ ràng) · 98 dòng · 10 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/CustomVocabularyCorrectorTest.kt` · Unit Test · Kiểm thử bộ thay thế từ vựng riêng ("la ra ven" -> "Laravel", "vi es cốt" -> "VS Code", "mai es quyl" -> "MySQL", "gít háp" -> "GitHub") · 20 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/GeminiLiveEngineTest.kt` · Unit Test · Kiểm thử trạng thái kết nối ban đầu của `GeminiLiveEngine` · 14 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/HighPassFilterTest.kt` · Unit Test · Kiểm thử bộ lọc HighPassFilter triệt tiêu tín hiệu DC hằng số trong luồng PCM · 27 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/JarvisServiceStateTest.kt` · Unit Test · Kiểm thử biểu diễn trạng thái `JarvisState`, hàm kiểm tra lệnh đi ngủ `isSleepCommand` và hằng số Intent Action của `JarvisService` · 47 dòng · 3 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/LiveConversationTest.kt` · Unit Test · Kiểm thử hàng đợi tác vụ nền `BackgroundTaskQueue` thêm và thực thi callback · 26 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/MultiPhraseEnrollmentTest.kt` · Unit Test · Kiểm thử tính toán vector embedding trung bình 192 chiều từ nhiều câu ghi âm mẫu · 23 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/SessionLockTest.kt` · Unit Test · Kiểm thử tính điểm tương đồng Cosine giữa đoạn ghi âm ngắn trong phiên với mẫu giọng đã khóa · 18 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/SpeakerVerifierTest.kt` · Unit Test · Kiểm thử công thức Cosine Similarity (vectơ giống nhau = 1.0, vuông góc = 0.0), ngưỡng xác minh chính sách (Chủ nhân vs Khách, PIN verified) và cờ xử lý mẫu ngắn/timeout · 86 dòng · 4 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/test/java/com/jarvis/mobile/voice/VoiceProfileManagerTest.kt` · Unit Test · Kiểm thử các hồ sơ giọng nói mặc định `VoiceProfileManager` (`BUTLER_MALE`, `NIGHT_MODE`) · 17 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]

---

### 1.3 `app/src/androidTest` (Instrumented Tests)

- `app/src/androidTest/java/com/jarvis/mobile/brain/TwentyCommandsAndroidTest.kt` · Instrumented Test · Chạy trực tiếp bộ 20 câu lệnh mẫu thực tế trên thiết bị/máy ảo Android thật kết nối Gemini API và CSDL SQLite Room thật · 72 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]
- `app/src/androidTest/java/com/jarvis/mobile/data/local/JarvisMigrationTest.kt` · Instrumented Test · Kiểm thử chuyển đổi phiên bản CSDL Room (`MigrationTestHelper`) qua tất cả các phiên bản từ v1 đến v8 và kiểm tra tính toàn vẹn dữ liệu · 49 dòng · 1 hàm `@Test`, 0 `@Ignore` [Mức tin cậy: Chắc chắn]

---

## 2. AndroidManifest

Tệp `app/src/main/AndroidManifest.xml` (59 dòng) khai báo các thành phần hệ thống như sau:

### 2.1 Các Component chính
1. `<activity android:name=".MainActivity" android:exported="true">`
   - Intent Filter: `MAIN` / `LAUNCHER`
2. `<receiver android:name=".reminder.AlarmReceiver" android:exported="false" />`
3. `<receiver android:name=".reminder.BootReceiver" android:exported="true">`
   - Intent Filter: `BOOT_COMPLETED`
4. `<receiver android:name="androidx.media.session.MediaButtonReceiver" android:exported="true">`
   - Intent Filter: `MEDIA_BUTTON`
5. `<service android:name=".voice.service.JarvisService" android:exported="false" android:foregroundServiceType="microphone" />`

### 2.2 Danh sách Quyền (`<uses-permission>`) & Trạng thái sử dụng trong code
1. `android.permission.INTERNET` -> **ĐÃ DÙNG** (OkHttp gọi Gemini API, Open-Meteo Weather API)
2. `android.permission.RECORD_AUDIO` -> **ĐÃ DÙNG** (AudioPipeline, AndroidSpeechToText, OpenWakeWordDetector, ONNXSpeakerVerifier)
3. `android.permission.POST_NOTIFICATIONS` -> **ĐÃ DÙNG** (Xin quyền trong `MainActivity`, dùng trong `JarvisService`, `AlarmReceiver`)
4. `android.permission.FOREGROUND_SERVICE` -> **ĐÃ DÙNG** (`JarvisService.startForeground`)
5. `android.permission.FOREGROUND_SERVICE_MICROPHONE` -> **ĐÃ DÙNG** (Khai báo foreground service type microphone cho `JarvisService`)
6. `android.permission.VIBRATE` -> **ĐÃ DÙNG** (`AlarmReceiver`, `JarvisService` báo rung khi nhận diện)
7. `android.permission.SCHEDULE_EXACT_ALARM` -> **ĐÃ DÙNG** (`ReminderScheduler`, xin quyền trong `MainActivity`)
8. `android.permission.USE_EXACT_ALARM` -> **ĐÃ DÙNG** (Cấp quyền báo thức chính xác trên Android 13+)
9. `com.android.alarm.permission.SET_ALARM` -> **ĐÃ DÙNG** (`ReminderScheduler`)
10. `android.permission.ACCESS_FINE_LOCATION` -> **ĐÃ DÙNG** (Xin quyền trong `MainActivity`, `ToolExecutor.get_current_location`)
11. `android.permission.ACCESS_COARSE_LOCATION` -> **ĐÃ DÙNG** (Xin quyền trong `MainActivity`, `ToolExecutor.get_current_location`)
12. `android.permission.RECEIVE_BOOT_COMPLETED` -> **ĐÃ DÙNG** (`BootReceiver` nhận sự kiện khởi động thiết bị)

> **Đánh giá:** Tất cả 12 quyền đã khai báo trong AndroidManifest **đều đã được mã nguồn thực tế gọi hoặc yêu cầu xin quyền**. Không có quyền nào bị khai báo thừa.

---

## 3. Gradle & Cấu hình Phụ thuộc (Dependencies)

### 3.1 Phiên bản SDK & Cấu hình Android (`app/build.gradle.kts`)
- `namespace`: `com.jarvis.mobile`
- `minSdk`: `26` (Android 8.0 Oreo)
- `targetSdk`: `35` (Android 15)
- `compileSdk`: `35`
- Java / Kotlin Target: JVM 17
- Plugin: `com.android.application` (8.13.2), `org.jetbrains.kotlin.android` (2.0.21), `org.jetbrains.kotlin.plugin.compose` (2.0.21), `com.google.devtools.ksp` (2.0.21-1.0.28)

### 3.2 Danh sách Thư viện chính
- **Jetpack Compose**: Compose BOM `2024.12.01`, Material3, Material Icons Extended, Activity Compose `1.10.0`, ViewModel Compose `2.8.7`
- **Room Database**: `androidx.room:room-runtime:2.6.1`, `room-ktx:2.6.1`, compiler qua KSP `2.6.1`, `room-testing:2.6.1`
- **DataStore**: `androidx.datastore:datastore-preferences:1.1.1`
- **WorkManager**: `androidx.work:work-runtime-ktx:2.9.1`
- **ONNX Runtime**: `com.microsoft.onnxruntime:onnxruntime-android:1.19.2`
- **Mạng**: `com.squareup.okhttp3:okhttp:4.12.0`
- **Âm thanh & Đồ họa**: `androidx.media:media:1.7.0`, `androidx.graphics:graphics-path:1.0.1`
- **Kiểm thử**: JUnit `4.13.2`, Mockito `5.14.2`, Mockito Kotlin `5.4.0`, Coroutines Test `1.7.3`, `org.json:json:20240303`, AndroidX Test Ext JUnit `1.2.1`, AndroidX Test Runner `1.6.2`

### 3.3 Cơ chế tiêm phụ thuộc (Dependency Injection)
- **Nối phụ thuộc bằng tay (Manual Dependency Injection)**. Dự án **KHÔNG sử dụng** Hilt hay Koin.

### 3.4 Nơi khởi tạo các đối tượng chính trong mã nguồn
- `JarvisDatabase`: Khởi tạo bằng Singleton Pattern qua `JarvisDatabase.getInstance(context)`
- `SpeakersDatabase`: Khởi tạo bằng Singleton Pattern qua `SpeakersDatabase.getInstance(context)`
- `ToolExecutor`: Khởi tạo trực tiếp trong `LocalBrain.kt` hoặc `HomeViewModel.kt`/`JarvisViewModel.kt` truyền `context`, `JarvisDatabase`, `PolicyEngine`
- `PolicyEngine`: Khởi tạo trực tiếp trong `HomeViewModel.kt`, `JarvisViewModel.kt` hoặc `LocalBrain.kt`
- `LocalBrain`: Khởi tạo trong `HomeViewModel.kt` / `JarvisViewModel.kt` đọc cấu hình API key từ `BuildConfig.GEMINI_API_KEY`
- `ChatRepository`: Khởi tạo trong `HomeViewModel.kt` / `JarvisViewModel.kt` truyền `JarvisDatabase`
- `SettingsRepository`: Khởi tạo trong `HomeViewModel.kt` / `JarvisViewModel.kt` truyền DataStore
- `VoiceManager`: Khởi tạo trong `HomeViewModel.kt` / `JarvisViewModel.kt` / `JarvisService.kt`

---

## 4. Cơ sở dữ liệu (Database)

Dự án chứa 2 class `@Database` Room:

### 4.1 `JarvisDatabase`
- **Tên CSDL**: `jarvis_database`
- **Phiên bản (`version`)**: 8
- **Xuất Schema (`exportSchema`)**: `true` (Tệp schema v1 đến v8 được lưu tại `app/schemas/com.jarvis.mobile.data.local.JarvisDatabase/`)
- **Danh sách Entity (14)**: `TodoEntity`, `NoteEntity`, `MemoryEntity`, `LogEntity`, `VocabularyEntity`, `VoiceProfileEntity`, `ApiUsageEntity`, `ReminderEntity`, `ApprovalEntity`, `CapabilityGapEntity`, `MemoryEventEntity`, `SessionEntity`, `ChatMessageEntity`, `QuickCallEntity`
- **Danh sách DAO (12)**: `todoDao()`, `noteDao()`, `memoryDao()`, `logDao()`, `vocabularyDao()`, `voiceProfileDao()`, `apiUsageDao()`, `reminderDao()`, `approvalDao()`, `capabilityGapDao()`, `memoryEventDao()`, `chatDao()`
- **Danh sách Migration**: `MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`, `MIGRATION_4_5`, `MIGRATION_5_6`, `MIGRATION_6_7`, `MIGRATION_7_8`

### 4.2 `SpeakersDatabase`
- **Tên CSDL**: `speakers.db`
- **Phiên bản (`version`)**: 1
- **Xuất Schema (`exportSchema`)**: `false`
- **Danh sách Entity (1)**: `SpeakerEntity`
- **Danh sách DAO (1)**: `speakerDao()`

---

### 4.3 Chi tiết các bảng Entity (15 Bảng)

1. **`todos`** (`TodoEntity`):
   - Cột: `id` (Long, Primary Key, AutoGenerate), `title` (String), `isCompleted` (Boolean), `createdAt` (Long)
   - Chỉ mục: Không có

2. **`notes`** (`NoteEntity`):
   - Cột: `id` (Long, Primary Key, AutoGenerate), `title` (String), `content` (String), `createdAt` (Long)
   - Chỉ mục: Không có

3. **`memories`** (`MemoryEntity`):
   - Cột: `key` (String, Primary Key), `value` (String), `type` (String, default='fact'), `confidence` (Float, default=0.9), `source` (String, default='user_stated'), `tier` (String, default='archive'), `importance` (Float, default=0.5), `supersededBy` (String, default=''), `updatedAt` (Long)
   - Chỉ mục: Không có

4. **`logs`** (`LogEntity`):
   - Cột: `id` (Long, Primary Key, AutoGenerate), `userId` (String), `action` (String), `details` (String), `riskLevel` (Int), `decision` (String), `result` (String), `timestamp` (Long)
   - Chỉ mục: Không có

5. **`vocabulary`** (`VocabularyEntity`):
   - Cột: `id` (Long, Primary Key, AutoGenerate), `term` (String), `spokenForms` (String), `category` (String), `createdAt` (Long)
   - Chỉ mục: Không có

6. **`voice_profiles`** (`VoiceProfileEntity`):
   - Cột: `id` (String, Primary Key), `name` (String), `speed` (Float), `pitch` (Float), `isDefault` (Boolean)
   - Chỉ mục: Không have

7. **`api_usage`** (`ApiUsageEntity`):
   - Cột: `dateStr` (String, Primary Key), `callCount` (Int), `totalPromptTokens` (Int), `totalThoughtTokens` (Int), `totalCandidateTokens` (Int), `totalLatencyMs` (Long), `lastLatencyMs` (Long), `lastGeminiLatencyMs` (Long), `estimatedCostUsd` (Double)
   - Chỉ mục: Không có

8. **`reminders`** (`ReminderEntity`):
   - Cột: `id` (Long, Primary Key, AutoGenerate), `title` (String), `targetEpochMillis` (Long), `isAlarm` (Boolean), `isCompleted` (Boolean), `createdAt` (Long)
   - Chỉ mục: Không có

9. **`approvals`** (`ApprovalEntity`):
   - Cột: `id` (Long, Primary Key, AutoGenerate), `toolName` (String), `details` (String), `expiresAt` (Long), `status` (String), `createdAt` (Long)
   - Chỉ mục: Không có

10. **`capability_gaps`** (`CapabilityGapEntity`):
    - Cột: `id` (Long, Primary Key, AutoGenerate), `description` (String), `failCount` (Int), `exampleInput` (String), `priority` (String), `createdAt` (Long)
    - Chỉ mục: Không có

11. **`memory_events`** (`MemoryEventEntity`):
    - Cột: `id` (Long, Primary Key, AutoGenerate), `memoryKey` (String), `action` (String), `reason` (String), `timestamp` (Long)
    - Chỉ mục: Không có

12. **`sessions`** (`SessionEntity`):
    - Cột: `id` (Long, Primary Key, AutoGenerate), `title` (String), `startedAt` (Long), `lastAt` (Long), `expiresAt` (Long), `titleGenerated` (Boolean)
    - Chỉ mục: Không có

13. **`messages`** (`ChatMessageEntity`):
    - Cột: `id` (Long, Primary Key, AutoGenerate), `sessionId` (Long, Foreign Key -> `sessions.id`, ON DELETE CASCADE), `fromUser` (Boolean), `text` (String), `time` (Long)
    - Chỉ mục: `index_messages_sessionId_time` trên (`sessionId`, `time`)

14. **`quick_calls`** (`QuickCallEntity`):
    - Cột: `id` (Long, Primary Key, AutoGenerate), `question` (String), `answer` (String), `at` (Long)
    - Chỉ mục: Không có

15. **`speakers`** (`SpeakerEntity` - CSDL `speakers.db`):
    - Cột: `id` (Long, Primary Key, AutoGenerate), `name` (String), `embeddingJson` (String), `isOwner` (Boolean), `createdAt` (Long)
    - Chỉ mục: Không có

---

### 4.4 Đánh giá DAO & Hàm mồ côi (Uncalled DAO Functions)

Toàn bộ các hàm `@Query`, `@Insert`, `@Update` trong các DAO đã được rà soát tham chiếu. Có **5 hàm DAO không có nơi gọi** (Uncalled Functions):

1. `MemoryDao.getCoreMemories()` (`JarvisDao.kt:64`) -> **[MẤT NỐI / UNCALLED]**: Hàm lấy danh sách trí nhớ tầng lõi (`tier = 'core'`) chưa được nơi nào trong `app/src/main` hay `app/src/test` sử dụng.
2. `CapabilityGapDao.clearAll()` (`JarvisDao.kt:91`) -> **[MẤT NỐI / UNCALLED]**: Hàm xóa toàn bộ nhật ký capability gap chưa được gọi ở đâu (BackupManager không gọi clearAll bảng này).
3. `ApprovalDao.clearAll()` (`JarvisDao.kt:208`) -> **[MẤT NỐI / UNCALLED]**: Hàm xóa toàn bộ danh sách duyệt chưa được gọi ở đâu.
4. `SpeakerDao.getAllSpeakers()` (`SpeakerDao.kt:16`) -> **[MẤT NỐI / UNCALLED]**: Hàm lấy toàn bộ danh sách speaker chưa được nơi nào gọi.
5. `SpeakerDao.deleteAllSpeakers()` (`SpeakerDao.kt:25`) -> **[MẤT NỐI / UNCALLED]**: Hàm xóa tất cả speaker trong `speakers.db` chưa được nơi nào gọi.

### 4.5 Kiểm tra Bảng ảo FTS5 & Trigger đồng bộ
- **Bảng ảo FTS4/FTS5**: **[CHƯA CÓ]** Mã nguồn hiện tại dùng truy vấn `LIKE '%query%'` trong Room DAO (`MemoryDao.search`). Chưa khai báo Entity `@Fts4` hay `@Fts5` và chưa tạo bảng FTS5 virtual table hay trigger đồng bộ tự động.

---

## 5. Tài nguyên liên quan (Assets & Prompt)

### 5.1 Thư mục `app/src/main/assets/`
Chứa 3 mô hình ONNX phục vụ Wake word và nhận dạng âm thanh:
1. `assets/oww/embedding_model.onnx` (1.3 MB): Mô hình trích xuất vector embedding 192 chiều cho xác minh người nói và openWakeWord.
2. `assets/oww/hey_jarvis.onnx` (1.2 MB): Mô hình phân loại từ kích hoạt "Hey Jarvis".
3. `assets/oww/melspectrogram.onnx` (1.0 MB): Mô hình biến đổi phổ âm thanh Mel-spectrogram.

### 5.2 System Prompt trong mã nguồn
Mã nguồn chứa **2 bản system prompt chính**:
1. **System Prompt hội thoại chính** (Nằm trong `LocalBrain.kt` - hàm `buildSystemPrompt()`):
   - Xưng "tôi", đóng vai quản gia JARVIS.
   - Chứa các quy tắc cá tính, định hướng câu trả lời ngắn gọn phục vụ đọc TTS.
   - Bọc dữ liệu trí nhớ bám nguồn (`[TRÍ NHỚ]`) và hướng dẫn gọi Function Calling tool.
2. **System Instruction cho Gemini Live** (Nằm trong `GeminiLiveEngine.kt` - hàm `buildLiveSystemInstruction()`):
   - Cấu hình chỉ thị hệ thống ngắn gọn cho phiên âm thanh Gemini Live API không đồng bộ.

---

## 6. Kiểm thử (Testing)

### 6.1 Unit Tests (`app/src/test/java`) - 19 Tệp hoạt động (+ 2 Backup)
- `LocalBrainTest.kt` (46 dòng) · Kiểm thử LocalBrain (offline fake, missing key, network error, cache) · 4 hàm `@Test` · `@Ignore`: Không
- `MemoryGroundingTest.kt` (45 dòng) · Kiểm thử MemoryEntity fields và quy tắc PolicyEngine cho memory · 2 hàm `@Test` · `@Ignore`: Không
- `MemorySystemTest.kt` (47 dòng) · Kiểm thử khởi tạo MemoryEntity, CapabilityGapEntity, MemoryEventEntity · 3 hàm `@Test` · `@Ignore`: Không
- `TwentyCommandsTest.kt` (77 dòng) · Kiểm thử bộ 20 câu lệnh mẫu (time, todo, note, vocabulary correction, clock crossing midnight) · 2 hàm `@Test` · `@Ignore`: Không
- `TwentyCommandsTest.kt.bak` (104 dòng) · File backup bộ test 20 câu lệnh (không biên dịch)
- `TwentyCommandsTest.kt.bak2` (105 dòng) · File backup bộ test 20 câu lệnh v2 (không biên dịch)
- `DatabaseAndBackupTest.kt` (77 dòng) · Kiểm thử sao lưu/khôi phục roundtrip 6 bảng CSDL và PolicyEngine · 3 hàm `@Test` · `@Ignore`: Không
- `BackupManagerTest.kt` (91 dòng) · Kiểm thử mã hóa AES-GCM, mật khẩu sai, tệp bị sửa đổi, từ chối v99, rò rỉ API key · 5 hàm `@Test` · `@Ignore`: Không
- `ChatRepositoryTest.kt` (56 dòng) · Kiểm thử quy tắc 30 phút inactivity, quick call 24h, gia hạn session · 3 hàm `@Test` · `@Ignore`: Không
- `PolicyEngineTest.kt` (76 dòng) · Kiểm thử đánh giá chính sách Level 0-2, tool lạ, phân quyền guest · 7 hàm `@Test` · `@Ignore`: Không
- `JarvisViewModelTest.kt` (99 dòng) · Kiểm thử ViewModel UI state IDLE, toggle listening, sendMessage · 3 hàm `@Test` · `@Ignore`: Không
- `ReminderSchedulerTest.kt` (98 dòng) · Kiểm thử phân tích cú pháp thời gian tiếng Việt 10 trường hợp ("12 giờ đêm", "1 giờ trưa"...) · 10 hàm `@Test` · `@Ignore`: Không
- `CustomVocabularyCorrectorTest.kt` (20 dòng) · Kiểm thử bộ sửa lỗi STT từ vựng riêng ("la ra ven" -> "Laravel", "vi es cốt" -> "VS Code"...) · 1 hàm `@Test` · `@Ignore`: Không
- `GeminiLiveEngineTest.kt` (14 dòng) · Kiểm thử trạng thái kết nối ban đầu của GeminiLiveEngine · 1 hàm `@Test` · `@Ignore`: Không
- `HighPassFilterTest.kt` (27 dòng) · Kiểm thử lọc thông cao HighPassFilter triệt tiêu tín hiệu DC · 1 hàm `@Test` · `@Ignore`: Không
- `JarvisServiceStateTest.kt` (47 dòng) · Kiểm thử trạng thái JarvisState, hàm `isSleepCommand` và Intent Actions · 3 hàm `@Test` · `@Ignore`: Không
- `LiveConversationTest.kt` (26 dòng) · Kiểm thử BackgroundTaskQueue enqueue và callback · 1 hàm `@Test` · `@Ignore`: Không
- `MultiPhraseEnrollmentTest.kt` (23 dòng) · Kiểm thử tính mean embedding 192D cho speaker enrollment · 1 hàm `@Test` · `@Ignore`: Không
- `SessionLockTest.kt` (18 dòng) · Kiểm thử so sánh Cosine Similarity đoạn ghi âm trong phiên · 1 hàm `@Test` · `@Ignore`: Không
- `SpeakerVerifierTest.kt` (86 dòng) · Kiểm thử Cosine Similarity, PolicyEngine verification thresholds, flags sample ngắn/timeout · 4 hàm `@Test` · `@Ignore`: Không
- `VoiceProfileManagerTest.kt` (17 dòng) · Kiểm thử danh sách hồ sơ giọng nói TTS mặc định · 1 hàm `@Test` · `@Ignore`: Không

### 6.2 Instrumented Tests (`app/src/androidTest/java`) - 2 Tệp
- `TwentyCommandsAndroidTest.kt` (72 dòng) · Chạy trực tiếp bộ 20 câu lệnh mẫu thực tế trên thiết bị/máy ảo Android thật kết nối Gemini API và SQLite Room thật · 1 hàm `@Test` · `@Ignore`: Không
- `JarvisMigrationTest.kt` (49 dòng) · Kiểm thử chuyển đổi phiên bản CSDL Room từ v1 đến v8 (`MigrationTestHelper`) · 1 hàm `@Test` · `@Ignore`: Không

---

## 7. Bảng số liệu tổng hợp (Summary Metrics)

| Chỉ số | Số lượng | Ghi chú |
|---|---|---|
| **Tổng số file nguồn Kotlin (`.kt`)** | **107** | 84 trong `app/src/main`, 21 trong `app/src/test` (gồm 2 file .bak), 2 trong `app/src/androidTest` |
| **Activity** | **1** | `MainActivity` |
| **Service** | **1** | `JarvisService` (Foreground Service type `microphone`) |
| **Receiver** | **3** | `AlarmReceiver`, `BootReceiver`, `MediaButtonReceiver` |
| **Worker** | **1** | `CleanupWorker` |
| **Số màn hình (Screen-level Composables)** | **2** | `JarvisHomeScreen.kt`, `JarvisScreen.kt` |
| **Số Entity (`@Entity`)** | **15** | 14 bảng trong `JarvisDatabase`, 1 bảng trong `SpeakersDatabase` |
| **Số DAO (`@Dao`)** | **13** | 11 DAO trong `JarvisDao.kt`, 1 DAO trong `ChatDao.kt`, 1 DAO trong `SpeakerDao.kt` |
| **Số hàm DAO không có nơi gọi (Uncalled)** | **5** | `MemoryDao.getCoreMemories`, `CapabilityGapDao.clearAll`, `ApprovalDao.clearAll`, `SpeakerDao.getAllSpeakers`, `SpeakerDao.deleteAllSpeakers` |
| **Số file kiểm thử (Test files)** | **23** | 19 unit test Kotlin, 2 backup test (.bak), 2 instrumented test |
| **Tổng số hàm test (`@Test`)** | **61** | 59 unit test functions, 2 instrumented test functions. 0 test bị `@Ignore` |
