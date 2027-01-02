# Hướng dẫn đo độ trễ giọng nói (LƯỢT J5a)

Công cụ `LatencyTracer` chỉ hoạt động trên bản **debug** (`BuildConfig.DEBUG == true`) và tắt hoàn toàn trên bản release.

## Cách chạy trên máy thật (ví dụ S24 Ultra)
1. Cài bản `debug` mới nhất lên thiết bị.
2. Mở terminal trên máy tính và lọc logcat theo tag `LatencyTracer`:
   ```bash
   adb logcat -c
   adb logcat -s LatencyTracer:D
   ```
3. Nói 10–20 câu lệnh thật (bao gồm câu hỏi ngắn, câu hỏi có gọi tool như thời tiết/nhắc nhở, và câu hỏi ngoại tuyến local Qwen).
4. Mỗi lượt kết thúc (`TTS_END`) sẽ in đúng 1 dòng dạng:
   ```text
   turn=1 stt=420ms llm_ttft=680ms to_tts=95ms tts=2100ms total=3295ms
   ```

## Bảng ghi kết quả mẫu
| STT | Câu lệnh | Route (Cloud/Local) | `stt` (ms) | `llm_ttft` (ms) | `to_tts` (ms) | `tts` (ms) | `total` (ms) | Ghi chú |
|---:|---|---|---:|---:|---:|---:|---:|---|
| 1 | "Thời tiết Hà Nội hôm nay?" | Cloud | | | | | | |
| 2 | "Mấy giờ rồi?" | Local/Cloud | | | | | | |
| 3 | "Nhắc tôi họp lúc 3 giờ" | Cloud | | | | | | |
