# Changelog

Format: `## YYYY-MM-DD — Sprint X`
Mỗi dòng: `- [feat/fix/refactor] (scope): mô tả ngắn`

## Chưa phát hành

- [test] (core, paper) Thêm `quickCheck`, JaCoCo, PIT và [công cụ so mốc trước và sau khi sửa](KIEM_THU_SHIFT_LEFT.md). Bổ sung các ca biên cho luật world, đồ rơi, hồi chiêu Shadow Staff, URL và giới hạn tải pack.
- [ci] Chạy bộ kiểm tra mở rộng trên Paper 26.3 và lưu báo cáo 14 ngày. Giữ kiểm tra JAR trên cả năm cấu hình.
- [docs] Bổ sung [đánh giá v0.5.0](review-v0.5.0.md), mẫu kiểm tra importer và [kế hoạch phát triển nội dung tùy biến](KE-HOACH-CAI-TIEN.md).

## 2026-12-29 — v0.5.0 (Benchmarks, Runtime Migration & Admin Diff/Conflict Tools)

- [bench] (core): bổ sung benchmark `BuildPerformanceBenchmarkTest#benchmarksUniqueModelsAndTexturesVsSharedTexture` (100/500/1000 item, median 3 lần chạy) và tài liệu [benchmarks.md](benchmarks.md)
- [feat] (migration): thêm `ItemsAdderIdMapper` (alias, khớp chính xác lowercase, chuẩn hóa đoạn ID), `MigrationReport` (đối chiếu tổng số unit item trước/sau, đếm container/block/furniture, báo ID chưa ánh xạ) và `ItemsAdderRuntimeMigrator` (chuyển túi đồ người chơi, rương/container, block đã đặt, furniture đã spawn; bảo toàn số lượng, độ bền, enchant và display name; mặc định dry-run)
- [feat] (bridge): mở rộng reflection-only `ItemsAdderBridge` thêm `identifyItem`, `identifyPlacedBlock`, `removePlacedBlock`, `identifySpawnedFurniture`, `removeSpawnedFurniture` (đã xác minh chữ ký với `local-libs/target.jar` qua `LocalClasspathTest`) và thêm `FurnitureManager#placeFurniture`
- [feat] (admin): thêm `BuildDiffCalculator` (diff item/block/furniture/font/HUD/sound/equipment/recipe/loot, cờ `triggersAutoUpdate`, cảnh báo breaking removal, diff từng entry ZIP theo SHA-256) và `PackConflictScanner` (phân loại xung đột ID, path/case, sound, font, `W_MULTIPLE_ATLASES`)
- [feat] (command): thêm `/ma diff <buildB>` / `/ma diff <buildA> <buildB>`, `/ma apply <build> --preview`, `/ma conflicts`, `/ma migrate itemsadder <inventory|world|all> [target] [--apply]`, cập nhật `plugin.yml` và tab completion
- [test] (core,paper): thêm `MigrationAndAdminToolsTest` và `RuntimeMigrationAndBridgeTest`, mở rộng `LocalClasspathTest`

## 2026-12-29 — v0.4.1 (Sprint 8 + Pack Delivery Hardening)

- [fix] (importer): pre-flight kiểm tra mọi file tài nguyên gốc ngay cả khi `preview` (không phụ thuộc thư mục `resourcepack/` tồn tại), staging + xác thực bằng `PackLoader` trước khi commit, bảo toàn pack cũ byte-for-byte khi thiếu asset hoặc trùng namespace, hỗ trợ `--overwrite` kèm sao lưu vào `backups/import-<ns>-<timestamp>` (`ItemsAdderImporter`, `MaCommand`, `PackLoader` bỏ qua thư mục `.staging*`)
- [fix] (store): kiểm tra chặt chẽ `AssetRegistrySnapshot.fromJson` (từ chối rỗng/sai cấu trúc/field lạ) và đối chiếu chéo `buildId`, `zipSha256`, `entryCount` giữa `manifest.json` và `registry.json` trong `BuildStore` kèm `lastLoadDiagnostics()` và fallback về build hợp lệ gần nhất (vẫn chấp nhận pack 0 item hợp lệ)
- [fix] (furniture): dùng chung `Inventory` sống theo UUID hitbox (`openStorages`), chặn ghi đè khi 2 người mở cùng lúc, khi phá tủ chỉ drop đúng 1 lần + `clear()` + đóng mọi viewer và bỏ qua `InventoryCloseEvent` trễ; thêm `flushAndCloseAllStorages()` khi `onDisable()`
- [fix] (items): tách `ItemDefinition.itemModelKey()` (`<ns>:<path>` → `items/*.json`) và `modelAssetKey()` (`models/*.json`) để sửa đường dẫn lệch của Shadow Staff trong `DeterministicPackBuilder` và `ItemModelJsonGenerator`
- [fix] (delivery): đọc ZIP & chạy HTTP HEAD ngoài luồng chính qua `PackDeliveryManager#publishAndBroadcastAsync` kèm generation guard bỏ kết quả trễ; thêm cache RAM LRU có giới hạn (`delivery.max-cache-mb`, mặc định `128 MB`) luôn giữ build đang hoạt động trong `HttpPackServer` và hiển thị trên `/ma status`
- [test] (core,paper): thêm test hồi quy trong `ItemsAdderImporterTest`, `ItemsAdderParityAndStoreTest`, `ShadowmancerFullFixtureTest`, `Sprint5To7PaperFeaturesTest`, `HttpPackServerTest`, `DeliveryHardeningTest`

## 2026-12-29 — v0.4.0 (Sprints 5–7)

### Sprint 5 — Modern 1.21.4+/26.x Items & Auto-Updater
- [feat] (items): thêm `ItemGraphicsSpec`, `ItemComponentsSpec`, `ItemModelJsonGenerator` (`bow`, `crossbow`, `shield`, `fishing_rod`, `trident`, 2D GUI `icon` `display_context`, `oversized_in_gui`, `hand_animation_on_swap: false`)
- [feat] (loader): hỗ trợ kế thừa hai lượt `template: true` / `variant_of:` (hỗ trợ cả `key` và `ns:key` + báo lỗi thiếu/vòng lặp) và modern components (`max_stack_size`, `tooltip_style`, `use_cooldown`, `use_cooldown_group`, `fuel_burn_ticks`, `jukebox_song`, `auto_update`)
- [feat] (updater): thêm `ItemAutoUpdater` (SHA-256 fingerprint PDC `item_hash`, `MERGE`/`REPLACE` enchantments, giữ độ bền, opt-out per-item & per-stack) và `PaperItemFactory#renameItem`

### Sprint 6 — Advanced Blocks, Furniture, Recipes & Admin Commands
- [feat] (block): thêm `WorldRuleMatcher` (exact/wildcard/`!negate`), `directional` yaw theo hướng người đặt, `toggle_block` ON/OFF khi chuột phải, và sinh block model `face_textures`
- [feat] (furniture): thêm `FurniturePlacementSpec` (`floor`/`walls`/`ceiling`), `FurnitureTransformSpec` (`transform`, `translation`, `rotation`, `auto_update_in_world` + refresh khi reload), multi-block solid barrier (`solid_size` tối đa `3x3x3`), `storage_rows` (PDC Base64), `permission`, `actions`
- [feat] (recipes): bổ sung `CAMPFIRE`, `ANVIL_REPAIR`, `BREWING`, `FurnaceBurnEvent` custom fuel burn ticks, và cập nhật `AssetBrowserGui`
- [feat] (command): thêm `/ma rename <name>`, `/ma item auto-update <true|false>`, `/ma furniture hitbox [radius]`, `/ma list loots`, mở rộng `/ma status`, và quyền `mythicassets.rename`

### Sprint 7 — Extended Loots, MythicMobs Hook, Overlays & Proxy Delivery
- [feat] (loots): thêm `LootTableDefinition`, `ExtendedLootEvaluator`, `ExtendedLootListener` (vanilla blocks, mobs/MythicMobs, fishing, `ignore_spawner`, `drop_only_first`, world/biome filters)
- [feat] (hooks): thêm reflection-only `MythicMobsHook` (zero hard dependency, zero shading)
- [feat] (pack): thêm `PackOverlaySpec` (first-party `overlays/` trong `pack.yml` → `pack.mcmeta`) và cảnh báo non-fatal `W_MULTIPLE_ATLASES` trong `ModelValidator`
- [feat] (delivery): thêm `delivery.proxy-mode` (bỏ qua auto-send on join/broadcast) và `delivery.proxy-dedup-seconds` trong `PackDeliveryManager`
- [feat] (importer): nâng cấp `ItemsAdderImporter` cho IA 4.0.13+ (`graphics:`, `template`/`variant_of`, `max_stack_size`, `auto_update`, `fuel`, `loots.mobs`, `loots.fishing`, vanilla `loots.blocks`)
- [test] (core,paper): thêm `Sprint5To7CoreFeaturesTest` và `Sprint5To7PaperFeaturesTest`

## 2026-12-29 — Sprint 4 (ItemsAdder Importer & Bridge)

- [feat] (importer): nâng cấp `ItemsAdderImporter` (`importAll`, `loots.blocks` → `drops[]`, `break_tools_whitelist` → `tool`, `furniture.hitbox`, `furniture_sit` → `sittable`, `fixed_rotation`, duplicate warning, fallback `data/resource_pack`)
- [feat] (command): `/ma import itemsadder [path] [--apply]` hỗ trợ mặc định `plugins/ItemsAdder` và log summary `Imported X items, Y blocks, Z furniture, W fonts`
- [feat] (bridge): mở rộng reflection-only `ItemsAdderBridge` thêm `CustomBlock`, `CustomFurniture`, `FontImageWrapper`
- [test] (importer): mở rộng `ItemsAdderImporterTest` (multi-file IA 4.0.11 + legacy layout) và `LocalClasspathTest`
- [docs] (importer): thêm `docs/importer.md`, tick Sprint 4 trong `ROADMAP.md`

## 2026-12-29 — Sprint 3 (Emoji Expansion & Block Tools)

- [feat] (emoji): thêm `FontReplacer` interface (`EmojiReplacer` implement) và `EmojiComponentReplacer` dùng chung
- [feat] (emoji): thêm `ExtendedEmojiListener` cho `SignChangeEvent`, `PrepareAnvilEvent`, `PlayerEditBookEvent`, `InventoryOpenEvent`, và `Scoreboard` `Objective.displayName` kèm config `emoji.*` & permission
- [feat] (block): thêm `BlockToolSpec`, `BlockDropSpec`, `BlockLootCalculator` (tool/tier check kèm `COPPER` 26.x, Fortune, Silk Touch, `drops[]` loot table) và tích hợp vào `PackLoader` + `CustomBlockManager`
- [test] (emoji,block): thêm `BlockLootAndEmojiTest`, `Sprint3EmojiAndBlockToolsTest`, cập nhật `PluginMetadataTest`
- [docs] (schema): cập nhật `docs/schema.md`, tick Sprint 3 trong `ROADMAP.md`

## 2026-12-29 — Sprint 2 (Delivery Hardening)

- [feat] (delivery): thêm `RateLimiter` token-bucket per-IP (10 req/s, HTTP `429` + `Retry-After: 1`)
- [feat] (delivery): thêm `ExternalHostResolver` (direct `.zip`, base URL, `{build}`/`{sha1}` template)
- [feat] (delivery): thêm `PackLockService` (chặn di chuyển vị trí, ẩn HUD/BossBar qua `HudManager`, timeout 30s, dọn khi quit)
- [feat] (delivery): thêm `kick-on-decline` / `kick-on-fail` và mở rộng `/ma status`
- [test] (delivery): thêm `DeliveryHardeningTest` (rate limit HTTP 429, external-host, 3+ trạng thái pack status, timeout)
- [docs] (delivery): thêm `docs/pack-delivery.md`, tick Sprint 2 trong `ROADMAP.md`

## 2026-12-29 — Sprint 1 (Protection Hooks)

- [feat] (hooks): thêm `ProtectionHook`, `ProtectionService`, `HookLoader`
- [feat] (hooks): thêm reflection-only `WorldGuardHook`, `GriefPreventionHook`, `TownyHook` và `BukkitFakeEventHook` fallback (có re-entrancy guard)
- [feat] (world): tích hợp kiểm tra bảo vệ vùng vào `CustomBlockManager` và `FurnitureManager`
- [feat] (compat): đa phiên bản Paper `1.21.4` + `26.1.2`–`26.4.1`, multi-era `pack.mcmeta`, `RecipeChoiceCompat`
- [test] (hooks): thêm `ProtectionHooksTest` và cập nhật `PluginMetadataTest`
- [docs] (roadmap): tích hợp `mythicassets-ai-kit`, hoàn tất Sprint 1

## 2026-12-28 — Sprint 0 (baseline)

- Baseline từ đánh giá 45% / 70-75% production
- Tạo bộ AI-kit: `CLAUDE.md`, `docs/`, `prompts/`
- Thêm `local-libs/target.jar` vào compileOnly/testImplementation classpath (gitignored)

<!--
Ví dụ ghi:

## 2025-01-15 — Sprint 1

- [feat] (hook): thêm ProtectionHook interface
- [feat] (hook): WorldGuardHook check canPlace/canBreak/canInteract
- [feat] (hook): BukkitFakeEventHook fallback
- [test] (hook): integration test đặt block trong vùng WG
- [docs] (roadmap): tick Sprint 1 tasks
-->
