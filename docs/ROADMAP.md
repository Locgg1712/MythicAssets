# Roadmap

> Sprint hiện tại: **Hoàn thành Sprint 1–4 (~90% production-ready)**
> Cập nhật lần cuối: `2026-12-29`

## Trạng thái tổng

- So với toàn bộ IA 4.0.11: **~60-65%**
- So với nhu cầu server production: **~90%**
- Mục tiêu: **~90% nhu cầu production** (không cố đuổi 100% IA)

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

## Sprint 5+ — Backlog (P2)

- [ ] WorldGen populators (ore, tree, cave, surface)
- [ ] Custom crops
- [ ] Custom liquids
- [ ] Loot tables: mob/chest/fishing
- [ ] Player stats (storage + API)
- [ ] Java scripting động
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
