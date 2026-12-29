# Kiểm thử sớm và bảo vệ hành vi khi sửa MythicAssets

Chạy `./gradlew quickCheck --continuous` khi sửa Java, YAML hoặc tài nguyên mẫu. Đây là cách áp dụng [Shift Left của MythicExpansion](https://github.com/Locgg1712/MythicExpansion/blob/a4124a2d98f025cb101eb4da03bc56970a41e649/docs/KIEM_THU_SHIFT_LEFT.md) cho hai module `core` và `paper`.

## Chọn lệnh theo công việc

Dùng JDK 25 và Gradle Wrapper ở thư mục gốc. Công cụ so mốc dùng Python 3.10+ với thư viện chuẩn. Trên Windows dùng `gradlew.bat` và `py -3`.

| Khi nào | Lệnh |
|---|---|
| Đang chỉnh pack hoặc Java | `./gradlew quickCheck --continuous` |
| Muốn xem mọi lỗi trong nhóm nhanh một lần | `./gradlew quickCheck --no-fail-fast` |
| Khoanh vùng phần giới hạn tải pack | `./gradlew :paper:test --tests '*DeliveryPolicyContractTest'` |
| Chạy toàn bộ test, kiểm tra JAR và đo độ phủ | `./gradlew clean check jacocoTestReport` |
| Thử mức độ phát hiện thay đổi trong logic | `./gradlew mutationTest` |
| Chạy như CI trên bản Paper mặc định | `./gradlew clean quickCheck check jacocoTestReport mutationTest --no-daemon` |
| Tóm tắt các báo cáo đã tạo sau lệnh CI | `python3 tools/refactor_guard.py report` |

Nhóm nhanh dùng JUnit 5 với `@Tag("contract")` và dừng ở lỗi đầu tiên. Nhóm này nằm trong bộ test đầy đủ. Tắt trình theo dõi bằng Ctrl+C. Khi hệ thống tệp không hỗ trợ theo dõi, dùng `./gradlew quickCheck` một lần.

- **Core** theo dõi thư mục `fixtures/`, gồm cả YAML, PNG, JSON và âm thanh đọc trực tiếp từ đĩa. Các ca C01–C07 kiểm tra pack, lỗi cấu hình, model, ZIP, xung đột và âm thanh. Các ca bổ sung kiểm tra Shadowmancer, import, ánh xạ ID, công cụ quản trị, công cụ đào và đồ rơi.
- **Paper** dùng tài nguyên đã qua `processResources` trên classpath. Kiểm tra quyền trong `plugin.yml`, cấp item, HUD, khôi phục build, chuyển dữ liệu, URL và hạn mức tải. Bài thử cần JAR thương mại thuộc bộ đầy đủ.
- **Ví dụ kiểm tra đầu vào** — Trong bản sao, đổi riêng `cooldown_ms` của Shadow Staff từ 1500 thành 1501 trong [pack mẫu](../fixtures/packs/shadowmancer_full/pack.yml). Lần chạy lại phải báo sai thời gian hồi trong `ShadowmancerFullFixtureTest`. Khôi phục file mẫu sau khi thử. Khi chủ ý đổi luật chơi, duyệt cả thay đổi cấu hình và kỳ vọng của test.

## So sánh trước và sau khi rút gọn code

```sh
# Trên bản đang hoạt động đúng
python3 tools/refactor_guard.py save

# Sau khi sửa
python3 tools/refactor_guard.py compare
```

Cả hai lệnh chạy build sạch với nhóm nhanh, toàn bộ test, kiểm tra JAR, JaCoCo và PIT. Dùng cùng JDK, phiên bản Paper và bộ thư viện cục bộ. Mốc mặc định ở `.gradle/refactor-baseline.json` và được Git bỏ qua. Có thể truyền cùng một đường dẫn riêng sau `save` và `compare`. Công cụ từ chối ghi đè và từ chối lưu trong các thư mục build sẽ bị xóa.

Công cụ trả mã lỗi nếu mất hoặc đổi tên test, bỏ test khỏi nhóm nhanh, đổi lớp được PIT kiểm tra hoặc giảm tỷ lệ dòng, nhánh hay đột biến bị phát hiện ở từng module. Lỗi chạy PIT hoặc kết quả thiếu cũng dừng so sánh. Số dòng Java và kích thước JAR giúp xem chênh lệch, không dùng để kết luận server chạy nhanh hơn.

Chỉ ca `LocalClasspathTest.localTargetJarIsLoadableWhenPresent()` được phép bỏ qua khi thiếu `local-libs/target.jar`. Nếu mốc trước đã chạy ca này mà lần sau bị bỏ qua, phép so sánh sẽ báo thiếu. Không đưa thư viện thương mại lên Git.

Nếu phép so sánh báo giảm, xem test bị mất và các thay đổi còn lọt trước khi chấp nhận mốc mới. Công cụ không thể nhận ra mọi trường hợp làm yếu một assertion mà vẫn giữ nguyên tên và các tỷ lệ.

## Đọc báo cáo

[CI](../.github/workflows/ci.yml) kiểm tra JAR và chạy test trên năm phiên bản Paper API. Bản tham chiếu `26.3.build.278-stable` chạy thêm nhóm nhanh, JaCoCo và PIT. Báo cáo được giữ 14 ngày kể cả khi quy trình gặp lỗi sau khi tạo báo cáo.

Trong từng thư mục `core/build/reports/` và `paper/build/reports/`, mở `tests/quickCheck/index.html`, `tests/test/index.html`, `jacoco/test/html/index.html` hoặc `pit/index.html`. JaCoCo đo các dòng và nhánh đã được thực thi trong module. PIT thay đổi bytecode có chủ đích rồi kiểm tra xem các test có phát hiện được hay không.

| Module | Lớp PIT kiểm tra | Bộ test dùng cho PIT |
|---|---|---|
| Core | AssetId, WorldRuleMatcher, BlockLootCalculator | AssetIdTest, BlockRulesContractTest, BlockLootAndEmojiTest |
| Paper | ExternalHostResolver, RateLimiter | DeliveryPolicyContractTest |

PIT áp dụng ngưỡng phát hiện 90% và độ phủ dòng 95% riêng cho nhóm lớp được chọn của từng module. Khi thêm một nhóm mới, chạy thử trước, đọc các dòng chưa phủ và đột biến còn sống. Các lớp chạy PIT và tên test nằm trong [build.gradle.kts](../build.gradle.kts). Thư viện đo lường tách khỏi JAR phát hành.

### Lần đo ban đầu trên Paper API 26.3

| Module | Chạy nhanh | Đạt trong bộ đầy đủ | Bỏ qua | Dòng JaCoCo | Nhánh JaCoCo | PIT phát hiện |
|---|---:|---:|---:|---:|---:|---:|
| Core | 61 | 79 | 0 | 81,91% | 62,90% | 127/136 |
| Paper | 16 | 47 | 1 | 30,66% | 23,83% | 58/63 |

Số liệu được đo với JDK 25, không có `target.jar`. Độ phủ dòng do PIT tính trên năm lớp là 150/155 ở core và 69/71 ở paper. Những đột biến còn sống gồm điều kiện biên ở Fortune, vị trí dấu phân tách ID, URL và thời gian nạp lại hạn mức. Kiểm tra xem dữ liệu hợp lệ có tạo ra khác biệt quan sát được trước khi thêm ca mới.

## Khi phát hiện lỗi thực tế

1. Lưu phiên bản Paper, cấu hình tối thiểu, thao tác, kết quả mong đợi và kết quả quan sát.
2. Viết ca tái hiện ở tầng gần hành vi nhất. Cố định nguồn ngẫu nhiên và đồng hồ nếu cần. Đảm bảo ca mới thất bại đúng lý do trên mã cũ.
3. Sửa phần gây lỗi, chạy lại nhóm liên quan, sau đó chạy bộ đầy đủ. Khi thu gọn logic, dùng thêm phép so mốc.
4. Với sự kiện Bukkit, chuyển world, hiển thị model và tải pack, làm tiếp [P01–P05 và G01–G03](plan.md#6-kiểm-thử-sớm-và-bảo-vệ-khi-tối-ưu-code) trên server và client thật. Các kiểm tra JVM chưa xác nhận được những tình huống này.

Xem [đánh giá importer v0.5.0](review-v0.5.0.md) về 12 ca chẩn đoán riêng. Những hạn chế đã biết của importer cần được sửa và có test hồi quy trước khi công bố hỗ trợ.
