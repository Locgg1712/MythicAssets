# Báo cáo xác minh MythicAssets v2.0.0

Xem [các vấn đề đã tái hiện và ca cần kiểm tra trong game](issues-v2.0.0.md).

**Ngày kiểm chứng:** 2026-12-29  
**Phiên bản:** `2.0.0` (mốc cuối cùng của [`KE-HOACH-CAI-TIEN.md`](KE-HOACH-CAI-TIEN.md))  
**Môi trường server sống:** `paper-26.3-278.jar` (headless trên Ubuntu 24.04, Java 25)  
**Artifact chính:** `MythicAssets-2.0.0.jar` (`612` entries), `mythicassets-api-2.0.0.jar` (`76` entries), `sample-addon-0.1.0.jar`

---

## 1. Shift-Left Guard (so với baseline `v1.0.0`)

Lệnh: `python3 tools/refactor_guard.py compare .gradle/refactor-baseline-1.0.0.json` — **Exit `0`**

| Module | Quick | Passed | Optional skips | Lines (`v1.0.0` → `v2.0.0`) | Branches (`v1.0.0` → `v2.0.0`) | PIT killed |
|---|---:|---:|---:|---:|---:|---:|
| `core` | 100 | 118 | 0 | 86.43% → **86.96%** | 67.78% → **68.44%** | 127/136 (**93.38%**) |
| `paper` | 45 | 76 | 1 | 39.18% → **41.44%** | 30.24% → **32.16%** | 58/63 (**92.06%**) |

> Optional skip duy nhất ở `paper` là `LocalClasspathTest#localTargetJarIsLoadableWhenPresent` (cần JAR thương mại `local-libs/target.jar` không đưa vào Git).

> Kiểm tra bổ sung trên cùng mã nguồn với ItemsAdder 4.0.11 đã đạt 195/195 ca. Xem [MA-09 và giới hạn khi nhập dữ liệu](issues-v2.0.0.md) trước khi dùng `--overwrite`.

---

## 2. Ma trận 5 phiên bản Paper API & kiểm tra Shading JAR

| Phiên bản Paper API | Kết quả | `mythicassets-api-2.0.0.jar` | `MythicAssets-2.0.0.jar` | Thời gian |
|---|---|---|---|---:|
| `1.21.4-R0.1-SNAPSHOT` | PASS | 76 entries, 0 forbidden | 612 entries, 0 forbidden | 54s |
| `26.1.2.build.74-stable` | PASS | 76 entries, 0 forbidden | 612 entries, 0 forbidden | 49s |
| `26.2.build.135-stable` | PASS | 76 entries, 0 forbidden | 612 entries, 0 forbidden | 48s |
| `26.3.build.278-stable` (default) | PASS | 76 entries, 0 forbidden | 612 entries, 0 forbidden | 49s |
| `26.4.1.build.93-beta` | PASS | 76 entries, 0 forbidden | 612 entries, 0 forbidden | 49s |

- `examples/sample-addon` (`../../gradlew clean build --no-daemon`): **PASS** (17s)
- Audit shading `jar tf`:
  - `MythicAssets-2.0.0.jar`: **0** lớp cấm (`io/papermc/`, `org/bukkit/`, `dev/lone/`, `itemsadder/`, `com/google/gson/`)
  - `mythicassets-api-2.0.0.jar`: **0** lớp cấm (gồm cả `org/yaml/snakeyaml/`)

---

## 3. Kiểm thử sống Headless Paper `26.3-278` (`tools/paper-e2e-verify.py`)

Lệnh: `python3 tools/paper-e2e-verify.py` — **Exit `0`**

| Hạng mục | Trạng thái | Chi tiết thực đo |
|---|---|---|
| **P01** (Boot sạch + lệnh CLI) | PASS | Boot `27.8s`; `build=b-20261229-203459-315`; `Entities (3): lantern_festival:lantern_greeter, standalone_automaton:automaton_gate, standalone_automaton:automaton_morph`; `Models (1): standalone_automaton:guardian_golem`; `Boss shadowmancer_full:shadow_knight [READY_FALLBACK]` |
| **P02** (Đổi chủ đề + restart) | PASS | `shadowmancer_full` → `shadowmancer_ice` (`ICE`), apply `b-20261229-203502-515`, tự khôi phục đúng `activeBuild` sau restart |
| **P03** (Khôi phục build hỏng) | PASS | Làm hỏng `b-20261229-203502-515/pack.zip`; `BuildStore` tự quay về `b-20261229-203459-315` khi khởi động |
| **P04** (Single-flight & lifecycle) | PASS | Hai `/ma build` đồng thời, `/ma reload`, `/ma rollback`, `onDisable` sạch `0` exception |
| **P05** (HTTP + Addon + nâng cấp) | PASS | HTTP `HEAD`/`GET` `200`, `SHA-256=9f425d246805...`, burst `429` (`Retry-After=1`); `SampleAddon` bind (`items=11, effects=12, bosses=2, entities=3, emotes=3, cosmetics=3, pets=3, mounts=4, models=1, standaloneEngine=true, tickP95Ms=0.0, betterModel=false, mythicMobs=false`); nâng cấp trực tiếp từ `config.yml` `v0.4.1` + `wardrobe.json` `v0.9.0` + `pets.json`/`player-stats.json` `v1.0.0` khởi động sạch |

---

## 4. Kiểm thử đồ họa & trải nghiệm thực (để lại cho người dùng tự test sau)

Môi trường VM là headless nên **chưa chạy** các ca đồ họa client thật dưới đây:

- [ ] **G01 — Client vanilla nhận gói tài nguyên:** kiểm tra góc cầm tay `Shadow Staff` & `Orb`, icon GUI 2D, hiệu ứng `NORMAL` vs `REDUCED`, `FLOATING_TEXT`, `UPGRADE`, `CINEMATIC_CUE`, công tắc `/ma effect noshake`.
- [ ] **G02 — Nghi lễ Boss với 2 client thật:** ghép `BetterModel` + `MythicMobs` (và thử riêng chế độ standalone fallback không có `MythicMobs`), kiểm tra đồng bộ tín hiệu báo đòn (`ARC`/`CIRCLE`/`LINE`), vào muộn giữa trận và nhận thưởng 1 lần/người.
- [ ] **G03 — Kiểm tra âm thanh:** phát trực tiếp qua `/ma playsound` rồi qua kỹ năng/emote để phân biệt lỗi tài nguyên và lỗi trigger; kiểm tra mức âm lượng sảnh (`emotes.lobby-volume`).
- [ ] **Standalone `.bbmodel` v2 trực quan:** xem `standalone_automaton:guardian_golem` (góc xoay cube, kênh `visibility`, phát sáng `emissive`), thử `/ma model switch` và `/ma model revert` không để lại bóng chồng hình.
- [ ] **Custom Entity & Prop & Disguise:** bấm mở/đóng `automaton_gate`, tương tác NPC `lantern_greeter`, hóa thân `automaton_morph` và thử đánh nhau PvP / đổi world để kiểm tra hoàn nguyên ngoại hình.
- [ ] **Cosmetics & Emote 2 client:** kiểm tra cánh động `festival_wings` (xác nhận không cấp bay), xung đột mũ giáp khi mặc cosmetic `HEAD`, emote đôi và `group_pose` (`guild_photo`) với 2 người chơi (tay thường & tay nhỏ).
- [ ] **Pet & Mount trên địa hình thật:** gọi pet chế độ `SLEEP`/`SHOULDER`, ping waypoint, đi qua cổng/đổi world; cưỡi thú `CARRIAGE` với 2 người chơi (lên/xuống riêng, tài xế xuống trước), thử `FLY` ở thế giới được phép vs bị chặn, và đo `p95`/`p99` tick bằng `/ma perf` khi đông người.
