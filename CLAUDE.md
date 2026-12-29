# MythicAssets — Hướng dẫn cho AI Agent

> Đọc file này TRƯỚC mọi phiên làm việc. Đây là "luật" của dự án.

## 1. Mục tiêu dự án

MythicAssets là plugin Paper 1.21.4 → 26.4.1 (Java 25) thay thế ItemsAdder 4.x:

- **Không phụ thuộc ProtocolLib**
- **Không dùng shader armor** (dùng vanilla `equipment` JSON)
- **Pack builder tất định** (cùng input → cùng SHA-256)
- **Rollback nguyên tử** (`/ma rollback`)

Target để so sánh hành vi: `local-libs/target.jar` (ItemsAdder 4.0.11 — 1,179 class).
Source decompile tham khảo: `reference/itemsadder-4.0.11/`.

## 2. Cấu trúc module

```text
MythicAssets/
├── core/ Java thuần, KHÔNG import org.bukkit.*
│   └── src/main/java/dev/mythicassets/core/
│       ├── pack/ (PackBuilder, PackMerger, Validator)
│       ├── item/ (ItemDefinition, ItemService)
│       ├── block/ (BlockDefinition, BlockService)
│       ├── furniture/ (FurnitureDefinition, FurnitureService)
│       ├── font/ (BitmapFont, SpaceFont, FontReplacer)
│       ├── recipe/ (RecipeService, RecipeChoiceCompat)
│       ├── sound/ (SoundService)
│       └── config/ (ConfigLoader, SchemaValidator)
└── paper/ Adapter Bukkit/Paper, listener, command
    └── src/main/java/dev/mythicassets/paper/
        ├── hook/ (WorldGuard, GriefPrevention, Towny, PlaceholderAPI, BetterModel)
        ├── listener/ (BlockListener, FurnitureListener, PackListener, ...)
        ├── command/ (/ma ...)
        ├── compat/ (Compat_1_21_4, Compat_26_1, Compat_26_4)
        └── pack/ (EmbeddedHttpServer, PackDeliveryService)
```

## 3. Quy ước bắt buộc

### PDC keys

- Format: `mythicassets:<id>` (lowercase, `[a-z0-9_-]+`)
- KHÔNG dùng namespace khác

### Feature mới phải có đủ 4 thứ

1. `*-schema.yml` (định nghĩa config)
2. `*Definition` (data class, trong `core`)
3. `*Service` (logic, trong `core` hoặc `paper`)
4. `*Command` / `*Listener` (adapter, trong `paper`)

### Version compatibility

- Logic chung → `core`, KHÔNG gọi Bukkit
- Version-specific → `paper/compat/Compat_<version>.java`
- Load qua `CompatLoader` (reflection + version detect)
- KHÔNG hard-code NMS class trong `core`

### Error handling

- Mọi I/O: `try-with-resources` + log rõ file nào lỗi
- Pack build fail → **không** overwrite pack cũ
- Config invalid → fail-fast khi `/ma reload`, giữ config cũ

### Logging

- Prefix: `[MythicAssets]`
- Level: INFO cho event thường, WARN cho config thiếu, ERROR cho fail thật
- KHÔNG spam console mỗi tick

## 4. Lệnh build / test chuẩn

```bash
./gradlew clean check --no-daemon
```

> Repo dùng `:paper:jar` + `:paper:verifyPluginJar` (không dùng `shadowJar`).

Điều kiện "xanh":

- Build exit 0
- Không có WARNING mới
- Test pass (nếu có)
- `paper/build/libs/MythicAssets-*.jar` tồn tại

## 5. Definition of Done (DoD) cho một task

- [ ] Code chạy, build xanh
- [ ] Có test unit nếu là logic thuần (`core`)
- [ ] Có ít nhất 1 test integration/manual nếu là listener/hook
- [ ] Không thêm dependency mới nếu không cần thiết
- [ ] `docs/ROADMAP.md` cập nhật checkbox
- [ ] `docs/CHANGELOG.md` thêm dòng ngắn
- [ ] Commit message theo format `feat(scope): mô tả ngắn`

## 6. File CẤM sửa bừa (read-only)

Những file sau đã ổn định, chỉ sửa khi task yêu cầu rõ ràng:

- `core/.../pack/PackBuilder.java` (đã đạt ~90%, tất định)
- `core/.../pack/Validator.java` (đã kiểm tra model/cycle/security)
- `core/.../font/SpaceFont.java` (đã chuẩn)
- `paper/.../compat/Compat_*.java` (interface ổn định)

Nếu thấy cần sửa → DỪNG và báo user.

## 7. Khi cần hiểu hành vi chuẩn

Tra cứu theo thứ tự:

1. `reference/itemsadder-4.0.11/<package tương ứng>` — code decompile
2. `docs/FEATURE-MAP.md` — ánh xạ tính năng → class IA gốc → class MythicAssets
3. `local-libs/target.jar` — inspect class list nếu cần

KHÔNG copy code 1-1 (license). Dùng để hiểu spec & edge case, tự viết lại.

## 8. Quy tắc làm việc với AI (cho chính agent)

1. **Vòng 1 (khảo sát):** chỉ đọc, KHÔNG sửa code. Trả về danh sách file sẽ chạm + đề xuất design.
2. **Vòng 2 (plan):** 3-5 bước, mỗi bước 1 file hoặc 1 method. User xác nhận.
3. **Vòng 3 (code):** làm từng bước. Build xanh mới sang bước tiếp.
4. **Vòng 4 (nghiệm thu):** đối chiếu DoD, cập nhật `ROADMAP.md`, `CHANGELOG.md`.
5. **Vòng 5 (commit):** message theo convention.

**Luật sắt:** nếu cần sửa file ngoài scope task → DỪNG, báo user. Không "tiện tay refactor".

## 9. Task ưu tiên hiện tại

Xem `docs/ROADMAP.md`. Sprint hiện tại ghi ở đầu file.

## 10. Liên hệ user

- Báo lỗi: mô tả ngắn + file + dòng + lệnh tái hiện
- Hỏi trước khi làm: mọi quyết định liên quan kiến trúc, dependency mới, thay đổi schema
