# Báo cáo audit nhanh

Phạm vi: `app/src/main/java/com/jarvis/mobile/`, Android manifest và cấu hình build. Đây là đánh giá tĩnh từ mã nguồn; chưa xác minh APK đã build hoặc hành vi trên thiết bị. Các phát hiện dưới đây do Codex ghi nhận. Không có kết quả NightOwl được cung cấp trong phiên này.

## Findings Summary

| ID | Vấn đề | Mức độ | Nguồn (Codex/NightOwl) | Trạng thái (cập nhật 2027-01-01) |
|----|--------|--------|------------------------|----------------------------------|
| F-001 | `AssistantState` không có tham chiếu, có khả năng là dead code | Thấp | Codex | **Đã xử lý** — không còn file/tham chiếu trong `app/src` |
| F-002 | `AudioRecordWakeWordDetector` không được factory/service khởi tạo | Thấp | Codex | **Đã xử lý** — đã xóa khỏi `app/src` |
| F-003 | `VoiceConfig` chỉ được khai báo, không thấy sử dụng | Thấp | Codex | **Đã xử lý** — không còn class `VoiceConfig` |
| F-004 | Logic tính RMS bị lặp ở ba vị trí | Thấp | Codex | **Đã xử lý phần chính** — đã tách `AudioUtils.computeRms` (chỉ còn vài chỗ nội bộ trong `OpenWakeWordDetector`, `ReplaySpoofDetector`) |
| F-005 | Có hai abstraction STT với API chồng lấn | Trung bình | Codex | **Đã xử lý** — đã bỏ `SpeechToTextEngine.kt`, còn `SttEngine.kt` + `ServiceSttEngine.kt` |
| F-006 | `VoiceManager` và `JarvisService` cùng điều phối STT/TTS | Cao | Codex | **Đã xử lý trong `HomeViewModel`** — bỏ tham chiếu `VoiceManager` khỏi `HomeViewModel.kt`, fallback gọi trực tiếp `SttEngine`/`TextToSpeechEngine` |
| F-007 | `VoiceState/VoiceStatus` và `JarvisState` cùng biểu diễn trạng thái voice | Cao | Codex | **Đã xử lý trong `HomeViewModel`** — UI phát thẳng `JarvisState` làm nguồn trạng thái duy nhất (`VoiceManager.kt` chỉ còn lại cho unit test legacy) |
| F-008 | Gemini API key được đưa vào `BuildConfig` của debug APK | Cao | Codex | **Đã thêm contract `ApiCredentialProvider`** — `release` để rỗng `""`; `debug` đọc từ `local.properties` qua `BuildConfigApiCredentialProvider` |
| F-009 | Gemini Live đặt API key trong URL WebSocket | Cao | Codex | **Đã xử lý** — chuyển sang header `X-Goog-Api-Key` và mask `[REDACTED]` khi log lỗi |
| F-010 | Chưa có cấu hình network security rõ ràng hoặc certificate pinning | Trung bình | Codex | **Đã xử lý** — chặn cleartext HTTP và bổ sung template `<pin-set>` (kèm `expiration` & backup pin) trong `network_security_config.xml` |
| F-011 | Ba component được exported cần rà soát bề mặt nhận intent | Trung bình | Codex | **Đã rà soát** — 9 component `exported="true"` đều đúng mục đích Android; 4 service/provider/alias có permission hệ thống; `BootReceiver`/`BatteryReceiver` kiểm tra chặt `intent.action` |
| F-012 | Release tắt R8 minification; file rules được tham chiếu nhưng không có trong workspace | Trung bình | Codex | **Đã xử lý** — release bật R8/shrinkResources và có `app/proguard-rules.pro` |
| F-013 | Không phát hiện WebView hoặc deep link trong mã nguồn đã quét | Thông tin | Codex | Đã ghi nhận; không phải lỗ hổng |
| F-014 | Cơ sở dữ liệu `speakers.db` không cấu hình SQLCipher | Trung bình | Codex | **Đã xử lý & nâng cấp 16 KB** — mã hóa toàn DB bằng `net.zetetic:sqlcipher-android:4.22.0@aar` (`SupportOpenHelperFactory`) và bật `exportSchema = true` |

## Chi tiết từng vấn đề

### [F-001] `AssistantState` có khả năng là dead code
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `app/src/main/java/com/jarvis/mobile/domain/model/AssistantState.kt:3-5`; chỉ thấy khai báo trong phạm vi quét.
- **Đề xuất:** Xác nhận không có consumer ở source set/generated code rồi xóa class nếu không cần.
- **Prompt sửa lỗi cho Codex:** “Xác minh toàn dự án không dùng `AssistantState`; nếu đúng, xóa định nghĩa và cập nhật mọi tham chiếu còn sót. Chạy kiểm tra build phù hợp.”

### [F-002] `AudioRecordWakeWordDetector` không được sử dụng
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `app/src/main/java/com/jarvis/mobile/voice/wakeword/AudioRecordWakeWordDetector.kt:16-19`; factory tại `OpenWakeWordDetector.kt:198-211` chọn Porcupine/OpenWakeWord.
- **Đề xuất:** Xác nhận đây không phải fallback dự kiến; nếu không dùng, xóa class và các helper riêng.
- **Prompt sửa lỗi cho Codex:** “Kiểm tra mọi cấu hình có thể khởi tạo `AudioRecordWakeWordDetector`; nếu không, xóa dead code an toàn và cập nhật test/tài liệu liên quan.”

### [F-003] `VoiceConfig` không có consumer thấy được
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `app/src/main/java/com/jarvis/mobile/voice/model/VoiceModels.kt:20-24`.
- **Đề xuất:** Tìm kiếm toàn source set và generated references; xóa nếu không dùng.
- **Prompt sửa lỗi cho Codex:** “Xác minh `VoiceConfig` không được sử dụng trong dự án; nếu đúng, xóa class và kiểm tra compile.”

### [F-004] Hàm tính RMS bị lặp
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `voice/audio/AudioPipeline.kt:187-197`, `voice/wakeword/ClapDetector.kt:108-115`, `voice/wakeword/AudioRecordWakeWordDetector.kt:64-71`.
- **Đề xuất:** Tách helper nội bộ dùng chung nếu các định dạng đầu vào/ngưỡng tương thích.
- **Prompt sửa lỗi cho Codex:** “Trích xuất phép tính RMS trùng lặp thành helper dùng chung, giữ nguyên cách chuyển PCM và hành vi hiện tại; bổ sung/cập nhật test liên quan.”

### [F-005] Hai abstraction STT có API chồng lấn
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `voice/stt/SpeechToTextEngine.kt:3-17`, `voice/stt/SttEngine.kt:8-41`, adapter `voice/stt/ServiceSttEngine.kt:19-23`.
- **Đề xuất:** Làm rõ ranh giới giữa STT foreground và service, hoặc hợp nhất API để giảm callback/operation trùng nhau.
- **Prompt sửa lỗi cho Codex:** “Rà soát hai interface STT và adapter; đề xuất rồi triển khai một API thống nhất mà không thay đổi hành vi nhận dạng hoặc vòng đời microphone.”

### [F-006] Hai luồng điều phối voice song song
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `voice/VoiceManager.kt:9-15`, `voice/service/JarvisService.kt:71` và `presentation/HomeViewModel.kt:249-265`.
- **Đề xuất:** Xác định một owner duy nhất cho microphone/STT/TTS; kiểm tra cạnh tranh tài nguyên và cập nhật UI.
- **Prompt sửa lỗi cho Codex:** “Phân tích runtime ownership của VoiceManager và JarvisService; hợp nhất điều phối để chỉ một luồng điều khiển mic/TTS, giữ nguyên các tính năng và cập nhật test.”

### [F-007] Các model trạng thái voice song song
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `voice/model/VoiceModels.kt:4-18`, `voice/service/JarvisState.kt:6-41`, `presentation/HomeViewModel.kt:121-126,267-279`.
- **Đề xuất:** Chọn một nguồn state chuẩn; nếu cần `OrbState`, giữ nó là ánh xạ giao diện một chiều.
- **Prompt sửa lỗi cho Codex:** “Chuẩn hóa state voice để UI chỉ nhận một nguồn chuẩn; loại cập nhật cạnh tranh giữa VoiceState và JarvisState, giữ OrbState như presentation mapping nếu cần.”

### [F-008] API key Gemini nằm trong BuildConfig của debug
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `app/build.gradle.kts:21-24,116-125`; key từ local.properties được đóng vào debug build.
- **Đề xuất:** Không phát hành key dài hạn trong APK; cân nhắc backend/proxy hoặc credential có scope và thời hạn ngắn. Release hiện để mặc định rỗng.
- **Prompt sửa lỗi cho Codex:** “Thiết kế và triển khai luồng lấy Gemini credential an toàn không nhúng secret dài hạn trong APK; cập nhật debug/release config và loại key khỏi BuildConfig.”

### [F-009] API key Gemini Live truyền trong query URL
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `voice/live/GeminiLiveEngine.kt:109-114`; WebSocket URL được tạo với `?key=$apiKey`.
- **Đề xuất:** Tránh đưa credential vào URL có thể bị ghi trong diagnostics; ưu tiên credential ngắn hạn hoặc proxy backend.
- **Prompt sửa lỗi cho Codex:** “Thay cách truyền Gemini Live credential trong query URL bằng cơ chế được API hỗ trợ, tránh ghi lộ credential trong log/exception; thêm kiểm thử cấu hình.”

### [F-010] Thiếu cấu hình network security và certificate pinning
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `app/src/main/AndroidManifest.xml:17-24` không khai báo `networkSecurityConfig`; không tìm thấy `network_security_config.xml` hay cấu hình `CertificatePinner`. Endpoint đã tìm thấy dùng HTTPS.
- **Đề xuất:** Khai báo chính sách cleartext tường minh; đánh giá pinning cho endpoint quan trọng cùng kế hoạch xoay pin.
- **Prompt sửa lỗi cho Codex:** “Thêm network security config từ chối cleartext; đánh giá pinning endpoint theo chiến lược hỗ trợ xoay chứng chỉ, và xác minh cấu hình merged manifest.”

### [F-011] Exported components cần kiểm tra intent
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `app/src/main/AndroidManifest.xml:26-35` MainActivity; `:41-47` BootReceiver; `:49-55` MediaButtonReceiver. AlarmReceiver và JarvisService là non-exported tại `:37-39,57-60`.
- **Đề xuất:** Giữ exported chỉ khi cần; kiểm tra receiver không tin dữ liệu intent ngoài dự kiến và giới hạn hành động.
- **Prompt sửa lỗi cho Codex:** “Rà soát các exported components, xác nhận lý do cần export, kiểm tra input/action/permission của receiver và thu hẹp quyền truy cập nếu có thể.”

### [F-012] R8 tắt cho release; rules file không hiện diện
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `app/build.gradle.kts:133-138` đặt `isMinifyEnabled = false` và tham chiếu `proguard-rules.pro`; file `app/proguard-rules.pro` không có trong workspace tại thời điểm audit.
- **Đề xuất:** Xác nhận ý định phát hành; nếu bật minification, thêm keep rules cần thiết và kiểm thử release build.
- **Prompt sửa lỗi cho Codex:** “Đánh giá bật R8 cho release, tạo keep rules tối thiểu cho Room/serialization/native dependencies nếu cần, rồi xác minh release build và chức năng.”

### [F-013] Không phát hiện WebView/deep link
- **Phát hiện bởi:** Codex
- **Bằng chứng:** Không tìm thấy WebView, `addJavascriptInterface`, `ACTION_VIEW`, `intent.data`, `android:scheme` hoặc `android:host` trong `app/src/main`.
- **Đề xuất:** Không cần sửa theo hiện trạng; đánh giá lại nếu thêm WebView hoặc deep link.
- **Prompt sửa lỗi cho Codex:** “Không áp dụng nếu không có WebView/deep link; khi thêm tính năng, rà soát cấu hình WebView và validate URI đầu vào.”

### [F-014] `speakers.db` không mã hóa toàn cơ sở dữ liệu
- **Phát hiện bởi:** Codex
- **Bằng chứng:** `data/local/SpeakersDatabase.kt:27-36` tạo Room DB không dùng SQLCipher; embedding được mã hóa riêng bằng `SpeakerCipher.kt:12-16`.
- **Đề xuất:** Đánh giá dữ liệu/metadata trong DB; nếu nhạy cảm, mã hóa DB hoặc giảm dữ liệu lưu.
- **Prompt sửa lỗi cho Codex:** “Đánh giá các cột của speakers.db; mã hóa toàn DB bằng giải pháp phù hợp hoặc chứng minh chỉ lưu embedding ciphertext và metadata không nhạy cảm.”
