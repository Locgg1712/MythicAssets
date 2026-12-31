# MythicAssets v4.0.1 · Bản vá cho bảy lỗi của v4.0.0

**Trạng thái** — [Đã phát hành v4.0.1](https://github.com/Locgg1712/MythicAssets/releases/tag/v4.0.1) ngày 31/12/2026. Xem [kết quả kiểm thử](verification-v4.0.1.md). Mục tiêu là bảo vệ công việc của tác giả, loại bỏ pack không hợp lệ và hiển thị đúng nội dung sau khi thay build.

| Phạm vi | Quyết định |
|---|---|
| Phiên bản | Chỉ tăng từ 4.0.0 lên 4.0.1. Mỗi kế hoạch gói gọn trong một bản cập nhật |
| Tương thích | Giữ API 4.0, schema pack 1 và định dạng dữ liệu 3. Không yêu cầu đổi cấu trúc pack |
| Ưu tiên | Xử lý bốn lỗi P1 liên quan bản nháp và đóng gói, sau đó ba lỗi P2 liên quan tạo tệp, cache và hiệu ứng |
| Ngoài phạm vi | Thêm loại entity, emote, hiệu ứng hoặc định dạng nhập mới. Không thay đổi quy tắc phân phối pack |

## 1. Bản nháp và Creator Editor

### V4-01 · P1 · Tránh mất thay đổi khi hai người cùng sửa

**Tình huống cũ.** Alice và Bob mở cùng bản nháp ở revision 0. Alice đổi màu sang đỏ và lưu. Bob chỉ tăng thời lượng rồi lưu. Editor lấy revision mới nhất khi Bob bấm Save, nên store chấp nhận bản của Bob và thay màu đỏ bằng trắng.

**Thay đổi.** `VisualEditorSession.open` đọc nội dung cùng revision từ một bản ghi. Khi lưu, `DraftLockStore` so sánh revision giữ trong phiên với revision hiện tại. Chỉ sau khi lưu thành công phiên mới chuyển sang revision mới. Nếu xung đột, giữ nguyên thay đổi chưa lưu và báo người đã lưu trước.

**Kiểm tra.** Dùng hai tài khoản mở `/ma editor effect shared`. Alice đổi màu, Bob tăng thời lượng rồi lần lượt bấm Save. Bob phải nhận cảnh báo và vẫn thấy 50 tick trong phiên của mình. Kiểm tra tệp còn màu của Alice. Để áp thay đổi của Bob, ghi lại thông số chưa lưu, mở lại bản mới nhất và chỉnh lại thời lượng. Bản vá chưa tự gộp hai bản nháp.

### V4-02 · P1 · Không báo thành công khi ghi đĩa thất bại

**Thay đổi.** `saveAndPersist` kiểm tra revision, chuẩn bị bản sao, ghi tệp tạm cùng thư mục rồi thay tệp đích. Chỉ sau khi thay tệp thành công mới cập nhật bộ nhớ. Nếu hệ thống tệp không hỗ trợ đổi tên nguyên tử, dùng thao tác thay thế thông thường. Editor báo chưa lưu, ghi log và giữ phiên để thử lại. Nếu kho nháp không đọc được lúc khởi động, Editor từ chối mở và lệnh tạo nháp hay kích hoạt thông thường cũng dừng.

**Kiểm tra.** Trong thư mục thử, làm đường dẫn cha không ghi được. Bấm Save, kiểm tra chưa xuất hiện thông báo thành công và revision không tăng. Khôi phục quyền ghi rồi lưu lại từ chính phiên đó. Đọc tệp từ store mới và xác nhận revision tăng đúng một lần. Lặp lại với tệp JSON hỏng và xác nhận tệp gốc còn nguyên.

**Khắc phục khi vận hành.** Giữ cửa sổ biên tập mở nếu lỗi ghi xảy ra. Kiểm tra dung lượng và quyền của thư mục chứa `draft-locks.json`. Nếu JSON hỏng từ lúc khởi động, đóng máy chủ, sao lưu tệp lỗi, phục hồi bản tốt và khởi động lại.

### V4-03 · P1 · Mở lại đúng nội dung đã lưu

**Thay đổi.** Khi mở cùng ID, Editor phục hồi màu, thời lượng, particle, âm lượng, vị trí neo và tỷ lệ hitbox. Reset quay về trạng thái lúc mở. Bản nháp từ v4.0.0 thiếu `target_type` vẫn đọc được. Lần lưu thành công tiếp theo ghi loại effect hoặc model của phiên đó. Sau đó mở sai loại sẽ bị từ chối. Nếu bản ghi là YAML pack, thiếu trường hoặc chứa giá trị không hợp lệ, Editor giữ bản gốc.

**Kiểm tra.** Tạo bản nháp màu `#FF5555`, lưu rồi khởi động lại. Mở lại đúng ID, kiểm tra cả sáu giá trị, sửa một trường rồi Reset. Thử mở cùng ID bằng `/ma editor model shared` sau khi đã lưu kiểu effect. Không được ghi đè nội dung cũ.

## 2. Creator Studio

### V4-04 · P1 · Chặn đóng gói sai

`CreatorStudioPipeline.auditPack` kiểm tra tệp `pack.yml` và yêu cầu loader trả về đúng thư mục đích. `packageAndSign` dừng khi audit thất bại. Hai lệnh cần kiểm tra là `/ma studio audit <pack>` và `/ma studio package <pack> 1.0.0`.

| Dữ liệu thử | Kết quả bắt buộc |
|---|---|
| Không tồn tại thư mục | `STUDIO_PACK_NOT_FOUND` |
| Thư mục rỗng hoặc chỉ có README | `STUDIO_MISSING_MANIFEST` |
| Gói loader bỏ qua, ví dụ thư mục ẩn | Báo lỗi, thường là `STUDIO_PACK_NOT_LOADED` |
| YAML sai | Giữ chẩn đoán của loader để người sửa tìm được lỗi |
| Pack mẫu hợp lệ | PASS và tạo ZIP cùng manifest |

Kiểm tra trong thư mục xuất riêng. Mỗi ca thất bại phải để nguyên các bản phát hành có sẵn và không tạo thêm ZIP hay manifest.

### V4-05 · P2 · Bảo vệ tệp khi tạo lại bản nháp

Hàm core `CreatorStudioPipeline.scaffoldDraft` dùng `CREATE_NEW` khi tạo `pack.yml`. Lần gọi trùng ID trả `FileAlreadyExistsException`. Đây là thay đổi của hàm core, không phải lệnh mới. Kiểm thử tạo tệp, bổ sung `effects.ring`, tạo lại cùng ID và so sánh nguyên văn nội dung trước và sau. Tác giả muốn tạo biến thể cần dùng ID khác.

## 3. Model và hiệu ứng

### V4-06 · P2 · Làm mới tư thế sau reload và rollback

Trước đây, sửa keyframe mà giữ nguyên tên model, animation và tick khiến engine tái sử dụng tư thế cũ. `StandaloneModelEngine` nay xóa cache khi nạp lại hoặc thay định nghĩa, tháo display cũ rồi gắn lại model cho entity hợp lệ. Model bị xóa sẽ được dọn khỏi entity. Nếu animation cũ vẫn tồn tại, engine phát lại từ đầu. Tư thế dừng được giữ ở trạng thái dừng.

**Kiểm tra.** Dùng bản sao `guardian_golem.bbmodel` và sửa Y của keyframe đầu từ 0 thành 16. Tư thế thân tăng từ 0,4375 lên 1,4375 block mà không cần xóa cache thủ công. Trả lại model cũ rồi reload, Y phải về 0,4375. Xóa model khỏi danh sách rồi kiểm tra số rig, display và cache về 0. Thử cả lúc entity còn gắn model và khi tháo rồi gắn lại.

### V4-07 · P2 · Đồng bộ quyết định giảm hiệu ứng

`EffectManager.renderFrame` và `shouldRenderForViewer` dùng chung quy tắc của `PerformanceBudgetGuard`. Chỉ sau khi quyết định cho phép hiển thị mới tính mật độ hạt. Giữ cách phân loại RING là cảnh báo chiến đấu trong bộ render này. Hình học đòn boss có luồng riêng.

| Mức tải | AURA cách 5 block | AURA cách 60 block |
|---|---:|---:|
| FULL | 20 → 20 | 20 → 20 |
| REDUCED_FAR | 20 → 20 | 7 → 0 |
| COMBAT_ONLY | 7 → 0 | 0 → 0 |

Bảng so sánh số hạt trước và sau cho AURA 20 điểm, tầm nhìn 80 block, một người xem mô phỏng. Kiểm thử thêm mốc 16, 40 và 41 block. Kiểm tra RING còn hiển thị khi tải cao. Các con số này không đo FPS client hay lưu lượng mạng.

## 4. Kiểm thử hồi quy và xác nhận phát hành

Hai lớp kiểm thử mới là `V401DraftAndStudioTest` và `V401EditorAndRenderTest`. Có thể chạy riêng bằng JDK 25 từ gốc repo.

```bash
./gradlew :core:test --tests '*V401DraftAndStudioTest' :paper:test --tests '*V401EditorAndRenderTest'
./gradlew clean quickCheck check jacocoTestReport mutationTest
python3 tools/refactor_guard.py report
(cd examples/sample-addon && ../../gradlew clean build)
```

Để chạy ca tương thích tùy chọn, đặt JAR ItemsAdder được cấp phép ở `local-libs/target.jar` hoặc dùng `-PlocalLibsDir=<thư mục>`. Tệp thương mại không đi kèm bản vá.

### Kiểm tra lại tám nhóm lỗi v3

| Nhóm | Điều kiện giữ nguyên |
|---|---|
| V3-01 | Giữ effect khi import thiếu xác nhận hoặc YAML, PNG thay đổi sau preview |
| V3-02 | Khóa ghi khi metadata sai. Sau khôi phục, 41 lần hạ boss cộng 1 phải ra 42 |
| V3-03 | Chấp nhận schema 1 và từ chối 2, 3 có hướng dẫn |
| V3-04 | Kích hoạt ICE đúng đích, chặn trùng namespace và bản nháp thiếu texture |
| V3-05 | Migration thất bại giữ tệp tạm không liên quan |
| V3-06 | Catalog hỏng báo lỗi, gói không xác định không được báo an toàn |
| V3-07 | Cache hit vẫn trả đúng build ID của từng lần build |
| V3-08 | Không ghi đè bản dịch chỉnh tay. Nếu đường dẫn dịch bị chặn từ đầu, không ghi pack dở |

### Trước khi đưa lên máy chủ chính

- [ ] Dừng ghi và sao lưu JAR, `plugins/MythicAssets/`, pack, dữ liệu người chơi và `draft-locks.json`. Thử phục hồi trên máy chủ phụ.
- [ ] Chạy lại P01–P09 trên Paper cho đúng JAR vừa build. Kết quả của v4.0.0 chỉ dùng làm mốc so sánh.
- [ ] Hai tài khoản thử xung đột, lưu lại, khởi động lại, mở nháp cũ và kiểm tra màu bằng client thật.
- [ ] Đổi model, reload, rollback và quan sát animation, display còn sót và cảnh báo của boss ở chế độ giảm hạt.
- [x] [CI đạt cả 5 cấu hình Paper](https://github.com/Locgg1712/MythicAssets/actions/runs/52910672185).

Nếu có mất dữ liệu hoặc hiển thị cảnh báo chiến đấu sai, dừng máy chủ, giữ bản sao hiện trạng cùng log và phục hồi đồng bộ JAR với thư mục dữ liệu trước nâng cấp. Lệnh rollback resource pack không phục hồi bản nháp hay dữ liệu người chơi.
