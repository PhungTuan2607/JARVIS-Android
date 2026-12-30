# Technical Debt & Architecture Notes (JARVIS Mobile)

Cập nhật sau đợt audit ngày 2026-12-31.

## Đã hoàn thành trong đợt nâng cấp 2026-12-31 (v2)
- Bật `exportSchema = true` cho `SpeakersDatabase` và đồng bộ trạng thái `F-010`, `F-012`, `F-014` trong `AUDIT_REPORT.md`.
- Tách nhóm module đầu tiên từ `ToolExecutor.kt` sang `app/src/main/java/com/jarvis/mobile/tools/handlers/` (`WeatherToolHandler`, `DurationToolUtils`, `ToolArgsSupport`), giảm ~187 dòng trong `ToolExecutor.kt`.
- Thêm nút nhanh **NÓI NGAY / DỪNG NÓI** ở vùng ngón cái (đáy màn hình) trên `JarvisHomeScreen.kt`.
- Bổ sung 3 bộ unit test cho `tools/handlers/` và thêm workflow GitHub Actions `.github/workflows/ci.yml` chạy `testDebugUnitTest`.

## Đã hoàn thành trong đợt audit 2026-12-31
- Hỗ trợ 2 Face ID độc lập (`ownerId = 1` và `2`) với model chính hãng **Qualcomm AI Hub MobileFaceNet** đóng gói sẵn tại `app/src/main/assets/models/face_embedding.onnx` (`4.12 MB`, `ir_version: 10`, `opset: 21`).
- Vá lỗi bypass số thẻ tín dụng trong `SensitiveDataFilter.kt` + thêm `SensitiveDataFilterTest.kt`.
- Vá lỗi nuốt ngoại lệ lưu passphrase trong `DatabasePassphraseManager.kt`.
- Thêm `res/xml/network_security_config.xml` (chặn cleartext HTTP) và gắn vào `AndroidManifest.xml`.
- Sửa `WorkflowReceiver.speakResult()` chờ TTS hoàn tất (bounded 10s) trước khi `pendingResult.finish()`.
- Chuyển `ACTION_BATTERY_CHANGED` sang đăng ký động trong `JarvisApplication.onCreate()` (chuẩn Android 8+).
- Đồng bộ 5 unit test (`NotificationSpeechFormatterTest`, `AlarmReceiverTest`).
- Xóa dependency trùng `okhttp:4.12.0` trong `app/build.gradle.kts`, bổ sung `.gitignore`, dọn file backup/staging trong `app/src/main/assets/oww/`.

## Nợ kỹ thuật dài hạn (chưa refactor trong đợt hotfix)
1. **14 cặp phụ thuộc vòng (Circular Dependencies):**
   - `brain <-> core`, `brain <-> voice`, `core <-> domain`
   - `data <-> domain`, `data <-> work`
   - `domain <-> engine`, `domain <-> tools`, `domain <-> voice`
   - `engine <-> voice`, `overlay <-> voice`, `receiver <-> voice`, `service <-> voice`
   - `tools <-> voice`, `tools <-> work`
   - *Định hướng:* đưa interface/contract về `domain` và dùng DI (Hilt/Koin) để đảo ngược phụ thuộc.
2. **4 God Classes cần tách nhỏ:**
   - `tools/ToolExecutor.kt` (~4.6k dòng)
   - `voice/service/JarvisService.kt` (~3.2k dòng)
   - `brain/LocalBrain.kt` (~2.9k dòng)
   - `presentation/HomeViewModel.kt` (~2.3k dòng)
3. **Dung lượng assets giọng nói:**
   - `ecapa.onnx` (~79.6 MB) và `campp.onnx` (~27.0 MB) hiện đóng gói thẳng trong APK; cân nhắc chuyển sang tải theo yêu cầu (on-demand download).
4. **Hợp nhất điều phối voice:**
   - `VoiceManager` vẫn được tham chiếu ở `HomeViewModel.kt:496` song song với `JarvisService`.
5. **Tối ưu UX nút Wake Word:**
   - Đưa nút kích hoạt giọng nói xuống thumb-zone (1/3 dưới màn hình).
6. **Xác thực sinh trắc học & credentials:**
   - `GEMINI_API_KEY` / `TAVILY_API_KEY` vẫn nhúng vào `BuildConfig` ở bản `debug` (`release` để rỗng).
   - Duy trì `BiometricPrompt` phần cứng (Class 3) cho các thao tác nhạy cảm.
