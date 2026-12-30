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
- **Mã hóa toàn bộ database:** `JarvisDatabase` và `SpeakersDatabase` đều dùng **SQLCipher** (`SupportFactory`), mật khẩu quản lý bởi `DatabasePassphraseManager` và bật `exportSchema = true`.
- **Sinh trắc học đa lớp:**
  - Face ID cục bộ 2 ID với **Qualcomm AI Hub MobileFaceNet** (`app/src/main/assets/models/face_embedding.onnx`).
  - `BiometricPrompt` (Class 3) cho các thao tác nhạy cảm (`LEVEL_2_SENSITIVE`).
- **Lọc dữ liệu nhạy cảm & mạng:** `SensitiveDataFilter`, `network_security_config.xml` (chặn cleartext HTTP), bật R8/ProGuard & `shrinkResources` cho bản `release`.
- **Lưu ý credentials:** Bản `debug` đọc `GEMINI_API_KEY` / `TAVILY_API_KEY` từ `local.properties` (không commit file này). Bản `release` để mặc định rỗng cho tới khi có backend token exchange.

### 4. Giao diện & Trải nghiệm (UI/UX)
- **HUD Orb & Radial Menu:** Vòng hạt động, phụ đề trực tiếp, kéo xuống xem lịch sử chat.
- **Nút nhanh vùng ngón cái:** Nút **NÓI NGAY / DỪNG NÓI** ở đáy màn hình để thao tác một tay.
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
- [TECH_DEBT.md](TECH_DEBT.md): Nợ kỹ thuật đã xử lý và kế hoạch refactor dài hạn (tiếp tục tách God classes, phá phụ thuộc vòng bằng DI, đồng bộ 3 test `LocalBrainTest`).
