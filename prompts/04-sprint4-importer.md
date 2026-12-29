# Prompt: Sprint 4 — ItemsAdder Importer

Đọc `CLAUDE.md`, `docs/ROADMAP.md` (Sprint 4), `docs/FEATURE-MAP.md`.
Đọc `reference/itemsadder-4.0.11/` để hiểu schema config IA 4.x:

- `Items/` — item definition
- `Blocks/` — block definition
- `Furniture/` — furniture
- `Fonts/` — font

Đọc `paper/hook/ItemsAdderBridge.java` (hiện đọc item).

**Vòng 1 — KHẢO SÁT:**

- (a) IA 4.0.11 config path: `plugins/ItemsAdder/data/...` — cấu trúc thư mục?
- (b) Trường nào của IA map sang trường nào của MythicAssets? (bảng)
- (c) Phần nào IA có mà MythicAssets chưa → bỏ qua + log warn
- (d) Import flow: `ItemsAdderImporter.importAll(Path iaDir, Path maDir)`
- (e) Rủi ro: id trùng, version mismatch

**Vòng 2 — PLAN** → **Vòng 3 — CODE** → **Vòng 4 — NGHIỆM THU**.

DoD:

- Chạy `/ma import itemsadder` → đọc `plugins/ItemsAdder/` → ghi `plugins/MythicAssets/`
- Log: `Imported X items, Y blocks, Z furniture, W fonts`
- Test trên server thật có IA 4.0.11
- Docs `importer.md` — mapping table

Cập nhật `CHANGELOG.md` + tick checkbox.
