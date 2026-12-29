# Roadmap

> Sprint hiện tại: **Hoàn thành Sprint 1–7 (~95%+ modern production-ready, v0.4.0)**
> Cập nhật lần cuối: `2026-12-29`

## Trạng thái tổng

- So với toàn bộ IA 4.0.12–4.0.16+: **~75–80%**
- So với nhu cầu server production hiện đại (`1.21.4+` / `26.x`): **~95%+**
- Mục tiêu: **~95% nhu cầu production** (không cố đuổi 100% legacy IA)

## Sprint 1 — Protection Hooks (P0)

**Mục tiêu:** Custom Block & Furniture không đặt/phá được trong vùng bảo vệ.

- [x] `ProtectionHook` interface (`paper/hook/`)
  - DoD: `boolean canPlace(Player, Location, CustomBlockDefinition)`, `canBreak(...)`, `canInteract(...)`
- [x] `WorldGuardHook` (soft-depend, reflection-only)
  - DoD: server không cài WG vẫn load bình thường; có WG thì check `canPlace/canBreak/canInteract`
- [x] `GriefPreventionHook` (soft-depend, reflection-only)
- [x] `TownyHook` (soft-depend, reflection-only)
- [x] `BukkitFakeEventHook` fallback: dispatch fake `BlockPlaceEvent`/`BlockBreakEvent`/`PlayerInteractEvent` kèm re-entrancy guard
- [x] `HookLoader` + `ProtectionService` — load 3 hook + fallback, log số hook active, hỗ trợ reload/shutdown
- [x] Unit & listener integration tests: đặt block/furniture trong vùng protected → bị cancel + message (`ProtectionHooksTest`)
- [x] Cập nhật `CHANGELOG.md`, `FEATURE-MAP.md`

## Sprint 2 — Delivery Hardening (P0)

**Mục tiêu:** Pack delivery chắc chắn cho server public.

- [x] Config `external-host` (`ExternalHostResolver`: hỗ trợ direct `.zip`, base URL, template `{build}`/`{sha1}`)
- [x] Rate-limit HTTP per-IP (10 req/s, token-bucket `RateLimiter`, trả `429` + `Retry-After: 1`)
- [x] `kick-on-decline` config + listener (`handlePackStatus`)
- [x] `kick-on-fail` config + listener (`handlePackStatus`)
- [x] `pack-lock` (`PackLockService`): khi `ACCEPTED`/`DOWNLOADED` → chặn di chuyển vị trí, ẩn HUD/BossBar
- [x] Timeout pack-lock (config, mặc định 30s) + dọn dẹp khi `PlayerQuitEvent`
- [x] Test: `DeliveryHardeningTest` giả lập `ACCEPTED`/`DOWNLOADED`/`SUCCESSFULLY_LOADED`/`DECLINED`/`FAILED_DOWNLOAD`, rate-limit 11 request → HTTP 429, `external-host`
- [x] Docs: `docs/pack-delivery.md`

## Sprint 3 — Emoji mở rộng + Block tools (P1)

**Mục tiêu:** Emoji hiện ở mọi nơi; block dùng đúng tool/drop.

### Emoji

- [x] `SignChangeEvent` — replace emoji trong sign (`ExtendedEmojiListener`)
- [x] `PrepareAnvilEvent` — replace trong tên anvil (`ExtendedEmojiListener`)
- [x] `PlayerEditBookEvent` — replace trong book title & pages (`ExtendedEmojiListener`)
- [x] `InventoryOpenEvent` — replace trong title GUI (`ExtendedEmojiListener`)
- [x] `ScoreboardObjective.displayName` — replace (`ExtendedEmojiListener.replaceScoreboardObjectives`)
- [x] Tất cả dùng chung `FontReplacer.replace(String)` (`EmojiReplacer` + `EmojiComponentReplacer`)

### Block tools

- [x] Tool check: `cancel-break-wrong-tool` từ config + `BlockToolSpec`
- [x] Fortune: nhân drop theo level fortune (`1 + level * fortune-bonus-per-level`)
- [x] Silk touch: drop block item thay vì loot
- [x] Loot table riêng: đọc `drops[]` từ config (`BlockDropSpec` + `BlockLootCalculator`)
- [x] Test unit cho `FontReplacer` (5+ cases) (`BlockLootAndEmojiTest`)
- [x] Integration test: đặt block, đào đúng/sai tool, Fortune, Silk Touch (`Sprint3EmojiAndBlockToolsTest`)

## Sprint 4 — ItemsAdder Importer sâu (P1)

**Mục tiêu:** Người dùng IA chuyển sang MythicAssets mượt.

- [x] `ItemsAdderImporter` đọc `plugins/ItemsAdder/` → config MythicAssets (hỗ trợ cả `contents/<ns>` và `data/items_packs/<ns>`)
- [x] Đọc items + blocks (tool/drops/sounds/hardness/light) + furniture (hitbox/sit/rotation/sounds) + fonts + equipment + sounds + recipes
- [x] Log số item/block/furniture/font import được (`Imported X items, Y blocks, Z furniture, W fonts`)
- [x] Mở rộng `ItemsAdderBridge` (reflection-only: `CustomStack`, `CustomBlock`, `CustomFurniture`, `FontImageWrapper`) + kiểm chứng API `local-libs/target.jar` (`LocalClasspathTest`)
- [x] Docs: `docs/importer.md`

## Sprint 5 — Modern 1.21.4+/26.x Items & Auto-Updater (P1)

- [x] `ItemGraphicsSpec` + `ItemModelJsonGenerator` (`bow`, `crossbow`, `shield`, `fishing_rod`, `trident`, 2D GUI `icon`, `oversized_in_gui`, `hand_animation_on_swap`)
- [x] Kế thừa `template: true` / `variant_of:` hai lượt trong `PackLoader` (hỗ trợ `key` & `ns:key`, kiểm tra thiếu/vòng lặp)
- [x] `ItemComponentsSpec` (`max_stack_size`, `tooltip_style`, `use_cooldown`, `use_cooldown_group`, `fuel_burn_ticks`, `jukebox_song`, `auto_update`)
- [x] `ItemAutoUpdater` (SHA-256 fingerprint, `MERGE`/`REPLACE` enchantments, giữ độ bền, opt-out per-item/per-stack)

## Sprint 6 — Advanced Blocks, Furniture, Recipes & Admin Commands (P1)

- [x] `WorldRuleMatcher` (`enabled_worlds`/`disabled_worlds` với exact, wildcard, `!negate`) + directional yaw + `toggle_block` + `face_textures`
- [x] `FurniturePlacementSpec` (`floor`/`walls`/`ceiling`), `FurnitureTransformSpec` (`auto_update_in_world`), multi-block solid footprint (`solid_size`), `storage_rows` (PDC Base64), `permission`, `actions`
- [x] `CAMPFIRE`, `ANVIL_REPAIR`, `BREWING`, `FurnaceBurnEvent` custom fuel burn ticks + `AssetBrowserGui`
- [x] Lệnh `/ma rename`, `/ma item auto-update <true|false>`, `/ma furniture hitbox [radius]`, `/ma list loots`, mở rộng `/ma status`, quyền `mythicassets.rename`

## Sprint 7 — Extended Loots, MythicMobs Hook, Overlays & Proxy Delivery (P1)

- [x] `LootTableDefinition` + `ExtendedLootEvaluator` + `ExtendedLootListener` (vanilla blocks, mobs/MythicMobs, fishing, `ignore_spawner`, `drop_only_first`, world/biome filters)
- [x] `MythicMobsHook` (reflection-only soft-depend)
- [x] `PackOverlaySpec` (first-party `overlays/` → `pack.mcmeta`) + cảnh báo non-fatal `W_MULTIPLE_ATLASES`
- [x] `delivery.proxy-mode` + `delivery.proxy-dedup-seconds`
- [x] Nâng cấp `ItemsAdderImporter` cho IA 4.0.13+ (`graphics:`, `template`/`variant_of`, `fuel`, `loots.mobs`, `loots.fishing`, vanilla `loots.blocks`)

## Backlog (P2 — tùy chọn tương lai)

- [ ] WorldGen populators (ore, tree, cave, surface)
- [ ] Custom crops
- [ ] Custom liquids
- [ ] Chest loot tables
- [ ] Player stats (storage + API)
- [ ] Custom `.ttf` font packaging
- [ ] Text effects (shader rung/cầu vồng) — nếu cần

## Không làm (out of scope)

- Custom entities / mobs / emotes / disguise → giao cho `BetterModel`
- ProtocolLib support
- Folia support (chưa ưu tiên)
- Support 1.21.3 trở xuống

---

## Cách dùng file này

1. AI đọc phần "Sprint hiện tại" đầu phiên
2. AI lấy task đầu tiên chưa checkbox → chạy vòng 5 bước (xem `CLAUDE.md` mục 8)
3. Xong → tick checkbox, ghi `CHANGELOG.md`
4. Hết sprint → user review, chuyển sprint
