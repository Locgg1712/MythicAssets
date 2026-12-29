# MythicAssets v0.5.0 và ItemsAdder 4.x

**Khuyến nghị cho server RPG dùng Paper** · Dùng thử MythicAssets trên server mới hoặc bản sao world. Với server đang chạy ItemsAdder, hãy giữ nguyên dữ liệu gốc cho đến khi thử thành công cả chuyển đổi lẫn phục hồi. Ưu tiên v0.5.1 cho an toàn dữ liệu.

**Phạm vi** · Đọc mã [tag v0.5.0](https://github.com/Locgg1712/MythicAssets/tree/v0.5.0) tại commit `f8e654a6`. Chạy 12 ca import độc lập trên JAR core phát hành với Java 21 và PNG 16×16 hợp lệ. Đối chiếu với wiki ItemsAdder. [CI của dự án](https://github.com/Locgg1712/MythicAssets/actions/runs/52548110673) đã qua 5 cấu hình Paper API. Chưa chạy hai plugin trên máy chủ Paper hoặc kiểm tra hiển thị bằng client Minecraft. Các mốc sau v0.5.0 là đề xuất.

## 1. Lý do để chọn từng plugin

| Nhu cầu | Nhận xét |
|---|---|
| Quản lý các đợt cập nhật pack | Điểm đáng chọn của MythicAssets là tách core khỏi Paper, build ZIP có thể tái lập, kiểm tra xung đột, xem thay đổi từng bản, duyệt trước và quay về build trước. Phù hợp với nhóm thay pack theo mùa hoặc quản lý nhiều namespace. |
| Tạo nội dung RPG | MythicAssets đã có item/model, giáp, nội thất, HUD, emoji, 10 loại công thức ở runtime và loot theo mob. ItemsAdder có nhiều [sự kiện](https://wiki.itemsadder.com/adding-content/items/item-properties/events/events-list) hơn, gồm bắn cung, hạ mob, trang bị và câu cá. [Tích hợp MythicMobs](https://wiki.itemsadder.com/compatibility-with-other-plugins/compatible/mythicmobs) cũng có ví dụ dùng ID trong Drops và Equipment. |
| Xây dựng diện rộng | MythicAssets tạo ItemDisplay cho mỗi block và lưu thông tin trong chunk. ItemsAdder có [nhiều kiểu block](https://wiki.itemsadder.com/adding-content/blocks) và [ENTITY](https://wiki.itemsadder.com/adding-content/blocks/entity-blocks) với giới hạn hiển thị theo người chơi, bán kính và số block mỗi chunk. Đo chi phí trước khi dùng display cho các mỏ quặng dày đặc. |
| Chuyển server đang chạy | Tách hai bước nghiệm thu. Import đọc cấu hình để tạo pack. Migration chuyển vật phẩm, nội thất và dữ liệu trong world. Build thành công mới chứng minh pack kết quả hợp lệ với bộ kiểm tra của MythicAssets. |

## 2. Kết quả thực chạy trên core

Mỗi ca dùng thư mục mới. Hai mẫu chính có cùng texture, cùng ID và cùng tên. Mẫu item bỏ phần `behaviours` của [mẫu ruby_block](https://wiki.itemsadder.com/adding-content/blocks/entity-blocks). Mỗi mẫu được thử trên cả [5 cách tổ chức thư mục](https://wiki.itemsadder.com/plugin-usage/beginners/configs-and-resourcepack) do ItemsAdder hướng dẫn. Hai ca cuối dùng cách 2 để tách riêng tác động của YAML.

| Ca | Thư mục chứa textures, tính từ `contents/<ns>/` | Item đơn | Block dùng `behaviours.block` |
|---|---|---|---|
| 1 | Ngay trong thư mục namespace | Báo thiếu PNG | Thiếu PNG, chưa ánh xạ block |
| 2 | `resourcepack/assets/<ns>/` | Build được 1 item | Báo chưa ánh xạ, vẫn build được 1 item và **0 block** |
| 3 | `resourcepack/<ns>/` | Báo thiếu PNG | Thiếu PNG, chưa ánh xạ block |
| 4 | `assets/<ns>/` | Báo thiếu PNG | Thiếu PNG, chưa ánh xạ block |
| 5 | `<ns>/` | Báo thiếu PNG | Thiếu PNG, chưa ánh xạ block |

- **Ca đối chứng** dùng `specific_properties.block` và bỏ `break_particles`. Kết quả build có 1 item và 1 block. [Bộ chuyển đổi](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/core/src/main/java/dev/mythicassets/core/importer/ItemsAdderImporter.java#L487-L550) đã có logic tạo block có thể tái sử dụng.
- **Ca item bị tắt** thêm [`enabled: false`](https://wiki.itemsadder.com/adding-content/items/item-properties/basic) vào item đơn. Đầu ra vẫn có 1 item trong registry, mất cờ tắt và không có cảnh báo. Nên bỏ qua có ghi nhận hoặc giữ trạng thái tắt.
- **Công thức** cũng cần tách rõ trong tài liệu. [Importer](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/core/src/main/java/dev/mythicassets/core/importer/ItemsAdderImporter.java#L758-L803) chỉ chuyển tự động nhóm `crafting_table`. Có thể ưu tiên `cooking` tiếp theo.

Kết quả chỉ áp dụng cho các mẫu trên. Không thể suy ra phần trăm tương thích với mọi pack ItemsAdder từ 12 ca này.

## 3. Các rủi ro tìm thấy khi đọc mã

1. **Bỏ sót block đã đặt.** [`migrateChunk()`](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/paper/src/main/java/dev/mythicassets/paper/migration/ItemsAdderRuntimeMigrator.java#L169-L225) duyệt container và entity. Hàm `migrateBlock()` đứng riêng. [Test](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/paper/src/test/java/dev/mythicassets/paper/RuntimeMigrationAndBridgeTest.java#L201-L216) gọi trực tiếp cả hai. Cần ca chạy từ lệnh `world` đến world chứa một block đã biết, không gọi hàm phụ trong test.
2. **Báo thành công sai.** [Migrator](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/paper/src/main/java/dev/mythicassets/paper/migration/ItemsAdderRuntimeMigrator.java#L215-L260) xóa đối tượng IA trước, bỏ qua kết quả boolean của hàm đặt mới. [`placeFurniture()`](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/paper/src/main/java/dev/mythicassets/paper/world/FurnitureManager.java#L255-L270) có thể trả về false. Phải kiểm tra đầu vào trước, lưu bản gốc, xác nhận đối tượng mới đã tồn tại rồi mới đếm thành công. Khi lỗi, phục hồi hoặc dừng an toàn và ghi rõ vị trí cần xử lý.
3. **Phạm vi `all`.** [Mã hiện tại](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/paper/src/main/java/dev/mythicassets/paper/migration/ItemsAdderRuntimeMigrator.java#L90-L105) duyệt người chơi online và chunk đang nạp. Báo cáo cần ghi phạm vi, số chunk đã xét, số bỏ qua và ID chưa ánh xạ. [`/ma rollback`](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/paper/src/main/java/dev/mythicassets/paper/command/MaCommand.java#L260-L275) khôi phục build. Việc khôi phục dữ liệu người chơi và world cần quy trình riêng.
4. **Độ trễ khi quản trị.** [Lệnh diff và preview](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/paper/src/main/java/dev/mythicassets/paper/command/MaCommand.java#L187-L246) gọi trực tiếp phần đọc build và [tính hash từng file ZIP](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/core/src/main/java/dev/mythicassets/core/storage/BuildDiffCalculator.java#L283-L300). Nên tách đọc file và tính hash khỏi luồng chính, sau đó kiểm tra lại build đang dùng trước khi áp dụng. Chia thao tác world thành từng nhóm nhỏ theo ngân sách thời gian mỗi tick.

## 4. Lộ trình đề xuất khi đánh giá v0.5.0

Xem [kế hoạch sản phẩm cập nhật](KE-HOACH-CAI-TIEN.md) để biết thứ tự ưu tiên sau đợt đánh giá này.

| Mốc | Việc ưu tiên | Tiêu chí nghiệm thu |
|---|---|---|
| 0.5.1 | Sửa báo cáo migration, xử lý thất bại và làm rõ phạm vi. Nếu chưa quét được block, cảnh báo ngay trước khi áp dụng. | Ép đặt mới thất bại, đối tượng cũ còn nguyên, bộ đếm thành công bằng 0. Chạy lại không tạo bản sao. |
| 0.6 | Đọc 5 cấu trúc thư mục, hỗ trợ hai cú pháp block, giữ trạng thái tắt, cho cấu hình bí danh ID và chế độ nghiêm ngặt. | Mẫu item hợp lệ cho ra 1 item, mẫu block hợp lệ cho ra 1 item và 1 block ở cả 5 cấu trúc. Mọi phần chưa chuyển đều nêu file, trường và lý do. |
| 0.7 | Đo trên Paper, xử lý migration theo lô có thể tiếp tục, tối ưu diff và giới hạn display. | Công bố p95/p99 thời gian mỗi tick, đỉnh RAM, FPS client khi tăng mật độ block. Thử ngắt giữa chừng và khởi động lại. |
| 0.8 | Làm một gói RPG hoàn chỉnh dựa trên [Shadowmancer](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/fixtures/packs/shadowmancer_full/pack.yml) cùng BetterModel và MythicMobs. | Boss cầm và rơi đúng vũ khí, người chơi kích hoạt skill, HUD hiển thị hồi chiêu. Đổi texture và khởi động lại vẫn giữ đúng ID và enchant. |
| 0.9 → 1.0 | Chốt API, viết plugin mẫu, công bố ma trận đã chạy thật và quy trình phục hồi. | Hoàn thành [P01–P05 và G01–G03](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/docs/plan.md#L133-L140) cùng một lần diễn tập chuyển và phục hồi trên bản sao world. |

[Benchmark của dự án](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/docs/benchmarks.md) ghi 95 ms cho 1.000 item có model và texture riêng. [Dữ liệu texture](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/core/src/test/java/dev/mythicassets/core/BuildPerformanceBenchmarkTest.java#L95-L104) được tạo từ 12 byte mẫu cộng 4 byte chỉ số. Dùng số này để theo dõi chi phí xử lý nhiều file. Muốn so hiệu năng hai plugin, cần cùng nội dung, cùng máy, cùng client và cùng mật độ đối tượng.

## 5. Chạy lại 12 ca

Đây là [phép đo tương thích độc lập](../tools/ItemsAdderImportProbe.java). Các kết quả thiếu block hoặc item bị tắt ở mục 2 là lỗi đã quan sát, không dùng làm chuẩn bắt buộc của CI. Để tái hiện, sao chép tệp Java ra thư mục thử riêng, dùng JDK 21 và đặt [mythicassets-core-0.5.0.jar](https://github.com/Locgg1712/MythicAssets/releases/tag/v0.5.0) và hai thư viện [SnakeYAML 2.3](https://repo.maven.apache.org/maven2/org/yaml/snakeyaml/2.3/), [Gson 2.11.0](https://repo.maven.apache.org/maven2/com/google/code/gson/gson/2.11.0/) vào thư mục `lib/` cạnh mã nguồn.

```sh
java -Djava.awt.headless=true -cp "lib/*" ItemsAdderImportProbe.java > rerun.csv
```

Chương trình tạo thư mục mới mỗi lần chạy. Cột `items` và `blocks` đếm các định nghĩa trong registry sau khi build. Dấu `-` biểu thị bước build bị bỏ qua vì không áp dụng được pack. Thư viện core đã dùng có SHA-256 `f782897882d71d032d2d3cbe251b357ed9161f7d17c2708743befe78f8368a95`, khớp bản phát hành.

## 6. Kết quả xử lý trong `v0.7.0` (bao gồm `0.5.1` & `0.6.0`)

Toàn bộ 4 rủi ro đọc mã ở mục 3 và các lỗi importer ở mục 2 đã được xử lý và kiểm chứng bằng test hồi quy + `ItemsAdderImportProbe` chạy độc lập trên `mythicassets-core-0.7.0.jar`:

- **Bỏ sót block đã đặt**: `ItemsAdderRuntimeMigrator#migrateChunk` nay quét ứng viên qua `ChunkSnapshot` (khử trùng theo tọa độ) và có test end-to-end gọi `migrateWorldLoadedChunks(...)`.
- **Báo thành công sai**: `migrateBlock` và `migrateFurnitureEntity` kiểm tra `canPlace*` **trước** khi xóa đối tượng IA, xác nhận kết quả boolean khi đặt mới, và tự gọi `ItemsAdderBridge#placeBlock` / `spawnFurniture` để khôi phục khi đặt mới thất bại (bộ đếm thành công giữ ở `0`, ghi tọa độ + `restored=true|false`).
- **Phạm vi `all` & rollback**: `MigrationReport` hiển thị rõ `scope`, `playersScanned`, `chunksScanned`, `chunksSkipped`, `blockScanEnabled`, `blocksFailed`/`furnitureFailed`, `failures`, và cảnh báo rằng `/ma rollback` chỉ khôi phục resource pack build.
- **Độ trễ quản trị & giới hạn display**: `/ma diff` và `/ma apply <build> --preview` chạy ngoài luồng chính (kèm cảnh báo khi build đang chạy thay đổi); `/ma migrate itemsadder world|all` chạy theo lô `BatchWorldMigration` (`migration.chunk-budget-ms: 15`), hỗ trợ `migration.aliases` và giới hạn `blocks.max-displays-per-chunk`.

```csv
case,layout,missing,unsupported,warnings,applied,build,items,blocks
item,1,0,0,0,true,ok,1,0
entity_block,1,0,0,0,true,ok,1,1
item,2,0,0,0,true,ok,1,0
entity_block,2,0,0,0,true,ok,1,1
item,3,0,0,0,true,ok,1,0
entity_block,3,0,0,0,true,ok,1,1
item,4,0,0,0,true,ok,1,0
entity_block,4,0,0,0,true,ok,1,1
item,5,0,0,0,true,ok,1,0
entity_block,5,0,0,0,true,ok,1,1
specific_properties,2,0,0,0,true,ok,1,1
disabled_item,2,0,0,1,true,ok,0,0
```

