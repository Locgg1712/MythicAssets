# MythicAssets · Kế hoạch sản phẩm và lộ trình nội dung tùy biến

**Đích đến** — Một người làm pack có thể tạo một mùa RPG gồm vũ khí, hiệu ứng, boss, emote, trang phục, pet và thú cưỡi. Chủ server xem thử từng phần, biết phần nào cần plugin bổ sung và có thể cập nhật cả bộ mà vẫn giữ vật phẩm cùng quyền mở khóa của người chơi.

**Thứ tự đầu tư** — Giải quyết rủi ro chuyển dữ liệu của v0.5.0 trước. Sau đó tự làm hiệu ứng, thử boss và emote qua BetterModel, mở rộng sang bộ sưu tập cá nhân, pet và thú cưỡi. Hướng phát triển engine riêng có các mốc đánh giá độc lập để tránh buộc người đang dùng BetterModel phải chuyển đổi.

Tài liệu này dành cho quyết định sản phẩm. Các mốc phiên bản, tính năng mới và ngưỡng thử nghiệm đều là đề xuất. Nhóm khách hàng giả định là chủ server Paper RPG và người làm gói nội dung cho họ.

**Đọc nhanh** · [Lộ trình](#5-thứ-tự-phát-hành-đề-xuất) · [Effects](#7-custom-effects) · [Entity](#8-custom-entity) · [Emote](#9-custom-emote) · [Cosmetics](#10-cosmetics) · [Pet](#11-custom-pet) · [Thú cưỡi](#12-custom-mount) · [Engine riêng](#13-engine-hoạt-ảnh-riêng) · [Làm và phát hành pack](#14-từ-blockbench-đến-server) · [Thử nghiệm](#15-kiểm-chứng-trước-khi-mở-rộng)

## 1. Vì sao chủ server sẽ chọn MythicAssets?

Hãy hình dung một chủ server mua bộ pháp sư bóng tối cho mùa mới. Họ muốn xem cây trượng trên tay, nghe âm thanh khi tung phép, biết boss dùng đúng hoạt ảnh và xác nhận người chơi nhận được phần thưởng. Nếu thiếu một tài nguyên, họ muốn biết chính xác phần nào bị ảnh hưởng trước khi mở server.

**Lời hứa sản phẩm nên thử** — Chủ server có thể cài, xem thử và cập nhật trọn bộ nội dung RPG trong một quy trình. Khi đổi chủ đề từ bóng tối sang băng, họ giữ nguyên vật phẩm mà người chơi đã kiếm được.

ItemsAdder đã có [hiệu ứng và thao tác](https://wiki.itemsadder.com/adding-content/items/item-properties/actions/actions), [custom entity](https://wiki.itemsadder.com/adding-content/entities) và [emote](https://wiki.itemsadder.com/adding-content/player-emotes). MythicAssets có thể giúp tác giả thử cả bộ trong một trận mẫu, dùng tính năng kiểm tra xung đột và xem trước thay đổi để chủ server tự tin cập nhật giữa mùa.

## 2. Nên đầu tư đến đâu?

| Hạng mục | Giá trị cho người dùng | Phạm vi đầu tiên | Quyết định |
|---|---|---|---|
| Hiệu ứng hình ảnh và âm thanh | Người chơi thấy phép đã kích hoạt, biết thời điểm ra đòn và nhận ra vật phẩm hiếm | Vệt bay, vòng phép, điểm va chạm, âm thanh và tín hiệu hồi chiêu. Có chế độ giảm hiệu ứng | **Ưu tiên đầu tiên sau khi xử lý rủi ro dữ liệu** |
| Custom entity | Chủ server đưa boss có hình dáng và chuyển động riêng vào cùng bộ vật phẩm | Một boss có tư thế chờ, báo đòn, tấn công và gục ngã. BetterModel hiển thị, MythicMobs điều khiển trận đấu | **Thử qua tích hợp** |
| Emote | Người chơi có phần thưởng để khoe, dùng khi gặp bạn bè hoặc chụp ảnh bang hội | Một động tác chiến thắng, có xem trước, mở khóa và sử dụng lại trong sảnh | **Đo nhu cầu trước khi làm thư viện** |
| Cosmetics | Người chơi thể hiện thành tích và phối đồ theo mùa | Một vương miện, một phụ kiện lưng và một bộ trang phục đã lưu | **Dùng chung tủ đồ với emote** |
| Pet | Người chơi có bạn đồng hành mang dấu ấn của trận boss | Một linh thú theo chủ, biết chờ và có thể gọi về | **Làm pet trang trí trước** |
| Thú cưỡi | Người chơi khám phá bản đồ bằng phần thưởng đã mở khóa | Một thú cưỡi mặt đất, một người lái, một tuyến đường thử | **Mở sau khi kiểm chứng di chuyển an toàn** |
| Hệ thống hoạt ảnh riêng | Chủ server có thêm lựa chọn cài đặt và tiếp tục dùng các gói đã mua | Thử trên một mô hình rồi kiểm chứng từng nhóm nội dung | **Chỉ đầu tư khi có nhu cầu và khả năng bảo trì** |

Nếu khách hàng đầu tiên chủ yếu vận hành lobby, roleplay hoặc server bán vật phẩm trang trí, hãy thử emote trước boss. Với server RPG, hiệu ứng xuất hiện trong mỗi trận đấu nên đáng thử trước.

## 3. Bản trình diễn đầu tiên — Nghi lễ Shadowmancer

Gói [Shadowmancer hiện có](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/fixtures/packs/shadowmancer_full/pack.yml) đã khai báo cây trượng, quả cầu, bàn thờ, ngai, âm thanh và HUD. Cây trượng đã có hành vi nhấp phải, âm thanh và hiệu ứng tăng tốc. Những trải nghiệm bên dưới là phần đề xuất bổ sung.

| Khoảnh khắc | Người chơi trải nghiệm gì? | Chủ server cần kiểm soát gì? |
|---|---|---|
| Cầm Shadow Staff | Nhấp phải, vòng phép tím hiện dưới chân rồi thu về đầu trượng. Có tín hiệu ngắn khi dùng lại được | Xem thử, đổi màu, giảm mật độ hạt và chỉnh âm lượng |
| Đặt Orb lên Shadow Altar | Bàn thờ sáng lên, vòng tròn mở rộng và báo sắp có boss | Biết trước gói nào cần BetterModel hoặc MythicMobs. Nếu thiếu, giữ nguyên Orb và giải thích lý do |
| Đối đầu Shadow Knight | Boss giơ kiếm báo đòn. Vùng nguy hiểm hiện trước khi sát thương xảy ra | Xem thử cùng hai người chơi. Dù giảm hiệu ứng, cả hai vẫn nhận ra hướng né và thời điểm ra đòn |
| Thắng trận | Người chơi nhận vật phẩm và mở khóa động tác cúi chào. Họ có thể dùng lại ở sảnh | Xem ai đã nhận thưởng. Khi đăng nhập lại, quyền sử dụng còn nguyên và vật phẩm không bị phát thêm |
| Ghé sảnh bang hội | Người chơi đội vương miện, gọi quạ con và chọn động tác cúi chào trong tủ đồ | Biết món nào đã mở khóa, món nào đang dùng và phần nào sẽ ẩn trong đấu trường |
| Khám phá vùng mới | Người chơi cưỡi sói từ sảnh ra cổng, xuống ở điểm an toàn trước khi vào hầm ngục | Giới hạn khu vực, bảo toàn vị trí và quyền sở hữu khi người chơi mất kết nối |
| Phát hành mùa mới | Trượng cũ chuyển sang chủ đề băng, tên người chơi đã đặt và phù phép được giữ lại | Xem danh sách thay đổi, phát hiện tài nguyên thiếu và thử quay về bản pack trước |

**Giới hạn đợt thử đầu tiên** — Bắt đầu với Shadow Staff và cho người làm pack tự đổi màu hiệu ứng. Khi họ làm được trên server sạch, mới mở rộng sang nghi lễ, boss và phần thưởng.

## 4. Trải nghiệm khi có hoặc thiếu plugin đi kèm

Bảng này mô tả giai đoạn tích hợp trước khi có engine riêng. Việc ghép resource pack của BetterModel trong v0.5.0 mới giải quyết phần tài nguyên. Khả năng gọi hoạt ảnh trong game cần được kiểm chứng riêng.

| Cấu hình | Trải nghiệm đề xuất |
|---|---|
| Chỉ MythicAssets | Dùng được vật phẩm, hiệu ứng hạt cơ bản, âm thanh và HUD. Gói mẫu có phần dùng độc lập |
| Có thêm BetterModel | Xem thử mô hình chuyển động và động tác người chơi đã kiểm chứng trên phiên bản tương ứng |
| Có MythicMobs, thiếu BetterModel | Cho phép thử kỹ năng với mob Minecraft thông thường nếu tác giả đã chuẩn bị hình dạng thay thế và tín hiệu né đòn |
| Có cả BetterModel và MythicMobs | Thử trọn trận boss, kỹ năng, phần thưởng và emote chiến thắng |

[BetterModel](https://github.com/toxicity188/BetterModel) đã hỗ trợ mô hình Blockbench, hoạt ảnh, skin người chơi và đồng bộ entity. MythicAssets nên quản lý việc chọn nội dung, xem thử, kiểm tra tài nguyên, quyền sử dụng và phát hành pack. Trước khi quảng bá hỗ trợ emote, cần thử riêng nhân vật tay thường, tay nhỏ, cầm đồ và góc nhìn của người đứng cạnh.

Nếu thiếu một động tác trang trí, chủ server vẫn có thể dùng phần còn lại của gói. Nếu thiếu tín hiệu báo đòn mà người chơi cần để né, hãy chặn mở trận hoặc cung cấp tín hiệu thay thế đã kiểm chứng. Emote phải dừng khi người chơi di chuyển, nhận sát thương hoặc đổi thế giới.

## 5. Thứ tự phát hành đề xuất

| Mốc | Kết quả cần đạt | Điều kiện đi tiếp |
|---|---|---|
| 0.5.1 · Bảo toàn dữ liệu | Báo đúng phạm vi chuyển đổi, tránh xóa vật thể cũ khi đặt mới thất bại, giữ trạng thái item bị tắt | Trên bản sao world, thử lỗi giữa chừng và chạy lại. Không mất tài sản, không phát thêm đồ, số liệu khớp thực tế |
| 0.6 · Chuyển pack | Đọc năm cấu trúc thư mục ItemsAdder, nhận cả hai cách khai báo block, chỉ rõ phần chuyển thiếu | Chạy lại 12 ca đã lưu. Mỗi mẫu block hợp lệ tạo được cả item và block. Mẫu bị tắt không tự kích hoạt |
| 0.7 · Hiệu ứng | Phát hành bản thử Shadow Staff có ba mẫu hiệu ứng dùng lại được và chế độ giảm hiệu ứng | Chủ server tự cài và chỉnh được. Có số đo trải nghiệm khi một người và cả nhóm cùng tung phép |
| 0.8 · Boss | Hoàn thành nghi lễ và một boss qua BetterModel cùng MythicMobs | Hai người cùng thấy đúng tín hiệu báo đòn. Thiếu plugin thì không tiêu hao Orb. Khởi động lại không nhân đôi thưởng |
| 0.9 · Emote và tủ đồ thử nghiệm | Một động tác chiến thắng và vương miện có thể xem trước, mở khóa và dùng lại ở sảnh | Theo dõi người chơi có chủ động dùng lại trong tuần sau khi mở khóa |
| 1.0 · Phát hành ổn định | Công bố phiên bản đã thử, hướng dẫn cài gói mẫu và cách khôi phục | Có server độc lập tự hoàn thành cài đặt, nâng cấp và phục hồi. Emote có thể tiếp tục ở dạng thử nghiệm nếu nhu cầu thấp |

### Sau 1.0

| Mốc | Người dùng nhận được gì? | Điều kiện đi tiếp |
|---|---|---|
| 1.1 · Bộ sưu tập | Tủ đồ dùng chung cho emote, phụ kiện và ngoại hình vũ khí. Lưu bộ đồ theo ngữ cảnh | Thay ngoại hình, tháo và đăng nhập lại vẫn giữ đúng trang bị thật và quyền sở hữu |
| 1.2 · Pet | Quạ con theo chủ, tương tác, đổi biến thể và tự thu về khi cần | Qua cổng, đổi thế giới và mất kết nối không làm mất pet hoặc tạo hai bản |
| 1.3 · Thú cưỡi | Sói chạy trên mặt đất, có vùng cưỡi và điểm xuống an toàn | Hoàn thành tuyến thử, kể cả khi thoát giữa đường, không vượt qua vùng cấm |
| 1.4 · Công cụ cho tác giả | Mẫu dựng sẵn, xem trước theo vai trò, kiểm tra khi cập nhật, báo cáo chuyển đổi | Một tác giả bên ngoài tự tạo gói chủ đề thứ hai và nâng cấp gói cũ thành công |
| 2.0 · Khả năng chạy độc lập, có điều kiện | Dùng engine riêng cho những loại mô hình đã được xác nhận. Vẫn đọc được gói dùng BetterModel theo chế độ tương ứng | Qua các mốc ở mục 13. Nếu thử nghiệm không đạt, tiếp tục phát triển dòng 1.x và công bố rõ phụ thuộc |

Các mốc biểu thị thứ tự ưu tiên. Công cụ xem thử tối thiểu đi cùng từng tính năng ngay từ bản đầu. Mốc 1.4 gom chúng thành quy trình hoàn chỉnh cho người phát hành pack.

Việc khôi phục bản resource pack và việc phục hồi world và túi đồ là hai quy trình riêng. Đừng cam kết khôi phục bằng một nút trước khi cả hai đã được kiểm chứng.

## 6. Cách quyết định có tiếp tục đầu tư

Các ngưỡng dưới đây dùng cho đợt thử nhỏ đầu tiên. Ghi cả số người tham gia và lý do họ bỏ cuộc để tránh diễn giải quá mức.

| Câu hỏi | Cách thử | Quyết định sau thử nghiệm |
|---|---|---|
| Hiệu ứng có dễ dùng? | Mời 5 chủ server chưa được hướng dẫn trực tiếp cài Shadow Staff và đổi một hiệu ứng trong 15 phút | Nếu dưới 4 người hoàn thành, sửa hướng dẫn, thông báo lỗi và trải nghiệm xem thử trước khi thêm mẫu mới |
| Boss có đáng duy trì? | Mời 3 server chạy hai buổi thử. Theo dõi thời gian chuẩn bị, lỗi hiển thị và việc họ có tự tổ chức buổi thứ hai | Nếu ít nhất 2 server tự chạy lại được, mở rộng thêm mẫu boss. Nếu vướng cài đặt, giải quyết khâu tích hợp trước |
| Người chơi có muốn thêm emote? | Theo dõi ít nhất 30 người đã mở khóa và có đăng nhập lại trong 7 ngày. Bỏ lượt phát tự động khi thắng | Nếu ít nhất 10 người tự dùng lại ở một ngày khác, thử thêm động tác chào và ăn mừng. Nếu ít hơn, xem lại cách tìm và sử dụng emote |
| Có cần tự làm hệ thống hoạt ảnh? | Ghi nhận các trường hợp BetterModel thực sự ngăn phát hành gói nội dung và kiểm tra giải pháp thay thế | Chỉ cân nhắc nguyên mẫu riêng khi ít nhất 3 server độc lập gặp cùng một giới hạn quan trọng mà tích hợp không giải quyết được, đồng thời có người chịu trách nhiệm bảo trì |

**Phỏng vấn trước khi làm mẫu** — Mời một chủ server và một người làm pack xem bản mô tả Shadow Staff. Hỏi họ muốn đổi gì đầu tiên, cần biết điều gì trước khi phát hành và lần cập nhật pack gần nhất khiến họ mất thời gian ở đâu. Dùng câu trả lời để kiểm tra lại thứ tự ưu tiên của ba mẫu hiệu ứng ở mục 7.

## 7. Custom Effects

**Mục tiêu** — Người chơi nhìn vào trận đánh và hiểu ai đang niệm phép, đòn đánh sẽ chạm đâu và bao giờ có thể dùng kỹ năng tiếp. Tác giả tạo một hiệu ứng rồi dùng lại cho trượng, boss, bàn thờ hoặc pet.

### Bộ công cụ đầu tiên

| Mẫu | Người làm pack được chỉnh | Ví dụ đưa vào Shadowmancer |
|---|---|---|
| Vòng phép | Bán kính, độ dày, tốc độ khép vòng, điểm bám vào mặt đất | Cảnh báo vùng chém dưới chân Shadow Knight |
| Vệt chuyển động | Điểm bắt đầu, hướng, độ dài, độ mờ dần, màu và khoảng cách hiển thị | Tàn sáng theo đầu trượng hoặc đường kiếm |
| Va chạm | Hình dạng, khoảng lan, âm lượng và thời gian tan | Tia tím bùng ra khi đòn đánh thực sự chạm mục tiêu |

Mỗi mẫu có thể đi kèm âm thanh, biểu tượng HUD và một phiên bản ít hạt. Người làm pack được chọn ai nhìn thấy hiệu ứng, gồm người dùng, đồng đội, đối thủ hoặc người ở gần. Khi xem thử, họ có thể tạm dừng, phát lại và so sánh hai biến thể cạnh nhau.

### Ví dụ một lần dùng Shadow Staff

1. Khi người chơi nhấp phải và kỹ năng sẵn sàng, đầu trượng sáng lên. Nếu đang hồi chiêu, HUD báo thời gian còn lại và giữ im âm thanh tung phép.
2. Khi phép rời tay, vệt sáng bám theo đường bay. Nếu phép bị hủy, dừng vệt sáng, vòng phép và âm thanh đang lặp.
3. Khi có va chạm, phát hiệu ứng đúng vị trí. Nếu đòn đánh trượt, vệt tan ở cuối tầm. Người chơi không nhận tín hiệu trúng đích giả.
4. Khi hết hồi chiêu, chỉ người cầm trượng nhận tín hiệu sẵn sàng. Đổi sang trượng khác không làm xuất hiện hai bộ đếm.

**Mở rộng sau bản đầu** — Thêm tia nối hai mục tiêu, hào quang, vệt chân, cổng dịch chuyển, hiệu ứng khi nâng cấp vật phẩm, chữ nổi và cảnh ngắn khi boss đổi giai đoạn. Cho phép đổi cả bảng màu của bộ nội dung trong một lần. Hiệu ứng cần shader riêng là một lựa chọn thử nghiệm có phương án thay thế cho client vanilla.

**Nghiệm thu** — Người tắt âm thanh và người chọn mức ít hạt vẫn nhận ra đòn nguy hiểm bằng hình dạng, vị trí và chuyển động. Khi nhiều kỹ năng cùng xuất hiện, giảm chi tiết trang trí trước. Giữ lại chỉ báo phục vụ chiến đấu, tránh chớp sáng dồn dập và cho phép tắt rung hình nếu có.

## 8. Custom Entity

**Mục tiêu** — Cho tác giả gắn hình dạng, chuyển động và phản hồi vào một sinh vật. Chủ server có thể xem từng động tác, kiểm tra vùng trúng đòn và đổi ngoại hình mà vẫn giữ luật chơi.

### Bốn loại đối tượng nên hỗ trợ lần lượt

| Loại | Trải nghiệm chính | Ranh giới sản phẩm |
|---|---|---|
| Vật thể trang trí | Tượng xoay đầu, rương mở nắp, cổng hiện dần | Ưu tiên mô hình và tương tác đơn giản, chưa cần AI |
| NPC | Chào, nhìn theo, chỉ đường, đổi cử chỉ khi giao nhiệm vụ | Plugin nhiệm vụ quyết định tiến độ và phần thưởng |
| Mob và boss | Di chuyển, báo đòn, trúng đòn, đổi giai đoạn, bị hạ | MythicMobs có thể quản lý mục tiêu, kỹ năng và sát thương. MythicAssets liên kết ngoại hình, hiệu ứng và vật phẩm |
| Bạn đồng hành và thú cưỡi | Nhận biết chủ, đi theo, cho phép cưỡi | Áp dụng thêm quy tắc sở hữu, khu vực và di chuyển ở mục 11–12 |

Thứ tự trên đi từ mô hình đơn giản đến đối tượng có chủ sở hữu. Bản trình diễn 0.8 chọn thẳng một boss để kiểm tra giá trị với server RPG. Chưa cần hoàn thành toàn bộ tính năng NPC để mở thử nghiệm đó.

### Kịch bản nghiệm thu Shadow Knight

| Trạng thái | Điều người chơi thấy | Trường hợp phải xử lý |
|---|---|---|
| Triệu hồi | Bóng hình thành trên bàn thờ, kiếm xuất hiện đúng tay | Thiếu mô hình hoặc chưa thể mở trận thì giữ nguyên Orb. Hai người cùng nhấn chỉ mở một trận |
| Chờ và đuổi theo | Chuyển từ đứng sang bước, chạy và quay đầu theo mục tiêu | Người vừa vào vùng nhìn thấy đúng tư thế hiện tại |
| Báo đòn và chém | Kiếm giơ cao, hình quạt xuất hiện trên sàn, đòn chém theo đúng hướng | Bị ngắt khi niệm thì hủy cảnh báo và đòn tương ứng. Vùng hiển thị khớp vùng sát thương |
| Trúng đòn và đổi giai đoạn | Giáp nứt, màu sáng thay đổi, tư thế mới thay cho tư thế cũ | Đòn đánh liên tiếp không làm boss mắc kẹt trong tư thế trúng đòn |
| Gục ngã hoặc hủy trận | Mô hình biến mất, âm thanh lặp dừng, cổng đóng | Chỉ kết thúc hợp lệ mới trao thưởng. Mỗi người đủ điều kiện nhận đúng một lần theo luật sự kiện |

**Công cụ của tác giả** — Xem mô hình ở kích thước thật bên cạnh người chơi, bật đường biên vùng va chạm, đổi vật phẩm cầm tay và xem các điểm gắn hiệu ứng ở tay, mắt, cánh hoặc vũ khí. Có bản xem từ xa để biết khi nào cần giảm chi tiết.

**Mở rộng** — Biến thể theo quần thể sinh vật, NPC có trang bị, nhiều dạng boss và hóa thân người chơi thành sinh vật. Chỉ mở hóa thân sau khi làm rõ góc nhìn, nhận diện đồng đội, giới hạn PvP và cách trả lại hình dạng gốc. Các nội dung có hình dáng thay đổi mạnh cần thử lại vùng tương tác.

## 9. Custom Emote

**Mục tiêu** — Một động tác kiếm được từ trận boss có thể dùng lại ở sảnh, trong lễ hội hoặc khi chụp ảnh. Emote khác emoji trong chat ở chỗ người chơi thực sự thấy nhân vật chuyển động.

### Hành trình của người chơi

1. Xem trước động tác cúi chào của Shadow Knight trên nhân vật của mình. Mục đang khóa cho biết cách nhận.
2. Thắng trận lần đầu, nhận thông báo mở khóa, chọn gắn vào ô yêu thích. Có thể bỏ qua màn trình diễn sau trận.
3. Mở bảng chọn nhanh, dùng động tác trong sảnh và nhìn thấy đúng skin, mũ cùng vật phẩm trên tay.
4. Nhấn dừng, di chuyển hoặc bị đánh để thoát ngay. Nhân vật trở lại tư thế cũ, giữ nguyên giáp và đồ cầm tay.

| Đợt | Phạm vi | Điều kiện mở rộng |
|---|---|---|
| Thử nghiệm | Cúi chào một lần, phát lại trong phòng xem trước, danh sách sở hữu | Người khác thấy đúng hướng. Nhân vật tay nhỏ và tay thường đều hiển thị đúng |
| Bộ cá nhân | Chào, chỉ đường, reo mừng, ngồi nghỉ, động tác lặp và ô yêu thích | Ngắt động tác khi đổi thế giới, chết, thoát, lên thú cưỡi hoặc vào chiến đấu. Không để lại mô hình trùng |
| Tương tác nhóm | Đập tay, chào đôi, tư thế chụp ảnh bang hội | Người nhận đồng ý trước khi bắt đầu. Một bên hủy hoặc ra xa thì cả hai được giải phóng |

**Quy tắc sử dụng** — Cho phép tắt emote của người khác, giới hạn tần suất và âm lượng ở sảnh. Chủ server có thể khóa emote tại đấu trường. Khi một pack thiếu hoạt ảnh, vẫn giữ quyền đã mở khóa và hiển thị lý do tạm thời chưa dùng được.

## 10. Cosmetics

**Mục tiêu** — Người chơi thể hiện thành tích qua ngoại hình. Khi tháo bộ trang trí, họ vẫn có đúng món đồ, độ bền, phù phép và chỉ số trước đó.

| Nhóm | Bản đầu | Mở rộng |
|---|---|---|
| Đầu và lưng | Vương miện và áo choàng Shadowmancer | Mũ, ba lô, cánh chuyển động, phụ kiện trên vai |
| Vũ khí và công cụ | Ngoại hình Shadow Staff chủ đề băng | Bộ ngoại hình đồng bộ cho kiếm, cung, khiên và công cụ |
| Dấu ấn cá nhân | Hào quang khi đứng yên và vệt chân ở sảnh | Hiệu ứng xuất hiện, dịch chuyển, hoàn thành thử thách |
| Bộ sưu tập | Lưu một bộ trang trí kèm emote yêu thích | Bộ theo mùa, theo nhân vật, theo khu vực hoặc sự kiện |

### Tủ đồ chung

- **Khám phá.** Lọc theo chủ đề, loại, trạng thái sở hữu và cách nhận. Hiển thị rõ phần thưởng vĩnh viễn, dùng thử hoặc có thời hạn.
- **Thử và phối.** Xoay nhân vật, xem từ phía sau, thử cùng giáp đang mặc. Nếu hai món dùng cùng vị trí, báo món nào sẽ bị ẩn trước khi xác nhận.
- **Trang bị.** Lưu một bộ phối. Để trống một vị trí sẽ trả lại ngoại hình ban đầu tại đó. Cánh trang trí không cấp quyền bay.
- **Đổi khu vực.** Khi vào đấu trường, tạm ẩn món che tầm nhìn hoặc làm khó nhận dạng trang bị. Rời khu vực thì phục hồi đúng lựa chọn.
- **Nâng cấp pack.** Nếu đổi tên hoặc bỏ một món, hiển thị danh sách quyền bị ảnh hưởng và cho người quản trị chỉ định món thay thế. Lưu lịch sử để đối chiếu khi có khiếu nại.

**Nghiệm thu** — Thử ngoại hình trượng, chuyển món thật cho người khác rồi đăng nhập lại. Món đồ giữ đúng dữ liệu. Quyền sử dụng ngoại hình vẫn thuộc người đã mở khóa, trừ trường hợp server chủ động phát hành phần thưởng có thể chuyển nhượng.

## 11. Custom Pet

**Mục tiêu** — Quạ con Void Raven theo người chơi từ trận Shadow Knight về sảnh. Người chơi có thể đặt tên, vuốt ve, cho đậu trên vai và thu về bất cứ lúc nào.

| Giai đoạn | Tính năng | Rủi ro phải giải quyết |
|---|---|---|
| Pet trang trí | Gọi, thu, đứng chờ, đi theo, dịch chuyển về khi bị kẹt | Mỗi chủ có một pet hoạt động trong bản đầu. Tránh chắn lối, cản nhặt vật phẩm và làm lộ người đang ẩn |
| Pet có cá tính | Tư thế ngủ, phản ứng khi chủ dùng emote, biến thể lông và hiệu ứng gọi ra | Giảm âm thanh lặp và ẩn bớt pet của người khác ở khu đông |
| Sưu tập và tiến triển | Nhật ký đồng hành, mốc thân thiết mở màu lông hoặc động tác, phần thưởng sự kiện | Đổi model theo mùa vẫn giữ tên, chủ sở hữu, biến thể và tiến độ |
| Pet hỗ trợ, tùy chọn | Nhắc nhiệm vụ hoặc đánh dấu điểm khám phá theo luật server | Chỉ thử hỗ trợ chiến đấu khi có thiết kế cân bằng, giới hạn PvP và đơn vị chịu trách nhiệm tính sát thương |

**Khi di chuyển giữa các thế giới** — Ghi nhớ lựa chọn của chủ. Thu pet trước khi vào nơi cấm và chỉ gọi lại khi đến vùng cho phép. Nếu chủ mất kết nối, pet biến mất khỏi world và vẫn còn trong bộ sưu tập. Nếu model chưa tải, báo tình trạng trong tủ đồ để người chơi không cố gọi thêm.

**Nghiệm thu** — Hai người cùng sở hữu một biến thể, gọi pet tại cùng một điểm rồi đi qua hai cổng khác nhau. Mỗi con theo đúng chủ. Sau khi khởi động lại, số pet đang hiện không vượt quá số được phép và mỗi chủ vẫn thấy đúng tên đã đặt.

## 12. Custom Mount

**Mục tiêu** — Người chơi cưỡi sói Duskfang trên tuyến đường từ sảnh đến cổng hầm ngục. Chủ server quyết định khu vực được cưỡi và tốc độ phù hợp với bản đồ.

### Từ lần cưỡi đầu đến tính năng nâng cao

1. **Một người lái trên mặt đất.** Kiểm tra đủ khoảng trống khi triệu hồi, căn đúng vị trí ngồi và hướng nhìn, chuyển động đứng, đi, chạy, nhảy và tiếp đất. Khi xuống, chọn mặt nền an toàn gần nhất.
2. **Luật của bản đồ.** Tôn trọng vùng bảo vệ, giới hạn chiều cao và khu vực cấm. Trước cổng hầm ngục, hiện cảnh báo và dừng tại vị trí an toàn. Nếu không có chỗ xuống, quay lại điểm an toàn gần nhất đã xác nhận.
3. **Nhiều người và phương tiện.** Thử thêm một hành khách có quyền từ chối hoặc xuống riêng. Phân biệt rõ người điều khiển. Sau đó mới thử xe kéo và thú bơi.
4. **Thú bay.** Chỉ mở ở bản đồ cho phép bay, có trần độ cao, vùng cấm và cách hạ cánh khi người lái mất kết nối. Tránh để ngoại hình có cánh tự biến thành quyền di chuyển đặc biệt.

**Nghiệm thu** — Chạy cùng tuyến có dốc, nước, cầu hẹp, trần thấp, cổng dịch chuyển và vùng cấm. Thử xuống giữa đường, mất kết nối rồi đăng nhập lại. Người chơi không bị kẹt trong khối, không rơi tự do do mất mô hình và không còn ghế trống vô hình.

## 13. Engine hoạt ảnh riêng

**Chọn theo từng loại nội dung.** Tự dựng được một tượng chuyển động là bằng chứng cho tượng. Để hỗ trợ boss, emote và thú cưỡi, mỗi nhóm phải qua bài thử riêng. Người đang dùng BetterModel có thể giữ cấu hình đó trong khi thử engine mới trên một pack khác.

| Mốc | Phạm vi tự làm | Bằng chứng cần có |
|---|---|---|
| A · Chứng minh nhu cầu | Thu thập các gói bị chặn bởi một giới hạn chung, xác minh với tác giả và thử phương án tích hợp | Đạt điều kiện ở mục 6. Có người bảo trì và xác định được nhóm người dùng hưởng lợi |
| B · Mô hình đơn giản | Đọc một tập con đã công bố của định dạng Blockbench, giữ cấu trúc xương, điểm xoay, texture, khung hình chính và vòng lặp | Cánh cổng mở, dừng, đóng đúng tư thế. Phần chưa hỗ trợ được liệt kê trước khi phát hành |
| C · Entity chuyển động | Chuyển giữa đứng, đi, chạy, tấn công. Gắn vũ khí, hiệu ứng và âm thanh vào đúng vị trí, đồng bộ người xem mới | Shadow Knight chạy được bộ thử ở mục 8 khi tắt BetterModel. So sánh góc nhìn của người ở gần, ở xa và người vừa vào |
| D · Nhân vật người chơi | Dùng skin, tay thường hoặc nhỏ, giáp, đồ hai tay, tư thế và cách kết thúc động tác | Emote hoạt động khi tắt BetterModel, trả lại đúng ngoại hình sau khi bị ngắt và không để lại bản sao |
| E · Pet và thú cưỡi | Chuyển động theo chủ, gắn vào vai, vị trí ngồi, lên xuống và chuyển thế giới | Vượt các bài thử mục 11–12 khi chỉ bật những phụ thuộc đã công bố |
| F · Phát hành độc lập | Chọn cách hiển thị theo pack, xem trước kết quả chuyển đổi, lưu bản đang dùng và cho quay lại | Server thử tự chuyển một pack, xác nhận quyền sở hữu và phục hồi phiên bản cũ. Có số đo cho các phiên bản Paper và client đã thử |

### Ba cách đóng gói

| Cách phát hành | Người dùng phù hợp | Cam kết cần ghi trên trang tải |
|---|---|---|
| MythicAssets cơ bản | Server chỉ cần item, HUD và hiệu ứng phổ thông | Danh sách tính năng chạy với MythicAssets và Paper |
| MythicAssets tích hợp | Server đã dùng BetterModel hoặc MythicMobs | Plugin nào cần cho từng phần, phiên bản đã kiểm chứng và phần nào dùng được nếu thiếu |
| MythicAssets với engine riêng | Server cần giảm phụ thuộc vào phần dựng hình | Danh sách mô hình và hoạt ảnh đã chạy độc lập. Kỹ năng hoặc AI do MythicMobs cung cấp vẫn cần MythicMobs |

**Đường lui** — Dùng cùng một mã nhận diện cho món đồ hoặc quyền mở khóa khi đổi cách hiển thị. Mỗi đối tượng chỉ có một hệ thống chịu trách nhiệm hiển thị tại một thời điểm. Nếu chuyển đổi làm sai điểm bám, mất hoạt ảnh quan trọng hoặc tăng tải ngoài mức chấp nhận, cho phép quay lại cấu hình cũ trước khi mở cho người chơi.

**Giới hạn cam kết** — Chỉ quảng bá một gói là “chạy độc lập” khi toàn bộ hành trình ghi trên trang tải đã qua thử nghiệm trên server chỉ cài MythicAssets. Để phát hành riêng một boss độc lập, có thể dùng hành vi mob Minecraft và đòn cơ bản đã thiết kế sẵn. Tách rõ phiên bản trận đấu nâng cao cần MythicMobs.

## 14. Từ Blockbench đến server

Người làm nội dung cần biết ngay khi nào mô hình có thể phát hành. Người cài pack cần thấy phần nào hoạt động trên server của mình trước khi thay đổi dữ liệu thật.

| Bước | Việc của tác giả hoặc quản trị viên | Kết quả cần nhìn thấy |
|---|---|---|
| 1. Chọn mẫu | Chọn hiệu ứng, sinh vật, emote, phụ kiện, pet hoặc thú cưỡi. Chọn cơ chế hiển thị muốn hỗ trợ | Gói mẫu có sẵn một tình huống dùng thử và danh sách phụ thuộc |
| 2. Nhập nội dung | Thêm mô hình, texture, hoạt ảnh, âm thanh, biểu tượng và mô tả cách nhận | Thông báo ngay khi thiếu file, trùng ID, sai điểm gắn hoặc có hoạt ảnh chưa đọc được |
| 3. Gắn hành vi | Chọn sự kiện, điều kiện, mục tiêu, hiệu ứng, thời điểm bắt đầu và cách hủy | Xem được cả tình huống thành công, dùng quá sớm, thiếu quyền và ngắt giữa chừng |
| 4. Xem thử | Chạy ở phòng thử với góc nhìn của chủ, người đứng cạnh và người ở xa. Thử chế độ ít hiệu ứng | Có thể phát lại từng đoạn, đổi màu, thay mô hình, kiểm tra vùng chạm. Xem thử không tiêu hao đồ hay mở khóa phần thưởng thật |
| 5. Kiểm tra nâng cấp | So với pack đang dùng, xem ID thay đổi, số quyền sở hữu liên quan và phiên bản plugin cần có | Báo riêng nội dung sẵn sàng, nội dung dùng phương án thay thế, nội dung cần sửa và phần dữ liệu chưa quét |
| 6. Mở thử và phát hành | Chọn nhóm thử, lưu bản đang chạy, xác nhận kết quả rồi mở rộng | Một trang tóm tắt ghi phiên bản, phần phụ thuộc, thay đổi có ảnh hưởng và cách quay lại |

### Ví dụ về màn hình duyệt bản cập nhật

> **Shadowmancer · Bản chủ đề băng**
> **Có thể áp dụng** — 3 hiệu ứng của Shadow Staff đã đổi màu. ID trượng được giữ nguyên.
> **Cần xem thử** — Vương miện mới che một phần mũ giáp. Mở phòng thử để so sánh hai góc nhìn.
> **Đang chặn phát hành trận boss** — Thiếu hoạt ảnh giơ kiếm của Shadow Knight. Chọn hoạt ảnh khác hoặc giữ trận boss phiên bản trước.
> **Chưa xác nhận** — Dữ liệu người chơi ngoại tuyến chưa được đối chiếu.
> **Lựa chọn** — Xem thử riêng, lưu bản nháp hoặc phát hành phần hiệu ứng đã được xác nhận độc lập.

Mẫu trên minh họa trải nghiệm dự kiến. Nếu hai phần dùng chung tài nguyên có thay đổi, cần kiểm tra lại tổ hợp sau khi chọn phiên bản trước khi cho phát hành từng phần.

### Chuyển nội dung từ ItemsAdder hoặc gói cũ

Tách kết quả theo từng tài nguyên. Với mô hình và hoạt ảnh, chỉ cam kết chuyển những định dạng đã kiểm chứng và tác giả có quyền sử dụng. Khả năng nhập item không đảm bảo có thể khôi phục mô hình gốc từ một pack đã xuất.

| Kết quả | Ví dụ | Lựa chọn của quản trị viên |
|---|---|---|
| Dùng được | Texture, âm thanh và vật phẩm đã khớp đúng ID | Xem thử rồi chấp nhận |
| Cần đối chiếu | Hoạt ảnh chém tìm được nhưng điểm gắn lưỡi kiếm đã đổi | Chọn lại vị trí, phát thử và so với mẫu |
| Cần nguồn bổ sung | Chỉ còn pack hiển thị, thiếu tệp mô hình hoặc hoạt ảnh cần thiết | Xin bản nguồn từ tác giả hoặc chọn tài nguyên thay thế |
| Chưa thể phát hành | Boss thiếu chỉ báo sát thương hoặc món thưởng mới trùng quyền đã sở hữu | Giữ phiên bản cũ của phần liên quan và ghi rõ lý do |

### Ba gói mẫu để phát triển thư viện

- **Shadowmancer** kiểm chứng vòng chơi RPG gồm trượng, bàn thờ, boss và phần thưởng.
- **Lễ hội đèn lồng** kiểm chứng server xã hội với hiệu ứng ít hạt, emote đôi, phụ kiện, NPC chào khách và nhiều người cùng xuất hiện.
- **Đường đua hoàng hôn** kiểm chứng pet, thú cưỡi, khu vực cấm, điểm xuống an toàn và việc quay lại sau mất kết nối.

Mỗi gói cần ghi công tác giả, quyền sử dụng tài nguyên, yêu cầu cài đặt, hình minh họa, nội dung có thể dùng độc lập và cách gỡ mà vẫn giữ dữ liệu người chơi.

## 15. Kiểm chứng trước khi mở rộng

### Bài thử trên server

Các quy mô dưới đây là đề xuất để so sánh. Chúng chưa phải kết quả đo hay cam kết tải tối đa. Giữ cùng máy, bản đồ, phiên bản, cài đặt client và quãng thời gian quan sát khi so các phương án.

| Tình huống | Cách thử | Điều cần ghi lại |
|---|---|---|
| Đường cơ sở | Chạy cùng cảnh khi tắt và bật từng nhóm hiệu ứng, có 1, 10 rồi 30 người xem | Thời gian xử lý mỗi tick ở phân vị 95 và 99, FPS người xem, RAM cao nhất và lưu lượng mạng |
| Trận boss | Cả nhóm đồng thời tung phép, một người vào muộn, một người chọn ít hiệu ứng | Có ai nhìn sai hướng né, thấy sát thương trước cảnh báo hoặc mất dấu boss không? |
| Sảnh đông | Người chơi đồng thời mặc phụ kiện, dùng emote và gọi pet. Thử thêm ở mức 50 người nếu môi trường cho phép | Thời gian hiển thị người mới, độ mượt, âm thanh chồng lấn và số mô hình còn sót sau khi rời sảnh |
| Chuyển khu vực | Lặp lại việc đổi thế giới, cưỡi, xuống, mất kết nối và vào lại | Số lần mất quyền, nhân đôi mô hình, kẹt người, phát lại phần thưởng hoặc để sót ghế |
| Đổi phiên bản | Đổi chủ đề, bỏ một phụ kiện, đổi cách hiển thị rồi phục hồi bản trước | Đối chiếu vật phẩm, tên, phù phép, quyền mở khóa và mối liên hệ giữa người chơi với pet |

**Điều kiện dừng phát hành** — Nếu mất hoặc nhân đôi tài sản, sai vùng sát thương, không thể thoát emote, kẹt khi xuống thú, hoặc lộ người chơi đang ẩn thì tạm dừng tính năng liên quan. Đặt giới hạn hiệu năng theo số đo server thử. Khi quá tải, giảm trang trí ở xa rồi giảm chi tiết không quan trọng ở gần và kiểm tra lại tín hiệu chiến đấu.

### Quyết định sau mỗi đợt

| Nhóm | Dấu hiệu có ích | Khi nào cần đổi hướng? |
|---|---|---|
| Tác giả | Tự tạo bộ màu thứ hai từ một hiệu ứng có sẵn và tự sửa được tài nguyên lỗi | Nếu phải nhờ người phát triển sửa từng gói, đầu tư vào mẫu và thông báo lỗi trước khi mở thêm tính năng |
| Cosmetics | Người chơi chủ động lưu, mặc lại và phối phụ kiện sau lần thử đầu | Nhiều lượt xem nhưng ít lần mặc lại thì kiểm tra xung đột với trang bị, góc nhìn và cách tìm tủ đồ |
| Pet | Người chơi tự gọi lại vào một ngày khác, vẫn thấy hữu ích khi đi cùng nhóm | Nếu phần lớn thu pet ngay khi vào sảnh, kiểm tra che tầm nhìn, tiếng ồn và số lượng hiển thị |
| Thú cưỡi | Người chơi hoàn thành tuyến đường và tự dùng lại cho lần di chuyển tiếp theo | Nếu họ xuống sớm ở cùng một điểm, xem lại địa hình, điều khiển và quy tắc vùng thay vì thêm loài mới |
| Engine | Cùng một pack được tác giả độc lập chuyển và phát hành thành công với chi phí vận hành chấp nhận được | Nếu phần lớn thời gian vẫn dành để sửa từng mô hình, tiếp tục hỗ trợ BetterModel và thu hẹp phạm vi engine riêng |

### Danh sách cho đợt thử đầu tiên

- [ ] Xác nhận lại khả năng chuyển và phục hồi dữ liệu trên bản sao world.
- [ ] Chọn Shadow Staff làm vật phẩm mẫu. Giữ bản gốc để so trước và sau.
- [ ] Chuẩn bị vòng phép, vệt chuyển động và hiệu ứng va chạm với hai mức chi tiết.
- [ ] Mời tác giả tự đổi chủ đề tím thành băng, sau đó thử cùng người chơi thứ hai.
- [ ] Ghi lại thời gian cài, lỗi đầu tiên, điều người chơi hiểu sai và số đo khi dùng phép liên tục.
- [ ] Chỉ chuyển sang Shadow Knight sau khi tác giả có thể tự xem thử, sửa lỗi và phục hồi bộ trượng.

## Tài liệu đối chiếu

- [Roadmap gốc v0.5.0](https://github.com/Locgg1712/MythicAssets/blob/v0.5.0/docs/ROADMAP.md) đang giao custom entity và emote cho BetterModel. Đề xuất này mở rộng trải nghiệm quản lý hai nhóm nội dung đó trong MythicAssets.
- [Đánh giá v0.5.0 và kết quả kiểm tra importer](review-v0.5.0.md) cùng [bộ 12 ca kiểm tra](../tools/ItemsAdderImportProbe.java) là cơ sở cho hai mốc đầu tiên.
