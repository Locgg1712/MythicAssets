# Biên bản kiểm chứng MythicAssets v1.0.0

- **Ngày kiểm chứng:** 2026-12-29 (UTC)
- **JDK:** OpenJDK `25.0.5.1` (Ubuntu 24.04 x86_64)
- **Paper server sống:** `paper-26.3-278.jar` (channel `STABLE`, API `26.3.build.278-stable`)
- **Plugin JAR:** `MythicAssets-1.0.0.jar` (`590` entries, `0` forbidden shaded entries)
- **API JAR:** `mythicassets-api-1.0.0.jar` (`70` entries, `0` forbidden shaded entries, `0` SnakeYAML)
- **Core JAR:** `mythicassets-core-1.0.0.jar` (`0` forbidden shaded entries)
- **Sample Addon:** `sample-addon-0.1.0.jar` (biên dịch sạch với `mythicassets-api-1.0.0.jar`)
- **Công cụ tái chạy:** `python3 tools/paper-e2e-verify.py` (dùng `/tmp/mythicassets-paper-e2e`)

## 1. Shift-Left Guard (`v0.11.0` → `v1.0.0`)

Chạy `python3 tools/refactor_guard.py compare .gradle/refactor-baseline-0.11.0.json` — **EXIT 0**:

| Module | Quick | Passed | Optional skips | Lines JaCoCo | Branches JaCoCo | PIT killed |
|---|---:|---:|---:|---:|---:|---:|
| `core` | `81 → 86` | `99 → 104` | `0` | `85.773% → 86.434%` | `66.567% → 67.776%` | `127/136 (93.382%)` |
| `paper` | `33 → 35` | `64 → 66` | `1` (`target.jar`) | `38.934% → 39.182%` | `29.729% → 30.237%` | `58/63 (92.063%)` |

*(Trong lần chạy đầu trên ma trận, phát hiện `Plugin#namespace()` không tồn tại trên Paper `1.21.4`; đã sửa `StandaloneModelEngine` sang `new NamespacedKey(ns, BONE_PDC_PATH)` và xác nhận lại toàn bộ ma trận 5 phiên bản.)*

## 2. Ma trận biên dịch & kiểm thử 5 phiên bản Paper API

| Paper API | Kết quả |
|---|---|
| `1.21.4-R0.1-SNAPSHOT` (Java 21) | ✅ PASS (`verifyPluginJar` + `verifyApiJar`) |
| `26.1.2.build.74-stable` (Java 25) | ✅ PASS (`verifyPluginJar` + `verifyApiJar`) |
| `26.2.build.135-stable` (Java 25) | ✅ PASS (`verifyPluginJar` + `verifyApiJar`) |
| `26.3.build.278-stable` (Java 25, mặc định) | ✅ PASS (`verifyPluginJar` + `verifyApiJar`) |
| `26.4.1.build.93-beta` (Java 25) | ✅ PASS (`verifyPluginJar` + `verifyApiJar`) |

## 3. Kiểm thử sống headless trên Paper `26.3-278` (`P01`–`P05`)

| Mã | Kịch bản | Trạng thái | Bằng chứng thực tế |
|---|---|---|---|
| **P01** | Paper sạch + `MythicAssets-1.0.0.jar` + 4 gói (`shadowmancer_full`, `lantern_festival`, `sunset_raceway`, `standalone_automaton`) | ✅ PASS | Khởi động `28.3s`, `0` ngoại lệ; `/ma validate` → `0 lỗi`; build `b-20261229-200337-520`; `/ma apply --preview` & `/ma apply`; `/ma list` đủ 8 mục; `/ma model list` → `Models (1): standalone_automaton:guardian_golem`; `/ma boss check` → `READY_FALLBACK`; `/ma perf` sạch. |
| **P02** | Nâng cấp chủ đề `shadowmancer_full` → `shadowmancer_ice` (`ICE`), build, diff, review, apply và khởi động lại | ✅ PASS | Áp dụng `b-20261229-200340-419`; sau khi dừng và bật lại server, plugin tự khôi phục `activeBuild=b-20261229-200340-419`. |
| **P03** | Làm hỏng `builds/<b2>/pack.zip` khi server tắt rồi bật lại | ✅ PASS | `BuildStore` phát hiện lệch SHA-256, ghi cảnh báo và tự khôi phục `b-20261229-200337-520` an toàn. |
| **P04** | Gửi 2 lệnh `/ma build` liên tiếp, `/ma reload`, `/ma rollback`, tắt server | ✅ PASS | Khoá single-flight chặn build trùng (`Đang có một tiến trình build khác chạy`), reload/rollback thành công, `onDisable` không phát sinh ngoại lệ. |
| **P05** | HTTP delivery thật + rate-limit `429` + `sample-addon` + nâng cấp trực tiếp từ `v0.4.1`/`v0.9.0` | ✅ PASS | HTTP `HEAD`/`GET` `200`, SHA-256 khớp `9f425d246805...`; burst nhận `429` kèm `Retry-After=1`; `SampleAddonPlugin` bind `MythicAssetsApi` (`items=11, effects=9, bosses=2, emotes=2, cosmetics=2, pets=3, mounts=2, models=1, standaloneEngine=true, betterModel=false, mythicMobs=false`) và nhận `Registry reloaded`; server seed `config.yml` `v0.4.1` + `wardrobe.json` `v0.9.0` khởi động sạch `0` lỗi. |

## 4. Hạng mục còn lại cần client Minecraft đồ họa thật (`G01`–`G03`)

Các kiểm tra bên dưới **chưa** tự động hoá được trên server headless và cần nghiệm thu thủ công bằng client vanilla:

- [ ] **G01**: Kiểm tra góc cầm tay, icon GUI và độ rõ của hiệu ứng `NORMAL` vs `REDUCED` trên client vanilla.
- [ ] **G02**: Chạy trận `Shadow Altar` → `Shadow Knight` với 2 client thật (có BetterModel + MythicMobs và so sánh với chế độ fallback/standalone).
- [ ] **G03**: Nghe và đối chiếu âm thanh trực tiếp (`/ma playsound`) với âm thanh kích hoạt qua kỹ năng.
- [ ] Đo FPS/lưu lượng mạng người xem ở quy mô 10–30–50 người chơi đồng thời và chạy thử địa hình tuyến cưỡi `Duskfang`.
