# MythicAssets v4.1.0 · Backlog P2 & Gia cố Creator Studio / I/O

**Nền tảng:** `v4.0.2` (`5da6fb3`)  
**Hợp đồng tương thích:** `PLUGIN_VERSION = "4.1.0"`, `API_VERSION = "4.1"`, `SCHEMA_VERSION = 1`, `DATA_FORMAT_VERSION = 3`.

## Phạm vi hoàn thiện

1. **Custom `.ttf` / `.otf` Font Packaging (`ttf_fonts:`):**
   - Model `TtfFontDefinition`, engine thuần `TtfFontPackager` (kiểm tra magic bytes SFNT/TTC `0x00010000`/`OTTO`/`true`/`typ1`/`ttcf`, giới hạn 16 MiB, chặn path traversal và định dạng lạ).
   - Phát sinh tất định `assets/<ns>/font/<id>.json` + tệp nhị phân `assets/<ns>/font/<file>` (có tùy chọn `skip` và `default_fallback`).
2. **Custom Crops (`crops:`):**
   - Model `CropDefinition` + `CropStageSpec`, engine thuần `CropGrowthEngine` (đất trồng, ánh sáng, quy tắc world, tăng trưởng theo tick, bone meal, thu hoạch/trồng lại, fortune).
   - Runtime `CustomCropManager` lưu bằng chunk PDC (`ma_crops`), bảo vệ vùng qua `ProtectionService`, chuột phải trồng/bone meal/thu hoạch-trồng lại, phá block/đất dưới nhổ gốc an toàn, chặn piston & xử lý nổ không để mồ côi display, bộ đếm tick có ngân sách (`crops.max-checks-per-tick`).
3. **WorldGen Populators (`worldgen:`):**
   - Model `WorldGenPopulatorDefinition` (`ORE`, `SURFACE`, `CAVE`, `TREE`), planner tất định `WorldGenPlanner` giới hạn chặt trong ranh giới chunk `16x16` (chống race cross-chunk).
   - Runtime `WorldGenManager` + `MythicWorldGenPopulator` lập lịch vị trí trong `LimitedRegion` (không spawn entity ngoài luồng chính) và hiện thực hóa custom block khi `ChunkLoadEvent`.
4. **Gia cố Creator Studio & I/O:**
   - `CreatorStudioPipeline`: kiểm tra segment an toàn cho `packId` & `version` (chặn `../../evil`), kiểm tra containment trong `studio-dist`, ép khớp `entry.version()` với `manifest.version()` khi publish, bổ sung `verifyArchive(...)`.
   - `MaCommand#handleStudio`: chạy `audit`/`package` async (kèm `lifecycleEpoch` guard) khi server Bukkit đang hoạt động, fallback đồng bộ trong test headless; cấp quyền POSIX `rw-------` (`0600`) cho `studio-signing.key`.
   - `SupportBundleGenerator`: ẩn thêm các mẫu `studio-signing-key`/`signing_key`/`hmac_secret`/`secret_key`.
   - `ItemsAdderImporter`: mở rộng `ALL_REGISTRY_SECTIONS` bảo vệ `ttf_fonts`, `crops`, `worldgen` khỏi ghi đè làm mất ID.
   - `MythicAssetsApi` `4.1`: bổ sung `default` methods `listCropIds()`, `listWorldGenIds()`, `listTtfFontIds()`, `getCropAt(Block)`, `plantCustomCrop(Location, AssetId)` và capabilities `"crops"`, `"worldgen"`, `"ttf_fonts"`.
