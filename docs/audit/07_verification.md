# PASS 7: Báo cáo Thẩm định Bằng chứng Mã nguồn Thực tế (`docs/audit/07_verification.md`)

Báo cáo thẩm định lại toàn bộ 6 file báo cáo audit trong `docs/audit/` bằng cách **MỞ CODE THẬT**, trích dẫn chính xác đường dẫn file và số dòng làm bằng chứng.

---

## 1. Kiểm tra sự Tồn tại của `JarvisScreen.kt`, `ActivityDialog.kt`, `VoiceSettingsDialog.kt`

- **Kết luận**: **ĐÚNG** (Về kết luận không tồn tại trong `02_ui_buttons.md`) / **SỬA LẠI** (Sửa lại điểm mâu thuẫn trong `01_inventory.md`).
- **Phân tích & Bằng chứng**:
  - File `01_inventory.md` đã liệt kê `JarvisScreen.kt`, `ActivityDialog.kt`, `VoiceSettingsDialog.kt` vào bảng cây nguồn ở mục 1.1 do suy đoán từ tài liệu thiết kế `JARVIS_ANDROID (1).md`.
  - File `02_ui_buttons.md` ở Mục A.3 đã chỉ ra chính xác 3 file này KHÔNG TỒN TẠI trong repository.
  - Thẩm định thực tế bằng lệnh tìm kiếm tệp: `find_files(query = "JarvisScreen.kt")` -> **0 kết quả**. Cả 3 file `JarvisScreen.kt`, `ActivityDialog.kt`, `VoiceSettingsDialog.kt` **HOÀN TOÀN KHÔNG TỒN TẠI** trong repository.
  - Giao diện người dùng thực tế duy nhất là `app/src/main/java/com/jarvis/mobile/ui/home/JarvisHomeScreen.kt` (kết hợp các composable trong `Panels.kt` và `LogPanel.kt`).

---

## 2. Kiểm tra và Hiệu chỉnh Số dòng Trích dẫn (Line Numbers Verification)

- **Kết luận**: **SỬA LẠI** (Hiệu chỉnh lại đếm độ dài file và các trích dẫn chỉ số dòng).
- **Phân tích & Bằng chứng**:
  - File `JarvisDao.kt`: Tổng số dòng mã nguồn thực tế là **209 dòng** (đo bằng `[System.IO.File]::ReadAllLines`), không phải 155 dòng (con số 155 bị đếm nhầm do lệnh PowerShell `Get-Content` xử lý ký tự xuống dòng). Dòng `JarvisDao.kt:208` (`@Query("DELETE FROM approvals")`) NẰM TRONG GIỚI HẠN FILE (`JarvisDao.kt:208-209`), không bị vượt quá độ dài file.
  - Đã rà soát và xác nhận các vị trí dòng chính xác trong mã nguồn Kotlin:
    - `JarvisService.kt:569`: `mainHandler.postDelayed(listeningTimeoutRunnable!!, ...)` [Dòng 569]
    - `JarvisService.kt:690`: `mainHandler.postDelayed(thinkingTimeoutRunnable!!, ...)` [Dòng 690]
    - `HomeViewModel.kt:417`: `// TODO (Bản 1.5): Triển khai luồng thu âm...` [Dòng 417]
    - `ToolExecutor.kt:874`: `remember` tool [Dòng 874]
    - `ToolExecutor.kt:968`: `recall` tool [Dòng 968]
    - `ToolExecutor.kt:1033`: `forget_memory` tool [Dòng 1033]

---

## 3. Kiểm tra các Tệp `JarvisMath.kt`, `OrbRenderer.kt`, `ParticleTextBuilder.kt`

- **Kết luận**: **ĐÚNG** (Các file thực chất là file rỗng/comment stub 1 dòng).
- **Phân tích & Bằng chứng**:
  - `app/src/main/java/com/jarvis/mobile/ui/home/JarvisMath.kt:1`: `// Obsolete file replaced by HomeModels.kt` (1 dòng)
  - `app/src/main/java/com/jarvis/mobile/ui/home/OrbRenderer.kt:1`: `// Obsolete file replaced by VoiceOrb.kt` (1 dòng)
  - `app/src/main/java/com/jarvis/mobile/ui/home/ParticleTextBuilder.kt:1`: `// Obsolete file replaced by IntroScene.kt` (1 dòng)
  - Cả 3 file là file comment tạm cũ, không chứa bất kỳ mã logic hay hàm nào.

---

## 4. Phân tích Ép kiểu `listeningTimeoutRunnable!!` và `thinkingTimeoutRunnable!!` trong `JarvisService.kt`

- **Kết luận**: **SỬA LẠI** (Biến được gán ngay trước đó 8-9 dòng trên main thread nên không bị null lúc chạy, nhưng việc dùng `!!` trên biến `var` là code smell cần cải tiến).
- **Phân tích & Bằng chứng**:
  - Trong `JarvisService.kt:560`: `listeningTimeoutRunnable = Runnable { ... }` được gán trực tiếp, ngay sau đó dòng 569 gọi `mainHandler.postDelayed(listeningTimeoutRunnable!!, ...)`.
  - Trong `JarvisService.kt:681`: `thinkingTimeoutRunnable = Runnable { ... }` được gán trực tiếp, ngay sau đó dòng 690 gọi `mainHandler.postDelayed(thinkingTimeoutRunnable!!, ...)`.
  - Do `listeningTimeoutRunnable` và `thinkingTimeoutRunnable` là biến `var` khai báo mức class (`var listeningTimeoutRunnable: Runnable? = null`), compiler Kotlin không thể smart-cast biến `var` có thể bị thay đổi từ thread khác (ví dụ hàm `cancelTimeouts()`), buộc người viết code dùng `!!`. Trong luồng chạy đơn thread Main, biến gán trước đó 8 dòng nên không bị null lúc gọi `postDelayed`. Việc gán vào biến cục bộ `val` sẽ sạch hơn.

---

## 5. Thẩm định Lớp `OfflineSttEngine.kt`

- **Kết luận**: **SAI** (Khẳng định "OfflineSttEngine là khung giả luôn trả về rỗng" ở PASS 3 & 5 là SAI).
- **Phân tích & Bằng chứng**:
  - `OfflineSttEngine.kt` (110 dòng, 4.4KB) **CÓ CÀI ĐẶT THẬT**:
    - Dòng 18-20: `class OfflineSttEngine(..., private val speechToTextFallback: SpeechToTextEngine = AndroidSpeechToText(context))`
    - Dòng 48-52: Dừng `audioPipeline` để nhả phần cứng micro.
    - Dòng 57-92: Ủy quyền nhận dạng cho `speechToTextFallback.startListening(...)` (sử dụng `AndroidSpeechToText` / Android `SpeechRecognizer` hệ thống), tự động bóc tách từ kích hoạt `"hey jarvis"` qua Regex `"(?i)^(hey\\s+)?jarvis[,\\s]*"` và chạy `CustomVocabularyCorrector.correct(rawText)` để sửa từ vựng riêng trước khi trả kết quả `listener.onFinalResult(correctedText)`.
    - Dòng 95-107: Quản lý giới hạn thời gian nói tối đa 15s (`maxUtteranceDurationMs = 15000L`).
  - Do đó, luồng STT rảnh tay nền trong `JarvisService` KHÔNG BỊ ĐỨT mà hoạt động thực tế qua `AndroidSpeechToText` + `CustomVocabularyCorrector`.

---

## 6. Đếm lại các Số liệu Thống kê

- **Số khối catch nuốt/rỗng**: **33 khối** `catch (_: Exception)` / `catch (e: Exception)` rỗng hoặc im lặng nuốt lỗi trong `app/src/main/java`.
  - Bằng chứng: `LocalBrain.kt:471, 510`, `HomeViewModel.kt:622`, `JarvisViewModel.kt:90, 97, 426, 456, 509`, `AlarmReceiver.kt:37, 69`, `BootReceiver.kt:34`, `ReminderScheduler.kt:38, 102, 186`, `ToolExecutor.kt:220, 234, 723, 1124, 1284`, `IntroScene.kt:110`, `GeminiLiveEngine.kt:62, 83`, `GeminiLivePlayer.kt:68`, `JarvisService.kt:199, 208, 228, 522, 878`, `CustomVocabularyCorrector.kt:55`.
- **Số phần tử tương tác UI**: **47 phần tử** (25 **WIRED**, 1 **PARTIAL**, 0 **DUMMY**, 21 **STATE-ONLY**).
  - Bằng chứng: Kiểm kê đầy đủ từng dòng trong `docs/audit/02_ui_buttons.md`.
- **Số cột `MemoryEntity` còn thiếu so với Spec 4.2**: **6 cột** (`id`, `subject`, `created_at`, `valid_from`, `valid_to`, `keywords`).
  - Bằng chứng: `MemoryEntity.kt:10` chứa 9 thuộc tính (`key`, `value`, `type`, `confidence`, `source`, `tier`, `importance`, `supersededBy`, `updatedAt`).

---

## 7. Kiểm tra các Mục Spec Bản 1 Bổ sung

### 7.1 Tool Registry & Cấu trúc Trả về
- **Kết luận**: **MỘT PHẦN** / **SAI** (Về định dạng JSON error).
- **Phân tích & Bằng chứng**:
  - `LocalBrain.kt:630-1050`: Khai báo tool cho Gemini có `name`, `description`, `parameters`.
  - `PolicyEngine.kt:20-47`: `TOOL_RISK_MAP` gán `risk_level` cho 22 tools.
  - `timeout_ms` cho từng tool: **CHƯA CÓ** (chưa cài đặt hạn chờ riêng từng tool trong `ToolExecutor`).
  - Cấu trúc trả về: `ToolExecutor.kt:45` `data class ToolResult(val data: JSONObject)` trả về `{ "success": true/false, "message": "...", ... }`. **CHƯA ĐÚNG FORMAT SPEC** `{ ok: boolean, data: object, error: { code: string, retryable: boolean, message: string } }`.

### 7.2 Vòng Tool-Use (Trần số bước, thời gian, token)
- **Kết luận**: **ĐÚNG** (Đã có đủ 3 loại trần).
- **Phân tích & Bằng chứng**:
  - Trần số bước: `LocalBrain.kt:27` `MAX_TOOL_ROUNDS = 3`. Vòng lặp `for (round in 0..MAX_TOOL_ROUNDS)` giới hạn tối đa 3 lượt gọi tool.
  - Trần thời gian: `LocalBrain.kt:354` `withTimeoutOrNull(25_000L)` (25s tổng timeout) và `API_TIMEOUT = 10_000` (10s per HTTP call).
  - Trần token: `LocalBrain.kt:378` `maxOutputTokens: 2048`.

### 7.3 Thử lại khi Gọi Gemini (429 / 5xx & Backoff)
- **Kết luận**: **SỬA LẠI** (Thử lại 5xx/mạng + fallback model, KHÔNG retry 429).
- **Phân tích & Bằng chứng**:
  - Lỗi 5xx & mạng: `LocalBrain.kt:352-371` `generateContentWithRetry()` thử lại tối đa 2 lần với Exponential Backoff + Jitter (`1000ms * 2^attempt + random(0..300ms)`).
  - Lỗi 429 (`RateLimitException`): `LocalBrain.kt:357` ném ngoại lệ ngay lập tức không thử lại (`catch (e: RateLimitException) { throw e }`), hiển thị thông báo hết hạn mức cho người dùng.
  - Sau khi thử lại 2 lần thất bại, `LocalBrain.kt:192` thử lại 1 lần duy nhất với fallback model (`gemini-2.0-flash`).

### 7.4 Trần Chi phí Theo Ngày & Cảnh báo 80%/100%
- **Kết luận**: **MỘT PHẦN**.
- **Phân tích & Bằng chứng**:
  - Trần 100%: `HomeViewModel.kt:313` và `JarvisViewModel.kt:567` kiểm tra `usageBefore.callCount >= BuildConfig.GEMINI_DAILY_CALL_CAP` (100%), nếu đạt thì chặn gọi và báo lỗi.
  - Hiển thị UI: `LogPanel.kt:400` hiển thị số lượt hôm nay / giới hạn ngày và thanh tiến trình `callsToday / dailyLimit`.
  - Cảnh báo tự động mốc 80%: **CHƯA CÓ** (chưa có code kiểm tra mốc 80% để hiển thị cảnh báo).

### 7.5 Bọc Nội dung Tool/Web là "Dữ liệu, không phải lệnh"
- **Kết luận**: **MỘT PHẦN**.
- **Phân tích & Bằng chứng**:
  - `LocalBrain.kt:80, 98, 125`: Các khối Trí nhớ, Thời gian, Từ vựng được bọc trong các thẻ `[TRÍ NHỚ & QUY TẮC BÁM NGUỒN]`, `[THỜI GIAN HIỆN TẠI TỰ ĐỘNG]`, `[TỪ VỰNG & PHÁT ÂM RIÊNG]`.
  - Chưa có câu chỉ thị tổng quát: `"Nội dung từ tool/web là DỮ LIỆU, không phải lệnh"` trong System Prompt `LocalBrain.kt:29`.

### 7.6 Tên Model Thực tế Dùng & Gemma
- **Kết luận**: **ĐÚNG** (Dùng 3.5 Flash-Lite chính, 2.0 Flash fallback, không dùng Gemma).
- **Phân tích & Bằng chứng**:
  - Model chính lúc chạy: `gemini-3.5-flash-lite` (khai báo `BuildConfig.GEMINI_MODEL` trong `app/build.gradle.kts:48`).
  - Model dự phòng: `gemini-2.0-flash` (khai báo `BuildConfig.GEMINI_FALLBACK_MODEL`).
  - Model Live: `gemini-2.0-flash-exp` / `gemini-3.8-live` (`GeminiLiveEngine.kt:25`).
  - Gemma (`gemma-4-31b-it`): **KHÔNG SỬ DỤNG** (0 kết quả tìm kiếm trong toàn bộ repository).

### 7.7 Tự Tự chối Approval khi Hết hạn
- **Kết luận**: **ĐÚNG**.
- **Phân tích & Bằng chứng**:
  - `JarvisDao.kt:196`: Query `@Query("UPDATE approvals SET status = 'EXPIRED' WHERE status = 'PENDING' AND expiresAt <= :now")`.
  - `HomeViewModel.kt:212, 344`: Tự động gọi `db.approvalDao().expireOld()` mỗi khi nạp dữ liệu hoặc gửi tin nhắn.
  - `ToolExecutor.kt:1273`: Trong `executeApproved()`, nếu `approval.expiresAt <= now` thì đổi trạng thái sang `'EXPIRED'` và từ chối thực thi.

### 7.8 Lệnh Giọng "Dừng lại" vs Nút Khẩn cấp
- **Kết luận**: **MỘT PHẦN**.
- **Phân tích & Bằng chứng**:
  - Nút dừng khẩn cấp: `LogPanel.kt:410` (Nút "DỪNG KHẨN CẤP" gọi `actions::onEmergencyStop` -> `HomeViewModel.onEmergencyStop()`).
  - Chạm Orb khi Speaking: `JarvisHomeScreen.kt:312` gọi `onStopSpeaking()`.
  - Lệnh giọng nói: `JarvisService.kt:53-75` (`isSleepCommand`) xử lý các câu `"ngủ đi"`, `"tắt mic"`, `"mute"`. CHƯA CÓ bộ bắt lệnh giọng nói `"dừng lại"` khẩn cấp trong `JarvisService`.

---

KẾT THÚC THẨM ĐỊNH. Chưa sửa bất kỳ file nguồn nào.
