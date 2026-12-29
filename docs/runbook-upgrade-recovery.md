# Runbook: Cài đặt, Nâng cấp theo mùa và Phục hồi (MythicAssets v1.0.0)

> Tài liệu này tách biệt rõ hai quy trình khôi phục theo [`KE-HOACH-CAI-TIEN.md` §5](KE-HOACH-CAI-TIEN.md): **(A) Khôi phục resource pack/registry** và **(B) Phục hồi dữ liệu thế giới/túi đồ**. Không cam kết khôi phục tất cả bằng một nút duy nhất.

## 1. Cài đặt gói mẫu `shadowmancer_full` và kiểm tra sẵn sàng

1. Đặt `MythicAssets-1.0.0-paper-26.x.jar` (hoặc `paper-1.21.4+.jar` cho Paper 1.21.4–1.21.11) vào `plugins/`.
2. Chép `fixtures/packs/shadowmancer_full` vào `plugins/MythicAssets/packs/shadowmancer_full`.
3. Khởi động server và kiểm tra:
   - `/ma status` — xác nhận phiên bản MC, dải `packFormat`, số lượng `Items`, `Effects`, `Bosses`, `Emotes`, `Cosmetics`, `Pets`, `Mounts`, `Models`, trạng thái `MythicMobs Hook`, `BetterModel Hook`, `Standalone Model Engine`, `Tracked Stats Players`.
   - `/ma validate` — xác nhận không có lỗi schema hay thiếu texture/model/effect/item.
   - `/ma build` → `/ma apply <buildId> --preview` → `/ma apply <buildId>`.
   - `/ma boss check shadowmancer_full:shadow_knight` — xem trạng thái `READY`, `READY_FALLBACK`, hoặc `BLOCKED` (khi thiếu BetterModel/MythicMobs và không có fallback, bàn thờ **không** tiêu hao Orb).
4. Cấu hình khu vực đấu trường trong `plugins/MythicAssets/config.yml`:
   ```yaml
   wardrobe:
     arena-worlds:
       - "arena_*"
   ```

## 2. Quy trình tạo chủ đề mùa mới cho tác giả

1. Tạo pack mẫu khởi đầu:
   - `/ma author scaffold <ten_pack> EFFECT|BOSS|WARDROBE|COMPANION`
2. Chỉnh texture/model/effect/màu sắc trong `plugins/MythicAssets/packs/<ten_pack>/pack.yml`.
3. Kiểm tra và build thử (chưa ảnh hưởng người chơi):
   - `/ma validate`
   - `/ma conflicts`
   - `/ma build`
4. Xem trước diff và duyệt phát hành theo 4 nhóm (*Có thể áp dụng*, *Cần xem thử*, *Đang chặn phát hành*, *Chưa xác nhận*):
   - `/ma diff <buildMoi>`
   - `/ma author review <buildMoi>`
   - `/ma apply <buildMoi> --preview`
5. Nếu đổi ID emote/cosmetic nhưng muốn giữ nguyên quyền mở khóa của người chơi:
   - `/ma wardrobe audit`
   - `/ma wardrobe remap <emote|cosmetic> <idCu> <idMoi>`
6. Xem thử trực tiếp trước khi mở rộng cho toàn server:
   - `/ma effect preview <id> [reduced]`
   - `/ma boss preview <bossId> <attackId> [reduced]`
   - `/ma emote preview <emoteId>`
   - `/ma model preview <modelId> [animation]`
   - `/ma wardrobe loadout save lobby lobby` / `/ma wardrobe loadout apply lobby`

## 3. Hai quy trình phục hồi tách biệt

### A. Phục hồi Resource Pack & Registry (nhanh, không sửa world)
Áp dụng khi bản pack mới lỗi model, texture, sound hoặc xung đột giao diện:
1. Chạy `/ma rollback` — chuyển con trỏ `builds/current.json` nguyên tử về build hợp lệ gần nhất, nạp lại recipe/HUD/furniture/models và phát sóng lại gói HTTP nếu bật delivery.
2. Lưu ý: người chơi dùng client cài pack thủ công vẫn cần đổi lại ZIP tương ứng.
3. Kiểm tra `/ma status` và `/ma list builds` để xác nhận `activeBuild`.

### B. Phục hồi Dữ liệu Thế giới, Túi đồ & Bộ sưu tập cá nhân
Áp dụng khi gặp sự cố trong world, migration từ ItemsAdder hoặc chỉnh sửa nhầm dữ liệu người chơi:
1. **Dừng server an toàn** để tránh ghi đè dữ liệu.
2. **Sao lưu trước khi thao tác** thư mục:
   - `plugins/MythicAssets/data/boss-rewards.json` (lịch sử nhận thưởng boss idempotent)
   - `plugins/MythicAssets/data/wardrobe.json` (emote, cosmetic, loadout, audit log)
   - `plugins/MythicAssets/data/pets.json` (pet sở hữu, tên tùy chỉnh, biến thể, chế độ)
   - `plugins/MythicAssets/data/mounts.json` (thú cưỡi sở hữu, vị trí an toàn cuối cùng)
   - `plugins/MythicAssets/data/player-stats.json` (chỉ số RPG người chơi và điểm thân thiết pet `pet_bond`)
   - `plugins/MythicAssets/backups/import-<ns>-<timestamp>/` (bản sao tự động khi dùng `/ma import --overwrite`)
3. Khôi phục world từ bản snapshot sao lưu trước khi chạy `/ma migrate itemsadder --apply`, và khôi phục các file `data/*.json` tương ứng.
4. Khởi động server, chạy `/ma wardrobe audit` và `/ma status` để đối chiếu.

## 4. Kết quả nghiệm thu `v1.0.0` (Server sống Paper `26.3-278` vs Client đồ họa)

Xem chi tiết tại [verification-v1.0.0.md](verification-v1.0.0.md):

- [x] **P01**: Server sạch Paper `26.3-278` chỉ cài MythicAssets (`validate`, `conflicts`, `build`, `apply --preview`, `apply`, `list`, `model list/inspect`, `boss check`, `perf`).
- [x] **P02**: Đổi chủ đề `shadowmancer_full` → `shadowmancer_ice` (`ICE`), build/diff/review/apply, restart server — tự khôi phục đúng `activeBuild`.
- [x] **P03**: Làm hỏng `pack.zip` của build hiện hành — restart tự ghi cảnh báo và khôi phục bản hợp lệ trước đó.
- [x] **P04**: Hai lệnh `/ma build` đồng thời (khoá single-flight), `/ma reload`, `/ma rollback` và `onDisable` sạch `0` lỗi.
- [x] **P05**: HTTP delivery thật (`HEAD`/`GET` `200`, SHA-256 khớp, burst `429`), `sample-addon` bind `MythicAssetsApi`, nâng cấp trực tiếp từ `config.yml` `v0.4.1` + `wardrobe.json` `v0.9.0`.
- [ ] **G01**: Client vanilla nhận Orb & Shadow Staff (kiểm tra góc cầm tay, GUI icon, hiệu ứng `NORMAL` vs `REDUCED`).
- [ ] **G02**: Ghép BetterModel + MythicMobs chạy trọn nghi lễ `Shadow Altar` → `Shadow Knight` với 2 người chơi thật.
- [ ] **G03**: Phát âm thanh trực tiếp rồi qua kỹ năng để phân biệt lỗi tài nguyên và lỗi trigger.
- [ ] Đo hiệu năng tick `p95`/`p99`, RAM đỉnh và lưu lượng mạng khi 1, 10, 30 người cùng tung phép/mặc phụ kiện/gọi pet/cưỡi thú.
- [ ] Kiểm thử trên server thử tuyến `Duskfang` (dốc, nước, cầu hẹp, trần thấp, vùng cấm, thoát giữa chừng).
