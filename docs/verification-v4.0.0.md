# Báo cáo xác minh MythicAssets v4.0.0

Ngày: `2026-12-30`  
Môi trường: Remote Linux VM (headless), JDK 25 / Java 21 toolchain, Paper `26.3.build.278-stable` (`paper-26.3-278.jar`).  
Hợp đồng tương thích: `PLUGIN_VERSION = "4.0.0"`, `API_VERSION = "4.0"`, `SCHEMA_VERSION = 1`, `DATA_FORMAT_VERSION = 3`.

## 1. Chuỗi commit cục bộ trên `main` (chưa push / chưa gắn tag)

- `f746652` — `docs: plan MythicAssets v3.1.2 through v4.0.0 roadmap and verification` (lưu `.gradle/refactor-baseline-3.1.1.json`)
- `e1db3f3` — `feat(v3.1.2): add cache benchmark tests and live Paper E2E P06-P09 checks`
- `243350e` — `feat(v3.2): add PoseCache, PerformanceBudgetGuard, and 50-player showcase stress tests`
- `909048a` — `feat(v3.3): add Creator Editor GUI, VisualEditorSession, and offline BbModelExportValidator`
- `ee70780` — `feat(v3.4): expand IA HUD migration, migration checklist, and SDK v4 discovery APIs`
- `HEAD` — `feat: release v4.0.0 with Creator Studio, signed pack catalog, and P01-P09 live verification`

## 2. Kết quả kiểm thử tự động & `refactor_guard.py` (so với baseline `v3.1.1`)

Lệnh: `python3 tools/refactor_guard.py compare .gradle/refactor-baseline-3.1.1.json` → **PASS (`exit 0`)**

| Module | Quick | Passed | Optional skips | Lines (v3.1.1 → v4.0.0) | Branches (v3.1.1 → v4.0.0) | PIT killed |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `:core` | 130 | 157 | 0 | 87.585% → **87.881%** (+0.296%) | 69.226% → **69.622%** (+0.396%) | 127/136 (**93.382%**) |
| `:paper` | 75 | 106 | 1 (`target.jar`) | 47.210% → **47.826%** (+0.616%) | 37.835% → **38.200%** (+0.365%) | 58/63 (**92.063%**) |

- `core` `java_lines`: `17590 → 18657` (`+1067`), `jar_bytes`: `514926 → 550278` (`+35352`).
- `paper` `java_lines`: `16015 → 16554` (`+539`), `jar_bytes`: `1245331 → 1294267` (`+48936`).
- Tổng cộng: **263 test pass** (`157` core + `106` paper), **0 fail**, **1 skip tùy chọn** (`LocalClasspathTest#localTargetJarIsLoadableWhenPresent` cần `local-libs/target.jar`).

## 3. Ma trận 5 bản Paper API, `sample-addon` & Kiểm toán `jar tf`

| Phiên bản Paper API | Kết quả `:paper:apiJar :paper:jar` |
| --- | --- |
| `1.21.4-R0.1-SNAPSHOT` | PASS |
| `26.1.2.build.74-stable` | PASS |
| `26.2.build.135-stable` | PASS |
| `26.4.1.build.93-beta` | PASS |
| `26.3.build.278-stable` (mặc định cuối cùng) | PASS |

- `examples/sample-addon` (`../../gradlew clean build --no-daemon`): **PASS** (`sample-addon-0.1.0.jar`).
- Kiểm toán `jar tf`:
  - `paper/build/libs/MythicAssets-4.0.0.jar`: **676 entries**, **0 forbidden** (`io/papermc/`, `org/bukkit/`, `dev/lone/`, `itemsadder/`, `com/google/gson/`).
  - `paper/build/libs/mythicassets-api-4.0.0.jar`: **76 entries**, **0 forbidden** (gồm cả `org/yaml/snakeyaml/`).

### SHA-256 checksums

```text
7b702ae500815e8177faba26c9335da18be693838a7956f79934fde111cccc3e  core/build/libs/mythicassets-core-4.0.0.jar
ce32259e47de490ee0a3ad11918aa9718a77a0152b13de29e0671b874ebb427e  paper/build/libs/mythicassets-api-4.0.0.jar
888f8c0d24d737dd36103e43e92beefde706eb1c72019ce3d96d393338fd33a8  paper/build/libs/MythicAssets-4.0.0.jar
5b16a21d5287bdd619a73a04b19836de8abf6b39a988eeaeffeccc3fdf190f03  examples/sample-addon/build/libs/sample-addon-0.1.0.jar
```

## 4. Kiểm thử trực tiếp trên server Paper `26.3-278` (`tools/paper-e2e-verify.py`)

Kết quả: **ALL `P01–P09` PASS (`exit 0`)**

| Kịch bản | Trạng thái | Tóm tắt thực tế |
| --- | --- | --- |
| `P01` | PASS | Boot `27.4s`; build `b-20261230-211804-500`; `Entities (3)`, `Models (1): standalone_automaton:guardian_golem`, `BBModel audit standalone_automaton:guardian_golem: 0 lỗi, 0 cảnh báo`, `Creator Studio ready \| packsDir=packs \| packs=4 \| editorSessions=0 \| catalogEntries=0 \| signer=HmacSHA256`, `shadow_knight [READY_FALLBACK]`, `diag+catalog OK` |
| `P02` | PASS | True `R01a`: recolor → draft cô lập, `ma build` chạy ngay thành công, activate → build `b-20261230-211808-797`, giữ trạng thái sau restart |
| `P03` | PASS | Làm hỏng `b-20261230-211808-797/pack.zip`; `BuildStore` tự quay lại `b-20261230-211804-500` khi khởi động |
| `P04` | PASS | `/ma build` đồng thời (single-flight), `/ma reload`, `/ma rollback`, tắt server sạch với 0 exception |
| `P05` | PASS | HTTP HEAD/GET 200 (`SHA-256=9f425d246805...`), burst 429 (`Retry-After=1`), `SampleAddon` bind (`apiVersion=4.0, capStandalone=true, lang=vi, caps=7`), nâng cấp trực tiếp `v0.4.1/v0.9.0/v1.0.0/v2.0.0 -> v4.0.0` + live `R09a` OK |
| `P06` | PASS | `formatVersion: 4` khóa ghi khi boot, reload mở khóa an toàn và giữ nguyên `boss_kills=41` (`dataWriteLocked=false`) |
| `P07` | PASS | Chặn ghi đè ItemsAdder làm mất effect; `effects:demo:ring` được bảo toàn |
| `P08` | PASS | Cached builds đóng dấu `buildId` khác nhau (`b-20261230-211949-182`, `b-20261230-211949-530`, `clean=b-20261230-211949-730`) + apply/rollback OK |
| `P09` | PASS | Reload `en` OK, xử lý sạch `catalog.json` hỏng, không báo an toàn sai cho gói `unknown`, `perf`/MSPT OK |

## 5. Hạng mục CHƯA kiểm thử trên VM headless & Checklist kiểm thử thủ công trên client thật

> VM này chạy headless (không có GPU client Minecraft, không có 2+ người chơi thật kết nối đồng thời, và không chứa JAR thương mại `ItemsAdder` / `BetterModel` / `MythicMobs`). Các mục sau **chưa được xác minh tự động** và cần người dùng kiểm tra thủ công:

- [ ] **`G01` — Hiển thị item/model/armor/icon**: Tải pack từ server thật, kiểm tra `item_model`, icon 2D trong GUI `/ma gui`, độ sáng `emissive`, xoay bone của `standalone_automaton:guardian_golem` trên Minecraft 1.21.4+ và 26.3.
- [ ] **`G02` — Creator Editor GUI trong game**: Mở `/ma editor effect demo_fx` và `/ma editor model demo_model`, thử chỉnh màu, duration, hitbox, anchor, Undo, Reset, Save Draft và `/ma editor stopall`.
- [ ] **`G03` — VFX, Telegraph & LOD trực quan**: Kiểm tra `RING`/`ARC`/`LINE`, chế độ `NORMAL` vs `REDUCED`, `noshake`, và bảo toàn telegraph khi giảm tải ở khoảng cách xa.
- [ ] **Đa client (2+ người chơi thật)**:
  - [ ] Mở chung kho đồ nội thất, 1 người phá tủ khi người kia đang xem (chỉ drop 1 lần, không dup).
  - [ ] Emote đôi (`invite`/`accept`/`decline`) và `group pose`, kiểm tra ngắt đồng bộ khi 1 bên cưỡi mount hoặc di chuyển xa.
  - [ ] Mount nhiều người (`CARRIAGE`) và `FLY` trong thế giới allowlist, kiểm tra `SafeDismountPlanner` không thả vào lava/vực.
- [ ] **Plugin tích hợp thực tế**: Cài cùng `BetterModel`, `MythicMobs`, `ItemsAdder`, `WorldGuard`/`GriefPrevention`/`Towny` thật để kiểm chứng phản chiếu và `/ma model switch`/`revert`.
- [ ] **Đo tải người chơi thật**: Đo TPS/MSPT/FPS/VRAM thật trên server đông người và client có shader/GPU tầm trung.
