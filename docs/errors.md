# Error Codes

| Code | Meaning |
|---|---|
| `E_SCHEMA_INVALID` | Missing/unsupported schema version, invalid YAML type, or invalid XOR `texture`/`model`. |
| `E_DUPLICATE_KEY` | Duplicate key detected in YAML configuration. |
| `E_UNKNOWN_FIELD` | Unsupported field encountered in strict `pack.yml` parsing. |
| `E_ID_INVALID` | Namespace or path violates `[a-z0-9_.-]+` or traversal rules (`.`, `..`, `\`, leading `/`). |
| `E_ID_DUPLICATE` | Two definitions share the same logical namespaced ID. |
| `E_MATERIAL_INVALID` | Material does not exist in the active material catalog. |
| `E_TEXTURE_MISSING` | Referenced PNG texture file was not found. |
| `E_MODEL_MISSING` | Referenced JSON model file was not found. |
| `E_MODEL_JSON_INVALID` | Model JSON syntax is malformed or not a JSON object. |
| `E_MODEL_CYCLE` | Model parent inheritance forms a cycle (exact chain reported). |
| `E_SOUND_MISSING` | Referenced `.ogg` audio file was not found. |
| `E_SOUND_CONFLICT` | Two sources define the same sound event with differing content. |
| `E_FONT_CONFLICT` | Duplicate explicit font symbol or exhausted PUA codepoint space. |
| `E_EQUIPMENT_MISSING` | Equipment definition lacks layers or item references missing equipment ID. |
| `E_RECIPE_INVALID` | Recipe lacks required type, result, pattern/key, or ingredients. |
| `E_BLOCK_INVALID` | Custom block declares an invalid `base_block`. |
| `E_FURNITURE_INVALID` | Furniture hitbox dimensions are non-positive. |
| `E_BBMODEL_INVALID` | Standalone Blockbench `.bbmodel` file is missing, malformed, has zero cubes, unsafe texture path, invalid renderer/scale, or triggers unsupported-feature warnings (`mesh`, `locator`, Molang). |
| `E_ENTITY_INVALID` | Entity definition has invalid `role`, missing/invalid `model` or `fallback_entity_type`, non-positive `hitbox`/`interact_range`/`lod_distance`, or invalid equipment item reference. |
| `E_TTF_FONT_INVALID` | Custom `.ttf`/`.otf` font path is unsafe, wrong extension, missing, empty, exceeds size limit, fails SFNT magic header validation, or declares invalid `size`/`oversample`/`shift`. |
| `E_CROP_INVALID` | Custom crop definition lacks `seed_item`, has fewer than 2 valid `stages`, invalid light/interval/chance/bone-meal/replant settings, or references missing items. |
| `E_WORLDGEN_INVALID` | WorldGen populator declares invalid `kind`, Y range, `vein_size`, `attempts_per_chunk`, `chance`, or references missing custom blocks. |
| `E_CONFLICT_PATH` | Two pack sources provide different bytes for the same archive path. |
| `E_CASE_CONFLICT` | Two archive paths collide case-insensitively. |
| `E_ZIP_UNSAFE` | Imported ZIP contains unsafe path, duplicate entry, or exceeds byte/file/ratio limits. |
| `E_OVERLAY_UNSUPPORTED` | Imported ZIP `pack.mcmeta` uses unsupported `overlays`. |
| `E_SOURCE_CHANGED` | Input files changed during build; build aborted safely. |
| `E_IO_ERROR` | Filesystem read/write failure during build or validation. |
| `W_PACK_FORMAT_DRIFT` | Warning emitted when an imported ZIP declares a `pack.mcmeta` format range that does not overlap the target range. |
| `W_MULTIPLE_ATLASES` | Warning emitted when a single model mixes textures across multiple atlases (`gui`, `entity`, `paintings`, `particles`, `blocks_items`), which can break rendering on 1.21.11+ / 26.x. |

## Chẩn đoán bổ sung (v2.4 – v4.0.0)

- **`ValidationIssue.withRemediation(...)`**: định dạng thống nhất gồm `problem | received=<value> | example=<valid> | retry=<hint>` để tác giả tự sửa mà không cần đọc stack trace.
- **`REFUSE_WRITE_TOO_NEW`**: phát sinh khi `data/format-meta.json` (hoặc mục `stores.<file>.formatVersion`) có `formatVersion > 3` hoặc sai kiểu số nguyên. Plugin dừng ghi để tránh làm hỏng dữ liệu từ phiên bản mới hơn.
- **`/ma diag [bundle]`**: xuất báo cáo đã ẩn token, chữ ký, Bearer header, IP nội bộ (`10.x`, `172.16-31.x`, `192.168.x`), đường dẫn home và tên người chơi.
- **Phân loại lỗi tải pack (`PackFailureCategory`)**: tách rõ `DECLINED`, `DOWNLOAD_FAILED` (`FAILED_DOWNLOAD`/`INVALID_URL`), và `APPLY_FAILED` (`FAILED_RELOAD`/`DISCARDED`).
- **Mã audit Blockbench (v3.3, `BbModelExportValidator` / `/ma model audit`)**:
  - `BB_MISSING_DOCUMENT` (`ERROR`): thiếu dữ liệu `.bbmodel` đã phân tích.
  - `BB_INVALID_SCALE` (`ERROR`): `scale` ngoài `(0, 8.0]`.
  - `BB_NON_POT_RESOLUTION` (`WARNING`): resolution không phải lũy thừa của 2.
  - `BB_HIGH_RESOLUTION` (`WARNING`): resolution `> 256px`.
  - `BB_CUBE_OUT_OF_BOUNDS` (`WARNING`): tọa độ cube vượt `[-16, 32]`.
  - `BB_MULTI_AXIS_ROTATION` (`WARNING`): cube xoay nhiều trục cùng lúc.
  - `BB_UNSUPPORTED_FEATURE` (`WARNING`): tính năng Blockbench chưa hỗ trợ đầy đủ.
  - `BB_NO_ANCHORS` (`WARNING`): model chưa khai báo `anchors`.
- **Mã audit Creator Studio (v4.0.0, `CreatorStudioPipeline` / `/ma studio audit`)**: `STUDIO_INVALID_INPUT`, `STUDIO_PACK_NOT_FOUND`, `BB_READ_ERROR`.
- `STUDIO_MISSING_MANIFEST` (v4.0.1) — Kiểm tra `packs/<tên>/pack.yml` là tệp thường. Giải nén đúng cấp thư mục rồi chạy lại `/ma studio audit <tên>`.
- `STUDIO_PACK_NOT_LOADED` (v4.0.1) — Có mô tả nhưng loader bỏ qua gói. Kiểm tra tên thư mục có dấu chấm đầu tên và vị trí thư mục con trực tiếp của `packs/`.
- Nếu Editor báo lỗi ghi, giữ phiên mở, kiểm tra log và quyền ghi `draft-locks.json`, sau đó thử lưu lại. Nếu tệp JSON hỏng khi khởi động, sao lưu tệp và phục hồi bản tốt trước khi khởi động lại.
