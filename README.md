# MythicAssets

Standalone **Paper 26.1–26.4.1** (+ **1.21.4–1.21.11** backwards compatibility) custom-assets plugin providing deterministic resource pack building, strict validation, multi-era `pack.mcmeta` generation, BetterModel/ZIP merging, atomic versioned rollbacks, custom items/armor/blocks/furniture/recipes/HUDs/emojis/sounds, embedded HTTP pack delivery, an in-game GUI browser, and an ItemsAdder dry-run migrator.

> Clean-room original implementation (`:core` targets Java 21 bytecode; `:paper` targets Java 25 on Paper 26.x and Java 21 on Paper 1.21.4+). Zero hard dependencies on ItemsAdder, MythicMobs, BetterModel, or MythicExpansion.

## Releases & Libraries

Download pre-built plugin and library JARs from **[GitHub Releases](https://github.com/Locgg1712/MythicAssets/releases)**:

| Artifact | Purpose | Java Bytecode |
|---|---|---|
| `MythicAssets-<ver>-paper-26.x.jar` | Server plugin for **Paper 26.1.2 – 26.4.1** | Java 25 |
| `MythicAssets-<ver>-paper-1.21.4+.jar` | Server plugin for **Paper 1.21.4 – 1.21.11** | Java 21 |
| `mythicassets-api-<ver>.jar` | Lightweight `compileOnly` API (`MythicAssetsApi`, events, core models, `FontReplacer`, `SpaceFont`) | Java 21 |
| `mythicassets-core-<ver>.jar` | Pure Java 21 asset engine (YAML loader, `DeterministicPackBuilder`, `MinecraftPackFormats`, `ItemsAdderImporter`, `BlockLootCalculator`) | Java 21 |
| `SHA256SUMS.txt` | SHA-256 checksums for all release JARs | — |

### Using the Library in Another Plugin

Publish locally to `~/.m2/repository`:

```bash
./gradlew publishToMavenLocal -PpaperApiVersion=1.21.4-R0.1-SNAPSHOT --no-daemon
```

Then declare in your `build.gradle.kts`:

```kotlin
repositories {
    mavenLocal()
}

dependencies {
    compileOnly("dev.mythicassets:mythicassets-api:0.3.0")
    // or for pure pack-building/importing tools (no Bukkit/Paper dependency):
    implementation("dev.mythicassets:mythicassets-core:0.3.0")
}
```

Or drop `mythicassets-api-0.3.0.jar` directly into your project's `libs/` folder as `compileOnly(files("libs/mythicassets-api-0.3.0.jar"))`.

> Local-only / commercial JARs (e.g. `target.jar`) go in [`local-libs/`](local-libs/README.md) (gitignored — never committed or included in releases).

## Feature Matrix (ItemsAdder Parity)

| Feature | MythicAssets |
|---|---|
| Multi-version Paper support | Yes (`1.21.4`–`1.21.11`, `26.1.2`, `26.2`, `26.3`, `26.4.1`; `api-version: '1.21'`) |
| Multi-era `pack.mcmeta` (`min_format`/`max_format`) | Yes (default dual-era `46..104`, or `26.x`-only `84..104` via config) |
| Custom 2D/3D items (`item_model` + optional CMD) | Yes (Paper native `ItemMeta#setItemModel`) |
| PDC-only item identity (`mythicassets:item_id`) | Yes (rename-safe, texture-update-safe) |
| Custom durability, glow, dye, enchantments, attributes, food | Yes |
| Declarative item behaviors (`RIGHT_CLICK`, `LEFT_CLICK`, `EAT`, `HIT`) with cooldowns | Yes |
| Custom Armor (vanilla `equipment` JSON + `EquippableComponent`) | Yes (no core shaders required) |
| Font images / Emojis (deterministic PUA `U+E000..U+F7FF`, `:emoji:` chat/sign/anvil/book/inventory/scoreboard) | Yes (shared `FontReplacer` + `ExtendedEmojiListener`) |
| Negative/positive pixel shift font (`SpaceFont` `U+F801..U+F82D`, `:space_<N>:`) | Yes |
| Custom HUDs (`ACTIONBAR` & Adventure `BossBar`, `{bar:...}` icon bars, rich placeholders + PlaceholderAPI soft-hook) | Yes |
| Custom Sounds (`sounds.json` merger preserving underscores + `/ma playsound`) | Yes |
| Custom Blocks (`ItemDisplay` + chunk PDC, hardness, light, tool/tier check, Fortune, Silk Touch, `drops[]` loot tables) | Yes |
| Custom Furniture (`ItemDisplay` + `Interaction` hitbox, 8-way rotation, occupied-seat guard, orphan seat cleanup, cancellable events) | Yes |
| Custom Recipes (all 7 types, `RecipeChoiceCompat` using `predicateChoice` on 26.2+ & `ExactChoice` fallback on 1.21.4–26.1.2, vanilla-recipe spoof protection) | Yes |
| In-game paginated Browser & full 7-type Recipe Preview GUI (`/ma gui`, left/right/shift-left click, Back) | Yes |
| Deterministic ZIP Builder (sorted entries, fixed timestamp, SHA-256/SHA-1) | Yes (`5,000` items in `~0.56s`) |
| Safe BetterModel/ZIP Merger (traversal, byte-limit, ratio, overlay, conflict, format-drift guards) | Yes |
| Atomic Versioned Build Store + Rollback | Yes |
| Embedded JDK HTTP Pack Delivery + `HEAD` self-check + external-host + rate-limit + pack-lock + kick policies | Yes (see [pack-delivery.md](docs/pack-delivery.md)) |
| Soft-depend Protection Hooks (`WorldGuard`, `GriefPrevention`, `Towny`, fake-event fallback) | Yes (reflection-only, zero hard deps) |
| ItemsAdder 4.x Migrator (`/ma import itemsadder [path] [--apply]`) | Yes (items, blocks/tools/loots, furniture/sit, fonts, equipment, sounds, recipes — see [importer.md](docs/importer.md)) |
| Optional Reflection-Only ItemsAdder Soft-Bridge | Yes (`CustomStack`, `CustomBlock`, `CustomFurniture`, `FontImageWrapper`; never shades JARs) |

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
| `/ma status` | `mythicassets.admin` (`op`) | Show server MC version/tier, pack format range, `RecipeChoice` mode, active build, counts, HTTP health, client statuses, bridge status |
| `/ma import itemsadder [path] [--apply]` | `mythicassets.admin` (`op`) | Dry-run preview (default) or migrate ItemsAdder configs (defaults to `plugins/ItemsAdder`) |

## Architecture

- `core/` — 100% Bukkit/Paper-free (Java 21 bytecode) validation, `MinecraftPackFormats` (`1.21.4`–`26.4.1`), YAML loader, deterministic ZIP builder, safe ZIP reader/merger, font/emoji/`FontReplacer`/`SpaceFont`/HUD-bar engine, `BlockLootCalculator`, sound merger, atomic `BuildStore`, and `ItemsAdderImporter`.
- `paper/` — Multi-version Paper runtime (`1.21.4+` / `26.1`–`26.4.1`), `PaperRuntimeCompat`, `RecipeChoiceCompat`, public `MythicAssetsApi` (`ServicesManager`), cancellable `CustomBlock*`/`Furniture*` events, `MythicAssetsRegistryReloadEvent`, item factory, PDC-native recipes with vanilla-spoof guard, behaviors, custom blocks (tool/fortune/silk-touch/drops), furniture, protection hooks, HUDs (+ PlaceholderAPI soft-hook), extended emoji listeners (chat/sign/anvil/book/inventory/scoreboard), 7-type GUI browser, hardened embedded HTTP server, reflection-only ItemsAdder bridge, and `/ma` CLI.
- `fixtures/` — Minimal C01 fixture (`shadowmancer`) and full showcase fixture (`shadowmancer_full`).
- `docs/` — [Roadmap](docs/ROADMAP.md), [Schema v1](docs/schema.md), [Pack Delivery](docs/pack-delivery.md), [ItemsAdder Importer](docs/importer.md), [Error Codes](docs/errors.md), [ItemsAdder Migration](docs/migration-itemsadder.md), [Release Checklist](docs/release.md).

## Build & Verify

```bash
# Default (Paper 26.3.build.278-stable)
./gradlew clean check --no-daemon

# Test against specific Paper API versions
./gradlew clean check -PpaperApiVersion=1.21.4-R0.1-SNAPSHOT --no-daemon
./gradlew clean check -PpaperApiVersion=26.1.2.build.74-stable --no-daemon
./gradlew clean check -PpaperApiVersion=26.2.build.135-stable --no-daemon
./gradlew clean check -PpaperApiVersion=26.4.1.build.93-beta --no-daemon
```

## Optional Local Classpath (`local-libs/`)

Commercial or local-only plugin JARs (e.g., `target.jar`) **must never be committed to Git or bundled into release JARs**. Any `*.jar` under `local-libs/` (gitignored) is automatically attached to `:paper`'s `compileOnly` and `testImplementation` classpaths:

```bash
./gradlew :paper:printLocalClasspath
./gradlew clean check -PlocalLibsDir=/path/to/jars
```

When `local-libs/` is absent (CI), the build and all non-local tests pass cleanly.
