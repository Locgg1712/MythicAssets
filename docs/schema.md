# Pack Schema (v1)

```yaml
schema: 1
namespace: shadowmancer
items:
  orb:
    material: BLAZE_ROD
    name: "Orb of Shadowmancer"
    texture: item/orb
```

## Validation Rules

- `namespace` and every `/` segment in `path` must match `[a-z0-9_.-]+`.
- Rejects uppercase characters, empty segments, leading/trailing `/`, backslashes `\`, `.`, and `..`.
- Full logical item ID is `<namespace>:<path>` (stored in PDC key `mythicassets:item_id`).
- Duplicate YAML keys and unsupported fields will be rejected by the PR 2 loader.
- Target client `pack_format` numbers are centralized in `dev.mythicassets.core.PackFormatConfig` and remain explicitly unverified until confirmed on the target client.
