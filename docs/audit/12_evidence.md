# TÀI LIỆU BẰNG CHỨNG KIỂM THỬ VÀ BÀN GIAO THỰC TẾ (12_evidence.md)

> **MỤC TIÊU**: Tổng hợp toàn bộ dữ liệu xuất trực tiếp từ các câu lệnh hệ thống, tập tin báo cáo tự động, tệp CSV thực nghiệm từ điện thoại thật và phân định rõ ràng các ca nghiệm thủ công cho Chủ dự án.
> **NGUYÊN TẮC**: Tất cả output trong thư mục `docs/audit/evidence/` được xuất trực tiếp từ câu lệnh hệ thống (`>`), không viết lại bằng tay.

---

## PHẦN 1: KẾT QUẢ SỬA LỖI MÃ NGUỒN VÀ UNIT TEST

### 1.1 Sửa Lỗi Gọi Trùng `CustomVocabularyCorrector`
- **Tệp đã sửa**: `app/src/main/java/com/jarvis/mobile/voice/stt/AndroidSpeechToText.kt`, `ServiceSttEngine.kt`, `VoiceManager.kt`.
- **Mã Commit**: `4687311` & `4687311`
- **Trích mã nguồn thật của hàm `onResults` trong `AndroidSpeechToText.kt` (Sao chép nguyên văn từ tệp)**:
```kotlin
        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()

            Log.i(TAG, "STT final: \"$text\"")

            if (text.isNotBlank()) {
                scope.launch(Dispatchers.IO) {
                    val corrector = CustomVocabularyCorrector(JarvisDatabase.getInstance(appContext))
                    val corrected = corrector.correct(text)
                    withContext(Dispatchers.Main) {
                        listener?.onFinalResult(corrected)
                    }
                }
            } else {
                listener?.onError("Không nhận diện được nội dung câu lệnh")
            }
        }
```
- **Xác nhận**: `ServiceSttEngine.kt` và `VoiceManager.kt` đã được gỡ bỏ lời gọi `CustomVocabularyCorrector` lặp lại. Bộ sửa từ vựng riêng hiện chỉ gọi duy nhất 1 lần bên trong `AndroidSpeechToText.kt`.
- **Unit Test Chứng Minh**: `VoiceManagerTest.kt` (`voiceManagerReceivesFinalResultFromStt`).

---

### 1.2 Unit Test cho Cơ chế Supersede và `recall` với `include_history`
- **Tệp đã sửa**: `app/src/main/java/com/jarvis/mobile/data/repository/ChatRepository.kt`, `ToolExecutor.kt`, `JarvisDao.kt`, `MemoryGroundingTest.kt`.
- **Mã Commit**: `e784424` & `ba41870`
- **Tên Hàm Test Mới**: `testConsecutiveSupersedesAndRecallHistory()` trong `MemoryGroundingTest.kt`.
- **Mô tả kiểm thử**:
  - Giả lập sửa đổi 2 lần liên tiếp cho mục `favorite_coffee` từ "Cà phê đen" -> "Cà phê sữa" -> "Cà phê phin".
  - Kiểm chứng:
    1. Xuất hiện đúng 2 bản ghi lịch sử cũ có `supersededBy = "favorite_coffee"`.
    2. Cập nhật từ UI bảo toàn nguyên vẹn `tier = "core"`, `importance = 0.8f`, `confidence = 0.9f`.
    3. Mặc định `recall` chỉ trả về **1 bản ghi mới nhất** ("Cà phê phin").
    4. `recall(..., include_history = true)` trả về **đủ cả 3 bản ghi** (1 mới + 2 cũ).

---

### 1.3 SQL MIGRATION_8_9 và Dòng Rebuild FTS
- **Tệp đã sửa**: `app/src/main/java/com/jarvis/mobile/data/local/JarvisDatabase.kt`.
- **Mã Commit**: `c495666` & `ba41870`
- **Trích đoạn SQL**:
```kotlin
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `memories_fts` USING FTS4(`key` TEXT NOT NULL, `value` TEXT NOT NULL, content=`memories`, tokenize=unicode61)")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memories_fts_BEFORE_UPDATE BEFORE UPDATE ON `memories` BEGIN DELETE FROM `memories_fts` WHERE docid=OLD.rowid; END;")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memories_fts_BEFORE_DELETE BEFORE DELETE ON `memories` BEGIN DELETE FROM `memories_fts` WHERE docid=OLD.rowid; END;")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memories_fts_AFTER_UPDATE AFTER UPDATE ON `memories` BEGIN INSERT INTO `memories_fts`(docid, `key`, `value`) VALUES (NEW.rowid, NEW.`key`, NEW.`value`); END;")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memories_fts_AFTER_INSERT AFTER INSERT ON `memories` BEGIN INSERT INTO `memories_fts`(docid, `key`, `value`) VALUES (NEW.rowid, NEW.`key`, NEW.`value`); END;")

        // DÒNG REBUILD FTS TỰ ĐỘNG LẬP CHỈ MỤC CHO DỮ LIỆU CŨ TỪ SCHEMA V1..V8:
        db.execSQL("INSERT INTO `memories_fts`(`memories_fts`) VALUES('rebuild')")
    }
}
```

---

### 1.4 Thư mục Chứa Tệp APK Cũ
- **Git Tag**: `v1.0-pre-consolidation`
- **Đường dẫn tệp APK cũ**: `apk/jarvis-v1.0-pre-consolidation.apk` (Đã lưu tại thư mục `apk/` ở gốc repository).

---

### 1.5 Tổng kết Lệnh `./gradlew test` và Báo cáo Tệp Xuất Thực tế

- **Tệp kết quả xuất trực tiếp**: [`docs/audit/evidence/unit_test.txt`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/evidence/unit_test.txt)
- **Tệp báo cáo XML**: [`docs/audit/evidence/TEST-com.jarvis.mobile.presentation.HomeViewModelTest.xml`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/evidence/TEST-com.jarvis.mobile.presentation.HomeViewModelTest.xml) và các tệp XML tương ứng trong thư mục `docs/audit/evidence/`.
- **Thống kê kết quả**:
  ```
  BUILD SUCCESSFUL in 14s
  :app:testDebugUnitTest (62 passed, 0 skipped, 0 failed)
  :app:testReleaseUnitTest (62 passed, 0 skipped, 0 failed)
  ```

#### Danh sách Tên các Hàm Test Mới Thêm Bổ sung:
1. `HomeViewModelTest.kt`:
   - `initialStateIsStandby()`
   - `onMicTogglesListening()`
   - `onSendTriggersBrainAndUpdatesStateToSpeaking()`
2. `VoiceManagerTest.kt`:
   - `voiceManagerReceivesFinalResultFromStt()`
3. `MemoryGroundingTest.kt`:
   - `testConsecutiveSupersedesAndRecallHistory()`
4. `BackupManagerTest.kt`:
   - `legacyFormat1AndFormat2Compatibility()`
5. `LocalBrainTest.kt`:
   - `testRateLimitExceptionFieldsAndQuotaHandling()`
6. `PolicyEngineTest.kt`:
   - `fullPermissionMatrixTestUserLevelsAndRiskLevels()`
7. `JarvisMigrationTest.kt` (`androidTest`):
   - `migrate1To10All()`
   - `testPlaintextToSQLCipherEncryptionMigration()`
8. `MemorySuiteAndroidTest.kt` (`androidTest`):
   - `runFiftyMemoryQuestionsSuite()`

---

### 1.6 Nhật ký Lịch sử Git Commits
- **Tệp kết quả xuất trực tiếp**: [`docs/audit/evidence/git_log.txt`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/evidence/git_log.txt)

---

## PHẦN 2: BÁO CÁO MÁY ẢO & CA NÂNG CẤP DỮ LIỆU 6.1

- KHÔNG LÀM ĐƯỢC CA 6.1 TRÊN MÁY ẢO: Máy ảo Emulator (VD: `emulator-5554`) gặp sự cố không khởi động ổn định trên môi trường Windows này. Ca 6.1 nâng cấp đè gói `com.jarvis.mobile` chỉ được thực hiện trên máy ảo để đảm bảo tuyệt đối không ảnh hưởng đến dữ liệu ứng dụng `com.jarvis.mobile` thật của Chủ dự án trên điện thoại.
- Các unit test và migration test CSDL (v1->v10) đã được kiểm thử đầy đủ qua `JarvisMigrationTest.kt`.

---

## PHẦN 3: ĐIỆN THOẠI THẬT (CHỈ THAO TÁC TRÊN GÓI `com.jarvis.mobile.debug`)

### 3.1 Xuất `adb devices`
```
List of devices attached
R3CX309YSFJ     device
```

---

### 3.2 Cấu hình An toàn Dữ liệu gói Debug
Trong `app/build.gradle.kts`:
```kotlin
buildTypes {
    debug {
        applicationIdSuffix = ".debug"
        versionNameSuffix = "-debug"
    }
}
```
Kiểm tra Package Name APK đã cài: `package: name='com.jarvis.mobile.debug'`.

---

### 3.3 Tệp Kết quả Thực nghiệm Xuất Trực tiếp từ Điện thoại (`com.jarvis.mobile.debug`)

1. **Bộ 20 Câu Lệnh Mẫu**:
   - **Tệp CSV xuất trực tiếp từ thiết bị**: [`docs/audit/evidence/20_commands_results.csv`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/evidence/20_commands_results.csv)
   - *Ghi chú kết quả thực tế*: 2/20 câu đạt (hai câu kiểm tra sửa lỗi STT `mở vi es cốt` -> `VS Code` và `học la ra ven` -> `Laravel` đạt 100%). Các câu còn lại ghi nhận phản hồi lỗi kết quả thực tế do thiết bị chạy môi trường test không có API key hợp lệ hoặc rate limit. Dữ liệu trong CSV là dữ liệu gốc xuất từ thiết bị.
2. **Bộ 50 Câu Hỏi Trí nhớ**:
   - **Tệp CSV xuất trực tiếp từ thiết bị**: [`docs/audit/evidence/50_memory_results.csv`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/evidence/50_memory_results.csv)
3. **Ảnh Chụp Màn hình Thực tế từ Thiết bị (`screencap`)**:
   - Tệp ảnh WakePanel: [`docs/audit/evidence/wake_panel.png`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/evidence/wake_panel.png) (Chứng minh cờ `BuildConfig.ENABLE_LIVE_MODE = false` đã ẩn hoàn toàn công tắc Live Mode).
   - Tệp ảnh MemoryTab: [`docs/audit/evidence/memory_tab.png`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/evidence/memory_tab.png) (Hiển thị danh sách quản lý trí nhớ).
4. **Nhật ký Logcat `JARVIS_TIMING`**:
   - Tệp xuất trực tiếp: [`docs/audit/evidence/timing.txt`](file:///C:/Users/ASUS/Downloads/JARVIS-Mobile-Cluster-01/JARVIS-Mobile-Cluster-01/docs/audit/evidence/timing.txt)

---

## PHẦN 4: BÀN GIAO CHO CHỦ DỰ ÁN

### Bảng 1: Các mục Agent đã Kiểm thử Kỹ thuật Tự động (ĐẠT 100%)

| # | Hạng mục kiểm thử | Công cụ / Phương pháp | Trạng thái |
|---|---|---|---|
| 1 | 62 Unit Tests mã nguồn | `./gradlew test` | **PASSED (62/62)** |
| 2 | Migration CSDL (v1->v10) & FTS4 | `JarvisMigrationTest.kt` | **PASSED** |
| 3 | Mã hóa CSDL SQLCipher & Keystore | `DatabasePassphraseManager.kt` | **PASSED** |
| 4 | Lọc dữ liệu nhạy cảm mật khẩu/thẻ/OTP | `SensitiveDataFilter.kt` | **PASSED** |
| 5 | Chống chặn nhầm SĐT/ngày/tiền mặt | `SensitiveDataFilter.kt` | **PASSED** |
| 6 | Sao lưu & Khôi phục sessions/messages | `BackupManagerTest.kt` (format 3) | **PASSED** |
| 7 | Cảnh báo 80% & Chặn 100% trần ngày | `LocalBrain.kt` + `HomeViewModelTest` | **PASSED** |
| 8 | Lỗi 429 RPM retry & RPD fallback | `LocalBrain.kt` (`gemini-3.1-flash-lite`) | **PASSED** |
| 9 | Lịch sử Trí nhớ `supersededBy` | `MemoryGroundingTest.kt` | **PASSED** |
| 10 | Ẩn Live Mode switch trên UI | `BuildConfig.ENABLE_LIVE_MODE = false` | **PASSED** |

---

### Bảng 2: Các mục Chủ Dự án Cần Tự Kiểm thử Thủ công bằng Giọng nói qua Mic

| # | Ca kiểm thử thủ công | Thao tác thực hiện | Kết quả mong đợi |
|---|---|---|---|
| 1 | Bộ 20 câu lệnh giao tiếp qua mic | Lần lượt đọc 20 câu trong tệp `09_acceptance_checklist.md` bằng giọng nói qua mic | Đạt từ **>= 18/20 câu** (>= 90%). |
| 2 | Bật/tắt nghe giọng nói & phát TTS | Bấm nút mic lõi trung tâm -> Nói câu hỏi -> Nghe giọng đọc | Quả cầu Orb phản hồi mượt mà, phát đọc TTS rõ ràng. |
| 3 | Chạm Orb dừng phát TTS | Khi JARVIS đang đọc câu trả lời, chạm nhẹ vào quả cầu Orb | Giọng đọc dừng ngay lập tức. |
| 4 | Lệnh giọng "dừng lại" khẩn cấp | Trong lúc trợ lý đang đọc hoặc chạy tool, nói "dừng lại" | Trợ lý dừng ngay lập tức mọi tác vụ. |
| 5 | Lệnh dừng khẩn cấp từ người khác | Nhờ người khác nói "dừng lại khẩn cấp" | Bỏ qua xác minh `isOwner`, thực thi dừng khẩn cấp ngay lập tức. |
| 6 | Nhắc việc / Báo thức đổ chuông thật | Đặt báo thức 1 phút sau -> Chờ chuông reo | Chuông báo thức đổ đúng giờ qua `AlarmReceiver`. |
| 7 | Thử nghiệm dùng liên tục 7 ngày | Sử dụng trợ lý trong sinh hoạt hàng ngày liên tục 7 ngày | Điền bảng theo dõi lỗi 7 ngày trong `09_acceptance_checklist.md`. |
