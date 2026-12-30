# Báo cáo xác minh MythicAssets v3.0.0

Ngày xác minh: **2026-12-30** · Môi trường: JDK 25, Gradle 9.2.1, Python 3.12, Paper `26.3-278` (headless Linux VM).
Mốc phát hành trước đã đẩy lên GitHub: tag [`v2.0.0`](https://github.com/Locgg1712/MythicAssets/releases/tag/v2.0.0) (Release workflow `52687021466` — **success**).

## 1. Shift-Left Guard (`refactor_guard.py compare .gradle/refactor-baseline-2.0.0.json`)

Kết quả: **PASS (exit 0)** — mọi chỉ số đều bằng hoặc cao hơn mốc `v2.0.0`.

| Module | Quick | Passed | Optional skips | Lines (`v2.0.0` → `v3.0.0`) | Branches (`v2.0.0` → `v3.0.0`) | PIT killed | JAR bytes |
|---|---:|---:|---:|---:|---:|---:|---:|
| `core` | 114 (từ 100) | 132 (từ 118) | 0 | 86.957% → **87.396%** (+0.439%) | 68.437% → **68.597%** (+0.160%) | **126/136 (92.65%)** | 426,257 → 488,084 (+61,827) |
| `paper` | 62 (từ 45) | 93 (từ 76) | 1 (`target.jar`) | 41.443% → **45.704%** (+4.261%) | 32.156% → **35.774%** (+3.618%) | **58/63 (92.06%)** | 1,128,091 → 1,210,403 (+82,312) |

*Lưu ý:* `Quick` nằm trong `Passed`. `Optional skips = 1` ở `paper` là `LocalClasspathTest::localTargetJarIsLoadableWhenPresent()` khi không đặt `local-libs/target.jar`.

## 2. Ma trận 5 phiên bản Paper API, `sample-addon` & kiểm tra shading JAR

| Kiểm tra | Kết quả | Chi tiết |
|---|---|---|
| Paper `1.21.4-R0.1-SNAPSHOT` (`clean check`) | ✅ PASS | Bytecode Java 21, 0 lỗi |
| Paper `26.1.2.build.74-stable` (`clean check`) | ✅ PASS | Bytecode Java 25, 0 lỗi |
| Paper `26.2.build.135-stable` (`clean check`) | ✅ PASS | Bytecode Java 25, 0 lỗi |
| Paper `26.3.build.278-stable` (`clean quickCheck check :paper:apiJar :paper:jar`) | ✅ PASS | Bản tham chiếu, 0 lỗi |
| Paper `26.4.1.build.93-beta` (`clean check`) | ✅ PASS | Bản beta, 0 lỗi |
| `examples/sample-addon` (`clean build`) | ✅ PASS | Build sạch với `mythicassets-api-3.0.0.jar` |
| Shading audit `MythicAssets-3.0.0.jar` | ✅ PASS | **651** entries, **0** forbidden (`io/papermc/`, `org/bukkit/`, `dev/lone/`, `itemsadder/`, `com/google/gson/`) |
| Shading audit `mythicassets-api-3.0.0.jar` | ✅ PASS | **76** entries, **0** forbidden (cộng thêm `org/yaml/snakeyaml/`) |

## 3. Kiểm thử sống headless Paper `26.3-278` (`tools/paper-e2e-verify.py`)

Kết quả: **PASS (exit 0)** — `paper-26.3-278.jar`, `MythicAssets-3.0.0.jar`, `sample-addon-0.1.0.jar`.

- **P01 (Khởi động sạch & lệnh cơ bản):** Boot trong `31.3s`; `build=b-20261230-060126-887`; `Entities (3): lantern_festival:lantern_greeter, standalone_automaton:automaton_gate, standalone_automaton:automaton_morph`; `Models (1): standalone_automaton:guardian_golem`; `Boss shadowmancer_full:shadow_knight [READY_FALLBACK]`; `/ma diag` và `/ma catalog list` chạy sạch 0 lỗi.
- **P02 (True `R01a` — Đổi màu bản nháp không gây trùng ID):** `ma author recolor shadowmancer_full shadowmancer_ice ICE` đổi 12 tệp (4 màu) vào `drafts/`; chạy ngay `ma build` khi `shadowmancer_full` vẫn nằm trong `packs/` thành công với 0 lỗi trùng ID; `ma author activate shadowmancer_ice` → build `b-20261230-060130-736` → `ma diff` → `ma author review` → `ma apply` → restart khôi phục đúng `activeBuild=b-20261230-060130-736`.
- **P03 (Phục hồi build hỏng):** Ghi đè `b-20261230-060130-736/pack.zip` bằng dữ liệu hỏng → restart tự động fallback về `b-20261230-060126-887` mà không có ngoại lệ nghiêm trọng.
- **P04 (Tranh chấp & vòng đời):** Gửi đồng thời 2 lệnh `/ma build` (single-flight), `/ma reload`, `/ma rollback`, và tắt server sạch với 0 exception.
- **P05 (HTTP, `SampleAddon` v3.0, nâng cấp trực tiếp & live `R09a`):**
  - HTTP `HEAD`/`GET` trả `200`, khớp SHA-256 (`9f425d246805...`), rate-limit burst trả `429` kèm `Retry-After=1`.
  - `SampleAddonPlugin` nạp thành công qua `ServicesManager`: `items=11, effects=12, bosses=2, entities=3, emotes=3, cosmetics=3, pets=3, mounts=4, models=1, standaloneEngine=true, apiVersion=3.0, capStandalone=true`.
  - Nâng cấp trực tiếp dữ liệu `v0.4.1`/`v0.9.0`/`v1.0.0`/`v2.0.0` → `v3.0.0` sạch.
  - **Live `R09a`:** Import nguồn ItemsAdder chỉ có `dictionary` cho namespace `_common` với `--apply --overwrite` đã bỏ qua an toàn và giữ nguyên `_common:ruby_block` trong `packs/_common/pack.yml`.

## 4. Hạng mục kiểm thử thực tế trên client Minecraft (dành cho người dùng tự test)

Vì môi trường VM không có GPU/client Minecraft đồ họa hay nhiều tài khoản thật, các kiểm thử dưới đây **chưa được chạy tự động** và cần bạn nghiệm thu thủ công trước khi mở server public:

- [ ] **`G01`–`G03` (Đồ họa cơ bản):** Kiểm tra model 3D Shadow Staff, giáp/item, HUD, emoji trên chat/sign/anvil/book/scoreboard và custom block/furniture bằng client vanilla (1.21.4 và 26.3).
- [ ] **`MA-08` (Đo thị giác tỉ lệ `1:2:4`):** Đặt 3 `standalone_automaton:guardian_golem` cạnh nhau ở mức scale `0.5×`, `1×`, `2×`; xác nhận chiều rộng đầu, khớp xương và vị trí ghế đạt tỉ lệ thị giác `1:2:4`.
- [ ] **`MA-06` & `MA-07` (Trong game):** Bấm cổng `automaton_gate` và chờ hết thời gian mở để xem hoạt ảnh `OPEN`/giữ/tự đóng; tắt MythicMobs, triệu hồi `shadow_knight` để xác nhận vùng cảnh báo telegraph, sát thương và dừng đòn sau khi boss chết.
- [ ] **Đa client thật (`2`–`4` người chơi):**
  - Emote đôi (`invite`/`accept`/`decline`), tư thế nhóm (`group_pose`) khi có người đổi world/ẩn emote.
  - Xe/thú cưỡi `1–4` ghế (tranh ghế cuối, tài xế xuống trước, hầm thấp, mép vực, qua ranh giới `FLY`).
  - Rương nội thất dùng chung (mở 2 client, chuyển đồ, phá tủ, restart).
  - Client từ chối resource pack → xác nhận HUD fallback về văn bản thuần dễ đọc.
  - Đo FPS client và MSPT server thật ở mức tải dự kiến (`L31`–`L34`).
- [ ] **Tương thích thực tế plugin bổ trợ (nếu dùng):** Chạy cùng BetterModel, MythicMobs, WorldGuard/GriefPrevention/Towny và bản ItemsAdder thật (`-PlocalLibsDir=...` cho `LocalClasspathTest`).
