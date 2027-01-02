# MythicAssets v4.1.0 · Kết quả xác minh

Ngày: `2027-01-02`  
Nền: `5da6fb3` (`v4.0.2`)  
Hợp đồng tương thích: `PLUGIN_VERSION = "4.1.0"`, `API_VERSION = "4.1"`, `SCHEMA_VERSION = 1`, `DATA_FORMAT_VERSION = 3`.

## 1. Kết quả kiểm thử, JaCoCo & PIT (`0` test skip)

Lệnh: `./gradlew quickCheck check jacocoTestReport mutationTest --no-daemon && python3 tools/refactor_guard.py compare /tmp/ma-baseline-4.0.2.json` → **PASS (`exit 0`)**

| Module | Quick | Passed | Optional skips | Lines | Branches | PIT killed |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `:core` | 147 | 174 | 0 | **88.18%** | **69.78%** | 127/136 (**93.38%**) |
| `:paper` | 82 | 113 | 0 | **49.92%** | **39.40%** | 58/63 (**92.06%**) |

So với baseline `v4.0.2` (`core`: 88.069% line / 69.782% branch; `paper`: 48.324% line / 38.585% branch):
- **Tổng cộng:** `287` test pass (`174` core + `113` paper), `0` fail, `0` skip.
- `:paper` Line tăng **+1.60%**, Branch tăng **+0.81%**.
- PIT chỉ đo trên các lớp mục tiêu được chọn trong cấu hình Gradle.

## 2. Ma trận 5 phiên bản Paper API, `sample-addon` & kiểm toán `jar tf`

| Phiên bản Paper API | Kết quả | Plugin JAR | API JAR |
| --- | --- | --- | --- |
| `1.21.4-R0.1-SNAPSHOT` | **PASS** | `698` entries, `0` forbidden | `81` entries, `0` forbidden |
| `26.1.2.build.74-stable` | **PASS** | `698` entries, `0` forbidden | `81` entries, `0` forbidden |
| `26.2.build.135-stable` | **PASS** | `698` entries, `0` forbidden | `81` entries, `0` forbidden |
| `26.4.1.build.93-beta` | **PASS** | `698` entries, `0` forbidden | `81` entries, `0` forbidden |
| `26.3.build.278-stable` (mặc định) | **PASS** | `698` entries, `0` forbidden | `81` entries, `0` forbidden |

- `examples/sample-addon`: build **PASS** trên cả Paper `1.21.4-R0.1-SNAPSHOT` (`--release 21`) và `26.3.build.278-stable` (`--release 25`).
- Sửa lỗi tương thích ngược phát hiện bởi ma trận `1.21.4`: `CustomCropManager` dùng `new NamespacedKey(safeName, "ma_crops")` thay vì overload `NamespacedKey(Plugin, String)` vốn gọi `Plugin#namespace()` chỉ có trên Paper `26.x`.

### SHA-256 (bản build cục bộ `4.1.0`)

```text
dce30d83db4b2a7cbc0dbeb0742dd4958a4cace9e59bf5fa4747e3b56c6f1d58  core/build/libs/mythicassets-core-4.1.0.jar
f49ffd1411206b803eb8a0035018cf06d7ba1613ef8997a360c8d3f1775315e2  paper/build/libs/mythicassets-api-4.1.0.jar
5d905369d2e5ec71ac4a564e91f35320d8d42e9369f634172d68284c6ea70aad  paper/build/libs/MythicAssets-4.1.0.jar
5b16a21d5287bdd619a73a04b19836de8abf6b39a988eeaeffeccc3fdf190f03  examples/sample-addon/build/libs/sample-addon-0.1.0.jar
```

## 3. Phạm vi chưa kiểm thử trong môi trường headless

- VM này không có Paper server live JAR sẵn để chạy `tools/paper-e2e-verify.py`, không có client Minecraft đồ họa thật (`G01–G03`), và không kiểm thử đa người chơi thật (đặt/thu hoạch crop đồng thời, render font `.ttf`/`.otf` thực tế trên client, sinh chunk thực tế bằng `WorldGenManager`). Những hạng mục này cần nghiệm thu thủ công trên máy chủ thử nghiệm.
