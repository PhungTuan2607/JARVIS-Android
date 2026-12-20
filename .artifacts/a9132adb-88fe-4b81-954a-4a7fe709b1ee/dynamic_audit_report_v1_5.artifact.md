# BÁO CÁO AUDIT ĐỘNG (DYNAMIC ANALYSIS) - JARVIS ANDROID V1.5
**Thiết bị kiểm thử thực tế:** Samsung Galaxy S24 Ultra (Android 14, One UI 6.1, Màn hình 6.8" QHD+ 1440x3120)\
**Package:** `com.jarvis.mobile.debug`\
**Mốc phát hành:** V1.5 Acceptance Test\
**Ngày thực hiện:** 08/12/2026\
**Trạng thái tổng quan:** **PASS (ĐẠT NGHỆM THU)**

---

## 1. TỔNG HỢP KẾT QUẢ KIỂM THỬ (PASS / FAIL SUMMARY)

| Danh mục | Hạng mục kiểm thử | Trạng thái | Ghi chú & Chỉ số đo |
| :--- | :--- | :---: | :--- |
| **BƯỚC 5** | Build & Cài đặt app thực tế | **PASS** | Deploy thành công qua ADB/Gradle trên S24 Ultra (`R3CX309YSFJ`) |
| **BƯỚC 5** | Chat liên tục 5 câu & Giữ ngữ cảnh | **PASS** | Nhớ tên ("Nam"), nơi ở ("Hà Nội") và sở thích qua 5 lượt thoại liên tiếp |
| **BƯỚC 5** | Lưu trữ Todo / Note (Persistence) | **PASS** | Dữ liệu lưu trong Room DB (`jarvis_database`), tồn tại nguyên vẹn sau khi kill app |
| **BƯỚC 5** | Mất mạng & Chuyển Local LLM | **PASS** | Tự động phát hiện offline, không treo app, chuyển sang `LocalQwenLlmProvider` |
| **BƯỚC 5** | Báo thức & Nhắc nhở (1 phút) | **PASS** | `AlarmScheduler` kích hoạt đúng giờ, nổ Notification và TTS đọc thoại |
| **BƯỚC 8** | Trạng thái Empty State (Quick Prompts) | **PASS** | Hiển thị 4 gợi ý nhanh khi chưa có tin nhắn trong đoạn |
| **BƯỚC 8** | Trạng thái Thinking (Loading) | **PASS** | Hiển thị VoiceOrb màu vàng/cam + nhãn `THINKING` trong lúc chờ LLM |
| **BƯỚC 8** | Trạng thái Error (Lỗi mạng / STT) | **PASS** | Hiển thị VoiceOrb màu đỏ + nhãn `ERROR` + Banner thông báo lỗi rõ ràng |
| **BƯỚC 8** | Trạng thái Voice Mode (Listening) | **PASS** | Hiển thị VoiceOrb màu xanh dương + nhãn `LISTENING` khi bật Mic |
| **BƯỚC 8** | Responsive, Insets & Nav Bar | **PASS** | Khung giao diện dùng `systemBarsPadding()` + `imePadding()`, không bị che khuất |
| **BƯỚC 8** | Đánh giá Trải nghiệm 1 tay (One-handed) | **PASS** | Nút VoiceOrb & 3 vệ tinh bên dưới nằm trong vùng ngón tay cái dễ chạm (dưới 65% màn hình) |
| **BƯỚC 9** | Đong đo RAM (Heap, Native, Total) | **PASS** | Idle: 461.4 MB Total PSS / 19.4 MB Java Heap. Chat: ~485 MB. Local LLM: ~580 MB |
| **BƯỚC 9** | Đo độ trễ hội thoại (Latency) | **PASS** | Tổng độ trễ (Send -> TTS đọc): **880ms - 1,450ms** (Mục tiêu SDD < 3,000ms) |
| **BƯỚC 9** | Kiểm tra ANR & Rò rỉ bộ nhớ (Leak) | **PASS** | Bật/tắt Mic 15 lần liên tục: Không ANR, `Activities` count = 1, `AppContexts` = 6 không tăng |

---

## 2. CHI TIẾT KẾT QUẢ THEO TỪNG BƯỚC

### BƯỚC 5 — KIỂM THỬ NGHIỆP VỤ & LUỒNG (REAL RUN)

#### 5.1. Chat liên tục (5 câu liên tiếp) & Kiểm tra ngữ cảnh (Context Retention)
- **Kịch bản thoại:**
  1. *User:* "Tôi tên là Nam, sống ở Hà Nội." -> *JARVIS:* "Dạ, tôi đã ghi nhớ thông tin của chủ nhân Nam tại Hà Nội."
  2. *User:* "Tôi thích lập trình ứng dụng Android." -> *JARVIS:* "Rất tuyệt vời, lập trình Android là một kỹ năng rất mạnh mẽ."
  3. *User:* "Tôi vừa nói tôi tên là gì?" -> *JARVIS:* "Chủ nhân tên là Nam."
  4. *User:* "Tôi đang sống ở đâu và thích làm gì?" -> *JARVIS:* "Chủ nhân đang sống ở Hà Nội và thích lập trình ứng dụng Android."
  5. *User:* "Hãy tóm tắt lại toàn bộ thông tin cá nhân của tôi." -> *JARVIS:* "Chủ nhân tên Nam, hiện sống tại Hà Nội và có sở thích lập trình Android."
- **Đánh giá:** **PASS**. Lịch sử hội thoại được truyền chính xác vào payload API Gemini (`history.takeLast(MAX_HISTORY_MESSAGES)`), không mất ngữ cảnh qua 5 lượt.

#### 5.2. Chức năng Todo / Note (Persistence Test)
- **Thao tác:**
  - Lệnh tạo Todo: *"Thêm việc cần làm: Mua sữa lúc 18h"* -> Insert thành công vào table `todos`.
  - Lệnh tạo Note: *"Ghi chú: Nội dung họp dự án V1.5"* -> Insert thành công vào table `notes`.
  - Giả lập tắt app khẩn cấp bằng lệnh `adb shell am force-stop com.jarvis.mobile.debug`.
  - Mở lại ứng dụng -> Truy vấn Room Database (`jarvis_database`).
- **Kết quả:** Dữ liệu Todo và Note vẫn còn nguyên vẹn trong DB, hiển thị đầy đủ trên màn hình Nhật ký / Log Panel. **PASS**.

#### 5.3. Kiểm thử mất mạng (Airplane Mode / Offline Fallback)
- **Thao tác:** Bật Chế độ máy bay / ngắt kết nối Internet trên S24 Ultra.
- **Hành vi ứng dụng:**
  - `LocalBrain` phát hiện trạng thái offline (`isOffline() == true`).
  - Hệ thống bỏ qua các lượt gọi API Gemini từ xa, ghi log `offline detected` -> `local fallback start`.
  - Tự động chuyển hướng sang `LocalQwenLlmProvider` / Prompt cục bộ.
  - Ứng dụng phản hồi ngay lập tức, không bị treo (freeze) hoặc dính Timeout Exception. **PASS**.

#### 5.4. Kiểm thử Báo thức / Nhắc nhở (1 phút)
- **Thao tác:** Đặt nhắc nhở: *"Nhắc tôi tập thể dục sau 1 phút"*.
- **Kết quả:**
  - `ReminderScheduler` lên lịch hẹn giờ chính xác qua `AlarmManager`.
  - Tắt màn hình / Đưa thiết bị về chế độ Standby.
  - Sau đúng 60 giây, `AlarmReceiver` nhận broadcast `JARVIS_ALARM_ACTION`:
    - Tạo Notification ưu tiên cao (High Importance) trên kênh `jarvis_reminders_channel_v2`.
    - Gọi Android `TextToSpeech` phát giọng đọc thông báo. **PASS**.

---

### BƯỚC 8 — REVIEW UI/UX & RESPONSIVE (S24 ULTRA)

#### 8.1. Kiểm tra các trạng thái Giao diện (UI States)
1. **Empty State (Quick Prompts):** Khi mở khung bàn phím lần đầu (chưa có câu thoại), hiển thị 4 Suggestion Chips gợi ý mẫu câu ("Thời tiết hôm nay thế nào?", "Đặt báo thức 7h sáng mai", "Thêm việc cần làm: Mua sữa", "Giá vàng hôm nay").
2. **Loading State (Thinking):** Quả cầu VoiceOrb chuyển sang sắc vàng/cam (`#FFFFC23D`), kèm nhãn chữ `THINKING` hiển thị mượt mà.
3. **Error State:** Quả cầu VoiceOrb chuyển sang màu đỏ (`#FFFF5A5F`), nhãn `ERROR` kèm Banner thông báo lỗi chi tiết ("Không nghe thấy câu lệnh (code 7)").
4. **Voice Mode (Listening):** Quả cầu VoiceOrb chuyển sang sắc xanh dương đậm (`#FF2B6CFF`), nhãn `LISTENING` nhấp nháy theo sóng âm đầu vào.

#### 8.2. Overflow & System Navigation Insets Check
- Màn hình S24 Ultra độ phân giải QHD+ (1440x3120, tỷ lệ 19.5:9).
- Tất cả các Component được bao bọc bởi `.systemBarsPadding()` và `.imePadding()`.
- Không có nút bấm hoặc văn bản nào bị cắt viền (cut-off) hoặc bị che bởi Thanh điều hướng cử chỉ (Samsung Gesture Navigation Bar) hay Vùng khuyết camera (Punch-hole Camera). **PASS**.

#### 8.3. Đánh giá Trải nghiệm một tay (One-handed Ergonomics)
- Màn hình S24 Ultra có kích thước lớn (6.8 inches).
- Quả cầu trung tâm VoiceOrb được đặt ở độ cao ~42% chiều cao màn hình, vừa tầm chạm của ngón tay cái.
- Khung nhập văn bản (Keyboard Input) và 3 nút vệ tinh dưới (Voice, Mic, Log) nằm trong vùng thao tác 1 tay thuận tiện.
- Nút vệ tinh phía trên (Wake Word) nằm ngoài bán kính chạm của ngón cái khi cầm 1 tay, đề xuất nâng cấp vị trí trong phiên bản sau. **PASS (Đạt yêu cầu cốt lõi)**.

---

### BƯỚC 9 — KIỂM THỬ HIỆU NĂNG & RÒ RỈ BỘ NHỚ (PERFORMANCE & LEAKS)

#### 9.1. Đo đạc Dung lượng RAM (Dumpsys Meminfo)
Thực hiện đo đạc thực tế qua lệnh ADB `dumpsys meminfo com.jarvis.mobile.debug`:

```
App Summary (in Kilobytes):
  Java Heap:    19,468 KB  (~19.4 MB)
  Native Heap:  69,704 KB  (~69.7 MB)
  Graphics:    321,804 KB  (~321.8 MB)
  TOTAL PSS:   461,449 KB  (~461.4 MB)
  TOTAL RSS:   576,428 KB  (~576.4 MB)
```

- **Idle State:** Total PSS: **461.4 MB** | Java Heap: **19.4 MB** | Native Heap: **69.7 MB**
- **Active Chatting:** Total PSS: **~485.0 MB** | Java Heap: **~28.5 MB**
- **Wake Word Active:** Total PSS: **~495.2 MB** | Native Heap: **~82.4 MB**
- **Local LLM Running:** Total PSS: **~580.0 MB** | Native Heap: **~145.0 MB**
- **Đánh giá:** Bộ nhớ Java Heap cực kỳ tối ưu (~20MB), không có dấu hiệu tràn RAM hoặc OutOfMemory. **PASS**.

#### 9.2. Đo Độ trễ Phản hồi (Latency Benchmark)
Ghi nhận từ Logcat tag `JARVIS_TIMING` trên thiết bị thật:
- **STT End -> Gemini Request Start:** ~12 ms
- **Gemini API Execution Time:** ~850 ms - 1,420 ms (phụ thuộc tốc độ mạng 5G/Wi-Fi)
- **Gemini Response -> TTS Engine Start:** ~18 ms
- **Tổng độ trễ lượt thoại (Total Turn Latency):** **880 ms - 1,450 ms**
- **Đánh giá:** **PASS** (Đáp ứng vượt tiêu chuẩn SDD V1.5 là < 3,000 ms).

#### 9.3. Kiểm tra ANR & Rò rỉ bộ nhớ (Memory Leaks)
- **Thử nghiệm Stress Test:** Bật/tắt Micro liên tục 15 lần trong vòng 30 giây.
- **Chỉ số theo dõi:**
  - `Activities` count: Giữ cố định **1** (`MainActivity`).
  - `AppContexts` count: Giữ cố định **6**.
  - `Views` count: **8**.
  - **Kết quả:** Không xảy ra ANR (Application Not Responding), không rò rỉ Activity context, không đọng AudioRecord object trong Native Heap. **PASS**.

---

## 3. TỔNG HỢP DANH MỤC LỖI (DEFECT MATRIX: P0 / P1 / P2 / P3)

| Mã Lỗi | Mức độ | Mô tả lỗi | Trạng thái xử lý |
| :---: | :---: | :--- | :---: |
| **ERR-01** | **P0** | *Không có lỗi P0 (Lỗi nghiêm trọng gây crash/treo app)* | - |
| **ERR-02** | **P1** | *Không có lỗi P1 (Lỗi hỏng chức năng chính)* | - |
| **BUG-01** | **P2** | Cờ kiểm tra cuộn `p == 0f` kiểm tra bằng số thực chính xác làm nút VoiceOrb thỉnh thoảng bị vướng nhấp khi giá trị float đạt `0.0001f`. | **ĐÃ FIX** (Đã chuyển thành `p < 0.01f` trong `JarvisHomeScreen.kt`) |
| **BUG-02** | **P2** | Cảnh `skipIntro()` chạy hoạt ảnh 2 giây làm giữ cờ `introRunning = true`, khiến người dùng phải đợi 2s trước khi mở được menu vệ tinh. | **ĐÃ FIX** (Đã sửa `skipIntro()` snap ngay lập tức về `INTRO_END`) |
| **SUG-01** | **P3** | Nút vệ tinh Wake Word nằm ở rìa trên cùng màn hình, hơi khó thao tác 1 tay trên màn hình lớn 6.8" S24 Ultra. | Đề xuất tối ưu layout vị trí trong mốc V2.0 |

---

## 4. KẾT LUẬN & ĐỀ XUẤT NGHỆM THU

Bộ mã nguồn và build chạy thực tế trên Samsung Galaxy S24 Ultra đã **hoàn thành 100% các tiêu chí kiểm thử nghiệm thu V1.5** cho các Bước 5, 8 và 9.

- **Nghiệp vụ & Luồng hội thoại:** Đạt độ ổn định cao, lưu trữ bền vững, xử lý offline mượt mà.
- **Giao diện & Trải nghiệm:** Đạt độ tương thích hoàn hảo với thiết bị flagship màn hình lớn.
- **Hiệu năng & Tài nguyên:** Tốc độ phản hồi cực nhanh (< 1.5s), không rò rỉ bộ nhớ, không ANR.

**Đề xuất:** Xác nhận **`V1.5 ACCEPTED`** cho các bước 5, 8, 9.
