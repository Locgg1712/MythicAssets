# MythicAssets — AI Development Kit

Bộ file để AI phát triển tiếp MythicAssets từ 45% → 90% nhu cầu production.

## Cài đặt

```bash
# Giải nén vào root repo
unzip mythicassets-ai-kit.zip -d /home/antigravity/Locgg1712/MythicAssets/

# Thêm vào .gitignore (nếu chưa)
echo "reference/" >> .gitignore
```

## Bước tiếp theo (theo thứ tự)

1. Decompile `target.jar` — chạy `prompts/00-decompile.md`
2. Đọc `CLAUDE.md` — hiểu luật dự án
3. Sprint 1 — chạy `prompts/01-sprint1-worldguard.md`
4. Sprint 2 — chạy `prompts/02-sprint2-delivery.md`
5. Sprint 3 — chạy `prompts/03-sprint3-emoji-blocks.md`
6. Sprint 4 — chạy `prompts/04-sprint4-importer.md`

## Cấu trúc kit

```text
CLAUDE.md                    ← luật dự án cho AI (đọc đầu tiên)
docs/
├── ARCHITECTURE.md          ← sơ đồ + luồng chính
├── CONVENTIONS.md           ← naming, error handling, commit
├── COMPAT-MATRIX.md         ← 1.21.4 / 26.x, API nào dùng qua Compat
├── ROADMAP.md               ← task list + checkbox (nguồn sự thật)
├── FEATURE-MAP.md           ← IA class ↔ MythicAssets class
└── CHANGELOG.md             ← ghi chú thay đổi
prompts/
├── 00-decompile.md          ← chạy trước tiên
├── 01-sprint1-worldguard.md
├── 02-sprint2-delivery.md
├── 03-sprint3-emoji-blocks.md
└── 04-sprint4-importer.md
```

## Nguyên tắc

- Mỗi phiên AI: đọc `CLAUDE.md` → `ROADMAP.md` → task hiện tại → vòng 5 bước
- Không sửa file ngoài scope
- Build xanh mới sang bước tiếp
- Xong task → tick checkbox + `CHANGELOG.md` + commit

## Sau mỗi sprint

- Review diff với user
- Cập nhật `ROADMAP.md` (sang sprint kế)
- Nếu phát sinh quy ước mới → thêm vào `CLAUDE.md` / `CONVENTIONS.md`
