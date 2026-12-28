# Pack Schema (v1)

Every pack resides in `plugins/MythicAssets/packs/<packName>/pack.yml` and must declare `schema: 1` and a valid lowercase `namespace` matching `[a-z0-9_.-]+`.

Supported top-level sections:

- `items` — Custom items (`material`, `name`/`display_name`, `lore`, XOR `texture` or `model`, `custom_model_data`, `max_durability`, `unbreakable`, `glow`, `hide_flags`, `dye_color`, `enchantments`, `attributes`, `food`, `equipment`, `behaviors`, `category`).
- `font_images` — Bitmap emoji/icon glyphs (`texture`, `ascent`, `height`, optional explicit `symbol`). Auto-assigned PUA codepoints starting at `U+E000`.
- `huds` — ActionBar or BossBar overlays (`type: ACTIONBAR|BOSSBAR`, `template`, `color`, `overlay`, `update_ticks`, `enabled`). Supports `{hp}`, `{max_hp}`, `{food}`, `{level}`, `{build}`, and `:emoji:`.
- `sounds` — Custom sound events (`files`, `subtitle`, `stream`, `volume`, `pitch`). Event names preserve exact underscores (e.g. `shadowmancer:shadow_burst_cast`).
- `equipment` — Vanilla custom armor layer assets (`humanoid`, `humanoid_leggings`, `wings`). Emits `assets/<ns>/equipment/<path>.json`.
- `blocks` — Display-backed custom blocks (`item`, `base_block`, `texture`, `model`, `hardness`, `light_level`, `drop_self`, `custom_drop`, `place_sound`, `break_sound`).
- `furniture` — Display + Interaction hitbox furniture (`item`, `hitbox_width`, `hitbox_height`, `scale_x/y/z`, `offset_y`, `rotatable`, `sittable`, `light_level`, `solid`, `place_sound`, `break_sound`).
- `recipes` — `SHAPED`, `SHAPELESS`, `FURNACE`, `BLASTING`, `SMOKING`, `STONECUTTING`, `SMITHING` with PDC ingredient verification.

See `fixtures/packs/shadowmancer_full/pack.yml` for a complete working example.
