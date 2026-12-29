# Prompt: Sprint 2 — Delivery Hardening

Đọc `CLAUDE.md`, `docs/ROADMAP.md` (Sprint 2), `docs/FEATURE-MAP.md` mục "Delivery".
Đọc `paper/pack/EmbeddedHttpServer.java`, `paper/pack/PackDeliveryService.java`,
`paper/listener/PackListener.java` (nếu có).

**Vòng 1 — KHẢO SÁT (chưa sửa):**

- (a) File sẽ chạm
- (b) Config schema hiện có (`config.yml`) — chỗ nào thêm `external-host`, `rate-limit`, `kick-*`, `pack-lock`
- (c) Đề xuất thiết kế cho `RateLimiter` (bucket), `ExternalHostResolver`, `PackLockService`
- (d) Rủi ro: race condition, player disconnect giữa chừng, HTTP timeout

**Vòng 2 — PLAN** → **Vòng 3 — CODE** → **Vòng 4 — NGHIỆM THU**.

DoD Sprint 2: giả lập được 3 trạng thái `PlayerResourcePackStatus` (`DECLINED` / `FAILED_DOWNLOAD` / `SUCCESSFULLY_LOADED`), test rate-limit (11 request → 1 bị chặn), test `external-host` (config set → URL đổi).

Cập nhật `CHANGELOG.md` + tick checkbox.
