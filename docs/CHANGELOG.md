# Changelog

Format: `## YYYY-MM-DD — Sprint X`
Mỗi dòng: `- [feat/fix/refactor] (scope): mô tả ngắn`

## 2027-01-02 — [v4.1.0](https://github.com/Locgg1712/MythicAssets/releases/tag/v4.1.0)

- [feat] (fonts,core): bổ sung `TtfFontDefinition` và `TtfFontPackager` đóng gói font `.ttf`/`.otf` (`ttf_fonts:` trong `pack.yml`), kiểm tra magic bytes SFNT/TTC (`0x00010000`, `OTTO`, `true`, `typ1`, `ttcf`), giới hạn 16 MiB, chặn path traversal và phát sinh tất định `assets/<ns>/font/<id>.json` kèm tùy chọn `skip` / `default_fallback`.
- [feat] (crops,core,paper): bổ sung `CropDefinition`, `CropGrowthEngine` và `CustomCropManager` (`crops:` trong `pack.yml`) lưu trạng thái bằng chunk PDC (`ma_crops`), hiển thị nhiều giai đoạn qua `ItemDisplay`, kiểm tra đất/ánh sáng/world/vùng bảo vệ, bone meal, tăng trưởng theo tick có ngân sách (`crops.max-checks-per-tick`), thu hoạch/trồng lại bằng chuột phải, nhổ gốc khi phá block/đất dưới, chặn piston và xử lý nổ sạch display.
- [feat] (worldgen,core,paper): bổ sung `WorldGenPopulatorDefinition`, `WorldGenPlanner` (`ORE`/`SURFACE`/`CAVE`/`TREE`, tất định theo seed/salt/chunk, giới hạn chặt trong ranh giới chunk `16x16`), `WorldGenManager` và `MythicWorldGenPopulator` lập lịch trong `LimitedRegion` rồi hiện thực hóa custom block an toàn trên luồng chính khi `ChunkLoadEvent`.
- [fix] (studio,security,compat): gia cố `CreatorStudioPipeline` (`isSafeSegment` chặn traversal `packId`/`version`, containment trong `studio-dist`, bắt buộc khớp `entry.version()` với `manifest.version()`, bổ sung `verifyArchive(...)`), chạy `/ma studio audit|package` async kèm `lifecycleEpoch` guard khi server đang chạy (fallback inline trong test headless), cấp quyền POSIX `0600` cho `studio-signing.key`, redact signing key trong `SupportBundleGenerator`, và bảo vệ `ttf_fonts`/`crops`/`worldgen` trong `ItemsAdderImporter` (`ALL_REGISTRY_SECTIONS`).
- [fix] (compat,paper): tạo `NamespacedKey` từ `plugin.getName()` trong `CustomCropManager` và kiểm tra trực tiếp `AIR`/`CAVE_AIR`/`VOID_AIR` thay vì `Material#isAir()` để tương thích ngược sạch từ Paper `1.21.4` đến `26.4.1-beta` và không kích hoạt `Registry.<clinit>` khi chạy headless.
- [feat] (api,cli): nâng `PLUGIN_VERSION = "4.1.0"`, `API_VERSION = "4.1"` (giữ nguyên `SCHEMA_VERSION = 1`, `DATA_FORMAT_VERSION = 3`); bổ sung `default` methods `listCropIds()`, `listWorldGenIds()`, `listTtfFontIds()`, `getCropAt(Block)`, `plantCustomCrop(Location, AssetId)`, capabilities `"crops"`, `"worldgen"`, `"ttf_fonts"`, và mở rộng `/ma list` & `/ma status`.
- [test] (core,paper): thêm `V41BacklogAndStudioHardeningCoreTest` và `V41CropsWorldGenAndStudioPaperTest`; cập nhật `V40CreatorStudioAndEcosystemCoreTest` ký lại manifest `1.1.0` đúng chuẩn. Xem [verification-v4.1.0.md](verification-v4.1.0.md).

## 2026-12-31 — [v4.0.2](https://github.com/Locgg1712/MythicAssets/releases/tag/v4.0.2)

- [fix] (importer,IA-01): hỗ trợ từ điển phẳng ItemsAdder qua `info.dictionary-lang` (cherry-pick từ `409b1ac`), giữ nguyên số 0 ở đầu/dấu tiếng Việt/placeholder, không tự suy ngôn ngữ từ tên tệp, kiểm tra chặt mã locale & giá trị chuỗi cho cả dạng phẳng lẫn dạng lồng, giữ riêng biến thể `pt-br` và `pt_br` kèm cảnh báo.
- [fix] (importer,IA-02): liệt kê chính xác tệp bản dịch sẽ thay và tệp sibling được giữ khi preview ghi đè; giữ nguyên tệp do tác giả tự viết khi `--overwrite`; từ chối vô điều kiện mọi `confirmedPlanToken` không khớp kể cả khi chỉ tệp dịch đích đổi sau preview; kiểm chứng rollback toàn bộ cây thư mục pack + bản dịch khi lỗi giữa chừng có backup sẵn.
- [fix] (importer,IA-03): tách bộ đếm `dictionary_read`, `dictionary_planned`, `dictionary_written`, `dictionary_duplicates`, `dictionary_skipped` trong `formatSummary()` và `formatMigrationChecklist()`; không lộ giá trị bản dịch trong cảnh báo trùng khóa; báo rõ lý do cho `minecraft_lang_overwrite`, HUD động và từ điển lỗi.
- [test] (core,paper): mở rộng `ItemsAdderDictionaryLangTest` cho `D01–D08`; gỡ bỏ test tùy chọn `LocalClasspathTest#localTargetJarIsLoadableWhenPresent` (`local-libs/target.jar`) và ngoại lệ skip tương ứng trong `tools/refactor_guard.py` để toàn bộ suite chạy 0 skip. Giữ API `4.0`, schema `1`, định dạng dữ liệu `3`. Xem [verification-v4.0.2.md](verification-v4.0.2.md).

## 2026-12-31 — [v4.0.1](https://github.com/Locgg1712/MythicAssets/releases/tag/v4.0.1)

- [fix] Editor giữ revision lúc mở, báo xung đột, chỉ xác nhận sau khi ghi thành công và khôi phục sáu trường khi mở lại.
- [fix] Studio từ chối đóng gói thư mục thiếu `pack.yml` hoặc không được loader nạp. Tạo nháp trùng tệp không làm mất nội dung.
- [fix] Model cập nhật tư thế và display khi thay build. AURA trang trí tuân theo cùng chính sách giảm tải khi kiểm tra và khi hiển thị.
- [test] Thêm chín ca hồi quy cho [bảy vấn đề của v4.0.0](KE-HOACH-CAI-TIEN-V4.0.1.md). Giữ API 4.0, schema pack 1 và định dạng dữ liệu 3.

## 2026-12-30 — v4.0.0 (Creator Studio, Signed Pack Catalog & Ecosystem SDK v4)

- [feat] (catalog,security): thêm `CatalogBundleSigner` ký và xác minh hằng thời gian (`HmacSHA256`, `MessageDigest.isEqual`) cho gói phân phối `.zip` + manifest JSON
- [feat] (studio): thêm `CreatorStudioPipeline` (`scaffoldDraft`, `auditPack`, `packageAndSign` xác định + lọc phần mở rộng bị cấm, `publishToCatalog` nguyên tử có kiểm tra chữ ký/archive/phụ thuộc) và lệnh `/ma studio <status|audit <pack>|package <pack> [version]>`
- [feat] (compat,api): nâng `PLUGIN_VERSION = "4.0.0"`, `API_VERSION = "4.0"` (giữ nguyên `SCHEMA_VERSION = 1` và `DATA_FORMAT_VERSION = 3` để tương thích 100% pack/kho dữ liệu cũ)
- [test] (core,paper,e2e): thêm `V40CreatorStudioAndEcosystemCoreTest`, `V40StudioCommandPaperTest`, mở rộng `paper-e2e-verify.py` (`P01` `ma studio status` + `ma model audit`, `P05b` `lang=`/`caps=`). Xem [verification-v4.0.0.md](verification-v4.0.0.md).

## 2026-12-30 — v3.4 (IA HUD Migration Expansion & SDK v4 Discovery)

- [feat] (importer): bổ sung `convertHuds` bảo thủ (chuyển `ACTIONBAR`/`BOSSBAR` tĩnh có `template`/`text`/`display_text`; giữ HUD rỗng, thiếu template hoặc HUD động/scripted trong `unsupportedFields` để không tái phát `V3-01`/`R09a`) và `ItemsAdderImporter.formatMigrationChecklist(ImportReport)`
- [feat] (api,examples): thêm các `default` method tương thích ngược trên `MythicAssetsApi` (`supportedCapabilities()`, `canTriggerEffect(AssetId)`, `isModelReady(AssetId)`, `getLanguage()`, `hasActiveBuild()`); cập nhật `examples/sample-addon` lắng nghe `MythicNpcInteractEvent` và ghi log `lang=`/`caps=`

## 2026-12-30 — v3.3 (Creator Editor GUI & Offline `.bbmodel` Validator)

- [feat] (author,gui): thêm `VisualEditorSession` (undo/reset/diff/xuất YAML/lưu lạc quan vào `DraftLockStore`) và `CreatorEditorGui` (`/ma editor <effect|model|stopall> [draftId]`)
- [feat] (bbmodel): thêm `BbModelExportValidator` kiểm tra resolution lũy thừa của 2 / `>256`, cube vượt `[-16, 32]`, xoay đa trục, `unsupportedFeatures`, `scale` lỗi và thiếu `anchors`; nối lệnh `/ma model audit <modelId>`

## 2026-12-30 — v3.2 (PoseCache & PerformanceBudgetGuard)

- [feat] (perf,bbmodel): thêm `PerformanceBudgetGuard` (phân băng khoảng cách, bảo toàn telegraph chiến đấu dưới `REDUCED_FAR`/`COMBAT_ONLY`) và `PoseCache` (LRU 512 mục có bộ đếm hit/miss/eviction); nối vào `StandaloneModelEngine` và `EffectManager` cùng kiểm thử tải 50 rig

## 2026-12-30 — v3.1.2 (Cache Benchmark & Live Paper E2E P06–P09)

- [test] (core,e2e): thêm `V312CacheBenchmarkAndDraftCoreTest` (`B01` 100 & 500 item + drift `DraftLockStore`) và mở rộng `tools/paper-e2e-verify.py` với `P06`–`P09` chạy trực tiếp trên Paper `26.3-278`

## 2026-12-30 — v3.1.1 (Vá 4 lỗ hổng đánh giá độc lập v3.1.0 & Cải tiến MSPT I05)

- [fix] (data,paper,P0,V3-02): `MythicAssetsPlugin#evaluateDataCompatibility` giữ khóa ghi trong suốt quá trình kiểm tra (`DataMigrationDryRunner.validateStoresReadOnly`) và nạp lại cả 5 kho từ đĩa; chỉ mở khóa khi cả 5 kho đọc sạch, tránh ghi đè dữ liệu vừa phục hồi (`boss_kills=41 → 42`) và giữ khóa nếu kho lỗi
- [fix] (compat,core,P0,V3-02): `DataMigrationDryRunner` kiểm tra số nguyên chính xác (từ chối `3.5`, chuỗi, ngoài miền) cho cả cấp gốc lẫn từng mục `stores.<file>.formatVersion` (khóa ghi khi `storeVer > 3` hoặc `storeVer > rootVer`, kiểm tra kiểu `stores`)
- [fix] (importer,P1,V3-01): `ItemsAdderImporter` bắt buộc phải có `--confirm <planToken>` khác rỗng và khớp mỗi khi thao tác ép ghi (`--force-partial`) làm mất ID; `computePlanFingerprint` băm toàn bộ tệp hiện có trong thư mục pack đích và `translations-import/<ns>/` (phát hiện thay đổi PNG đích sau preview)
- [fix] (importer,P1,V3-08): pre-flight kiểm tra xung đột & quyền ghi của `translations-import/` (chặn ghi đè chỉnh sửa thủ công khi thiếu `--overwrite`, sao lưu vào `backupDirs` khi có `--overwrite`, chặn tệp thường cản trở thư mục mà không ném ngoại lệ), stage và commit hợp nhất cả `packs/` và `translations-import/` trong cùng giao dịch có rollback toàn phần
- [fix] (perf,I05): `TickMetricsTracker` bổ sung chế độ `avg-only` (`recordServerAvgOnlyMs`) không bịa `p95`/`p99` khi Paper chỉ trả `getAverageTickTime()`; bộ lấy mẫu `paper.getTickTimes` ghi tối đa 20 mẫu gần nhất mỗi chu kỳ 20 tick thay vì chỉ `arr[0]`
- [test] (core,paper): đưa toàn bộ ca kiểm thử hồi quy từ đánh giá độc lập (`ReleaseReviewTest`, `Import31`) vào `V31FixesAndHardeningCoreTest` và `V31FixesAndIntegrationPaperTest`. *(Xác minh headless JVM, JaCoCo, PIT, review ZIP, sample-addon & ma trận 5 bản Paper API; kiểm thử server/client thật `P06–P10` chưa chạy trong CI headless.)*

## 2026-12-30 — v3.1.0 (Sửa lỗi V3-01..V3-08 & Tích hợp Paper I01..I05)

- [fix] (importer,V3-01): `ItemsAdderImporter` kiểm tra đủ 17 nhóm registry (`items`..`entities`), chặn ghi đè khi đích không đọc được/sai định dạng YAML, chặn mọi thao tác làm mất ID theo mặc định, bổ sung `planFingerprint` / `--confirm <planToken>`, và xác thực staging cùng toàn bộ sibling pack trước khi commit
- [fix] (data,paper,V3-02,I01): kiểm tra `DataMigrationDryRunner.inspectReadOnly(dataDir)` fail-closed trước khi nạp/ghi cả 5 kho trong `onEnable()` và `reloadPluginConfig()`, khóa ghi xuyên suốt `PlayerStatsStore`, `RewardLedger`, `MountOwnershipStore`, `PetCollectionStore`, `PlayerWardrobeStore`, `WardrobeManager`, `PetManager`, `MountManager`, `BossEncounterManager`, `/ma stats`, `/ma emote favorite`, API `isDataWriteLocked()` và capability `data_write`
- [fix] (schema,api,V3-03): đồng nhất `MythicAssetsApi.schemaVersion()` với `MythicAssetsCore.SCHEMA_VERSION` (`1`), nâng `API_VERSION` lên `"3.1"`, cải thiện thông báo `E_SCHEMA_INVALID` kèm giá trị nhận được và cách sửa
- [fix] (author,V3-04,I02): `ThemePaletteSwapper.activateDraft` và `restoreBackup` xác thực toàn bộ cây pack ứng viên (gồm sibling packs + `importsDir`) trước khi thay thế; nối `DraftLockStore` bền vững (`draft-locks.json`, `verifyContentSha`) và `namespaceMutationLock` vào `/ma author` và `/ma import`
- [fix] (migration,V3-05): `DataMigrationDryRunner` kiểm tra tất cả kho trước khi ghi, chỉ dọn tệp tạm do chính công cụ sở hữu (không xóa `unrelated.tmp`), và sao lưu theo từng lần chạy tại `.migration-backups/run-<timestamp>/` + `manifest.json` (giữ `.bak` tương thích ngược)
- [fix] (catalog,V3-06): bổ sung `PackCatalogIndex.loadValidated` (bắt JSON lỗi/rỗng/ID trùng) và `PackDependencyResolver.UninstallStatus` (`SAFE`, `BLOCKED_DEPENDENTS` trực tiếp + gián tiếp, `NOT_FOUND`, `CATALOG_EMPTY_OR_UNKNOWN`, `CYCLE_DETECTED`); `/ma catalog` kiểm tra quyền trước khi đọc tệp và không báo an toàn sai
- [fix] (cache,V3-07,I04): `PackBuildCache` giới hạn LRU theo số mục/byte, đưa `ZipSafetyLimits` vào khóa vân tay, lưu cảnh báo xác thực; `DeterministicPackBuilder` đóng dấu lại `buildId` mới trên manifest và snapshot khi trúng cache; nối `/ma build [--clean]` với cờ `build.cache.enabled: false` (mặc định tắt để benchmark)
- [fix] (i18n,diag,perf,V3-08,I03,I05): `ItemsAdderImporter` đếm riêng `dictionary_read`/`dictionary_written`/`dictionary_skipped`, cảnh báo trùng khóa khác tệp, xuất dictionary thuần theo locale sang `translations-import/<ns>/<locale>.yml` (giữ nguyên hành vi R09a cho dictionary phẳng); nối `MessageCatalog` (VI/EN), 20-arg `SupportBundleGenerator` vào `/ma diag` & `/ma status`, và bộ lấy mẫu MSPT phản chiếu từ Paper (`paper.getTickTimes` / `paper.getAverageTickTime` / `unavailable` → `chưa có dữ liệu`)
- [test] (core,paper): thêm `V31FixesAndHardeningCoreTest` (`A01`, `A03–A08`, `I02`, `I05`) và `V31FixesAndIntegrationPaperTest` (`A02`/`I01`, `A03`, `A06`, `I02`, `I03`, `I05`). *(Xác minh headless JVM, JaCoCo, PIT, sample-addon & ma trận 5 bản Paper API; các bài server/client thật `P01–P10`, `G01–G03` chưa chạy trong CI headless.)*

## 2026-12-30 — v3.0.0 (Format Stability Contract, Self-Hosted Pack Catalog & Full Verification)

- [feat] (compat): thêm `FormatCompatibilityMatrix` tách riêng phiên bản plugin (`3.0.0`), API (`3.0`), schema (`3`) và định dạng dữ liệu (`3`), từ chối ghi khi gặp dữ liệu mới hơn (`REFUSE_WRITE_TOO_NEW`)
- [feat] (migration,data): thêm `DataMigrationDryRunner` chạy thử/nâng cấp nguyên tử idempotent qua sidecar `data/format-meta.json` (tương thích 100% 5 kho Gson cũ, sao lưu `.bak`, dọn `.tmp` mồ côi)
- [feat] (catalog): thêm `PackCatalogIndex` (kiểm tra SHA-256, cờ thu hồi `revoked`, chặn tệp thực thi `.class`/`.jar`/`.sh`/`.bat`/`.exe`) và `PackDependencyResolver` (phát hiện vòng lặp phụ thuộc, xung đột namespace, thiếu renderer, báo cáo tác động gỡ gói); bổ sung lệnh `/ma catalog <list|check|impact <pack>>`
- [feat] (examples,e2e): nâng `gradle.properties` và `examples/sample-addon` lên `3.0.0` (log `apiVersion` & `capStandalone`); cập nhật `tools/paper-e2e-verify.py` (dynamic version, true `R01a`, live `R09a`, `/ma diag`, `/ma catalog list`, nâng cấp trực tiếp `v0.4.1`/`v0.9.0`/`v1.0.0`/`v2.0.0` → `v3.0.0`)

## 2026-12-30 — v2.4 (Author Draft Locking, SDK Capabilities, VI/EN i18n & Redacted `/ma diag`) — `ad3a5d7`

- [feat] (author,validation): thêm `DraftLockStore` khóa phiên bản lạc quan chống ghi đè đồng thời và `ValidationIssue.withRemediation(...)` kèm giá trị nhận được, ví dụ hợp lệ và hướng dẫn thử lại
- [feat] (api): mở rộng `MythicAssetsApi` bằng các `default` method `apiVersion()`, `schemaVersion()`, `dataFormatVersion()`, `hasCapability(String)`, `isMainThreadRequired(String)` (override sống trong `MythicAssetsPlugin`)
- [feat] (i18n,diag): thêm `MessageCatalog` (VI/EN fallback `en` → `[missing:<key>]`), cấu hình `messages.language: "vi"`, `SupportBundleGenerator` ẩn token/chữ ký/Bearer/IP nội bộ/đường dẫn home/tên người chơi và lệnh `/ma diag [bundle]`

## 2026-12-30 — v2.3 (Incremental Pack Cache, Locale Dictionary Import, URL Redaction & Endurance) — `58123ad`

- [feat] (importer,migration): hỗ trợ trích xuất `dictionary:` đa ngôn ngữ ra `translations/<locale>.yml` (giữ nguyên hành vi bảo vệ `R09a` cho dictionary phẳng), cảnh báo xung đột khóa `minecraft_lang_overwrite` giữa nhiều tệp và `ItemsAdderIdMapper#validateAliases()` phát hiện tự tham chiếu/vòng lặp/trùng đích
- [feat] (zip,cache): thêm `PackBuildCache` theo dấu vân tay SHA-256 nội dung (xác minh `zipSha256()`, tự fallback build sạch khi cache hỏng) và `DeterministicPackBuilder.computeSizeReport(...)` thống kê dung lượng theo namespace/top assets
- [feat] (delivery,perf): thêm `PackDeliveryManager.sanitizeUrlForLog(String)` và `PackFailureCategory` (`DECLINED`/`DOWNLOAD_FAILED`/`APPLY_FAILED`); tách bộ đo `serverMsptNanos` khỏi thời gian render hiệu ứng và thêm bộ đếm tài nguyên theo chủ sở hữu trong `TickMetricsTracker`
- [test] (paper): thêm kiểm thử chịu tải 100 chu kỳ `V23DeliveryAndEndurancePaperTest#l35HundredCycleEnduranceLeavesZeroOrphanSessionsOrTasks`

## 2026-12-30 — v2.2 (HUD Fallback, Cross-System State Arbitration & G21–G28 Tests) — `0efee14`

- [feat] (effect,hud): thêm `EffectManager.EffectPhase` (dọn sạch khi cancel/quit), `HudManager.HudChannelPriority`, dirty cache `lastRenderedText` (dọn khi stop/hide/reload/quit), kiểm tra placeholder sót và plain-text fallback khi client từ chối/tải lỗi pack (`PackDeliveryManager#isPackUnavailableFor`)
- [feat] (wardrobe,mount): khóa loại trừ lẫn nhau giữa emote thật và cưỡi thú (cho phép `preview`), chặn chuyển nhượng timed cosmetic đã hết hạn, đồng bộ `passengerLock` khi tranh ghế cuối trong `MountManager`

## 2026-12-29 — v2.1 (Animation Priorities, Atomic Renderer Switch & E11–E18 Hardening) — `80e9e58`

- [feat] (bbmodel,render): bổ sung cảnh báo kẹp góc/trục quay trong `BbModelCompiler.CompileOutput`, `AnimationPriority` & `blendPoses` trong `BbAnimationEvaluator`/`StandaloneModelEngine`, tự khôi phục `baseAnimation` sau `ONCE`, và `BetterModelHook#switchRenderer` không phá hủy
- [feat] (entity): `MythicNpcInteractEvent` hỗ trợ `Cancellable`, debounce prop (`50ms`), cooldown tương tác NPC (`250ms`), leash/cap cho mob trong `EntityManager`

## 2026-12-29 — v2.0.1 (Khắc phục MA-01 đến MA-09 & Hồi quy R01–R09) — `9fa6654`

- [fix] (importer): `MA-09` — bỏ qua namespace rỗng, chặn ghi đè một phần (`--force-partial`), rollback đa namespace nguyên tử
- [fix] (author): `MA-01` — `ThemePaletteSwapper` tạo bản nháp ngoài `packs/`, rewrite namespace khi cần, `/ma author activate|restore`
- [fix] (wardrobe): `MA-02..MA-05` — chặn chơi thật emote đôi một mình, kiểm tra lại điều kiện khi nhận lời mời, cooldown cả 2 người chơi, chặn tham gia nhóm tư thế thứ 2
- [fix] (entity,boss,bbmodel): `MA-06` (auto-tick prop + dọn chunk unload), `MA-07` (auto-schedule standalone boss AI), `MA-08` (`BbModelCompiler` unit scale `1.0`, chỉ nhân `def.scale()` 1 lần khi hiển thị)

## 2026-12-29 — v2.0.0 (Mốc cuối KE-HOACH-CAI-TIEN: Standalone Engine v2, Custom Entities/NPC/Disguise, Effects/Wardrobe/Pets/Mounts v2, Importer 4-tier & Partial-Release Guard)

- [feat] (meta,core): thêm `PackMeta` (`author`, `license`, `version`, `dependencies`, `standalone_ready`, `uninstall_notes`, `default_renderer`), kế thừa `default_renderer` xuống `models:` trong `PackLoader`, và giữ tương thích nâng cấp trực tiếp từ snapshot JSON `v0.4.1`, `v0.9.0`, `v0.11.0`, `v1.0.0`
- [feat] (bbmodel,render): nâng cấp engine `.bbmodel` độc lập — `BbModelCompiler` xuất rotation trục chính kẹp `[-45, 45]` độ; `BbModelParser`/`BbAnimationEvaluator` hỗ trợ kênh `visibility` & `emissive`; `StandaloneModelEngine` hỗ trợ `getSeatAnchorLocation`, `getShoulderAnchorLocation`, `playStandaloneEmote` và brightness emissive `(15, 15)`; `BetterModelHook` bảo vệ quyền sở hữu single-renderer (`RendererOwner`) kèm `switchRenderer`/`revertRenderer` nguyên tử
- [feat] (entities,boss): thêm `EntityDefinition` (`DECORATIVE`, `NPC`, `MOB`, `DISGUISE`), `ErrorCodes.E_ENTITY_INVALID`, `PropStateMachine` (`CLOSED`/`OPENING`/`OPEN`/`CLOSING`), `MythicNpcInteractEvent`, `EntityManager` (prop state toggle, NPC greet/equip/event, safe disguise tự khôi phục khi PvP/sát thương/đổi world/chết/quit, wireframe hitbox & LOD tier), `BossEncounterManager#tickStandaloneBossAi`, lệnh `/ma entity` và quyền `mythicassets.entity`
- [feat] (effects,wardrobe): thêm `UPGRADE`, `FLOATING_TEXT`, `CINEMATIC_CUE`, `allow_screen_shake`, `/ma effect <compare|pause|replay|noshake>`; mở rộng `EmoteDefinition` (`group_pose`, `max_participants`, `category`), `CosmeticDefinition` (9 slot, `PERMANENT`/`TRIAL`/`TIMED`, `animated_wings` không bao giờ cấp bay), `PlayerWardrobeStore` (6 favorite, hết hạn timed, transfer, filter) và `WardrobeManager` (`GroupPoseSession`, giới hạn tốc độ/âm lượng sảnh, kiểm tra xung đột giáp, context loadout)
- [feat] (pets,mounts): mở rộng `PetDefinition`/`PetCollectionStore`/`PetManager` (`SLEEP`, mốc thân thiết `bond_milestones`, `max-visible-per-lobby`, phản ứng theo emote chủ, `pingWaypoint`, `hideOtherPets`, companion journal) và `MountDefinition`/`MountManager` (`LAND`/`CARRIAGE`/`SWIM`/`FLY`, đa hành khách 1..4 với invite/accept/decline/leave, allowlist thế giới bay chặt chẽ)
- [feat] (author,importer): bổ sung phân loại 4 mức (`USABLE`, `NEEDS_ALIGNMENT`, `NEEDS_SOURCE`, `BLOCKED`) trong `ItemsAdderImporter` và kiểm tra phụ thuộc phát hành từng phần (`checkPartialReleaseCoupling`) trong `UpgradeReadinessAnalyzer`
- [feat] (api,examples,fixtures): mở rộng `MythicAssetsApi` bằng các `default` method `listEntityIds`, `isPlayerDisguised`, `getRendererOwner`, `getActiveGroupPoseCount`; cập nhật `examples/sample-addon` lên `2.0.0` và 3 gói `fixtures/showcase_packs/` (`lantern_festival`, `sunset_raceway`, `standalone_automaton`)
- [test] (core,paper,e2e): thêm `StandaloneEngineV2AndMetaCoreTest`, `V2FeaturesAndDirectUpgradeCoreTest`, `EntityNpcDisguiseAndStandaloneBossPaperTest`, `V2EffectsWardrobePetsMountsPaperTest`, `ScaleAndStopGateVerificationTest` (1/10/30/50 viewers + stop-gate 50 players) và mở rộng `tools/paper-e2e-verify.py` cho `v2.0.0`

## 2026-12-29 — v1.0.0 (Standalone Blockbench Engine, Player Stats, Direct-Upgrade Hardening & Live Paper 26.3 Verification)

- [feat] (bbmodel): thêm engine Blockbench `.bbmodel` độc lập tùy chọn (`BbModelDefinition`, `BbModelDocument`, `BbModelParser`, `BbModelCompiler`, `BbAnimationEvaluator`, `ErrorCodes.E_BBMODEL_INVALID`), hỗ trợ `LOOP` (liền mạch `t=0 == t=T`), `HOLD`, `ONCE`, nội suy `linear`/`step`/`catmullrom`, điểm gắn `anchors`, báo cảnh báo tường minh cho thành phần chưa hỗ trợ (`mesh`, `locator`, Molang) và tích hợp `models:` vào `PackLoader`, `DeterministicPackBuilder`, `BuildDiffCalculator`, `UpgradeReadinessAnalyzer`
- [feat] (paper,models): thêm `StandaloneModelEngine` điều khiển xương `ItemDisplay` ở 20 TPS (tự thu hồi khi chết/thoát/đổi world/shutdown), fallback tự động trong `BetterModelHook` (ưu tiên BetterModel khi đã cài), lệnh `/ma model <list|inspect|preview|stop>`, quyền `mythicassets.model` và bộ mẫu `fixtures/showcase_packs/standalone_automaton`
- [feat] (stats): thêm `PlayerStatsStore` lưu JSON nguyên tử (`data/player-stats.json`), công thức cấp thân thiết pet (`petBondLevel`), placeholder HUD `{stat:<key>}`, tự cộng `boss_kills`/`emote_uses`/`pet_bond`, lệnh `/ma stats <player> [list|get|set|add|reset]` và quyền `mythicassets.stats`
- [feat] (api,examples): mở rộng `MythicAssetsApi` bằng các `default` method `listModelIds`, `isStandaloneModelEngineAvailable`, `getPlayerStat`, `setPlayerStat`, `incrementPlayerStat`; cập nhật `SampleAddonPlugin` và `examples/sample-addon` lên `1.0.0`
- [test] (core,paper,e2e): thêm `BbModelEngineCoreTest`, `PlayerStatsAndDirectUpgradeCoreTest` (nâng cấp trực tiếp từ `registry.json` v0.4.1 & `wardrobe.json` v0.9.0), `StandaloneModelAndStatsPaperTest`, và công cụ kiểm thử sống `tools/paper-e2e-verify.py` (`P01`–`P05`, HTTP `HEAD`/`GET`/`429`, `sample-addon`, nâng cấp trực tiếp trên Paper `26.3`)

## 2026-12-29 — v0.11.0 (Effects v2, Partner Emotes, Theme Swapper, Chest Loot, Adaptive LOD Telemetry & Showcase Packs)

- [feat] (effects): mở rộng `EffectDefinition.EffectType` & `EffectSamplePlanner` thêm 4 mẫu mới `BEAM`, `AURA`, `FOOTPRINT`, `PORTAL` (giữ sàn `>= 6` điểm cho `RING`/`PORTAL`, tia lõi thẳng cho `BEAM` ở chế độ `REDUCED`)
- [feat] (emotes): thêm emote đôi (`partner_required`, `max_partner_distance` + constructor 12 tham số tương thích ngược) trong `EmoteDefinition`/`PackLoader`; thêm `invitePartnerEmote`, `acceptPartnerEmote`, `declinePartnerEmote`, hủy đồng bộ hai phía khi di chuyển/nhận sát thương/thoát và tôn trọng cờ `hideOtherEmotes` trong `WardrobeManager`, lệnh `/ma emote <invite|accept|decline>`
- [feat] (loots): thêm `LootTableDefinition.TargetType.CHEST` và handler `ExtendedLootListener#onLootGenerate` chèn loot tùy chỉnh vào rương vanilla khớp key (có/không tiền tố `minecraft:`)
- [feat] (author): thêm `ThemePaletteSwapper` (`ICE`/`SOLAR`/`EMERALD` hoặc `#FROM=#TO` tùy chỉnh) nhân bản pack đổi bảng màu nhưng giữ nguyên `namespace` & mọi ID (0 breaking warning), lệnh `/ma author recolor <src> <dst> <preset|#from=#to> [--overwrite]`
- [feat] (perf): thêm `TickMetricsTracker` (`FULL`/`REDUCED_FAR`/`COMBAT_ONLY`, bách phân vị `p50`/`p95`/`p99`/`max`), tích hợp adaptive LOD vào `EffectManager` (cắt frame trang trí ở xa khi tải cao nhưng **luôn giữ chỉ báo `RING`**), thêm lệnh `/ma perf [reset]` và quyền `mythicassets.perf`
- [feat] (api,examples): mở rộng `MythicAssetsApi` bằng `default` method `isHidingOtherEmotes` và `getTickP95Ms`; cập nhật `SampleAddonPlugin` log `tickP95Ms`
- [feat] (fixtures): thêm 2 bộ pack mẫu độc lập tại `fixtures/showcase_packs/lantern_festival` (`AURA`, `FOOTPRINT`, partner emote, `CHEST` loot) và `fixtures/showcase_packs/sunset_raceway` (`PORTAL`, `BEAM`, `FOOTPRINT`, pet, mount) mà vẫn giữ nguyên bất biến 7 item của `fixtures/packs/`
- [test] (core,paper): thêm `EffectsV2ThemeAndTelemetryCoreTest` và `EffectsV2PartnerEmoteAndChestLootPaperTest` (`@Tag("contract")`)

## 2026-12-29 — v0.10.0 (Wardrobe Loadouts/Remap, Pets, Mounts, Author Tools & Runbook)

- [feat] (wardrobe): thêm `WardrobeLoadout` (`saveLoadout`, `applyLoadout`, `deleteLoadout`, `getLoadout`) và `remapCosmeticId`/`remapEmoteId` trong `PlayerWardrobeStore` & `WardrobeManager`, lệnh `/ma wardrobe loadout <save|apply|delete>` và `/ma wardrobe remap <emote|cosmetic> <oldId> <newId>`
- [feat] (pets): thêm `PetDefinition`, `ErrorCodes.E_PET_INVALID`, `PetCollectionStore` (`data/pets.json`, giữ quyền/tên/biến thể khi đổi pack), `PetManager` (1 pet/chủ, không cản lối, ẩn khi chủ tàng hình, chế độ `FOLLOW`/`WAIT`/`SHOULDER`, tự thu hồi khi vào vùng cấm/đấu trường, không sót entity khi quit/shutdown), mẫu `pets.void_raven` trên `shadowmancer_full`, lệnh `/ma pet`
- [feat] (mounts): thêm `MountDefinition`, `ErrorCodes.E_MOUNT_INVALID`, `MountOwnershipStore` (`data/mounts.json`), `SafeDismountPlanner` (kiểm tra khoảng trống, tìm điểm xuống an toàn tránh dung nham/vực/tường đặc, kiểm tra trần độ cao), `MountManager` (tự xuống an toàn khi vào vùng cấm/vượt trần, dọn sạch ghế khi thoát/chết/shutdown), mẫu `mounts.duskfang`, lệnh `/ma mount`
- [feat] (author): thêm `PackScaffolder` (`EFFECT`/`BOSS`/`WARDROBE`/`COMPANION` build được ngay với `DeterministicPackBuilder`), `UpgradeReadinessAnalyzer` (4 nhóm *Có thể áp dụng*, *Cần xem thử*, *Đang chặn phát hành*, *Chưa xác nhận*), lệnh `/ma author <scaffold|review>`
- [feat] (api,diff): mở rộng `MythicAssetsApi` bằng các `default` method `listPetIds`, `listMountIds`, `hasUnlockedPet`, `hasUnlockedMount`; cập nhật `SampleAddonPlugin`, `PackLoader`, `DeterministicPackBuilder`, `BuildDiffCalculator` và `AssetRegistrySnapshot` cho `pets`/`mounts`
- [docs] (ops): thêm [runbook nâng cấp & phục hồi](runbook-upgrade-recovery.md) tách biệt khôi phục resource pack (`/ma rollback`) và phục hồi dữ liệu world/`data/*.json`
- [test] (core,paper): thêm `CompanionsAndAuthorToolsCoreTest` và `CompanionsAndAuthorPaperTest`; mở rộng `ShadowmancerFullFixtureTest`

## 2026-12-29 — v0.9.0 (Shadowmancer Boss 0.8.0, Emotes/Wardrobe, Expanded API & Sample Addon 0.9.0)

### 0.8.0 — Boss & nghi lễ Shadowmancer
- [feat] (boss): thêm `BossDefinition`, `TelegraphGeometry` (`ARC`/`CIRCLE`/`LINE` dùng chung trục tọa độ Minecraft yaw để khớp vùng hiển thị và hitbox sát thương ở cả chế độ `NORMAL`/`REDUCED`), `BossEncounterStateMachine` (ngắt telegraph, không kẹt hit-react, chuyển phase theo ngưỡng HP, hủy trận không phát thưởng) và `RewardLedger` lưu JSON atomic/idempotent
- [feat] (hooks): thêm `BetterModelHook` (reflection-only, `Backend` có thể inject cho test) và mở rộng `MythicMobsHook` (`Adapter`, `hasMobType`, `spawnMythicMob`, `despawnMob`)
- [feat] (boss): thêm `BossEncounterManager` (kiểm tra sẵn sàng `READY`/`READY_FALLBACK`/`BLOCKED`, giữ nguyên vật phẩm triệu hồi khi thiếu plugin/model, khóa 1 trận/bàn thờ khi 2 người nhấn cùng lúc, đồng bộ BossBar cho người vào sau, trao thưởng 1 lần/người qua `RewardLedger`) và lệnh `/ma boss <list|check|preview|status|rewards|cancel>`
- [feat] (fixture): bổ sung `bosses.shadow_knight` trên `fixtures/packs/shadowmancer_full/pack.yml`

### 0.9.0 — Emote, tủ đồ Cosmetics, mở rộng `MythicAssetsApi` & plugin mẫu
- [feat] (wardrobe): thêm `EmoteDefinition`, `CosmeticDefinition` (`HEAD`/`BACK`/`WEAPON_SKIN`/`AURA`), `PlayerWardrobeStore` (lưu JSON atomic, báo xung đột slot, lịch sử audit, `findMissingAfterUpgrade` giữ nguyên quyền mở khóa khi cập nhật pack) và mã lỗi `E_BOSS_INVALID`, `E_EMOTE_INVALID`, `E_COSMETIC_INVALID`
- [feat] (wardrobe): thêm `WardrobeManager` (xem trước emote khi đang khóa, fallback an toàn khi thiếu BetterModel, tự ngắt emote khi di chuyển/nhận sát thương/đổi thế giới/tử vong/quit, giữ nguyên trang bị thật khi mặc/tháo/shutdown, tạm ẩn cosmetic trong `wardrobe.arena-worlds` rồi khôi phục khi rời đấu trường), GUI tủ đồ cơ bản và lệnh `/ma emote`, `/ma wardrobe`
- [feat] (api,examples): mở rộng `MythicAssetsApi` bằng các `default` method tương thích ngược (`listEffectIds`, `listBossIds`, `listEmoteIds`, `listCosmeticIds`, `hasUnlockedEmote`, `hasUnlockedCosmetic`, `isBetterModelAvailable`, `isMythicMobsAvailable`), bổ sung plugin mẫu tại `examples/sample-addon/`
- [feat] (diff,validation): `PackLoader`, `DeterministicPackBuilder` và `BuildDiffCalculator` hỗ trợ/kiểm tra chéo/diff đầy đủ `bosses`, `emotes`, `cosmetics` và cảnh báo tham chiếu bị xóa
- [test] (core,paper): thêm `BossAndRitualCoreTest`, `WardrobeAndCosmeticsCoreTest`, `BossEncounterAndHooksTest`, `WardrobeAndApiIntegrationTest` và mở rộng `ShadowmancerFullFixtureTest`

## 2026-12-29 — v0.7.0 (Data-Safe Migration 0.5.1, Importer 0.6.0 & Custom Effects 0.7.0)

### 0.5.1 — Bảo toàn dữ liệu migration & admin async
- [fix] (migration): mở rộng `MigrationReport` (`scope`, `playersScanned`, `chunksScanned`, `chunksSkipped`, `blocksFailed`, `furnitureFailed`, `blockScanEnabled`, `failures`, cảnh báo phạm vi chunk đã nạp & `/ma rollback`)
- [fix] (migration): tích hợp quét block ứng viên (`ChunkSnapshot`) trực tiếp vào `ItemsAdderRuntimeMigrator#migrateChunk`, kiểm tra idempotency, pre-validate trước khi xóa, kiểm chứng kết quả đặt mới và gọi rollback IA (`placeBlock`/`spawnFurniture`) khi lỗi
- [feat] (migration): thêm `BatchWorldMigration` xử lý theo ngân sách `migration.chunk-budget-ms` mỗi tick, hỗ trợ alias từ `migration.aliases` và giới hạn `blocks.max-displays-per-chunk` (`CustomBlockManager`)
- [fix] (admin): chuyển `/ma diff` và `/ma apply <build> --preview` sang chạy bất đồng bộ ngoài luồng chính kèm kiểm tra `lifecycleEpoch` và cảnh báo nếu build đang chạy thay đổi

### 0.6.0 — Hoàn thiện ItemsAdder Importer
- [feat] (importer): hỗ trợ cả 5 cấu trúc thư mục asset của ItemsAdder (`resourcepack/assets/<ns>`, `resourcepack/<ns>`, `assets/<ns>`, `<ns>`, gốc namespace) kèm fallback `data/resource_pack` và an toàn `PackLoader.resolveSafe`
- [feat] (importer): hợp nhất `convertBlockDefinition` cho cả `specific_properties.block` lẫn `behaviours.block` (chấp nhận khóa `placed_model` hợp lệ và báo rõ khóa lạ)
- [fix] (importer): bỏ qua item/recipe có `enabled: false`, ghi vào `ImportReport.disabledItems()` kèm cảnh báo tường minh
- [feat] (importer): hỗ trợ `recipes.cooking.*` (`FURNACE`/`BLASTING`/`SMOKING`/`CAMPFIRE`), thêm `ImportOptions` và cờ `--strict` hủy import nếu còn trường chưa hỗ trợ

### 0.7.0 — Custom Effects Engine & Shadow Staff templates
- [feat] (effects): thêm `EffectDefinition` (`RING`/`TRAIL`/`IMPACT`, `audience`, `reduced`), `EffectSamplePlanner` (hình học 3D tất định, giữ >= 6 điểm vòng báo đòn ở chế độ giảm hạt), `ErrorCodes.E_EFFECT_INVALID` và kiểm tra chéo tham chiếu effect từ `BehaviorSpec`
- [feat] (effects): thêm `EffectManager` trên Paper (`NORMAL`/`REDUCED` theo người chơi, lọc audience/khoảng cách, `DustOptions` màu `#RRGGBB`, hủy task khi dừng/quit/disable, deduplicate timer sẵn sàng theo `(player, itemId)`)
- [feat] (behavior): mở rộng `ItemBehaviorListener` giữ im âm thanh khi đang hồi chiêu, gửi ActionBar `{remaining}s`, gọi `effect`/`impact_effect`/`miss_effect` và hẹn tín hiệu sẵn sàng
- [feat] (fixture,command): thêm 3 effect mẫu (`shadow_ring`, `shadow_trail`, `shadow_impact`) cho `shadow_staff` trong `shadowmancer_full`, lệnh `/ma effect <list|preview|quality|stop>`, `/ma list effects`, quyền `mythicassets.effect`

### Kiểm thử
- [test] (core,paper): thêm `CustomEffectsCoreTest`, `CustomEffectsPaperTest`; mở rộng `ItemsAdderImporterTest` (đủ 12 ca `ItemsAdderImportProbe` + cooking + strict), `ShadowmancerFullFixtureTest`, `MigrationAndAdminToolsTest`, `RuntimeMigrationAndBridgeTest`, `LocalClasspathTest`
- [test] (core, paper) Thêm `quickCheck`, JaCoCo, PIT và [công cụ so mốc trước và sau khi sửa](KIEM_THU_SHIFT_LEFT.md). Bổ sung các ca biên cho luật world, đồ rơi, hồi chiêu Shadow Staff, URL và giới hạn tải pack.
- [ci] Chạy bộ kiểm tra mở rộng trên Paper 26.3 và lưu báo cáo 14 ngày. Giữ kiểm tra JAR trên cả năm cấu hình.
- [docs] Bổ sung [đánh giá v0.5.0](review-v0.5.0.md), mẫu kiểm tra importer và [kế hoạch phát triển nội dung tùy biến](KE-HOACH-CAI-TIEN.md).

## 2026-12-29 — v0.5.0 (Benchmarks, Runtime Migration & Admin Diff/Conflict Tools)

- [bench] (core): bổ sung benchmark `BuildPerformanceBenchmarkTest#benchmarksUniqueModelsAndTexturesVsSharedTexture` (100/500/1000 item, median 3 lần chạy) và tài liệu [benchmarks.md](benchmarks.md)
- [feat] (migration): thêm `ItemsAdderIdMapper` (alias, khớp chính xác lowercase, chuẩn hóa đoạn ID), `MigrationReport` (đối chiếu tổng số unit item trước/sau, đếm container/block/furniture, báo ID chưa ánh xạ) và `ItemsAdderRuntimeMigrator` (chuyển túi đồ người chơi, rương/container, block đã đặt, furniture đã spawn; bảo toàn số lượng, độ bền, enchant và display name; mặc định dry-run)
- [feat] (bridge): mở rộng reflection-only `ItemsAdderBridge` thêm `identifyItem`, `identifyPlacedBlock`, `removePlacedBlock`, `identifySpawnedFurniture`, `removeSpawnedFurniture` (đã xác minh chữ ký với `local-libs/target.jar` qua `LocalClasspathTest`) và thêm `FurnitureManager#placeFurniture`
- [feat] (admin): thêm `BuildDiffCalculator` (diff item/block/furniture/font/HUD/sound/equipment/recipe/loot, cờ `triggersAutoUpdate`, cảnh báo breaking removal, diff từng entry ZIP theo SHA-256) và `PackConflictScanner` (phân loại xung đột ID, path/case, sound, font, `W_MULTIPLE_ATLASES`)
- [feat] (command): thêm `/ma diff <buildB>` / `/ma diff <buildA> <buildB>`, `/ma apply <build> --preview`, `/ma conflicts`, `/ma migrate itemsadder <inventory|world|all> [target] [--apply]`, cập nhật `plugin.yml` và tab completion
- [test] (core,paper): thêm `MigrationAndAdminToolsTest` và `RuntimeMigrationAndBridgeTest`, mở rộng `LocalClasspathTest`

## 2026-12-29 — v0.4.1 (Sprint 8 + Pack Delivery Hardening)

- [fix] (importer): pre-flight kiểm tra mọi file tài nguyên gốc ngay cả khi `preview` (không phụ thuộc thư mục `resourcepack/` tồn tại), staging + xác thực bằng `PackLoader` trước khi commit, bảo toàn pack cũ byte-for-byte khi thiếu asset hoặc trùng namespace, hỗ trợ `--overwrite` kèm sao lưu vào `backups/import-<ns>-<timestamp>` (`ItemsAdderImporter`, `MaCommand`, `PackLoader` bỏ qua thư mục `.staging*`)
- [fix] (store): kiểm tra chặt chẽ `AssetRegistrySnapshot.fromJson` (từ chối rỗng/sai cấu trúc/field lạ) và đối chiếu chéo `buildId`, `zipSha256`, `entryCount` giữa `manifest.json` và `registry.json` trong `BuildStore` kèm `lastLoadDiagnostics()` và fallback về build hợp lệ gần nhất (vẫn chấp nhận pack 0 item hợp lệ)
- [fix] (furniture): dùng chung `Inventory` sống theo UUID hitbox (`openStorages`), chặn ghi đè khi 2 người mở cùng lúc, khi phá tủ chỉ drop đúng 1 lần + `clear()` + đóng mọi viewer và bỏ qua `InventoryCloseEvent` trễ; thêm `flushAndCloseAllStorages()` khi `onDisable()`
- [fix] (items): tách `ItemDefinition.itemModelKey()` (`<ns>:<path>` → `items/*.json`) và `modelAssetKey()` (`models/*.json`) để sửa đường dẫn lệch của Shadow Staff trong `DeterministicPackBuilder` và `ItemModelJsonGenerator`
- [fix] (delivery): đọc ZIP & chạy HTTP HEAD ngoài luồng chính qua `PackDeliveryManager#publishAndBroadcastAsync` kèm generation guard bỏ kết quả trễ; thêm cache RAM LRU có giới hạn (`delivery.max-cache-mb`, mặc định `128 MB`) luôn giữ build đang hoạt động trong `HttpPackServer` và hiển thị trên `/ma status`
- [test] (core,paper): thêm test hồi quy trong `ItemsAdderImporterTest`, `ItemsAdderParityAndStoreTest`, `ShadowmancerFullFixtureTest`, `Sprint5To7PaperFeaturesTest`, `HttpPackServerTest`, `DeliveryHardeningTest`

## 2026-12-29 — v0.4.0 (Sprints 5–7)

### Sprint 5 — Modern 1.21.4+/26.x Items & Auto-Updater
- [feat] (items): thêm `ItemGraphicsSpec`, `ItemComponentsSpec`, `ItemModelJsonGenerator` (`bow`, `crossbow`, `shield`, `fishing_rod`, `trident`, 2D GUI `icon` `display_context`, `oversized_in_gui`, `hand_animation_on_swap: false`)
- [feat] (loader): hỗ trợ kế thừa hai lượt `template: true` / `variant_of:` (hỗ trợ cả `key` và `ns:key` + báo lỗi thiếu/vòng lặp) và modern components (`max_stack_size`, `tooltip_style`, `use_cooldown`, `use_cooldown_group`, `fuel_burn_ticks`, `jukebox_song`, `auto_update`)
- [feat] (updater): thêm `ItemAutoUpdater` (SHA-256 fingerprint PDC `item_hash`, `MERGE`/`REPLACE` enchantments, giữ độ bền, opt-out per-item & per-stack) và `PaperItemFactory#renameItem`

### Sprint 6 — Advanced Blocks, Furniture, Recipes & Admin Commands
- [feat] (block): thêm `WorldRuleMatcher` (exact/wildcard/`!negate`), `directional` yaw theo hướng người đặt, `toggle_block` ON/OFF khi chuột phải, và sinh block model `face_textures`
- [feat] (furniture): thêm `FurniturePlacementSpec` (`floor`/`walls`/`ceiling`), `FurnitureTransformSpec` (`transform`, `translation`, `rotation`, `auto_update_in_world` + refresh khi reload), multi-block solid barrier (`solid_size` tối đa `3x3x3`), `storage_rows` (PDC Base64), `permission`, `actions`
- [feat] (recipes): bổ sung `CAMPFIRE`, `ANVIL_REPAIR`, `BREWING`, `FurnaceBurnEvent` custom fuel burn ticks, và cập nhật `AssetBrowserGui`
- [feat] (command): thêm `/ma rename <name>`, `/ma item auto-update <true|false>`, `/ma furniture hitbox [radius]`, `/ma list loots`, mở rộng `/ma status`, và quyền `mythicassets.rename`

### Sprint 7 — Extended Loots, MythicMobs Hook, Overlays & Proxy Delivery
- [feat] (loots): thêm `LootTableDefinition`, `ExtendedLootEvaluator`, `ExtendedLootListener` (vanilla blocks, mobs/MythicMobs, fishing, `ignore_spawner`, `drop_only_first`, world/biome filters)
- [feat] (hooks): thêm reflection-only `MythicMobsHook` (zero hard dependency, zero shading)
- [feat] (pack): thêm `PackOverlaySpec` (first-party `overlays/` trong `pack.yml` → `pack.mcmeta`) và cảnh báo non-fatal `W_MULTIPLE_ATLASES` trong `ModelValidator`
- [feat] (delivery): thêm `delivery.proxy-mode` (bỏ qua auto-send on join/broadcast) và `delivery.proxy-dedup-seconds` trong `PackDeliveryManager`
- [feat] (importer): nâng cấp `ItemsAdderImporter` cho IA 4.0.13+ (`graphics:`, `template`/`variant_of`, `max_stack_size`, `auto_update`, `fuel`, `loots.mobs`, `loots.fishing`, vanilla `loots.blocks`)
- [test] (core,paper): thêm `Sprint5To7CoreFeaturesTest` và `Sprint5To7PaperFeaturesTest`

## 2026-12-29 — Sprint 4 (ItemsAdder Importer & Bridge)

- [feat] (importer): nâng cấp `ItemsAdderImporter` (`importAll`, `loots.blocks` → `drops[]`, `break_tools_whitelist` → `tool`, `furniture.hitbox`, `furniture_sit` → `sittable`, `fixed_rotation`, duplicate warning, fallback `data/resource_pack`)
- [feat] (command): `/ma import itemsadder [path] [--apply]` hỗ trợ mặc định `plugins/ItemsAdder` và log summary `Imported X items, Y blocks, Z furniture, W fonts`
- [feat] (bridge): mở rộng reflection-only `ItemsAdderBridge` thêm `CustomBlock`, `CustomFurniture`, `FontImageWrapper`
- [test] (importer): mở rộng `ItemsAdderImporterTest` (multi-file IA 4.0.11 + legacy layout) và `LocalClasspathTest`
- [docs] (importer): thêm `docs/importer.md`, tick Sprint 4 trong `ROADMAP.md`

## 2026-12-29 — Sprint 3 (Emoji Expansion & Block Tools)

- [feat] (emoji): thêm `FontReplacer` interface (`EmojiReplacer` implement) và `EmojiComponentReplacer` dùng chung
- [feat] (emoji): thêm `ExtendedEmojiListener` cho `SignChangeEvent`, `PrepareAnvilEvent`, `PlayerEditBookEvent`, `InventoryOpenEvent`, và `Scoreboard` `Objective.displayName` kèm config `emoji.*` & permission
- [feat] (block): thêm `BlockToolSpec`, `BlockDropSpec`, `BlockLootCalculator` (tool/tier check kèm `COPPER` 26.x, Fortune, Silk Touch, `drops[]` loot table) và tích hợp vào `PackLoader` + `CustomBlockManager`
- [test] (emoji,block): thêm `BlockLootAndEmojiTest`, `Sprint3EmojiAndBlockToolsTest`, cập nhật `PluginMetadataTest`
- [docs] (schema): cập nhật `docs/schema.md`, tick Sprint 3 trong `ROADMAP.md`

## 2026-12-29 — Sprint 2 (Delivery Hardening)

- [feat] (delivery): thêm `RateLimiter` token-bucket per-IP (10 req/s, HTTP `429` + `Retry-After: 1`)
- [feat] (delivery): thêm `ExternalHostResolver` (direct `.zip`, base URL, `{build}`/`{sha1}` template)
- [feat] (delivery): thêm `PackLockService` (chặn di chuyển vị trí, ẩn HUD/BossBar qua `HudManager`, timeout 30s, dọn khi quit)
- [feat] (delivery): thêm `kick-on-decline` / `kick-on-fail` và mở rộng `/ma status`
- [test] (delivery): thêm `DeliveryHardeningTest` (rate limit HTTP 429, external-host, 3+ trạng thái pack status, timeout)
- [docs] (delivery): thêm `docs/pack-delivery.md`, tick Sprint 2 trong `ROADMAP.md`

## 2026-12-29 — Sprint 1 (Protection Hooks)

- [feat] (hooks): thêm `ProtectionHook`, `ProtectionService`, `HookLoader`
- [feat] (hooks): thêm reflection-only `WorldGuardHook`, `GriefPreventionHook`, `TownyHook` và `BukkitFakeEventHook` fallback (có re-entrancy guard)
- [feat] (world): tích hợp kiểm tra bảo vệ vùng vào `CustomBlockManager` và `FurnitureManager`
- [feat] (compat): đa phiên bản Paper `1.21.4` + `26.1.2`–`26.4.1`, multi-era `pack.mcmeta`, `RecipeChoiceCompat`
- [test] (hooks): thêm `ProtectionHooksTest` và cập nhật `PluginMetadataTest`
- [docs] (roadmap): tích hợp `mythicassets-ai-kit`, hoàn tất Sprint 1

## 2026-12-28 — Sprint 0 (baseline)

- Baseline từ đánh giá 45% / 70-75% production
- Tạo bộ AI-kit: `CLAUDE.md`, `docs/`, `prompts/`
- Thêm `local-libs/target.jar` vào compileOnly/testImplementation classpath (gitignored)

<!--
Ví dụ ghi:

## 2025-01-15 — Sprint 1

- [feat] (hook): thêm ProtectionHook interface
- [feat] (hook): WorldGuardHook check canPlace/canBreak/canInteract
- [feat] (hook): BukkitFakeEventHook fallback
- [test] (hook): integration test đặt block trong vùng WG
- [docs] (roadmap): tick Sprint 1 tasks
-->
