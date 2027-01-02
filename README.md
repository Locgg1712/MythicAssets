# MythicAssets

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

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
    compileOnly("dev.mythicassets:mythicassets-api:4.1.0")
    // or for pure pack-building/importing tools (no Bukkit/Paper dependency):
    implementation("dev.mythicassets:mythicassets-core:4.1.0")
}
```

Or drop `mythicassets-api-4.1.0.jar` directly into your project's `libs/` folder as `compileOnly(files("libs/mythicassets-api-4.1.0.jar"))`. See [`examples/sample-addon/`](examples/sample-addon/) for a minimal consumer plugin using `ServicesManager`, `MythicAssetsRegistryReloadEvent`, and `MythicNpcInteractEvent`.

> Local-only / commercial JARs (e.g. `target.jar`) go in [`local-libs/`](local-libs/README.md) (gitignored — never committed or included in releases).

## Feature Matrix (ItemsAdder Parity)

| Feature | MythicAssets |
|---|---|
| Multi-version Paper support | Yes (`1.21.4`–`1.21.11`, `26.1.2`, `26.2`, `26.3`, `26.4.1`; `api-version: '1.21'`) |
| Multi-era `pack.mcmeta` (`min_format`/`max_format`) + first-party `overlays/` | Yes (default dual-era `46..104`, or `26.x`-only `84..104` via config) |
| Custom 2D/3D items (`item_model`, optional CMD, IA 4.0.13+ `graphics:`, stateful Bow/Crossbow/Shield/FishingRod/Trident, 2D GUI `icon`, `oversized_in_gui`) | Yes (Paper native `ItemMeta#setItemModel` + `ItemModelJsonGenerator`) |
| Template inheritance (`template: true` / `variant_of:`) & item auto-updater (`MERGE`/`REPLACE`, durability, opt-out) | Yes |
| Modern components (`max_stack_size`, `tooltip_style`, `use_cooldown`, `jukebox_song`, `fuel_burn_ticks`) | Yes |
| PDC-only item identity (`mythicassets:item_id` + SHA-256 `item_hash`) | Yes (rename-safe, texture-update-safe) |
| Custom durability, glow, dye, enchantments, attributes, food | Yes |
| Declarative item behaviors (`RIGHT_CLICK`, `LEFT_CLICK`, `EAT`, `HIT`) with quiet-sound cooldown ActionBar & deduplicated ready timers | Yes |
| Reusable Custom Effects (`RING`, `TRAIL`, `IMPACT`, `BEAM`, `AURA`, `FOOTPRINT`, `PORTAL`, `UPGRADE`, `FLOATING_TEXT`, `CINEMATIC_CUE`, `#RRGGBB` dust, per-player `NORMAL`/`REDUCED`, `noshake`, `compare`/`pause`/`replay`, adaptive LOD) | Yes (`EffectDefinition`, `EffectSamplePlanner`, `EffectManager`, `TickMetricsTracker`, `/ma effect`, `/ma perf`) |
| Ritual & Boss Encounters (`Shadow Altar` + `Shadow Knight`, `ARC`/`CIRCLE`/`LINE` telegraph hitbox parity, phases, `RewardLedger`, fallback mob + standalone boss AI) | Yes (`BossEncounterManager`, `/ma boss`, headless-verified) |
| Custom Entities (`DECORATIVE`, `NPC`, `MOB`, `DISGUISE`, `PropStateMachine`, `MythicNpcInteractEvent`, safe disguise restore, hitbox wireframe & LOD inspector) | Yes (`EntityDefinition`, `EntityManager`, `/ma entity`, headless-verified) |
| Solo, Partner & Group Pose Emotes + Cosmetics Wardrobe (9 slots, 6 favorites, `PERMANENT`/`TRIAL`/`TIMED` grants, transfer, armor-conflict preview, context loadouts, lobby rate/volume limits, animated wings never grant flight) | Yes (`PlayerWardrobeStore`, `WardrobeManager`, `/ma emote`, `/ma wardrobe`, headless-verified) |
| Decorative Companion Pets (`Void Raven`, 1 active pet/owner, `FOLLOW`/`WAIT`/`SHOULDER`/`SLEEP`, rename, variants, bond milestones, emote reaction, waypoint ping, lobby cap, hide others, journal, stealth-safe) | Yes (`PetCollectionStore`, `PetManager`, `/ma pet`, headless-verified) |
| Mounts (`LAND`, `CARRIAGE` multi-passenger 1..4, `SWIM`, strict allowlisted `FLY`, spawn clearance, height ceiling, zone rules, safe dismount avoiding hazards, zero orphan seats) | Yes (`MountOwnershipStore`, `SafeDismountPlanner`, `MountManager`, `/ma mount`, headless-verified) |
| Standalone Blockbench `.bbmodel` Engine v2 (`meta.default_renderer` inheritance, `AUTO`/`BETTERMODEL`/`STANDALONE`, single-renderer ownership `switch`/`revert`, clamped cube rotation, `visibility` & `emissive` channels, seat/shoulder anchors, emote rig) | Yes (`BbModelParser`, `BbModelCompiler`, `BbAnimationEvaluator`, `StandaloneModelEngine`, `/ma model`) |
| Player Stats & Pet Bond Progression (`data/player-stats.json`, `{stat:<key>}` HUD placeholder, auto-tracked `boss_kills`/`emote_uses`/`pet_bond`) | Yes (`PlayerStatsStore`, `MythicAssetsApi`, `/ma stats`) |
| Author Tools (`meta:` metadata, starter pack scaffolding, 4-bucket upgrade readiness reviewer + partial-release coupling checks, palette/theme swapper, 4-tier IA classification) | Yes (`PackScaffolder`, `UpgradeReadinessAnalyzer`, `ThemePaletteSwapper`, `/ma author`) |
| Custom Armor (vanilla `equipment` JSON + `EquippableComponent`) | Yes (no core shaders required) |
| Font images / Emojis (deterministic PUA `U+E000..U+F7FF`, `:emoji:` chat/sign/anvil/book/inventory/scoreboard) | Yes (shared `FontReplacer` + `ExtendedEmojiListener`) |
| Negative/positive pixel shift font (`SpaceFont` `U+F801..U+F82D`, `:space_<N>:`) | Yes |
| Custom HUDs (`ACTIONBAR` & Adventure `BossBar`, `{bar:...}` icon bars, rich placeholders + PlaceholderAPI soft-hook) | Yes |
| Custom Sounds (`sounds.json` merger preserving underscores + `/ma playsound`) | Yes |
| Custom Blocks (`ItemDisplay` + chunk PDC, hardness, light, tool/tier check, Fortune, Silk Touch, `drops[]`, world rules, directional, toggle ON/OFF, `face_textures`, optional `max-displays-per-chunk`) | Yes |
| Custom Furniture (`ItemDisplay` + `Interaction` hitbox, 8-way rotation, `placeable_on`, `display_transformation`, multi-block `solid_size`, `storage_rows`, `permission`, `actions`, occupied-seat guard) | Yes |
| Custom Recipes (10 types: 7 core + `CAMPFIRE`, `ANVIL_REPAIR`, `BREWING`, custom furnace fuel, `RecipeChoiceCompat`, vanilla-spoof protection) | Yes |
| Extended Loot Tables (vanilla blocks, mobs/MythicMobs soft-hook, fishing, vanilla chests via `LootGenerateEvent`, `ignore_spawner`, `drop_only_first`, world/biome filters) | Yes |
| In-game paginated Browser & full 10-type Recipe Preview GUI (`/ma gui`, left/right/shift-left click, Back) | Yes |
| Deterministic ZIP Builder (sorted entries, fixed timestamp, SHA-256/SHA-1) | Yes (`1,000` unique items in `95ms`, `5,000` shared in `329ms` — see [benchmarks.md](docs/benchmarks.md)) |
| Safe BetterModel/ZIP Merger (traversal, byte-limit, ratio, overlay, conflict, format-drift & `W_MULTIPLE_ATLASES` guards) | Yes |
| Atomic Versioned Build Store + Rollback + Async Build Diff & Conflict Scanner | Yes (`BuildDiffCalculator`, `PackConflictScanner`) |
| Embedded JDK HTTP Pack Delivery + `HEAD` self-check + external-host + rate-limit + pack-lock + kick + proxy mode/dedup | Yes (see [pack-delivery.md](docs/pack-delivery.md)) |
| Soft-depend Protection, Model & Mob Hooks (`WorldGuard`, `GriefPrevention`, `Towny`, `BetterModel`, `MythicMobs`, fake-event fallback) | Yes (reflection-only, zero hard deps) |
| ItemsAdder 4.x Static + Data-Safe Runtime Migrator (`/ma import itemsadder` & `/ma migrate itemsadder`) | Yes (5 asset layouts, dual block syntax, `enabled: false`, `recipes.cooking`, `--strict`, 4-tier classification, pre-validation + IA rollback, batched chunk scan — see [importer.md](docs/importer.md)) |
| Optional Reflection-Only ItemsAdder Soft-Bridge | Yes (`CustomStack`, `CustomBlock`, `CustomFurniture`, `FontImageWrapper`; never shades JARs) |

## Commands & Permissions

| Command | Permission (default) | Description |
|---|---|---|
| `/ma validate` | `mythicassets.validate` (`op`) | Validate all packs & imports without writing files |
| `/ma conflicts` | `mythicassets.validate` (`op`) | Categorize ID, path/case, sound, font & atlas conflicts without writing files |
| `/ma build` | `mythicassets.build` (`op`) | Async single-flight deterministic build |
| `/ma diff [buildA] <buildB>` | `mythicassets.admin` (`op`) | Async diff comparing active build (or `buildA`) vs `buildB` across registries (incl. effects/bosses/entities/emotes/cosmetics/pets/mounts/models), auto-updates, breaking warnings & ZIP SHA-256 entries |
| `/ma apply <build> [--preview]` | `mythicassets.admin` (`op`) | Async diff preview (`--preview`) or verify SHA-256, activate build, reload recipes/HUDs/models, refresh furniture & broadcast HTTP pack |
| `/ma rollback` | `mythicassets.admin` (`op`) | Restore previous valid build and re-push pack |
| `/ma reload` | `mythicassets.admin` (`op`) | Reload `config.yml`, item auto-updater, crafting rules, block display caps, boss/wardrobe/emote/pet/companion config, HTTP/proxy delivery, and active build in-place |
| `/ma list [category]` | `mythicassets.inspect` (`op`) | List `items`, `blocks`, `furniture`, `fonts`, `huds`, `effects`, `bosses`, `entities`, `emotes`, `cosmetics`, `pets`, `mounts`, `models`, `sounds`, `recipes`, `loots`, or `builds` |
| `/ma give <player> <id> [amount]` | `mythicassets.give` (`op`) | Grant item with full-inventory fit guard (no partial grants) |
| `/ma inspect` | `mythicassets.inspect` (`op`) | Inspect held item, or ray-trace looked-at custom furniture / block |
| `/ma rename <name>` | `mythicassets.rename` (`op`) | Rename held item with MiniMessage / `&` / `:emoji:` support |
| `/ma item auto-update <true\|false>` | `mythicassets.admin` (`op`) | Toggle per-stack auto-update opt-out flag on held item |
| `/ma furniture hitbox [radius]` | `mythicassets.inspect` (`op`) | List nearby furniture `Interaction` hitbox locations & sizes |
| `/ma gui [namespace]` | `mythicassets.gui` (`op`) | Open paginated asset browser / 10-type recipe preview |
| `/ma editor <effect\|model\|stopall> [draftId]` | `mythicassets.admin` (`op`) | Open in-game visual Creator Editor GUI (`VisualEditorSession`: undo/reset/diff/optimistic draft save) or stop all sessions |
| `/ma studio <status\|audit <pack>\|package <pack> [version]>` | `mythicassets.admin` (`op`) | Creator Studio readiness, pack + `.bbmodel` audit, deterministic ZIP packaging & `HmacSHA256` manifest signing |
| `/ma emoji [filter]` | `mythicassets.emoji` (`op`) | List assigned emoji glyphs |
| `/ma hud <list\|show\|hide> [id]` | `mythicassets.hud` (`op`) | Toggle ActionBar/BossBar HUDs |
| `/ma effect <list\|preview\|compare\|pause\|replay\|quality\|noshake\|stop> [args]` | `mythicassets.effect` (`true`) | List/preview/compare/pause/replay custom effects, toggle `normal`/`reduced` or `noshake`, or stop active effects |
| `/ma boss <list\|check\|preview\|status\|rewards\|cancel>` | `mythicassets.boss` (`op`) | Check readiness, preview telegraph hitboxes, inspect active fights/rewards, or cancel encounters |
| `/ma entity <list\|spawn\|remove\|disguise\|undisguise\|inspect>` | `mythicassets.entity` (`op`) | Manage decorative props, NPCs, mobs, safe player disguises, and inspect hitbox/LOD/renderer owner |
| `/ma emote <list\|play\|preview\|stop\|hide-others\|favorite\|invite\|accept\|decline\|group>` | `mythicassets.emote` (`true`) | List, preview, play unlocked emotes, manage 6 favorites, run duo/group poses, stop, or hide others |
| `/ma wardrobe [list\|gui\|equip\|unequip\|filter\|conflict\|transfer\|loadout\|unlock\|audit\|remap]` | `mythicassets.wardrobe` (`true`; `unlock`/`audit`/`remap` `op`) | Manage cosmetics, filter, preview armor conflicts, transfer transferable items, manage context loadouts, audit or remap IDs |
| `/ma pet <list\|summon\|recall\|mode\|rename\|variant\|interact\|journal\|hideothers\|waypoint\|unlock>` | `mythicassets.pet` (`true`; `unlock` `op`) | Manage companion pets (`FOLLOW`/`WAIT`/`SHOULDER`/`SLEEP`, bond milestones, waypoint ping, journal, hide others) |
| `/ma mount <list\|summon\|dismount\|invite\|accept\|decline\|leave\|unlock>` | `mythicassets.mount` (`true`; `unlock` `op`) | Summon/dismount ground, carriage, swim, or allowlisted fly mounts and manage passengers |
| `/ma model <list\|inspect\|audit\|preview\|switch\|revert\|stop>` | `mythicassets.model` (`op`) | Inspect, offline-audit (`BbModelExportValidator`), preview standalone `.bbmodel` rigs and switch/revert renderer ownership safely |
| `/ma stats <player> [list\|get\|set\|add\|reset] [key] [value]` | `mythicassets.stats` (`op`) | Inspect or update persistent player RPG stats and pet bond points |
| `/ma author <scaffold\|review\|recolor>` | `mythicassets.admin` (`op`) | Scaffold starter packs, run async upgrade readiness review (incl. partial-release coupling), or recolor a pack palette keeping all IDs |
| `/ma perf [reset]` | `mythicassets.perf` (`op`) | Show tick telemetry (`avg`/`p50`/`p95`/`p99`/`max`), adaptive LOD tier, particle counts & active instances |
| `/ma playsound <id> [player] [vol] [pitch]` | `mythicassets.playsound` (`op`) | Play custom sound event |
| `/ma repair [player]` | `mythicassets.admin` (`op`) | Repair held MythicAssets item |
| `/ma status` | `mythicassets.admin` (`op`) | Show MC version/tier, pack format range, `RecipeChoice` mode, counts (incl. effects/bosses/entities/emotes/cosmetics/pets/mounts/models), auto-updater, proxy mode, HTTP health/cache, hooks (`MythicMobs`, `BetterModel`), standalone model engine, tracked stats players, bridge status |
| `/ma import itemsadder [path] [--apply] [--overwrite] [--strict]` | `mythicassets.admin` (`op`) | Dry-run preview (5 layouts, dual blocks, cooking, 4-tier classification, missing assets & collisions), safe staged apply, backup+overwrite, or strict abort on unsupported fields |
| `/ma migrate itemsadder <inventory\|world\|all> [target] [--apply]` | `mythicassets.admin` (`op`) | Dry-run or tick-budgeted batched runtime migration of ItemsAdder items, containers, placed blocks & furniture with pre-validation and IA rollback |

## Architecture

- `core/` — 100% Bukkit/Paper-free (Java 21 bytecode) validation, `PackConflictScanner`, `MinecraftPackFormats` (`1.21.4`–`26.4.1`), YAML loader (incl. `meta`, `entities`, v2 effects/emotes/cosmetics/pets/mounts/models), `BbModelParser`/`BbModelCompiler`/`BbAnimationEvaluator`, `PropStateMachine`, `PlayerStatsStore`, `EffectSamplePlanner`, `TickMetricsTracker`, `TelegraphGeometry`, `BossEncounterStateMachine`, `RewardLedger`, `PlayerWardrobeStore`, `PetCollectionStore`, `MountOwnershipStore`, `SafeDismountPlanner`, `PackScaffolder`, `ThemePaletteSwapper`, `UpgradeReadinessAnalyzer`, `ItemModelJsonGenerator`, deterministic ZIP builder, safe ZIP reader/merger, font/emoji/`FontReplacer`/`SpaceFont`/HUD-bar engine, `BlockLootCalculator`, `ExtendedLootEvaluator`, `WorldRuleMatcher`, sound merger, atomic `BuildStore`, `BuildDiffCalculator`, `ItemsAdderImporter` (4-tier classification), `ItemsAdderIdMapper`, and `MigrationReport`.
- `paper/` — Multi-version Paper runtime (`1.21.4+` / `26.1`–`26.4.1`), `PaperRuntimeCompat`, `RecipeChoiceCompat`, expanded public `MythicAssetsApi` (`ServicesManager`), cancellable `CustomBlock*`/`Furniture*`/`MythicNpcInteractEvent` events, `MythicAssetsRegistryReloadEvent`, item factory, `ItemAutoUpdater`, 10-type PDC-native recipes + custom fuel, behaviors + `EffectManager`, `EntityManager`, `StandaloneModelEngine`, `BossEncounterManager` (incl. standalone AI), `WardrobeManager`, `PetManager`, `MountManager`, custom blocks, advanced furniture, protection/`BetterModel`/`MythicMobs` hooks, `ExtendedLootListener`, HUDs, extended emoji listeners, 10-type GUI browser, hardened embedded HTTP/proxy delivery, reflection-only ItemsAdder bridge, batched `ItemsAdderRuntimeMigrator`, and `/ma` CLI.
- `examples/sample-addon/` — Minimal external Paper plugin demonstrating `MythicAssetsApi` and `MythicAssetsRegistryReloadEvent`.
- `fixtures/` — `packs/` holds the C01 fixture (`shadowmancer`) and full showcase fixture (`shadowmancer_full`); `showcase_packs/` holds standalone `lantern_festival`, `sunset_raceway`, and `standalone_automaton` updated for v2.0.0.
- `docs/` — [Verification v2.0.0](docs/verification-v2.0.0.md), [Verification v1.0.0](docs/verification-v1.0.0.md), [Upgrade & Recovery Runbook](docs/runbook-upgrade-recovery.md), [Roadmap](docs/ROADMAP.md), [Product Plan](docs/KE-HOACH-CAI-TIEN.md), [V2–V3 Development and Test Plan](docs/KE-HOACH-CAI-TIEN-V2-V3.md), [Shift-Left Testing](docs/KIEM_THU_SHIFT_LEFT.md), [Benchmarks](docs/benchmarks.md), [Schema](docs/schema.md), [Pack Delivery](docs/pack-delivery.md), [ItemsAdder Importer](docs/importer.md), [Error Codes](docs/errors.md), [Release Checklist](docs/release.md).

## Build & Verify

Run `./gradlew quickCheck --continuous` while editing Java, pack fixtures or plugin YAML.
See the [shift-left testing guide](docs/KIEM_THU_SHIFT_LEFT.md) for JaCoCo, PIT,
and saving a baseline before refactoring. The [product roadmap](docs/KE-HOACH-CAI-TIEN.md)
tracks the completed v2.0.0 implementation and remaining manual real-client checks.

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

## License

MythicAssets is licensed under the [MIT License](LICENSE).
