# MythicAssets · Kế hoạch cải tiến từ v2.0.0 đến v3.0

**Quyết định đầu tiên là bảo vệ pack đang chạy.** Một lần nhập có thể báo thành công dù item cũ đã biến mất khỏi bản build mới. Hãy bắt đầu bằng MA-09, sau đó giải quyết việc đổi màu, quyền tham gia emote và kiểm tra hoạt ảnh trên server. Chỉ mở rộng số lượng nội dung khi vòng tạo → thử → phát hành → phục hồi đã đáng tin cậy.

Kế hoạch này nối tiếp [định hướng đến v2](KE-HOACH-CAI-TIEN.md). Mốc đối chiếu là mã nguồn [ffe8cb8](https://github.com/Locgg1712/MythicAssets/commit/ffe8cb83a6962c105a7208017769c0029fd57341) và [báo cáo vấn đề](issues-v2.0.0.md). Các phiên bản, ngưỡng, tên ca thử và công cụ mới dưới đây là đề xuất. Dấu ☐ nghĩa là cần bằng chứng trước khi đánh dấu hoàn thành.

**Tra cứu** · [Mốc phát hành](#moc) · [9 vấn đề](#sua) · [Model và entity](#engine) · [Gameplay](#gameplay) · [Chuyển đổi và tải](#van-hanh) · [Công cụ và SDK](#tac-gia) · [V3](#v3) · [Kế hoạch kiểm thử](#test) · [Phát hành và phục hồi](#release)

<a id="moc"></a>
## 1. Mục tiêu và thứ tự đầu tư

Chủ server cần biết chính xác điều gì sẽ thay đổi trước khi áp dụng pack. Tác giả cần tự đưa một model từ Blockbench vào game, sửa lỗi và phát hành biến thể. Người chơi cần nhìn rõ đòn đánh, tự chọn mức hiệu ứng và giữ được vật phẩm qua nâng cấp. Ba hành trình này quyết định thứ tự phát triển.

| Mốc | Kết quả cần giao | Phụ thuộc và quyết định chuyển mốc |
|---|---|---|
| v2.0.1 | Nhập an toàn, đổi màu có đường lui, emote đúng quy tắc | Sáu lỗi đã tái hiện có test hồi quy. Ba nghi vấn còn lại có kết luận, sửa hoặc giới hạn rõ tính năng bị ảnh hưởng |
| v2.1 | Tác giả dựng được cổng, NPC và boss bằng model riêng | Chứng minh vòng chạy, tỉ lệ và dọn tài nguyên ở v2.0.1. Hai client xác nhận cùng trạng thái |
| v2.2 | Người chơi dùng hiệu ứng, emote, trang phục, pet và mount cùng nhau | Dùng chung quy tắc vòng đời, điểm gắn và hiển thị của v2.1. Qua thử nghiệm nhiều người và khôi phục sau restart |
| v2.3 | Chủ server chuyển từng pack, đo được sức tải và quay lại bản cũ | Dùng bộ cảnh v2.1–2.2 làm tải chuẩn. Chỉ công bố mức tải đã đo và tổ hợp đã thử |
| v2.4 | Tác giả tự sửa pack, addon tích hợp qua API công khai | Dựa trên quy trình xác thực, so sánh và kích hoạt đã ổn định. Có thử nghiệm với tác giả độc lập |
| v3.0 | Phát hành bộ công cụ, định dạng pack và chính sách tương thích | Hoàn thành diễn tập nâng cấp, phục hồi, kiểm thử addon và đánh giá bản ứng viên |

**Ưu tiên** — P0 chặn phát hành khi có nguy cơ mất dữ liệu hoặc thay đổi ngoài dự kiến. P1 chặn tính năng bị ảnh hưởng. P2 cải thiện trải nghiệm sau khi hành vi nền ổn định. P3 là thử nghiệm có thể hoãn. Mỗi nhóm cần một người phụ trách triển khai và một người xác minh bằng dữ liệu độc lập. Có thể chuẩn bị mẫu thử, đo đường cơ sở và viết tài liệu ngay từ v2.0.1.

### Điểm xuất phát

- [Bộ kiểm thử v2.0.0](verification-v2.0.0.md) đạt 194 ca, bỏ qua một ca khi thiếu JAR cục bộ. Với ItemsAdder 4.0.11 có 195 ca đạt. Hai lần chạy khác cấu hình. 145 ca nhanh thuộc bộ đầy đủ.
- JaCoCo đo dòng/nhánh của core là 86,96%/68,44%, Paper là 41,44%/32,16%. PIT phát hiện 127/136 và 58/63 biến đổi trên năm lớp chọn lọc. Ưu tiên bổ sung đường đi qua lệnh và vòng đời plugin vì lần đo này chưa thực thi MaCommand và MythicAssetsPlugin.
- Bốn ca emote ngoài bộ chính và hai thí nghiệm trên pack đã tái hiện hành vi sai. MA-06, MA-07 và phần hiển thị MA-08 còn cần server hoặc client. Kết quả mô phỏng 50 người chưa xác định sức tải server.

<a id="sua"></a>
## 2. v2.0.1 · Sửa lỗi trước khi mở rộng

### 2.1. P0 · MA-09 và P1 · MA-01 — Giữ nguyên pack đang dùng

**MA-09.** Trong `ItemsAdderImporter`, lập danh sách nội dung thực sự chuyển được trước khi đưa namespace vào kế hoạch ghi. Phân biệt ba trường hợp dưới đây.

| Nguồn | Khi xem trước | Khi áp dụng |
|---|---|---|
| Chỉ có dictionary hoặc mục chưa hỗ trợ | Liệt kê tệp, lý do và namespace bị bỏ qua | Giữ nguyên thư mục đích cả khi có `--overwrite`. Nếu không còn gì để nhập, báo không có thay đổi |
| Một namespace hợp lệ và một namespace rỗng | Hiện riêng phần được nhập, phần bỏ qua, ID thêm và ID mất | Chế độ thường chỉ ghi phần hợp lệ độc lập. Chế độ nghiêm ngặt dừng toàn bộ nếu còn mục không hỗ trợ |
| Chuyển được một phần trong cùng namespace đã tồn tại | Hiện từng ID cũ không còn trong đầu ra và liên kết phụ thuộc | Chặn thay thế có thể làm mất ID cho tới khi tác giả xử lý ánh xạ hoặc xác nhận danh sách thay đổi cụ thể |

Tạo bản tạm ngoài vùng quét, kiểm tra pack cùng các phụ thuộc, sao lưu đích rồi mới thay thế. Nếu nội dung nguồn hoặc đích đổi từ lúc preview, yêu cầu xem lại. Ghi nhật ký từng bước để phục hồi sau sự cố giữa hai lần đổi tên thư mục. Chỉ thông báo thành công khi kiểm tra lại dữ liệu đã ghi.

**MA-01.** Trong `ThemePaletteSwapper` và nhánh `author recolor` của `MaCommand`, mặc định xuất bản nháp ngoài `packs`. Đổi chủ đề giữ ID cần thay phiên bản đang dùng. Muốn chạy song song phải đổi namespace và cập nhật tham chiếu nội bộ. Kiểm tra đường dẫn nguồn, đích và thư mục cha trước khi cho phép ghi đè. Không tự thay ID vật phẩm người chơi đang sở hữu.

| Ca | Thao tác trên bản sao | Điều kiện đạt |
|---|---|---|
| R09a | Dùng YAML tối thiểu trong [MA-09](issues-v2.0.0.md), đích có `_common:ruby_block`. Thử preview, thường, strict, overwrite và strict kết hợp overwrite | Danh sách ID và hàm băm từng tệp đích không đổi. Báo đúng lý do từng chế độ |
| R09b | Thêm một namespace hợp lệ, rồi thử nguồn hỗn hợp trong cùng namespace. Phát sinh lỗi ghi sau bước sao lưu và khởi động lại | Không thay pack bằng bản rỗng, không để bản nửa cũ nửa mới. Chạy lại không nhân bản dữ liệu |
| R01a | Build `shadowmancer_full`, đổi sang ICE rồi build ngay, không tự chuyển thư mục như P02 cũ | Build thành công, mỗi ID xuất hiện một lần. Chọn ICE đổi màu đúng và quay lại được bản gốc |
| R01b | Đích trùng nguồn, nằm trong nguồn, là thư mục cha, hoặc đã có tệp riêng. Thử cả khi lỗi ghi | Từ chối đường dẫn chồng lấn trước khi sửa. Sau lỗi, nguồn và đích cũ nguyên vẹn |

### 2.2. P1 · MA-02 đến MA-05 — Một người chỉ có một phiên emote

Đưa kiểm tra quyền, lựa chọn riêng tư, thế giới, khoảng cách, trạng thái bận và hồi chiêu về một nơi trong `WardrobeManager`. Kiểm tra lại khi nhận lời. Chỉ ghi trạng thái và tăng thống kê sau khi cả hai bên bắt đầu thành công. Xóa lời mời hết hạn và dọn liên kết cả hai chiều khi dừng.

| Ca | Cách thử | Điều kiện đạt |
|---|---|---|
| R02 · MA-02 | A đã mở khóa emote đôi, thử play một mình rồi preview | Play bị từ chối. Preview nếu có chỉ dành cho A, không tăng lượt dùng hay chiếm phiên |
| R03 · MA-03 | Sau lời mời, B lần lượt ẩn emote, đổi world, ra xa hoặc thoát. Thử nhận hai lần | Kiểm tra lại từng điều kiện. Không có phiên một phía. Lời mời chỉ dùng một lần |
| R04 · MA-04 | Đồng hồ giả bắt đầu ở 1.000 ms, hồi 1.000 ms. Dừng ngay, thử ở 1.999 và 2.000 ms. Đảo người mời | Cả hai chịu hồi chiêu sau lần thành công. Chặn trước hạn, cho phép đúng hạn. Lời mời thất bại không trừ lượt |
| R05 · MA-05 | A và C mở nhóm hai chỗ. B vào A rồi vào C. A đóng nhóm, B thoát và vào lại | Đề xuất từ chối chuyển khi chưa rời A. Sau khi B rời A và vào C, A còn chỗ, đóng A không ảnh hưởng C. Không giữ UUID sau thoát |

Thêm ca đồng thời khi hai người cùng nhận chỗ cuối, khi host chết và khi reload giữa lời mời. Đối chiếu số phiên, danh sách thành viên, ánh xạ ngược và số tác vụ đang chạy. Lưu bốn ca độc lập vào bộ hồi quy Paper trước khi sửa.

### 2.3. P1 · Ba nghi vấn cần kiểm chứng từ đầu đến cuối

| Ca | Phép thử quyết định | Hướng xử lý nếu thất bại |
|---|---|---|
| R06 · MA-06 | Trên Paper, bấm `automaton_gate` một lần, đợi hết thời gian mở. Quan sát OPEN, giữ, tự đóng nếu cấu hình, rồi unload chunk | Nối `tickProps` với lịch chạy của plugin. Chỉ cập nhật đạo cụ đang thay đổi, dừng khi unload hoặc disable |
| R07 · MA-07 | Tắt MythicMobs, gọi boss có đòn cấu hình. Đưa một người vào vùng và một người ra ngoài. Chờ hai chu kỳ rồi kết thúc trận | Nếu thiếu, lập lịch `tickStandaloneBossAi` theo trận. Giữ thời gian hồi, khóa đòn trùng, hủy tác vụ khi boss chết hoặc reload |
| R08 · MA-08 | So `guardian_golem` ở 0,5×, 1×, 2× trong cùng tư thế, camera và FOV. Đo đầu, khớp, điểm vai và ghế | JSON đo được 4, 8, 16 đơn vị. Nếu hiển thị thành 2, 8, 32 do nhân hai lần, thống nhất một nơi áp dụng scale. Tỉ lệ cuối phải là 1:2:4 |

Không gọi trực tiếp hàm tick cần xác minh trong bài tích hợp. Ghi log số lần chạy qua 10 chu kỳ reload và lưu video hai góc nhìn. Nếu không tái hiện, lưu cấu hình chứng minh đường chạy hiện có trước khi đóng nghi vấn.

<a id="engine"></a>
## 3. v2.1 · Từ Blockbench đến entity hoạt động trên Paper

### 3.1. P1 · Engine model và hoạt ảnh

1. **Nhập model.** Từ `BbModelParser`, xuất danh sách bone, pivot, texture, animation, anchor và tính năng chưa đọc được. Báo vị trí từng mesh, biểu thức Molang hoặc locator chưa hỗ trợ. Dừng nếu thiếu texture bắt buộc. Chỉ dùng hình thay thế khi tác giả đồng ý.
2. **Biên dịch.** Giữ một quy ước trục, đơn vị và thứ tự biến đổi cha–con giữa compiler và evaluator. Cảnh báo khi phải giới hạn góc cube hoặc tọa độ. Phân biệt kích thước hình học và chuyển động xương. Kiểm tra model ở cả hai nhánh định dạng pack.
3. **Hoạt ảnh.** Xây thứ tự ưu tiên idle → walk → action → hit → death. Cho tác giả đặt thời gian chuyển và phần xương bị ảnh hưởng. Nội suy vị trí, scale và hướng quay theo đường ngắn. Khi kết thúc ONCE, khôi phục tư thế nền. HOLD giữ khung cuối, LOOP nối liền chu kỳ. Chỉ thêm trộn nhiều lớp sau khi có mẫu tham chiếu.
4. **Hiển thị.** Mỗi entity có một bộ hiển thị chịu trách nhiệm. Khi đổi giữa standalone và BetterModel, chuẩn bị bản mới, kiểm tra tạo thành công rồi tháo bản cũ. Nếu thất bại, giữ hình, tư thế và điểm gắn cũ. Giảm tần suất cập nhật theo khoảng cách, giữ thời gian hoạt ảnh chung để khi lại gần không phát lại từ đầu.

**Nghiệm thu** — E11 dùng bộ xương ba cấp, xoay cha 90°, kiểm tra vị trí con và anchor bằng tọa độ tính tay tại đầu, giữa, cuối và sau chu kỳ. E12 chuyển walk sang attack trong khi chạy, kiểm tra cả hai tay, visibility và emissive bằng ảnh chuẩn. E13 đổi bộ hiển thị 20 lần, xen một model lỗi, rồi thoát. Không có hình chồng, không còn ItemDisplay hoặc tác vụ do phiên đó tạo. Thử cả client đến muộn.

### 3.2. P1 · Entity, NPC, ngụy trang và boss

| Loại | Hướng phát triển | Kiểm thử và kết quả cần thấy |
|---|---|---|
| Đạo cụ | Tách trạng thái tương tác khỏi hoạt ảnh. Khai báo rõ có lưu trạng thái khi unload hay trở về mặc định | E14 hai người bấm cùng tick, rời chunk và quay lại. Chỉ một chuyển trạng thái hợp lệ, không nhân đôi cổng |
| NPC | Gắn vùng tương tác theo model, hướng nhìn và điều kiện nhiệm vụ. Sự kiện addon có thể hủy trước khi trao thưởng | E15 thử hai tay, bấm liên tục, addon hủy và thiếu addon. Một lần tương tác hợp lệ phát một sự kiện và tối đa một phần thưởng |
| Mob | Dùng điều hướng vanilla cho tuần tra, đuổi, mất mục tiêu và về nhà. Giới hạn bán kính, tần suất tìm đường và số mob hoạt động | E16 dẫn mob qua bậc, nước, tường và biên chunk. Khi mục tiêu mất, mob về nhà hoặc đứng chờ, không buộc tải vùng xa |
| Disguise | Ghi trạng thái gốc, theo dõi nguồn cấp tàng hình và ưu tiên PvP. Khôi phục khi đổi world, chết, quit và disable | E17 người đã có tàng hình và người bình thường cùng hóa thân. Khi kết thúc, không mất hiệu ứng có trước, không để lộ người đang được ẩn |
| Boss | Tách điều kiện nghi lễ, lựa chọn đòn, vùng cảnh báo, sát thương và thưởng. Dùng chung hình học ARC, LINE, CIRCLE cho hình vẽ và phép tính | E18 đặt người chơi sát trong/ngoài biên, đổi hướng, ngắt đòn, vào muộn và chết cùng tick. Chỉ mục tiêu hợp lệ nhận sát thương, thưởng một lần. Thiếu điều kiện thì giữ Orb |

Giới hạn bản đầu ở AI cơ bản và điểm tích hợp MythicMobs. Chỉ đầu tư trình tạo kỹ năng phức tạp khi ba cảnh mẫu thực sự cần và addon hiện có không đáp ứng.

<a id="gameplay"></a>
## 4. v2.2 · Trải nghiệm người chơi và tương tác giữa các hệ thống

### 4.1. P1 · Hiệu ứng, âm thanh và HUD

- **Vòng đời hiệu ứng.** Tách các mốc chuẩn bị, phát, va chạm, kết thúc. Mỗi phiên có chủ sở hữu, mốc thời gian, đối tượng xem và cách hủy. Gắn particle, âm thanh, chữ nổi và tín hiệu điện ảnh vào cùng thời điểm. Replay ở chế độ xem trước không phát lại sát thương, vật phẩm hoặc thống kê.
- **Mức chi tiết.** Đặt ngân sách theo người xem và khu vực. Giảm trang trí xa trước, giữ hình biên và thời điểm báo đòn. Tôn trọng giảm chuyển động, tắt rung và âm lượng sảnh. Shader tùy chọn ở P3 phải có phương án vanilla tương đương về thông tin.
- **HUD và font.** Xác định ưu tiên khi boss bar, action bar và thông báo pet cạnh tranh. Chỉ làm mới phần thay đổi. Báo trùng glyph, font thiếu và placeholder chưa giải được. Hỗ trợ fallback văn bản nếu người chơi từ chối pack.

**G21** — dùng Shadow Staff ở NORMAL và REDUCED, giữ một người trong và một người ngoài vùng. Đối chiếu khung va chạm, người nhận sát thương, số âm thanh và cảnh báo còn thấy được. **G22** — tắt rung, tạm dừng, phát lại rồi hủy khi đổi world. Không phát sự kiện muộn. Thử tên tiếng Việt dài ở ba mức GUI scale, kiểm tra cắt chữ và âm lượng.

### 4.2. P1 · Emote và P2 · Cosmetics

**Emote.** Dùng cùng mốc bắt đầu cho người tham gia và người xem đến muộn. Căn hướng, giới hạn khoảng cách, hủy khi bị đánh, dịch chuyển, cưỡi hoặc đổi world theo chính sách server. Xem trước không cấp quyền sở hữu. Cho phép từ chối lời mời và ẩn người khác. Giữ R02–R05 trong mỗi phiên bản.

**Trang phục.** Tách quyền sử dụng vĩnh viễn, dùng thử, có hạn khỏi vị trí đang mặc. Quy định xung đột mũ, giáp, cape, cánh và vật phẩm cầm tay. Khi chuyển bộ theo thế giới, giữ nguyên giáp thật. Lưu phiên bản dữ liệu, kiểm tra ngày hết hạn khi đăng nhập, nhận chuyển nhượng và reload.

**G23** — A, B dùng hai loại tay nhân vật, C vào muộn. Thử độ trễ 0/100/250 ms, camera thứ nhất và thứ ba. Ghi độ lệch theo video, mục tiêu ban đầu ≤ 2 tick sau đồng bộ ở độ trễ 100 ms. **G24** — mặc cánh khi đang có và khi chưa có quyền bay, thay mũ, chuyển bộ, hết hạn khi offline rồi vào lại. So inventory, quyền bay và bộ đang mặc trước/sau. Thử chuyển món đã hết hạn, không tạo hai chủ sở hữu.

### 4.3. P2 · Pet và P1 · Mount

| Hạng mục | Thiết kế | Ca nghiệm thu |
|---|---|---|
| Pet | Theo chủ, ngủ, lên vai, phản ứng emote, chỉ đường, tăng thân thiết. Đặt giới hạn hiển thị theo sảnh và từng người xem. Khi bị kẹt, tìm điểm an toàn gần chủ | G25 gọi, thu và đổi pet liên tục. Qua cổng, ẩn người chơi, mất kết nối, restart. Chỉ một pet hoạt động theo chính sách. Điểm thân thiết lưu đúng một lần |
| Mount | Tách điều khiển LAND, SWIM, FLY, CARRIAGE. Giới hạn vùng và kiểm tra lại quyền bay khi đi qua ranh giới. Chọn điểm xuống có nền, khoảng trống và ngoài vùng cấm | G26 thử 1–4 ghế, hai người tranh ghế cuối, tài xế xuống trước, hầm thấp, mép vực, nước và dịch chuyển. Không kẹt ghế, xuyên tường, giữ quyền bay tạm hoặc bỏ quên hành khách |
| Phối hợp | Lập bảng ưu tiên giữa mount, pet vai, emote, disguise và trạng thái chiến đấu. Từ chối trước khi trừ phí nếu không thể chuyển | G27 đang cưỡi thì nhận emote, bị đánh khi hóa thân, reload lúc có khách. Mỗi người kết thúc ở một trạng thái hợp lệ, không còn liên kết cũ |

### 4.4. P1 · Bảo vệ tính năng nền của server

Dùng item có dữ liệu tùy chỉnh qua rèn, nấu, chế tạo, đổi tay và chết. Thử khối trong vùng được bảo vệ với Silk Touch, Fortune, nổ và nhiều người cùng phá. Mở cùng tủ nội thất bằng hai client, chuyển đồ rồi phá tủ và restart. **G28** đạt khi tổng vật phẩm trong kho, trên người và dưới đất đúng với công thức, không tạo bản sao, không mất ID và không vượt quyền vùng. Ghi cả metadata, độ bền và số lượng.

<a id="van-hanh"></a>
## 5. v2.3 · Chuyển đổi, resource pack và hiệu năng

### 5.1. P1 · Chuyển từ ItemsAdder theo từng namespace

1. **Kiểm kê.** Ghi phiên bản, namespace, ID, loại, tệp nguồn, phụ thuộc, số lượng và nơi sử dụng. Tách import cấu hình khỏi chuyển dữ liệu đang tồn tại trong world. Chụp bản sao thế giới, inventory và dữ liệu plugin trước khi thử.
2. **Phân loại.** Với từng đối tượng, hiển thị USABLE, NEEDS_ALIGNMENT, NEEDS_SOURCE hoặc BLOCKED kèm nguyên nhân, hành động và đích. Không tính một tệp đọc thành công là mọi asset trong tệp đều chuyển được.
3. **Mở rộng bộ chuyển đổi.** Dictionary cần giữ locale, placeholder và fallback. HUD cần đối chiếu font, điểm neo, điều kiện hiện và chu kỳ cập nhật. Với `minecraft_lang_overwrite`, báo khóa trùng và yêu cầu chọn ưu tiên. Giữ trường chưa hiểu trong báo cáo, không tự suy đoán luật chơi.
4. **Thực thi.** Kiểm tra alias vòng, hai ID cùng đích, tệp thiếu và phụ thuộc ngoài nhóm được chọn. Cho phép thử một khu vực nhỏ, ghi tiến độ theo đợt và kết quả từng vật phẩm, block, furniture. Khi thay thế thất bại, kiểm chứng phục hồi đối tượng gốc trước khi tiếp tục.
5. **Đối soát.** So ID, số lượng, thuộc tính, hướng block, nội dung tủ và quyền sở hữu. Lưu danh sách chưa chuyển để chạy lại. Chỉ tháo plugin nguồn khi đã kiểm tra sau restart và diễn tập phục hồi.

**M31** — giữ [12 ca nhập mẫu](../tools/ItemsAdderImportProbe.java), R09a–b và mẫu đa ngôn ngữ. So riêng số trường bỏ qua, ID và kết quả build. Mốc ItemsAdder 4.0.11 có 7 item, 27 font image và 12 mục chưa hỗ trợ. Khi hỗ trợ thêm, thay kỳ vọng bằng nội dung đã xác minh. **M32** — trên bản sao server tương thích với cả hai plugin, ngắt chuyển đổi giữa đợt, khởi động lại, chạy tiếp rồi chạy lần hai. Không nhân bản ID, không xóa bản gốc khi đích lỗi. Kiểm tra cả thiếu plugin và sai phiên bản API.

### 5.2. P1 · Tạo và phân phối resource pack

- Lập đồ thị phụ thuộc từ YAML, model, PNG, font, âm thanh đến tệp đầu ra. Khóa cache gồm nội dung, cấu hình, phiên bản compiler và định dạng đích. Thay texture dùng chung phải cập nhật mọi model liên quan. Xóa nguồn phải loại tệp cũ.
- Chuẩn hóa thứ tự ZIP và metadata. So bản dựng tăng dần với bản dựng sạch trước khi bật mặc định. Khi cache hỏng hoặc thiếu quan hệ phụ thuộc, quay về build sạch. Báo riêng dung lượng theo namespace và các tài nguyên chiếm nhiều chỗ nhất.
- Khi phân phối qua HTTP hoặc host ngoài, gắn URL với phiên bản build, xác minh checksum, giới hạn tải và số lần thử lại. Phân biệt từ chối pack, tải lỗi và áp dụng lỗi. Không ghi token hoặc URL có chữ ký vào log công khai.

**M33** — dùng [benchmark](benchmarks.md) ở 100, 1.000, 5.000 item với texture riêng và dùng chung. Đo build lạnh, nóng, thay một PNG, đổi YAML, xóa model và đổi phiên bản. So SHA-256 ZIP khi đầu vào tương đương, danh sách registry và tệp thừa. **M34** — thử HEAD/GET, tải ngắt, 429, URL hết hạn, proxy lỗi và rollback khi đang tải. Client mới nhận đúng build, kết nối cũ không trộn byte hai bản.

### 5.3. P1 · Đo hiệu năng và quyết định mức tải được hỗ trợ

**Tách bốn số đo.** MSPT toàn server lấy từ công cụ đo của Paper hoặc profiler tương thích. Thời gian render của EffectManager chỉ phản ánh công việc của lượt render. Đo thêm FPS và thời gian mỗi khung hình trên client, cùng byte mạng mỗi giây trên mỗi kết nối. Theo dõi heap sau GC, thời gian dừng GC, số entity, ItemDisplay, phiên và tác vụ theo chủ sở hữu.

| Bài | Thiết lập | Kết quả dùng để quyết định |
|---|---|---|
| L31 · Tải nền | Cùng world, cùng seed, cùng tuyến di chuyển. So server gốc, có plugin nhưng chưa kích hoạt cảnh, và đang chạy cảnh | Tách chi phí nền khỏi chi phí model, hiệu ứng và đồng bộ |
| L32 · Sảnh | 1, 10, 30, 50 người. Một nửa ở gần, một nửa ở xa. Mặc cosmetic, gọi pet, dùng emote nhóm | Kiểm tra mức chi tiết, băng thông và khả năng đọc HUD khi đông người |
| L33 · Boss | Chạy nhiều đợt đòn, người xem vào muộn, đổi mức hiệu ứng. Thử đồng thời sảnh và đấu trường | Đo p95/p99, số cảnh báo bị mất, sai lệch sát thương và độ trễ chuyển pha |
| L34 · Tải cao | Chỉ lên 100 rồi 200 kết nối khi mức trước đạt. Tách bot giao thức, người mô phỏng và client thật trong báo cáo | Công bố riêng mức tải, loại kết nối, cấu hình máy và giới hạn. Không suy FPS từ bot |
| L35 · Độ bền | Chạy 2 giờ ở mức dự kiến công bố, lặp join/quit, unload, reload và hủy 100 phiên. Đếm lại sau 60 giây yên tĩnh | Không còn tài nguyên của phiên đã đóng. Nếu heap sau GC tăng qua nhiều vòng, tìm đối tượng giữ tham chiếu trước khi tăng tải |

Cố định CPU, RAM, JVM, Paper, danh sách plugin, view distance, độ phân giải, FOV và máy client. Làm nóng 5 phút, đo 15 phút mỗi mức, lặp ba lượt. Lưu số liệu từng lượt và từng cảnh, ghi cả lượt xấu nhất. Không gộp các phân vị thành một số trung bình.

**Ngưỡng thử ban đầu** — với mục tiêu 20 TPS, đề xuất p95 ≤ 45 ms, p99 ≤ 50 ms và FPS trung vị giảm tối đa 15% so với cùng cảnh nền trên máy chuẩn. Mọi lượt phải giữ được cảnh báo chiến đấu. Nếu nền đã vượt ngưỡng, đánh dấu môi trường chưa đủ và đo lại. Khi vượt ngưỡng, dừng tăng tải, thu profiler, giảm trang trí xa rồi đo lại cả cảnh ở gần. Đây là tiêu chí để thử nghiệm, chưa phải cam kết hiệu năng.

<a id="tac-gia"></a>
## 6. v2.4 · Công cụ tác giả, SDK và trải nghiệm quản trị

### 6.1. P2 · Trình tạo pack, GUI và Blockbench

**Luồng tối thiểu** — chọn mẫu → đặt namespace và phiên bản đích → nhập tài nguyên → kiểm tra → xem riêng → so sánh → phát hành → quay lại. CLI và GUI phải dùng cùng bộ xác thực. Lưu nháp riêng theo tác giả. Phân quyền xem, chỉnh sửa, duyệt và kích hoạt. Nếu hai tác giả sửa cùng bản, người lưu sau phải xem lại diff.

- Bản đầu cho chỉnh màu, thời gian, particle, âm lượng, điểm gắn và vùng tương tác. Có hoàn tác, đặt lại, phát từng đoạn và nút dừng mọi hiệu ứng thử.
- Hướng dẫn xuất Blockbench gồm tỉ lệ, pivot, tên xương, anchor, texture và danh sách tính năng chưa hỗ trợ. Ưu tiên validator ngoại tuyến. Chỉ làm plugin Blockbench khi lỗi xuất lặp lại đủ nhiều để biện minh chi phí duy trì.
- Lỗi cần mã, đường dẫn, khóa YAML, giá trị nhận được, ví dụ hợp lệ và cách thử lại. Chẳng hạn khi thiếu PNG, đưa ra đường dẫn được tìm và những item bị ảnh hưởng.

**C41** — mời ba tác giả chưa tham gia phát triển tạo một biến thể ICE và sửa một texture cố ý đặt sai. Đề xuất ít nhất hai người hoàn thành trong 15 phút mà không cần sửa Java. Cả ba phải thoát preview an toàn. **C42** — hai tác giả sửa đồng thời, tài khoản chỉ có quyền xem thử kích hoạt, rồi ngắt kết nối. Không ghi đè thay đổi của người khác hoặc để lại entity thử.

### 6.2. P2 · API, SDK và addon

Duy trì JAR API riêng. Công bố vòng đời sẵn sàng, reload, đổi snapshot và disable. Ghi rõ phương thức nào cần luồng server, giá trị có thể vắng mặt, quy tắc hủy sự kiện và cách giải phóng đăng ký. Thêm khả năng truy vấn tính năng có sẵn trước khi gọi. Tách API ổn định khỏi phần thử nghiệm.

| Sản phẩm mẫu | Phép thử | Điều kiện đạt |
|---|---|---|
| [Sample addon](../examples/sample-addon) dùng registry và thống kê | C43 build addon cũ với API v2, chạy nguyên JAR trên bản ứng viên, sau đó biên dịch với API mới | Không lỗi liên kết đối với API được cam kết tương thích. Với thay đổi lớn, có hướng dẫn chuyển và ví dụ mới |
| Addon nhiệm vụ NPC | C44 hủy tương tác, nạp lại pack, gỡ addon, phát lại sự kiện | Không trao thưởng khi hủy, không gọi listener đã gỡ, không nhận sự kiện hai lần |
| Addon hiệu ứng | C45 thiếu BetterModel hoặc MythicMobs, model chưa sẵn sàng, callback đến sau reload | Có kết quả rõ để addon chọn fallback. Callback cũ không sửa trạng thái phiên mới |

Trước khi bỏ API, đánh dấu ngừng khuyến nghị, mô tả cách thay, phiên bản dự kiến bỏ và kiểm tra addon sử dụng API cũ. Chỉ đưa thay đổi phá vỡ tương thích vào phiên bản lớn có hướng dẫn nâng cấp.

### 6.3. P2 · Cài đặt, chẩn đoán và bản địa hóa

Cho admin mới chọn cấu hình standalone hoặc có plugin bổ trợ, kiểm tra phiên bản Paper, thư mục ghi, host, quyền lệnh và pack mẫu. Màn hình trạng thái cần hiện build đang dùng, nguyên nhân fallback và thao tác sửa. Tách thông báo người chơi khỏi log kỹ thuật. Chuẩn bị tiếng Việt, tiếng Anh và khóa mặc định khi thiếu bản dịch.

**C46** — cài sạch, host không truy cập được, thiếu quyền, YAML lỗi và thiếu khóa dịch. Người thử phải tìm được bước sửa mà không đọc stack trace. Xuất báo cáo hỗ trợ đã lọc tên người chơi, token, địa chỉ riêng và đường dẫn cá nhân. Kiểm tra tài khoản không phải OP chỉ thấy thông tin đúng quyền.

<a id="v3"></a>
## 7. v3.0 · Ổn định định dạng và mở hệ sinh thái

### 7.1. P1 · Hợp đồng tương thích

- Ghi riêng phiên bản plugin, API, schema pack và định dạng dữ liệu người chơi. Lập bảng đọc được, ghi được và đường nâng cấp cho từng phiên bản. Với schema mới hơn khả năng đọc, dừng ghi và chỉ dẫn chọn bản phù hợp.
- Chuẩn bị bản chuyển thử hiển thị số bản ghi, ID đổi, tệp tạo mới và dữ liệu không chuyển được. Mỗi bước chuyển có thể chạy lại an toàn. Ghi kết quả theo từng kho wardrobe, pet, mount, thống kê và world.
- **V51** — dùng các snapshot cũ đang có trong dự án và bổ sung v2.0.0, v2.x gần nhất. So nâng cấp trực tiếp với đi từng chặng, dừng giữa bước ghi, chạy lại và đối chiếu quyền, số lượng, thời hạn cùng UUID. Chỉ công bố đường nâng cấp đã chứng minh. Hạ phiên bản bằng bản sao tương ứng nếu định dạng mới không đọc ngược được.

### 7.2. P2–P3 · Thư viện mẫu và phân phối nội dung

Phát hành trước một danh mục mẫu tự lưu trữ. Mỗi gói có tác giả, giấy phép, phiên bản, phụ thuộc, ảnh xem trước, checksum, hướng dẫn gỡ và tác động tới dữ liệu. Phát hiện phụ thuộc vòng, xung đột namespace, tài nguyên thiếu quyền phân phối và pack yêu cầu renderer không có. Không cho pack nội dung tự chạy mã tùy ý.

**V52** — cài hai gói dùng chung phụ thuộc, cập nhật một gói, thử gỡ phụ thuộc khi vẫn có người dùng, thử ZIP hỏng và bản phát hành bị thu hồi. Phải báo ảnh hưởng trước khi thay đổi và phục hồi được phiên bản trước. Chỉ xem xét marketplace sau khi quy trình kiểm duyệt, cập nhật, quyền nội dung và hỗ trợ người dùng có người phụ trách.

### 7.3. Ba kịch bản trình diễn bắt buộc

| Hành trình | Pack dùng thử | Bằng chứng chấp nhận |
|---|---|---|
| Tác giả tạo nội dung | [Standalone Automaton](../fixtures/showcase_packs/standalone_automaton) | Tự nhập golem, sửa pivot, xem ở ba kích thước, mở cổng, đổi renderer rồi tháo model sạch |
| Người chơi cùng hoạt động | [Lantern Festival](../fixtures/showcase_packs/lantern_festival) và [Sunset Raceway](../fixtures/showcase_packs/sunset_raceway) | NPC, ảnh nhóm, pet, lên xuống xe, rời nhóm, vào lại. Giữ đúng quyền và không còn thực thể thừa |
| Chủ server đổi mùa | [Shadowmancer](../fixtures/packs/shadowmancer_full) | Tạo ICE, xem diff, áp dụng, đánh boss, phát thưởng, giả lập lỗi pack rồi quay lại. Inventory và dữ liệu người chơi khớp bản đối soát |

Nếu tác giả cần can thiệp thủ công ở cùng một bước trong hai đợt thử, sửa công cụ tại bước đó trước khi mở rộng thư viện. Nếu người chơi tắt tính năng vì che tầm nhìn, ưu tiên bố cục và mức chi tiết trước khi thêm hiệu ứng.

<a id="test"></a>
## 8. Kế hoạch kiểm thử xuyên suốt

### 8.1. Viết ca kiểm thử ở đúng tầng

| Tầng | Điểm bắt đầu trong repo | Khi chạy và bằng chứng cần lưu |
|---|---|---|
| Core | ItemsAdderImporterTest, EffectsV2ThemeAndTelemetryCoreTest, BbModelEngineCoreTest, BossAndRitualCoreTest | Mỗi thay đổi. Dùng thư mục tạm, đồng hồ giả và đầu vào cố định. So YAML, ID, tọa độ và kết quả mong đợi độc lập |
| Paper mô phỏng | EffectsV2PartnerEmoteAndChestLootPaperTest, V2EffectsWardrobePetsMountsPaperTest, EntityNpcDisguiseAndStandaloneBossPaperTest | Mỗi PR. Kiểm tra thứ tự sự kiện, tài nguyên còn lại, quyền bị từ chối và lỗi giữa phiên |
| Lệnh và vòng đời | Bổ sung kiểm thử đi qua MaCommand và MythicAssetsPlugin | Mỗi PR ảnh hưởng khởi động hoặc lệnh. Thử console, OP, người thường, đối số thiếu, callback đến sau reload, bật và tắt nhiều lần |
| Paper thực | [Trình xác minh P01–P05](../tools/paper-e2e-verify.py) | Trước mỗi bản ứng viên. Lưu log sạch, build ID, kết quả HTTP, số lỗi, mã thoát. Thêm R01a riêng vì P02 cũ di chuyển pack gốc |
| Client thật | G01–G03 trong [báo cáo v2](verification-v2.0.0.md), R06–R08, E11–E18, G21–G28 | Khi thay đổi giao diện, đồng bộ hoặc gameplay. Lưu ảnh/video cùng cấu hình đồ họa, góc nhìn và mốc tick |
| Tương thích, tải và phục hồi | M31–M34, L31–L35, C41–C46, V51–V52 | Trước mốc tương ứng và trước v3. Lưu bảng đối soát, số đo thô, kết quả restart, danh sách trường hợp chưa thử |

**Quy trình cho một lỗi.** Viết ca nhỏ nhất có thể thất bại trên mã cũ. Giữ đầu vào và kỳ vọng trong cùng PR với bản sửa. Chạy lại ca đó, ca đối chứng hợp lệ và bộ đầy đủ. Khi sửa ca ngoài CI, đưa bản tối giản vào repo, loại JAR riêng và dữ liệu người chơi. Với lỗi thời gian, điều khiển đồng hồ hoặc tick, tránh phụ thuộc vào thời gian chờ ngẫu nhiên.

### 8.2. Lệnh hiện có

Từ thư mục gốc với JDK 25 và Python 3.10+. Chọn từng nhóm theo công việc. Các mã R, E, G, M, L, C, V ở trên dùng để theo dõi kế hoạch. Lệnh lọc dưới đây gọi tên lớp đã có trong repo.

```sh
# Vòng phản hồi nhanh
./gradlew quickCheck
./gradlew :core:test --tests '*ItemsAdderImporterTest'
./gradlew :paper:test --tests '*EffectsV2PartnerEmoteAndChestLootPaperTest' --tests '*V2EffectsWardrobePetsMountsPaperTest'
./gradlew :paper:test --tests '*EntityNpcDisguiseAndStandaloneBossPaperTest'

# Kiểm tra đầy đủ trên cấu hình tham chiếu
./gradlew clean quickCheck check jacocoTestReport mutationTest --no-daemon
python3 tools/refactor_guard.py report

# Build addon sau khi có API JAR
(cd examples/sample-addon && ../../gradlew clean build --no-daemon)
```

Khi refactor, dùng `python3 tools/refactor_guard.py save .gradle/before-change.json` trên bản tốt, sau đó `python3 tools/refactor_guard.py compare .gradle/before-change.json` với cùng môi trường. Đặt tên mốc mới nếu tệp đã tồn tại. Xem [quy trình Shift Left](KIEM_THU_SHIFT_LEFT.md) trước khi đổi nhóm PIT. Nếu mở rộng mục tiêu PIT, báo riêng các lớp mới và kết quả của nhóm cũ.

Khi có bản ItemsAdder được phép sử dụng, đặt `target.jar` trong thư mục riêng và chạy `./gradlew -PlocalLibsDir=/duong/dan/thu-muc check :paper:jar`. Xem XML của LocalClasspathTest để xác nhận không bị bỏ qua. Không đưa JAR, resource pack thương mại hay đường dẫn tải riêng vào Git hoặc artifact CI.

**Paper thực.** Đọc script trước khi chạy `python3 tools/paper-e2e-verify.py`. Dùng máy thử riêng, sau khi người vận hành đã chấp thuận EULA Minecraft. Script ghi `eula=true`, tải Paper và tạo lại dữ liệu thử dưới `/tmp/mythicassets-paper-e2e`. Không trỏ tới world hoặc dữ liệu thật. Kiểm tra đúng JAR vừa build và cổng trống. P01 kiểm tra khởi động và lệnh, P02 đổi chủ đề và restart, P03 phục hồi build hỏng, P04 tranh chấp build và vòng đời, P05 HTTP, addon và nâng cấp.

### 8.3. Ma trận môi trường và bằng chứng

- **CI hiện tại** theo [ci.yml](../.github/workflows/ci.yml) gồm 1.21.4-R0.1-SNAPSHOT, 26.1.2 build 74, 26.2 build 135, 26.3 build 278 và 26.4.1 build 93 beta. Chỉ 26.3 chạy đủ quickCheck, JaCoCo và PIT. Các cấu hình khác chạy clean check. Kiểm tra riêng bytecode và client của từng nhánh trước khi ghi hỗ trợ.
- **Server thử** chạy ít nhất bản thấp nhất và bản ổn định tham chiếu cho mỗi nhánh còn hỗ trợ. Tách kết quả beta. Với mỗi tổ hợp có phiên bản tương thích, thử standalone, chỉ BetterModel, chỉ MythicMobs, cả hai và một plugin bị tắt. ItemsAdder có môi trường chuyển đổi riêng. Ghi rõ trường hợp không khả dụng.
- **Client** thử vanilla nhận pack, từ chối, tải lại và vào muộn. Dùng hai client cho tương tác, ba cho chuyển nhóm và bốn cho đủ ghế. Giữ camera, giờ trong game, FOV, độ phân giải cố định khi chụp ảnh chuẩn. Che chat và thông tin cá nhân. Duyệt thay đổi ảnh thủ công khi khác phiên bản render.
- **Dữ liệu** gồm cài sạch, snapshot phiên bản cũ, hai namespace trùng ID, nguồn thiếu PNG, pack rỗng hợp lệ, tệp bị hỏng và lỗi ghi giả lập. Phân biệt pack chủ ý rỗng với pack bị mất nội dung khi chuyển đổi.

### 8.4. Mẫu ghi kết quả cho từng ca

```text
Mã ca / commit / người thử / ngày
Paper / Java / client / plugin kèm theo / cấu hình máy
Pack và phiên bản dữ liệu trước thử
Điều kiện ban đầu và bước tái hiện
Kỳ vọng, quan sát thực tế, số lần tái hiện trên tổng số lần
ID trước và sau, log hoặc ảnh đã ẩn thông tin riêng
Kết luận đạt / lỗi / bị chặn / chưa chạy
Người xử lý, bản sửa, bằng chứng thử lại, kết quả phục hồi
```

Một ca bị chặn cần ghi phụ thuộc thiếu và phạm vi chưa thể kết luận. Nếu test lúc được lúc không, giữ lần thất bại đầu tiên, ghi seed, thứ tự sự kiện và thời điểm. Không đổi sang trạng thái đạt chỉ vì chạy lại một lần thành công.

<a id="release"></a>
## 9. Phát hành, dừng và phục hồi

### 9.1. Trình tự đề xuất cho nhóm nhỏ

| Đợt | Phần việc | Bằng chứng bàn giao |
|---|---|---|
| 1 | Tối giản R09a–b, sửa importer, sau đó R01a–b cho đổi màu | Diff ID trước/sau và kết quả phục hồi sau lỗi ghi |
| 2 | Hợp nhất quy tắc phiên emote và đưa R02–R05 vào CI | Test thời gian biên, chọn ẩn và đổi nhóm. Không còn phiên treo |
| 3 | Chạy R06–R08 trên Paper và client, chỉ sửa phần có bằng chứng | Video, số lần tick, log reload và bảng đo scale. Quyết định phạm vi v2.0.1 |
| 4 | Tạo cảnh golem, cổng và boss, sau đó thử gameplay kết hợp | Kết quả E11–E18 và G21–G28. Đối soát vật phẩm trước/sau |
| 5 | Chuyển pack, đo baseline và thử tải từng mức | Báo cáo M31–M34 và L31–L35, mức tải được phép công bố |
| 6 | Thử tác giả độc lập, addon cũ và nâng cấp bản ứng viên | C41–C46, V51–V52, ba hành trình trình diễn và hướng dẫn nâng cấp |

### 9.2. Danh sách duyệt bản ứng viên

- [ ] Gắn từng thay đổi với mã ca, commit sửa và bằng chứng thử lại. Không còn P0, không phát hành tính năng còn P1 chưa kiểm soát.
- [ ] Chạy đúng ma trận mục tiêu. Xem test bị bỏ qua, lớp PIT thực sự đo, cảnh báo đóng gói và kết quả khởi động JAR cuối.
- [ ] Trên bản sao, ghi build ID, checksum, số lượng ID theo loại, kho người chơi và world. Kiểm tra mở được bản sao lưu trước khi chuyển dữ liệu.
- [ ] Chạy các ca gameplay liên quan, kiểm tra cả đường thành công lẫn từ chối và ít nhất một lần restart. Lưu kết quả theo môi trường.
- [ ] Mở thử cho nhóm nhỏ trên server thử, theo dõi một chu kỳ hoạt động cao điểm và thử quay lại bản cũ. Chỉ mở rộng khi đối soát đạt.
- [ ] Cập nhật [changelog](CHANGELOG.md), [ma trận tương thích](COMPAT-MATRIX.md), [hướng dẫn phát hành](release.md), thay đổi cấu hình, giới hạn đã biết và cách gỡ.

### 9.3. Khi nào phải dừng

| Tín hiệu | Hành động ngay | Kiểm tra trước khi mở lại |
|---|---|---|
| Mất ID, nhân đôi vật phẩm, thay pack ngoài dự kiến | Dừng import và ghi dữ liệu liên quan. Giữ bản lỗi và nhật ký. Không chạy lại ghi đè | So nguồn, đích và bản sao theo UUID, ID, số lượng, metadata và vị trí |
| Pack lỗi nhưng dữ liệu world còn nguyên | Dừng phân phối bản lỗi, chọn build hợp lệ gần nhất, khôi phục cả thư mục nguồn nếu đã sửa | Client mới và client đang online nhận đúng pack, build lại từ nguồn vẫn đúng |
| World, kho hoặc quyền sở hữu đã thay đổi | Đóng ghi, sao lưu trạng thái sự cố. Phục hồi đồng bộ plugin, world và dữ liệu liên quan từ cùng thời điểm sau khi đánh giá giao dịch phát sinh | Đối soát giao dịch sau mốc sao lưu, kiểm tra bằng tài khoản thử và restart |
| Tải vượt ngưỡng, đòn không có cảnh báo, còn entity sau khi tháo | Ngừng mở rộng, tắt cảnh có vấn đề hoặc trở về cấu hình đã đo | Đo lại đúng cảnh và số người, xác nhận cảnh báo và dọn tài nguyên |

Rollback build chỉ thay pack và registry. Làm theo [runbook nâng cấp và phục hồi](runbook-upgrade-recovery.md) khi cần khôi phục dữ liệu bền vững. Mục tiêu của v3.0 là để chủ server tự thực hiện được cả nâng cấp lẫn phục hồi bằng tài liệu công khai, với bằng chứng cụ thể cho từng bước.
