# Error Codes (Planned)

| Code | Meaning |
|---|---|
| `E_TEXTURE_MISSING` | Referenced `textures/<path>.png` file was not found. |
| `E_ID_INVALID` | Namespace or path violates `[a-z0-9_.-]+` / path traversal rules. |
| `E_DUPLICATE_KEY` | Duplicate key detected in YAML configuration. |
| `E_MATERIAL_INVALID` | Configured material does not exist in Paper's material registry. |
| `E_CONFLICT_PATH` | Multiple input packs provide different content for the same path. |
| `E_ZIP_UNSAFE` | Archive contains unsafe paths (`../`), duplicate entries, or exceeds limits. |
