# Prompt: Khởi động Sprint 1 — Protection Hooks

Dán cho AI (Claude / Cursor / Codex / Antigravity):

---

Đọc `CLAUDE.md`, `docs/ARCHITECTURE.md`, `docs/CONVENTIONS.md`, `docs/ROADMAP.md` (phần Sprint 1).
Đọc `docs/FEATURE-MAP.md` mục "Hooks".
Đọc `reference/itemsadder-4.0.11/` phần hook tương ứng (tìm class liên quan protection/region).
Đọc code hiện có trong `paper/hook/` và `paper/listener/BlockListener.java` + `FurnitureListener.java`.

**Vòng 1 — KHẢO SÁT (chưa sửa code):**
Trả về:

- (a) Danh sách file sẽ chạm (đường dẫn đầy đủ)
- (b) Interface / hook hiện có (nếu có)
- (c) Đề xuất thiết kế tối thiểu cho `ProtectionHook` + 3 impl + fallback
- (d) Rủi ro về compat (1.21.4 vs 26.x) và soft-depend
- (e) Câu hỏi cho user (nếu cần)

CHƯA ĐƯỢC SỬA CODE. Chỉ báo cáo.

---

Sau khi user xác nhận, chạy **Vòng 2 — PLAN** (3-5 bước), rồi từng bước:

- Code bước
- Chạy `./gradlew :core:test :paper:compileJava`
- Build xanh mới sang bước tiếp
- Nếu fail → sửa, KHÔNG bỏ qua

**Nghiệm thu:** đối chiếu DoD từng task trong `ROADMAP.md` Sprint 1, tick checkbox, ghi `CHANGELOG.md`.
