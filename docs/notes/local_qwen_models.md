# Hướng dẫn chép model GGUF cục bộ vào thiết bị (LƯỢT J6b)

Model mặc định hiện tại vẫn là **`qwen2.5-1.5b-instruct-q4_k_m.gguf`**. Các preset Qwen3 4B (`Q4_K_M`, `Q5_K_M`, `Q6_K`) chỉ dùng để thử nghiệm/benchmark thủ công.

## Đường dẫn trên máy
```text
/data/data/com.jarvis.mobile.debug/files/models/<ten-file>.gguf
```

Tên file theo `LocalModelConfig`:
- `qwen2.5-1.5b-instruct-q4_k_m.gguf` *(mặc định)*
- `qwen3-4b-q4_k_m.gguf`
- `qwen3-4b-q5_k_m.gguf`
- `qwen3-4b-q6_k.gguf`

## Cách chép bằng `adb` (bản debug)
```bash
adb push qwen3-4b-q4_k_m.gguf /data/local/tmp/qwen3-4b-q4_k_m.gguf
adb shell "run-as com.jarvis.mobile.debug mkdir -p files/models"
adb shell "run-as com.jarvis.mobile.debug cp /data/local/tmp/qwen3-4b-q4_k_m.gguf files/models/qwen3-4b-q4_k_m.gguf"
adb shell "rm -f /data/local/tmp/qwen3-4b-q4_k_m.gguf"
```

## Chạy benchmark
Sử dụng `LocalModelBenchmarkRunner.run(context, LocalModelConfig.QWEN3_4B_Q4_K_M)` (chỉ khả dụng ở bản `debug`) để xem:
- thời gian nạp (`loadTimeMs`)
- tốc độ ước tính (`approxTokensPerSec`)
- RAM đỉnh JVM (`peakRamMb`)
- nguyên văn lỗi nạp (`verbatimLoadError`) để phân biệt lỗi kiến trúc/tensor với lỗi thiếu RAM (`OutOfMemoryError`).
