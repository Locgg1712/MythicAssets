# MythicAssets v4.0.2 · Kết quả xác minh

Ngày: `2026-12-31`  
Nền: `ef19c91` (`v4.0.1`) + cherry-pick `409b1ac` + hoàn thiện `IA-01`, `IA-02`, `IA-03` (`f6b7a6a`) + gỡ bỏ test tùy chọn `local-libs/target.jar` & nâng version lên `4.0.2`.  
Hợp đồng tương thích: `PLUGIN_VERSION = "4.0.2"`, `API_VERSION = "4.0"`, `SCHEMA_VERSION = 1`, `DATA_FORMAT_VERSION = 3`.

## 1. Kết quả kiểm thử, JaCoCo & PIT (`0` test skip)

Lệnh: `./gradlew clean quickCheck check jacocoTestReport mutationTest --no-daemon && python3 tools/refactor_guard.py report` → **PASS (`exit 0`)**

| Module | Quick | Passed | Optional skips | Lines | Branches | PIT killed |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `:core` | 142 | 169 | 0 | **88.07%** | **69.78%** | 126/136 (**92.65%**) |
| `:paper` | 79 | 110 | 0 | **48.32%** | **38.58%** | 58/63 (**92.06%**) |

- Tổng cộng: **279 test pass** (`169` core + `110` paper), **0 fail**, **0 skip** (đã xóa `LocalClasspathTest#localTargetJarIsLoadableWhenPresent` và ngoại lệ skip `target.jar` trong `tools/refactor_guard.py`).
- PIT chỉ đo trên các lớp mục tiêu được chọn trong cấu hình Gradle.

## 2. Kết quả `D01–D09` (`ItemsAdderDictionaryLangTest` + `V401*Test`)

| Ca | Nội dung | Kết quả |
| --- | --- | --- |
| `D01` | 2 tệp phẳng, 2 ngôn ngữ (`VI_VN`, `en`), 3 giá trị, giữ `"001"`/dấu/placeholder, không tạo pack | PASS (`read=3, planned=3, written=0→3, duplicates=0, skipped=0`) |
| `D02–D03` | Thiếu `dictionary-lang` (`en.yml`), locale sai, giá trị hỗn hợp/số (phẳng & lồng) | PASS (`skipped=7, planned=0, written=0, unsupported=5`) |
| `D04` | Trùng khóa giữa phẳng và lồng, không lộ giá trị dịch trong log/checklist | PASS (`read=2, planned=1, written=1, duplicates=1`) |
| `D05` + `-`/`_` | Tương thích từ điển lồng + tách riêng `pt-br.yml` và `pt_br.yml` kèm cảnh báo | PASS (`written=2`) |
| `D06` | Preview chỉ đúng tệp thay/giữ, chặn thiếu `--overwrite`, chặn token cũ khi sửa đích, giữ sibling `custom.yml`, backup & khôi phục | PASS |
| `D07` | Lỗi ghi bản dịch giữa chừng khi đã có backup cả pack lẫn bản dịch | PASS (`applied=false, written=0`, toàn bộ cây thư mục pack & bản dịch khớp byte trước khi chạy) |
| `D08` | Mẫu tổng hợp 9 ngôn ngữ × 111 khóa = 999 giá trị (`_iainternal` → `_common`) + 7 item + 27 font + 1 HUD động + 2 `minecraft_lang_overwrite` + strict abort + build | PASS (`read=999, planned=999, written=999, skipped=0, unsupported=3`, strict không ghi đích, build đạt) |
| `D09` | 9 ca hồi quy `v4.0.1` (`V401DraftAndStudioTest` + `V401EditorAndRenderTest`) | PASS |

## 3. Ma trận Paper API, `sample-addon` & `jar tf`

- Ma trận 5 bản Paper API (`1.21.4-R0.1-SNAPSHOT`, `26.1.2.build.74-stable`, `26.2.build.135-stable`, `26.3.build.278-stable`, `26.4.1.build.93-beta`): xác minh trên mã `f6b7a6a` (trước khi nâng version string) và được CI GitHub Actions xác minh lại toàn bộ 5/5 trên commit phát hành `v4.0.2`.
- `examples/sample-addon` (`../../gradlew clean build --no-daemon`): **PASS** (`sample-addon-0.1.0.jar`).
- `MythicAssets-4.0.2.jar`: **676 entries**, **0 forbidden**.
- `mythicassets-api-4.0.2.jar`: **76 entries**, **0 forbidden**.

### SHA-256 (bản build cục bộ `4.0.2`)

```text
db86e220cb3d80273fa8030d85964ee33623561fb08e1d35ee865dc1c274bbcc  core/build/libs/mythicassets-core-4.0.2.jar
ce32259e47de490ee0a3ad11918aa9718a77a0152b13de29e0671b874ebb427e  paper/build/libs/mythicassets-api-4.0.2.jar
d23cb8f00748f31ff4a2e4ed0b76fa1cbc0146f300ff512c6595914ec7b977e1  paper/build/libs/MythicAssets-4.0.2.jar
5b16a21d5287bdd619a73a04b19836de8abf6b39a988eeaeffeccc3fdf190f03  examples/sample-addon/build/libs/sample-addon-0.1.0.jar
```

## 4. Kiểm thử trực tiếp trên Paper `26.3-278` headless (`P01–P09`)

Lệnh: `python3 tools/paper-e2e-verify.py` → **ALL `P01–P09` PASS (`exit 0`)** trên mã `f6b7a6a` (boot `33.6s`, `BBModel audit: 0 lỗi, 0 cảnh báo`, `Creator Studio ready | ... | signer=HmacSHA256`, `SampleAddon` bind `apiVersion=4.0, capStandalone=true, lang=vi, caps=7`, nâng cấp trực tiếp `v0.4.1`–`v2.0.0` → `v4.0.1`, live `R09a` OK, `P06–P09` PASS).

## 5. Ghi chú phát hành

- Đã gỡ bỏ test tùy chọn `local-libs/target.jar` (`LocalClasspathTest#localTargetJarIsLoadableWhenPresent`) và bỏ cổng kiểm thử thủ công với gói thương mại ItemsAdder `4.0.11` theo yêu cầu trước khi phát hành `v4.0.2`.
- Kiểm thử đồ họa/đa tài khoản trên client Minecraft thật vẫn là mục kiểm tra tùy chọn sau phát hành.
