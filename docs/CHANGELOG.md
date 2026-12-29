# Changelog

Format: `## YYYY-MM-DD — Sprint X`
Mỗi dòng: `- [feat/fix/refactor] (scope): mô tả ngắn`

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
