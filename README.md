# MythicAssets

Standalone **Paper 26.3 / JDK 25** custom-assets plugin providing deterministic resource pack building, strict validation, BetterModel/ZIP merging, atomic versioned rollbacks, custom items/armor/blocks/furniture/recipes/HUDs/emojis/sounds, embedded HTTP pack delivery, an in-game GUI browser, and an ItemsAdder dry-run migrator.

> Clean-room original Java 25 implementation. Zero hard dependencies on ItemsAdder, MythicMobs, BetterModel, or MythicExpansion.

## Feature Matrix (ItemsAdder Parity)

| Feature | MythicAssets |
|---|---|
| Custom 2D/3D items (`item_model` + optional CMD) | Yes (Paper 26.3 native `ItemMeta#setItemModel`) |
| PDC-only item identity (`mythicassets:item_id`) | Yes (rename-safe, texture-update-safe) |
| Custom durability, glow, dye, enchantments, attributes, food | Yes |
| Declarative item behaviors (`RIGHT_CLICK`, `LEFT_CLICK`, `EAT`, `HIT`) with cooldowns | Yes |
| Custom Armor (vanilla `equipment` JSON + `EquippableComponent`) | Yes (no core shaders required) |
| Font images / Emojis (deterministic PUA `U+E000..U+F7FF`, `:emoji:` chat/text) | Yes |
| Negative/positive pixel shift font (`SpaceFont` `U+F801..U+F82D`, `:space_<N>:`) | Yes |
| Custom HUDs (`ACTIONBAR` & Adventure `BossBar`, `{bar:...}` icon bars, rich placeholders + PlaceholderAPI soft-hook) | Yes |
| Custom Sounds (`sounds.json` merger preserving underscores + `/ma playsound`) | Yes |
| Custom Blocks (`ItemDisplay` + chunk PDC, non-block placement, Survival `BARRIER` hardness breaking, light levels, cancellable events) | Yes |
| Custom Furniture (`ItemDisplay` + `Interaction` hitbox, 8-way rotation, occupied-seat guard, orphan seat cleanup, cancellable events) | Yes |
| Custom Recipes (all 7 types, PDC-native `RecipeChoice.predicateChoice`, vanilla-recipe spoof protection) | Yes |
| In-game paginated Browser & full 7-type Recipe Preview GUI (`/ma gui`, left/right/shift-left click, Back) | Yes |
| Deterministic ZIP Builder (sorted entries, fixed timestamp, SHA-256/SHA-1) | Yes (`5,000` items in `~0.56s`) |
| Safe BetterModel/ZIP Merger (traversal, byte-limit, ratio, overlay, conflict guards) | Yes |
| Atomic Versioned Build Store + Rollback | Yes |
| Embedded JDK HTTP Pack Delivery + `HEAD` self-check + client status tracking | Yes |
| ItemsAdder Migrator (`/ma import itemsadder <path> [--apply]`) | Yes (dry-run preview + unsupported report) |
| Optional Reflection-Only ItemsAdder Soft-Bridge | Yes (never shades or commits commercial JARs) |

## Commands & Permissions

| Command | Permission (default) | Description |
|---|---|---|
| `/ma validate` | `mythicassets.validate` (`op`) | Validate all packs & imports without writing files |
| `/ma build` | `mythicassets.build` (`op`) | Async single-flight deterministic build |
| `/ma apply <build>` | `mythicassets.admin` (`op`) | Verify SHA-256, activate build, reload recipes/HUDs, broadcast HTTP pack |
| `/ma rollback` | `mythicassets.admin` (`op`) | Restore previous valid build and re-push pack |
| `/ma reload` | `mythicassets.admin` (`op`) | Reload `config.yml`, crafting rules, HTTP delivery, and active build in-place |
| `/ma list [category]` | `mythicassets.inspect` (`op`) | List `items`, `blocks`, `furniture`, `fonts`, `huds`, `sounds`, `recipes`, or `builds` |
| `/ma give <player> <id> [amount]` | `mythicassets.give` (`op`) | Grant item with full-inventory fit guard (no partial grants) |
| `/ma inspect` | `mythicassets.inspect` (`op`) | Inspect held item, or ray-trace looked-at custom furniture / block |
| `/ma gui [namespace]` | `mythicassets.gui` (`op`) | Open paginated asset browser / 7-type recipe preview |
| `/ma emoji [filter]` | `mythicassets.emoji` (`op`) | List assigned emoji glyphs |
| `/ma hud <list\|show\|hide> [id]` | `mythicassets.hud` (`op`) | Toggle ActionBar/BossBar HUDs |
| `/ma playsound <id> [player] [vol] [pitch]` | `mythicassets.playsound` (`op`) | Play custom sound event |
| `/ma repair [player]` | `mythicassets.admin` (`op`) | Repair held MythicAssets item |
| `/ma status` | `mythicassets.admin` (`op`) | Show active build, counts, HTTP health, client statuses, bridge status |
| `/ma import itemsadder <path> [--apply]` | `mythicassets.admin` (`op`) | Dry-run preview (default) or migrate ItemsAdder configs |

## Architecture

- `core/` — 100% Bukkit/Paper-free validation, YAML loader, deterministic ZIP builder, safe ZIP reader/merger, font/emoji/SpaceFont/HUD-bar engine, sound merger, atomic `BuildStore`, and ItemsAdder importer.
- `paper/` — Paper 26.3 runtime, public `MythicAssetsApi` (`ServicesManager`), cancellable `CustomBlock*`/`Furniture*` events, `MythicAssetsRegistryReloadEvent`, item factory, PDC-native recipes with vanilla-spoof guard, behaviors, custom blocks, furniture, HUDs (+ PlaceholderAPI soft-hook), emoji chat, 7-type GUI browser, embedded HTTP server, reflection-only ItemsAdder bridge, and `/ma` CLI.
- `fixtures/` — Minimal C01 fixture (`shadowmancer`) and full showcase fixture (`shadowmancer_full`).
- `docs/` — [Plan](docs/plan.md), [Schema v1](docs/schema.md), [Error Codes](docs/errors.md), [ItemsAdder Migration](docs/migration-itemsadder.md), [Release Checklist](docs/release.md).

## Build & Verify

```bash
./gradlew clean check --no-daemon
```

## Optional Local Classpath (`local-libs/`)

Commercial or local-only plugin JARs (e.g., `target.jar`) **must never be committed to Git or bundled into release JARs**. Any `*.jar` under `local-libs/` (gitignored) is automatically attached to `:paper`'s `compileOnly` and `testImplementation` classpaths:

```bash
./gradlew :paper:printLocalClasspath
./gradlew clean check -PlocalLibsDir=/path/to/jars
```

When `local-libs/` is absent (CI), the build and all non-local tests pass cleanly.
