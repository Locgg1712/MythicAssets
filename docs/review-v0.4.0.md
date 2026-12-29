# MythicAssets v0.4.0 — Đánh giá và kế hoạch kiểm thử

Đánh giá tại [`9fff151`](https://github.com/Locgg1712/MythicAssets/commit/9fff151a4d25383521377a79dfdded5414d26607) · [Lộ trình phát triển](ROADMAP.md)

**Nên sửa luồng import trước.** Một pack hợp lệ có thể bị ghi đè ngay cả khi nguồn ItemsAdder thiếu texture. Lệnh `/ma rollback` đổi build đang chạy, còn file nguồn trong `packs/` vẫn giữ nội dung sau import.

Việc tách `core` khỏi Paper cho phép kiểm thử import, tạo ZIP và khôi phục build ngay trên máy phát triển. Nên tận dụng điều này để kiểm tra thay đổi trước khi đưa pack lên server. Với server RPG, giữ ID vật phẩm ổn định và bảo toàn đồ của người chơi là hai tiêu chí quan trọng khi nâng cấp.

## Kết quả đã kiểm tra

| Phạm vi | Kết quả tại v0.4.0 |
| --- | --- |
| [GitHub Actions](https://github.com/Locgg1712/MythicAssets/actions/runs/52489167895) | Cả 5 job build và test với Paper API đều qua |
| JUnit trên Java 21 | 60/60 ca của `core` và 1/1 ca trong `HttpPackServerTest` đều qua |
| Hai lần build [bộ mẫu](../fixtures/packs) | Hai ZIP giống nhau từng byte, mỗi registry chứa 7 item |
| [Benchmark](../core/src/test/java/dev/mythicassets/core/BuildPerformanceBenchmarkTest.java) với 5.000 item dùng chung một PNG | Một lần đo mất 567 ms khi build và 655 ms khi build lại sau khi đổi PNG |

Các kiểm tra bổ sung dưới đây dùng thư mục tạm. Chưa chạy Paper cùng client Minecraft thật. Chỉ thử những ca thay đổi dữ liệu trên bản sao hoặc trong `@TempDir`.

## Import ItemsAdder

**P0 · Đã tái hiện trong core.** [`ItemsAdderImporter`](../core/src/main/java/dev/mythicassets/core/importer/ItemsAdderImporter.java) ghi `pack.yml` trước khi kiểm tra xong các file cần sao chép.

1. Sao chép [pack Shadowmancer](../fixtures/packs/shadowmancer) vào `packs/demo/`, đổi namespace trong YAML thành `demo`. Kiểm tra pack hợp lệ và lưu lại nội dung ban đầu.
2. Tạo thư mục trống `ItemsAdder/contents/demo/resourcepack/assets/demo/textures/item/`. Tạo `ItemsAdder/contents/demo/configs/items.yml` với nội dung sau.

   ```yaml
   info:
     namespace: demo
   items:
     ruby:
       resource:
         material: DIAMOND
         generate: true
         textures: [item/ruby.png]
   ```

3. Gọi `ItemsAdderImporter.preview(iaRoot)`, rồi `ItemsAdderImporter.apply(iaRoot, packsDir)`. Chạy validate trên thư mục đích.

**Quan sát.** Preview báo đã chuyển một item và không cảnh báo thiếu PNG. Apply ghi đè YAML rồi mới báo thiếu `ruby.png`. Validate trả về `E_TEXTURE_MISSING`.

**Nghiệm thu.** Thêm ca vào [`ItemsAdderImporterTest`](../core/src/test/java/dev/mythicassets/core/ItemsAdderImporterTest.java). Preview phải chỉ đúng file thiếu. Khi apply thất bại, toàn bộ file đích phải giữ nguyên. Thử thêm nguồn hợp lệ để kiểm tra việc báo trùng namespace, sao lưu và thay thế thành công sau khi xác nhận.

## BuildStore

**P0 · Đã tái hiện trong core.** [`BuildStore.loadBuild`](../core/src/main/java/dev/mythicassets/core/storage/BuildStore.java) kiểm tra ZIP, sau đó [`AssetRegistrySnapshot.fromJson`](../core/src/main/java/dev/mythicassets/core/model/AssetRegistrySnapshot.java) có thể chuyển đầu vào rỗng thành snapshot rỗng.

1. Build `fixtures/packs` hai lần với ID `a` và `b`. Gọi `saveStaged` và `apply` lần lượt cho từng bản.
2. Xác nhận `b` có 7 item. Trong thư mục thử nghiệm, thay nội dung `builds/b/registry.json` bằng chuỗi rỗng, giữ nguyên ZIP.
3. Tạo `BuildStore` mới trên cùng thư mục và gọi `loadActive()`.

**Quan sát.** Hệ thống nạp `b` với 0 item dù `a` vẫn hợp lệ với 7 item.

**Nghiệm thu.** Thêm ca vào [`ItemsAdderParityAndStoreTest`](../core/src/test/java/dev/mythicassets/core/ItemsAdderParityAndStoreTest.java). Từ chối registry rỗng, sai cấu trúc hoặc thuộc build khác. Nạp lại `a` và ghi rõ lý do bỏ qua `b`. Kiểm tra cả pack chỉ có font hoặc âm thanh để tránh loại nhầm registry hợp lệ có 0 item.

## Furniture storage

**P0 · Cần xác minh với hai người chơi trên Paper.** [`FurnitureManager`](../paper/src/main/java/dev/mythicassets/paper/world/FurnitureManager.java) tạo inventory riêng mỗi lần mở tủ và ghi lại toàn bộ nội dung vào PDC khi đóng. Nhiều người cùng mở có thể khiến lần ghi cuối ghi đè thay đổi trước đó.

**Cách thử.** Dùng một tủ có `storage_rows: 1` và hai người chơi ở chế độ Survival. Ghi tổng số vật phẩm trong tủ và túi, cho cả hai cùng mở tủ và di chuyển đồ. Thử cả hai thứ tự đóng, phá tủ khi còn người xem và khởi động lại server sau khi lưu.

**Nghiệm thu.** Tổng số vật phẩm trong túi, tủ và dưới đất luôn giữ nguyên. Dùng chung inventory theo UUID của tủ hoặc giới hạn mỗi lần mở cho một người. Khi phá tủ, chỉ xử lý nội dung hiện hành một lần.

## Shadow Staff

**P1 · Đã xác nhận đường dẫn lệch trong ZIP.** Cần kiểm tra hình ảnh trên client vanilla. Với [Shadow Staff](../fixtures/packs/shadowmancer_full/pack.yml), [`PaperItemFactory`](../paper/src/main/java/dev/mythicassets/paper/item/PaperItemFactory.java) lấy `itemModelKey()` từ [`ItemDefinition`](../core/src/main/java/dev/mythicassets/core/model/ItemDefinition.java).

| Thành phần | Giá trị |
| --- | --- |
| Key mà Paper gán | `shadowmancer_full:item/shadow_staff` |
| File định nghĩa ứng với key trên | `assets/shadowmancer_full/items/item/shadow_staff.json` (thiếu) |
| File định nghĩa thực tế | `assets/shadowmancer_full/items/shadow_staff.json` |
| Model 3D mà file định nghĩa tham chiếu | `assets/shadowmancer_full/models/item/shadow_staff.json` |

**Nghiệm thu.** Trong [`ShadowmancerFullFixtureTest`](../core/src/test/java/dev/mythicassets/core/ShadowmancerFullFixtureTest.java), đối chiếu key mà Paper sử dụng với file trong `items/` của ZIP. Kiểm tra tiếp tham chiếu tới `models/`. Trên client, xác nhận cả Orb và Shadow Staff hiển thị đúng trong túi và trên tay sau khi apply và rollback.

## Pack delivery

**P1 · Cần đo trên server.** [`activateBuildOnMainThread`](../paper/src/main/java/dev/mythicassets/paper/MythicAssetsPlugin.java) đọc ZIP và gọi [`broadcastIfReachable`](../paper/src/main/java/dev/mythicassets/paper/delivery/PackDeliveryManager.java). Khi bật phân phối pack và tắt proxy mode, bước này có thể chờ HTTP HEAD với thời hạn 3 giây. [`HttpPackServer`](../paper/src/main/java/dev/mythicassets/paper/delivery/HttpPackServer.java) giữ ZIP theo đường dẫn trong RAM. Chưa thấy nơi gọi `removePack` khi thay build.

**Cách thử.** So sánh máy chủ HTTP phản hồi ngay với máy chủ phản hồi chậm. Apply nhiều build khác ID, theo dõi thời gian tick, số ZIP đang giữ và tổng dung lượng. Thử rollback trong lúc kiểm tra URL của build mới.

**Nghiệm thu.** Đọc ZIP và kiểm tra URL ngoài luồng chính. Gọi Bukkit trên luồng chính, bỏ qua kết quả trả về muộn nếu build đã đổi. Giới hạn cache theo dung lượng và xác nhận người chơi vẫn tải được build đang hoạt động.

## Kết quả khắc phục tại v0.4.1

| Mục | Mức độ | Trạng thái | Khắc phục & Kiểm thử tự động |
| --- | --- | --- | --- |
| Import ItemsAdder | P0 | ✅ Đã sửa | Pre-flight báo thiếu file ngay ở `preview`, staging + validate trước khi ghi, phát hiện trùng namespace, hỗ trợ `--overwrite` kèm sao lưu vào `backups/` (`ItemsAdderImporterTest.missingTextureAbortsWithoutOverwritingAndValidImportBacksUpOnOverwrite`). |
| BuildStore | P0 | ✅ Đã sửa | Từ chối `registry.json` rỗng/sai cấu trúc/lệch `buildId`/`zipSha256`/`entryCount`, ghi `lastLoadDiagnostics()` và fallback về bản hợp lệ gần nhất, vẫn chấp nhận pack 0 item (`ItemsAdderParityAndStoreTest.rejectsEmptyMalformedAndMismatchedRegistryAndAllowsZeroItemPack`). |
| Furniture storage | P0 | ✅ Đã sửa mã nguồn (cần test 2 client thật) | Dùng chung inventory sống theo UUID tủ, chỉ xóa cache khi viewer cuối cùng đóng, khi phá clear + đóng viewer + drop đúng 1 lần + flush khi `onDisable()` (`Sprint5To7PaperFeaturesTest.furnitureStorageIsSharedAcrossPlayersAndDropsOnceWhenBroken`). |
| Shadow Staff | P1 | ✅ Đã sửa đường dẫn (cần test client vanilla) | Tách `itemModelKey()` (`shadowmancer_full:shadow_staff` → `items/shadow_staff.json`) và `modelAssetKey()` (`shadowmancer_full:item/shadow_staff` → `models/item/shadow_staff.json`) (`ShadowmancerFullFixtureTest.buildsFullShowcasePackWithAllFeatureTypes`). |
| Pack delivery | P1 | ✅ Đã sửa (cần đo tick trên server thật) | `publishAndBroadcastAsync` chạy đọc ZIP và HEAD ngoài luồng chính kèm generation guard bỏ kết quả trễ; `HttpPackServer` dùng LRU cache giới hạn bởi `delivery.max-cache-mb` (mặc định `128 MB`) và luôn giữ build active (`HttpPackServerTest.evictsOldestNonActivePacksWhenCacheLimitExceeded`, `DeliveryHardeningTest.asyncPublishRunsOffMainThreadAndDiscardsStaleBuild`). |
