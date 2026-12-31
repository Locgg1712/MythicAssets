# MythicAssets v3.1.2 → v4.0.0 · Kế hoạch cải tiến, Creator Studio và xác minh

> Xem [bản vá v4.0.1](KE-HOACH-CAI-TIEN-V4.0.1.md) để theo dõi bảy vấn đề phát hiện sau phát hành. Phần dưới lưu lại lộ trình v4.0.0.

**Mốc xuất phát:** [`v3.1.1` tại `4e82257`](https://github.com/Locgg1712/MythicAssets/tree/4e82257) (đã vá toàn bộ 4 lỗ hổng trong đánh giá độc lập `v3.1.0` `1b525cf` và cải tiến lấy mẫu MSPT `I05`).

**Nguyên tắc bất biến:**
- Giữ `MythicAssetsCore.SCHEMA_VERSION = 1` và `FormatCompatibilityMatrix.DATA_FORMAT_VERSION = 3` để toàn bộ pack, 5 kho dữ liệu JSON và cơ chế chặn ghi `formatVersion: 4` tương thích ngược 100%.
- Giữ `core/` 100% không phụ thuộc Bukkit/Paper (bytecode Java 21) và `paper/` tương thích Paper `1.21.4`–`26.4.1-beta`, 0 hard dep, 0 shaded class cấm.
- Không sửa `fixtures/packs/shadowmancer*`. Mọi thay đổi phải vượt `refactor_guard.py compare .gradle/refactor-baseline-3.1.1.json`, ma trận 5 Paper API, `sample-addon`, kiểm tra shading JAR và live headless Paper `26.3-278` (`P01`–`P09`).

## Lộ trình các mốc

| Mốc | Trọng tâm | Mã kiểm thử | Điều kiện hoàn tất |
| --- | --- | --- | --- |
| **v3.1.2** | Kiểm thử tích hợp `P06`–`P09`, benchmark cache, kiểm chứng draft lock & MSPT | `B01`, `P06`–`P09` | Benchmark `100` & `500` item khớp SHA-256 & restamp `buildId`; `P01`–`P09` pass trên Paper `26.3-278` sống |
| **v3.2** | Tối ưu hiệu năng & kiểm chứng tải showcase | `S01`–`S05` | `PerformanceBudgetGuard`, `PoseCache` LRU dùng chung trên `StandaloneModelEngine`, bảo toàn telegraph chiến đấu ở mọi mức LOD, stress test 50 người chơi |
| **v3.3** | GUI Editor, Visual Preview & Blockbench Offline Validator | `E41`–`E44` | `VisualEditorSession` (undo/reset/diff/save draft qua `DraftLockStore`), `BbModelExportValidator` ngoại tuyến (`/ma model audit`), `CreatorEditorGui` (`/ma editor`) |
| **v3.4** | Mở rộng Migration, tương thích đa plugin & SDK `v4` | `M41`–`M44` | Chuyển đổi bảo thủ `huds:` tĩnh từ ItemsAdder (không làm hỏng `V3-01`/`R09a`), `formatMigrationChecklist`, SDK discovery (`supportedCapabilities`, `canTriggerEffect`, `isModelReady`, `getLanguage`, `hasActiveBuild`) |
| **v4.0.0** | Creator Studio khép kín & hệ sinh thái phân phối có chữ ký | `V61`–`V63` | `CatalogBundleSigner` (HMAC-SHA256 constant-time), `CreatorStudioPipeline` (scaffold → audit → package/sign → publish nguyên tử), `/ma studio`, nâng `PLUGIN_VERSION="4.0.0"` / `API_VERSION="4.0"` và xác minh toàn phần |

## Giới hạn môi trường tự động (cần nghiệm thu thủ công sau)
- Đồ họa vanilla client (`G01`–`G03`), tỉ lệ thị giác `1:2:4` của `guardian_golem`, hoạt ảnh cổng/boss trong game, emote đôi/nhóm và xe `1–4` ghế với 2–4 client thật.
- Đo FPS client và MSPT server thật ở tải dài hạn (`L31`–`L34`) và kiểm thử chạy song song cùng ItemsAdder, BetterModel, MythicMobs thật.
