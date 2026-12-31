# MythicAssets v4.0.2 (chưa gắn tag) · Kết quả kiểm thử

Ngày: `2026-12-31`  
Nền: `ef19c91` (`v4.0.1`) + cherry-pick `409b1ac` + hoàn thiện `IA-01`, `IA-02`, `IA-03`.  
Giữ nguyên: `PLUGIN_VERSION = "4.0.1"` (chỉ tăng khi phát hành/gắn tag), `API_VERSION = "4.0"`, `SCHEMA_VERSION = 1`, `DATA_FORMAT_VERSION = 3`.

## 1. Kết quả `refactor_guard.py` (so với baseline `.gradle/refactor-baseline-4.0.1.json`)

Lệnh: `python3 tools/refactor_guard.py compare .gradle/refactor-baseline-4.0.1.json` → **PASS (`exit 0`)**

| Module | Quick | Passed | Optional skips | Lines (v4.0.1 → hiện tại) | Branches (v4.0.1 → hiện tại) | PIT killed |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `:core` | 142 | 169 | 0 | 87.912% → **88.069%** (+0.157%) | 69.606% → **69.782%** (+0.176%) | 126/136 → **127/136 (93.382%)** |
| `:paper` | 79 | 110 | 1 (`target.jar`) | 48.324% → **48.324%** | 38.585% → **38.585%** | 58/63 (**92.063%**) |

- Tổng cộng: **279 test pass** (`169` core + `110` paper), **0 fail**, **1 skip tùy chọn** (`LocalClasspathTest#localTargetJarIsLoadableWhenPresent` cần `local-libs/target.jar`).
- `core` `java_lines`: `18757 → 18902` (`+145`), `jar_bytes`: `553143 → 556336` (`+3193`).
- `paper` `java_lines`: `16596 → 16596` (`+0`), `jar_bytes`: `1297684 → 1300877` (`+3193`).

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

## 3. Ma trận 5 bản Paper API, `sample-addon` & `jar tf`

| Phiên bản Paper API | Kết quả `:paper:apiJar :paper:jar` |
| --- | --- |
| `1.21.4-R0.1-SNAPSHOT` | PASS |
| `26.1.2.build.74-stable` | PASS |
| `26.2.build.135-stable` | PASS |
| `26.4.1.build.93-beta` | PASS |
| `26.3.build.278-stable` | PASS |

- `examples/sample-addon`: **PASS** (`sample-addon-0.1.0.jar`).
- `MythicAssets-4.0.1.jar`: **676 entries**, **0 forbidden**.
- `mythicassets-api-4.0.1.jar`: **76 entries**, **0 forbidden**.

### SHA-256 (bản build cục bộ, chưa nâng số version)

```text
902e27cca7dc7dfc39be1c1950f529ca6e8de64e26e705641bd1e118cdbd4445  core/build/libs/mythicassets-core-4.0.1.jar
ce32259e47de490ee0a3ad11918aa9718a77a0152b13de29e0671b874ebb427e  paper/build/libs/mythicassets-api-4.0.1.jar
99839ea5f4978d09906cc231704b1790343fb8f6f55e7ea0482c593815db5f50  paper/build/libs/MythicAssets-4.0.1.jar
5b16a21d5287bdd619a73a04b19836de8abf6b39a988eeaeffeccc3fdf190f03  examples/sample-addon/build/libs/sample-addon-0.1.0.jar
```

## 4. Kiểm thử trực tiếp trên Paper `26.3-278` headless (`P01–P09`)

Lệnh: `python3 tools/paper-e2e-verify.py` → **ALL `P01–P09` PASS (`exit 0`)** trên `MythicAssets-4.0.1.jar` + `sample-addon-0.1.0.jar` (boot `33.6s`, `BBModel audit: 0 lỗi, 0 cảnh báo`, `Creator Studio ready | ... | signer=HmacSHA256`, `SampleAddon` bind `apiVersion=4.0, capStandalone=true, lang=vi, caps=7`, nâng cấp trực tiếp `v0.4.1`–`v2.0.0` → `v4.0.1`, live `R09a` OK, `P06–P09` PASS).

## 5. Giới hạn & việc còn lại trước khi phát hành tag `v4.0.2`

- Kiểm thử `D08` dùng dữ liệu tổng hợp mô phỏng cấu trúc 9 ngôn ngữ / 999 giá trị; chưa chạy lại trực tiếp trên gói thương mại ItemsAdder 4.0.11 có giấy phép trong VM này.
- Chưa chạy kiểm thử thủ công với 2+ tài khoản Minecraft thật, client đồ họa, và các plugin thương mại (`BetterModel`, `MythicMobs`, `ItemsAdder`).
- Phiên bản plugin vẫn giữ `4.0.1`; chỉ nâng lên `4.0.2` và gắn tag khi người dùng quyết định phát hành.
