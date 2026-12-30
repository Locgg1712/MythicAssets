# MythicAssets v2.0.0 · Các vấn đề cần kiểm tra trước khi phát hành

Mã được kiểm tra tại [ffe8cb8](https://github.com/Locgg1712/MythicAssets/commit/ffe8cb83a6962c105a7208017769c0029fd57341) với JDK 25 và Paper API 26.3 build 278. Xem thêm [báo cáo xác minh](verification-v2.0.0.md) và [CI 5 cấu hình](https://github.com/Locgg1712/MythicAssets/actions/runs/52682424744).

Lần chạy đầu đạt 194 ca và bỏ qua một ca cần JAR ItemsAdder cục bộ. Khi bổ sung ItemsAdder 4.0.11, cả **195 ca đều đạt**, gồm 118 core và 77 Paper. Các ca bên dưới được thử riêng trên cùng commit. Bốn ca emote dùng JUnit với người chơi mô phỏng và đồng hồ điều khiển được. Ca đổi màu chạy trên thư mục tạm bằng core. Các kết quả này chưa xác nhận trải nghiệm trên client Minecraft.

## MA-09 · Ưu tiên cao nhất · Import có thể thay pack đang dùng bằng pack rỗng

**Khuyến nghị cho quản trị viên** — chạy preview trước. Nếu một namespace chỉ có mục chưa hỗ trợ, hãy tách nó khỏi nguồn nhập trước khi áp dụng. Tránh dùng `--overwrite` cho cả thư mục khi còn xung đột. Nếu đã gặp lỗi, sao lưu trạng thái hiện tại, khôi phục thư mục namespace từ bản sao lưu mà importer báo, rồi build và kiểm tra danh sách ID trước khi kích hoạt.

### Kết quả với ItemsAdder 4.0.11

JAR được nạp từ thư mục cục bộ ngoài Git. Chạy `./gradlew -PlocalLibsDir=/duong/dan/thu-muc-chua-target-jar check :paper:jar`. LocalClasspathTest tìm thấy đủ phương thức cần thiết trên CustomStack, CustomBlock, CustomFurniture và FontImageWrapper. Không có mục thuộc `dev/lone/` hoặc `itemsadder/` trong hai JAR plugin và API tạo ra. Đây là kiểm tra chữ ký API và chuyển đổi dữ liệu ngoại tuyến. Chưa chạy hai plugin cùng nhau trên server.

| Đầu vào hoặc tùy chọn | Kết quả |
|---|---|
| 14 tệp YAML và tài nguyên trong `contents` đi kèm JAR, đích trống | Chuyển 7 item và 27 font image. Apply và build thành công. Pack `_common` chỉ có schema và namespace |
| Cùng dữ liệu, thêm mẫu block tự tạo | 8 item, 1 block, 27 font image. Build thành công |
| `--strict` | Từ chối ghi do 12 mục chưa hỗ trợ, gồm 9 dictionary, 1 huds và 2 minecraft_lang_overwrite |
| Đã có `_common`, không bật ghi đè | Báo xung đột và giữ nguyên đích |
| Đã có `_common:ruby_block`, bật ghi đè | Apply và build đều báo thành công. ID biến mất khỏi kết quả build mới. Bản sao lưu vẫn chứa tài nguyên gốc |

### Tái hiện độc lập bằng dữ liệu tự tạo

1. Dùng thư mục thử riêng. Tạo pack hợp lệ trong `packs/_common` có item `_common:ruby_block`. Build và kiểm tra ID có mặt.
2. Tạo nguồn ItemsAdder chỉ chứa `contents/demo/configs/demo.yml` như sau.

```yaml
info:
  namespace: _common
dictionary:
  demo: hello
```

3. Gọi `ItemsAdderImporter.apply(iaRoot, packs, true)` trên bản sao thử nghiệm. Build lại và so sánh ID trước và sau.
4. Đã quan sát `applied=true`, build thành công, danh sách item rỗng. Pack mới chỉ có hai khóa `schema` và `namespace`. Thư mục cũ được sao lưu. Tác động đến người chơi phụ thuộc vào việc quản trị viên có kích hoạt build mới hay không.

[ItemsAdderImporter](../core/src/main/java/dev/mythicassets/core/importer/ItemsAdderImporter.java#L344) khởi tạo tài liệu namespace trước khi chuyển đổi. [Bước tạo preview](../core/src/main/java/dev/mythicassets/core/importer/ItemsAdderImporter.java#L378) đưa cả tài liệu không có nội dung vào danh sách đầu ra.

**Điều kiện đóng** — bỏ qua namespace không có nội dung chuyển đổi được hoặc chặn ghi đè và nêu rõ lý do. Giữ thông báo về trường chưa hỗ trợ. Thử cả nguồn chỉ có dictionary và nguồn hỗn hợp. Sau import, ID cũ phải còn tồn tại và các namespace hợp lệ vẫn được xử lý theo chế độ đã chọn.

## P1 · Năm hành vi đã tái hiện trước đó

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

---

## Trạng thái khắc phục (v2.0.1 → v3.0.0)

| Mã | Mức độ | Trạng thái | Bản sửa / Bằng chứng |
|---|---|---|---|
| MA-09 | P0 | ✅ Đã sửa (verified headless + live Paper) | `9fa6654` — Bỏ qua namespace rỗng (`skippedEmptyNamespaces`), chặn ghi đè một phần (`droppedExistingIds` / `--force-partial`), rollback đa namespace nguyên tử. Test: `V201RegressionCoreTest#r09a...`, `r09b...`, và live `R09a` trong `tools/paper-e2e-verify.py`. |
| MA-01 | P1 | ✅ Đã sửa (verified headless + live Paper) | `9fa6654` — `ThemePaletteSwapper` lưu nháp vào `drafts/` ngoài `packs/`, kiểm tra trùng đường dẫn, rewrite namespace khi truyền `--namespace`, kích hoạt/khôi phục nguyên tử qua `/ma author activate\|restore`. Test: `r01aAndR01b...`, true `R01a` trong `tools/paper-e2e-verify.py`. |
| MA-02 | P1 | ✅ Đã sửa | `9fa6654` — Chặn chơi thật emote yêu cầu đôi khi đứng một mình (cho phép `preview`). Test: `V201RegressionAndCommandPaperTest#r02ToR05...`. |
| MA-03 | P1 | ✅ Đã sửa | `9fa6654` — Gom `validatePartnerConditions` gọi lại ở cả lúc mời lẫn lúc nhận lời mời. Test: `r02ToR05...`. |
| MA-04 | P1 | ✅ Đã sửa | `9fa6654` — Cooldown emote đôi áp dụng cho cả 2 người chơi (chặn ở `+999 ms`, cho phép ở `+1000 ms`). Test: `r02ToR05...`, `EffectsV2PartnerEmoteAndChestLootPaperTest`. |
| MA-05 | P1 | ✅ Đã sửa | `9fa6654` — Chặn gia nhập nhóm tư thế thứ hai khi chưa rời nhóm cũ; dọn sạch khi đổi world/chết/quit/shutdown. Test: `r02ToR05...`. |
| MA-06 | P1 | ✅ Đã sửa (cần xác nhận thêm trên client thật) | `9fa6654` — `PropStateMachine#needsTick()`, `EntityManager` tự lập lịch `TaskScheduler` và dọn khi `ChunkUnloadEvent`. Test: `r06PropAutoTicksWithoutManualCallsAndCleansOnChunkUnload`. |
| MA-07 | P1 | ✅ Đã sửa (cần xác nhận thêm trên client thật) | `9fa6654` — `BossEncounterManager` tự lập lịch `AiTaskScheduler`, xoay vòng đòn/cooldown, hủy sạch khi boss chết/hủy/disable. Test: `r07StandaloneBossAiAutoSchedulesAndCancelsOnComplete`. |
| MA-08 | P1 | ✅ Đã sửa toán học hiển thị (cần đo thị giác client thật) | `9fa6654` — `BbModelCompiler` xuất ở `scale = 1.0`, `StandaloneModelEngine.computeDisplayTransformation(...)` nhân `def.scale()` đúng 1 lần (tỉ lệ `0.5× : 1× : 2× = 1 : 2 : 4`). Test: `r08DisplayTransformationScalesExactly1To2To4`. |
| MSPT vs Render | P2 | ✅ Đã tách bộ đo (`58123ad`) | `TickMetricsTracker` tách `recordServerMsptNanos` khỏi `recordNanos` của `EffectManager` và bổ sung bộ đếm tài nguyên theo chủ sở hữu. Vẫn cần đo FPS/MSPT tải cao trên client thật. |

