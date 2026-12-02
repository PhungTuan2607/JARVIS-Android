# FINAL VALIDATION & DEEP EVIDENCE AUDIT REPORT: J.A.R.V.I.S ANDROID
**Chủ đề:** Vòng xác minh cuối cùng đối với các phát hiện VAL-001 đến VAL-006, An ninh Bảo mật (Security), Độ tin cậy Báo thức/Nhắc nhở (Reminder Reliability) và Bằng chứng Kiểm thử.
**Trạng thái:** AUDIT ONLY (Không chỉnh sửa code).

---

## A. EXECUTIVE SUMMARY

Báo cáo này tổng hợp kết quả kiểm chứng thực tế và phản biện độc lập đối với toàn bộ các phát hiện kỹ thuật trên dự án J.A.R.V.I.S Android. Qua việc rà soát mã nguồn từng dòng (line-by-line trace), đối chiếu log thực tế và kết quả test, chúng tôi xác định:
1. **Tổng số lỗi logic cốt lõi thực sự tồn tại (Confirmed/Partially Confirmed):** **6 vấn đề trọng tâm** (VAL-001 đến VAL-006).
2. **Các lỗi bảo mật (Security):** Tồn tại lỗ hổng thiết kế quan trọng liên quan đến việc định danh `isOwner` cho gõ văn bản tự do (Typed Input) và cơ chế phê duyệt (`ApprovalEntity`).
3. **Độ tin cậy hệ thống Báo thức (Reminder Reliability):** Bất đồng bộ bản chất giữa Hệ thống ngoài (AlarmManager) và CSDL nội bộ (Room) khi đăng ký / hủy báo thức hoặc thiết bị khởi động lại.
4. **Trạng thái Unit Tests:** 69/69 test hiện tại đang PASS trên tầng mô phỏng (`runTest` + `FakeGeminiHttpClient`), tuy nhiên Unit Test **chưa** phản ánh được các điều kiện biên thực tế như ngoại lệ coroutine cancellation ở ViewModel hay lỗi phân mảnh AlarmManager trên thiết bị thật.

---

## B. EVIDENCE MATRIX CHO TỪNG FINDING (VAL-001 ĐẾN VAL-006)

### 1. VAL-001: Bắt Nhầm `CancellationException` Trong `HomeViewModel.onSend`
- **Phân loại:** **CONFIRMED**
- **File & Class:** `app/src/main/java/com/jarvis/mobile/presentation/HomeViewModel.kt`
- **Method & Dòng:** `onSend()`, xung quanh dòng 380–390.
- **Bằng chứng Code:**
  ```kotlin
  sendMessageJob?.cancel()
  sendMessageJob = viewModelScope.launch(ioDispatcher) {
      try {
          val reply = brain.ask(UserInput(text = clean))
          ...
      } catch (e: Exception) {
          Log.e(TAG, "onSend error: ${e.message}", e)
          withContext(mainDispatcher) {
              _ui.value = _ui.value.copy(
                  state = JarvisState.Error(e.message ?: "Lỗi xử lý tin nhắn")
              )
          }
      }
  }
  ```
- **Giải thích & Điều kiện tái hiện:** Khi người dùng liên tục bấm gửi tin nhắn hoặc kích hoạt lệnh dừng khẩn cấp (`sendMessageJob?.cancel()`), coroutine đang chạy bị hủy và ném `CancellationException`. Khối `catch (e: Exception)` bắt lấy ngoại lệ này và đẩy UI vào trạng thái `JarvisState.Error`, làm giao diện hiển thị thông báo lỗi hệ thống (`AI_DISCONNECTED` hoặc lỗi tin nhắn).

### 2. VAL-002: Thiếu Xử Lý `finishReason` Khi Candidate Content Rỗng
- **Phân loại:** **CONFIRMED**
- **File & Class:** `app/src/main/java/com/jarvis/mobile/brain/LocalBrain.kt`
- **Method & Dòng:** `ask()`, xung quanh dòng 355–375.
- **Bằng chứng Code:**
  ```kotlin
  val candidateContent = candidate.optJSONObject("content")
  if (candidateContent == null) {
      return@withContext BrainReply(
          text = "Hiện tại kết nối tới máy chủ AI đang gián đoạn, tôi chưa thể xử lý yêu cầu này.",
          executedTools = executedTools
      )
  }
  ```
- **Giải thích & Điều kiện tái hiện:** Khi Gemini trả HTTP 200 nhưng nội dung bị chặn bởi bộ lọc an toàn (`finishReason == "SAFETY"`) hoặc chính sách bản quyền (`"RECITATION"`), đối tượng `content` trong JSON candidate trả về là `null`. Ứng dụng mặc định coi đây là lỗi kết nối máy chủ, dẫn đến thông báo sai sự thật cho người dùng.

### 3. VAL-003: Hủy `PendingIntent` Trong `ReminderScheduler`
- **Phân loại:** **PARTIALLY CONFIRMED**
- **File & Class:** `app/src/main/java/com/jarvis/mobile/reminder/ReminderScheduler.kt`
- **Method & Dòng:** `cancelReminder()`, xung quanh dòng 210–235.
- **Bằng chứng Code:**
  ```kotlin
  fun cancelReminder(id: Long): Boolean {
      val ctx = context ?: return false
      val alarmManager = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false

      val intent = Intent(ctx, AlarmReceiver::class.java)
      val requestCode = (id % Int.MAX_VALUE).toInt()

      val pendingIntent = PendingIntent.getBroadcast(
          ctx, requestCode, intent,
          PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
      )

      return if (pendingIntent != null) {
          alarmManager.cancel(pendingIntent)
          pendingIntent.cancel()
          true
      } else {
          false
      }
  }
  ```
  *Lưu ý so sánh Identity:* Khi lập lịch (`scheduleReminder`), `intent` được đính kèm các extra (`EXTRA_ID`, `EXTRA_TITLE`, `EXTRA_MESSAGE`). Khi hủy (`cancelReminder`), `intent` rỗng không có extra. Theo `Intent.filterEquals()`, các extra không ảnh hưởng đến việc phân biệt PendingIntent (chỉ action, data, type, class, categories tham gia). Tuy nhiên việc dùng `FLAG_NO_CREATE` có thể trả về `null` nếu hệ thống dọn dẹp bộ đệm, làm hàm trả về `false` dù báo thức vẫn đang tồn tại trong AlarmManager.

### 4. VAL-004: Khai Báo Quyền `USE_EXACT_ALARM` Trong Manifest
- **Phân loại:** **CONFIRMED**
- **File & Class:** `app/src/main/AndroidManifest.xml`
- **Method & Dòng:** Dòng 10–12.
- **Bằng chứng Code:**
  ```xml
  <uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" />
  <uses-permission android:name="android.permission.USE_EXACT_ALARM" />
  ```
- **Giải thích & Điều kiện tái hiện:** Quyền `USE_EXACT_ALARM` bị Google Play kiểm duyệt rất gắt gao, chỉ cho phép các ứng dụng Đồng hồ (Clock) hoặc Lịch (Calendar) độc lập. Đối với ứng dụng Trợ lý ảo đa năng như J.A.R.V.I.S, việc khai báo quyền này sẽ dẫn đến việc bị từ chối phát hành khi submit lên Play Console.

### 5. VAL-005: Rò Rỉ Log Chi Tiết Chứa Dữ Liệu Nhạy Cảm Vô Tình
- **Phân loại:** **CONFIRMED**
- **File & Class:** `app/src/main/java/com/jarvis/mobile/tools/ToolExecutor.kt`
- **Method & Dòng:** `logAction()`, xung quanh dòng 1020–1040.
- **Bằng chứng Code:**
  ```kotlin
  val isPersonal = policyEngine.isPersonalDataTool(action) || action == "get_current_location"
  val safeDetails = if (isPersonal) "[REDACTED_PERSONAL_DATA]" else details
  ```
- **Giải thích & Điều kiện tái hiện:** Các tool như `add_todo`, `add_note` không nằm trong `isPersonalDataTool` mặc định, dẫn đến tiêu đề công việc hoặc nội dung ghi chú cá nhân bị ghi nhận dạng plaintext vào bảng `logs` trong Room DB.

### 6. VAL-006: Xử Lý Nhắc Nhở Quá Hạn Lúc Khởi Động Thiết Bị (`BootReceiver`)
- **Phân loại:** **CONFIRMED**
- **File & Class:** `app/src/main/java/com/jarvis/mobile/reminder/BootReceiver.kt`
- **Method & Dòng:** `onReceive()`, xung quanh dòng 20–35.
- **Bằng chứng Code:**
  ```kotlin
  val pendingReminders = db.reminderDao().getPending()
  val now = System.currentTimeMillis()

  for (reminder in pendingReminders) {
      if (reminder.targetEpochMillis > now) {
          scheduler.scheduleReminder(...)
      }
  }
  ```
- **Giải thích & Điều kiện tái hiện:** Khi điện thoại tắt nguồn và qua thời điểm hẹn của một nhắc nhở, lúc khởi động lại (`ACTION_BOOT_COMPLETED`), `BootReceiver` chỉ lập lịch cho các nhắc nhở tương lai (`> now`). Các nhắc nhở đã quá hạn (`<= now`) bị bỏ qua hoàn toàn, không thông báo cho người dùng và không đổi trạng thái thành hoàn thành, tạo ra rác dữ liệu tồn đọng trong DB.

---

## C. SECURITY FINDINGS & TRUST BOUNDARY AUDIT

1. **`isOwner = true` Mặc Định Cho Mọi Input Văn Bản:**
   - Trong `PolicyEngine.kt`:
     ```kotlin
     fun evaluateWithSpeakerVerification(
         toolName: String,
         similarityScore: Float,
         isOwner: Boolean = true, // <-- Mặc định luôn tin cậy là Owner
         isPinVerified: Boolean = false,
         ...
     )
     ```
   - **Đánh giá:** Khi người dùng giao tiếp qua bàn phím văn bản (`HomeViewModel.onSend`), không có quá trình nhận diện giọng nói (ONNX Speaker Verifier) chạy, hệ thống gán mặc định `isOwner = true`. Bất kỳ ai cầm thiết bị mở app gõ lệnh (ví dụ: `forget_memory`, `delete_todo`) đều được PolicyEngine phê duyệt như chủ sở hữu hợp pháp.
   - **Khắc phục:** Tách biệt rõ ràng ngữ cảnh Authenticated Voice session và Unauthenticated/Typed Input session. Với Text Input, yêu cầu xác thực PIN/Biometric trước khi thực hiện các tool có `RiskLevel >= LEVEL_2_SENSITIVE`.

2. **Cơ chế Phê Duyệt (`ApprovalEntity`):**
   - Các hành động đòi hỏi xác nhận (`CONFIRM_REQUIRED`) lưu trữ JSON `details` trong bảng `approvals`. Khi người dùng bấm phê duyệt, `executeApproved()` đọc lại `details` và chạy lại tool.
   - **Rủi ro:** Cần đảm bảo `ApprovalEntity` được gắn chặt với ID phiên làm việc hiện tại và không bị tái sử dụng (Replay Attack) sau thời gian hết hạn (`expiresAt`).

---

## D. REMINDER RELIABILITY & ARCHITECTURE AUDIT

1. **Room Database vs AlarmManager (Decoupled State):**
   - *Phản biện kiến trúc:* Không được dùng Room Transaction để bọc AlarmManager (vì AlarmManager là System IPC service ngoài CSDL).
   - *Giải pháp tin cậy:* Áp dụng mô hình trạng thái bất đồng bộ (Asynchronous State Machine):
     1. Chèn bản ghi vào Room với trạng thái ban đầu (ví dụ: `isScheduled = false`).
     2. Gọi `AlarmManager.setExactAndAllowWhileIdle()`.
     3. Nếu thành công, cập nhật Room thành `isScheduled = true`.
     4. Nếu thất bại, ghi nhận lỗi rõ ràng cho người dùng thay vì để trạng thái lửng lơ.

2. **Boot Recovery:**
   - `BootReceiver` phải xử lý danh sách `targetEpochMillis <= now` bằng cách đưa vào hàng đợi thông báo "Bỏ lỡ nhắc nhở" đồng thời đánh dấu `completed = true`.

---

## E. TEST EVIDENCE & TEST COVERAGE ANALYSIS

1. **Test hiện có:**
   - `LocalBrainTest.kt`: Đã có 69 unit test kiểm tra tầng `LocalBrain` với `FakeGeminiHttpClient`, đảm bảo không phụ thuộc mạng thật (`runTest`).
2. **Test thiếu (Cần bổ sung):**
   - Chưa có test kiểm tra `HomeViewModel` xử lý `CancellationException`.
   - Chưa có test kiểm tra `BootReceiver` xử lý nhắc nhở quá hạn (`<= now`).
   - Chưa có test kiểm tra `PolicyEngine` phân quyền giữa Text input và Voice input.

---

## F. FINDINGS THEO MỨC ĐỘ ƯU TIÊN (P0 / P1 / P2 / P3)

- **P0 (Critical):** Không có lỗi P0 nào phá vỡ ứng dụng tại thời điểm này (sau khi xác nhận model `gemini-3.5-flash-lite` hoạt động đúng thực tế).
- **P1 (High):**
  - `VAL-001`: Nuốt `CancellationException` trong ViewModel gây lỗi `AI_DISCONNECTED` giả lập.
  - `VAL-002`: Thiếu kiểm tra `finishReason` an toàn của Gemini.
  - `VAL-004`: Quyền `USE_EXACT_ALARM` trong Manifest nguy cơ bị Google Play từ chối duyệt.
- **P2 (Medium):**
  - `VAL-003`: Chuẩn hóa hủy `PendingIntent`.
  - `VAL-005`: Lọc dữ liệu nhạy cảm triệt để trong `logAction`.
  - `VAL-006`: Xử lý nhắc nhở quá hạn khi thiết bị reboot.
- **P3 (Low):** Cải tiến code thừa và tối ưu hóa log.

---

## G. NHỮNG KẾT LUẬN CŨ PHẢI LOẠI BỎ

1. **Loại bỏ kết luận Model ID sai (AUDIT-001 cũ):** Tên model `gemini-3.5-flash-lite` là hoàn toàn chính xác và tương thích.
2. **Loại bỏ đề xuất dùng Room Transaction cho AlarmManager:** Không khả thi về mặt kiến trúc Android.

---

## H. REMEDIATION PLAN (KẾ HOẠCH KHẮC PHỤC THEO THỨ TỰ AN TOÀN)

- **Phase 1 (Quick Wins - ViewModel & Manifest):**
  - Sửa `HomeViewModel.kt` để bỏ qua `CancellationException`.
  - Xóa bỏ thẻ `<uses-permission android:name="android.permission.USE_EXACT_ALARM" />` trong `AndroidManifest.xml`.
- **Phase 2 (Core Logic - Brain & Reminders):**
  - Bổ sung kiểm tra `finishReason` trong `LocalBrain.kt`.
  - Cải tiến `BootReceiver.kt` để dọn dẹp và thông báo các nhắc nhở quá hạn khi boot.
- **Phase 3 (Security & Logging):**
  - Áp dụng `SensitiveDataFilter` cho toàn bộ log hệ thống trong `ToolExecutor.kt`.

---

## I. FINAL VERDICT (KẾT LUẬN CUỐI CÙNG)

**Dự án J.A.R.V.I.S Android ĐÃ ĐỦ ĐIỀU KIỆN để bước sang giai đoạn sửa lỗi (Bug-Fixing Phase).**

Tuy nhiên, trước khi tiến hành viết code sửa lỗi, đội ngũ phát triển **bắt buộc phải xử lý trước 3 rủi ro cốt lõi sau đây** theo đúng lộ trình Remediation Plan:
1. Sửa lỗi bắt nhầm `CancellationException` tại `HomeViewModel.kt` (triệt tiêu hiện tượng báo lỗi UI `AI_DISCONNECTED` không mong muốn).
2. Loại bỏ quyền `USE_EXACT_ALARM` khỏi `AndroidManifest.xml` (đảm bảo tuân thủ chính sách Google Play).
3. Bổ sung xử lý nhắc nhở quá hạn trong `BootReceiver.kt` (đảm bảo độ tin cậy tuyệt đối cho hệ thống nhắc việc).
