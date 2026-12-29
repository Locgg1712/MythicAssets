# Feature Map — IA 4.0.11 ↔ MythicAssets

> Ánh xạ tính năng → class IA gốc (trong `reference/itemsadder-4.0.11/`) → class MythicAssets.
> Khi AI cần hiểu hành vi chuẩn, mở cột "IA class" trước.

## Pack Builder / Merge

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Build pack ZIP | `Pack/PackBuilder*` | `core/pack/PackBuilder` | ✅ 90% |
| Merge BetterModel | `...` | `core/pack/PackMerger` | ✅ |
| Validate model | `...` | `core/pack/Validator` | ✅ |
| Multi-version overlays | `...` | (chưa) | ❌ |
| Nén PNG/OGG (ffmpeg) | `...` | (chưa) | ❌ |

## Custom Items

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Item model + CMD | `Items/...` | `core/item/ItemDefinition` | ✅ 85% |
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
| Blockstate thật (`note_block`) | `...` | (chưa) | ❌ |

## Furniture

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| ItemDisplay + Interaction | `...` | `paper/world/FurnitureManager` | ✅ |
| Rotate 8 hướng | `...` | `paper/world/FurnitureManager` | ✅ |
| Ngồi (seat) | `...` | `paper/world/FurnitureManager` | ✅ |
| Multi-block hitbox | `...` | (chưa) | ❌ |

## Font / Emoji

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Bitmap PUA | `Font/...` | `core/emoji/FontJsonGenerator` | ✅ |
| SpaceFont | `Font/...` | `core/emoji/SpaceFont` | ✅ |
| FontReplacer / Emoji chat | `FontImageWrapper` | `core/emoji/FontReplacer` + `paper/hud/EmojiChatListener` | ✅ Sprint 3 |
| Emoji sign/anvil/book/inv/scoreboard | `FontImageWrapper` | `paper/hud/ExtendedEmojiListener` | ✅ Sprint 3 |
| Custom `.ttf` | `...` | (chưa) | ❌ |

## Recipes / GUI

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| 7 loại recipe | `Recipes/...` | `paper/recipe/RecipeManager` + `RecipeChoiceCompat` | ✅ 85% |
| `/ma gui` browser | `...` | `paper/gui/AssetBrowserGui` | ✅ |
| Anvil repair tùy chỉnh | `...` | (chưa) | ❌ |

## Hooks

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| PlaceholderAPI | `PAPI/*` | `paper/hud/HudManager` (reflection) | ✅ |
| WorldGuard | `ProtectionPlugins` | `paper/hook/WorldGuardHook` (reflection) | ✅ Sprint 1 |
| GriefPrevention | `ProtectionPlugins` | `paper/hook/GriefPreventionHook` (reflection) | ✅ Sprint 1 |
| Towny | `ProtectionPlugins` | `paper/hook/TownyHook` (reflection) | ✅ Sprint 1 |
| BukkitFakeEvent fallback | — | `paper/hook/BukkitFakeEventHook` | ✅ Sprint 1 |
| MythicMobs | `MythicMobs/*` | (chưa) | ❌ |
| BetterModel | `ModelEngine/*` | `core/zip/DeterministicPackBuilder` | ✅ |
| ItemsAdderBridge | `api/CustomStack`, `CustomBlock`, `CustomFurniture`, `FontImageWrapper` | `paper/bridge/ItemsAdderBridge` | ✅ Sprint 4 |
| ItemsAdderImporter | IA 4.x YAML configs | `core/importer/ItemsAdderImporter` + `docs/importer.md` | ✅ Sprint 4 |

## Delivery

| Tính năng | IA class | MythicAssets | Trạng thái |
| --- | --- | --- | --- |
| Embedded HTTP | `itemsadder/m/aee` | `paper/delivery/HttpPackServer` | ✅ |
| External host | `config.yml` | `paper/delivery/ExternalHostResolver` | ✅ Sprint 2 |
| Rate limit | `config.yml` | `paper/delivery/RateLimiter` | ✅ Sprint 2 |
| Kick on decline/fail | `config.yml` | `paper/delivery/PackDeliveryManager` | ✅ Sprint 2 |
| Pack lock | `config.yml` | `paper/delivery/PackLockService` + `HudManager` | ✅ Sprint 2 |
