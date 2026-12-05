# MASVS Security Audit (Deep)

**Phạm vi:** tổng hợp các findings F-001–F-014 từ AUDIT_REPORT.md và audit tĩnh MASVS-PRIVACY hiện tại. Không chạy kiểm thử động trên APK/thiết bị. Các con số là số kết quả được ghi nhận trong báo cáo này, không phải số lượng toàn bộ control MASVS.

**Quy ước tổng hợp:** F-008/F-009 mức Cao được tính FAIL; mức Trung bình được tính WARN; F-013 được tính PASS vì không phát hiện WebView/deep link trong phạm vi rà soát. Với AUTH và CRYPTO, master report hiện không gắn F-ID nên 0 nghĩa là chưa có finding được ghi nhận tại đây, không phải chứng nhận đạt. Các findings mới trong lần này được đánh số tiếp từ F-015.

## Tổng hợp theo category

| Category | PASS | WARN | FAIL | Findings mới |
|----------|------|------|------|--------------|
| STORAGE | 0 | 1 | 1 | 0 |
| NETWORK | 0 | 1 | 1 | 0 |
| PLATFORM | 1 | 1 | 0 | 0 |
| CRYPTO | 0 | 0 | 0 | 0 |
| AUTH | 0 | 0 | 0 | 0 |
| CODE | 0 | 1 | 0 | 0 |
| RESILIENCE | 0 | 1 | 0 | 0 |
| PRIVACY | 2 | 5 | 1 | 6 |

### Cơ sở các kết quả đã có

- **STORAGE:** F-008 là API key được đóng vào BuildConfig của debug; F-014 là speakers.db không mã hóa toàn database.
- **NETWORK:** F-009 đặt Gemini Live API key trong URL query; F-010 chưa có network security config/pinning.
- **PLATFORM:** F-011 là exported components cần rà soát; F-013 không phát hiện WebView hoặc deep link trong phạm vi kiểm tra.
- **CODE / RESILIENCE:** F-012 tắt minification cho release.
- **PRIVACY:** hai PASS là transcript trong database SQLCipher có retention và không thấy SDK analytics/crash-reporting trực tiếp; năm WARN và một FAIL được mô tả ở F-015–F-020.

Các F-ID hiện có được ghi trong AUDIT_REPORT.md. Nếu một finding liên quan nhiều category, bảng này phân loại theo category chính để tránh đếm lặp.

## Kiểm tra privacy đã PASS

| Hạng mục | Kết quả | Bằng chứng |
|---|---|---|
| Transcript cục bộ | PASS — Chat message nằm trong database chính dùng SQLCipher. Session đặt hạn 30 ngày; cleanup worker chạy theo lịch 24 giờ. Quick call được dọn sau 24 giờ. | app/src/main/java/com/jarvis/mobile/data/local/entity/ChatMessageEntity.kt:27; app/src/main/java/com/jarvis/mobile/data/local/JarvisDatabase.kt:198; app/src/main/java/com/jarvis/mobile/data/repository/ChatRepository.kt:24; app/src/main/java/com/jarvis/mobile/data/repository/ChatRepository.kt:56; app/src/main/java/com/jarvis/mobile/MainActivity.kt:139; app/src/main/java/com/jarvis/mobile/work/CleanupWorker.kt:23 |
| Analytics/crash SDK | PASS — Không tìm thấy dependency trực tiếp Firebase Analytics, Crashlytics, Sentry hoặc SDK tương tự trong cấu hình dependency đã rà soát. Đây không phải kết luận về telemetry của mọi dependency bắc cầu. | app/build.gradle.kts:173; app/build.gradle.kts:217 |
| Raw audio trên filesystem | Không thấy luồng ghi raw audio ra file hoặc log nội dung audio trong mã nguồn đã rà soát. Audio vẫn được giữ tạm trong RAM và chuyển ra ngoài ở các luồng nêu tại F-016/F-017. | app/src/main/java/com/jarvis/mobile/voice/audio/AudioPipeline.kt:153; app/src/main/java/com/jarvis/mobile/voice/audio/AudioPipeline.kt:171 |

## Findings bổ sung (F-015 trở đi)

| ID | Category | Mức độ | PASS/WARN/FAIL | Bằng chứng | Đề xuất |
|---|---|---|---|---|---|
| F-015 | PRIVACY | Cao | FAIL | LocalBrain ghép lịch sử chat và câu hỏi hiện tại vào contents; system instruction ghép memory và vocabulary rồi gửi trong request Gemini. Không thấy redaction ở đường gửi này. Mô tả Live Mode chỉ nói đến WebSocket API, không thấy disclosure/consent cụ thể về việc gửi audio hoặc hội thoại tới Gemini. Bằng chứng: app/src/main/java/com/jarvis/mobile/brain/LocalBrain.kt:346; app/src/main/java/com/jarvis/mobile/brain/LocalBrain.kt:352; app/src/main/java/com/jarvis/mobile/brain/LocalBrain.kt:354; app/src/main/java/com/jarvis/mobile/brain/LocalBrain.kt:586; app/src/main/java/com/jarvis/mobile/brain/LocalBrain.kt:597; app/src/main/java/com/jarvis/mobile/ui/home/Panels.kt:168 | Thông báo trước lần gửi đầu tiên, cho phép tắt xử lý cloud, giảm context gửi đi và redact dữ liệu nhạy cảm trong câu hỏi, lịch sử, memory và vocabulary. Cần coi store=false là một cấu hình request, không phải thay thế cho consent hoặc data minimization. |
| F-016 | PRIVACY | Trung bình | WARN | AndroidSpeechToText dùng SpeechRecognizer mặc định và gọi startListening; không chỉ định on-device recognizer. Android ghi rõ triển khai SpeechRecognizer có khả năng stream audio tới server từ xa; source không cho biết chính xác provider nào sẽ xử lý. Bằng chứng: app/src/main/java/com/jarvis/mobile/voice/stt/AndroidSpeechToText.kt:41; app/src/main/java/com/jarvis/mobile/voice/stt/AndroidSpeechToText.kt:45; app/src/main/java/com/jarvis/mobile/voice/stt/AndroidSpeechToText.kt:57 | Ưu tiên SpeechRecognizer on-device khi thiết bị hỗ trợ hoặc cung cấp lựa chọn rõ ràng; thông báo cho user rằng dịch vụ nhận dạng hệ thống có thể gửi audio ra ngoài. Tham chiếu: https://developer.android.com/reference/android/speech/SpeechRecognizer |
| F-017 | PRIVACY | Thấp | WARN | PCM pre-roll được giữ trong bộ nhớ tối đa 2,5 giây; SharedFlow có thêm buffer 64 chunk. stop() dừng ghi nhưng không xóa preRollQueue; release() mới clear queue. Đây là dữ liệu tạm trong RAM, không phải lưu trữ audio dài hạn. Bằng chứng: app/src/main/java/com/jarvis/mobile/voice/audio/AudioPipeline.kt:59; app/src/main/java/com/jarvis/mobile/voice/audio/AudioPipeline.kt:79; app/src/main/java/com/jarvis/mobile/voice/audio/AudioPipeline.kt:171; app/src/main/java/com/jarvis/mobile/voice/audio/AudioPipeline.kt:240; app/src/main/java/com/jarvis/mobile/voice/audio/AudioPipeline.kt:257 | Clear queue ngay khi stop capture; cân nhắc ghi đè buffer PCM sau khi xử lý nếu yêu cầu threat model cần hạn chế dữ liệu còn trong heap. |
| F-018 | PRIVACY | Trung bình | WARN | SpeakerCipher mã hóa embedding AES-GCM bằng Android Keystore, nhưng SpeakersDatabase tạo Room database speakers.db thông thường. Các trường name, preprocessingConfig, isOwner và createdAt là metadata không nằm trong embedding ciphertext. Luồng enrollment trong HomeViewModel hiện còn TODO; chưa thấy consent UI. Bằng chứng: app/src/main/java/com/jarvis/mobile/data/security/SpeakerCipher.kt:21; app/src/main/java/com/jarvis/mobile/data/security/SpeakerCipher.kt:45; app/src/main/java/com/jarvis/mobile/data/local/entity/SpeakerEntity.kt:13; app/src/main/java/com/jarvis/mobile/data/local/entity/SpeakerEntity.kt:14; app/src/main/java/com/jarvis/mobile/data/local/entity/SpeakerEntity.kt:15; app/src/main/java/com/jarvis/mobile/data/local/entity/SpeakerEntity.kt:16; app/src/main/java/com/jarvis/mobile/data/local/entity/SpeakerEntity.kt:17; app/src/main/java/com/jarvis/mobile/data/local/SpeakersDatabase.kt:27; app/src/main/java/com/jarvis/mobile/presentation/HomeViewModel.kt:440 | Yêu cầu opt-in rõ ràng trước khi thu voiceprint; mã hóa metadata hoặc mã hóa toàn speakers.db; giải thích retention và hỗ trợ thu hồi consent/xóa mẫu. |
| F-019 | PRIVACY | Trung bình | WARN | Manifest khai báo cả SCHEDULE_EXACT_ALARM và USE_EXACT_ALARM. MainActivity xin RECORD_AUDIO, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION và POST_NOTIFICATIONS ngay lúc khởi động; callback kết quả quyền không xử lý grant/deny. Bằng chứng: app/src/main/AndroidManifest.xml:10; app/src/main/AndroidManifest.xml:11; app/src/main/java/com/jarvis/mobile/MainActivity.kt:38; app/src/main/java/com/jarvis/mobile/MainActivity.kt:57; app/src/main/java/com/jarvis/mobile/MainActivity.kt:147; app/src/main/java/com/jarvis/mobile/MainActivity.kt:149; app/src/main/java/com/jarvis/mobile/MainActivity.kt:150; app/src/main/java/com/jarvis/mobile/MainActivity.kt:151; app/src/main/java/com/jarvis/mobile/MainActivity.kt:153 | Chỉ xin quyền khi user mở tính năng cần nó; xử lý từng kết quả từ chối; chỉ khai báo một quyền exact alarm phù hợp. Android hướng dẫn khai báo một trong hai quyền exact alarm: https://developer.android.com/develop/background-work/services/alarms |
| F-020 | PRIVACY | Trung bình | WARN | UI có xóa session, memory và owner voiceprint. Khi xóa memory, repository ghi memoryKey vào MemoryEventEntity rồi mới xóa memory; do đó dấu vết định danh vẫn còn trong event log. Không thấy thao tác xóa toàn bộ dữ liệu trong UI. Bằng chứng: app/src/main/java/com/jarvis/mobile/data/repository/ChatRepository.kt:293; app/src/main/java/com/jarvis/mobile/data/repository/ChatRepository.kt:296; app/src/main/java/com/jarvis/mobile/data/repository/ChatRepository.kt:301; app/src/main/java/com/jarvis/mobile/presentation/HomeViewModel.kt:610; app/src/main/java/com/jarvis/mobile/presentation/HomeViewModel.kt:663; app/src/main/java/com/jarvis/mobile/ui/home/LogPanel.kt:182; app/src/main/java/com/jarvis/mobile/ui/home/LogPanel.kt:475; app/src/main/java/com/jarvis/mobile/ui/home/LogPanel.kt:554 | Thêm thao tác xóa toàn bộ dữ liệu bao phủ transcript, memory, memory event log, quick call và voiceprint. Khi xóa memory, không lưu key có thể nhận diện hoặc xóa/ẩn danh event liên quan. |

## Danh sách quyền trong AndroidManifest.xml

| Dòng | Quyền | Mục đích/đánh giá |
|---|---|---|
| 4 | INTERNET | Cần cho Gemini và các chức năng mạng. |
| 5 | RECORD_AUDIO | Cần cho wake word, STT và Live Mode; nên xin đúng lúc tính năng được bật. |
| 6 | POST_NOTIFICATIONS | Dùng cho thông báo foreground service/reminder trên Android 13+. |
| 7 | FOREGROUND_SERVICE | Cần cho dịch vụ chạy foreground. |
| 8 | FOREGROUND_SERVICE_MICROPHONE | Cần nếu foreground service tiếp tục dùng microphone. |
| 9 | VIBRATE | Haptic; giữ nếu UI/notification thực sự rung. |
| 10 | SCHEDULE_EXACT_ALARM | Dùng cho nhắc giờ chính xác; chọn quyền này hoặc USE_EXACT_ALARM. |
| 11 | USE_EXACT_ALARM | Trùng capability với SCHEDULE_EXACT_ALARM; bỏ một quyền sau khi xác định use case/chính sách phân phối. |
| 12 | com.android.alarm.permission.SET_ALARM | Dùng khi gửi ACTION_SET_ALARM tới ứng dụng alarm. |
| 13 | ACCESS_FINE_LOCATION | Chỉ cần nếu tính năng thực sự cần vị trí chính xác. |
| 14 | ACCESS_COARSE_LOCATION | Vị trí gần đúng; ưu tiên mức này nếu đáp ứng đủ chức năng. |
| 15 | RECEIVE_BOOT_COMPLETED | Cần nếu app khôi phục reminder sau khi thiết bị khởi động. |

Bằng chứng: app/src/main/AndroidManifest.xml:4; app/src/main/AndroidManifest.xml:5; app/src/main/AndroidManifest.xml:6; app/src/main/AndroidManifest.xml:7; app/src/main/AndroidManifest.xml:8; app/src/main/AndroidManifest.xml:9; app/src/main/AndroidManifest.xml:10; app/src/main/AndroidManifest.xml:11; app/src/main/AndroidManifest.xml:12; app/src/main/AndroidManifest.xml:13; app/src/main/AndroidManifest.xml:14; app/src/main/AndroidManifest.xml:15.

## Tham chiếu chuẩn

- MASVS-PRIVACY gồm giảm thiểu dữ liệu/quyền truy cập, minh bạch cách dùng dữ liệu và user control: https://mas.owasp.org/MASVS/12-MASVS-PRIVACY/
- MASVS-PRIVACY-4 yêu cầu cơ chế quản lý, sửa, xóa dữ liệu và thay đổi consent: https://mas.owasp.org/MASVS/controls/MASVS-PRIVACY-4/
- Các kết luận về dịch vụ speech recognition và exact alarm cần được xác minh lại theo phiên bản Android/provider thực tế trên thiết bị mục tiêu.



