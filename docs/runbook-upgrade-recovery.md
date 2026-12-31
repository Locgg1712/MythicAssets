# Runbook: Cài đặt, Nâng cấp theo mùa và Phục hồi (MythicAssets v4.0.1)

> Tài liệu này tách biệt rõ hai quy trình khôi phục theo [`KE-HOACH-CAI-TIEN.md` §5](KE-HOACH-CAI-TIEN.md): **(A) Khôi phục resource pack/registry** và **(B) Phục hồi dữ liệu thế giới/túi đồ**. Không cam kết khôi phục tất cả bằng một nút duy nhất. Ở **v4.0.1**, plugin từ chối ghi nếu `data/format-meta.json` (hoặc từng mục `stores.<file>.formatVersion`) báo `formatVersion > 3` hoặc sai kiểu số nguyên (`REFUSE_WRITE_TOO_NEW`).

## 1. Cài đặt gói mẫu `shadowmancer_full` và kiểm tra sẵn sàng

1. Đặt `MythicAssets-4.0.1.jar` (biên dịch tương ứng Paper 26.x hoặc Paper 1.21.4–1.21.11) vào `plugins/`.
2. Chép `fixtures/packs/shadowmancer_full` (hoặc các gói `fixtures/showcase_packs/*`) vào `plugins/MythicAssets/packs/`.
3. Khởi động server và kiểm tra:
   - `/ma status` — xác nhận phiên bản MC, dải `packFormat`, số lượng `Items`, `Effects`, `Bosses`, `Entities`, `Emotes`, `Cosmetics`, `Pets`, `Mounts`, `Models`, trạng thái `MythicMobs Hook`, `BetterModel Hook`, `Standalone Model Engine`, `Tracked Stats Players`.
   - `/ma diag [bundle]` — xuất báo cáo chẩn đoán đã ẩn token, chữ ký, IP nội bộ, đường dẫn home và tên người chơi.
   - `/ma catalog <list|check|impact <pack>>` — kiểm tra danh mục pack tự lưu trữ, phụ thuộc vòng, xung đột namespace, renderer thiếu và tác động gỡ gói.
   - `/ma studio <status|audit <pack>|package <pack> [version]>` — kiểm tra Creator Studio, audit pack + `.bbmodel`, đóng gói xác định & ký `HmacSHA256`.
   - `/ma model audit <modelId>` — kiểm tra tương thích Blockbench `.bbmodel` ngoại tuyến (`BbModelExportValidator`).
   - `/ma validate` — xác nhận không có lỗi schema hay thiếu texture/model/effect/entity/item.
   - `/ma build` → `/ma apply <buildId> --preview` → `/ma apply <buildId>`.
   - `/ma boss check shadowmancer_full:shadow_knight` — xem trạng thái `READY`, `READY_FALLBACK`, hoặc `BLOCKED` (khi thiếu BetterModel/MythicMobs và không có fallback, bàn thờ **không** tiêu hao Orb).
   - `/ma entity list` — kiểm tra các entity trang trí, NPC, mob và disguise đã nạp.
4. Cấu hình khu vực đấu trường, giới hạn emote và pet trong `plugins/MythicAssets/config.yml`:
   ```yaml
   wardrobe:
     arena-worlds:
       - "arena_*"
   emotes:
     max-per-minute: 12
     lobby-volume: 0.7
   pets:
     max-visible-per-lobby: 20
   ```

## 2. Quy trình tạo chủ đề mùa mới cho tác giả

1. Tạo pack mẫu khởi đầu:
   - `/ma author scaffold <ten_pack> EFFECT|BOSS|WARDROBE|COMPANION`
2. Chỉnh texture/model/effect/màu sắc trong `plugins/MythicAssets/packs/<ten_pack>/pack.yml`.
3. Kiểm tra và build thử (chưa ảnh hưởng người chơi):
   - `/ma validate`
   - `/ma conflicts`
   - `/ma build`
4. Xem trước diff và duyệt phát hành theo 4 nhóm (*Có thể áp dụng*, *Cần xem thử*, *Đang chặn phát hành*, *Chưa xác nhận*), kèm kiểm tra coupling khi phát hành từng phần:
   - `/ma diff <buildMoi>`
   - `/ma author review <buildMoi>`
   - `/ma apply <buildMoi> --preview`
5. Nếu đổi ID emote/cosmetic nhưng muốn giữ nguyên quyền mở khóa của người chơi:
   - `/ma wardrobe audit`
   - `/ma wardrobe remap <emote|cosmetic> <idCu> <idMoi>`
6. Xem thử trực tiếp và thử chuyển đổi renderer trước khi mở rộng cho toàn server:
   - `/ma effect preview <id> [reduced]`, `/ma effect compare <idA> <idB>`, `/ma effect pause`, `/ma effect replay`
   - `/ma boss preview <bossId> <attackId> [reduced]`
   - `/ma emote preview <emoteId>`
   - `/ma model preview <modelId> [animation]`, `/ma model switch <modelId> <AUTO|BETTERMODEL|STANDALONE>`, `/ma model revert`
   - `/ma entity inspect` (xem role, renderer owner, hitbox, LOD tier)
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
   - `plugins/MythicAssets/data/wardrobe.json` (emote, cosmetic, thời hạn `TIMED`, loadout, favorite slots, audit log)
   - `plugins/MythicAssets/data/pets.json` (pet sở hữu, tên tùy chỉnh, biến thể, chế độ `SLEEP`/`FOLLOW`/`WAIT`/`SHOULDER`, mốc thân thiết)
   - `plugins/MythicAssets/data/mounts.json` (thú cưỡi sở hữu, vị trí an toàn cuối cùng)
   - `plugins/MythicAssets/data/player-stats.json` (chỉ số RPG người chơi và điểm thân thiết pet `pet_bond`)
   - `plugins/MythicAssets/backups/import-<ns>-<timestamp>/` (bản sao tự động khi dùng `/ma import --overwrite`)
3. Khôi phục world từ bản snapshot sao lưu trước khi chạy `/ma migrate itemsadder --apply`, và khôi phục các file `data/*.json` tương ứng.
4. Khởi động server, chạy `/ma wardrobe audit` và `/ma status` để đối chiếu.

## 4. Kết quả nghiệm thu `v2.0.0` (Server sống Paper `26.3-278` vs Client đồ họa)

Xem chi tiết tại [verification-v2.0.0.md](verification-v2.0.0.md) (và bản trước tại [verification-v1.0.0.md](verification-v1.0.0.md)):

- [x] **P01**: Server sạch Paper `26.3-278` cài MythicAssets (`validate`, `conflicts`, `build`, `apply --preview`, `apply`, `list` gồm `entities`/`models`, `entity list`, `model list/inspect`, `boss check`, `perf`).
- [x] **P02**: Đổi chủ đề `shadowmancer_full` → `shadowmancer_ice` (`ICE`), build/diff/review/apply, restart server — tự khôi phục đúng `activeBuild`.
- [x] **P03**: Làm hỏng `pack.zip` của build hiện hành — restart tự ghi cảnh báo và khôi phục bản hợp lệ trước đó.
- [x] **P04**: Hai lệnh `/ma build` đồng thời (khoá single-flight), `/ma reload`, `/ma rollback` và `onDisable` sạch `0` lỗi.
- [x] **P05**: HTTP delivery thật (`HEAD`/`GET` `200`, SHA-256 khớp, burst `429`), `sample-addon` bind `MythicAssetsApi` (gồm `entities=`), nâng cấp trực tiếp từ `config.yml` `v0.4.1` + `wardrobe.json` `v0.9.0` + `pets.json`/`stats.json` `v1.0.0`.
- [ ] **G01–G03 & kiểm thử đồ họa 2 client thật**: để lại cho người dùng tự kiểm tra trên client Minecraft thật (chi tiết trong [verification-v2.0.0.md](verification-v2.0.0.md)).
