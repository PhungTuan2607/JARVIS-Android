# PASS 2: Báo cáo Kiểm toán Giao diện và Phần tử Tương tác (UI & Buttons)

Báo cáo kiểm toán toàn bộ các phần tử tương tác trên giao diện người dùng (UI) của ứng dụng JARVIS Android.

---

## Bảng Kiểm kê Chi tiết Phần tử Tương tác UI

| # | Màn hình / Composable | File:dòng | Nhãn hiển thị / `contentDescription` | Loại | Handler (hàm được gọi) | Chuỗi gọi tới đích | **Phân loại** | Bằng chứng / Ghi chú | Mức tin cậy |
|---|---|---|---|---|---|---|---|---|---|
| 1 | `MainActivity` | `MainActivity.kt:111` | `"Xuất"` / `"Khôi phục"` | Nút nhấn (`TextButton`) | `onClick = { ... vm.exportBackupToUri / importBackupFromUri }` | `HomeViewModel.exportBackupToUri()` / `importBackupFromUri()` -> `BackupManager` -> `BackupCipher` -> Ghi/Đọc mã hóa tệp Uri | **WIRED** | Xuất/khôi phục tệp sao lưu mã hóa thật qua Saf Uri [MainActivity.kt:111] | [Chắc chắn] |
| 2 | `MainActivity` | `MainActivity.kt:125` | `"Hủy"` | Nút nhấn (`TextButton`) | `onClick = { pendingExportUri = null; pendingImportUri = null }` | Đặt lại trạng thái Compose `pendingExportUri`/`pendingImportUri` làm ẩn AlertDialog | **STATE-ONLY** | Đóng hộp thoại nhập mật khẩu sao lưu [MainActivity.kt:125] | [Chắc chắn] |
| 3 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:249` | Kéo xuống màn hình | Thao tác vuốt/kéo (`pointerInput`) | `settle(...)` / `pull.snapTo(...)` | Cập nhật giá trị Animatable `pull` (0f..1f) cuộn hiện bóng thoại lịch sử tin nhắn | **STATE-ONLY** | Thao tác cử chỉ vuốt dọc màn hình [JarvisHomeScreen.kt:249] | [Chắc chắn] |
| 4 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:312` | `onClickLabel = "Mở menu"` | Chạm vào Orb trung tâm | `onOrbTap()` | Khi `OrbState.Speaking` gọi `actions.onStopSpeaking()` -> `HomeViewModel.onStopSpeaking()` -> `VoiceManager.stopTts()` (Dừng đọc TTS). Khi rảnh: đổi trạng thái `menuOpen = !menuOpen` | **WIRED** | Dừng TTS khi đang nói / Đổi trạng thái mở menu vệ tinh [JarvisHomeScreen.kt:312] | [Chắc chắn] |
| 5 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:442` | Nền ngoài menu | Chạm mờ nền | `onClick = { menuOpen = false }` | Cập nhật trạng thái Compose `menuOpen = false` đóng menu vệ tinh | **STATE-ONLY** | Mở/Đóng menu vệ tinh [JarvisHomeScreen.kt:442] | [Chắc chắn] |
| 6 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:490` | `contentDescription = "Wake word"` | Nút tròn vệ tinh | `onClick = { onSatellite(HomePanel.Wake) }` | Đổi trạng thái Compose `panel = HomePanel.Wake`, mở `WakePanel` | **STATE-ONLY** | Mở panel cài đặt Wake word [JarvisHomeScreen.kt:490] | [Chắc chắn] |
| 7 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:490` | `contentDescription = "Đoạn mới"` | Nút tròn vệ tinh | `onClick = { onSatellite(HomePanel.NewChat) }` | Đổi trạng thái Compose `panel = HomePanel.NewChat`, mở `NewChatPanel` | **STATE-ONLY** | Mở panel đoạn chat mới [JarvisHomeScreen.kt:490] | [Chắc chắn] |
| 8 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:490` | `contentDescription = "Nhật ký"` | Nút tròn vệ tinh | `onClick = { onSatellite(HomePanel.Log) }` | Đổi trạng thái Compose `panel = HomePanel.Log`, mở `LogPanel` | **STATE-ONLY** | Mở panel nhật ký [JarvisHomeScreen.kt:490] | [Chắc chắn] |
| 9 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:490` | `contentDescription = "Giọng JARVIS"` | Nút tròn vệ tinh | `onClick = { onSatellite(HomePanel.Voice) }` | Đổi trạng thái Compose `panel = HomePanel.Voice`, mở `VoicePanel` | **STATE-ONLY** | Mở panel cài đặt giọng nói [JarvisHomeScreen.kt:490] | [Chắc chắn] |
| 10 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:490` | `contentDescription = "Bàn phím"` | Nút tròn vệ tinh | `onClick = { onSatellite(HomePanel.Keyboard) }` | Đổi trạng thái Compose `panel = HomePanel.Keyboard`, mở `KeyboardPanel` | **STATE-ONLY** | Mở panel ô nhập bàn phím [JarvisHomeScreen.kt:490] | [Chắc chắn] |
| 11 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:543` | `contentDescription = "Nói"` | Nút tròn Micro lõi | `onClick = { menuOpen = false; actions.onMic() }` | `HomeViewModel.onMic()` -> `JarvisVoiceController.startListening()`/`stopListening()` -> Bắt đầu/dừng thu âm STT trong `VoiceManager` | **WIRED** | Kích hoạt thu âm giọng nói thật [JarvisHomeScreen.kt:543] | [Chắc chắn] |
| 12 | `JarvisHomeScreen` | `JarvisHomeScreen.kt:551` | Bỏ qua cảnh Intro | Chạm toàn màn hình | `onClick = { skipIntro() }` | Tua nhanh hoạt ảnh Intro đến thời điểm 9.2s | **STATE-ONLY** | Bỏ qua hiệu ứng Intro khởi động [JarvisHomeScreen.kt:551] | [Chắc chắn] |
| 13 | `Panels.kt` | `Panels.kt:93` | `"Wake word"` | Công tắc (`Switch`) | `onChange = { onChange(s.copy(enabled = it)) }` | `HomeViewModel.onWakeChange()` -> `SettingsRepository.saveWakeSettings()` -> DataStore `wake_settings` & gửi Intent tới `JarvisService` | **WIRED** | Bật/tắt dịch vụ Wake word thật [Panels.kt:93] | [Chắc chắn] |
| 14 | `Panels.kt` | `Panels.kt:95` | `"Chạy nền"` | Công tắc (`Switch`) | `onChange = { onChange(s.copy(background = it)) }` | `HomeViewModel.onWakeChange()` -> `SettingsRepository.saveWakeSettings()` -> DataStore | **WIRED** | Lưu cấu hình chạy nền DataStore [Panels.kt:95] | [Chắc chắn] |
| 15 | `Panels.kt` | `Panels.kt:97` | `"Chỉ nghe giọng chủ nhân"` | Công tắc (`Switch`) | `onChange = { onChange(s.copy(ownerOnly = it)) }` | `HomeViewModel.onWakeChange()` -> `SettingsRepository.saveWakeSettings()` -> DataStore | **WIRED** | Lưu cấu hình lọc giọng chủ nhân DataStore [Panels.kt:97] | [Chắc chắn] |
| 16 | `Panels.kt` | `Panels.kt:99` | `"Chế độ Live Mode"` | Công tắc (`Switch`) | `onChange = { onChange(s.copy(liveMode = it)) }` | `HomeViewModel.onWakeChange()` -> `SettingsRepository.saveWakeSettings()` -> DataStore & `JarvisService` toggle live mode | **WIRED** | Bật/tắt Gemini Live WebSocket mode [Panels.kt:99] | [Chắc chắn] |
| 17 | `Panels.kt` | `Panels.kt:104` | `"ĐỘ NHẠY"` | Thanh trượt (`Slider`) | `onChange = { onChange(s.copy(sensitivity = it)) }` | `HomeViewModel.onWakeChange()` -> `SettingsRepository.saveWakeSettings()` -> DataStore | **WIRED** | Thay đổi độ nhạy Wake word [Panels.kt:104] | [Chắc chắn] |
| 18 | `Panels.kt` | `Panels.kt:110` | `"Vỗ tay 2 lần"` | Công tắc (`Switch`) | `onChange = { onChange(s.copy(clap = it)) }` | `HomeViewModel.onWakeChange()` -> `SettingsRepository.saveWakeSettings()` -> DataStore | **WIRED** | Bật/tắt nhận diện vỗ tay DataStore [Panels.kt:110] | [Chắc chắn] |
| 19 | `Panels.kt` | `Panels.kt:112` | `"Nút tai nghe Bluetooth"` | Công tắc (`Switch`) | `onChange = { onChange(s.copy(headsetButton = it)) }` | `HomeViewModel.onWakeChange()` -> `SettingsRepository.saveWakeSettings()` -> DataStore | **WIRED** | Bật/tắt nút tai nghe Bluetooth DataStore [Panels.kt:112] | [Chắc chắn] |
| 20 | `Panels.kt` | `Panels.kt:122` | `"Đọc câu trả lời"` | Công tắc (`Switch`) | `onChange = { onChange(s.copy(speak = it)) }` | `HomeViewModel.onVoiceChange()` -> `SettingsRepository.saveVoiceSettings()` -> DataStore | **WIRED** | Bật/tắt đọc âm thanh TTS [Panels.kt:122] | [Chắc chắn] |
| 21 | `Panels.kt` | `Panels.kt:125` | `"ÂM LƯỢNG"` | Thanh trượt (`Slider`) | `onChange = { onChange(s.copy(volume = it)) }` | `HomeViewModel.onVoiceChange()` -> `SettingsRepository.saveVoiceSettings()` -> DataStore | **WIRED** | Thay đổi âm lượng TTS [Panels.kt:125] | [Chắc chắn] |
| 22 | `Panels.kt` | `Panels.kt:127` | `"TỐC ĐỘ ĐỌC"` | Thanh trượt (`Slider`) | `onChange = { onChange(s.copy(rate = ...)) }` | `HomeViewModel.onVoiceChange()` -> `SettingsRepository.saveVoiceSettings()` -> Cập nhật tốc độ đọc `AndroidTextToSpeech` | **WIRED** | Thay đổi tốc độ đọc TTS thật [Panels.kt:127] | [Chắc chắn] |
| 23 | `Panels.kt` | `Panels.kt:138` | `v.label` (Chọn giọng) | Chip lựa chọn | `onClick = { onChange(s.copy(voiceId = v.id)) }` | `HomeViewModel.onVoiceChange()` -> Lưu `voiceId` vào DataStore | **WIRED** | Chọn giọng TTS mặc định [Panels.kt:138] | [Chắc chắn] |
| 24 | `Panels.kt` | `Panels.kt:148, 156` | `"Từ chuẩn"` / `"Phát âm sai"` | Ô nhập văn bản | `onValueChange = { vocabTerm = it }` / `vocabForms = it` | Cập nhật biến trạng thái Compose cục bộ `vocabTerm`, `vocabForms` | **STATE-ONLY** | Ô nhập dữ liệu từ vựng [Panels.kt:148] | [Chắc chắn] |
| 25 | `Panels.kt` | `Panels.kt:163` | `"Lưu từ vựng"` | Nút nhấn (`PrimaryButton`) | `onClick = { onAddVocabulary(...) }` | `HomeViewModel.onAddVocabulary()` -> `ToolExecutor.execute("add_vocabulary")` -> `JarvisDatabase.vocabularyDao().insert(VocabularyEntity)` | **WIRED** | Thêm từ vựng vào SQLite CSDL [Panels.kt:163] | [Chắc chắn] |
| 26 | `Panels.kt` | `Panels.kt:178` | `"Đăng ký mẫu giọng mới"` | Nút nhấn (`PrimaryButton`) | `onClick = { onEnrollOwnerVoice { res -> enrollMsg = res } }` | `HomeViewModel.onEnrollOwnerVoice()` -> có comment `// TODO (Bản 1.5)` -> Trả về thông báo tĩnh `"Tính năng đăng ký giọng chủ nhân sẽ có trong phiên bản tiếp theo..."` mà không thu âm hay lưu CSDL | **PARTIAL** | Nút bấm không kích hoạt luồng thu âm mẫu giọng thật, chỉ trả về chuỗi thông báo [Panels.kt:178, HomeViewModel.kt:417] | [Chắc chắn] |
| 27 | `Panels.kt` | `Panels.kt:206` | `"Bắt đầu đoạn mới"` | Nút nhấn (`PrimaryButton`) | `onClick = { actions.onNewSession(); closeAll() }` | `HomeViewModel.onNewSession()` -> `ChatRepository.startNewSession()` -> Tạo và lưu `SessionEntity` mới trong Room DB | **WIRED** | Tạo phiên trò chuyện mới [Panels.kt:206] | [Chắc chắn] |
| 28 | `Panels.kt` | `Panels.kt:233` | `"Hỏi J.A.R.V.I.S..."` | Ô nhập văn bản | `onValueChange = { text = it }` | Cập nhật biến trạng thái Compose cục bộ `text` | **STATE-ONLY** | Ô nhập tin nhắn bàn phím [Panels.kt:233] | [Chắc chắn] |
| 29 | `Panels.kt` | `Panels.kt:244` | `contentDescription = "Gửi"` | Nút nhấn biểu tượng | `onClick = { send() }` / `IME Send` | `actions.onSend(text)` -> `HomeViewModel.onSend()` -> `ChatRepository` -> `LocalBrain.ask()` (Gemini API) -> Ghi tin nhắn & phản hồi vào CSDL | **WIRED** | Gửi tin nhắn và gọi AI Gemini thật [Panels.kt:244] | [Chắc chắn] |
| 30 | `LogPanel.kt` | `LogPanel.kt:112` | `"Hội thoại"` / `"Hệ thống"` | Tab lựa chọn | `onClick = { tab = i }` | Cập nhật trạng thái Compose `tab = i` chuyển giữa 2 tab | **STATE-ONLY** | Chuyển tab nhật ký [LogPanel.kt:112] | [Chắc chắn] |
| 31 | `LogPanel.kt` | `LogPanel.kt:135` | `"Tìm trong các đoạn chat"` | Ô nhập tìm kiếm | `onValueChange = { actions.onSearch(query) }` | `HomeViewModel.onSearch(query)` -> `ChatRepository.getAllSessions()` -> Truy vấn `ChatDao.searchSessions()` trong CSDL | **WIRED** | Tìm kiếm đoạn chat CSDL [LogPanel.kt:135] | [Chắc chắn] |
| 32 | `LogPanel.kt` | `LogPanel.kt:152` | Dòng phiên chat | Dòng danh sách (Click / LongClick) | `onClick = { actions.onOpenPreview(s.id) }` / `onLongClick = { sheetFor = s }` | `onClick` -> `HomeViewModel.onOpenPreview()` -> Tải lịch sử tin nhắn CSDL. `onLongClick` -> Mở `SessionActionsSheet` | **WIRED** | Tải xem trước đoạn chat từ CSDL / Mở bảng thao tác [LogPanel.kt:152] | [Chắc chắn] |
| 33 | `LogPanel.kt` | `LogPanel.kt:164` | `"Đoạn mới"` | Nút nổi | `onClick = { actions.onNewSession(); onResumed() }` | `HomeViewModel.onNewSession()` -> `ChatRepository.startNewSession()` -> Tạo phiên mới trong Room CSDL | **WIRED** | Tạo phiên trò chuyện mới [LogPanel.kt:164] | [Chắc chắn] |
| 34 | `LogPanel.kt` | `LogPanel.kt:293` | `contentDescription = "Quay lại"` | Nút nhấn biểu tượng | `onClick = onBack` -> `actions.onClosePreview()` | `HomeViewModel.onClosePreview()` -> Đặt `preview = null` | **STATE-ONLY** | Đóng xem trước đoạn chat [LogPanel.kt:293] | [Chắc chắn] |
| 35 | `LogPanel.kt` | `LogPanel.kt:295` | `contentDescription = "Đổi tên hoặc xóa"` | Nút nhấn biểu tượng | `onClick = { sheet = true }` | Đặt trạng thái Compose `sheet = true` mở Bảng thao tác phiên | **STATE-ONLY** | Mở bảng sửa/xóa phiên [LogPanel.kt:295] | [Chắc chắn] |
| 36 | `LogPanel.kt` | `LogPanel.kt:318` | `"Tiếp tục đoạn này"` | Nút nhấn (`PrimaryButton`) | `onClick = onResume` -> `actions.onResumeSession(s.id)` | `HomeViewModel.onResumeSession()` -> `ChatRepository.resumeSession()` -> Đặt lại phiên hoạt động hiện tại trong CSDL | **WIRED** | Khôi phục phiên trò chuyện CSDL [LogPanel.kt:318] | [Chắc chắn] |
| 37 | `LogPanel.kt` | `LogPanel.kt:333` | Lớp mờ Bảng thao tác | Chạm mờ nền | `onClick = onDismiss` | Đóng Bảng thao tác phiên `SessionActionsSheet` | **STATE-ONLY** | Đóng Bảng thao tác [LogPanel.kt:333] | [Chắc chắn] |
| 38 | `LogPanel.kt` | `LogPanel.kt:345` | `"ĐỔI TÊN"` | Ô nhập văn bản | `onValueChange = { name = it }` | Cập nhật trạng thái Compose cục bộ `name` | **STATE-ONLY** | Ô nhập đổi tên đoạn chat [LogPanel.kt:345] | [Chắc chắn] |
| 39 | `LogPanel.kt` | `LogPanel.kt:358` | `"Hủy"` | Nút viền | `onClick = onDismiss` | Đóng Bảng thao tác phiên | **STATE-ONLY** | Hủy đổi tên đoạn chat [LogPanel.kt:358] | [Chắc chắn] |
| 40 | `LogPanel.kt` | `LogPanel.kt:359` | `"Lưu tên"` | Nút nhấn | `onClick = { ... onRename }` | `HomeViewModel.onRenameSession(id, name)` -> `ChatRepository.renameSession()` -> Cập nhật tiêu đề trong Room DB | **WIRED** | Lưu đổi tên đoạn chat vào CSDL [LogPanel.kt:359] | [Chắc chắn] |
| 41 | `LogPanel.kt` | `LogPanel.kt:365` | `"Xóa đoạn chat"` | Dòng nút bấm (Xác nhận 2 bước) | `onClick = { if (confirmDelete) onDelete() else confirmDelete = true }` | Lần 1: Đổi nhãn nút. Lần 2: `HomeViewModel.onDeleteSession(id)` -> `ChatRepository.deleteSession()` -> Xóa phiên khỏi Room DB | **WIRED** | Xóa đoạn chat khỏi CSDL [LogPanel.kt:365] | [Chắc chắn] |
| 42 | `LogPanel.kt` | `LogPanel.kt:410` | `"DỪNG KHẨN CẤP"` | Nút nhấn lớn | `onClick = actions::onEmergencyStop` | `HomeViewModel.onEmergencyStop()` -> Hủy job gửi tin, dừng phát TTS, tắt Wake word service, chuyển trạng thái về `Standby` | **WIRED** | Thực thi dừng khẩn cấp toàn bộ tác vụ [LogPanel.kt:410] | [Chắc chắn] |
| 43 | `LogPanel.kt` | `LogPanel.kt:416` | `"Xuất sao lưu"` | Nút viền | `onClick = actions::onExportBackup` | `HomeViewModel.onExportBackup()` -> Phát `BackupEvent.RequestExport` -> `MainActivity` mở SAF tạo tệp mã hóa | **WIRED** | Kích hoạt luồng xuất sao lưu CSDL [LogPanel.kt:416] | [Chắc chắn] |
| 44 | `LogPanel.kt` | `LogPanel.kt:417` | `"Khôi phục"` | Nút viền | `onClick = actions::onRestoreBackup` | `HomeViewModel.onRestoreBackup()` -> Phát `BackupEvent.RequestImport` -> `MainActivity` mở SAF giải mã khôi phục | **WIRED** | Kích hoạt luồng khôi phục sao lưu CSDL [LogPanel.kt:417] | [Chắc chắn] |
| 45 | `LogPanel.kt` | `LogPanel.kt:434` | `"Từ chối"` (Mục chờ duyệt) | Nút viền | `onClick = { actions.onRejectAction(item.id) }` | `HomeViewModel.onRejectAction(id)` -> `ToolExecutor.rejectApproval(id)` -> Cập nhật CSDL `ApprovalDao` thành `'REJECTED'` | **WIRED** | Từ chối mục chờ duyệt trong CSDL [LogPanel.kt:434] | [Chắc chắn] |
| 46 | `LogPanel.kt` | `LogPanel.kt:435` | `"Duyệt"` (Mục chờ duyệt) | Nút nhấn | `onClick = { actions.onApproveAction(item.id) }` | `HomeViewModel.onApproveAction(id)` -> `ToolExecutor.executeApproved(id)` -> Thực thi tool và cập nhật CSDL `ApprovalDao` thành `'APPROVED'` | **WIRED** | Duyệt và thực thi tool trong CSDL [LogPanel.kt:435] | [Chắc chắn] |
| 47 | `LogPanel.kt` | `LogPanel.kt:468` | `"Xóa mẫu giọng chủ nhân"` | Dòng nút bấm | `onClick = actions::onDeleteVoicePrint` | `HomeViewModel.onDeleteVoicePrint()` -> `SpeakersDatabase.speakerDao().deleteOwnerSpeaker()` -> Xóa mẫu giọng khỏi `speakers.db` | **WIRED** | Xóa mẫu giọng chủ nhân khỏi CSDL [LogPanel.kt:468] | [Chắc chắn] |

---

## Các Mục Bổ sung Bắt buộc

### A. Màn hình và Điều hướng
1. **Kiến trúc UI chính hiện tại**:
   - `MainActivity.kt` thiết lập chủ đề `JarvisTheme` và nạp duy nhất màn hình `JarvisHomeScreen(ui = uiState, actions = vm)` với `vm: HomeViewModel = viewModel()`.
   - Màn hình chính `JarvisHomeScreen.kt` tích hợp quả cầu `VoiceOrb`, 5 nút vệ tinh trôi và các bảng thông tin nội dung (`WakePanel`, `VoicePanel`, `NewChatPanel`, `KeyboardPanel`, `LogPanel`).
2. **Cơ chế chuyển màn hình**:
   - Ứng dụng **không sử dụng** thư viện Jetpack Navigation hay Navigation3.
   - Chuyển đổi giao diện được thực hiện hoàn toàn bằng quản lý trạng thái Compose cục bộ (`shownPanel`, `tab`, `sheetFor`, `preview`).
3. **Phát hiện Hai Lớp UI Song song (Parallel UI Layers)**:
   - **Lớp UI 1 (ĐANG SỬ DỤNG LÚC CHẠY THỰC TẾ)**: `ui/home/` (`JarvisHomeScreen.kt`, `Panels.kt`, `LogPanel.kt`) kết nối trực tiếp với `HomeViewModel.kt`. Lớp này được `MainActivity.kt` nạp và chạy thực tế.
   - **Lớp UI 2 (MẤT NỐI / KHÔNG ĐƯỢC GỌI TỪ ĐÂU)**:
     - Class `JarvisViewModel.kt` (trong package `presentation/`) định nghĩa một ViewModel độc lập quản lý `JarvisUiState`. `JarvisViewModel` **KHÔNG ĐƯỢC** `MainActivity` hay bất kỳ Composable nào trong `app/src/main` khởi tạo hay sử dụng (chỉ được gọi trong tệp unit test `JarvisViewModelTest.kt`).
     - Tệp `JarvisScreen.kt`, `ActivityDialog.kt`, `VoiceSettingsDialog.kt` (được nhắc đến như dự đoán trong một số tài liệu bản nháp cũ) **HOÀN TOÀN KHÔNG TỒN TẠI** trong cây thư mục mã nguồn repo.

---

### B. Tổng kết Nút và Phần tử Tương tác

| Phân loại | Số lượng | Mô tả ngắn |
|---|---|---|
| **WIRED** | **25** | Nút/Công tắc/Hành động đã nối hoàn chỉnh tới CSDL, Gemini API, Settings DataStore, VoiceManager hoặc Backup |
| **PARTIAL** | **1** | Nút "Đăng ký mẫu giọng mới" (`Panels.kt:178`): gọi `HomeViewModel.onEnrollOwnerVoice()`, có comment `// TODO (Bản 1.5)` và chỉ trả về chuỗi thông báo tĩnh chưa có UI thu âm 3 câu mẫu |
| **DUMMY** | **0** | Không có nút nào bị rỗng `onClick = {}` hay trang trí hoàn toàn không có handler |
| **STATE-ONLY** | **21** | Đổi tab, mở/đóng panel, hủy dialog, nhập text cục bộ, tua hiệu ứng intro |
| **ORPHAN** | **14** | 9 hàm công khai trong `JarvisViewModel.kt` không có UI gọi + 5 hàm DAO mất nối từ PASS 1 |

---

### C. Danh sách DUMMY và PARTIAL (Sắp theo Mức độ Nghiêm trọng)

1. **[PARTIAL] Nút "Đăng ký mẫu giọng mới" trong `VoicePanel`** (Mức độ nghiêm trọng: **TRUNG BÌNH**)
   - **Vị trí**: `app/src/main/java/com/jarvis/mobile/ui/home/Panels.kt:178`
   - **Handler**: `HomeViewModel.onEnrollOwnerVoice()` (`HomeViewModel.kt:417`)
   - **Mô tả vấn đề**: Nút hiển thị rõ ràng trên giao diện cài đặt giọng nói. Khi người dùng bấm vào, ViewModel gọi handler chứa comment `// TODO (Bản 1.5): Triển khai luồng thu âm đa cụm từ...` và chỉ trả về chuỗi thông báo: *"Tính năng đăng ký giọng chủ nhân sẽ có trong phiên bản tiếp theo. Vui lòng chờ cập nhật."* mà không kích hoạt luồng thu âm 3 câu mẫu hay trích xuất embedding lưu vào `speakers.db`.

---

### D. Màn hình và Nút mà Spec Yêu cầu nhưng CHƯA CÓ trong UI

1. **Màn hình Quản lý Trí nhớ (`memory_items`)** (Spec mục 4.2 & 4.2.1):
   - **Yêu cầu spec**: Màn hình xem, sửa, xóa các mục trí nhớ dài hạn, lọc theo loại/nguồn/độ tin cậy và xem các mục `inferred` để duyệt.
   - **Trạng thái**: **[CHƯA CÓ]**. Từ khóa đã tìm kiếm: `MemoryScreen`, `MemoryManagement`, `MemoryPanel`, `@Composable fun Memory`.

2. **Màn hình Quyền và Cảm biến (`sensor_permissions`)** (Spec mục 6.7 & 5.8):
   - **Yêu cầu spec**: Màn hình quản lý quyền cảm biến, chọn chế độ (`tắt` / `hỏi mỗi lần` / `cho phép theo ngữ cảnh`) và công tắc một chạm "tắt tất cả cảm biến".
   - **Trạng thái**: **[CHƯA CÓ]**. Từ khóa đã tìm kiếm: `SensorPermission`, `PermissionScreen`, `SensorsPanel`, `disableAllSensors`.

3. **Màn hình Hộp duyệt riêng (Approval Inbox)** (Spec mục 6.6):
   - **Yêu cầu spec**: Màn hình/Hộp thư riêng cho các mục chờ duyệt (`approvals` table) có danh sách, chi tiết, bộ lọc và thời gian hết hạn.
   - **Trạng thái**: **[MỘT PHẦN]**. Hiện tại danh sách duyệt chỉ được nhúng thành một Card nhỏ nằm bên trong `LogPanel` (`SystemTab`), chưa phải màn hình/hộp thư duyệt riêng biệt.

4. **Nút Mute phần mềm / Mute cứng riêng trên Top bar** (Spec mục 3.8):
   - **Yêu cầu spec**: Nút Mute luôn hiển thị trên UI chính, bấm được ngay không cần xác thực để tắt ngắt mic.
   - **Trạng thái**: **[MỘT PHẦN]**. Việc bật/tắt Mute hiện phụ thuộc vào Intent dịch vụ `JarvisService.ACTION_TOGGLE_MUTE` hoặc công tắc trong `WakePanel`, thiếu nút Mute trực quan riêng biệt trên thanh giao diện chính.
