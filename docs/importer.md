# ItemsAdder Importer & Bridge

MythicAssets cung cấp bộ chuyển đổi clean-room (`ItemsAdderImporter`) và cầu nối reflection-only (`ItemsAdderBridge`) giúp server đang dùng **ItemsAdder 4.x** chuyển sang MythicAssets an toàn mà **không** cần phụ thuộc hoặc shade file JAR thương mại (`target.jar`).

## Lệnh sử dụng

```text
/ma import itemsadder                                   # Dry-run preview từ plugins/ItemsAdder/ (kèm kiểm tra trùng namespace)
/ma import itemsadder --apply                           # Áp dụng import an toàn (hủy nếu thiếu file hoặc trùng namespace)
/ma import itemsadder --apply --overwrite               # Sao lưu pack cũ vào backups/ rồi thay thế
/ma import itemsadder --apply --strict                  # Hủy nếu còn bất kỳ trường nào chưa hỗ trợ tự động
/ma import itemsadder <path> --apply [--overwrite] [--strict]
```

- Quyền yêu cầu: `mythicassets.admin` (mặc định `op`).
- Java API: `ItemsAdderImporter.preview(iaRoot, out[, ImportOptions])`, `ItemsAdderImporter.apply(iaRoot, out[, ImportOptions])`, `ItemsAdderImporter.importAll(iaDir, maDir[, boolean overwriteExisting])`.
- An toàn dữ liệu (`v0.4.1+` / `v0.6.0+`):
  - **Pre-flight**: kiểm tra tồn tại của mọi file PNG/JSON/OGG ngay cả ở chế độ `preview` (`report.missingAssets()`).
  - **Atomic staging**: ghi và xác thực `PackLoader` trong `.import-staging-*` trước khi chạm vào `packs/`.
  - **Chống ghi đè ngầm**: báo `report.conflictingNamespaces()` và hủy nếu namespace đã tồn tại mà không truyền `--overwrite`; khi có `--overwrite`, tự động sao lưu pack cũ vào `plugins/MythicAssets/backups/import-<ns>-<timestamp>/`.
  - **Chế độ nghiêm ngặt (`--strict`)**: hủy không ghi file khi còn bất kỳ `unsupportedFields` nào.
  - **Bỏ qua item/recipe tắt (`enabled: false`)**: ghi vào `report.disabledItems()` kèm cảnh báo thay vì kích hoạt ngoài ý muốn.
  - **Hỗ trợ kép block & cooking**: nhận cả `specific_properties.block` lẫn `behaviours.block` (kiểm tra khóa con `placed_model`) và chuyển đổi `recipes.cooking.*` (`FURNACE`/`BLASTING`/`SMOKING`/`CAMPFIRE`).
- Summary log chuẩn:
  ```text
  Imported X items, Y blocks, Z furniture, W fonts
  ```

## Cấu trúc thư mục hỗ trợ (đủ 5 cấu trúc IA + legacy)

1. `contents/<namespace>/resourcepack/assets/<namespace>/...` *(chuẩn IA 3.3+ / 4.x)*
2. `contents/<namespace>/resourcepack/<namespace>/...`
3. `contents/<namespace>/assets/<namespace>/...`
4. `contents/<namespace>/<namespace>/...`
5. `contents/<namespace>/...` *(asset đặt trực tiếp trong thư mục namespace)*
6. **Legacy IA:** `data/items_packs/<namespace>/*.yml` (fallback asset trong `data/resource_pack/assets/<namespace>/...`).
7. Truyền thẳng thư mục chứa `<namespace>/configs/`: importer tự nhận diện thư mục con hợp lệ.

Tất cả ứng viên đường dẫn đều đi qua `PackLoader.resolveSafe(...)` để chống path traversal.

## Bảng ánh xạ cấu hình (IA 4.x → MythicAssets Schema v1)

### Items

| ItemsAdder (`items.<id>`) | MythicAssets (`items.<id>`) | Ghi chú |
| --- | --- | --- |
| `display_name` | `name` | Giữ nguyên MiniMessage / `&` / `:emoji:` |
| `lore` | `lore` | List string |
| `resource.material` | `material` | Viết hoa, mặc định `PAPER` |
| `resource.model_id` | `custom_model_data` | Số nguyên |
| `resource.generate: false` + `model_path` | `model: <ns>:<path>` | Copy `.json` vào `models/` |
| `resource.textures[0]` | `texture: <path>` | Tự bỏ tiền tố `textures/` và hậu tố `.png` |
| `durability.max_custom_durability` | `max_durability` | — |
| `durability.unbreakable` | `unbreakable` | Boolean |
| `template` / `variant_of` | `template` / `variant_of` | Giữ nguyên `namespace:` khi chuẩn hóa |
| `graphics` (`texture`, `model`, `icon`, `textures`, `models`, `parent`, `oversized_in_gui`, `hand_animation_on_swap`) | `graphics` | Hỗ trợ đầy đủ cú pháp IA 4.0.13+ |
| `max_stack_size` | `max_stack_size` | Clamp `1..99` |
| `auto_update` / `auto_update.enabled` | `auto_update` | Boolean |
| `fuel` / `fuel.burn_ticks` | `fuel_burn_ticks` | Số tick đốt trong lò |
| `enchants` (`NAME:LVL`) | `enchantments` | Map lowercase → int |
| `specific_properties.armor` | `equipment: { id, slot }` | Gắn với `armors_rendering` / `equipments` |

### Blocks (`specific_properties.block` & top-level `loots`)

| ItemsAdder | MythicAssets (`blocks.<id>`) | Ghi chú |
| --- | --- | --- |
| `hardness` | `hardness` | Double |
| `light_level` | `light_level` | Clamp `0..15` |
| `cancel_drop: true` | `drop_self: false` | — |
| `sound.place` / `sound.place.name` | `place_sound` | Hỗ trợ cả string lẫn object |
| `sound.break` / `sound.break.name` | `break_sound` | Hỗ trợ cả string lẫn object |
| `placed_model.type` | `base_block: BARRIER` | MythicAssets dùng display-backed block |
| `break_tools_whitelist` | `tool: { type, tier, cancel_break_wrong_tool: true }` | Suy luận tool chung & tier tối thiểu |
| `specific_properties.block.loots` hoặc `loots.blocks.<id>.items` | `drops[]` | Map `min_amount`/`max_amount`/`amount`/`chance` (tự chuẩn hóa `0..100` → `0.0..1.0`)/`ignore_fortune` → `fortune`/`silk_touch` |

### Furniture (`behaviours.furniture` & `behaviours.furniture_sit`)

| ItemsAdder | MythicAssets (`furniture.<id>`) | Ghi chú |
| --- | --- | --- |
| `solid` | `solid` | Boolean |
| `light_level` | `light_level` | Clamp `0..15` |
| `fixed_rotation` | `rotatable: !fixed_rotation` | Đảo ngược |
| `hitbox.length` / `width` | `hitbox_width` | `max(length, width)` |
| `hitbox.height` | `hitbox_height` | Double |
| `behaviours.furniture_sit` | `sittable: true` | Hỗ trợ cả map lẫn `true` |
| `place_sound` / `sound.place` | `place_sound` | — |
| `break_sound` / `sound.break` | `break_sound` | — |

### Fonts, Equipment, Sounds, Recipes

| ItemsAdder | MythicAssets | Ghi chú |
| --- | --- | --- |
| `font_images.<id>.path` | `font_images.<id>.texture` | Bỏ `textures/` và `.png` |
| `font_images.<id>.y_position` | `ascent` | Mặc định `7` |
| `font_images.<id>.scale_ratio` | `height` | Mặc định `8` |
| `font_images.<id>.symbol` | `symbol` | Tùy chọn |
| `armors_rendering` / `equipments` (`layer_1`/`layer_2`) | `equipment.<id>` (`humanoid`/`humanoid_leggings`) | Copy PNG |
| `sounds.<id>.path` | `sounds.<id>.files: [<path>]` | Copy `.ogg` |
| `recipes.crafting_table.*` | `recipes.*` (`SHAPED`/`SHAPELESS`) | Loại recipe khác được report unsupported |

## Xử lý cảnh báo & field chưa hỗ trợ

- Mọi section / field chưa ánh xạ tự động đều được liệt kê trong `report.unsupportedFields()` (không âm thầm bỏ qua).
- ID trùng giữa nhiều file YAML trong cùng namespace được ghi rõ trong `report.warnings()`.

## `ItemsAdderBridge` (Reflection-only)

`paper/src/main/java/dev/mythicassets/paper/bridge/ItemsAdderBridge.java` đọc dữ liệu ItemsAdder lúc runtime bằng reflection (không import cứng, không shade `dev/lone/` hoặc `itemsadder/`):

- `isAvailable()`
- `resolveItem(String namespacedId)` / `listKnownIds()` / `identifyItem(ItemStack)` (`CustomStack`)
- `isCustomBlockId(String namespacedId)` / `listKnownBlockIds()` / `identifyPlacedBlock(Block)` / `removePlacedBlock(Location)` (`CustomBlock`)
- `listKnownFurnitureIds()` / `identifySpawnedFurniture(Entity)` / `removeSpawnedFurniture(Entity)` (`CustomFurniture`)
- `resolveFontImageGlyph(String namespacedId)` / `listKnownFontImageIds()` (`FontImageWrapper`)

Khi server không cài ItemsAdder, mọi method đều trả `false`, `Optional.empty()`, hoặc `Set.of()`.

## Runtime Migration (`v0.5.0+`)

Sau khi import cấu hình tĩnh và kích hoạt build MythicAssets, quản trị viên có thể chuyển đổi dữ liệu ItemsAdder đang tồn tại trong game (túi đồ, rương/container, block, furniture) bằng `ItemsAdderRuntimeMigrator`:

```text
/ma migrate itemsadder inventory [player] [--apply]   # Quét túi đồ (mặc định tất cả người chơi online)
/ma migrate itemsadder world [worldName] [--apply]    # Quét container & furniture trong các chunk đã nạp
/ma migrate itemsadder all [--apply]                  # Quét cả người chơi online lẫn mọi world đã nạp
```

- **Mặc định dry-run**: không truyền `--apply` sẽ chỉ đếm, báo cáo ánh xạ và ID chưa ánh xạ mà không sửa dữ liệu.
- **Bảo toàn metadata**: khi áp dụng (`--apply`), giữ nguyên số lượng (`totalItemUnitsBefore == totalItemUnitsAfter`), độ bền (`Damageable`), enchantment và tên hiển thị người chơi đã đổi.
- **An toàn với ID chưa ánh xạ**: item/block/furniture không khớp được trong `AssetRegistrySnapshot` (qua alias, khớp chính xác lowercase, hoặc chuẩn hóa ký tự) sẽ được giữ nguyên và liệt kê trong `Unmapped IDs (left untouched)`.
- **Lưu ý chunk**: phạm vi `world` và `all` chỉ quét các chunk **đang được nạp** (loaded chunks) trên luồng chính; nên chạy thử dry-run trên bản sao thế giới trước khi áp dụng `--apply`.
