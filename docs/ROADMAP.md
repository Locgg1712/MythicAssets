# Roadmap

## [v4.1.0 đã phát hành](KE-HOACH-CAI-TIEN-V4.1.0.md)

- [x] Backlog P2: **Custom `.ttf`/`.otf` Font Packaging** (`TtfFontDefinition`, `TtfFontPackager`, kiểm tra magic bytes SFNT/TTC & giới hạn 16 MiB).
- [x] Backlog P2: **Custom Crops** (`CropDefinition`, `CropGrowthEngine`, `CustomCropManager` lưu bằng chunk PDC, bảo vệ vùng, bone meal, growth ticker, thu hoạch/trồng lại, chặn piston/nổ).
- [x] Backlog P2: **WorldGen Populators** (`WorldGenPopulatorDefinition`, `WorldGenPlanner` tất định trong ranh giới chunk `16x16`, `WorldGenManager` + `MythicWorldGenPopulator` hiện thực hóa khi `ChunkLoadEvent`).
- [x] Gia cố Creator Studio & I/O: chặn traversal `packId`/`version`, ép khớp `entry.version()`, `verifyArchive(...)`, chạy async `audit`/`package` có `lifecycleEpoch` guard, quyền POSIX `0600` cho `studio-signing.key`, redact signing key trong `/ma diag`, API `4.1`.

## [v4.0.2 đã phát hành](KE-HOACH-CAI-TIEN-V4.0.2.md)

- [x] Tích hợp `info.dictionary-lang` (`409b1ac`), tách riêng `pt-br`/`pt_br` kèm cảnh báo (`IA-01`), và đối chiếu mẫu tổng hợp 999 giá trị / 9 ngôn ngữ.
- [x] Bảo vệ ghi đè đích (`filesToReplace` + giữ nguyên tệp sibling, từ chối mã xác nhận cũ cho cả bản dịch, khôi phục toàn bộ cây thư mục khi lỗi giữa chừng — `IA-02`) và tách số `read`/`planned`/`written`/`duplicates`/`skipped`, không lộ nội dung dịch, báo rõ lý do `minecraft_lang_overwrite` & HUD động (`IA-03`). Gỡ bỏ test tùy chọn `local-libs/target.jar` để chạy 0 skip. Xem [verification-v4.0.2.md](verification-v4.0.2.md).
- [x] Nâng phiên bản `4.0.2`, phát hành tag `v4.0.2` (bỏ cổng kiểm thử thủ công với gói ItemsAdder 4.0.11 thương mại).

## [v4.0.1 đã phát hành](KE-HOACH-CAI-TIEN-V4.0.1.md)

- [x] V4-01–03 · Bảo vệ bản nháp trước xung đột và lỗi ghi, mở lại đúng trạng thái.
- [x] V4-04–05 · Chặn đóng gói sai và tạo đè lên bản nháp.
- [x] V4-06–07 · Làm mới model và thống nhất quyết định gửi hạt.
- [ ] Nghiệm thu trên Paper với hai tài khoản và client thật trước khi triển khai rộng.

Mỗi kế hoạch chỉ xét một phiên bản kế tiếp. Bản vá tăng một đơn vị ở số cuối. Bản bổ sung tính năng tăng một đơn vị ở số giữa rồi đặt số cuối về 0.

## Các mốc đã triển khai

[Kế hoạch v3.1](KE-HOACH-CAI-TIEN-V3.1.md) tổng hợp tám vấn đề của v3.0.0, thứ tự sửa, kiểm thử tích hợp và điều kiện phát hành.

Xem [kế hoạch phát triển và kiểm thử v2.0.1–v3.0](KE-HOACH-CAI-TIEN-V2-V3.md) để theo dõi các mốc sau v2.0.0.

> **v0.5.0** bổ sung benchmark unique-model/texture vs shared-texture ([benchmarks.md](benchmarks.md)), engine migration runtime từ ItemsAdder (`/ma migrate itemsadder`), và công cụ quản trị diff/conflict/preview (`/ma diff`, `/ma apply <build> --preview`, `/ma conflicts`).
> **v0.4.1** đã hoàn thành toàn bộ Sprint 8 (bảo toàn dữ liệu import, khôi phục build, kho đồ nội thất dùng chung, sửa `itemModelKey` Shadow Staff) và mục phân phối pack async/cache có giới hạn của Sprint 9.
> Xem [đánh giá v0.4.0 và kết quả sửa lỗi](review-v0.4.0.md).

## Sprint 8 — Bảo toàn dữ liệu và hiển thị đúng model (v0.4.1)

Bắt đầu với ca import thiếu texture trong `ItemsAdderImporterTest`. Mỗi mục bên dưới có cách kiểm tra và tiêu chí nghiệm thu riêng.

- [x] **P0** [Import ItemsAdder](review-v0.4.0.md#import-itemsadder) — báo file thiếu ngay khi xem trước và giữ nguyên pack cũ nếu import thất bại (`--overwrite` sao lưu trước khi thay thế).
- [x] **P0** [Khôi phục build](review-v0.4.0.md#buildstore) — bỏ qua build có registry hỏng/rỗng/lệch `buildId` và nạp bản hợp lệ gần nhất (vẫn cho phép pack 0 item hợp lệ).
- [x] **P0** [Kho đồ nội thất](review-v0.4.0.md#furniture-storage) — dùng chung inventory sống theo UUID tủ, chỉ xóa cache khi người cuối cùng đóng, khi phá chỉ drop đúng 1 lần và đóng viewer an toàn (đã có test headless; vẫn khuyến nghị kiểm tra thêm với 2 client thật trên server).
- [x] **P1** [Model 3D](review-v0.4.0.md#shadow-staff) — đối chiếu `item_model` (`itemModelKey` → `items/*.json` → `modelAssetKey` → `models/*.json`) với ZIP (đã có test `ShadowmancerFullFixtureTest`; vẫn cần nghiệm thu thị giác trên client vanilla).

## Sprint 9 — Kiểm thử, benchmark & công cụ vận hành (v0.5.0)

- [x] **P1** [Phân phối pack](review-v0.4.0.md#pack-delivery) — đọc ZIP và HTTP HEAD ngoài luồng chính, bỏ qua kết quả cũ khi đổi build/rollback, giới hạn RAM cache (`delivery.max-cache-mb`, mặc định `128 MB`) và giữ build đang hoạt động.
- [x] Chạy [P01–P05](plan.md#6-kiểm-thử-sớm-và-bảo-vệ-khi-tối-ưu-code) trên Paper `26.3-278` sống (xem [verification-v1.0.0.md](verification-v1.0.0.md)); `G01–G03` vẫn cần client Minecraft đồ họa thật.
- [x] Đo thời gian build, mức sử dụng RAM (heap delta) với pack có nhiều model/texture riêng so sánh với mẫu dùng chung texture — xem [benchmarks.md](benchmarks.md). *(Thời gian chiếm luồng chính vẫn cần đo trực tiếp trên server Paper sống.)*

## Sau v0.5.0

- [x] Thêm [kiểm thử sớm](KIEM_THU_SHIFT_LEFT.md) cho core và Paper, đo độ phủ, chạy PIT trên năm lớp và so sánh trước khi rút gọn code.
- [x] Đối chiếu và xử lý toàn bộ các rủi ro chuyển pack và chuyển dữ liệu trong [đánh giá v0.5.0](review-v0.5.0.md) (`0.5.1` + `0.6.0`, đã xác minh bằng `ItemsAdderImportProbe` 12/12 ca và test hồi quy).

[Kế hoạch sản phẩm và nội dung tùy biến](KE-HOACH-CAI-TIEN.md) trình bày hướng thử nghiệm hiệu ứng, entity, emote và các giai đoạn sau 1.0.

## Hướng phát triển tiếp theo

Các mốc dưới đây phản ánh trạng thái hiện tại ở **v2.0.0** — mốc cuối cùng trong [`KE-HOACH-CAI-TIEN.md`](KE-HOACH-CAI-TIEN.md). Toàn bộ tính năng từ v0.5.0 đến v2.0.0 (Standalone Blockbench `.bbmodel` v2, Custom Entities/NPC/Prop/Disguise, Standalone Boss AI, Effects v2, Wardrobe/Emotes/Pets/Mounts v2, ItemsAdder 4-tier classification, partial-release coupling checks và tương thích nâng cấp trực tiếp từ `v0.4.1`/`v0.9.0`/`v0.11.0`/`v1.0.0`) đều hoàn tất và qua kiểm thử tự động + headless Paper `26.3-278`; phần nghiệm thu đồ họa thủ công `G01–G03` và trải nghiệm 2 client thật được giữ lại để người dùng tự test sau.

| Phiên bản | Mục tiêu | Trạng thái / Cách đánh giá |
| --- | --- | --- |
| 0.5.0 | Benchmark, migration runtime & công cụ quản trị | **Đã phát hành (headless-verified):** `ItemsAdderIdMapper`, `MigrationReport`, `ItemsAdderRuntimeMigrator`, `BuildDiffCalculator`, `PackConflictScanner`. |
| 0.5.1 | Bảo toàn dữ liệu migration & admin async | **Đã tích hợp trong v0.7.0 (headless-verified):** quét block trong `migrateChunk`, pre-validate trước khi xóa, kiểm chứng đặt mới + rollback IA khi lỗi, idempotency, báo cáo phạm vi/chunk/thất bại, `BatchWorldMigration` theo budget ms/tick, `blocks.max-displays-per-chunk`, `/ma diff` & `--preview` bất đồng bộ kèm cảnh báo đổi build. |
| 0.6.0 | Hoàn thiện ItemsAdder importer | **Đã tích hợp trong v0.7.0 (headless-verified):** hỗ trợ cả 5 cấu trúc thư mục asset, cú pháp kép `specific_properties.block` & `behaviours.block` (kèm kiểm tra `placed_model`), bỏ qua `enabled: false` có cảnh báo & `disabledItems`, `recipes.cooking.*` (`FURNACE`/`BLASTING`/`SMOKING`/`CAMPFIRE`), `--strict` và `migration.aliases`. Đạt 12/12 ca `ItemsAdderImportProbe`. |
| 0.7.0 | Custom Effects Engine & Shadow Staff templates | **Đã phát hành (headless-verified):** `EffectDefinition` (`RING`/`TRAIL`/`IMPACT`), `EffectSamplePlanner`, `EffectManager` (`NORMAL`/`REDUCED`, lọc audience, hủy task khi ngắt/quit, deduplicate timer hồi chiêu), 3 hiệu ứng mẫu trên `shadowmancer_full`, `/ma effect <list\|preview\|quality\|stop>`, `/ma list effects`, thông báo ActionBar hồi chiêu im âm thanh. *(Cần nghiệm thu hình ảnh & đo p95/p99 tick trên server Paper thật.)* |
| 0.8.0 | Boss & nghi lễ Shadowmancer | **Đã phát hành trong v0.9.0 (headless-verified):** `BossDefinition`, `TelegraphGeometry` (`ARC`/`CIRCLE`/`LINE`, khớp vùng hiển thị & hitbox cả chế độ `REDUCED`), `BossEncounterStateMachine`, `RewardLedger` lưu JSON idempotent, `BetterModelHook` & `MythicMobsHook` mở rộng (reflection-only), `BossEncounterManager`, mẫu `shadow_knight` trên `shadowmancer_full`, `/ma boss`. *(Cần kiểm thử trực tiếp với BetterModel/MythicMobs và 2 client thật.)* |
| 0.9.0 | Emote, tủ đồ & ổn định API | **Đã phát hành (headless-verified):** `EmoteDefinition`, `CosmeticDefinition`, `PlayerWardrobeStore`, `WardrobeManager`, mẫu `shadow_bow` & `shadow_crown`, `/ma emote`, `/ma wardrobe`, mở rộng `MythicAssetsApi`, plugin mẫu `examples/sample-addon/`. *(Cần kiểm thử thực tế trên server Paper + BetterModel.)* |
| 0.10.0 | Loadouts, Pets, Mounts, Author Tools & Runbook | **Đã phát hành (headless-verified):** `WardrobeLoadout` + `remapCosmeticId`/`remapEmoteId`, `PetDefinition` + `PetCollectionStore` + `PetManager` (`void_raven`), `MountDefinition` + `MountOwnershipStore` + `SafeDismountPlanner` + `MountManager` (`duskfang`), `PackScaffolder` (4 mẫu build được ngay), `UpgradeReadinessAnalyzer` (`/ma author review`), [runbook nâng cấp/phục hồi](runbook-upgrade-recovery.md). *(Cần nghiệm thu địa hình thú cưỡi, pet và server sống.)* |
| 0.11.0 | Effects v2, Emote đôi, Theme Swapper, Chest Loot, Telemetry & Showcase Packs | **Đã tích hợp (headless-verified):** `BEAM`/`AURA`/`FOOTPRINT`/`PORTAL` (`EffectSamplePlanner`), emote đôi (`invite`/`accept`/`decline`, hủy đồng bộ), `CHEST` loot (`LootGenerateEvent`), `ThemePaletteSwapper` (`/ma author recolor`), `TickMetricsTracker` + adaptive LOD (`FULL`/`REDUCED_FAR`/`COMBAT_ONLY`, `/ma perf`), 2 bộ mẫu `fixtures/showcase_packs/lantern_festival` & `sunset_raceway`. *(Cần nghiệm thu thực tế trên server Paper sống.)* |
| 1.0.0 | Phát hành ổn định + Standalone `.bbmodel` Engine + Player Stats | **Đã hoàn tất & xác minh trên Paper `26.3-278` sống:** `BbModelParser`/`BbModelCompiler`/`BbAnimationEvaluator`/`StandaloneModelEngine` (`/ma model`, fallback trong `BetterModelHook`, gói `standalone_automaton`), `PlayerStatsStore` (`data/player-stats.json`, `{stat:<key>}`, `petBondLevel`, `/ma stats`), tương thích nâng cấp trực tiếp từ `v0.4.1`/`v0.9.0`, qua Shift-Left PIT guard, ma trận 5 Paper API, `sample-addon`, và `P01–P05` ([verification-v1.0.0.md](verification-v1.0.0.md)). |
| 2.0.0 | Standalone Engine v2, Custom Entities/NPC/Disguise, Effects/Wardrobe/Pets/Mounts v2, Importer 4-tier & Partial-Release Guard | **Đã phát hành tag `v2.0.0` (headless-verified):** Release workflow `52687021466` thành công. |
| 2.0.1 | Sửa MA-01 → MA-09 & hồi quy R01–R09 | **Hoàn tất (`9fa6654`):** importer atomic rollback & partial-overwrite guard, draft-isolated recolor, partner/group emote arbitration, auto-tick prop & boss AI, single-apply `1:2:4` display scale. |
| 2.1 | Engine model & entity cứng cáp (E11–E18) | **Hoàn tất (`80e9e58`):** compiler warnings, animation priority + shortest-path blend + `ONCE` restore, atomic `switchRenderer`, cancellable NPC interact, prop debounce, mob leash & cap. |
| 2.2 | Tích hợp gameplay & HUD fallback (G21–G28) | **Hoàn tất (`0efee14`):** `EffectPhase`, HUD priority/dirty-cache/plain-text fallback, emote-vs-mount mutual exclusion, chặn chuyển nhượng timed cosmetic hết hạn, khóa tranh ghế cuối. |
| 2.3 | Chuyển đổi, cache pack, redaction & độ bền (M31–M34, L31–L35) | **Hoàn tất (`58123ad`):** locale `dictionary` → `translations/<locale>.yml`, cảnh báo xung đột `minecraft_lang_overwrite`, `validateAliases()`, `PackBuildCache`, size report, URL redaction, tách MSPT vs render & test 100 chu kỳ. |
| 2.4 | Công cụ tác giả, SDK, VI/EN & `/ma diag` (C41–C46) | **Hoàn tất (`ad3a5d7`):** `DraftLockStore`, `ValidationIssue.withRemediation`, API capability & thread-safety defaults, `MessageCatalog` (VI/EN), `SupportBundleGenerator` & `/ma diag [bundle]`. |
| 3.0.0 | Hợp đồng tương thích, Pack Catalog & xác minh toàn phần (V51–V52) | **Hoàn tất & đã xác minh (headless + live Paper `26.3-278`):** `FormatCompatibilityMatrix`, `DataMigrationDryRunner`, `PackCatalogIndex`, `PackDependencyResolver`, `/ma catalog`, nâng cấp trực tiếp `v0.4.1`–`v2.0.1` → `v3.0.0`, xem [verification-v3.0.0.md](verification-v3.0.0.md). *(Nghiệm thu đồ họa & đa client thật để lại cho người dùng.)* |
| 3.1.0 | Sửa lỗi V3-01..V3-08 & tích hợp Paper I01..I05 | **Hoàn tất (headless-verified):** Chặn mất ID 17 nhóm + `planFingerprint`, khóa ghi fail-closed cả 5 kho từ boot, đồng nhất pack `schema: 1` / API `3.1`, validate cây pack ứng viên khi activate/restore draft, dọn `.tmp` đúng phạm vi, catalog validation + phụ thuộc gián tiếp, bounded LRU cache (tắt mặc định) đóng dấu lại `buildId`, xuất `translations-import/`, i18n VI/EN + `/ma diag` 20 trường + MSPT source thật. *(Server/client thật `P01–P10`, `G01–G03` chưa chạy trong CI headless.)* |
| 3.1.1 | Vá 4 lỗ hổng đánh giá độc lập `v3.1.0` & MSPT `I05` | **Hoàn tất (headless-verified + review ZIP):** Reload cả 5 kho trước khi mở khóa ghi, strict int + per-store `formatVersion`, bắt buộc `--confirm` & băm toàn bộ tệp đích (gồm PNG), commit nguyên tử + rollback cho `translations-import/` + chặn ghi đè thiếu `--overwrite`, và chế độ MSPT `avg-only` không bịa `p95`/`p99`. *(Server/client thật `P06–P10` chưa chạy trong CI headless.)* |
| 3.1.2 | Cache Benchmark & Live Paper E2E `P06–P09` | **Hoàn tất (`e1db3f3`, live Paper `26.3-278`):** `V312CacheBenchmarkAndDraftCoreTest` (`B01` 100/500 item + drift `DraftLockStore`) và mở rộng `paper-e2e-verify.py` xác minh trực tiếp `P01–P09`. |
| 3.2 | `PoseCache` & `PerformanceBudgetGuard` | **Hoàn tất (`243350e`):** Bounded LRU `PoseCache` (512 mục) trong `StandaloneModelEngine`, `PerformanceBudgetGuard` bảo toàn telegraph trong `EffectManager`, stress test 50 rig. |
| 3.3 | Creator Editor GUI & Offline `.bbmodel` Validator | **Hoàn tất (`909048a`):** `VisualEditorSession`, `CreatorEditorGui` (`/ma editor`), `BbModelExportValidator` (`/ma model audit`). |
| 3.4 | IA HUD Migration Expansion & SDK v4 Discovery | **Hoàn tất (`ee70780`):** `convertHuds` bảo thủ + `formatMigrationChecklist`, default discovery APIs trên `MythicAssetsApi`, `SampleAddon` lắng nghe `MythicNpcInteractEvent`. |
| 4.0.0 | Creator Studio, Signed Pack Catalog & Ecosystem SDK v4 | **[Đã phát hành](https://github.com/Locgg1712/MythicAssets/releases/tag/v4.0.0)** `CatalogBundleSigner` (`HmacSHA256`), `CreatorStudioPipeline`, `/ma studio <status\|audit\|package>`, API `4.0` (giữ `schema: 1`, `dataFormat: 3`), xem [verification-v4.0.0.md](verification-v4.0.0.md). *(Nghiệm thu đồ họa client thật để lại cho người dùng.)* |

## Trạng thái v0.4.0

Các ước tính trước đây về độ phủ tính năng (~75–80% ItemsAdder và ~95% nhu cầu server hiện đại) dùng để định hướng phạm vi. Đánh giá độ ổn định dựa trên [các ca kiểm thử thực tế](review-v0.4.0.md) và [checklist phát hành](release.md).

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

- [x] WorldGen populators (ore, tree, cave, surface) — hoàn tất ở `v4.1.0`
- [x] Custom crops — hoàn tất ở `v4.1.0`
- [ ] Custom liquids
- [x] Chest loot tables
- [x] Player stats (storage + API)
- [x] Custom `.ttf` font packaging — hoàn tất ở `v4.1.0`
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
