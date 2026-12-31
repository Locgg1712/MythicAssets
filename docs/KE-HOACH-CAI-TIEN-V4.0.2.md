# MythicAssets v4.0.2 · Giữ bản dịch khi chuyển từ ItemsAdder

**Trạng thái** — Đề xuất cho một bản vá nhỏ sau [v4.0.1](https://github.com/Locgg1712/MythicAssets/releases/tag/v4.0.1). Phần đọc từ điển đã có [mã thử nghiệm riêng](https://github.com/Locgg1712/MythicAssets/commit/409b1ac9d04eceb2410a0ed6b29f79cd2686ed8f). Chưa gộp vào `main` và chưa phát hành v4.0.2.

Mục tiêu là nhập đủ bản dịch có ngôn ngữ rõ ràng, báo chính xác phần còn thiếu và bảo toàn nội dung đã sửa bằng tay. Giữ API 4.0, schema pack 1 và định dạng dữ liệu 3. Chỉ tăng phiên bản plugin khi chuẩn bị phát hành.

## 1. Kết quả kiểm tra trên mẫu ItemsAdder 4.0.11

Mẫu có 111 khóa khác nhau, mỗi khóa có bản dịch ở 9 ngôn ngữ. Tổng cộng có **999 giá trị**, gồm `de`, `en`, `es`, `fr`, `it`, `pt`, `ru`, `tr` và `zh_cn`. Các tệp nằm trong thư mục nguồn `_iainternal` nhưng khai báo namespace `_common`.

| Dữ liệu kiểm tra | v4.0.1 đã phát hành | Bản thử 409b1ac |
|---|---:|---:|
| Giá trị đọc được | 999 | 999 |
| Giá trị ghi khi preview | 0 | 0 |
| Giá trị ghi sau apply vào thư mục mới | 0 | 999 |
| Giá trị bỏ qua | 999 | 0 |
| Mục chưa hỗ trợ trong báo cáo | 12 | 3 |
| Item và font image sau build | 7 và 27 | 7 và 27 |

Đã đọc lại chín tệp đầu ra bằng trình đọc YAML và so sánh toàn bộ khóa, giá trị với nguồn. Cả 999 giá trị đều khớp. Không sinh pack rỗng cho `_common`. Sửa tay một bản dịch rồi nhập lại khi chưa cho phép ghi đè vẫn giữ nội dung đã sửa. Không đưa tệp và nội dung thương mại vào repo.

**Phạm vi kết quả** — Phép thử xác nhận dữ liệu xuất ra tệp. Việc client và plugin khác sử dụng bản dịch này cần kiểm tra riêng. Ba mục còn lại gồm một HUD động và hai mục `minecraft_lang_overwrite`. Tiếp tục báo rõ cho quản trị viên xử lý thủ công.

## 2. Công việc của bản vá

### IA-01 · P1 · Hiểu ngôn ngữ của từ điển dạng phẳng

v4.0.1 đọc được dạng `dictionary → locale → key`. Với dạng phẳng, ItemsAdder đặt mã ngôn ngữ trong `info.dictionary-lang`. Đây là ví dụ tự tạo để kiểm tra.

```yaml
info:
  namespace: demo
  dictionary-lang: vi_vn
dictionary:
  welcome: "Xin chào {0}"
  label: "001"
```

- [x] Dùng ngôn ngữ được khai báo và namespace trong `info`, ghi vào `translations-import/demo/vi_vn.yml`. Giữ chuỗi có số 0 ở đầu, dấu tiếng Việt, màu và placeholder.
- [x] Dùng chung luồng xử lý trùng khóa, ghi tệp tạm và khôi phục của từ điển lồng. Không suy ngôn ngữ từ tên tệp.
- [x] Bỏ qua từ điển phẳng thiếu mã ngôn ngữ. Khi mã sai hoặc tệp có kiểu dữ liệu lẫn lộn, báo tệp nguồn để sửa.
- [ ] Xác nhận quy tắc cho ngôn ngữ có dấu gạch ngang và gạch dưới. Khi cùng tồn tại `pt-br` và `pt_br`, giữ riêng cho đến khi người quản trị xác nhận cách ánh xạ.

### IA-02 · P1 · Tránh mất tệp khi nhập lại

- [ ] Tạo thư mục đích có tệp do tác giả tự viết và một tệp cùng locale. Kiểm tra preview chỉ ra đúng tệp sẽ thay. Chưa xác nhận thì không thay đổi đích.
- [ ] Sửa riêng tệp dịch đích sau preview, thử dùng lại mã xác nhận cũ. Nếu nội dung đích đã đổi, yêu cầu preview lại trước khi thay thế.
- [ ] Thử trường hợp có backup nhưng ghi tệp dịch thất bại sau khi đã ghi pack. So sánh toàn bộ cây thư mục trước và sau. Không được giữ lại pack mới cùng bản dịch cũ.
- [ ] Thử phục hồi backup rồi khởi động lại. Giữ nguyên cả khóa mới thêm bằng tay và các tệp ngôn ngữ khác trong cùng namespace.

### IA-03 · P2 · Báo cáo giúp quản trị viên quyết định trước khi ghi

- [ ] Tách số mục đọc, mục dự kiến ghi, mục thực ghi, khóa trùng và mục bị bỏ qua. Preview luôn có số thực ghi bằng 0.
- [ ] Với hai nguồn ghi cùng một khóa, hiển thị hai tên tệp, namespace, locale và khóa được giữ. Tránh ghi toàn bộ nội dung dịch vào log.
- [ ] Báo rõ lý do khi nguồn không có locale, locale không hợp lệ, giá trị không phải chuỗi, HUD động hoặc ghi đè ngôn ngữ Minecraft.
- [ ] Trong chế độ strict, nếu còn mục chưa hỗ trợ thì dừng trước bước ghi. Xác nhận thư mục đích không đổi.

## 3. Kiểm thử cần giữ

| Ca | Thao tác | Kết quả cần đạt |
|---|---|---|
| D01 | Nhập 2 tệp phẳng, 2 ngôn ngữ, 3 giá trị | Ghi đúng 3 giá trị vào 2 tệp. Không tạo pack cho nguồn chỉ có bản dịch |
| D02 | Tên tệp là en.yml, thiếu khai báo ngôn ngữ | Không tự chọn tiếng Anh |
| D03 | Mã ngôn ngữ sai hoặc có danh sách xen lẫn chuỗi | Báo nguồn bị bỏ qua. Không xuất tệp dịch thiếu một phần |
| D04 | Từ điển lồng và phẳng trùng khóa | Đọc 2, ghi 1, báo đủ hai nguồn và giữ kết quả xác định |
| D05 | Từ điển cũ chỉ có dạng lồng | Kết quả không thay đổi so với v4.0.1 |
| D06 | Đích có chỉnh tay, thiếu xác nhận hoặc xác nhận đã cũ | Không ghi đè |
| D07 | Ghi thất bại giữa chừng | Khôi phục pack và bản dịch. Số mục thực ghi bằng 0 |
| D08 | Chạy lại đúng mẫu 9 ngôn ngữ | Đọc lại và so sánh 999 giá trị. 7 item, 27 font image và build vẫn đạt |
| D09 | Mở và lưu draft đồng thời, đóng gói thiếu pack.yml, đổi model và giảm hiệu ứng | Giữ chín ca kiểm tra bảy lỗi đã sửa trong v4.0.1 |

Trên commit thử nghiệm `409b1ac`, bộ Core đạt **165/165** và Paper đạt **111/111**, không có ca bỏ qua. Đã kiểm tra nội dung JAR plugin và API. Các số liệu này dùng Paper API 26.3 build 278, JDK 25 và ItemsAdder 4.0.11 cục bộ. Đây là kết quả của nhánh thử nghiệm, tách biệt với bản phát hành.

Ba phương thức trong `ItemsAdderDictionaryLangTest` kiểm tra luồng đọc, từ chối dữ liệu không rõ ràng và xử lý khóa trùng. Chạy từ gốc nhánh thử nghiệm với JDK 25.

```bash
./gradlew :core:test --tests '*ItemsAdderDictionaryLangTest'
./gradlew :core:test :paper:check
```

## 4. Điều kiện gộp và phát hành

- [ ] Hoàn tất các ca còn mở của IA-01 đến IA-03. Ghi lại kết quả độc lập với dữ liệu mô phỏng và dữ liệu có giấy phép.
- [ ] Chạy `clean quickCheck check jacocoTestReport mutationTest`, ma trận 5 Paper API, addon mẫu và kiểm tra nội dung JAR.
- [ ] Thử trên máy chủ phụ với hai tài khoản. Xác nhận bản dịch dùng được trong luồng đích, mở lại nháp cũ, kiểm tra model sau reload và quan sát cảnh báo boss khi tải cao.
- [ ] Sao lưu dữ liệu, thử phục hồi rồi mới quyết định gộp và tạo tag. Chưa đưa tính năng entity, emote hoặc HUD mới vào bản vá này.
