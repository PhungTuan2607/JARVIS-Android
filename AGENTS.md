# JARVIS Android - Agent Guidelines
- **Ngôn ngữ:** Kotlin, Jetpack Compose.
- **Kiến trúc:** MVVM, Clean Architecture.
- **Quy tắc:** Không sửa file trong `build/`. Mọi thay đổi DB phải có Migration. Luôn chạy `./gradlew :app:assembleDebug` sau khi sửa code. Mỗi lượt chỉ sửa trong phạm vi được giao, không refactor file ngoài phạm vi. Trước khi tạo class mới, grep xem đã có class tương tự chưa và báo lại.
- **Context:** Dự án đang trong giai đoạn đóng Cluster 1. Các file quan trọng: `JarvisService.kt`, `ToolExecutor.kt`, `HomeViewModel.kt`.