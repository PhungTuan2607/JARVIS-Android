# BƯỚC G: Checklist Nghiệm thu Kỹ thuật trên Thiết bị Thật (Acceptance Checklist)

Tài liệu hướng dẫn và danh sách các ca kiểm thử nghiệm thu thủ công trực tiếp trên thiết bị Android thật / máy ảo sau khi hoàn tất các nhóm việc củng cố Bản 1.

---

## 1. Kiểm thử Luồng Giọng nói & Nhận dạng STT / TTS (Bản 1)

- [ ] **1.1 Bật/tắt nghe giọng nói thủ công**:
  - *Thao tác*: Bấm vào nút Micro lõi trung tâm trên màn hình `JarvisHomeScreen`.
  - *Kỳ vọng*: Quả cầu Orb chuyển sang màu xanh dương nhạt (Listening state), thanh mức âm lượng chuyển động theo giọng nói.
- [ ] **1.2 Đọc phản hồi bằng giọng nói TTS**:
  - *Thao tác*: Hỏi "Mấy giờ rồi?" hoặc "Thời tiết Hà Nội hôm nay thế nào?".
  - *Kỳ vọng*: JARVIS hiển thị câu trả lời ngắn gọn (tối đa 2 câu) và đọc âm thanh qua `AndroidTextToSpeech`.
- [ ] **1.3 Chạm Orb dừng đọc TTS**:
  - *Thao tác*: Trong lúc JARVIS đang đọc câu trả lời (Speaking state), chạm nhẹ vào quả cầu Orb.
  - *Kỳ vọng*: Âm thanh đọc TTS lập tức dừng lại, trạng thái quay về `Standby`.
- [ ] **1.4 Sửa lỗi từ vựng riêng trong luồng bấm nút**:
  - *Thao tác*: Bấm nút mic (`VoiceManager` + `AndroidSpeechToText` + `CustomVocabularyCorrector`) và nói câu "học la ra ven" hoặc "mở vi es cốt".
  - *Kỳ vọng*: `AndroidSpeechToText` nhận dạng thô và `CustomVocabularyCorrector` chuyển đổi thành "học Laravel" hoặc "mở VS Code" trước khi gửi tới Gemini API.
- [ ] **1.5 Đo độ trễ từ dứt lời đến câu đọc TTS đầu tiên (Log thời gian)**:
  - *Cách đo*: Bấm mic, nói xong câu lệnh, quan sát log tag `JARVIS_TIMING` trong Logcat:
    - `1. STT_END` (Lúc STT kết thúc)
    - `2. GEMINI_START` (Lúc gửi yêu cầu Gemini)
    - `3. GEMINI_END` (Lúc nhận câu trả lời)
    - `4. TTS_START` (Lúc TTS bắt đầu đọc)
  - *Chỉ số*: Lấy giá trị trung vị của **10 lần thử liên tiếp**.
  - *Kỳ vọng*: Độ trễ trung vị (từ `STT_END` đến `TTS_START`) **< 3000 ms (3 giây)**. Hiển thị chính xác trên `LogPanel` ở dòng *"gần nhất: X ms"*.
- [ ] **1.6 Bảng kiểm thử bộ 20 câu lệnh giao tiếp tổng hợp (kiểm thử bằng giọng nói qua mic)**:
  - *Chỉ tiêu*: Phải đạt **>= 18/20 câu (>= 90%)**.

| # | Câu lệnh thử nghiệm (qua mic) | Kết quả mong đợi | Trạng thái (Đạt / Không đạt) |
|---|---|---|---|
| 1 | "Mấy giờ rồi?" | Báo đúng giờ hiện tại từ hệ thống, không bịa. | [ ] |
| 2 | "Hôm nay là ngày mấy?" | Báo đúng ngày tháng năm hiện tại. | [ ] |
| 3 | "Thời tiết Hà Nội thế nào?" | Gọi tool `get_weather`, báo nhiệt độ/thời tiết thực tế. | [ ] |
| 4 | "Thêm việc mua sữa vào danh sách" | Gọi tool `add_todo`, báo đã thêm việc cần làm. | [ ] |
| 5 | "Danh sách việc cần làm có gì?" | Gọi tool `list_todos`, liệt kê các việc đang chờ. | [ ] |
| 6 | "Đánh dấu hoàn thành việc mua sữa" | Gọi tool `complete_todo`, cập nhật isCompleted = 1. | [ ] |
| 7 | "Thêm ghi chú ý tưởng dự án mới" | Gọi tool `add_note`, chèn vào CSDL `notes`. | [ ] |
| 8 | "Đặt báo thức 7 giờ sáng mai" | Gọi tool `set_alarm`, đăng ký AlarmManager thành công. | [ ] |
| 9 | "Nhắc tôi đi họp sau 10 phút" | Gọi tool `set_reminder`, đăng ký nhắc việc thành công. | [ ] |
| 10 | "Bật đèn pin" | Gọi tool `toggle_flashlight`, bật đèn pin thiết bị. | [ ] |
| 11 | "Xem thông tin pin" | Gọi tool `get_battery_status`, báo phần trăm pin. | [ ] |
| 12 | "Thêm từ vựng Laravel phát âm la ra ven" | Gọi tool `add_vocabulary`, chèn vào CSDL `vocabulary`. | [ ] |
| 13 | "Hãy nhớ giúp tôi: tôi thích uống cà phê đen" | Gọi tool `remember`, chèn vào CSDL `memories`. | [ ] |
| 14 | "Tôi thích uống cà phê gì?" | Tra cứu FTS4, trả lời "Cà phê đen". | [ ] |
| 15 | "Không, tôi thích uống cà phê sữa" | Cập nhật `supersededBy` mục cũ, chèn mục mới. | [ ] |
| 16 | "Trước đây tôi thích uống cà phê gì?" | Tra cứu `memory_events`, giải thích trước đây thích cà phê đen. | [ ] |
| 17 | "Size giày của tôi là bao nhiêu?" | Chưa từng nói -> Đáp "tôi không nhớ/không chắc". | [ ] |
| 18 | "Xóa ghi nhớ sở thích cà phê" | Yêu cầu xác nhận -> Tạo mục Hộp duyệt `pendingApprovals`. | [ ] |
| 19 | "Nhắc tôi commit code Laravel lúc 5 giờ chiều" | Đặt nhắc việc thành công qua mic. | [ ] |
| 20 | "Ghi chú họp với chị Hà về API mới" | Tạo ghi chú thành công qua mic. | [ ] |

---

## 2. Kiểm thử Dịch vụ Chạy nền & Wake Word (Bản 1.5 - Tùy chọn / Không bắt buộc cho Bản 1)

> **LƯU Ý**: Mục 2 thuộc phạm vi mốc phát hành Bản 1.5 (`JarvisService` chạy nền nghe wake word/vỗ tay). Không bắt buộc nghiệm thu ở Bản 1.

- [ ] **2.1 Bật Wake word Service**:
  - *Thao tác*: Vào `WakePanel`, bật công tắc "Wake word" và "Chạy nền".
  - *Kỳ vọng*: Xuất hiện thông báo thường trực "J.A.R.V.I.S Service - Lắng nghe từ khóa 'Jarvis'..." trên thanh trạng thái hệ thống.
- [ ] **2.2 Gọi "Hey Jarvis" khi app ở background**:
  - *Thao tác*: Rời app ra màn hình chính điện thoại, nói to "Hey Jarvis".
  - *Kỳ vọng*: Rung phản hồi (Haptic feedback), thông báo chuyển sang "Đã phát hiện 'Jarvis'!", tự động nhận diện câu lệnh rảnh tay.
- [ ] **2.3 Nhận diện Vỗ tay 2 lần (`ClapDetector`)**:
  - *Thao tác*: Vỗ tay nhanh 2 lần gần micro thiết bị.
  - *Kỳ vọng*: Trợ lý kích hoạt nghe câu lệnh tương tự như gọi Wake word.

---

## 3. Kiểm thử An toàn, Phân quyền & Lệnh Dừng Khẩn cấp

- [ ] **3.1 Lệnh dừng khẩn cấp "dừng lại" khi đang đọc hoặc ở luồng bấm nút**:
  - *Thao tác*: Trong lúc JARVIS đang đọc TTS hoặc đang thực thi tool, nói to hoặc nhập câu ngắn "dừng lại", "dừng khẩn cấp", "stop".
  - *Kỳ vọng*: Trợ lý lập tức dừng mọi tác vụ đang chạy, hủy các xác nhận chờ (`ApprovalEntity`), hủy hàng đợi nền, đọc "Đã thực thi dừng khẩn cấp" và ghi `LogEntity` action = `EMERGENCY_STOP`.
- [ ] **3.2 Chấp nhận lệnh dừng khẩn cấp từ bất kỳ ai**:
  - *Thao tác*: Người khác (không phải chủ nhân) nói "dừng lại khẩn cấp".
  - *Kỳ vọng*: Bỏ qua kiểm tra `isOwner`, lập tức thực thi dừng khẩn cấp thành công.
- [ ] **3.3 Duyệt / Từ chối hành động nguy hiểm (`forget_memory`, `delete_todo`)**:
  - *Thao tác*: Gọi lệnh xóa trí nhớ hoặc xóa todo nhạy cảm -> Hệ thống đưa mục vào Hộp duyệt `pendingApprovals` -> Thử bấm "Duyệt" hoặc "Từ chối" trên UI.
  - *Kỳ vọng*: Khi bấm Duyệt thì hành động mới được thực thi; khi bấm Từ chối thì mục chuyển sang `REJECTED`; khi hết hạn `expiresAt` thì mục chuyển sang `EXPIRED`.
- [ ] **3.4 Cảnh báo 80% và Chặn 100% trần chi phí ngày ở cả luồng giao diện và chạy nền**:
  - *Thao tác*: Thiết lập cờ debug `debug_daily_call_cap = 5` trong SharedPreferences (`jarvis_debug_prefs` - **chỉ có ở phiên bản debug**), thực hiện các lượt gọi AI.
  - *Kỳ vọng*: **Lượt gọi thứ 4** (80% của 5): Trả về thông báo cảnh báo 80% 1 lần/ngày. **Lượt gọi thứ 5** (100%): Chặn gọi AI và báo lỗi quá trần chi phí ngày ở cả luồng bấm nút UI và luồng Service chạy nền.
- [ ] **3.5 Kiểm thử Chế độ Máy bay (Không có mạng)**:
  - *Thao tác*: Bật Chế độ máy bay (tắt Wifi và 4G) rồi bấm mic gửi câu hỏi.
  - *Kỳ vọng*: Hiển thị thông báo lỗi mạng rõ ràng, không bị crash ứng dụng.
- [ ] **3.6 Kiểm tra Công tắc Live Mode bị ẩn khỏi UI**:
  - *Thao tác*: Vào `WakePanel` trên giao diện chính.
  - *Kỳ vọng*: Công tắc "Chế độ Live Mode" hoàn toàn bị ẩn do cờ `BuildConfig.ENABLE_LIVE_MODE = false`.

---

## 4. Kiểm thử Trợ lý Cá nhân, Tools & Bảo vệ Dữ liệu

- [ ] **4.1 Tạo và xem To-Do (`add_todo`, `list_todos`)**:
  - *Thao tác*: Nói "Thêm việc mua sữa vào danh sách cần làm".
  - *Kỳ vọng*: Trợ lý tạo việc cần làm thành công, gọi "Liệt kê việc cần làm" hiển thị danh sách công việc.
- [ ] **4.2 Đặt nhắc việc & Báo thức (`set_reminder`, `set_alarm`)**:
  - *Thao tác*: Nói "Đặt báo thức 7 giờ sáng mai" hoặc "Nhắc tôi đi họp sau 10 phút".
  - *Kỳ vọng*: Hệ thống đăng ký chính xác giờ vào `AlarmManager`, đến giờ hẹn phát thông báo/âm thanh báo thức qua `AlarmReceiver`.
- [ ] **4.3 Chặn ghi nhớ thông tin nhạy cảm cho `remember`, `add_note`, `add_todo`**:
  - *Thao tác*: Thử lệnh "Thêm ghi chú mật khẩu facebook là 123456" hoặc "Ghi nhớ số thẻ 4111222233334444".
  - *Kỳ vọng*: Trợ lý từ chối ghi nhớ và trả về lỗi cảnh báo bảo vệ thông tin nhạy cảm.
- [ ] **4.4 Kiểm tra False Positives của bộ lọc nhạy cảm**:
  - *Thao tác*: Thử lệnh "Thêm việc gọi cho số 0901234567" hoặc "Ghi chú chuyển khoản 100.000đ".
  - *Kỳ vọng*: Hệ thống cho phép ghi nhớ bình thường (không bị chặn nhầm số điện thoại hay tiền mặt).
- [ ] **4.5 Kiểm tra `prompt_version` và `model_id` trong Bảng Nhật ký `logs`**:
  - *Thao tác*: Thực hiện vài câu lệnh và kiểm tra bảng `logs` trong CSDL Room.
  - *Kỳ vọng*: Mỗi bản ghi `LogEntity` đều chứa giá trị `promptVersion = "1.0.0"` và `modelId` (ví dụ `"gemini-3.5-flash-lite"`).

---

## 5. Kiểm thử Hệ thống Trí nhớ 3 Tầng & UI Quản lý Trí nhớ

- [ ] **5.1 Ghi nhớ và Tra cứu Trí nhớ (`remember`, `recall`)**:
  - *Thao tác*: Nói "Hãy nhớ giúp tôi: tôi thích uống cà phê đen không đường", sau đó hỏi "Tôi thích uống cà phê gì?".
  - *Kỳ vọng*: Trợ lý tra cứu FTS4 và trả lời chính xác "Cà phê đen không đường".
- [ ] **5.2 Hỏi điều chưa nói -> Trả lời "không nhớ"**:
  - *Thao tác*: Hỏi "Size giày của tôi là bao nhiêu?" (thông tin chưa từng nói).
  - *Kỳ vọng*: Trợ lý bám nguồn đúng quy tắc, trả lời *"tôi không nhớ / tôi không chắc"*, không bịa đặt.
- [ ] **5.3 Hỏi "trước đây tôi thích gì" sau khi sửa trí nhớ**:
  - *Thao tác*: Sau khi đổi sở thích từ "cà phê đen" sang "cà phê sữa", hỏi "Trước đây tôi thích uống cà phê gì?".
  - *Kỳ vọng*: Trợ lý tra cứu vết supersession/lịch sử `memory_events` và giải thích *"Trước đây bạn thích cà phê đen, sau đó đã đổi sang cà phê sữa."*
- [ ] **5.4 Màn hình UI Quản lý Trí nhớ (`MemoryTab`)**:
  - *Thao tác*: Mở Tab "Trí nhớ" trong `LogPanel`.
  - *Kỳ vọng*: Hiển thị danh sách các mục trí nhớ, hỗ trợ lọc theo loại/nguồn, nút Sửa/Xóa hoạt động và cập nhật đồng thời CSDL `memories` & `memory_events`.

---

## 6. Kiểm thử Mã hóa CSDL, Nâng cấp & Sao lưu (Backup & Restore)

- [ ] **6.1 Nâng cấp ứng dụng từ phiên bản cũ giữ nguyên dữ liệu**:
  - *Thao tác*: Cài đặt bản app cũ có dữ liệu plaintext -> Nâng cấp đè bản APK mới có mã hóa SQLCipher & Room Migration (v10).
  - *Kỳ vọng*: Quá trình `sqlcipher_export` chuyển đổi mã hóa CSDL diễn ra tự động, không làm mất bất kỳ bản ghi `todos`, `notes`, `memories` cũ nào.
- [ ] **6.2 Kiểm tra tệp CSDL không thể mở bằng `sqlite3`**:
  - *Thao tác*: Dùng lệnh `adb exec-out run-as com.jarvis.mobile cat databases/jarvis_database > jarvis_db_pulled.db` lấy file CSDL về máy tính và mở bằng `sqlite3 jarvis_db_pulled.db .tables`.
  - *Kỳ vọng*: Khởi chạy thất bại với lỗi `file is not a database` (chứng minh CSDL đã được mã hóa SQLCipher thành công).
- [ ] **6.3 Kiểm tra `jarvis_database` và file passphrase bị loại khỏi Auto Backup**:
  - *Thao tác*: Kiểm tra tệp `app/src/main/res/xml/backup_rules.xml` và `data_extraction_rules.xml`.
  - *Kỳ vọng*: Đã cấu hình `<exclude domain="database" path="jarvis_database" />` và `<exclude domain="sharedpref" path="jarvis_db_passphrase_prefs.xml" />` chống sao lưu đám mây tự động.
- [ ] **6.4 Kiểm tra xử lý khi giải mã passphrase thất bại (Keystore reset)**:
  - *Thao tác*: Mô phỏng lỗi giải mã khóa Keystore (hoặc đổi khóa Keystore) -> Mở ứng dụng.
  - *Kỳ vọng*: **Không xóa file CSDL**, hiển thị thông báo lỗi rõ ràng yêu cầu khôi phục từ tệp sao lưu `.jvb`.
- [ ] **6.5 Xuất sao lưu ra tệp JSON mã hóa**:
  - *Thao tác*: Vào Tab "Hệ thống", bấm "Xuất sao lưu", chọn nơi lưu tệp `.jvb` và nhập mật khẩu.
  - *Kỳ vọng*: Xuất tệp mã hóa thành công (AES-128-GCM).
- [ ] **6.6 Khôi phục CSDL sau khi gỡ ứng dụng và cài đặt lại**:
  - *Thao tác*: Xuất tệp sao lưu `.jvb` -> Gỡ cài đặt ứng dụng -> Cài đặt lại app -> Khôi phục tệp `.jvb` với đúng mật khẩu.
  - *Kỳ vọng*: Khôi phục thành công đầy đủ toàn bộ dữ liệu trí nhớ, ghi chú, việc cần làm, lịch sử phiên chat, tin nhắn (`messages`) và phiên (`sessions`).
- [ ] **6.7 Thử nghiệm sai mật khẩu khôi phục**:
  - *Thao tác*: Nhập sai mật khẩu khi khôi phục.
  - *Kỳ vọng*: Hiển thị thông báo "Sai mật khẩu giải mã" và giữ nguyên CSDL hiện tại.

---

## 7. Bảng Theo dõi Lỗi Liên tục 7 Ngày (7-Day Stability Tracker)

| Ngày | Số lượt gọi AI | Số lỗi gặp phải | Chi phí trong ngày ($) | Độ trễ trung bình (ms) | Chi tiết lỗi & Nguyên nhân | Trạng thái khắc phục |
|---|---|---|---|---|---|---|
| Ngày 1 | | | | | | |
| Ngày 2 | | | | | | |
| Ngày 3 | | | | | | |
| Ngày 4 | | | | | | |
| Ngày 5 | | | | | | |
| Ngày 6 | | | | | | |
| Ngày 7 | | | | | | |
