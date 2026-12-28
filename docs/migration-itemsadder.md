# Migrating from ItemsAdder

MythicAssets includes a clean-room migrator that reads `contents/<namespace>/configs/*.yml` (or legacy `data/items_packs/<namespace>/`) and converts supported sections into schema v1 packs.

## Usage

1. Always run a **dry-run preview** first (zero files written):
   ```
   /ma import itemsadder /path/to/ItemsAdder
   ```
2. Review converted counts, generated namespaces, warnings, and every explicitly listed unsupported field.
3. Apply the conversion into `plugins/MythicAssets/packs/`:
   ```
   /ma import itemsadder /path/to/ItemsAdder --apply
   ```
4. Validate and build:
   ```
   /ma validate
   /ma build
   /ma apply <buildId>
   ```

## Supported Conversions

- `items`: `display_name`, `lore`, `resource.material`, `resource.generate`, `resource.textures`, `resource.model_path`, `resource.model_id`, `durability.max_custom_durability`, `enchants`, `specific_properties.armor`, `specific_properties.block`, `behaviours.furniture`.
- `font_images`: `path`, `y_position` → `ascent`, `scale_ratio` → `height`, `symbol`.
- `armors_rendering` / `equipments`: `layer_1` → `humanoid`, `layer_2` → `humanoid_leggings`.
- `sounds`: `path` → `files`.
- `recipes.crafting_table`: shaped and shapeless crafting recipes.

Any unmapped top-level section, item field, resource field, or recipe type is reported explicitly in the preview output rather than silently dropped.
