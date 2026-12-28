# MythicAssets — Kế hoạch khởi tạo plugin Paper độc lập

**Trạng thái** Đề xuất kỹ thuật cho repository mới. MythicAssets là tên tạm. Các lệnh, cấu hình và API bên dưới là đặc tả dự kiến.

**Mục tiêu đầu tiên** Thả một thư mục chứa YAML và PNG vào server, kiểm tra lỗi, tạo resource pack rồi nhận được Orb đúng ngoại hình trong Minecraft. Server chỉ cần Paper và MythicAssets. Người chơi dùng client vanilla và chấp nhận resource pack.

## 1. Vì sao tách dự án?

Người đã tự làm resource pack vẫn có thể giữ nguyên JSON và texture của mình. Giá trị của plugin là kiểm tra liên kết giữa các file, phát hiện xung đột khi ghép nhiều pack và giữ vật phẩm cũ hoạt động sau cập nhật. Tách riêng cho phép server không dùng hệ thống chiến đấu vẫn cài được plugin.

| Thành phần | Trách nhiệm |
|---|---|
| MythicAssets | ID vật phẩm, tạo ItemStack, đọc và sinh tài nguyên, kiểm tra, gộp, xuất ZIP |
| BetterModel | Xương, animation và hiển thị model thực thể. MythicAssets đọc ZIP đã xuất khi quản trị viên chọn gộp |
| MythicExpansion | Vũ khí, thao tác chuột, combo, trạng thái và kỹ năng. Tra cứu ngoại hình qua API tùy chọn |
| Quản trị viên | Chọn nguồn tài nguyên, nơi lưu ZIP và cơ chế gửi pack cho client |

Không yêu cầu ItemsAdder, MythicMobs, BetterModel hoặc MythicExpansion khi biên dịch và chạy bản cơ sở. Nếu cần nhập dữ liệu ItemsAdder sau này, viết trình chuyển đổi riêng cho một tập trường được công bố, có chế độ xem trước và báo trường chưa hỗ trợ. Chỉ dùng tài nguyên có quyền sử dụng. Không đưa JAR thương mại vào Git hay bản phát hành.

## 2. Mốc đầu tiên — một vật phẩm hoạt động từ đầu đến cuối

Nhắm Paper 26.3 và JDK 25 theo môi trường thử Shadowmancer. Xác minh lại bản Paper API, Gradle Wrapper hỗ trợ JDK và định dạng pack trên client mục tiêu trước khi khóa phiên bản trong CI. Dùng Java, Gradle Kotlin DSL và JUnit 5. Ưu tiên Paper API công khai.

### Dữ liệu mẫu

~~~text
plugins/MythicAssets/
  packs/shadowmancer/
    pack.yml
    textures/item/orb.png
  imports/
  builds/
~~~

~~~yaml
schema: 1
namespace: shadowmancer
items:
  orb:
    material: BLAZE_ROD
    name: "Orb of Shadowmancer"
    texture: item/orb
~~~

Đây là ví dụ 2D tối thiểu để kiểm tra luồng tạo item. Model 3D của classpack thật được thử ở mốc tiếp theo.

- ID đầy đủ là `shadowmancer:orb`. Namespace chỉ nhận `[a-z0-9_.-]+`. Đường dẫn cho phép thêm dấu gạch chéo giữa các thành phần hợp lệ. Từ chối đường dẫn tuyệt đối, thành phần rỗng, `.` và `..`.
- Với `texture: item/orb`, tìm `textures/item/orb.png`. Sinh định nghĩa item trỏ tới model `shadowmancer:item/orb`, model trỏ tới texture `shadowmancer:item/orb`.
- Khi hỗ trợ model có sẵn, cho phép `model: shadowmancer:item/orb` thay cho `texture`. Yêu cầu đúng một trong hai. Giữ nguyên JSON tác giả cung cấp và kiểm tra các tham chiếu.
- Gắn ID logic vào PersistentDataContainer với khóa `mythicassets:item_id`. Gắn ngoại hình qua Paper ItemMeta#setItemModel. Không nhận diện vật phẩm bằng tên hiển thị. Đổi texture phải giữ ID và khóa model cũ.

### Nội dung ZIP cần kiểm tra

~~~text
pack.mcmeta
assets/shadowmancer/items/orb.json
assets/shadowmancer/models/item/orb.json
assets/shadowmancer/textures/item/orb.png
~~~

Metadata ở gốc ZIP. Tách quy tắc phiên bản vào một nơi và xác minh bằng client thật. Không đoán số pack format. Với bản đầu, chép ZIP vào resourcepacks của client thử nghiệm và bật thủ công để kiểm tra trước khi làm tính năng gửi tự động.

## 3. Tổ chức mã nguồn

Khởi đầu với một repository, hai module Gradle và một JAR cài lên server.

~~~text
mythicassets/
  core/       # Đọc YAML, kiểm tra, lập danh sách đầu ra, ghi ZIP
  paper/      # Plugin, lệnh, quyền, ItemStack, tích hợp Paper
  fixtures/   # Pack hợp lệ, pack lỗi, dữ liệu kỳ vọng
  docs/       # Schema, lỗi thường gặp, hướng dẫn phát hành
  gradle/
  gradlew
  gradlew.bat
  settings.gradle.kts
  build.gradle.kts
~~~

`paper` phụ thuộc `core`. Core chạy kiểm thử được khi không có Bukkit. Paper API dùng compileOnly. Kiểm tra JAR phát hành chứa core, plugin.yml và các thư viện chạy cần thiết. Tách API thành module riêng khi có plugin thứ hai sử dụng.

API dự kiến cho MythicExpansion gồm `find(id)`, `createItem(id, amount)`, `identify(stack)` và sự kiện đổi phiên bản registry. Mỗi lần tạo trả về ItemStack riêng. Khi thiếu ID, trả kết quả rỗng có thông báo cho quản trị viên. Nếu MythicAssets vắng mặt, MythicExpansion vẫn dùng đường tạo vật phẩm sẵn có.

## 4. Luồng build và vận hành

| Lệnh đề xuất | Kết quả | Quyền |
|---|---|---|
| /ma validate | Liệt kê tất cả lỗi có thể xác định, không ghi file | mythicassets.validate |
| /ma build | Kiểm tra rồi xuất ZIP và manifest, chưa kích hoạt | mythicassets.build |
| /ma apply <build> | Kích hoạt registry và pack đã kiểm tra | mythicassets.admin |
| /ma rollback | Khôi phục cặp registry và ZIP trước đó | mythicassets.admin |
| /ma give <player> <id> [amount] | Cấp vật phẩm từ registry hiện hành | mythicassets.give |
| /ma inspect | Xem ID, model và phiên bản của item cầm tay | mythicassets.inspect |

Mặc định chỉ cấp quyền cho quản trị viên. Kiểm tra số lượng, người chơi và chỗ trống trước khi cấp. Khi túi đầy, báo lỗi và không cấp một phần.

1. Chụp danh sách đầu vào, đọc YAML an toàn, từ chối khóa lặp và trường không hỗ trợ. Kiểm tra material bằng danh mục Paper thu thập trên luồng chính.
2. Trên luồng nền, phân tích file, kiểm tra tham chiếu, tạo ZIP tạm. Chỉ cho một build chạy mỗi lúc. Nếu nguồn đổi trong khi đọc, hủy và yêu cầu build lại.
3. Sắp xếp đường dẫn, cố định timestamp ZIP và tùy chọn nén. Ghi manifest bên ngoài ZIP gồm phiên bản công cụ, phiên bản đích, nguồn từng file và SHA-256 đầu ra.
4. Mở lại ZIP kiểm tra trước khi công bố. Lưu registry và ZIP cùng thư mục phiên bản. Đổi con trỏ bản đang dùng một cách nguyên tử rồi cập nhật registry trên luồng chính. Nếu thất bại, giữ bản tốt gần nhất.
5. Khi khởi động lại, đọc đúng phiên bản đã kích hoạt. Không xóa thư mục nguồn. Khi client cài thủ công, rollback phía server vẫn cần người chơi đổi lại ZIP tương ứng.

Ví dụ thông báo mong muốn khi gõ sai đường dẫn

~~~text
E_TEXTURE_MISSING  packs/shadowmancer/pack.yml  items.orb.texture
Không tìm thấy textures/item/orb.png cho shadowmancer:orb
Build bị hủy. Phiên bản đang chạy được giữ nguyên.
~~~

## 5. Quy tắc gộp pack ở mốc tiếp theo

- Nhận ZIP BetterModel đã xuất thành công. Không sửa trực tiếp đầu ra của BetterModel. Chỉ một hệ thống chịu trách nhiệm gửi pack gộp cho người chơi.
- Cùng đường dẫn và cùng nội dung thì giữ một bản. Khác nội dung thì dừng, báo cả hai nguồn. Phát hiện cả đường dẫn chỉ khác chữ hoa và chữ thường.
- Với sounds.json, gộp theo namespace và tên sự kiện. Báo lỗi nếu cùng tên có định nghĩa khác nhau. Giữ nguyên dấu gạch dưới trong `shadowmancer:shadow_burst_cast`.
- Sinh một pack.mcmeta theo phiên bản đích. Nếu nguồn dùng overlay hoặc metadata chưa hỗ trợ, dừng và giải thích thay vì bỏ qua.
- Từ chối ZIP có đường dẫn thoát thư mục, mục trùng, liên kết ra ngoài nguồn hoặc vượt giới hạn số file, kích thước giải nén và tỷ lệ nén. Kiểm tra số byte thực trong lúc đọc.
- Khi bổ sung phân phối qua HTTP, dùng URL riêng theo phiên bản. Kiểm tra client tải được trước khi gửi hàng loạt. Ghi nhận trạng thái chấp nhận, từ chối, tải lỗi và áp dụng thành công riêng biệt.

## 6. Kiểm thử sớm và bảo vệ khi tối ưu code

Viết fixture và kết quả mong đợi trước khi viết bộ sinh. Mỗi lỗi phát hiện trong game cần có ca tái hiện tự động ở tầng thấp nhất có thể.

| Mã | Tình huống | Điều kiện đạt |
|---|---|---|
| C01 | YAML ví dụ và PNG hợp lệ | Đúng bốn đường dẫn, JSON tham chiếu đúng texture |
| C02 | Thiếu PNG, sai material, ID trùng | Báo từng lỗi kèm nguồn, không tạo bản mới |
| C03 | JSON lỗi, model cha tạo vòng lặp | Báo chuỗi tham chiếu, không treo |
| C04 | Đảo thứ tự file, đổi thời gian sửa | Cùng SHA-256 ZIP trong cùng môi trường build |
| C05 | Hai ZIP xung đột | Chỉ rõ hai nguồn, giữ bản đang chạy |
| C06 | ZIP chứa ../ hoặc vượt giới hạn | Dừng an toàn, không ghi ngoài thư mục tạm |
| C07 | Tên âm thanh có namespace và dấu gạch dưới | ID trong JSON trùng chính xác ID đầu vào |
| P01 | Paper chỉ cài MythicAssets | Khởi động, build, apply, give và inspect thành công |
| P02 | Đổi tên item, restart, đổi texture | ID cũ vẫn đọc được và model mới hiển thị sau khi đổi pack |
| P03 | Hết dung lượng hoặc build bị gián đoạn | Restart dùng bản tốt trước đó |
| P04 | Hai lệnh build đồng thời, disable giữa chừng | Không ghi đè và không kích hoạt kết quả trễ |
| P05 | Người thường dùng give, số âm, túi đầy | Không phát sinh hoặc làm mất vật phẩm |
| G01 | Client vanilla nhận Orb | Đúng model trên tay và trong túi, không có texture lỗi |
| G02 | Ghép BetterModel và chạy Shadowmancer | Orb và model Knight, Blades, Dragon cùng hiển thị |
| G03 | Phát âm thanh trực tiếp rồi qua skill | Phân biệt lỗi tài nguyên với lỗi gọi skill |

**Trên mỗi pull request** chạy `./gradlew clean check`, xác minh JAR và so sánh nội dung ZIP với mẫu chuẩn đã duyệt. Không tự cập nhật mẫu chuẩn khi test đỏ. Chạy test Paper trên server tạm riêng trước khi merge thay đổi tích hợp. Ghi rõ ca chưa chạy.

**Trước khi tối ưu** lưu mốc đo với 100, 1.000 và 5.000 item. Đo thời gian build sạch, build lại sau khi đổi một PNG, bộ nhớ đỉnh, dung lượng ZIP và thời gian chiếm luồng chính. Chạy cùng máy, JDK và dữ liệu. So sánh trung vị nhiều lần, kèm log và khác biệt đầu ra. Chỉ thêm cache khi số đo cho thấy cần thiết. Không lấy số dòng code giảm làm tiêu chí duy nhất.

**Nghiệm thu Shadowmancer** chạy một lượt chỉ có MythicAssets rồi một lượt có BetterModel, MythicExpansion và MythicMobs. Ghi commit, phiên bản plugin, ZIP, log client/server và ảnh thật. Tách cấu hình gốc khỏi bản chỉnh thử. Các lỗi mxSound, mxPotion và Recall từng gặp thuộc phần thực thi kỹ năng, cần theo dõi riêng. Ảnh model đúng chưa chứng minh sát thương, âm thanh hay cooldown đúng.

## 7. Thứ tự triển khai

- [ ] **PR 1 — Khung và kiểm thử.** Khóa toolchain, dựng core và paper, thêm CI, fixture Orb tự tạo và kiểm tra JAR tải được trên Paper.
- [ ] **PR 2 — Build ngoại tuyến.** Hoàn thiện YAML, kiểm tra ID, PNG, sinh JSON và ZIP. Đạt C01, C02, C04.
- [ ] **PR 3 — Vật phẩm trong game.** Hoàn thiện lệnh, quyền, lưu phiên bản và rollback. Đạt P01–P05 và G01. Đây là mốc 0.1.
- [ ] **PR 4 — Classpack.** Thêm model có sẵn, âm thanh, gộp BetterModel và chạy các ca còn lại. Xuất báo cáo Shadowmancer cho mốc 0.2.
- [ ] **PR 5 — Phân phối.** Thêm gửi pack tự động, theo dõi trạng thái client và thử rollback với hai người chơi. Không bắt buộc dịch vụ bên ngoài.
- [ ] **Sau khi ổn định** đánh giá font, icon, giáp và công thức chế tạo theo nhu cầu. Furniture, block tùy chỉnh và sinh thế giới cần thiết kế riêng về lưu dữ liệu, chunk và nâng cấp phiên bản.

**Điểm bắt đầu cho người triển khai** Mở repository mới, thực hiện PR 1 trước. Dùng một PNG tự tạo để CI chạy độc lập. Chưa cần JAR ItemsAdder, tài nguyên thương mại hay thay đổi mã MythicExpansion.
