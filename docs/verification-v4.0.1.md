# MythicAssets v4.0.1 · Kết quả kiểm thử cục bộ

Đã sửa và tái kiểm tra bảy tình huống của v4.0.0 (4bf1b72). Xem [kế hoạch và hướng dẫn kiểm thử](KE-HOACH-CAI-TIEN-V4.0.1.md). JDK 25, Gradle 9.2.1, Paper API 26.3 build 278, mẫu ItemsAdder 4.0.11 cục bộ.

- Bộ chính đạt 273/273, không có ca bỏ qua. Chín ca mới thuộc V401DraftAndStudioTest và V401EditorAndRenderTest. Kết quả quickCheck đã tính trong tổng.
- Bộ độc lập đạt 19/19, so với 15/19 trước sửa. Giữ cách chọn ca như lần đánh giá v4.0.0.
- Đã xác minh cả JAR plugin và JAR API bằng tác vụ Gradle. Addon mẫu build được. Hai lần build độc lập tạo ra cùng tệp plugin. Không có JAR ItemsAdder trong gói.
- SHA-256 của `MythicAssets-4.0.1-paper-26.x.jar` là `a1db5f6e2a49ff8574e10b35bf0a4af5ec5fb82a9ec0f3707cf555965f39d490`.

## Kết quả theo lỗi

| Mã | Đối chứng sau sửa |
|---|---|
| V4-01 | Phiên cũ nhận xung đột. Hai lần lưu hợp lệ liên tiếp của cùng phiên đạt rev 2 |
| V4-02 | Khi tệp đích bị chặn, không nhận thông báo thành công, revision không tăng. Thử lại sau khắc phục ghi được |
| V4-03 | Mở lại đọc đúng #FF5555 và các trường khác của bản đã lưu. Bản cũ thiếu target_type vẫn nạp được |
| V4-04 | Thư mục thiếu, rỗng, chỉ có README hoặc YAML hỏng đều không tạo ZIP. Pack hợp lệ tạo ZIP |
| V4-05 | Gọi scaffold trùng ID trả FileAlreadyExistsException và giữ nguyên tệp cũ |
| V4-06 | Đổi keyframe, reload và rollback trả đúng vị trí thân cả khi rig đang gắn và khi gắn lại |
| V4-07 | AURA ở 60 block khi REDUCED_FAR và 5 block khi COMBAT_ONLY đều từ 7 hạt xuống 0. RING vẫn hiển thị |

## Kiểm tra tương thích

Tám nhóm lỗi cũ không tái hiện trong các phép thử đã chọn. Với 12 tình huống ItemsAdder, 11 trường hợp nhập và build được, một item bị tắt được bỏ qua đúng dự kiến. Mẫu thực tế nhập được 7 item và 27 font image. Vẫn còn 999 khóa từ điển bị bỏ qua trên mẫu này. Bản vá chưa mở rộng importer.

### MythicAssets verification

| Module | Quick | Passed | Optional skips | Lines | Branches | PIT killed |
|---|---:|---:|---:|---:|---:|---:|
| core | 135 | 162 | 0 | 87.91% | 69.61% | 127/136 (93.38%) |
| paper | 79 | 111 | 0 | 48.32% | 38.58% | 58/63 (92.06%) |

Số ca nhanh đã nằm trong tổng số ca đạt.

PIT chỉ kiểm tra các lớp được chọn. Sau khi chạy Gradle, báo cáo HTML của bộ chính nằm ở `core/build/reports` và `paper/build/reports`. Bộ độc lập chạy riêng trong gói kiểm tra cục bộ.

## Xác minh bản phát hành

[CI](https://github.com/Locgg1712/MythicAssets/actions/runs/52910672185) đạt cả 5 cấu hình Paper API tại commit `e0f4095`. [Workflow Release](https://github.com/Locgg1712/MythicAssets/actions/runs/52911409385) đã tạo [v4.0.1](https://github.com/Locgg1712/MythicAssets/releases/tag/v4.0.1). Sau khi tải lại, cả bốn JAR khớp với `SHA256SUMS.txt`. JAR plugin Paper 26.x dùng Java 25. Plugin Paper 1.21.4+, Core và API dùng Java 21.

## Giới hạn

Chưa chạy trực tiếp máy chủ Paper P01–P09, client Minecraft, hoặc đồng thời nhiều plugin trên mã v4.0.1. Các phép thử editor và model dùng người chơi, entity, display mô phỏng. Kiểm tra trên máy chủ thử nghiệm trước khi thay JAR đang chạy. Khi reload, animation của rig được gắn lại có thể phát lại từ đầu.
