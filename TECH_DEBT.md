# Technical Debt & Architecture Notes (JARVIS Mobile)

Cập nhật sau đợt nâng cấp ngày 2027-01-01.

## Đã hoàn thành trong đợt nâng cấp 2027-01-01 (v3)
- **Tương thích 16 KB page size (Android 15/16+):**
  - Chuyển từ `net.zetetic:android-database-sqlcipher:4.5.4` (deprecated) sang `net.zetetic:sqlcipher-android:4.22.0@aar` + `androidx.sqlite:sqlite-ktx:2.7.0`.
  - Cập nhật `DatabasePassphraseManager.kt`, `JarvisDatabase.kt`, `SpeakersDatabase.kt`, `MemoryWriteAndroidTest.kt`, `JarvisMigrationTest.kt` sang API `net.zetetic.database.sqlcipher.*` (`SupportOpenHelperFactory`, `System.loadLibrary("sqlcipher")`).
  - Nâng cấp `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`, `androidx.graphics:graphics-path:1.1.0`, `androidx.datastore:datastore-preferences:1.3.0`.
- **Nâng cấp Design Token & UI/UX (`2.B`, `2.C`):**
  - Thêm `JarvisTypography` và `JarvisShapes` trong `JarvisTheme.kt`; tăng tương phản `JC.TextDim` (`#7B98B8`) và `JC.IconDim` (`#83A4C7`) trong `HomeColors.kt`.
  - `KeyboardPanel`: nhập đa dòng (`maxLines = 4`), nút **Dừng** khi đang `Thinking`/`Speaking`, nút **Sao chép** & **Đọc lại (TTS)** trên bong bóng trợ lý, tăng vùng chạm xóa ảnh lên `48.dp`.
  - `WakePanel`: tách logic kiểm tra quyền sang `PermissionStatusHelper.kt`, tự làm mới khi `ON_RESUME`, hiển thị bộ đếm `X/6` và tự thu gọn khi đủ quyền.
  - `JarvisHomeScreen`: thay cơ chế tự bật lại mic khi lỗi bằng 2 nút **Thử lại** / **Chế độ Local**; `OwnerSessionBadge` cho phép chạm để xác thực/mở tương tác chủ nhân.
- **Hợp nhất điều phối Voice trong `HomeViewModel` (`3.B` / `F-006`, `F-007`):**
  - Loại bỏ phụ thuộc `VoiceManager`, `VoiceState`, `VoiceStatus` khỏi `HomeViewModel.kt`; fallback controller dùng trực tiếp `SttEngine`/`TextToSpeechEngine` và phát thẳng `JarvisState`.
- **Tách helper bước tiếp theo (`3.C`):**
  - Tách `PermissionStatusHelper.kt` khỏi `WakePanel` composable.
  - Gom việc khởi tạo `SupportOpenHelperFactory` qua `DatabasePassphraseManager.createSupportOpenHelperFactory()` cho cả `JarvisDatabase` và `SpeakersDatabase`.
- **Bảo mật phát hành (`3.E`):**
  - Thêm interface `ApiCredentialProvider` (`core/security/ApiCredentialProvider.kt`) để tách nguồn lấy credential giữa `debug` (`BuildConfig`) và `release` (backend token exchange).
  - Bổ sung template certificate pinning (kèm `expiration` & backup pin) và hướng dẫn xoay pin trong `res/xml/network_security_config.xml`.
- **Đồng bộ tài liệu nút thumb-zone:** Xóa ghi nhận sai về nút nhanh `NÓI NGAY / DỪNG NÓI` trên `JarvisHomeScreen.kt` (đã quyết định bỏ).

## Đã hoàn thành trong đợt nâng cấp 2026-12-31 (v2)
- Bật `exportSchema = true` cho `SpeakersDatabase` và đồng bộ trạng thái `F-010`, `F-012`, `F-014` trong `AUDIT_REPORT.md`.
- Tách nhóm module đầu tiên từ `ToolExecutor.kt` sang `app/src/main/java/com/jarvis/mobile/tools/handlers/` (`WeatherToolHandler`, `DurationToolUtils`, `ToolArgsSupport`), giảm ~187 dòng trong `ToolExecutor.kt`.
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

## Đã hủy / bỏ theo quyết định người dùng
- Nút nhanh vùng ngón cái (`NÓI NGAY / DỪNG NÓI`) trên `JarvisHomeScreen.kt`.
- Hạng mục UI `2.A` (giữ nguyên `IntroScene`, không thêm gợi ý kéo xuống hoặc nhãn dưới 5 nút vệ tinh).
- Tách `ecapa.onnx` (~79.6 MB) và `campp.onnx` (~27.0 MB) sang tải on-demand (`3.A`).
- Thay đổi vòng lặp vẽ `withFrameNanos` (`3.D`).

## Nợ kỹ thuật dài hạn (tiếp tục triển khai từng bước)
1. **14 cặp phụ thuộc vòng (Circular Dependencies):**
   - `brain <-> core`, `brain <-> voice`, `core <-> domain`
   - `data <-> domain`, `data <-> work`
   - `domain <-> engine`, `domain <-> tools`, `domain <-> voice`
   - `engine <-> voice`, `overlay <-> voice`, `receiver <-> voice`, `service <-> voice`
   - `tools <-> voice`, `tools <-> work`
   - *Định hướng:* đưa interface/contract về `domain` và dùng DI (Hilt/Koin) để đảo ngược phụ thuộc.
2. **4 God Classes cần tiếp tục tách nhỏ:**
   - `tools/ToolExecutor.kt` (~4.6k dòng)
   - `voice/service/JarvisService.kt` (~3.2k dòng)
   - `brain/LocalBrain.kt` (~2.9k dòng)
   - `presentation/HomeViewModel.kt` (~2.3k dòng)
3. **Dọn file legacy `VoiceManager`:**
   - `HomeViewModel` đã không còn gọi `VoiceManager`/`VoiceState`/`VoiceStatus`; chỉ còn class `VoiceManager.kt` và `VoiceManagerTest.kt` để giữ tương thích test unit.
4. **Xác thực sinh trắc học & credentials:**
   - Triển khai backend token exchange thực tế cho `ApiCredentialProvider` khi đưa bản `release` vào vận hành.
   - Bật `<pin-set>` trong `network_security_config.xml` sau khi có domain proxy và SPKI hash thật.
   - Duy trì `BiometricPrompt` phần cứng (Class 3) cho các thao tác nhạy cảm.
