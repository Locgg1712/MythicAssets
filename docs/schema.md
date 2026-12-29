# Pack Schema (v1)

Every pack resides in `plugins/MythicAssets/packs/<packName>/pack.yml` and must declare `schema: 1` and a valid lowercase `namespace` matching `[a-z0-9_.-]+`.

Supported top-level sections:

- `items` — Custom items (`material`, `name`/`display_name`, `lore`, XOR `texture` or `model`, `custom_model_data`, `max_durability`, `unbreakable`, `glow`, `hide_flags`, `dye_color`, `enchantments`, `attributes`, `food`, `equipment`, `behaviors`, `category`).
- `font_images` — Bitmap emoji/icon glyphs (`texture`, `ascent`, `height`, optional explicit `symbol`). Auto-assigned PUA codepoints in `U+E000..U+F7FF`.
  - Negative/positive pixel shifts are automatically provided in `assets/minecraft/font/default.json` via `SpaceFont` (`U+F801..U+F82D`) whenever `font_images` or `huds` are present.
  - Use `:space_<N>:` or `:offset_<N>:` (e.g. `:space_-8:`, `:space_16:`) in item names, lore, chat, or HUD templates.
- `huds` — ActionBar or BossBar overlays (`type: ACTIONBAR|BOSSBAR`, `template`, `color`, `overlay`, `update_ticks`, `enabled`).
  - Built-in placeholders: `{player}`, `{world}`, `{x}`, `{y}`, `{z}`, `{ping}`, `{exp}`, `{hp}`, `{max_hp}`, `{food}`, `{level}`, `{build}`, and `:emoji:` / `:space_<N>:`.
  - Segmented icon bars (pipe-delimited): `{bar:<filledToken>|<emptyToken>|<metric>|<segments>}` where `<metric>` is `hp`, `food`, `exp`, or `<current>/<max>` (e.g. `{bar:heart_full|heart_empty|hp|10}` or `{bar::ns:full:|:ns:empty:|5/10|4}`).
  - Optional reflection-only **PlaceholderAPI** integration when installed (`%placeholder%` syntax).
- `sounds` — Custom sound events (`files`, `subtitle`, `stream`, `volume`, `pitch`). Event names preserve exact underscores (e.g. `shadowmancer:shadow_burst_cast`).
- `equipment` — Vanilla custom armor layer assets (`humanoid`, `humanoid_leggings`, `wings`). Emits `assets/<ns>/equipment/<path>.json`.
- `blocks` — Display-backed custom blocks (`item`, `base_block`, `texture`, `model`, `hardness`, `light_level`, `drop_self`, `custom_drop`, `place_sound`, `break_sound`, `tool`, `drops`). Supports both block and non-block items (e.g. `PAPER`), Survival `BARRIER` breaking by `hardness`, light level blocks, and cancellable `CustomBlockPlaceEvent` / `CustomBlockBreakEvent`.
  - `tool`: `{ type: PICKAXE|AXE|SHOVEL|HOE|SWORD|SHEARS|ANY, tier: WOOD|GOLD|STONE|COPPER|IRON|DIAMOND|NETHERITE|ANY, cancel-break-wrong-tool: true|false }` (omitting `cancel-break-wrong-tool` inherits `blocks.cancel-break-wrong-tool`).
  - `drops`: list of `{ item, amount | min/max, chance (0.0..1.0), fortune (true/false), silk-touch (true/false) }`. Silk Touch drops the block's own item instead of `drops[]`.
- `furniture` — Display + Interaction hitbox furniture (`item`, `hitbox_width`, `hitbox_height`, `scale_x/y/z`, `offset_y`, `rotatable`, `sittable`, `light_level`, `solid`, `place_sound`, `break_sound`). Supports occupied-seat guards, player-only breaking, orphan seat cleanup, and cancellable `FurniturePlaceEvent` / `FurnitureBreakEvent`.
- `recipes` — `SHAPED`, `SHAPELESS`, `FURNACE`, `BLASTING`, `SMOKING`, `STONECUTTING`, `SMITHING` with PDC-native `RecipeChoiceCompat` ingredient verification (`predicateChoice` on 26.2+, `ExactChoice` fallback on 1.21.4–26.1.2).

## Plugin Config (`config.yml`)

- `pack.min-client-version: "1.21.4"` / `pack.max-client-version: "26.4.1"` — Controls generated `pack.mcmeta` format range (`46..104` dual-era by default; set `min-client-version: "26.1"` for modern-only `84..104`, or `"auto"` to follow the running Paper server version).
- `pack.min-format: 0` / `pack.max-format: 0` — Optional explicit numeric overrides (`0` = auto-resolve from client versions above).
- `pack.description: "MythicAssets Resource Pack"` — Description written into `pack.mcmeta`.
- `crafting.allow-custom-items-in-vanilla-recipes: false` — Prevents MythicAssets custom items from being accidentally consumed as ingredients in vanilla crafting recipes.
- `emoji.{sign, anvil, book, inventory-title, scoreboard}: true` — Enables/disables `:emoji:` and `:space_N:` replacement on each surface (signs, anvils, and books also check `mythicassets.emoji.sign`, `mythicassets.emoji.anvil`, `mythicassets.emoji.book`).
- `blocks.cancel-break-wrong-tool: true` — Global default when a block's `tool.cancel-break-wrong-tool` is unset.
- `blocks.wrong-tool-message` — Message sent when breaking a block with the wrong tool/tier.
- `blocks.fortune-bonus-per-level: 0.5` — Multiplier formula `round(base * (1 + level * bonus))`.

See `fixtures/packs/shadowmancer_full/pack.yml`, [docs/pack-delivery.md](pack-delivery.md), and [docs/importer.md](importer.md) for full details.
