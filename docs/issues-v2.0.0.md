# MythicAssets v2.0.0 · Các vấn đề cần kiểm tra trước khi phát hành

Mã được kiểm tra tại [ffe8cb8](https://github.com/Locgg1712/MythicAssets/commit/ffe8cb83a6962c105a7208017769c0029fd57341) với JDK 25 và Paper API 26.3 build 278. Xem thêm [báo cáo xác minh](verification-v2.0.0.md) và [CI 5 cấu hình](https://github.com/Locgg1712/MythicAssets/actions/runs/52682424744).

Bộ test chính đạt 194 ca, bỏ qua một ca cần JAR ItemsAdder cục bộ. Các ca bên dưới được thử riêng trên cùng commit. Bốn ca emote dùng JUnit với người chơi mô phỏng và đồng hồ điều khiển được. Ca đổi màu chạy trên thư mục tạm bằng core. Các kết quả này chưa xác nhận trải nghiệm trên client Minecraft.

## P1 · Năm hành vi đã tái hiện

### MA-01 · Đổi màu xong, lần build tiếp theo báo trùng ID

1. Đặt bản sao của `fixtures/packs/shadowmancer_full` trong `packs/shadow`. Build thành công.
2. Tạo biến thể bằng `/ma author recolor shadow ice ICE`. Trong phép thử gọi trực tiếp `ThemePaletteSwapper.recolorPack`, hàm báo thành công, sao chép 12 tệp và thay 4 màu.
3. Giữ cả hai thư mục trong `packs` rồi build lại. `DeterministicPackBuilder` trả `E_ID_DUPLICATE`, gồm `shadowmancer_full:orb`.
4. Chuyển bản gốc ra ngoài `packs` rồi build riêng ICE. Build thành công.

**Xử lý tạm thời** — sao lưu và chỉ để một biến thể hoạt động. Bài P02 trong [trình kiểm thử Paper](../tools/paper-e2e-verify.py#L278-L284) đã di chuyển bản gốc trước khi build.

**Điều kiện đóng** — tạo bản nháp ngoài thư mục đang quét hoặc chặn thao tác gây xung đột trước khi ghi. Sau khi đổi màu, build vẫn thành công. Nếu kích hoạt biến thể thất bại, pack gốc và dữ liệu người chơi vẫn dùng được. Giữ kiểm tra trùng ID.

### MA-02 đến MA-05 · Emote đôi và tư thế nhóm

Thiết lập hai người chơi online cùng thế giới, cách nhau 2 block. A đã mở khóa emote đôi có `partnerRequired=true`, khoảng cách tối đa 4 block và hồi chiêu 1.000 ms. Mỗi ca bắt đầu với trạng thái mới.

| Mã | Cách tái hiện | Kết quả quan sát | Điều kiện đóng |
|---|---|---|---|
| MA-02 | A gọi `playEmote(A, duoId, false)` | Thành công dù A đang một mình | Từ chối chơi thật khi thiếu người thứ hai. Kiểm tra riêng chế độ xem trước |
| MA-03 | A mời B, B bật ẩn emote người khác rồi nhận lời | Vẫn tạo phiên đôi | Kiểm tra lại lựa chọn của B lúc nhận lời như lúc gửi lời mời. Không tạo phiên nếu B đang bật ẩn |
| MA-04 | B nhận lời, A dừng rồi mời lại ngay khi đồng hồ vẫn ở 1.000 ms | Cả lời mời và lần nhận thứ hai đều thành công | Khi áp dụng hồi chiêu cho emote đôi, chặn lần chơi thứ hai ở 1.999 ms, cho phép ở 2.000 ms |
| MA-05 | A và C mở hai nhóm tối đa 2 người. B vào nhóm A rồi vào nhóm C | Cả hai nhóm đều giữ UUID của B. Nhóm A vẫn mất một chỗ | Từ chối lần gia nhập thứ hai hoặc chuyển nhóm nhất quán. Nếu chuyển thành công, A phải còn chỗ và đóng A không được ngắt B ở C |

Mã liên quan trong [WardrobeManager](../paper/src/main/java/dev/mythicassets/paper/wardrobe/WardrobeManager.java) gồm `playEmote`, `acceptPartnerEmote`, `startLinkedEmote` và `joinGroupPose`. Khi kiểm thử lại MA-05, đối chiếu cả danh sách thành viên từng nhóm lẫn nhóm hiện tại của B.

## Ba rủi ro cần xác minh trong game

| Mã | Bằng chứng hiện có | Cách kiểm chứng |
|---|---|---|
| MA-06 | [EntityManager.tickProps](../paper/src/main/java/dev/mythicassets/paper/entity/EntityManager.java#L213) được gọi thủ công trong test. Chưa thấy mã vận hành gọi định kỳ | Bấm cổng một lần rồi chờ quá thời gian mở. Kiểm tra OPEN, hoạt ảnh giữ và tự đóng nếu bật. Không gọi tick thủ công |
| MA-07 | [BossEncounterManager.tickStandaloneBossAi](../paper/src/main/java/dev/mythicassets/paper/boss/BossEncounterManager.java#L416) có test trực tiếp nhưng chưa thấy nơi tự gọi trong plugin | Tắt MythicMobs, triệu hồi boss có đòn cấu hình, đưa người chơi vào phạm vi. Kiểm tra vùng cảnh báo, sát thương, hồi chiêu và dừng đòn sau khi kết thúc trận |
| MA-08 | [BbModelCompiler](../core/src/main/java/dev/mythicassets/core/bbmodel/BbModelCompiler.java#L151) nhân kích thước với scale. [StandaloneModelEngine](../paper/src/main/java/dev/mythicassets/paper/model/StandaloneModelEngine.java#L488) nhân tiếp khi hiển thị | Đặt ba guardian_golem cạnh nhau ở tư thế nghỉ. So chiều rộng đầu, vị trí khớp và ghế ở 0,5×, 1×, 2×. Tỉ lệ mong đợi là 1:2:4 |

Với MA-08, đầu model mẫu có chiều rộng trong JSON lần lượt là 4, 8 và 16 đơn vị. Nhân tiếp hệ số của ItemDisplay cho kết quả tính toán 2, 8 và 32. Cần đo trên client để kết luận kích thước hiển thị.

## Phạm vi hiệu năng

Bài ScaleAndStopGateVerificationTest dùng người chơi mô phỏng và đưa mẫu 30 ms vào bộ đo. [EffectManager](../paper/src/main/java/dev/mythicassets/paper/effect/EffectManager.java#L299) ghi thời gian render hiệu ứng. Khi đánh giá sức tải, cần đo riêng MSPT toàn server, FPS client và số ItemDisplay còn lại sau khi người chơi rời khu vực.
