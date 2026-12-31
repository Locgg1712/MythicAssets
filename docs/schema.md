# Pack Schema (v1)

Every pack resides in `plugins/MythicAssets/packs/<packName>/pack.yml` and must declare `schema: 1` and a valid lowercase `namespace` matching `[a-z0-9_.-]+`.

Supported top-level sections:

- `items` — Custom items (`material`, `name`/`display_name`, `lore`, XOR `texture` or `model` or `graphics`, `template`, `variant_of`, `custom_model_data`, `max_durability`, `unbreakable`, `glow`, `hide_flags`, `dye_color`, `enchantments`, `attributes`, `food`, `equipment`, `behaviors`, `category`, `max_stack_size`, `tooltip_style`, `use_cooldown`, `use_cooldown_group`, `fuel_burn_ticks`, `jukebox_song`, `auto_update`).
  - `template: true` / `variant_of: <key|ns:key>`: two-pass deep-merge inheritance with missing/cycle validation.
  - `graphics`: `{ texture, model, icon, parent, textures, models, oversized_in_gui, hand_animation_on_swap }` — generates 1.21.4+ / 26.x stateful `items/*.json` (`BOW`, `CROSSBOW`, `SHIELD`, `FISHING_ROD`, `TRIDENT`) and separate 2D GUI `icon` via `minecraft:display_context`.
- `font_images` — Bitmap emoji/icon glyphs (`texture`, `ascent`, `height`, optional explicit `symbol`). Auto-assigned PUA codepoints in `U+E000..U+F7FF`.
  - Negative/positive pixel shifts are automatically provided in `assets/minecraft/font/default.json` via `SpaceFont` (`U+F801..U+F82D`) whenever `font_images` or `huds` are present.
  - Use `:space_<N>:` or `:offset_<N>:` (e.g. `:space_-8:`, `:space_16:`) in item names, lore, chat, or HUD templates.
- `huds` — ActionBar or BossBar overlays (`type: ACTIONBAR|BOSSBAR`, `template`, `color`, `overlay`, `update_ticks`, `enabled`).
  - Built-in placeholders: `{player}`, `{world}`, `{x}`, `{y}`, `{z}`, `{ping}`, `{exp}`, `{hp}`, `{max_hp}`, `{food}`, `{level}`, `{build}`, `{stat:<key>}`, and `:emoji:` / `:space_<N>:`.
  - Segmented icon bars (pipe-delimited): `{bar:<filledToken>|<emptyToken>|<metric>|<segments>}` where `<metric>` is `hp`, `food`, `exp`, or `<current>/<max>` (e.g. `{bar:heart_full|heart_empty|hp|10}` or `{bar::ns:full:|:ns:empty:|5/10|4}`).
  - Optional reflection-only **PlaceholderAPI** integration when installed (`%placeholder%` syntax).
- `sounds` — Custom sound events (`files`, `subtitle`, `stream`, `volume`, `pitch`). Event names preserve exact underscores (e.g. `shadowmancer:shadow_burst_cast`).
- `equipment` — Vanilla custom armor layer assets (`humanoid`, `humanoid_leggings`, `wings`). Emits `assets/<ns>/equipment/<path>.json`.
- `blocks` — Display-backed custom blocks (`item`, `base_block`, `texture`, `model`, `hardness`, `light_level`, `drop_self`, `custom_drop`, `place_sound`, `break_sound`, `tool`, `drops`, `directional`, `toggle_block`, `enabled_worlds`, `disabled_worlds`, `face_textures`, `model_parent`). Supports both block and non-block items (e.g. `PAPER`), Survival `BARRIER` breaking by `hardness`, light level blocks, wildcard world rules (`world_*`, `!world_pvp`), right-click ON/OFF swapping, directional yaw, per-face cube models, and cancellable `CustomBlockPlaceEvent` / `CustomBlockBreakEvent`.
  - `tool`: `{ type: PICKAXE|AXE|SHOVEL|HOE|SWORD|SHEARS|ANY, tier: WOOD|GOLD|STONE|COPPER|IRON|DIAMOND|NETHERITE|ANY, cancel-break-wrong-tool: true|false }` (omitting `cancel-break-wrong-tool` inherits `blocks.cancel-break-wrong-tool`).
  - `drops`: list of `{ item, amount | min/max, chance (0.0..1.0), fortune (true/false), silk-touch (true/false) }`. Silk Touch drops the block's own item instead of `drops[]`.
- `furniture` — Display + Interaction hitbox furniture (`item`, `hitbox_width`, `hitbox_height`, `scale_x/y/z`, `offset_y`, `rotatable`, `sittable`, `light_level`, `solid`, `solid_size: { width, height, depth }`, `placeable_on: { floor, walls, ceiling }`, `display_transformation: { transform, translation: {x,y,z}, rotation: {x,y,z}, auto_update_in_world }`, `storage_rows`, `permission`, `actions`, `place_sound`, `break_sound`). Supports multi-block barrier footprints (up to `3x3x3`), PDC Base64 storage, occupied-seat guards, player-only breaking, orphan seat cleanup, and cancellable `FurniturePlaceEvent` / `FurnitureBreakEvent`.
- `recipes` — `SHAPED`, `SHAPELESS`, `FURNACE`, `BLASTING`, `SMOKING`, `CAMPFIRE`, `STONECUTTING`, `SMITHING`, `ANVIL_REPAIR`, `BREWING` with PDC-native `RecipeChoiceCompat` ingredient verification (`predicateChoice` on 26.2+, `ExactChoice` fallback on 1.21.4–26.1.2).
- `loots` — Extended loot tables (`type: BLOCK|MOB|FISHING|CHEST`, `target`, `drop_only_first`, `ignore_spawner`, `worlds`, `biomes`, `drops`). Supports vanilla materials, vanilla mobs, MythicMobs IDs (via soft-depend `MythicMobsHook`), vanilla chest loot table keys (via `LootGenerateEvent`, e.g. `chests/village/village_plains_house`), wildcard/negated world rules, and biome filters.
- `meta` — Optional pack metadata (`author`, `license`, `version`, `dependencies`, `standalone_ready`, `uninstall_notes`, `default_renderer: AUTO|BETTERMODEL|STANDALONE`). Models in the pack inherit `default_renderer` unless overridden per model.
- `effects` — Reusable visual/audio effect templates (`type: RING|TRAIL|IMPACT|BEAM|AURA|FOOTPRINT|PORTAL|UPGRADE|FLOATING_TEXT|CINEMATIC_CUE`, `particle`, `color` `#RRGGBB`, `radius`, `length`, `thickness`, `speed`, `duration_ticks`, `points`, `sound`, `sound_volume`, `sound_pitch`, `hud_hint`, `text`, `allow_screen_shake`, `audience: ALL|CASTER|ALLIES|ENEMIES|NEARBY`, `view_distance`, `reduced: { particle_multiplier, max_points, particle_override, disable_flash }`).
  - Behaviors under `items.<id>.behaviors[]` may reference `effect`, `impact_effect`, and `miss_effect` (validated against `effects:` with `E_EFFECT_INVALID`), plus `cooldown_message` (`{remaining}` placeholder on ActionBar) and `ready_message` (deduplicated single timer per `(player, itemId)`).
- `bosses` — Ritual-summoned boss encounters (`display_name`, `better_model`, `mythic_mob`, `fallback_mob_type`, `require_better_model`, `require_mythic_mobs`, `ritual`, `attacks`, `phases`, `rewards`). Cross-validated against `blocks`, `items`, `effects`, `emotes`, and `cosmetics` (`E_BOSS_INVALID`). Supports standalone boss AI telegraph scheduling when MythicMobs is absent.
  - `ritual`: `{ altar_block, catalyst_item, consume_catalyst, summon_duration_ticks, cooldown_ms, summon_effect, sound, activation_radius }`.
  - `attacks[]`: `{ id, shape: ARC|CIRCLE|LINE, radius, angle_degrees, width, telegraph_ticks, damage, telegraph_effect, strike_effect, animation, sound }`.
  - `phases[]`: `{ id, hp_threshold_ratio, animation, transition_effect, sound, announcement }`.
  - `rewards`: `{ items: [{ item, amount }], unlock_emotes, unlock_cosmetics, once_per_encounter, once_per_player_forever, participation_radius, min_damage }`.
- `entities` — Custom entity definitions (`role: DECORATIVE|NPC|MOB|DISGUISE`, `display_name`, `model`, `fallback_entity_type`, `hitbox_width`, `hitbox_height`, `interact_range`, `idle_animation`, `interact_animation`, `greeting_message`, `quest_hook_id`, `equipment`, `variants`, `disguise_allow_pvp`, `disguise_show_teammates`, `lod_distance`). Validated with `E_ENTITY_INVALID`. Decorative props run `PropStateMachine` (`CLOSED`/`OPENING`/`OPEN`/`CLOSING`); NPCs fire `MythicNpcInteractEvent`; disguises auto-restore on PvP, damage, world change, death, and quit.
- `emotes` — Player emote definitions (`display_name`, `better_model_animation`, `duration_ticks`, `loop`, `cooldown_ms`, `preview_effect`, `sound`, `unlock_hint`, `disabled_worlds`, `allow_in_combat`, `partner_required` / `partner`, `max_partner_distance`, `group_pose`, `max_participants`, `category`). Preview effects are validated against `effects:` (`E_EMOTE_INVALID`).
- `cosmetics` — Wardrobe cosmetic definitions (`display_name`, `slot: HEAD|BACK|WEAPON_SKIN|AURA|SHOULDER|FOOTPRINT|SPAWN_EFFECT|TELEPORT_EFFECT|VICTORY_EFFECT`, `item`, `unlock_hint`, `hide_in_arena`, `disabled_worlds`, `transferable`, `category`, `grant_type: PERMANENT|TRIAL|TIMED`, `duration_seconds`, `animated_wings`). Item references are validated against `items:` (`E_COSMETIC_INVALID`). Decorative wings never grant flight.
- `pets` — Decorative companion pet definitions (`display_name`, `better_model`, `fallback_entity_type`, `variants`, `shoulder_perch`, `follow_distance`, `teleport_distance`, `summon_effect`, `sound`, `unlock_hint`, `disabled_worlds`, `hide_in_arena`, `bond_milestones`, `utility_waypoint_ping`). Summon effects are validated against `effects:` (`E_PET_INVALID`).
- `mounts` — Ground, carriage, swim, and allowlisted fly mount definitions (`display_name`, `better_model`, `fallback_entity_type`, `speed`, `jump_strength`, `clearance_width`, `clearance_height`, `max_height_y`, `summon_effect`, `sound`, `unlock_hint`, `enabled_worlds`, `disabled_worlds`, `allow_in_arena`, `mount_type: LAND|CARRIAGE|SWIM|FLY`, `max_passengers`, `fly_allowed_worlds`). Summon effects are validated against `effects:` (`E_MOUNT_INVALID`). `max_passengers` is clamped to `1..4`; `FLY` requires matching `fly_allowed_worlds`.
- `models` — Opt-in standalone Blockbench `.bbmodel` bone-rig definitions (`file`/`source`, `renderer: AUTO|BETTERMODEL|STANDALONE`, `scale`, `default_animation`, `anchors: { <name>: <boneName> }`). Compiles deterministically to per-bone textures/models/item-models (including clamped dominant-axis cube rotation `[-45, 45]` degrees) and runs via articulated Paper `ItemDisplay` rigs at 20 TPS with `visibility` and `emissive` channels when BetterModel is absent. Unsupported constructs (`mesh`, `locator`, Molang expressions) emit explicit `E_BBMODEL_INVALID` warnings.
- `overlays` — First-party versioned resource pack overlays (`directory`, `min_format`, `max_format`). Emitted into `pack.mcmeta` `"overlays.entries"` only when declared (external imported ZIP overlays remain rejected by `SafeZipReader`).

## Plugin Config (`config.yml`)

- `pack.min-client-version: "1.21.4"` / `pack.max-client-version: "26.4.1"` — Controls generated `pack.mcmeta` format range (`46..104` dual-era by default; set `min-client-version: "26.1"` for modern-only `84..104`, or `"auto"` to follow the running Paper server version).
- `pack.min-format: 0` / `pack.max-format: 0` — Optional explicit numeric overrides (`0` = auto-resolve from client versions above).
- `pack.description: "MythicAssets Resource Pack"` — Description written into `pack.mcmeta`.
- `items.auto-update.enabled: true` / `items.auto-update.enchantment-mode: MERGE` — Automatically updates outdated items on reload/join/open/hold (`MERGE` preserves player enchants; `REPLACE` overwrites them).
- `delivery.proxy-mode: false` — Disables auto-sending packs on join/broadcast when managed by a reverse proxy (Velocity/BungeeCord).
- `delivery.proxy-dedup-seconds: 0` — Suppresses duplicate pack sends for the same `buildId` within the window (`0` = disabled).
- `delivery.max-cache-mb: 128` — Maximum RAM reserved for cached pack ZIPs on the embedded HTTP server (active build is always kept).
- `crafting.allow-custom-items-in-vanilla-recipes: false` — Prevents MythicAssets custom items from being accidentally consumed as ingredients in vanilla crafting recipes.
- `emoji.{sign, anvil, book, inventory-title, scoreboard}: true` — Enables/disables `:emoji:` and `:space_N:` replacement on each surface (signs, anvils, and books also check `mythicassets.emoji.sign`, `mythicassets.emoji.anvil`, `mythicassets.emoji.book`).
- `blocks.cancel-break-wrong-tool: true` — Global default when a block's `tool.cancel-break-wrong-tool` is unset.
- `blocks.wrong-tool-message` — Message sent when breaking a block with the wrong tool/tier.
- `blocks.fortune-bonus-per-level: 0.5` — Multiplier formula `round(base * (1 + level * bonus))`.
- `blocks.max-displays-per-chunk: 0` — Optional cap on display-backed custom blocks per chunk (`0` = unlimited).
- `migration.chunk-budget-ms: 15` — Per-tick time budget (ms) for batched `/ma migrate itemsadder world|all` scans.
- `migration.aliases: {}` — Explicit ItemsAdder ID → MythicAssets ID mapping used during `/ma import` and `/ma migrate`.
- `bosses.default-ritual-cooldown-seconds: 10` — Default cooldown between ritual summons at the same altar.
- `wardrobe.arena-worlds: []` — World names or wildcards where arena-hidden cosmetics and combat-restricted emotes are temporarily suppressed.
- `emotes.max-per-minute: 12` — Per-player lobby emote rate limit.
- `emotes.lobby-volume: 0.7` — Lobby emote sound volume multiplier.
- `pets.max-visible-per-lobby: 20` — Maximum active visible pets allowed simultaneously per lobby/world.

See `fixtures/packs/shadowmancer_full/pack.yml`, `fixtures/showcase_packs/`, [docs/pack-delivery.md](pack-delivery.md), and [docs/importer.md](importer.md) for full details.

## Bổ sung v2.4 – v4.0.2

- **`schema: 1`**: phiên bản pack schema duy nhất được `PackLoader`, `MythicAssetsCore.SCHEMA_VERSION` và `MythicAssetsApi.schemaVersion()` công bố/chấp nhận (`v4.0.2`, API `4.0`).
- **`messages.language`** (`config.yml`): `"vi"` (mặc định) hoặc `"en"`, fallback về `en` rồi `[missing:<key>]`.
- **`build.cache`** (`config.yml`): `enabled: false` (mặc định tắt để benchmark), `max-entries: 8`, `max-mb: 64`.
- **`data/format-meta.json`** (`DataMigrationDryRunner`): sidecar JSON ghi `formatVersion` (`3`, số nguyên chính xác), `pluginVersion` (`"4.0.2"`), và metadata từng kho (`wardrobe.json`, `pets.json`, `mounts.json`, `player-stats.json`, `boss-rewards.json`) gồm `recordCount` và `sha256`. Từ chối số thập phân, phiên bản `> 3` ở cấp gốc hoặc cấp kho (`stores.<file>.formatVersion`), mâu thuẫn `storeVer > rootVer`, và chỉ mở khóa ghi sau khi kiểm tra + nạp lại sạch cả 5 kho từ đĩa.
- **`catalog.json`** (`PackCatalogIndex`): mảng các `CatalogEntry` (`id`, `version`, `author`, `license`, `dependencies`, `namespaces`, `requiredRenderers`, `sha256`, `previewPath`, `uninstallNotes`, `revoked`). Xác thực chặt bằng `loadValidated` (bắt JSON lỗi/rỗng/ID trùng). Không cho phép tệp thực thi (`.class`, `.jar`, `.sh`, `.bat`, `.exe`, `.ps1`) trong gói nội dung.
- **`studio-dist/<pack>-<version>.manifest.json`** (`CatalogBundleSigner` / `CreatorStudioPipeline`): manifest ký `HmacSHA256` gồm `packId`, `version`, `sha256`, `keyId`, `algorithm`, `signatureHex`, `signedAtEpochMs`. Khóa bí mật cục bộ lưu tại `plugins/MythicAssets/studio-signing.key` (không in ra log/command).
- **ItemsAdder HUD tĩnh (v3.4)**: `ItemsAdderImporter` chuyển các mục `huds.<id>` tĩnh có `template`/`text`/`display_text` sang schema v1 (`type`, `template`, `color`, `overlay`, `update_ticks`, `enabled`); giữ HUD rỗng, thiếu template hoặc HUD động/scripted trong `unsupportedFields`.
