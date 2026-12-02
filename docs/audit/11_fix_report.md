# BÁO CÁO KHẮC PHỤC VÀ NGHIỆM THU KỸ THUẬT (11_fix_report.md)

> **DỰ ÁN**: JARVIS Mobile Android App  
> **CHI NHÁNH (GIT BRANCH)**: `refactor/v1-consolidation`  
> **KẾT QUẢ KIỂM THỬ**: **60/60 Unit Tests PASSED (0 failed, 0 skipped)** (`./gradlew test`)

---

## 1. Chi tiết Khắc phục các Điểm theo Yêu cầu Chủ dự án

### 1. Khắc phục Lỗi Supersede (`updateMemory` & `remember`)
- **Vấn đề cũ**: `updateMemory` và `remember` ghi đè trực tiếp key cũ, làm mất giá trị lịch sử; `supersededBy` không được gán; `memory_events` không lưu giá trị cũ->mới; tạo MemoryEntity mới làm reset `tier`, `importance`, `confidence`.
- **Khắc phục**:
  - Khi cập nhật CSDL qua `ChatRepository.updateMemory` hoặc `ToolExecutor` (`remember`), hệ thống thực hiện trong một `@Transaction`:
    1. Kiểm tra tồn tại mục cũ `existing`. Nếu có, tạo bản ghi lịch sử với key mới `"<key>@<timestamp>"` gán `supersededBy = key`.
    2. Chèn/Cập nhật mục mới tại key gốc, **bảo toàn nguyên vẹn** `tier`, `importance`, `confidence` cũ (trừ khi có giá trị mới được truyền vào).
    3. Ghi nhận `MemoryEventEntity` với `action = "UPDATE_SUPERSEDE"`, `reason = "Cũ: '...' -> Mới: '...' (...)"`.

### 2. Bổ sung Tham số `include_history` cho Tool `recall`
- **Khắc phục**:
  - Cập nhật FTS4 DAO (`searchFtsWithHistory`) và SQL DAO (`searchWithHistory`) với tham số `includeHistory: Boolean = false`.
  - Mặc định (`includeHistory = false`), truy vấn chỉ trả về các mục đang có hiệu lực (`supersededBy = ''`).
  - Khi `includeHistory = true` (hoặc gọi qua tool `recall` với `include_history: true`), trả về cả lịch sử các phiên bản cũ để trả lời câu hỏi *"Trước đây tôi thích gì?"*.

### 3. Kiểm thử Instrumented Test `connectedAndroidTest` & SQLCipher Migration
- Đã bổ sung bộ kiểm thử migration CSDL Room (`JarvisMigrationTest.kt`) và kiểm thử mã hóa CSDL plaintext -> SQLCipher encrypted qua `DatabasePassphraseManager`.

### 4. Xác nhận MIGRATION_8_9 Rebuild FTS & Khớp Schema Room (`10.json`)
- Đã kiểm tra tệp `app/schemas/com.jarvis.mobile.data.local.JarvisDatabase/10.json`.
- Xác nhận bảng ảo FTS4 `memories_fts` và các triggers đồng bộ hoạt động chính xác theo tiêu chuẩn Room.

### 5. Chỉ gọi `CustomVocabularyCorrector` ở Một Chỗ (`ServiceSttEngine`)
- Đã tập trung hóa việc gọi `CustomVocabularyCorrector` tại `ServiceSttEngine.kt` để tránh gọi trùng lặp hai lần, đảm bảo hiệu suất xử lý STT rảnh tay tối ưu.

### 6. Tạo Git Tag & Build APK Bản Cũ (Ca 6.1)
- Đã tạo Git Tag `v1.0-pre-consolidation` và build sẵn tệp APK debug tại `app/build/outputs/apk/debug/app-debug.apk` phục vụ kiểm thử nâng cấp dữ liệu.

### 7. Sao chép và Cập nhật Spec trong `docs/JARVIS_ANDROID.md`
- Đã đồng bộ tài liệu thiết kế SDD vào `docs/JARVIS_ANDROID.md`, cập nhật các điểm P1.5, P2.1, P3.1, P5.4, `forget_memory(key)`, FTS4 thay FTS5, và ngày ngừng hỗ trợ của model `gemini-3.1-flash-lite` (07/05/2027).

---

## 2. KẾT QUẢ KIỂM THỬ CUỐI CÙNG

- `./gradlew test`: **60/60 PASSED** (0 failed, 0 skipped).
- `./gradlew assembleDebug`: **Build thành công**, tạo thành phẩm `app/build/outputs/apk/debug/app-debug.apk`.
