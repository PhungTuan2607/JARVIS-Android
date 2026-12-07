# Technical Debt & Architecture Notes (JARVIS V2.0)

Tài liệu ghi nhận các khoản nợ kỹ thuật (Technical Debt) cần được tái cấu trúc và tối ưu trong các phiên bản phát triển tiếp theo của JARVIS Android.

---

## 1. Phụ thuộc vòng giữa các gói (4 cặp Circular Dependency)
Hiện tại dự án có 4 cặp gói phụ thuộc lẫn nhau, vi phạm nguyên tắc Clean Architecture và làm tăng độ phức tạp khi bảo trì:
- **`data` <-> `ui`**: Một số lớp UI truy cập trực tiếp các Data Source/Entity thay vì qua Repository/Use Case; ngược lại một số callback trong data phụ thuộc UI state.
- **`presentation` <-> `ui`**: Phân chia chưa triệt để giữa tầng Presentation (ViewModel, State) và tệp giao diện UI (Compose Composable/Activity).
- **`brain` <-> `data`**: `LocalBrain` vừa gọi DAO/Database trực tiếp vừa được tham chiếu trong Repository/Data layer.
- **`root` <-> `voice`**: Gói gốc (`com.jarvis.mobile`) và gói `voice` tham chiếu chéo lẫn nhau trong quá trình khởi tạo Service và Application context.

*Định hướng khắc phục:* Áp dụng triệt để Clean Architecture (phân tách `domain`, `data`, `presentation`), dùng Dependency Injection (Hilt/Koin) để đảo ngược phụ thuộc (Inversion of Control).

---

## 2. Trùng lặp Interface Speech-To-Text (STT)
Đang tồn tại 2 interface cùng đảm nhiệm chức năng nhận dạng giọng nói:
- `SttEngine`
- `SpeechToTextEngine`

*Định hướng khắc phục:* Gộp 2 interface thành 1 interface duy nhất (ví dụ: `SttEngine` thuộc `domain/voice`), chuẩn hóa contract và cập nhật tất cả implementation (Vosk, Android SpeechRecognizer, Sherpa-ONNX, v.v.).

---

## 3. Trải nghiệm người dùng (UX) đối với nút Wake Word
- **Vấn đề:** Vị trí đặt nút Wake Word / Kích hoạt giọng nói trên một số màn hình chính nằm ở góc trên hoặc vị trí xa tầm với, gây khó khăn khi thao tác bằng 1 tay trên các thiết bị màn hình lớn (phablet / thiết bị gập).
- *Định hướng khắc phục:* Điều chỉnh layout đưa nút Floating Action Button (FAB) hoặc Wake Word Trigger xuống khu vực thumb-zone (1/3 dưới màn hình), hỗ trợ cử chỉ (gesture) hoặc tuỳ chỉnh vị trí nút theo thói quen người dùng.
