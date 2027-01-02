# Feature Map — IA 4.0.11 ↔ MythicAssets

> Ánh xạ tính năng → class IA gốc (trong `reference/itemsadder-4.0.11/`) → class MythicAssets.
> Khi AI cần hiểu hành vi chuẩn, mở cột "IA class" trước.

## Pack Builder / Merge

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Build pack ZIP | `Pack/PackBuilder*` | `core/pack/PackBuilder` | ✅ 90% |
| Merge BetterModel | `...` | `core/pack/PackMerger` | ✅ |
| Validate model | `...` | `core/pack/Validator` | ✅ |
| Multi-version overlays | `...` | `core/model/PackOverlaySpec` + `DeterministicPackBuilder` | ✅ Sprint 7 |
| Atlas mix warning | IA 4.0.14+ | `core/validator/ModelValidator` (`W_MULTIPLE_ATLASES`) | ✅ Sprint 7 |
| Nén PNG/OGG (ffmpeg) | `...` | (chưa) | ❌ |

## Custom Items

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Item model + CMD | `Items/...` | `core/item/ItemDefinition` | ✅ 95% |
| Modern `graphics:` + stateful items + 2D icon | IA 4.0.13+ | `core/item/ItemModelJsonGenerator` | ✅ Sprint 5 |
| `template: true` / `variant_of:` inheritance | IA 4.0.12+ | `core/loader/PackLoader` | ✅ Sprint 5 |
| Modern components (`max_stack_size`, `tooltip_style`, `use_cooldown`, `fuel`, `jukebox_song`) | IA 4.0.12+ | `core/model/ItemComponentsSpec` + `PaperItemFactory` | ✅ Sprint 5 |
| Auto-updater (`MERGE`/`REPLACE`, durability, opt-out) | IA 4.0.12+ | `paper/item/ItemAutoUpdater` | ✅ Sprint 5 |
| PDC ID | `...` | `core/item/...` | ✅ |
| Equipment armor | `...` | `core/item/...` | ✅ |
| Behaviors + cooldown | `...` | `core/item/...` | ✅ |

## Blocks

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Đặt bằng item non-block | `...` | `paper/listener/BlockListener` | ✅ |
| Hardness + break | `...` | `core/block/BlockService` | ✅ |
| Tool/tier check | `Items/Block*` | `core/block/BlockLootCalculator` + `paper/world/CustomBlockManager` | ✅ Sprint 3 |
| Fortune/silk/drops[] | `Items/Block*` | `core/model/BlockDropSpec` + `core/block/BlockLootCalculator` | ✅ Sprint 3 |
| World rules, directional, toggle ON/OFF, `face_textures` | IA 4.x | `core/block/WorldRuleMatcher` + `CustomBlockManager` | ✅ Sprint 6 |
| Blockstate thật (`note_block`) | `...` | (chưa — out of scope) | ❌ |

## Furniture

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| ItemDisplay + Interaction | `...` | `paper/world/FurnitureManager` | ✅ |
| Rotate 8 hướng | `...` | `paper/world/FurnitureManager` | ✅ |
| Ngồi (seat) | `...` | `paper/world/FurnitureManager` | ✅ |
| Multi-block solid footprint (`solid_size`) | `...` | `paper/world/FurnitureManager` | ✅ Sprint 6 |
| `placeable_on`, `display_transformation`, `storage_rows`, `permission`, `actions` | IA 4.x | `FurniturePlacementSpec` + `FurnitureTransformSpec` + `FurnitureManager` | ✅ Sprint 6 |

## Font / Emoji

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Bitmap PUA | `Font/...` | `core/emoji/FontJsonGenerator` | ✅ |
| SpaceFont | `Font/...` | `core/emoji/SpaceFont` | ✅ |
| FontReplacer / Emoji chat | `FontImageWrapper` | `core/emoji/FontReplacer` + `paper/hud/EmojiChatListener` | ✅ Sprint 3 |
| Emoji sign/anvil/book/inv/scoreboard | `FontImageWrapper` | `paper/hud/ExtendedEmojiListener` | ✅ Sprint 3 |
| Custom `.ttf` | `...` | (chưa) | ❌ |

## Recipes / Loots / GUI

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| 10 loại recipe (7 cơ bản + `CAMPFIRE`, `ANVIL_REPAIR`, `BREWING`) | `Recipes/...` | `paper/recipe/RecipeManager` + `RecipeChoiceCompat` | ✅ Sprint 6 |
| Custom fuel burn ticks | `...` | `RecipeManager#onFurnaceBurn` | ✅ Sprint 6 |
| `/ma gui` browser (10 loại recipe preview) | `...` | `paper/gui/AssetBrowserGui` | ✅ Sprint 6 |
| Extended loots (vanilla blocks, mobs/MythicMobs, fishing) | `Loots/...` | `core/block/ExtendedLootEvaluator` + `paper/world/ExtendedLootListener` | ✅ Sprint 7 |

## Hooks

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| PlaceholderAPI | `PAPI/*` | `paper/hud/HudManager` (reflection) | ✅ |
| WorldGuard | `ProtectionPlugins` | `paper/hook/WorldGuardHook` (reflection) | ✅ Sprint 1 |
| GriefPrevention | `ProtectionPlugins` | `paper/hook/GriefPreventionHook` (reflection) | ✅ Sprint 1 |
| Towny | `ProtectionPlugins` | `paper/hook/TownyHook` (reflection) | ✅ Sprint 1 |
| BukkitFakeEvent fallback | — | `paper/hook/BukkitFakeEventHook` | ✅ Sprint 1 |
| MythicMobs | `MythicMobs/*` | `paper/hook/MythicMobsHook` (reflection) | ✅ Sprint 7 |
| BetterModel | `ModelEngine/*` | `core/zip/DeterministicPackBuilder` | ✅ |
| ItemsAdderBridge | `api/CustomStack`, `CustomBlock`, `CustomFurniture`, `FontImageWrapper` | `paper/bridge/ItemsAdderBridge` | ✅ Sprint 4 |
| ItemsAdderImporter | IA 4.x YAML configs | `core/importer/ItemsAdderImporter` + `docs/importer.md` | ✅ Sprint 4 & 7 |

## Delivery

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Embedded HTTP | `itemsadder/m/aee` | `paper/delivery/HttpPackServer` | ✅ |
| External host | `config.yml` | `paper/delivery/ExternalHostResolver` | ✅ Sprint 2 |
| Rate limit | `config.yml` | `paper/delivery/RateLimiter` | ✅ Sprint 2 |
| Kick on decline/fail | `config.yml` | `paper/delivery/PackDeliveryManager` | ✅ Sprint 2 |
| Pack lock | `config.yml` | `paper/delivery/PackLockService` + `HudManager` | ✅ Sprint 2 |
| Proxy mode & dedup window | `config.yml` | `paper/delivery/PackDeliveryManager` | ✅ Sprint 7 |

## Effects, Bosses, Emotes & Wardrobe (v0.7.0 – v0.9.0)

| Tính năng | Tham chiếu | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Custom Effects (`RING`/`TRAIL`/`IMPACT`, `NORMAL`/`REDUCED`) | IA Actions/Effects | `core/effect/EffectSamplePlanner` + `paper/effect/EffectManager` | ✅ v0.7.0 |
| Ritual & Boss Engine (telegraph hitbox parity, phase, `RewardLedger`) | BetterModel + MythicMobs | `core/boss/*` + `paper/boss/BossEncounterManager` | ✅ v0.8.0 (headless-verified) |
| BetterModel & MythicMobs soft hooks | BetterModel API, MythicBukkit | `paper/hook/BetterModelHook` + `paper/hook/MythicMobsHook` | ✅ v0.8.0 (reflection-only) |
| Emote & Cosmetics Wardrobe (giữ trang bị thật, tạm ẩn đấu trường) | IA Emotes/Cosmetics | `core/wardrobe/PlayerWardrobeStore` + `paper/wardrobe/WardrobeManager` | ✅ v0.9.0 (headless-verified) |
| Public API & Sample Addon | `ServicesManager` | `paper/api/MythicAssetsApi` + `examples/sample-addon/` | ✅ v0.9.0 |
| Wardrobe Loadouts & ID Remapping | `docs/KE-HOACH-CAI-TIEN.md` §10 | `PlayerWardrobeStore` + `WardrobeManager` (`/ma wardrobe loadout\|remap`) | ✅ v0.10.0 (headless-verified) |
| Custom Pets (`Void Raven`) | `docs/KE-HOACH-CAI-TIEN.md` §11 | `PetCollectionStore` + `PetManager` (`/ma pet`) | ✅ v0.10.0 (headless-verified) |
| Custom Mounts (`Duskfang`, safe dismount) | `docs/KE-HOACH-CAI-TIEN.md` §12 | `MountOwnershipStore` + `SafeDismountPlanner` + `MountManager` (`/ma mount`) | ✅ v0.10.0 (headless-verified) |
| Author Tools & Upgrade Review | `docs/KE-HOACH-CAI-TIEN.md` §14 | `PackScaffolder` + `UpgradeReadinessAnalyzer` (`/ma author`) | ✅ v0.10.0 |
| Effects v2 (`BEAM`/`AURA`/`FOOTPRINT`/`PORTAL`) | `docs/KE-HOACH-CAI-TIEN.md` §7 | `EffectDefinition` + `EffectSamplePlanner` | ✅ v0.11.0 |
| Partner / Duo Emotes | `docs/KE-HOACH-CAI-TIEN.md` §9 | `WardrobeManager` (`/ma emote invite\|accept\|decline`) | ✅ v0.11.0 |
| Theme / Palette Swapper | `docs/KE-HOACH-CAI-TIEN.md` §14 | `ThemePaletteSwapper` (`/ma author recolor`) | ✅ v0.11.0 |
| Chest Loot Tables (`CHEST`) | `LootGenerateEvent` | `LootTableDefinition` + `ExtendedLootListener` | ✅ v0.11.0 |
| Tick Telemetry & Adaptive LOD | `docs/KE-HOACH-CAI-TIEN.md` §15 | `TickMetricsTracker` + `EffectManager` (`/ma perf`) | ✅ v0.11.0 |
| Showcase Packs (`lantern_festival`, `sunset_raceway`, `standalone_automaton`) | `docs/KE-HOACH-CAI-TIEN.md` §14 | `fixtures/showcase_packs/*` | ✅ v1.0.0 |
| Standalone Blockbench `.bbmodel` Engine | `docs/KE-HOACH-CAI-TIEN.md` §13 | `core/bbmodel/*` + `paper/model/StandaloneModelEngine` (`/ma model`) | ✅ v1.0.0 |
| Player Stats & Pet Bond Progression | `docs/ROADMAP.md` Backlog / §11 | `core/stats/PlayerStatsStore` + `HudManager` (`{stat:<key>}`) + `PetManager` (`/ma stats`) | ✅ v1.0.0 |
| Direct-Upgrade Compatibility (`v0.4.1`/`v0.9.0` → `v1.0.0`) | `docs/runbook-upgrade-recovery.md` | `AssetRegistrySnapshot` + `PlayerWardrobeStore` + `tools/paper-e2e-verify.py` | ✅ v1.0.0 |
| Pack Metadata & Renderer Inheritance (`meta:`) | `docs/KE-HOACH-CAI-TIEN.md` §13–14 | `core/model/PackMeta` + `PackLoader` + `UpgradeReadinessAnalyzer` | ✅ v2.0.0 |
| Custom Entities (`DECORATIVE`/`NPC`/`MOB`/`DISGUISE`) & Props | `docs/KE-HOACH-CAI-TIEN.md` §8 | `EntityDefinition` + `PropStateMachine` + `MythicNpcInteractEvent` + `EntityManager` (`/ma entity`) | ✅ v2.0.0 |
| Standalone Engine v2 (visibility, emissive, cube rotation, anchors, emote rig, switch/revert) | `docs/KE-HOACH-CAI-TIEN.md` §13 | `BbModelCompiler` + `BbModelParser` + `BbAnimationEvaluator` + `BetterModelHook` + `StandaloneModelEngine` | ✅ v2.0.0 |
| Standalone Boss AI Fallback (no MythicMobs) | `docs/KE-HOACH-CAI-TIEN.md` §8 / §13 | `BossEncounterManager#tickStandaloneBossAi` | ✅ v2.0.0 |
| Effects v2 Complete (`UPGRADE`, `FLOATING_TEXT`, `CINEMATIC_CUE`, `compare`, `pause`, `replay`, `noshake`) | `docs/KE-HOACH-CAI-TIEN.md` §7 | `EffectDefinition` + `EffectSamplePlanner` + `EffectManager` | ✅ v2.0.0 |
| Wardrobe v2 (group pose, 6 favorites, timed grants, transfer, armor conflict, context loadout, rate/volume limits) | `docs/KE-HOACH-CAI-TIEN.md` §9–10 | `EmoteDefinition` + `CosmeticDefinition` + `PlayerWardrobeStore` + `WardrobeManager` | ✅ v2.0.0 |
| Pets v2 (`SLEEP`, bond milestones, lobby cap, emote reaction, waypoint ping, journal, hide others) | `docs/KE-HOACH-CAI-TIEN.md` §11 | `PetDefinition` + `PetCollectionStore` + `PetManager` | ✅ v2.0.0 |
| Mounts v2 (`LAND`/`CARRIAGE`/`SWIM`/`FLY`, multi-passenger 1..4, strict fly allowlist) | `docs/KE-HOACH-CAI-TIEN.md` §12 | `MountDefinition` + `MountManager` | ✅ v2.0.0 |
| Importer 4-Tier Classification & Partial-Release Coupling | `docs/KE-HOACH-CAI-TIEN.md` §14 | `ItemsAdderImporter` + `UpgradeReadinessAnalyzer#checkPartialReleaseCoupling` | ✅ v2.0.0 |
| Direct-Upgrade Compatibility (`v0.4.1`/`v0.9.0`/`v0.11.0`/`v1.0.0` → `v2.0.0`) | `docs/runbook-upgrade-recovery.md` | `V2FeaturesAndDirectUpgradeCoreTest` + `tools/paper-e2e-verify.py` | ✅ v2.0.0 |
| Importer Atomic Rollback, Draft Recolor, Emote Arbitration, Auto-tick & 1:2:4 Scale (`MA-01..09`) | `docs/issues-v2.0.0.md` | `ItemsAdderImporter`, `ThemePaletteSwapper`, `WardrobeManager`, `EntityManager`, `BossEncounterManager`, `BbModelCompiler` | ✅ v2.0.1 (`9fa6654`) |
| Animation Priority/Blend, Atomic `switchRenderer`, Cancellable NPC, Debounce & Leash (`E11..E18`) | `docs/KE-HOACH-CAI-TIEN-V2-V3.md` | `BbAnimationEvaluator`, `StandaloneModelEngine`, `BetterModelHook`, `MythicNpcInteractEvent`, `EntityManager` | ✅ v2.1 (`80e9e58`) |
| EffectPhase, HUD Fallback, Emote/Mount Exclusion & Last-Seat Lock (`G21..G28`) | `docs/KE-HOACH-CAI-TIEN-V2-V3.md` | `EffectManager`, `HudManager`, `WardrobeManager`, `MountManager`, `PackDeliveryManager` | ✅ v2.2 (`0efee14`) |
| Locale Dictionary, Alias Validation, `PackBuildCache`, URL Redaction & MSPT Split (`M31..M34`, `L31..L35`) | `docs/KE-HOACH-CAI-TIEN-V2-V3.md` | `ItemsAdderImporter`, `ItemsAdderIdMapper`, `PackBuildCache`, `TickMetricsTracker`, `PackDeliveryManager` | ✅ v2.3 (`58123ad`) |
| Draft Optimistic Lock, Remediation Issues, API Capabilities, VI/EN i18n & `/ma diag` (`C41..C46`) | `docs/KE-HOACH-CAI-TIEN-V2-V3.md` | `DraftLockStore`, `ValidationIssue`, `MythicAssetsApi`, `MessageCatalog`, `SupportBundleGenerator`, `MaCommand` | ✅ v2.4 (`ad3a5d7`) |
| Format Stability Contract, Sidecar Migration & Self-Hosted Pack Catalog (`V51..V52`) | `docs/KE-HOACH-CAI-TIEN-V2-V3.md` | `FormatCompatibilityMatrix`, `DataMigrationDryRunner`, `PackCatalogIndex`, `PackDependencyResolver`, `/ma catalog` | ✅ v3.0.0 |
| Hardening V3-01..V3-08 & MSPT `avg-only` (`I01..I05`) | `docs/KE-HOACH-CAI-TIEN-V3.1.md` | `ItemsAdderImporter`, `DataMigrationDryRunner`, `DraftLockStore`, `TickMetricsTracker`, `MessageCatalog` | ✅ v3.1.1 |
| `PoseCache` & `PerformanceBudgetGuard` | `docs/KE-HOACH-CAI-TIEN-V4.md` | `core/bbmodel/PoseCache`, `core/perf/PerformanceBudgetGuard`, `StandaloneModelEngine`, `EffectManager` | ✅ v3.2 (`243350e`) |
| Creator Editor GUI & Offline `.bbmodel` Validator | `docs/KE-HOACH-CAI-TIEN-V4.md` | `VisualEditorSession`, `BbModelExportValidator`, `CreatorEditorGui` (`/ma editor`, `/ma model audit`) | ✅ v3.3 (`909048a`) |
| IA HUD Migration Expansion & SDK v4 Discovery | `docs/KE-HOACH-CAI-TIEN-V4.md` | `ItemsAdderImporter#convertHuds`, `formatMigrationChecklist`, `MythicAssetsApi`, `SampleAddonPlugin` | ✅ v3.4 (`ee70780`) |
| Creator Studio & Signed Pack Catalog | `docs/KE-HOACH-CAI-TIEN-V4.md` | `CatalogBundleSigner`, `CreatorStudioPipeline`, `/ma studio` | ✅ v4.0.0 |
| Custom `.ttf`/`.otf` Font Packaging | `docs/KE-HOACH-CAI-TIEN-V4.1.0.md` | `TtfFontDefinition`, `TtfFontPackager`, `DeterministicPackBuilder` | ✅ v4.1.0 |
| Custom Crops (chunk PDC + `ItemDisplay`) | `docs/KE-HOACH-CAI-TIEN-V4.1.0.md` | `CropDefinition`, `CropGrowthEngine`, `CustomCropManager` | ✅ v4.1.0 |
| WorldGen Populators (`ORE`/`SURFACE`/`CAVE`/`TREE`) | `docs/KE-HOACH-CAI-TIEN-V4.1.0.md` | `WorldGenPopulatorDefinition`, `WorldGenPlanner`, `WorldGenManager`, `MythicWorldGenPopulator` | ✅ v4.1.0 |
| Creator Studio Hardening & API `4.1` | `docs/KE-HOACH-CAI-TIEN-V4.1.0.md` | `CreatorStudioPipeline#verifyArchive`, `MaCommand#handleStudio`, `SupportBundleGenerator`, `MythicAssetsApi` | ✅ v4.1.0 |
