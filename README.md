# J.A.R.V.I.S Mobile (Android)

Trợ lý AI cá nhân trên Android viết bằng **Kotlin** và **Jetpack Compose**, tích hợp voice pipeline chạy nền (Wake Word, VAD, STT offline/online, TTS), xác thực sinh trắc học đa lớp (Voice ID + Face ID ONNX + `BiometricPrompt`), bộ nhớ dài hạn mã hóa bằng SQLCipher, tự động hóa thiết bị qua **Shizuku**, và giao diện HUD tương tác.

## Tính năng chính

### 1. Voice Pipeline & Tương tác giọng nói
- **Wake Word dual-model (openWakeWord ONNX):** `hey_jarvis.onnx`, `jarvis.onnx`, `assistant.onnx`.
- **VAD:** `silero_vad.onnx` lọc nhiễu, ngắt câu thông minh.
- **STT linh hoạt:** Chế độ `AUTO` / `WHISPER_LOCAL` (`whisper_tiny_vi.onnx.data`) / Google STT.
- **TTS & Audio Route:** Quản lý route tập trung (`AudioRouteManager`), hỗ trợ Bluetooth/SCO, tự động tạm dừng media ngoài khi nghe, follow-up listening và barge-in.
- **Xác thực người nói (Speaker Verification):** Hỗ trợ tối đa 2 chủ nhân (`ownerId = 1, 2`) với mô hình `ecapa.onnx` và `campp.onnx`.

### 2. Não bộ Hybrid & Công cụ (Tools)
- **Cloud + Local Router:** Hỗ trợ Gemini API (kèm model fallback và giới hạn gọi hàng ngày) và fallback cục bộ (`com.llamatik:core`).
- **Hệ thống Tool & Automation:**
  - Thời tiết (Open-Meteo), tìm kiếm web (Tavily), Knowledge Base (RAG cục bộ).
  - Quản lý ghi chú, nhắc nhở, lịch, báo thức, hẹn giờ, gọi điện, email, đọc thông báo.
  - Tự động hóa qua **Shizuku** (ưu tiên shell/screenshot/smart retry) và fallback AccessibilityService.
  - Proactive Event Engine, Workflows và Quick Commands/Routines.
- **Modularization (`tools/handlers/`):** Đã bắt đầu tách các handler/helper độc lập từ `ToolExecutor.kt` (`WeatherToolHandler`, `DurationToolUtils`, `ToolArgsSupport`).

### 3. Bảo mật & Quyền riêng tư
- **Mã hóa toàn bộ database:** `JarvisDatabase` và `SpeakersDatabase` đều dùng **SQLCipher** (`net.zetetic:sqlcipher-android:4.22.0@aar`, `SupportOpenHelperFactory`), mật khẩu quản lý bởi `DatabasePassphraseManager` và bật `exportSchema = true`.
- **Sinh trắc học đa lớp:**
  - Face ID cục bộ 2 ID với **Qualcomm AI Hub MobileFaceNet** (`app/src/main/assets/models/face_embedding.onnx`).
  - `BiometricPrompt` (Class 3) cho các thao tác nhạy cảm (`LEVEL_2_SENSITIVE`).
- **Lọc dữ liệu nhạy cảm & mạng:** `SensitiveDataFilter`, `network_security_config.xml` (chặn cleartext HTTP, kèm template certificate pinning có `expiration` để xoay pin an toàn cho backend proxy), bật R8/ProGuard & `shrinkResources` cho bản `release`.
- **Quản lý credentials (`ApiCredentialProvider`):** Bản `debug` đọc `GEMINI_API_KEY` / `TAVILY_API_KEY` từ `local.properties` (không commit). Bản `release` để mặc định rỗng cho tới khi triển khai backend token exchange qua `ApiCredentialProvider`.
- **Tương thích 16 KB page size (Android 15/16+):** Đã nâng cấp `net.zetetic:sqlcipher-android:4.22.0@aar`, `com.microsoft.onnxruntime:onnxruntime-android:1.32.0`, `androidx.graphics:graphics-path:1.1.0`, `androidx.datastore:datastore-preferences:1.3.0`, `androidx.sqlite:sqlite-ktx:2.7.0`.

### 4. Giao diện & Trải nghiệm (UI/UX)
- **HUD Orb & Radial Menu:** Vòng hạt động, phụ đề trực tiếp, kéo xuống xem lịch sử chat; cảnh mở app (`IntroScene`) chỉ chạy 1 lần khi khởi động.
- **Design Tokens (`JarvisTheme.kt` & `HomeColors.kt`):** Đồng bộ `Typography`, `Shapes` và tăng độ tương phản `JC.TextDim` / `JC.IconDim` trên nền tối.
- **Nâng cấp các panel chức năng:**
  - `KeyboardPanel`: nhập đa dòng (`maxLines = 4`), nút **Dừng** khi đang `Thinking`/`Speaking`, nút **Sao chép** & **Đọc lại (TTS)** trên bong bóng trợ lý, vùng chạm `48.dp` cho nút xóa ảnh.
  - `WakePanel`: tách logic kiểm tra quyền sang `PermissionStatusHelper`, tự refresh khi `ON_RESUME`, hiển thị bộ đếm `X/6` và tự thu gọn khi đã cấp đủ.
  - `JarvisHomeScreen`: thay tự bật lại mic khi gặp lỗi bằng 2 nút **Thử lại** / **Chế độ Local**; `OwnerSessionBadge` hỗ trợ bấm để xác thực/mở tương tác chủ nhân.
- **World Tree LogPanel**, Enrollment Wizard (giọng nói & khuôn mặt), **HealthPanel** (Health Connect), **MemoryPanel**, **PrivacyPanel**, Dynamic Island/Floating Wake Overlay.

## Cấu trúc chính

```text
app/src/main/java/com/jarvis/mobile/
├── automation/      # ShizukuManager, AutomationPlanner, Accessibility fallback
├── brain/           # LocalBrain, router, agent loop
├── core/            # DI (AppContainer), security helpers
├── data/            # Room + SQLCipher DBs, repositories, search, backup
├── domain/          # Domain models, contracts, health, tasks, workflows
├── engine/          # ProactiveEventEngine
├── overlay/         # WakeOverlayManager
├── policy/          # PolicyEngine & risk levels
├── presentation/    # HomeViewModel & UI state
├── reminder/        # Alarm/Timer/Reminder receivers & schedulers
├── security/        # FaceVerifyActivity & MobileFaceNet store
├── tools/           # ToolExecutor & modular tools/handlers/
├── ui/              # Jetpack Compose HUD screens & panels
└── voice/           # Wake word, Silero VAD, STT, TTS, Speaker Verification, JarvisService
```

## Yêu cầu build & chạy
- **Android Studio** với **JDK 17**
- **Android SDK** (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 26`)
- **Gradle** 9.6.0 (dùng sẵn `gradlew` / `gradlew.bat`)

### Cấu hình local (`local.properties` — không commit)
```properties
sdk.dir=/path/to/Android/Sdk
GEMINI_API_KEY=your_key_for_debug_only
TAVILY_API_KEY=your_key_for_debug_only
```

### Lệnh thường dùng
```bash
# Chạy unit tests
./gradlew testDebugUnitTest

# Build bản debug
./gradlew assembleDebug
```

## Kiểm thử & CI
- Có **60 file unit test** (`app/src/test`) và **4 instrumented test** (`app/src/androidTest`).
- **GitHub Actions CI:** `.github/workflows/ci.yml` tự động chạy `./gradlew testDebugUnitTest --no-daemon` trên `push` (`main`, `feature/**`) và `pull_request` vào `main`.

## Tài liệu liên quan & Lộ trình
- [AUDIT_REPORT.md](AUDIT_REPORT.md): Báo cáo audit bảo mật & kỹ thuật.
- [TECH_DEBT.md](TECH_DEBT.md): Nợ kỹ thuật đã xử lý và kế hoạch refactor dài hạn (tiếp tục tách God classes, phá phụ thuộc vòng bằng DI, đồng bộ các test liên quan).
