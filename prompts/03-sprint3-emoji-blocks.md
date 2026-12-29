# Prompt: Sprint 3 — Emoji + Block Tools

Đọc `CLAUDE.md`, `docs/ROADMAP.md` (Sprint 3), `docs/FEATURE-MAP.md`.
Đọc `core/font/SpaceFont.java`, `core/font/FontReplacer.java` (hoặc file tương đương),
`paper/listener/ChatListener.java`, `paper/listener/BlockListener.java`.

**Vòng 1 — KHẢO SÁT:**

- (a) `FontReplacer.replace(String)` hiện đã có? Nếu chưa → tạo interface trước, mọi chỗ dùng chung.
- (b) Liệt kê 5 event listener cần thêm (Sign / Anvil / Book / Inventory title / Scoreboard)
- (c) `BlockListener`: hiện xử lý break thế nào? Chỗ nào chèn tool/tier + fortune/silk + loot table?
- (d) Config schema cho `drops[]` + `tool{}` — cần thêm field nào?

**Vòng 2 — PLAN** → **Vòng 3 — CODE** → **Vòng 4 — NGHIỆM THU**.

DoD:

- 5 event emoji có listener + test
- `FontReplacer` test 5 case (emoji đầu, giữa, cuối, nhiều emoji, không emoji)
- Block break: đúng tool → drop theo loot; sai tool → cancel + message (nếu config)
- Fortune level N → drop × (1 + N×0.5) (hoặc công thức config)
- Silk touch → drop block item

Cập nhật `CHANGELOG.md` + tick checkbox.
