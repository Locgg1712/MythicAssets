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
- `blocks` — Display-backed custom blocks (`item`, `base_block`, `texture`, `model`, `hardness`, `light_level`, `drop_self`, `custom_drop`, `place_sound`, `break_sound`). Supports both block and non-block items (e.g. `PAPER`), Survival `BARRIER` breaking by `hardness`, light level blocks, and cancellable `CustomBlockPlaceEvent` / `CustomBlockBreakEvent`.
- `furniture` — Display + Interaction hitbox furniture (`item`, `hitbox_width`, `hitbox_height`, `scale_x/y/z`, `offset_y`, `rotatable`, `sittable`, `light_level`, `solid`, `place_sound`, `break_sound`). Supports occupied-seat guards, player-only breaking, orphan seat cleanup, and cancellable `FurniturePlaceEvent` / `FurnitureBreakEvent`.
- `recipes` — `SHAPED`, `SHAPELESS`, `FURNACE`, `BLASTING`, `SMOKING`, `STONECUTTING`, `SMITHING` with PDC-native `RecipeChoice.predicateChoice` ingredient verification.

## Plugin Config (`config.yml`)

- `crafting.allow-custom-items-in-vanilla-recipes: false` — Prevents MythicAssets custom items from being accidentally consumed as ingredients in vanilla crafting recipes.

See `fixtures/packs/shadowmancer_full/pack.yml` for a complete working example.
