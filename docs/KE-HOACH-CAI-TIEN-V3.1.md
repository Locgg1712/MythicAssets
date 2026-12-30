# MythicAssets v3.1 · Kế hoạch sửa lỗi, tích hợp và kiểm thử

**Mục tiêu phát hành** — Chủ server có thể biết chính xác nội dung nào sẽ đổi trước khi ghi, nâng cấp dữ liệu trên bản sao và quay lại trạng thái cũ nếu có sự cố. Tác giả có thể cùng chỉnh pack mà không ghi đè công việc của nhau. Addon và lệnh quản trị phải báo đúng khả năng đang hoạt động.

**Việc đầu tiên** — Chặn mất ID khi nhập ItemsAdder và chặn ghi dữ liệu đời mới. Hoàn tất hai việc này trước khi bật cache, tự động chuyển dữ liệu hoặc mở rộng công cụ tạo pack.

Mốc đánh giá là [v3.0.0 tại 74fc716](https://github.com/Locgg1712/MythicAssets/tree/74fc71683cc36e44c9449eddbd71833a2cf6e45d). Đây là kế hoạch đề xuất. Các ca kiểm thử mới, điều kiện nghiệm thu và mốc v3.0.1–v3.1.0 dưới đây chưa phải cam kết đã phát hành.

**Tra cứu** · [Bằng chứng](#evidence) · [Tám vấn đề](#issues) · [Tích hợp v3.1](#integration) · [Thứ tự triển khai](#delivery) · [Kiểm thử](#tests) · [Phát hành và phục hồi](#release)

<a id="evidence"></a>
## 1. Điểm xuất phát và cách sử dụng bản v3.0.0 hiện tại

| Nguồn bằng chứng | Kết quả | Giới hạn |
|---|---|---|
| [CI GitHub](https://github.com/Locgg1712/MythicAssets/actions/runs/52692097183) | 5/5 cấu hình Paper qua CI | Chỉ cấu hình tham chiếu chạy đủ JaCoCo và PIT |
| Chạy độc lập với JDK 25, Paper API 26.3 build 278 và ItemsAdder 4.0.11 | 132 core + 94 Paper = 226 ca đạt, 0 bỏ qua. 176 ca nhanh thuộc bộ đầy đủ | [Báo cáo dự án](verification-v3.0.0.md) ghi 225 ca và một ca tùy chọn bỏ qua vì thiếu JAR. Kiểm tra chữ ký API chưa xác minh hai plugin chạy cùng server |
| Tám ca JUnit bổ sung ngoài CI | Bốn ca emote cũ và catalog hợp lệ đạt. Hai ca catalog và một ca ghi dữ liệu thất bại | Paper dùng đối tượng mô phỏng và tệp tạm. Chưa khởi động server trong các ca này |
| Thử trực tiếp bằng core JAR | Tái hiện sai lệch schema, mất effect, xung đột draft, tệp tạm, cache và dictionary | Dùng dữ liệu thử. Hiệu ứng biến mất khỏi build mới, chưa có bằng chứng mất dữ liệu trên world thật |
| Nhập nội dung đi kèm ItemsAdder 4.0.11 | 7 item, 27 font image. Còn 9 dictionary, 1 HUD, 2 mục minecraft_lang_overwrite chưa hỗ trợ trong mẫu | Bộ 12 mẫu riêng gồm 11 ca build thành công và 1 item bị tắt được bỏ qua đúng chủ đích |

**Đường cơ sở kiểm thử.** JaCoCo đo dòng/nhánh của core là 87,40%/68,60%, Paper là 45,70%/35,77%. Trong lần chạy độc lập, MaCommand có 191/1.475 dòng được thực thi, MythicAssetsPlugin có 0/481. PIT phát hiện 127/136 biến đổi core và 58/63 Paper trên các lớp được chọn. Báo cáo dự án ghi 126/136 cho core. Giữ riêng báo cáo từng lần chạy và so đúng danh sách lớp trước khi kết luận hồi quy.

**Trong khi chờ bản sửa**

- Giữ `schema: 1` cho pack mới. Tách pack tự viết khỏi namespace nhập. Không dùng `--overwrite` trực tiếp trên pack đang chạy chỉ vì preview báo danh sách mất ID rỗng.
- Dùng bản sao đầy đủ để thử chuyển đổi. Nếu dữ liệu đã được bản mới hơn ghi, dừng trước khi bật v3.0.0. Sao lưu world, kho người chơi, thư mục pack và bản plugin tương ứng.
- Khi đổi chủ đề, kích hoạt vào đúng thư mục cũ. Nếu cần chạy hai biến thể, kiểm tra namespace và mọi tham chiếu trước khi áp dụng.
- Kiểm kê pack đang cài trước khi gỡ. Kết quả `catalog impact` trên danh mục rỗng chưa đủ để kết luận an toàn.

<a id="issues"></a>
## 2. Danh sách vấn đề và mức ưu tiên

| Mã | Rủi ro | Mốc xử lý | Điều kiện đóng ngắn gọn |
|---|---|---|---|
| V3-01 · P0 | Ghi đè làm mất effect ngoài danh sách cảnh báo | 3.0.1 | So đầy đủ ID và phụ thuộc, chặn thao tác chưa xác nhận |
| V3-02 · P0 | Kho dữ liệu vẫn ghi khi format mới hơn | 3.0.1 | Chặn từ khởi động tới mọi đường lưu và shutdown |
| V3-03 · P1 | API báo schema 3, loader chỉ nhận 1 | 3.0.1 | API, CLI, tài liệu, pack mẫu và loader thống nhất |
| V3-04 · P1 | Kích hoạt draft xong build bị trùng ID | 3.0.1 | Xác thực tập pack sau thay thế trước khi ghi |
| V3-05 · P1 | Dọn tệp tạm ngoài phạm vi trước khi xác thực | 3.0.1 | Không sửa tệp ngoài giao dịch kể cả khi nâng cấp lỗi |
| V3-06 · P1 | Catalog lỗi làm lệnh văng ngoại lệ hoặc báo gỡ an toàn sai | 3.0.1 | Phân biệt lỗi, không tìm thấy, chưa đủ thông tin và an toàn |
| V3-07 · P2 | Cache dùng lại build ID cũ | Trước khi bật cache ở 3.1 | Nội dung có thể dùng lại, danh tính build phải đúng |
| V3-08 · P2 | Đếm khóa dịch đã chuyển nhưng không xuất tệp | 3.1 | Báo riêng số đọc, bỏ qua, dự kiến và đã ghi |

P0 chặn nâng cấp và triển khai diện rộng. P1 chặn luồng có lỗi nếu chưa có biện pháp cô lập. P2 phải hoàn tất trước khi công bố hỗ trợ tính năng liên quan. Nếu P0 cần phát hành khẩn thì tách riêng bản vá, không chờ toàn bộ P1.

### V3-01 · Giữ đủ nội dung khi nhập ItemsAdder

**Tái hiện.** Dùng thư mục thử có cùng ảnh PNG hợp lệ ở `packs/demo/textures/item/gem.png` và `ItemsAdder/contents/demo/textures/item/gem.png`. Đặt hai tệp sau.

`packs/demo/pack.yml`

```yaml
schema: 1
namespace: demo
items:
  gem:
    material: DIAMOND
    name: Gem
    texture: item/gem
effects:
  ring:
    type: RING
    particle: WITCH
    radius: 2.5
    duration_ticks: 16
    points: 24
    audience: ALL
```

`ItemsAdder/contents/demo/configs/demo.yml`

```yaml
info:
  namespace: demo
items:
  gem:
    name: Gem
    graphics:
      texture: item/gem
huds:
  example: {}
```

Build đích, chạy preview, sau đó gọi `ItemsAdderImporter.apply(source, packs, true)` trên bản sao. Kết quả v3.0.0 là `droppedExistingIds=[]`, một mục chưa hỗ trợ, `applied=true` và có backup. Build trước và sau đều thành công nhưng danh sách effect đổi từ `[demo:ring]` thành `[]`. Không cần bật `--force-partial` để tái hiện.

**Nguyên nhân.** [findDroppedExistingIds](../core/src/main/java/dev/mythicassets/core/importer/ItemsAdderImporter.java#L705) chỉ duyệt tám nhóm. Khi đọc đích lỗi, hàm cũng có thể trả danh sách rỗng. Kiểm tra chống thay thế một phần phụ thuộc vào cả danh sách ID mất và trường nguồn chưa hỗ trợ.

**Hướng sửa**

1. So sánh hai [snapshot registry](../core/src/main/java/dev/mythicassets/core/model/AssetRegistrySnapshot.java) bằng cặp loại và ID đầy đủ. Bao phủ item, block, furniture, recipe, equipment, loot, sound, font, HUD, effect, boss, emote, cosmetic, pet, mount, model và entity. So riêng glyph, metadata, tệp không được quản lý và tham chiếu tới pack khác.
2. Nếu đích không đọc được, trả trạng thái không xác định và dừng. Preview và apply phải dùng chung kế hoạch thay đổi. Hiện các ID thêm, sửa, mất, phụ thuộc hỏng và nhóm sẽ bỏ qua.
3. `--overwrite` chỉ cho phép ghi đè đích đã có. Nếu có mất ID, mặc định chặn. Nếu cho phép xóa có chủ đích, gắn xác nhận với đúng danh sách, phiên bản nguồn và đích đã duyệt. Khi đầu vào đổi, yêu cầu preview lại. `--force-partial` không được bỏ qua lỗi xác thực hoặc phụ thuộc hỏng.
4. Dựng thử toàn bộ tập pack sau thay đổi ngoài thư mục đang quét. Sao lưu trước khi thay thế. Ghi nhật ký để phục hồi khi dừng giữa hai namespace. Không tự kích hoạt build mới sau chuyển đổi.

**Ca đóng lỗi A01.** Với mẫu trên, preview phải nêu `effects:demo:ring`, apply mặc định bị chặn và tệp đích giữ nguyên. Lặp lại khi bỏ hẳn HUD chưa hỗ trợ, khi ID chỉ đổi loại, khi effect còn được boss tham chiếu và khi pack đích hỏng. Thử một ca thêm item hợp lệ để chứng minh vẫn nhập được. Giữ R09a/R09b của v2 để bảo vệ namespace rỗng.

### V3-02 · Bảo vệ phiên bản dữ liệu ở mọi đường ghi

**Tái hiện.** Tạo `data/format-meta.json` chứa `{"formatVersion":4}` và `player-stats.json` chứa `{}`. [DataMigrationDryRunner](../core/src/main/java/dev/mythicassets/core/compat/DataMigrationDryRunner.java) chặn đúng. Khi gắn kho thật vào plugin mô phỏng và gọi phương thức thật [incrementPlayerStat](../paper/src/main/java/dev/mythicassets/paper/MythicAssetsPlugin.java#L822), tệp vẫn có thêm `boss_kills: 1.0`. Tại thời điểm đánh giá, plugin mở từng kho trực tiếp trước khi có quyết định tương thích chung.

**Hướng sửa.** Kiểm tra metadata trước khi mở kho có quyền ghi, đăng ký listener hoặc khởi chạy tác vụ. Truyền cùng quyết định tới wardrobe, pet, mount, stats và sổ thưởng boss. Xác minh phiên bản chung và từng kho. Chặn cả thay đổi trong bộ nhớ, trao thưởng và lệnh ghi nếu không thể lưu. Trả nguyên nhân cho admin và addon, tránh phản hồi thành công giả.

| Tình trạng | Hành vi đề xuất |
|---|---|
| Cài mới, thư mục trống | Khởi tạo định dạng hiện hành sau khi kiểm tra quyền ghi |
| Có dữ liệu cũ, thiếu metadata | Nhận diện cấu trúc cũ, chạy thử, sao lưu, xác thực số bản ghi rồi mới nâng |
| Metadata và kho hợp lệ | Mở ghi sau khi tất cả kho bắt buộc đã qua kiểm tra |
| Phiên bản mới hơn, metadata hỏng hoặc kho mâu thuẫn | Khóa đường ghi và hiển thị lý do. Nếu không thể vận hành an toàn ở chế độ hạn chế, dừng plugin trước khi có tác dụng phụ |

**Ca đóng lỗi A02.** So hàm băm đủ năm kho và metadata trước/sau boot → lệnh stats → API → emote → thưởng boss → reload → disable → restart. Với v4, mọi byte và quyền sở hữu giữ nguyên, không có giao dịch thành công giả. Với bản hiện hành, ghi một lần và đọc lại đúng. Với bản cũ, ngắt nâng cấp giữa chừng rồi chạy lại không tạo thêm vật phẩm hay phần thưởng.

### V3-03 · Đồng nhất schema pack với API

**Tái hiện.** Chỉ đổi dòng schema trên cùng pack hợp lệ. Giá trị 1 build được. Giá trị 2 và 3 trả `E_SCHEMA_INVALID`. [MythicAssetsApi.schemaVersion](../paper/src/main/java/dev/mythicassets/paper/api/MythicAssetsApi.java#L175) trả 3, [PackLoader](../core/src/main/java/dev/mythicassets/core/loader/PackLoader.java#L287) đối chiếu hằng số 1. [Ma trận tương thích](COMPAT-MATRIX.md) đang mô tả đọc 1–3.

**Hướng sửa.** Bản vá ưu tiên công bố schema ghi được là 1 và đưa các nơi khai báo về một nguồn. Giữ độc lập phiên bản plugin, API, schema và dữ liệu người chơi. Cập nhật `/ma diag`, tài liệu, scaffold, importer và test đang kỳ vọng số 3. Nếu muốn hỗ trợ 2–3, đặc tả khác biệt từng phiên bản, thêm bộ chuyển đổi và test trước khi mở. Tránh chỉ nới điều kiện số phiên bản.

**Ca đóng lỗi A03.** Addon lấy schema qua API, tạo pack và chạy validate → build → apply → restart. Mọi phiên bản công bố phải qua đủ bước. Thiếu schema, schema sai kiểu và phiên bản tương lai cần thông báo có giá trị nhận được và cách sửa, không ghi đè tệp nguồn.

### V3-04 · Kiểm tra draft trong bối cảnh toàn server

**Tái hiện.** Từ [Shadowmancer](../fixtures/packs/shadowmancer_full), tạo draft ICE. Thay đúng thư mục gốc thì build thành công. Kích hoạt cùng draft vào `season2` trong khi thư mục cũ vẫn có mặt trả thành công nhưng build kế tiếp lỗi `E_ID_DUPLICATE` ở `items.orb`. [activateDraft](../core/src/main/java/dev/mythicassets/core/author/ThemePaletteSwapper.java#L301) kiểm tra draft riêng.

**Hướng sửa.** Cho chọn thay chủ đề đang dùng hoặc cài biến thể song song. Lập tập ứng viên gồm tất cả pack còn lại, bản nháp thay đúng đích và tài nguyên nhập. Dùng cùng kiểm tra material, registry và ZIP như build thật. Với cài song song, yêu cầu namespace khác và xác minh tham chiếu nội bộ, giữ nguyên tham chiếu ngoài. Kiểm tra lại phiên bản draft và đích ngay trước khi đổi thư mục.

**Ca đóng lỗi A04.** Thử đích cũ, tên thư mục mới cùng namespace, namespace mới hợp lệ, thiếu texture, phụ thuộc chéo và lỗi ghi sau backup. Sau thao tác bị từ chối, build cũ còn dùng được. Restore cũng phải qua bước kiểm tra tập ứng viên. Tệp nháp vẫn còn để sửa.

### V3-05 · Giới hạn dọn tệp tạm trong quá trình nâng cấp

**Tái hiện.** Đặt `player-stats.json` chứa một dấu `{` và `unrelated.tmp` có nội dung trong thư mục thử. Gọi `DataMigrationDryRunner.apply`. Kết quả `applied=false` và có lỗi nhưng tệp tạm không liên quan biến mất. Đây là hành vi của công cụ core. Cần xử lý trước khi nối tự động vào boot.

**Hướng sửa.** Đọc và kiểm tra tất cả kho trước khi sửa đĩa. Ghi danh sách tệp thuộc từng lần chuyển trong thư mục riêng. Chỉ dọn tệp đã xác minh quyền sở hữu sau khi hoàn tất hoặc phục hồi. Không dùng riêng hậu tố `.tmp` để suy ra tệp có thể xóa. Giữ bản sao theo lần nâng cấp, kiểm tra trước khi dùng lại bản cũ.

**Ca đóng lỗi A05.** Dry-run không đổi tệp. JSON hỏng, tệp đang mở, hết dung lượng giả lập, ngắt giữa lúc ghi và chạy lại đều giữ nguyên tệp ngoài giao dịch. Trong lần thành công, so cả danh sách bản ghi và nội dung backup. Chạy lần hai không làm thay đổi dữ liệu đã chuyển.

### V3-06 · Catalog phải phân biệt thiếu dữ liệu với có thể gỡ an toàn

**Tái hiện.** Với `catalog.json` chứa `[{`, lệnh `/ma catalog check` để `JsonSyntaxException` thoát khỏi trình xử lý. Với `[]`, lệnh `/ma catalog impact unknown` trả thông báo có thể gỡ an toàn. Hai ca gọi trực tiếp [MaCommand](../paper/src/main/java/dev/mythicassets/paper/command/MaCommand.java#L1707) với người gửi mô phỏng có quyền. Lệnh này chỉ báo cáo tác động.

**Hướng sửa.** Kiểm tra JSON, kiểu dữ liệu, ID bắt buộc và ID trùng ngay khi đọc. Hiện tên tệp và vị trí sai cho quản trị viên. Tách danh mục có thể cài khỏi danh sách thực sự đang hoạt động. [PackDependencyResolver](../core/src/main/java/dev/mythicassets/core/catalog/PackDependencyResolver.java) cần kiểm tra đích tồn tại và duyệt cả phụ thuộc gián tiếp. Nếu không xác định được pack đang cài, báo thiếu thông tin. Chỉ kết luận an toàn khi biết đích và mọi liên kết bị ảnh hưởng.

**Ca đóng lỗi A06.** Dùng JSON hợp lệ, tệp trống, JSON cắt giữa chừng, ID trùng, gói thu hồi, renderer thiếu và chuỗi A → B → C. Khi xét gỡ C, hiện B trực tiếp và A gián tiếp. Với chu trình, dừng có thông báo. Với người thiếu quyền, chặn trước khi đọc tệp. Không có ngoại lệ chưa xử lý hoặc thông báo an toàn cho ID lạ.

### V3-07 · Cache phải trả đúng danh tính build

**Tái hiện.** Gọi [DeterministicPackBuilder.build](../core/src/main/java/dev/mythicassets/core/zip/DeterministicPackBuilder.java#L115) hai lần trên cùng đầu vào và cùng `PackBuildCache`. Lần A trả A. Lần B trúng cache nhưng `manifest.buildId` vẫn là A. Lệnh build Paper hiện gọi hàm ba tham số, chưa đi qua cache này.

**Hướng sửa.** Chỉ dùng lại nội dung không phụ thuộc lần build. Tạo manifest và snapshot nhất quán với ID mới, giữ cảnh báo của lần build sạch. Kiểm tra phiên bản compiler, định dạng client, thư mục nhập, cấu hình ảnh hưởng đầu ra và quy tắc kiểm tra khi tạo khóa. Giới hạn RAM theo byte và số mục, công bố số lần trúng, trượt, loại và quay về build sạch. Tách cache biên dịch khỏi cache HTTP. Giai đoạn đầu chỉ gọi đây là tái sử dụng toàn bộ build khi đầu vào giống nhau.

**Ca đóng lỗi A07.** A rồi B phải trả hai ID tương ứng, cùng checksum ZIP nếu nội dung như nhau. Ghi cả hai vào BuildStore, tải lại sau restart, áp dụng B và rollback A. Đổi một PNG dùng chung, xóa model, sửa YAML, đổi target hoặc làm hỏng cache thì đầu ra phải khớp build sạch. Kiểm tra snapshot, cảnh báo, dung lượng và các trường hợp chạy song song.

### V3-08 · Tách dịch giao diện plugin khỏi nhập bản dịch của pack

**Tái hiện.** Dùng tệp duy nhất dưới `contents/demo/configs/lang.yml`.

```yaml
info:
  namespace: demo
dictionary:
  vi_vn:
    test: hello
```

Bộ nhập đếm một khóa nhưng trả `applied=false` và không tạo `translations/vi_vn.yml`. Nguyên nhân là bộ lọc loại namespace chưa có asset sau khi đã đếm khóa dịch. Bài kiểm thử hiện có ghép dictionary với item nên không đi qua trường hợp này.

**Hướng sửa.** Báo riêng số đọc, hợp lệ, dự kiến ghi, đã ghi và bỏ qua. Preview luôn ghi rõ là dự kiến. Khi chỉ có dictionary hợp lệ, cho xuất sang bản nháp dịch riêng, không tạo pack rỗng hoặc thay namespace. Nếu chưa hỗ trợ cấu trúc nguồn, chỉ rõ tệp và cách chuyển thủ công. Với khóa trùng, đưa ra hai nguồn và yêu cầu chọn ưu tiên. Nêu rõ tệp chỉ được xuất hay đã có đường nạp vào game.

**Ca đóng lỗi A08.** Thử dictionary thuần, loại phẳng cũ, nhiều locale, placeholder, dấu tiếng Việt, khóa trùng giữa hai tệp và trường hợp ghép item. Đối chiếu báo cáo với tệp thực. Với dữ liệu ItemsAdder 4.0.11, kiểm tra từng mục trong 12 mục chưa hỗ trợ. Không tính việc bỏ qua im lặng là cải tiến.

<a id="integration"></a>
## 3. Phạm vi v3.1 · Nối chức năng core với Paper

V3.0.0 đã có các lớp hỗ trợ bên dưới. Qua rà soát mã tại mốc đối chiếu, chưa thấy chúng tham gia đầy đủ vào các đường lệnh tương ứng. Mỗi hạng mục cần một phép thử đi từ hành động của admin hoặc người chơi đến kết quả trên đĩa, trên client hoặc trong profiler.

### I01 · Khởi động, nâng cấp và phục hồi

1. Khởi động ở trạng thái chưa cho phép ghi. Đọc phiên bản và chạy kiểm tra không thay đổi dữ liệu. Xử lý V3-05 trước khi tự động gọi công cụ chuyển đổi.
2. Chuẩn bị backup có mã lần chạy và bảng đối soát cho từng kho. Thực hiện trên bản tạm, xác minh nội dung rồi mới công bố metadata mới. Phiên bản trong metadata phải phản ánh dữ liệu đã ghi thành công.
3. Mở listener và lệnh thay đổi dữ liệu sau khi có quyết định tương thích. Khi bị khóa, cho admin xem lý do qua `/ma status` và `/ma diag`. Nếu plugin không thể bật, ghi cách phục hồi trong log khởi động.
4. Khi reload hoặc disable, dừng nhận việc mới, kết thúc hoặc hủy tác vụ cũ. Kiểm tra phiên hoạt động trước lúc ghi và trước lúc trả kết quả. Không để tác vụ của phiên trước thay đổi dữ liệu vừa nạp.

**Nghiệm thu** — chạy A02 và A05 trên Paper với dữ liệu cũ, hiện hành, đời mới và metadata sai. So số người chơi, từng quyền sở hữu, thời hạn, phần thưởng, thống kê và dữ liệu của một người qua hai lần restart. Chặn phát hành nếu trạng thái khóa chỉ làm mất thông báo lỗi mà dữ liệu vẫn đổi.

### I02 · Cộng tác chỉnh pack và kiểm soát thay đổi

Dùng [DraftLockStore](../core/src/main/java/dev/mythicassets/core/author/DraftLockStore.java) cho thao tác lưu, ghi đè, activate và restore. Gắn ID draft với tác giả, phiên bản nội dung và dấu nhận diện pack đích. Kho hiện nằm trong bộ nhớ nên khi restart phải lấy lại phiên bản từ tệp hoặc buộc mở lại draft. Kiểm tra thay đổi do chỉnh YAML bên ngoài. Thoát phiên không được xóa công việc đã lưu.

**Nghiệm thu** — A và B mở cùng bản 7. A lưu thành 8. B lưu bản 7 phải nhận danh sách khác biệt và còn bản nháp của mình. Lặp lại sau restart và sau khi sửa tệp bằng trình soạn thảo. Nếu A đang activate còn B import cùng namespace, chỉ một giao dịch được thay đích, giao dịch còn lại phải xem lại trạng thái mới. Chạy lại A04.

### I03 · Ngôn ngữ, chẩn đoán và API

- Nạp [MessageCatalog](../core/src/main/java/dev/mythicassets/core/i18n/MessageCatalog.java) theo `messages.language` lúc bật và reload. Ưu tiên nhóm lệnh import, author, catalog, status, diag, perf và lỗi dữ liệu. Giữ ID lỗi ổn định để addon không phải phân tích câu tiếng Việt.
- Tách chuỗi người chơi, thông báo quản trị và log kỹ thuật. Mỗi lỗi cần giá trị nhận được, giá trị hợp lệ, thao tác khắc phục và lệnh thử lại. Giữ nguyên placeholder khi chuyển ngôn ngữ. Thiếu khóa thì dùng tiếng Anh rồi mã khóa.
- Phân biệt tính năng có trong API với tính năng sử dụng được ở server hiện tại. Chỉ thông báo hỗ trợ khi dịch vụ đã sẵn sàng. Với thay đổi API, chạy cả JAR addon cũ và [addon mẫu](../examples/sample-addon) biên dịch lại.
- Cho `/ma diag` hiện phiên bản thực, trạng thái khóa ghi, ngôn ngữ, renderer, cache và nguồn đo hiệu năng. Tiếp tục lọc token, URL riêng và định danh người chơi trước khi xuất bundle.

**Nghiệm thu** — đổi vi → en → vi qua reload, thử cùng lỗi từ console và người chơi, kiểm tra cả tài khoản thiếu quyền. API, status và diag phải đồng nhất với kết quả A03. Chạy với và không có BetterModel, MythicMobs hoặc catalog hợp lệ. Đảm bảo addon không nhận sự kiện lặp sau reload.

### I04 · Build và phát hành có thể kiểm tra lại

Chỉ kết nối cache với `/ma build` sau A07. Giai đoạn thử nghiệm có tùy chọn tắt cache và thực hiện build sạch. Để thao tác đọc, nén và tính checksum ngoài luồng server. Chụp dữ liệu cần từ Bukkit trên luồng phù hợp. Khi quay lại, xác nhận phiên plugin và nguồn chưa thay đổi trước khi cập nhật build đang dùng.

**Nghiệm thu** — đo ba lượt build lạnh và ba lượt nóng ở 100, 1.000 và 5.000 item. Chạy lại sau khi sửa một texture và sau khi xóa tài nguyên. Ghi thời gian, RAM, kích thước ZIP, hit/miss và checksum theo từng lượt. Không mở mặc định nếu chưa chứng minh kết quả nhất quán hoặc lợi ích không bù chi phí bộ nhớ. Khi tắt cache phải quay lại đường build sạch ngay.

### I05 · Hiệu năng và vòng đời tài nguyên

[Bộ đo hiện có](../core/src/main/java/dev/mythicassets/core/perf/TickMetricsTracker.java) tách thời gian render và thời gian xử lý tick. Cần nối `recordServerMsptNanos` với nguồn đo Paper phù hợp ở từng phiên bản. Không lấy khoảng cách giữa hai lần chạy scheduler làm MSPT vì nó chứa cả thời gian chờ. Khi thiếu nguồn đo, hiển thị chưa có dữ liệu thay vì 0 ms.

| Chỉ số đề xuất trong báo cáo | Cách xác nhận |
|---|---|
| MSPT trung bình, p95, p99, số mẫu, độ dài cửa sổ | So cùng khoảng thời gian với profiler. Chỉ hiện phân vị khi có mẫu từng tick. Nếu nguồn chỉ trả trung bình, chỉ báo trung bình |
| Thời gian render hiệu ứng, hạt và khung trang trí bỏ qua | Chơi cùng cảnh ở NORMAL và REDUCED. Giảm trang trí vẫn giữ đúng vùng cảnh báo và thời điểm đòn |
| Entity, ItemDisplay, phiên emote và tác vụ theo chủ | Sau 100 lần tạo/hủy rồi chờ 60 giây, số đối tượng do phiên đã đóng sở hữu phải về 0 |
| FPS, thời gian khung hình, băng thông | Đo trên client thật cố định cấu hình. Ghi riêng kết nối mô phỏng và người chơi thật |

**Nghiệm thu** — so nền, sảnh và boss ở 1, 10, 30, 50 kết nối. Làm nóng 5 phút, đo 15 phút, lặp ba lượt. Ngưỡng đề xuất ở máy tham chiếu là p95 ≤ 45 ms, p99 ≤ 50 ms, FPS trung vị giảm tối đa 15% so với nền cùng cảnh. Nếu nền đã vượt ngưỡng thì đo lại môi trường. Không quảng bá sức tải từ số liệu giả lập. Hoãn thử 100–200 người đến khi mức 50 có dữ liệu và không rò rỉ tài nguyên.

<a id="delivery"></a>
## 4. Thứ tự triển khai và điều kiện chuyển mốc

| Đợt | Phạm vi giao | Bằng chứng cần có trước khi chuyển tiếp |
|---|---|---|
| 1 · Tạo test hồi quy | Chuyển A01–A08 vào JUnit, tạo dữ liệu giả nhỏ nhất. Tách ca hợp lệ và ca bị từ chối | Trên v3.0.0, ca lỗi thất bại đúng lý do. Ca đối chứng vẫn đạt |
| 2 · Chặn mất dữ liệu | V3-01, V3-02 và V3-05. Bắt đầu bằng chặn ghi không an toàn, chưa tự động nâng dữ liệu | Báo cáo chênh lệch ID, đối soát byte, ngắt giữa giao dịch và phục hồi thành công |
| 3 · Bản vá 3.0.1 | V3-03, V3-04, V3-06 cùng các bản sửa đợt 2 | Chạy qua lệnh Paper, addon, hai nhánh Paper và thử trở về bản trước |
| 4 · 3.1 thử nghiệm | V3-07, V3-08. Hoàn thiện I01–I03, tích hợp I04 sau A07 và đo I05 | Kiểm tra trọn ba luồng nâng cấp, chỉnh draft và build. Ghi rõ phần nào có thể tắt riêng |
| 5 · 3.1 ứng viên phát hành | Server thử, nhiều client, hiệu năng, nâng cấp và phục hồi | Bảng kết quả theo môi trường, video, log, checksum, danh sách giới hạn đã biết và quyết định phát hành |

**Phạm vi hoãn.** Giữ GUI editor đầy đủ, marketplace, shader nâng cao và loại entity mới cho mốc sau. Nếu cache chưa sẵn sàng, v3.1 có thể giữ build sạch và công bố rõ giới hạn. Không dùng cách này để bỏ qua lỗi bảo vệ dữ liệu.

<a id="tests"></a>
## 5. Kế hoạch kiểm thử thực thi được

### 5.1. Nơi đặt kiểm thử hồi quy

| Mã | Điểm bắt đầu trong bộ test hiện có | Ca bổ sung quan trọng |
|---|---|---|
| A01, A08 | ItemsAdderImporterTest, V201RegressionCoreTest, V23MigrationCacheAndTelemetryCoreTest | ID ngoài tám nhóm, đích lỗi, chỉ có dictionary, ghi đè trộn nhiều namespace |
| A02, A05 | V30CompatAndCatalogCoreTest và test vòng đời Paper mới | Đường ghi thật qua API và sự kiện, từ chối v4, lưu lại sau shutdown, tệp ngoài giao dịch |
| A03 | V24SdkAndDiagPaperTest, V30CompatAndCatalogCoreTest | Dùng số schema thật từ API để build pack. Không giả lập sẵn giá trị kỳ vọng |
| A04, I02 | V201RegressionAndCommandPaperTest, V24AuthorSdkAndDiagCoreTest | Kích hoạt sang thư mục thứ hai, hai tác giả, sửa ngoài plugin, restore |
| A06, I03 | V30CompatAndCatalogCoreTest, V24SdkAndDiagPaperTest | JSON dở dang, gói lạ, chuỗi phụ thuộc, ngôn ngữ, quyền và thông tin nhạy cảm |
| A07, I04, I05 | V23MigrationCacheAndTelemetryCoreTest, V23DeliveryAndEndurancePaperTest | Build A/B và lưu lại cả hai, cảnh báo, hỏng cache, mất nguồn đo, hủy tác vụ |

Mỗi PR cần đầu vào tối thiểu, kết quả trước sửa, bản sửa, ca đối chứng, kết quả sau sửa và đường quay lui. Giữ mã test trong cùng PR, không đưa dữ liệu người chơi, JAR thương mại hoặc pack riêng vào Git.

### 5.2. Lệnh hiện có trong repo

Từ thư mục gốc với JDK 25 và Python 3.10+. Những lệnh lọc dưới đây chạy các lớp hiện có. Các mã A01–A08 và I01–I05 là mã kế hoạch, chưa phải test Gradle độc lập.

```sh
./gradlew quickCheck
./gradlew :core:test --tests '*ItemsAdderImporterTest' --tests '*V201RegressionCoreTest' --tests '*V23MigrationCacheAndTelemetryCoreTest' --tests '*V30CompatAndCatalogCoreTest'
./gradlew :paper:test --tests '*V201RegressionAndCommandPaperTest' --tests '*V24SdkAndDiagPaperTest' --tests '*V23DeliveryAndEndurancePaperTest'

# Bộ đầy đủ trên cấu hình tham chiếu
./gradlew clean quickCheck check jacocoTestReport mutationTest --no-daemon
python3 tools/refactor_guard.py report
(cd examples/sample-addon && ../../gradlew clean build --no-daemon)
```

Để đối chiếu trước và sau refactor, xem [Shift Left](KIEM_THU_SHIFT_LEFT.md). Cố định JDK, Paper, thư viện cục bộ và nhóm PIT. Với ItemsAdder, đặt bản hợp lệ tên `target.jar` trong thư mục riêng và chạy `./gradlew -PlocalLibsDir=/duong/dan/thu-muc check :paper:jar`. Kiểm tra LocalClasspathTest thực sự chạy. Chạy thêm một lượt không có ItemsAdder để xác nhận plugin vẫn độc lập.

### 5.3. Paper thật và client thật

Giữ [ma trận CI](../.github/workflows/ci.yml) và [P01–P05](../tools/paper-e2e-verify.py). Trên máy thử tách biệt, đọc script trước khi chạy `python3 tools/paper-e2e-verify.py`. Script tải Paper, ghi `eula=true` và tạo lại dữ liệu dưới `/tmp/mythicassets-paper-e2e`. Chỉ chạy khi người vận hành đã chấp thuận EULA, có JAR đúng phiên bản và không dùng thư mục dữ liệu thật.

| Ca đề xuất | Tác vụ từ bên ngoài plugin | Quan sát bắt buộc |
|---|---|---|
| P06 | Boot với dữ liệu cũ, v4 và metadata hỏng. Thử thay đổi stat bằng addon rồi restart | Mở ghi đúng điều kiện. Khi bị chặn, dữ liệu không đổi và admin có cách xử lý |
| P07 | Preview → sửa đích → apply, sau đó thử import mẫu mất effect và hai người activate đồng thời | Chặn preview cũ, giữ effect, không trùng ID, chỉ một giao dịch thắng |
| P08 | Tạo build A/B, reload khi có tác vụ đang chạy, apply rồi rollback | Build ID đúng ở CLI, manifest, registry và bản tải. Không áp dụng kết quả cũ sau reload |
| P09 | Đổi ngôn ngữ, kiểm tra catalog lỗi rồi sửa lại và chạy diag | Không cần restart để đọc lại cấu hình được hỗ trợ. Thông báo khớp trạng thái và không lộ dữ liệu riêng |
| P10 | Chạy ba cảnh mẫu và đo tải theo I05 | Có số liệu nguồn, ảnh/video và kết quả dọn tài nguyên cho từng cảnh |

**Giữ các cải tiến cũ.** MA-02–05 đã qua bốn ca emote bổ sung. MA-06–08 đã có kiểm thử lập lịch và tỉ lệ trong mã. MA-01 và MA-09 đã qua ca gốc nhưng phải giữ thêm A04 và A01. Dùng [danh sách lỗi v2](issues-v2.0.0.md) để so lại từng trường hợp.

- **Standalone Automaton và Shadowmancer** — một client bấm cổng, client thứ hai vào muộn. Không gọi tick thủ công. Đo đầu, khớp và ghế ở 0,5×, 1×, 2×. Tắt MythicMobs, quan sát ít nhất hai chu kỳ cảnh báo và sát thương boss, hủy trận và kiểm tra thưởng đúng một lần.
- **Lantern Festival** — ba người thử emote đôi, đổi lựa chọn ẩn sau lời mời, hồi chiêu đúng biên, chuyển nhóm rồi host cũ thoát. Kiểm tra hóa thân khi PvP, đổi world và đăng nhập lại.
- **Sunset Raceway** — bốn người thử ghế, xuống xe khi tài xế rời trước, khu vực cấm bay, pet và cosmetic. Kiểm tra quyền bay gốc, điểm xuống an toàn và số entity sau khi rời khu vực.

Lặp lại với client từ chối pack, tài khoản thiếu quyền và ít nhất một lần mất kết nối. Trên bản Paper có phiên bản plugin bổ trợ tương thích, tách kết quả standalone, BetterModel, MythicMobs và ItemsAdder thật. Thiếu môi trường thì ghi chưa chạy, không suy diễn từ CI.

<a id="release"></a>
## 6. Điều kiện phát hành, dừng và phục hồi

### 6.1. Danh sách duyệt bản 3.1.0

- [ ] Không còn P0. Các luồng P1 được bật đã có bằng chứng chạy từ lệnh hoặc sự kiện thật.
- [ ] A01–A08 đã có ca hồi quy trong dự án. Với chức năng để tắt, ghi rõ lý do, cấu hình mặc định và cách bật để thử.
- [ ] API, cấu hình, tài liệu, JAR, CLI và ví dụ cùng mô tả một mức hỗ trợ. Addon cũ và mới đã được thử.
- [ ] Có log CI, JUnit, JaCoCo, PIT, thử server và bằng chứng client cho từng nhánh được công bố. Đánh giá nhánh xử lý lỗi và lệnh thật bên cạnh tỷ lệ coverage.
- [ ] Chuyển một bản sao dữ liệu đang dùng rồi phục hồi thành công. Lưu danh sách ID và số lượng theo loại trước/sau, checksum cùng kết quả đối chiếu kho.
- [ ] Có máy thử, cấu hình, số kết nối và thời gian đo cho mọi tuyên bố sức tải. Đã kiểm tra kịch bản tắt cache hoặc quay về cấu hình cũ.
- [ ] Cập nhật [changelog](CHANGELOG.md), [schema](schema.md), [hướng dẫn chuyển ItemsAdder](migration-itemsadder.md), [ma trận](COMPAT-MATRIX.md) và [thủ tục phát hành](release.md) theo kết quả thực tế.

### 6.2. Quyết định khi có sự cố

| Tín hiệu | Dừng ngay | Cách kiểm chứng trước khi mở lại |
|---|---|---|
| Preview bỏ sót ID, đích bị thay ngoài dự kiến | Dừng import và apply, giữ log, bản lỗi và backup | Khôi phục nguồn theo namespace, build sạch, đối soát registry và liên kết trước khi phân phối |
| Dữ liệu mới hơn vẫn bị ghi, mất quyền hoặc nhân thưởng | Tạm dừng ghi và đóng truy cập vào phần liên quan. Sao lưu trạng thái sự cố | Khôi phục đồng bộ plugin, world và các kho từ cùng thời điểm. Đối chiếu giao dịch phát sinh sau mốc sao lưu |
| Build ID lệch, ZIP sai hoặc cache hỏng | Tắt cache, dừng phân phối bản lỗi | Build sạch hoặc chọn build hợp lệ, đối chiếu checksum và thử client mới lẫn client đang online |
| Thiếu cảnh báo đòn, entity tồn dư, tải vượt ngưỡng | Dừng tăng tải và tắt cảnh gây lỗi | Đo lại cùng máy, số người và thời lượng. Xác nhận hình ảnh, sát thương và dọn tài nguyên |

Rollback build chỉ khôi phục pack và registry. Khi dữ liệu bền vững đã đổi, dùng [runbook phục hồi](runbook-upgrade-recovery.md). Không mở lại server chỉ dựa trên việc plugin khởi động thành công.

### 6.3. Mẫu bàn giao mỗi vấn đề

```text
Mã ca / commit / người xác minh / ngày
Paper / Java / client / plugin bổ trợ / phiên bản dữ liệu
Điều kiện đầu, thao tác và kết quả kỳ vọng
Kết quả quan sát, số lần tái hiện, ID và tệp thay đổi
Bằng chứng trước và sau sửa, log đã lọc dữ liệu riêng
Kết quả phục hồi và giới hạn còn lại
Kết luận: đạt / lỗi / bị chặn / chưa chạy
```

Tham khảo [kế hoạch v2–v3](KE-HOACH-CAI-TIEN-V2-V3.md) để giữ các tiêu chí gameplay và tải qua những lần thay đổi tiếp theo.
