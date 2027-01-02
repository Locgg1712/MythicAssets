package dev.mythicassets.core.importer;

import dev.mythicassets.core.MythicAssetsCore;
import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Clean-room migrator/importer converting supported ItemsAdder pack configs into
 * MythicAssets schema v1. Always supports read-only dry-run preview and explicitly
 * reports every unsupported field.
 */
public final class ItemsAdderImporter {

    private static final Set<String> SUPPORTED_TOP_SECTIONS = Set.of(
        "info", "items", "font_images", "armors_rendering", "equipments", "recipes", "sounds", "loots"
    );

    private static final List<String> ALL_REGISTRY_SECTIONS = List.of(
        "items", "blocks", "furniture", "recipes", "equipment", "loots", "sounds",
        "font_images", "huds", "effects", "bosses", "emotes", "cosmetics",
        "pets", "mounts", "models", "entities", "ttf_fonts", "crops", "worldgen"
    );

    public record UnsupportedField(String sourceFile, String fieldPath, String reason) {
    }

    public record AssetCopyOp(Path source, String targetRelativePath) {
    }

    public record ImportOptions(
        boolean overwriteExisting,
        boolean strict,
        Map<String, String> idAliases,
        boolean allowPartialOverwrite,
        String confirmedPlanToken
    ) {
        public static final ImportOptions DEFAULT = new ImportOptions(false, false, Map.of(), false, "");

        public ImportOptions(boolean overwriteExisting, boolean strict, Map<String, String> idAliases) {
            this(overwriteExisting, strict, idAliases, false, "");
        }

        public ImportOptions(boolean overwriteExisting, boolean strict, Map<String, String> idAliases, boolean allowPartialOverwrite) {
            this(overwriteExisting, strict, idAliases, allowPartialOverwrite, "");
        }

        public ImportOptions {
            idAliases = idAliases == null ? Map.of() : Map.copyOf(idAliases);
            confirmedPlanToken = confirmedPlanToken == null ? "" : confirmedPlanToken.trim();
        }
    }

    @FunctionalInterface
    interface DirectoryMover {
        void move(Path src, Path dest) throws IOException;
    }

    public enum AssetClassification {
        USABLE,
        NEEDS_ALIGNMENT,
        NEEDS_SOURCE,
        BLOCKED
    }

    public record ClassifiedAsset(
        String assetId,
        String category,
        AssetClassification status,
        String detail,
        String action
    ) {
    }

    public record ImportReport(
        boolean applied,
        Map<String, Integer> convertedCounts,
        List<UnsupportedField> unsupportedFields,
        List<String> warnings,
        Map<String, String> generatedPackYmlPreview,
        List<String> missingAssets,
        List<String> conflictingNamespaces,
        Map<String, Path> backupDirs,
        List<String> disabledItems,
        List<ClassifiedAsset> classifiedAssets,
        List<String> skippedEmptyNamespaces,
        List<String> droppedExistingIds,
        String planFingerprint
    ) {
        public ImportReport {
            convertedCounts = convertedCounts == null ? Map.of() : Map.copyOf(convertedCounts);
            unsupportedFields = unsupportedFields == null ? List.of() : List.copyOf(unsupportedFields);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            generatedPackYmlPreview = generatedPackYmlPreview == null ? Map.of() : Map.copyOf(generatedPackYmlPreview);
            missingAssets = missingAssets == null ? List.of() : List.copyOf(missingAssets);
            conflictingNamespaces = conflictingNamespaces == null ? List.of() : List.copyOf(conflictingNamespaces);
            backupDirs = backupDirs == null ? Map.of() : Map.copyOf(backupDirs);
            disabledItems = disabledItems == null ? List.of() : List.copyOf(disabledItems);
            classifiedAssets = classifiedAssets == null ? List.of() : List.copyOf(classifiedAssets);
            skippedEmptyNamespaces = skippedEmptyNamespaces == null ? List.of() : List.copyOf(skippedEmptyNamespaces);
            droppedExistingIds = droppedExistingIds == null ? List.of() : List.copyOf(droppedExistingIds);
            planFingerprint = planFingerprint == null ? "" : planFingerprint;
        }

        public ImportReport(
            boolean applied,
            Map<String, Integer> convertedCounts,
            List<UnsupportedField> unsupportedFields,
            List<String> warnings,
            Map<String, String> generatedPackYmlPreview,
            List<String> missingAssets,
            List<String> conflictingNamespaces,
            Map<String, Path> backupDirs,
            List<String> disabledItems,
            List<ClassifiedAsset> classifiedAssets,
            List<String> skippedEmptyNamespaces,
            List<String> droppedExistingIds
        ) {
            this(applied, convertedCounts, unsupportedFields, warnings, generatedPackYmlPreview,
                missingAssets, conflictingNamespaces, backupDirs, disabledItems, classifiedAssets,
                skippedEmptyNamespaces, droppedExistingIds, "");
        }

        public ImportReport(
            boolean applied,
            Map<String, Integer> convertedCounts,
            List<UnsupportedField> unsupportedFields,
            List<String> warnings,
            Map<String, String> generatedPackYmlPreview,
            List<String> missingAssets,
            List<String> conflictingNamespaces,
            Map<String, Path> backupDirs,
            List<String> disabledItems,
            List<ClassifiedAsset> classifiedAssets
        ) {
            this(applied, convertedCounts, unsupportedFields, warnings, generatedPackYmlPreview,
                missingAssets, conflictingNamespaces, backupDirs, disabledItems, classifiedAssets,
                List.of(), List.of(), "");
        }

        public ImportReport(
            boolean applied,
            Map<String, Integer> convertedCounts,
            List<UnsupportedField> unsupportedFields,
            List<String> warnings,
            Map<String, String> generatedPackYmlPreview,
            List<String> missingAssets,
            List<String> conflictingNamespaces,
            Map<String, Path> backupDirs,
            List<String> disabledItems
        ) {
            this(applied, convertedCounts, unsupportedFields, warnings, generatedPackYmlPreview,
                missingAssets, conflictingNamespaces, backupDirs, disabledItems,
                buildClassifications(convertedCounts, unsupportedFields, missingAssets, conflictingNamespaces),
                List.of(), List.of(), "");
        }

        public ImportReport(
            boolean applied,
            Map<String, Integer> convertedCounts,
            List<UnsupportedField> unsupportedFields,
            List<String> warnings,
            Map<String, String> generatedPackYmlPreview,
            List<String> missingAssets,
            List<String> conflictingNamespaces,
            Map<String, Path> backupDirs
        ) {
            this(applied, convertedCounts, unsupportedFields, warnings, generatedPackYmlPreview,
                missingAssets, conflictingNamespaces, backupDirs, List.of());
        }

        public ImportReport(
            boolean applied,
            Map<String, Integer> convertedCounts,
            List<UnsupportedField> unsupportedFields,
            List<String> warnings,
            Map<String, String> generatedPackYmlPreview
        ) {
            this(applied, convertedCounts, unsupportedFields, warnings, generatedPackYmlPreview,
                List.of(), List.of(), Map.of(), List.of());
        }

        public Map<AssetClassification, Long> classificationCounts() {
            Map<AssetClassification, Long> map = new java.util.EnumMap<>(AssetClassification.class);
            for (AssetClassification c : AssetClassification.values()) {
                map.put(c, 0L);
            }
            for (ClassifiedAsset ca : classifiedAssets) {
                map.merge(ca.status(), 1L, Long::sum);
            }
            return map;
        }

        public String formatSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append(applied ? "=== ItemsAdder Import (APPLIED) ===" : "=== ItemsAdder Import (DRY-RUN PREVIEW) ===").append('\n');
            sb.append("Imported ")
                .append(convertedCounts.getOrDefault("items", 0)).append(" items, ")
                .append(convertedCounts.getOrDefault("blocks", 0)).append(" blocks, ")
                .append(convertedCounts.getOrDefault("furniture", 0)).append(" furniture, ")
                .append(convertedCounts.getOrDefault("font_images", 0)).append(" fonts\n");
            sb.append("Converted: ").append(convertedCounts).append('\n');
            sb.append("Namespaces: ").append(generatedPackYmlPreview.keySet()).append('\n');
            if (!planFingerprint.isEmpty()) {
                sb.append("Plan token: ").append(planFingerprint).append('\n');
            }
            if (convertedCounts.getOrDefault("dictionary_read", 0) > 0
                || convertedCounts.getOrDefault("dictionary_planned", 0) > 0
                || convertedCounts.getOrDefault("dictionary_written", 0) > 0
                || convertedCounts.getOrDefault("dictionary_duplicates", 0) > 0
                || convertedCounts.getOrDefault("dictionary_skipped", 0) > 0) {
                sb.append("Dictionary: read=").append(convertedCounts.getOrDefault("dictionary_read", 0))
                    .append(", planned=").append(convertedCounts.getOrDefault("dictionary_planned", 0))
                    .append(", written=").append(convertedCounts.getOrDefault("dictionary_written", 0))
                    .append(", duplicates=").append(convertedCounts.getOrDefault("dictionary_duplicates", 0))
                    .append(", skipped=").append(convertedCounts.getOrDefault("dictionary_skipped", 0)).append('\n');
            }
            if (!skippedEmptyNamespaces.isEmpty()) {
                sb.append("Skipped empty namespaces (").append(skippedEmptyNamespaces.size()).append("): ")
                    .append(skippedEmptyNamespaces).append('\n');
            }
            if (!droppedExistingIds.isEmpty()) {
                sb.append("Dropped existing IDs (").append(droppedExistingIds.size()).append("): ")
                    .append(droppedExistingIds).append('\n');
            }
            Map<AssetClassification, Long> classCounts = classificationCounts();
            sb.append("Classification: USABLE=").append(classCounts.get(AssetClassification.USABLE))
                .append(", NEEDS_ALIGNMENT=").append(classCounts.get(AssetClassification.NEEDS_ALIGNMENT))
                .append(", NEEDS_SOURCE=").append(classCounts.get(AssetClassification.NEEDS_SOURCE))
                .append(", BLOCKED=").append(classCounts.get(AssetClassification.BLOCKED)).append('\n');
            if (!disabledItems.isEmpty()) {
                sb.append("Disabled items (").append(disabledItems.size()).append("): ")
                    .append(disabledItems).append('\n');
            }
            if (!missingAssets.isEmpty()) {
                sb.append("Missing assets (").append(missingAssets.size()).append("):\n");
                for (String m : missingAssets) {
                    sb.append("  - ").append(m).append('\n');
                }
            }
            if (!conflictingNamespaces.isEmpty()) {
                sb.append("Conflicting namespaces (").append(conflictingNamespaces.size()).append("): ")
                    .append(conflictingNamespaces).append(" (dùng --overwrite để sao lưu và ghi đè)\n");
            }
            if (!backupDirs.isEmpty()) {
                sb.append("Backups (").append(backupDirs.size()).append("):\n");
                for (Map.Entry<String, Path> b : backupDirs.entrySet()) {
                    sb.append("  - ").append(b.getKey()).append(" -> ").append(b.getValue()).append('\n');
                }
            }
            if (!unsupportedFields.isEmpty()) {
                sb.append("Unsupported fields (").append(unsupportedFields.size()).append("):\n");
                for (UnsupportedField uf : unsupportedFields) {
                    sb.append("  - ").append(uf.sourceFile()).append(" :: ").append(uf.fieldPath())
                        .append(" (").append(uf.reason()).append(")\n");
                }
            }
            if (!warnings.isEmpty()) {
                sb.append("Warnings (").append(warnings.size()).append("):\n");
                for (String w : warnings) {
                    sb.append("  - ").append(w).append('\n');
                }
            }
            return sb.toString().trim();
        }
    }

    private static List<ClassifiedAsset> buildClassifications(
        Map<String, Integer> counts,
        List<UnsupportedField> unsupported,
        List<String> missingAssets,
        List<String> conflictingNamespaces
    ) {
        List<ClassifiedAsset> out = new ArrayList<>();
        if (counts != null) {
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                if (e.getValue() != null && e.getValue() > 0) {
                    out.add(new ClassifiedAsset(
                        e.getKey() + "(" + e.getValue() + ")", e.getKey(),
                        AssetClassification.USABLE,
                        "Đã chuyển đổi " + e.getValue() + " mục " + e.getKey(),
                        "Xem thử rồi chấp nhận"
                    ));
                }
            }
        }
        if (unsupported != null) {
            for (UnsupportedField uf : unsupported) {
                out.add(new ClassifiedAsset(
                    uf.fieldPath(), uf.sourceFile(),
                    AssetClassification.NEEDS_ALIGNMENT,
                    uf.reason(),
                    "Đối chiếu thủ công và xác nhận lại"
                ));
            }
        }
        if (missingAssets != null) {
            for (String m : missingAssets) {
                out.add(new ClassifiedAsset(
                    m, "asset",
                    AssetClassification.NEEDS_SOURCE,
                    "Thiếu file nguồn gốc",
                    "Bổ sung file nguồn từ tác giả hoặc chọn tài nguyên thay thế"
                ));
            }
        }
        if (conflictingNamespaces != null) {
            for (String ns : conflictingNamespaces) {
                out.add(new ClassifiedAsset(
                    ns, "namespace",
                    AssetClassification.BLOCKED,
                    "Trùng namespace đã tồn tại",
                    "Dùng --overwrite để sao lưu và thay thế hoặc đổi namespace"
                ));
            }
        }
        return out;
    }

    private ItemsAdderImporter() {
    }

    public static ImportReport preview(Path iaRoot) throws IOException {
        return run(iaRoot, null, false, ImportOptions.DEFAULT);
    }

    public static ImportReport preview(Path iaRoot, Path outputPacksDir) throws IOException {
        return run(iaRoot, outputPacksDir, false, ImportOptions.DEFAULT);
    }

    public static ImportReport preview(Path iaRoot, Path outputPacksDir, ImportOptions options) throws IOException {
        return run(iaRoot, outputPacksDir, false, options == null ? ImportOptions.DEFAULT : options);
    }

    public static ImportReport apply(Path iaRoot, Path outputPacksDir) throws IOException {
        return run(iaRoot, outputPacksDir, true, ImportOptions.DEFAULT);
    }

    public static ImportReport apply(Path iaRoot, Path outputPacksDir, boolean overwriteExisting) throws IOException {
        return run(iaRoot, outputPacksDir, true, new ImportOptions(overwriteExisting, false, Map.of()));
    }

    public static ImportReport apply(Path iaRoot, Path outputPacksDir, ImportOptions options) throws IOException {
        return run(iaRoot, outputPacksDir, true, options == null ? ImportOptions.DEFAULT : options);
    }

    public static ImportReport importAll(Path iaDir, Path maDir) throws IOException {
        return apply(iaDir, maDir, ImportOptions.DEFAULT);
    }

    public static ImportReport importAll(Path iaDir, Path maDir, boolean overwriteExisting) throws IOException {
        return apply(iaDir, maDir, new ImportOptions(overwriteExisting, false, Map.of()));
    }

    @SuppressWarnings("unchecked")
    private static ImportReport run(Path iaRoot, Path outputPacksDir, boolean apply, ImportOptions options) throws IOException {
        return run(iaRoot, outputPacksDir, apply, options, ItemsAdderImporter::moveDirectory);
    }

    @SuppressWarnings("unchecked")
    static ImportReport run(Path iaRoot, Path outputPacksDir, boolean apply, ImportOptions options, DirectoryMover mover) throws IOException {
        boolean overwriteExisting = options.overwriteExisting();
        boolean strict = options.strict();
        boolean allowPartialOverwrite = options.allowPartialOverwrite();
        DirectoryMover activeMover = mover != null ? mover : ItemsAdderImporter::moveDirectory;
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("items", 0);
        counts.put("font_images", 0);
        counts.put("huds", 0);
        counts.put("equipment", 0);
        counts.put("blocks", 0);
        counts.put("furniture", 0);
        counts.put("recipes", 0);
        counts.put("sounds", 0);
        counts.put("dictionary", 0);
        counts.put("dictionary_read", 0);
        counts.put("dictionary_planned", 0);
        counts.put("dictionary_written", 0);
        counts.put("dictionary_duplicates", 0);
        counts.put("dictionary_skipped", 0);

        List<UnsupportedField> unsupported = new ArrayList<>();
        Map<String, List<UnsupportedField>> unsupportedByNs = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        List<String> missingAssets = new ArrayList<>();
        List<String> conflictingNamespaces = new ArrayList<>();
        List<String> unreadableTargetNamespaces = new ArrayList<>();
        List<String> skippedEmptyNamespaces = new ArrayList<>();
        List<String> translationOnlyNamespaces = new ArrayList<>();
        List<String> droppedExistingIds = new ArrayList<>();
        List<String> disabledItems = new ArrayList<>();
        Map<String, Path> backupDirs = new LinkedHashMap<>();
        Map<String, Map<String, Object>> namespaceDocs = new TreeMap<>();
        Map<String, List<AssetCopyOp>> copyOpsByNs = new TreeMap<>();
        Map<String, List<Map<String, Object>>> pendingBlockLoots = new LinkedHashMap<>();
        Map<String, Map<String, Map<String, String>>> translationsByNs = new TreeMap<>();
        Map<String, Map<String, Map<String, String>>> dictionaryOriginsByNs = new LinkedHashMap<>();
        Map<String, Map<String, String>> langOverwriteOriginsByNs = new LinkedHashMap<>();
        List<Path> parsedYamlFiles = new ArrayList<>();
        Path legacyRpDir = iaRoot.resolve("data").resolve("resource_pack");

        List<Path> nsDirs = findNamespaceDirs(iaRoot);
        if (nsDirs.isEmpty()) {
            warnings.add("Không tìm thấy cấu trúc contents/<namespace> hoặc data/items_packs/<namespace> trong " + iaRoot);
        }

        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setAllowDuplicateKeys(false);
        loaderOptions.setAllowRecursiveKeys(false);
        Yaml loader = new Yaml(new SafeConstructor(loaderOptions));

        for (Path nsDir : nsDirs) {
            Path configsDir = Files.isDirectory(nsDir.resolve("configs")) ? nsDir.resolve("configs") : nsDir;
            String folderNs = nsDir.getFileName().toString().toLowerCase(Locale.ROOT);
            List<Path> ymlFiles = listYamlFiles(configsDir);

            for (Path ymlFile : ymlFiles) {
                parsedYamlFiles.add(ymlFile);
                String relSource = iaRoot.toAbsolutePath().normalize().relativize(ymlFile.toAbsolutePath().normalize()).toString().replace('\\', '/');
                Map<String, Object> root;
                try (InputStream in = Files.newInputStream(ymlFile)) {
                    Object parsed = loader.load(in);
                    if (!(parsed instanceof Map<?, ?> map)) {
                        warnings.add("Bỏ qua file không phải YAML mapping: " + relSource);
                        continue;
                    }
                    root = (Map<String, Object>) map;
                } catch (Exception ex) {
                    warnings.add("Lỗi đọc YAML " + relSource + ": " + ex.getMessage());
                    continue;
                }

                String ns = folderNs;
                if (root.get("info") instanceof Map<?, ?> info && info.get("namespace") != null) {
                    ns = sanitizeIdSegment(String.valueOf(info.get("namespace")));
                }

                Map<String, Object> doc = namespaceDocs.computeIfAbsent(ns, k -> {
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("schema", MythicAssetsCore.SCHEMA_VERSION);
                    d.put("namespace", k);
                    return d;
                });
                List<AssetCopyOp> copies = copyOpsByNs.computeIfAbsent(ns, k -> new ArrayList<>());

                int unsupportedBefore = unsupported.size();
                boolean dictionaryConverted = collectDictionaryTranslations(
                    ns, root, relSource, translationsByNs, dictionaryOriginsByNs, counts, unsupported, warnings
                );
                boolean hudsHandled = convertHuds(ns, root.get("huds"), relSource, doc, counts, unsupported, warnings);
                detectLangOverwriteConflicts(ns, root.get("minecraft_lang_overwrite"), relSource, langOverwriteOriginsByNs, warnings);

                for (String key : root.keySet()) {
                    if ("dictionary".equals(key) && dictionaryConverted) {
                        continue;
                    }
                    if ("huds".equals(key) && hudsHandled) {
                        continue;
                    }
                    if (!SUPPORTED_TOP_SECTIONS.contains(key)) {
                        String reason = "minecraft_lang_overwrite".equals(key)
                            ? "Ghi đè ngôn ngữ vanilla Minecraft (minecraft_lang_overwrite) cần xử lý thủ công"
                            : "Section chưa được hỗ trợ tự động";
                        unsupported.add(new UnsupportedField(relSource, key, reason));
                    }
                }

                convertEquipment(ns, folderNs, root.get("armors_rendering"), relSource, doc, nsDir, legacyRpDir, copies, counts, unsupported, warnings);
                convertEquipment(ns, folderNs, root.get("equipments"), relSource, doc, nsDir, legacyRpDir, copies, counts, unsupported, warnings);
                convertItems(ns, folderNs, root.get("items"), relSource, doc, nsDir, legacyRpDir, copies, counts, unsupported, warnings, disabledItems);
                convertFonts(ns, folderNs, root.get("font_images"), relSource, doc, nsDir, legacyRpDir, copies, counts, unsupported, warnings);
                convertSounds(ns, folderNs, root.get("sounds"), relSource, doc, nsDir, legacyRpDir, copies, counts, unsupported);
                convertRecipes(ns, root.get("recipes"), relSource, doc, counts, unsupported, warnings);
                collectLoots(ns, root.get("loots"), relSource, doc, pendingBlockLoots, counts, unsupported);
                if (unsupported.size() > unsupportedBefore) {
                    unsupportedByNs.computeIfAbsent(ns, k -> new ArrayList<>())
                        .addAll(unsupported.subList(unsupportedBefore, unsupported.size()));
                }
            }
        }

        applyPendingBlockLoots(namespaceDocs, pendingBlockLoots, warnings);

        DumperOptions dumpOpts = new DumperOptions();
        dumpOpts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumpOpts.setPrettyFlow(true);
        dumpOpts.setIndent(2);
        Yaml dumper = new Yaml(dumpOpts);

        Map<String, String> previews = new TreeMap<>();
        List<String> unsafeNamespaces = new ArrayList<>();
        List<String> blockedPartialNamespaces = new ArrayList<>();
        Path transImportRoot = outputPacksDir == null
            ? null
            : outputPacksDir.toAbsolutePath().normalize().resolveSibling("translations-import");
        List<String> unwritableTranslationTargets = new ArrayList<>();
        // Check translation-only namespaces for unsafe names, non-dir obstacles, or overwrite conflicts
        for (Map.Entry<String, Map<String, Object>> entry : namespaceDocs.entrySet()) {
            String ns = entry.getKey();
            Map<String, Object> doc = entry.getValue();
            pruneEmptySections(doc);
            if (!hasConvertibleContent(doc)) {
                Map<String, Map<String, String>> nsTranslations = translationsByNs.get(ns);
                if (nsTranslations != null && !nsTranslations.isEmpty()) {
                    translationOnlyNamespaces.add(ns);
                    warnings.add("Namespace '" + ns + "' chỉ có dictionary hợp lệ: sẽ xuất sang translations-import/"
                        + ns + "/<locale>.yml (không tạo pack rỗng, không ghi đè packs/" + ns + "/).");
                    if (outputPacksDir != null && PackLoader.resolveSafe(outputPacksDir, ns) == null) {
                        unsafeNamespaces.add(ns);
                        warnings.add("Namespace không an toàn: " + ns);
                        continue;
                    }
                    if (transImportRoot != null) {
                        if (Files.exists(transImportRoot) && !Files.isDirectory(transImportRoot)) {
                            unwritableTranslationTargets.add(transImportRoot.toString());
                            warnings.add("Đường dẫn đích translations-import đã tồn tại nhưng không phải thư mục: " + transImportRoot);
                            continue;
                        }
                        Path nsTransDir = PackLoader.resolveSafe(transImportRoot, ns);
                        if (nsTransDir == null) {
                            unsafeNamespaces.add(ns);
                            warnings.add("Namespace bản dịch không an toàn: " + ns);
                        } else if (Files.exists(nsTransDir)) {
                            if (!Files.isDirectory(nsTransDir)) {
                                unwritableTranslationTargets.add(nsTransDir.toString());
                                warnings.add("Đường dẫn đích bản dịch đã tồn tại nhưng không phải thư mục: " + nsTransDir);
                            } else if (directoryHasFiles(nsTransDir)) {
                                conflictingNamespaces.add("translations:" + ns);
                                Set<String> incomingFiles = new java.util.TreeSet<>();
                                for (String loc : nsTranslations.keySet()) {
                                    incomingFiles.add(sanitizeIdSegment(loc) + ".yml");
                                }
                                List<String> filesToReplace = new ArrayList<>();
                                List<String> preservedSiblings = new ArrayList<>();
                                try (Stream<Path> walk = Files.walk(nsTransDir)) {
                                    walk.filter(Files::isRegularFile)
                                        .sorted()
                                        .forEach(f -> {
                                            String rel = nsTransDir.relativize(f).toString().replace('\\', '/');
                                            if (incomingFiles.contains(rel)) {
                                                filesToReplace.add("translations-import/" + ns + "/" + rel);
                                            } else {
                                                preservedSiblings.add("translations-import/" + ns + "/" + rel);
                                            }
                                        });
                                }
                                if (!filesToReplace.isEmpty()) {
                                    warnings.add("Tệp bản dịch sẽ được thay khi dùng --overwrite: " + filesToReplace
                                        + (preservedSiblings.isEmpty() ? "" : " (giữ nguyên: " + preservedSiblings + ")") + ".");
                                }
                                if (!apply || !overwriteExisting) {
                                    warnings.add("Bản dịch translations-import/" + ns + " đã tồn tại tại " + nsTransDir
                                        + " (dùng --overwrite để sao lưu và thay thế).");
                                }
                            }
                        }
                    }
                    continue;
                }
                skippedEmptyNamespaces.add(ns);
                warnings.add("Bỏ qua namespace '" + ns + "' vì không có nội dung chuyển đổi được (giữ nguyên đích kể cả khi có --overwrite).");
                continue;
            }
            previews.put(ns, dumper.dump(doc));

            if (outputPacksDir != null) {
                Path targetPackDir = PackLoader.resolveSafe(outputPacksDir, ns);
                if (targetPackDir == null) {
                    unsafeNamespaces.add(ns);
                    warnings.add("Namespace không an toàn: " + ns);
                    continue;
                }
                if (Files.exists(targetPackDir)) {
                    conflictingNamespaces.add(ns);
                    List<String> droppedInNs = findDroppedExistingIds(targetPackDir, ns, doc, loader, unreadableTargetNamespaces, warnings);
                    if (!droppedInNs.isEmpty()) {
                        droppedExistingIds.addAll(droppedInNs);
                        warnings.add("Ghi đè namespace '" + ns + "' sẽ làm mất " + droppedInNs.size() + " ID hiện có: " + droppedInNs);
                        if (!allowPartialOverwrite) {
                            blockedPartialNamespaces.add(ns);
                        }
                    }
                    if (!apply || !overwriteExisting) {
                        warnings.add("Namespace '" + ns + "' đã tồn tại tại " + targetPackDir
                            + " (dùng --overwrite để sao lưu và thay thế).");
                    }
                }
            }

            // Pre-flight check every queued asset before touching disk
            for (AssetCopyOp op : copyOpsByNs.getOrDefault(ns, List.of())) {
                if (isUnsafeRelativePath(op.targetRelativePath())) {
                    String msg = "Đường dẫn tài nguyên không an toàn (" + ns + "): " + op.targetRelativePath();
                    missingAssets.add(msg);
                    warnings.add(msg);
                    continue;
                }
                if (op.source() == null || !Files.isRegularFile(op.source())) {
                    String displayPath = op.source() != null ? op.source().toString() : (ns + "/" + op.targetRelativePath());
                    String msg = "Thiếu file tài nguyên gốc: " + displayPath;
                    missingAssets.add(displayPath);
                    warnings.add(msg);
                }
            }
        }

        // Warn when dash and underscore locale variants coexist (e.g. pt-br and pt_br) — keep them separate
        for (Map.Entry<String, Map<String, Map<String, String>>> nsEntry : translationsByNs.entrySet()) {
            String ns = nsEntry.getKey();
            Map<String, List<String>> byCanonical = new LinkedHashMap<>();
            for (String loc : nsEntry.getValue().keySet()) {
                byCanonical.computeIfAbsent(loc.replace('-', '_'), k -> new ArrayList<>()).add(loc);
            }
            for (List<String> variants : byCanonical.values()) {
                if (variants.size() > 1) {
                    warnings.add("Phát hiện biến thể locale dùng '-' và '_' trong namespace '" + ns + "': "
                        + variants + ". Giữ riêng từng tệp cho đến khi quản trị viên xác nhận quy tắc ánh xạ.");
                }
            }
        }

        // Compute exact unique planned dictionary entries across packs + translation-only exports
        int plannedDictionary = 0;
        for (String ns : previews.keySet()) {
            Map<String, Map<String, String>> nsTranslations = translationsByNs.get(ns);
            if (nsTranslations != null) {
                for (Map<String, String> entries : nsTranslations.values()) {
                    plannedDictionary += entries.size();
                }
            }
        }
        for (String ns : translationOnlyNamespaces) {
            Map<String, Map<String, String>> nsTranslations = translationsByNs.get(ns);
            if (nsTranslations != null) {
                for (Map<String, String> entries : nsTranslations.values()) {
                    plannedDictionary += entries.size();
                }
            }
        }
        counts.put("dictionary_planned", plannedDictionary);

        String planFingerprint = computePlanFingerprint(
            iaRoot, outputPacksDir, parsedYamlFiles, copyOpsByNs, previews,
            droppedExistingIds, unreadableTargetNamespaces, translationOnlyNamespaces
        );

        if (!apply || outputPacksDir == null) {
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }

        if (strict && !unsupported.isEmpty()) {
            warnings.add("Hủy import ở chế độ --strict vì có " + unsupported.size() + " trường chưa hỗ trợ. Pack hiện tại được giữ nguyên.");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (previews.isEmpty() && translationOnlyNamespaces.isEmpty()) {
            warnings.add("Không có thay đổi: mọi namespace trong nguồn đều không có nội dung chuyển đổi được. Thư mục đích được giữ nguyên.");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (!unsafeNamespaces.isEmpty()) {
            warnings.add("Hủy import do phát hiện namespace không an toàn. Pack hiện tại được giữ nguyên.");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (!unwritableTranslationTargets.isEmpty()) {
            warnings.add("Hủy import vì đường dẫn đích bản dịch không hợp lệ/không thể ghi: " + unwritableTranslationTargets
                + ". Pack hiện tại được giữ nguyên.");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (!unreadableTargetNamespaces.isEmpty()) {
            warnings.add("Hủy import vì không thể đọc/phân tích pack.yml đích của namespace " + unreadableTargetNamespaces
                + ". Không thể xác định ID bị mất nên thao tác bị chặn để bảo vệ dữ liệu.");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (!missingAssets.isEmpty()) {
            warnings.add("Hủy import do thiếu " + missingAssets.size() + " file tài nguyên gốc. Pack hiện tại được giữ nguyên.");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (!conflictingNamespaces.isEmpty() && !overwriteExisting) {
            warnings.add("Hủy import do trùng namespace/bản dịch " + conflictingNamespaces + ". Thêm --overwrite để sao lưu và thay thế.");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (!blockedPartialNamespaces.isEmpty()) {
            warnings.add("Chặn ghi đè cho namespace " + blockedPartialNamespaces
                + " vì sẽ làm mất ID hiện có " + droppedExistingIds
                + " (chạy preview lấy mã xác nhận rồi thêm --force-partial --confirm " + planFingerprint + " nếu chủ đích xóa).");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (!options.confirmedPlanToken().isEmpty() && !options.confirmedPlanToken().equals(planFingerprint)) {
            warnings.add("Hủy import: mã xác nhận kế hoạch không khớp (đã nhận=" + options.confirmedPlanToken()
                + ", hiện tại=" + planFingerprint
                + "). YAML hoặc tệp pack/bản dịch nguồn/đích đã thay đổi sau khi preview, vui lòng chạy lại preview.");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }
        if (allowPartialOverwrite && !droppedExistingIds.isEmpty() && options.confirmedPlanToken().isEmpty()) {
            warnings.add("Hủy import: thao tác làm mất ID hiện có " + droppedExistingIds
                + " bắt buộc phải kèm mã xác nhận từ preview (--force-partial --confirm " + planFingerprint + ").");
            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
        }

        Files.createDirectories(outputPacksDir);
        Path stagingRoot = outputPacksDir.resolve(".import-staging-" + System.nanoTime());
        Path transStagingRoot = outputPacksDir.resolve(".import-trans-staging-" + System.nanoTime());
        Path combinedValidationRoot = outputPacksDir.resolve(".import-validate-" + System.nanoTime());
        List<CommittedNamespace> committed = new ArrayList<>();
        try {
            if (!previews.isEmpty()) {
                Files.createDirectories(stagingRoot);
                for (Map.Entry<String, String> entry : previews.entrySet()) {
                    String ns = entry.getKey();
                    Path stagedPackDir = PackLoader.resolveSafe(stagingRoot, ns);
                    if (stagedPackDir == null) {
                        warnings.add("Hủy import: không thể tạo thư mục staging cho namespace " + ns);
                        return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                            backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
                    }
                    Files.createDirectories(stagedPackDir);
                    Files.writeString(stagedPackDir.resolve("pack.yml"), entry.getValue(), StandardCharsets.UTF_8);

                    for (AssetCopyOp op : copyOpsByNs.getOrDefault(ns, List.of())) {
                        Path dest = PackLoader.resolveSafe(stagedPackDir, op.targetRelativePath());
                        if (dest == null) {
                            warnings.add("Hủy import: đường dẫn tài nguyên không an toàn: " + op.targetRelativePath());
                            return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                                backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
                        }
                        Files.createDirectories(dest.getParent());
                        Files.copy(op.source(), dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }

                    Map<String, Map<String, String>> nsTranslations = translationsByNs.get(ns);
                    if (nsTranslations != null && !nsTranslations.isEmpty()) {
                        Path transDir = stagedPackDir.resolve("translations");
                        Files.createDirectories(transDir);
                        for (Map.Entry<String, Map<String, String>> locEntry : nsTranslations.entrySet()) {
                            String safeLocale = sanitizeIdSegment(locEntry.getKey());
                            Files.writeString(transDir.resolve(safeLocale + ".yml"), dumper.dump(locEntry.getValue()), StandardCharsets.UTF_8);
                        }
                    }
                }

                // Validate staged packs TOGETHER with all unchanged sibling packs so cross-pack references are checked
                Files.createDirectories(combinedValidationRoot);
                Set<String> replacingNamespaces = previews.keySet();
                try (Stream<Path> existingEntries = Files.list(outputPacksDir)) {
                    for (Path entry : existingEntries.toList()) {
                        String name = entry.getFileName().toString();
                        if (!Files.isDirectory(entry) || name.startsWith(".") || replacingNamespaces.contains(name)) {
                            continue;
                        }
                        copyDirectoryTree(entry, combinedValidationRoot.resolve(name));
                    }
                }
                for (String ns : replacingNamespaces) {
                    copyDirectoryTree(stagingRoot.resolve(ns), combinedValidationRoot.resolve(ns));
                }

                Path importsDir = outputPacksDir.toAbsolutePath().normalize().resolveSibling("imports");
                DeterministicPackBuilder validator = new DeterministicPackBuilder(
                    PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
                );
                var validation = validator.validate(combinedValidationRoot, importsDir);
                List<ValidationIssue> errors = validation.issues().stream()
                    .filter(i -> i.severity() == ValidationIssue.Severity.ERROR)
                    .toList();
                if (!errors.isEmpty()) {
                    for (ValidationIssue err : errors) {
                        warnings.add("Lỗi xác thực staging [" + err.code() + "] " + err.fieldPath() + ": " + err.message());
                    }
                    warnings.add("Hủy import do dữ liệu staging hoặc tham chiếu chéo giữa các pack không hợp lệ. Pack hiện tại được giữ nguyên.");
                    return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                        backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
                }
            }

            // Stage ALL translation-only namespaces AND ensure transImportRoot exists BEFORE committing ANY pack
            if (!translationOnlyNamespaces.isEmpty() && transImportRoot != null) {
                try {
                    Files.createDirectories(transImportRoot);
                } catch (IOException ex) {
                    warnings.add("Hủy import: không thể tạo thư mục translations-import (" + ex.getMessage() + "). Pack hiện tại được giữ nguyên.");
                    return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                        backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
                }
                Files.createDirectories(transStagingRoot);
                for (String ns : translationOnlyNamespaces) {
                    Map<String, Map<String, String>> nsTranslations = translationsByNs.get(ns);
                    if (nsTranslations == null || nsTranslations.isEmpty()) {
                        continue;
                    }
                    Path stagedNsTrans = PackLoader.resolveSafe(transStagingRoot, ns);
                    if (stagedNsTrans == null) {
                        warnings.add("Hủy import: không thể tạo thư mục staging bản dịch cho namespace " + ns);
                        return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                            backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
                    }
                    Files.createDirectories(stagedNsTrans);
                    Path existingNsTrans = PackLoader.resolveSafe(transImportRoot, ns);
                    if (existingNsTrans != null && Files.isDirectory(existingNsTrans)) {
                        copyDirectoryTree(existingNsTrans, stagedNsTrans);
                    }
                    for (Map.Entry<String, Map<String, String>> locEntry : nsTranslations.entrySet()) {
                        String safeLocale = sanitizeIdSegment(locEntry.getKey());
                        Files.writeString(stagedNsTrans.resolve(safeLocale + ".yml"), dumper.dump(locEntry.getValue()), StandardCharsets.UTF_8);
                    }
                }
            }

            // Unified atomic commit (packs + translation-only exports) with full rollback safety
            String stamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
                .withZone(java.time.ZoneOffset.UTC)
                .format(java.time.Instant.now());
            Path backupRoot = outputPacksDir.toAbsolutePath().normalize().resolveSibling("backups");
            try {
                for (String ns : previews.keySet()) {
                    Path stagedPackDir = stagingRoot.resolve(ns);
                    Path targetPackDir = PackLoader.resolveSafe(outputPacksDir, ns);
                    if (targetPackDir == null) {
                        continue;
                    }
                    Path backupPath = null;
                    if (Files.exists(targetPackDir)) {
                        Files.createDirectories(backupRoot);
                        backupPath = uniqueBackupPath(backupRoot, "import-" + ns + "-" + stamp);
                        activeMover.move(targetPackDir, backupPath);
                        backupDirs.put(ns, backupPath);
                    }
                    try {
                        activeMover.move(stagedPackDir, targetPackDir);
                    } catch (IOException | RuntimeException ex) {
                        rollbackSingle(targetPackDir, backupPath);
                        throw ex;
                    }
                    committed.add(new CommittedNamespace(ns, targetPackDir, backupPath));
                }

                if (!translationOnlyNamespaces.isEmpty() && transImportRoot != null) {
                    for (String ns : translationOnlyNamespaces) {
                        Path stagedNsTrans = transStagingRoot.resolve(ns);
                        if (!Files.isDirectory(stagedNsTrans)) {
                            continue;
                        }
                        Path targetNsTrans = PackLoader.resolveSafe(transImportRoot, ns);
                        if (targetNsTrans == null) {
                            continue;
                        }
                        Path backupPath = null;
                        if (Files.exists(targetNsTrans)) {
                            Files.createDirectories(backupRoot);
                            backupPath = uniqueBackupPath(backupRoot, "import-translations-" + ns + "-" + stamp);
                            activeMover.move(targetNsTrans, backupPath);
                            backupDirs.put("translations:" + ns, backupPath);
                        }
                        try {
                            activeMover.move(stagedNsTrans, targetNsTrans);
                        } catch (IOException | RuntimeException ex) {
                            rollbackSingle(targetNsTrans, backupPath);
                            throw ex;
                        }
                        committed.add(new CommittedNamespace("translations:" + ns, targetNsTrans, backupPath));
                    }
                }
            } catch (IOException | RuntimeException ex) {
                for (int i = committed.size() - 1; i >= 0; i--) {
                    CommittedNamespace prev = committed.get(i);
                    rollbackSingle(prev.targetPackDir(), prev.backupPath());
                }
                backupDirs.clear();
                warnings.add("Lỗi ghi khi commit import (đã hoàn nguyên toàn bộ pack và bản dịch): " + ex.getMessage());
                return buildReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
                    backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
            }

            // Count dictionary entries written ONLY after the entire transaction succeeded
            for (String ns : previews.keySet()) {
                Map<String, Map<String, String>> nsTranslations = translationsByNs.get(ns);
                if (nsTranslations != null) {
                    for (Map<String, String> entries : nsTranslations.values()) {
                        counts.merge("dictionary_written", entries.size(), Integer::sum);
                    }
                }
            }
            for (String ns : translationOnlyNamespaces) {
                Map<String, Map<String, String>> nsTranslations = translationsByNs.get(ns);
                if (nsTranslations != null) {
                    for (Map<String, String> entries : nsTranslations.values()) {
                        counts.merge("dictionary_written", entries.size(), Integer::sum);
                    }
                }
            }
        } finally {
            deleteQuietly(stagingRoot);
            deleteQuietly(transStagingRoot);
            deleteQuietly(combinedValidationRoot);
        }

        return buildReport(true, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
            backupDirs, disabledItems, skippedEmptyNamespaces, droppedExistingIds, planFingerprint);
    }

    private record CommittedNamespace(String ns, Path targetPackDir, Path backupPath) {
    }

    private static boolean directoryHasFiles(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.anyMatch(Files::isRegularFile);
        }
    }

    private static void copyDirectoryTree(Path sourceDir, Path targetDir) throws IOException {
        if (!Files.isDirectory(sourceDir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(sourceDir)) {
            for (Path src : walk.toList()) {
                Path rel = sourceDir.relativize(src);
                Path dest = rel.toString().isEmpty() ? targetDir : targetDir.resolve(rel);
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dest);
                } else if (Files.isRegularFile(src)) {
                    Files.createDirectories(dest.getParent());
                    Files.copy(src, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void hashDirectoryContents(MessageDigest md, String prefix, Path dir) throws IOException {
        if (dir == null || !Files.isDirectory(dir)) {
            updateDigest(md, prefix + ":<absent>\n");
            return;
        }
        List<Path> files;
        try (Stream<Path> walk = Files.walk(dir)) {
            files = walk.filter(Files::isRegularFile)
                .sorted(Comparator.comparing(p -> dir.relativize(p).toString().replace('\\', '/')))
                .toList();
        }
        for (Path f : files) {
            String rel = dir.relativize(f).toString().replace('\\', '/');
            updateDigest(md, prefix + ":" + rel + "\n");
            md.update(Files.readAllBytes(f));
            updateDigest(md, "\n");
        }
    }

    private static String computePlanFingerprint(
        Path iaRoot,
        Path outputPacksDir,
        List<Path> parsedYamlFiles,
        Map<String, List<AssetCopyOp>> copyOpsByNs,
        Map<String, String> previews,
        List<String> droppedExistingIds,
        List<String> unreadableTargetNamespaces,
        List<String> translationOnlyNamespaces
    ) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            updateDigest(md, "schema:" + MythicAssetsCore.SCHEMA_VERSION + "\n");
            Path normIa = iaRoot.toAbsolutePath().normalize();
            List<Path> sortedYamls = new ArrayList<>(parsedYamlFiles);
            sortedYamls.sort(Comparator.comparing(Path::toString));
            for (Path yml : sortedYamls) {
                updateDigest(md, "src_yml:" + normIa.relativize(yml.toAbsolutePath().normalize()).toString().replace('\\', '/') + "\n");
                if (Files.isRegularFile(yml)) {
                    md.update(Files.readAllBytes(yml));
                }
                updateDigest(md, "\n");
            }
            for (Map.Entry<String, List<AssetCopyOp>> e : copyOpsByNs.entrySet()) {
                List<AssetCopyOp> ops = new ArrayList<>(e.getValue());
                ops.sort(Comparator.comparing(AssetCopyOp::targetRelativePath));
                for (AssetCopyOp op : ops) {
                    updateDigest(md, "asset:" + e.getKey() + ":" + op.targetRelativePath() + "\n");
                    if (op.source() != null && Files.isRegularFile(op.source())) {
                        md.update(Files.readAllBytes(op.source()));
                    } else {
                        updateDigest(md, "<missing>");
                    }
                    updateDigest(md, "\n");
                }
            }
            for (Map.Entry<String, String> p : previews.entrySet()) {
                updateDigest(md, "preview:" + p.getKey() + "\n" + p.getValue() + "\n");
                if (outputPacksDir != null) {
                    Path targetPackDir = PackLoader.resolveSafe(outputPacksDir, p.getKey());
                    hashDirectoryContents(md, "target:" + p.getKey(), targetPackDir);
                }
            }
            Path transImportRoot = outputPacksDir == null
                ? null
                : outputPacksDir.toAbsolutePath().normalize().resolveSibling("translations-import");
            for (String ns : translationOnlyNamespaces) {
                if (transImportRoot != null) {
                    Path nsTransDir = PackLoader.resolveSafe(transImportRoot, ns);
                    hashDirectoryContents(md, "target_trans:" + ns, nsTransDir);
                }
            }
            List<String> sortedDropped = new ArrayList<>(droppedExistingIds);
            sortedDropped.sort(String::compareTo);
            updateDigest(md, "dropped:" + sortedDropped + "\n");
            List<String> sortedUnreadable = new ArrayList<>(unreadableTargetNamespaces);
            sortedUnreadable.sort(String::compareTo);
            updateDigest(md, "unreadable:" + sortedUnreadable + "\n");
            List<String> sortedTransOnly = new ArrayList<>(translationOnlyNamespaces);
            sortedTransOnly.sort(String::compareTo);
            updateDigest(md, "transOnly:" + sortedTransOnly + "\n");
            return HexFormat.of().formatHex(md.digest()).substring(0, 16);
        } catch (IOException | NoSuchAlgorithmException ex) {
            return "plan-error";
        }
    }

    private static void updateDigest(MessageDigest md, String text) {
        md.update(text.getBytes(StandardCharsets.UTF_8));
    }

    private static void rollbackSingle(Path targetPackDir, Path backupPath) {
        if (targetPackDir != null && Files.exists(targetPackDir) && backupPath != null) {
            deleteQuietly(targetPackDir);
        } else if (targetPackDir != null && Files.exists(targetPackDir) && backupPath == null) {
            deleteQuietly(targetPackDir);
        }
        if (backupPath != null && Files.exists(backupPath) && targetPackDir != null && !Files.exists(targetPackDir)) {
            try {
                moveDirectory(backupPath, targetPackDir);
            } catch (IOException ignored) {
            }
        }
    }

    private static ImportReport buildReport(
        boolean applied,
        Map<String, Integer> counts,
        List<UnsupportedField> unsupported,
        List<String> warnings,
        Map<String, String> previews,
        List<String> missingAssets,
        List<String> conflictingNamespaces,
        Map<String, Path> backupDirs,
        List<String> disabledItems,
        List<String> skippedEmptyNamespaces,
        List<String> droppedExistingIds,
        String planFingerprint
    ) {
        return new ImportReport(
            applied, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces,
            backupDirs, disabledItems,
            buildClassifications(counts, unsupported, missingAssets, conflictingNamespaces),
            skippedEmptyNamespaces, droppedExistingIds, planFingerprint
        );
    }

    private static void pruneEmptySections(Map<String, Object> doc) {
        doc.entrySet().removeIf(e -> {
            String key = e.getKey();
            if ("schema".equals(key) || "namespace".equals(key)) {
                return false;
            }
            Object val = e.getValue();
            if (val == null) {
                return true;
            }
            if (val instanceof Map<?, ?> m) {
                return m.isEmpty();
            }
            if (val instanceof java.util.Collection<?> c) {
                return c.isEmpty();
            }
            return false;
        });
    }

    private static boolean hasConvertibleContent(Map<String, Object> doc) {
        for (Map.Entry<String, Object> e : doc.entrySet()) {
            if ("schema".equals(e.getKey()) || "namespace".equals(e.getKey())) {
                continue;
            }
            Object v = e.getValue();
            if (v instanceof Map<?, ?> m && !m.isEmpty()) {
                return true;
            }
            if (v instanceof java.util.Collection<?> c && !c.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<String> findDroppedExistingIds(
        Path targetPackDir,
        String ns,
        Map<String, Object> newDoc,
        Yaml loader,
        List<String> unreadableTargetNamespaces,
        List<String> warnings
    ) {
        Path existingYaml = targetPackDir.resolve("pack.yml");
        if (!Files.isRegularFile(existingYaml)) {
            return List.of();
        }
        Map<String, Object> oldDoc;
        try (InputStream in = Files.newInputStream(existingYaml)) {
            Object parsed = loader.load(in);
            if (!(parsed instanceof Map<?, ?> m)) {
                unreadableTargetNamespaces.add(ns);
                warnings.add("Pack đích '" + ns + "' có pack.yml không phải YAML mapping: chặn ghi đè để bảo vệ dữ liệu.");
                return List.of();
            }
            oldDoc = (Map<String, Object>) m;
        } catch (Exception ex) {
            unreadableTargetNamespaces.add(ns);
            warnings.add("Không thể đọc pack.yml đích của '" + ns + "' (" + ex.getMessage() + "): chặn ghi đè để bảo vệ dữ liệu.");
            return List.of();
        }
        Set<String> dropped = new LinkedHashSet<>();
        for (String section : ALL_REGISTRY_SECTIONS) {
            if (!(oldDoc.get(section) instanceof Map<?, ?> oldSec) || oldSec.isEmpty()) {
                continue;
            }
            Map<?, ?> newSec = newDoc.get(section) instanceof Map<?, ?> m ? m : Map.of();
            for (Object k : oldSec.keySet()) {
                String key = String.valueOf(k);
                if (!newSec.containsKey(k) && !newSec.containsKey(key)) {
                    dropped.add(section + ":" + ns + ":" + key);
                }
            }
        }
        return new ArrayList<>(dropped);
    }

    @SuppressWarnings("unchecked")
    private static void convertItems(
        String ns, String folderNs, Object raw, String source,
        Map<String, Object> doc, Path nsDir, Path legacyRpDir, List<AssetCopyOp> copies,
        Map<String, Integer> counts, List<UnsupportedField> unsupported, List<String> warnings,
        List<String> disabledItems
    ) {
        if (!(raw instanceof Map<?, ?> itemsMap)) {
            return;
        }
        Map<String, Object> outItems = getOrCreateSection(doc, "items");
        Map<String, Object> outFurniture = null;

        for (Map.Entry<?, ?> e : itemsMap.entrySet()) {
            String itemKey = sanitizeIdSegment(String.valueOf(e.getKey()));
            if (!(e.getValue() instanceof Map<?, ?> itemRaw)) {
                continue;
            }
            Map<String, Object> src = (Map<String, Object>) itemRaw;
            String field = "items." + e.getKey();

            // Skip disabled ItemsAdder items explicitly without queuing their assets or emitting blocks/furniture
            if (src.containsKey("enabled") && !Boolean.parseBoolean(String.valueOf(src.get("enabled")))) {
                String fullId = ns + ":" + itemKey;
                disabledItems.add(fullId);
                warnings.add("Bỏ qua item bị tắt (enabled: false): " + fullId + " (" + source + ")");
                continue;
            }

            Map<String, Object> dst = new LinkedHashMap<>();

            // Display name, lore, templates/variants, modern components
            if (src.containsKey("display_name")) {
                dst.put("name", String.valueOf(src.get("display_name")));
            } else if (src.containsKey("name")) {
                dst.put("name", String.valueOf(src.get("name")));
            }
            if (src.get("lore") instanceof List<?> lore) {
                dst.put("lore", lore.stream().map(String::valueOf).toList());
            }
            if (src.get("template") != null && Boolean.parseBoolean(String.valueOf(src.get("template")))) {
                dst.put("template", true);
            }
            if (src.get("variant_of") != null) {
                String rawRef = String.valueOf(src.get("variant_of")).trim();
                int colon = rawRef.indexOf(':');
                String cleanRef = colon >= 0
                    ? sanitizeIdSegment(rawRef.substring(0, colon)) + ":" + sanitizeIdSegment(rawRef.substring(colon + 1))
                    : sanitizeIdSegment(rawRef);
                dst.put("variant_of", cleanRef);
            }
            if (src.get("max_stack_size") instanceof Number n) {
                dst.put("max_stack_size", n.intValue());
            }
            if (src.get("auto_update") instanceof Map<?, ?> au && au.containsKey("enabled")) {
                dst.put("auto_update", Boolean.parseBoolean(String.valueOf(au.get("enabled"))));
            } else if (src.get("auto_update") instanceof Boolean b) {
                dst.put("auto_update", b);
            }
            if (src.get("fuel") instanceof Number n) {
                dst.put("fuel_burn_ticks", n.intValue());
            } else if (src.get("fuel") instanceof Map<?, ?> fMap && fMap.get("burn_ticks") instanceof Number n) {
                dst.put("fuel_burn_ticks", n.intValue());
            }

            // Material + legacy resource mapping OR modern IA 4.0.13+ graphics mapping
            String material = src.get("material") != null
                ? String.valueOf(src.get("material")).trim().toUpperCase(Locale.ROOT)
                : null;
            if (src.get("resource") instanceof Map<?, ?> resRaw) {
                Map<String, Object> res = (Map<String, Object>) resRaw;
                if (res.get("material") != null) {
                    material = String.valueOf(res.get("material")).trim().toUpperCase(Locale.ROOT);
                }
                if (res.get("model_id") instanceof Number n) {
                    dst.put("custom_model_data", n.intValue());
                }
                String modelPath = res.get("model_path") != null ? String.valueOf(res.get("model_path")) : null;
                boolean generate = !res.containsKey("generate") || Boolean.parseBoolean(String.valueOf(res.get("generate")));

                if (!generate && modelPath != null && !modelPath.isBlank()) {
                    String normModel = stripPrefix(stripExtension(normalizeRel(modelPath), ".json"), "models/");
                    dst.put("model", ns + ":" + normModel);
                    queueAsset(nsDir, legacyRpDir, folderNs, ns, "models/" + normModel + ".json", "models/" + normModel + ".json", copies);
                } else if (res.get("textures") instanceof List<?> texList && !texList.isEmpty()) {
                    String firstTex = stripPrefix(stripExtension(normalizeRel(String.valueOf(texList.get(0))), ".png"), "textures/");
                    dst.put("texture", firstTex);
                    queueAsset(nsDir, legacyRpDir, folderNs, ns, "textures/" + firstTex + ".png", "textures/" + firstTex + ".png", copies);
                }
                for (String rk : res.keySet()) {
                    if (!Set.of("material", "generate", "textures", "model_path", "model_id").contains(rk)) {
                        unsupported.add(new UnsupportedField(source, field + ".resource." + rk, "Trường resource chưa được ánh xạ"));
                    }
                }
            }
            if (src.get("graphics") instanceof Map<?, ?> gRaw) {
                Map<String, Object> gDst = convertGraphics(ns, folderNs, (Map<String, Object>) gRaw, nsDir, legacyRpDir, copies);
                if (!gDst.isEmpty()) {
                    dst.put("graphics", gDst);
                }
            }
            if (material != null) {
                dst.put("material", material);
            } else if (!dst.containsKey("variant_of")) {
                dst.put("material", "PAPER");
            }

            // Durability
            if (src.get("durability") instanceof Map<?, ?> dur) {
                if (dur.get("max_custom_durability") instanceof Number n) {
                    dst.put("max_durability", n.intValue());
                }
                if (dur.get("unbreakable") != null && Boolean.parseBoolean(String.valueOf(dur.get("unbreakable")))) {
                    dst.put("unbreakable", true);
                }
            }

            // Enchantments
            if (src.get("enchants") instanceof List<?> enchList) {
                Map<String, Integer> enchMap = new LinkedHashMap<>();
                for (Object enchObj : enchList) {
                    String s = String.valueOf(enchObj);
                    String[] parts = s.split(":");
                    if (parts.length == 2) {
                        try {
                            enchMap.put(parts[0].trim().toLowerCase(Locale.ROOT), Integer.parseInt(parts[1].trim()));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
                if (!enchMap.isEmpty()) {
                    dst.put("enchantments", enchMap);
                }
            }

            // Specific properties (armor, block)
            if (src.get("specific_properties") instanceof Map<?, ?> specRaw) {
                Map<String, Object> spec = (Map<String, Object>) specRaw;
                if (spec.get("armor") instanceof Map<?, ?> armor) {
                    String slot = armor.get("slot") != null ? String.valueOf(armor.get("slot")).toUpperCase(Locale.ROOT) : "HEAD";
                    String eqId = armor.get("custom_armor") != null ? String.valueOf(armor.get("custom_armor")) : null;
                    if (eqId != null) {
                        Map<String, Object> eqRef = new LinkedHashMap<>();
                        eqRef.put("id", eqId.contains(":") ? eqId : ns + ":" + sanitizeIdSegment(eqId));
                        eqRef.put("slot", slot);
                        dst.put("equipment", eqRef);
                    }
                }
                if (spec.get("block") instanceof Map<?, ?> block) {
                    convertBlockDefinition(ns, itemKey, source, field + ".specific_properties.block",
                        block, doc, counts, unsupported, warnings);
                }
                for (String sk : spec.keySet()) {
                    if (!Set.of("armor", "block").contains(sk)) {
                        unsupported.add(new UnsupportedField(source, field + ".specific_properties." + sk, "Thuộc tính đặc thù chưa hỗ trợ"));
                    }
                }
            }

            // Behaviours (block, furniture, furniture_sit)
            if (src.get("behaviours") instanceof Map<?, ?> behRaw) {
                Map<String, Object> beh = (Map<String, Object>) behRaw;
                if (beh.get("block") instanceof Map<?, ?> block) {
                    convertBlockDefinition(ns, itemKey, source, field + ".behaviours.block",
                        block, doc, counts, unsupported, warnings);
                }
                if (beh.get("furniture") instanceof Map<?, ?> furn) {
                    if (outFurniture == null) {
                        outFurniture = getOrCreateSection(doc, "furniture");
                    }
                    Map<String, Object> fDef = new LinkedHashMap<>();
                    fDef.put("item", ns + ":" + itemKey);
                    boolean fixedRotation = furn.get("fixed_rotation") != null && Boolean.parseBoolean(String.valueOf(furn.get("fixed_rotation")));
                    fDef.put("rotatable", !fixedRotation);
                    if (furn.get("solid") != null) {
                        fDef.put("solid", Boolean.parseBoolean(String.valueOf(furn.get("solid"))));
                    }
                    if (furn.get("light_level") instanceof Number n) {
                        fDef.put("light_level", n.intValue());
                    }
                    if (furn.get("hitbox") instanceof Map<?, ?> hb) {
                        double len = hb.get("length") instanceof Number n ? n.doubleValue() : 1.0;
                        double wid = hb.get("width") instanceof Number n ? n.doubleValue() : 1.0;
                        double h = hb.get("height") instanceof Number n ? n.doubleValue() : 1.0;
                        fDef.put("hitbox_width", Math.max(len, wid));
                        fDef.put("hitbox_height", h);
                    }
                    if (furn.get("sound") instanceof Map<?, ?> sound) {
                        if (sound.get("place") instanceof Map<?, ?> p && p.get("name") != null) {
                            fDef.put("place_sound", String.valueOf(p.get("name")));
                        } else if (sound.get("place") != null && !(sound.get("place") instanceof Map<?, ?>)) {
                            fDef.put("place_sound", String.valueOf(sound.get("place")));
                        }
                        if (sound.get("break") instanceof Map<?, ?> b && b.get("name") != null) {
                            fDef.put("break_sound", String.valueOf(b.get("name")));
                        } else if (sound.get("break") != null && !(sound.get("break") instanceof Map<?, ?>)) {
                            fDef.put("break_sound", String.valueOf(sound.get("break")));
                        }
                    }
                    if (furn.get("place_sound") != null) {
                        fDef.put("place_sound", String.valueOf(furn.get("place_sound")));
                    }
                    if (furn.get("break_sound") != null) {
                        fDef.put("break_sound", String.valueOf(furn.get("break_sound")));
                    }
                    Object sitObj = beh.get("furniture_sit");
                    if (sitObj instanceof Map<?, ?> || (sitObj instanceof Boolean b && b)) {
                        fDef.put("sittable", true);
                    }
                    if (outFurniture.containsKey(itemKey)) {
                        warnings.add("Trùng ID furniture '" + ns + ":" + itemKey + "' trong " + source + " (ghi đè định nghĩa trước)");
                    } else {
                        counts.merge("furniture", 1, Integer::sum);
                    }
                    outFurniture.put(itemKey, fDef);
                }
                for (String bk : beh.keySet()) {
                    if (!Set.of("block", "furniture", "furniture_sit").contains(bk)) {
                        unsupported.add(new UnsupportedField(source, field + ".behaviours." + bk, "Behaviour chưa được ánh xạ"));
                    }
                }
            }

            // Unknown item fields reported explicitly
            for (String ik : src.keySet()) {
                if (!Set.of(
                    "display_name", "name", "material", "lore", "resource", "graphics",
                    "durability", "enchants", "specific_properties", "behaviours",
                    "enabled", "permission", "template", "variant_of", "max_stack_size",
                    "auto_update", "fuel"
                ).contains(ik)) {
                    unsupported.add(new UnsupportedField(source, field + "." + ik, "Trường item chưa được ánh xạ"));
                }
            }

            if (outItems.containsKey(itemKey)) {
                warnings.add("Trùng ID item '" + ns + ":" + itemKey + "' trong " + source + " (ghi đè định nghĩa trước)");
            } else {
                counts.merge("items", 1, Integer::sum);
            }
            outItems.put(itemKey, dst);
        }
    }

    private static void convertBlockDefinition(
        String ns, String itemKey, String source, String fieldPath,
        Map<?, ?> block, Map<String, Object> doc,
        Map<String, Integer> counts, List<UnsupportedField> unsupported, List<String> warnings
    ) {
        Map<String, Object> outBlocks = getOrCreateSection(doc, "blocks");
        Map<String, Object> bDef = new LinkedHashMap<>();
        bDef.put("item", ns + ":" + itemKey);
        bDef.put("base_block", "BARRIER");
        if (block.get("light_level") instanceof Number n) {
            bDef.put("light_level", n.intValue());
        }
        if (block.get("hardness") instanceof Number n) {
            bDef.put("hardness", n.doubleValue());
        }
        if (block.get("cancel_drop") != null && Boolean.parseBoolean(String.valueOf(block.get("cancel_drop")))) {
            bDef.put("drop_self", false);
        }
        if (block.get("sound") instanceof Map<?, ?> sound) {
            if (sound.get("place") instanceof Map<?, ?> p && p.get("name") != null) {
                bDef.put("place_sound", String.valueOf(p.get("name")));
            } else if (sound.get("place") != null && !(sound.get("place") instanceof Map<?, ?>)) {
                bDef.put("place_sound", String.valueOf(sound.get("place")));
            }
            if (sound.get("break") instanceof Map<?, ?> b && b.get("name") != null) {
                bDef.put("break_sound", String.valueOf(b.get("name")));
            } else if (sound.get("break") != null && !(sound.get("break") instanceof Map<?, ?>)) {
                bDef.put("break_sound", String.valueOf(sound.get("break")));
            }
        }
        if (block.get("break_tools_whitelist") instanceof List<?> whitelist && !whitelist.isEmpty()) {
            Map<String, Object> toolMap = inferToolSpec(whitelist);
            if (!toolMap.isEmpty()) {
                bDef.put("tool", toolMap);
            }
        }
        if (block.get("loots") instanceof Map<?, ?> inlineLoots) {
            List<Map<String, Object>> drops = convertLootItems(inlineLoots.get("items"));
            if (!drops.isEmpty()) {
                bDef.put("drops", drops);
            }
        } else if (block.get("loots") instanceof List<?> inlineDropList) {
            List<Map<String, Object>> drops = convertLootItemList(inlineDropList);
            if (!drops.isEmpty()) {
                bDef.put("drops", drops);
            }
        }
        if (block.get("placed_model") instanceof Map<?, ?> placedModel) {
            Set<String> knownPlacedModelKeys = Set.of(
                "type", "break_particles", "shift_up", "rotable",
                "placeable_on_water", "placeable_on_lava", "custom_variated"
            );
            for (Object pkObj : placedModel.keySet()) {
                String pk = String.valueOf(pkObj);
                if (!knownPlacedModelKeys.contains(pk)) {
                    unsupported.add(new UnsupportedField(
                        source, fieldPath + ".placed_model." + pk, "Thuộc tính placed_model chưa được ánh xạ"
                    ));
                }
            }
        }
        for (Object bkObj : block.keySet()) {
            String bk = String.valueOf(bkObj);
            if (!Set.of("light_level", "hardness", "cancel_drop", "placed_model", "sound", "break_tools_whitelist", "loots").contains(bk)) {
                unsupported.add(new UnsupportedField(source, fieldPath + "." + bk, "Thuộc tính block chưa được ánh xạ"));
            }
        }
        if (outBlocks.containsKey(itemKey)) {
            warnings.add("Trùng ID block '" + ns + ":" + itemKey + "' trong " + source + " (ghi đè định nghĩa trước)");
        } else {
            counts.merge("blocks", 1, Integer::sum);
        }
        outBlocks.put(itemKey, bDef);
    }

    @SuppressWarnings("unchecked")
    private static void convertFonts(
        String ns, String folderNs, Object raw, String source,
        Map<String, Object> doc, Path nsDir, Path legacyRpDir, List<AssetCopyOp> copies,
        Map<String, Integer> counts, List<UnsupportedField> unsupported, List<String> warnings
    ) {
        if (!(raw instanceof Map<?, ?> fontMap)) {
            return;
        }
        Map<String, Object> outFonts = getOrCreateSection(doc, "font_images");
        for (Map.Entry<?, ?> e : fontMap.entrySet()) {
            String key = sanitizeIdSegment(String.valueOf(e.getKey()));
            if (!(e.getValue() instanceof Map<?, ?> fmRaw)) {
                continue;
            }
            Map<String, Object> fm = (Map<String, Object>) fmRaw;
            Object pathObj = fm.get("path");
            if (pathObj == null) {
                unsupported.add(new UnsupportedField(source, "font_images." + e.getKey(), "Thiếu trường path"));
                continue;
            }
            String relTex = stripPrefix(stripExtension(normalizeRel(String.valueOf(pathObj)), ".png"), "textures/");
            Map<String, Object> dst = new LinkedHashMap<>();
            dst.put("texture", relTex);
            dst.put("ascent", fm.get("y_position") instanceof Number n ? n.intValue() : 7);
            dst.put("height", fm.get("scale_ratio") instanceof Number n ? n.intValue() : 8);
            if (fm.get("symbol") != null) {
                dst.put("symbol", String.valueOf(fm.get("symbol")));
            }
            queueAsset(nsDir, legacyRpDir, folderNs, ns, "textures/" + relTex + ".png", "textures/" + relTex + ".png", copies);
            if (outFonts.containsKey(key)) {
                warnings.add("Trùng ID font_image '" + ns + ":" + key + "' trong " + source + " (ghi đè định nghĩa trước)");
            } else {
                counts.merge("font_images", 1, Integer::sum);
            }
            outFonts.put(key, dst);
        }
    }

    @SuppressWarnings("unchecked")
    private static void convertEquipment(
        String ns, String folderNs, Object raw, String source,
        Map<String, Object> doc, Path nsDir, Path legacyRpDir, List<AssetCopyOp> copies,
        Map<String, Integer> counts, List<UnsupportedField> unsupported, List<String> warnings
    ) {
        if (!(raw instanceof Map<?, ?> eqMap)) {
            return;
        }
        Map<String, Object> outEq = getOrCreateSection(doc, "equipment");
        for (Map.Entry<?, ?> e : eqMap.entrySet()) {
            String key = sanitizeIdSegment(String.valueOf(e.getKey()));
            if (!(e.getValue() instanceof Map<?, ?> emRaw)) {
                continue;
            }
            Map<String, Object> em = (Map<String, Object>) emRaw;
            Map<String, Object> dst = new LinkedHashMap<>();
            if (em.get("layer_1") != null) {
                String tex = stripPrefix(stripExtension(normalizeRel(String.valueOf(em.get("layer_1"))), ".png"), "textures/");
                dst.put("humanoid", tex);
                queueAsset(nsDir, legacyRpDir, folderNs, ns, "textures/" + tex + ".png", "textures/" + tex + ".png", copies);
            }
            if (em.get("layer_2") != null) {
                String tex = stripPrefix(stripExtension(normalizeRel(String.valueOf(em.get("layer_2"))), ".png"), "textures/");
                dst.put("humanoid_leggings", tex);
                queueAsset(nsDir, legacyRpDir, folderNs, ns, "textures/" + tex + ".png", "textures/" + tex + ".png", copies);
            }
            if (dst.isEmpty()) {
                unsupported.add(new UnsupportedField(source, "armors_rendering." + e.getKey(), "Thiếu layer_1/layer_2"));
                continue;
            }
            if (outEq.containsKey(key)) {
                warnings.add("Trùng ID equipment '" + ns + ":" + key + "' trong " + source + " (ghi đè định nghĩa trước)");
            } else {
                counts.merge("equipment", 1, Integer::sum);
            }
            outEq.put(key, dst);
        }
    }

    @SuppressWarnings("unchecked")
    private static void convertSounds(
        String ns, String folderNs, Object raw, String source,
        Map<String, Object> doc, Path nsDir, Path legacyRpDir, List<AssetCopyOp> copies,
        Map<String, Integer> counts, List<UnsupportedField> unsupported
    ) {
        if (!(raw instanceof Map<?, ?> soundMap)) {
            return;
        }
        Map<String, Object> outSounds = getOrCreateSection(doc, "sounds");
        for (Map.Entry<?, ?> e : soundMap.entrySet()) {
            String key = sanitizeIdSegment(String.valueOf(e.getKey()));
            if (!(e.getValue() instanceof Map<?, ?> smRaw)) {
                continue;
            }
            Map<String, Object> sm = (Map<String, Object>) smRaw;
            Object pathObj = sm.get("path");
            if (pathObj == null) {
                unsupported.add(new UnsupportedField(source, "sounds." + e.getKey(), "Thiếu trường path"));
                continue;
            }
            String relSound = stripPrefix(stripExtension(normalizeRel(String.valueOf(pathObj)), ".ogg"), "sounds/");
            Map<String, Object> dst = new LinkedHashMap<>();
            dst.put("files", List.of(relSound));
            queueAsset(nsDir, legacyRpDir, folderNs, ns, "sounds/" + relSound + ".ogg", "sounds/" + relSound + ".ogg", copies);
            outSounds.put(key, dst);
            counts.merge("sounds", 1, Integer::sum);
        }
    }

    @SuppressWarnings("unchecked")
    private static void convertRecipes(
        String ns, Object raw, String source,
        Map<String, Object> doc, Map<String, Integer> counts, List<UnsupportedField> unsupported, List<String> warnings
    ) {
        if (!(raw instanceof Map<?, ?> recRoot)) {
            return;
        }
        Map<String, Object> outRecipes = getOrCreateSection(doc, "recipes");
        if (recRoot.get("crafting_table") instanceof Map<?, ?> ct) {
            for (Map.Entry<?, ?> e : ct.entrySet()) {
                String key = sanitizeIdSegment(String.valueOf(e.getKey()));
                if (!(e.getValue() instanceof Map<?, ?> rmRaw)) {
                    continue;
                }
                Map<String, Object> rm = (Map<String, Object>) rmRaw;
                if (rm.containsKey("enabled") && !Boolean.parseBoolean(String.valueOf(rm.get("enabled")))) {
                    warnings.add("Bỏ qua recipe bị tắt (enabled: false): recipes.crafting_table." + e.getKey() + " (" + source + ")");
                    continue;
                }
                if (!(rm.get("result") instanceof Map<?, ?> res) || res.get("item") == null) {
                    unsupported.add(new UnsupportedField(source, "recipes.crafting_table." + e.getKey(), "Thiếu result.item"));
                    continue;
                }
                Map<String, Object> dst = new LinkedHashMap<>();
                boolean shapeless = Boolean.parseBoolean(String.valueOf(rm.get("shapeless")));
                dst.put("type", shapeless ? "SHAPELESS" : "SHAPED");
                dst.put("result", String.valueOf(res.get("item")));
                dst.put("amount", res.get("amount") instanceof Number n ? n.intValue() : 1);
                if (shapeless && rm.get("ingredients") instanceof Map<?, ?> ing) {
                    dst.put("ingredients", ing.values().stream().map(String::valueOf).toList());
                } else if (rm.get("pattern") instanceof List<?> pat && rm.get("ingredients") instanceof Map<?, ?> ing) {
                    dst.put("pattern", pat.stream().map(String::valueOf).toList());
                    Map<String, String> keyMap = new LinkedHashMap<>();
                    for (Map.Entry<?, ?> ke : ing.entrySet()) {
                        keyMap.put(String.valueOf(ke.getKey()), String.valueOf(ke.getValue()));
                    }
                    dst.put("key", keyMap);
                } else {
                    unsupported.add(new UnsupportedField(source, "recipes.crafting_table." + e.getKey(), "Thiếu pattern/ingredients"));
                    continue;
                }
                outRecipes.put(key, dst);
                counts.merge("recipes", 1, Integer::sum);
            }
        }
        if (recRoot.get("cooking") instanceof Map<?, ?> cooking) {
            for (Map.Entry<?, ?> e : cooking.entrySet()) {
                String baseKey = sanitizeIdSegment(String.valueOf(e.getKey()));
                if (!(e.getValue() instanceof Map<?, ?> cmRaw)) {
                    continue;
                }
                Map<String, Object> cm = (Map<String, Object>) cmRaw;
                if (cm.containsKey("enabled") && !Boolean.parseBoolean(String.valueOf(cm.get("enabled")))) {
                    warnings.add("Bỏ qua recipe bị tắt (enabled: false): recipes.cooking." + e.getKey() + " (" + source + ")");
                    continue;
                }
                String ingredient = extractRecipeItemRef(cm.get("ingredient"));
                if (ingredient == null || ingredient.isBlank()) {
                    unsupported.add(new UnsupportedField(source, "recipes.cooking." + e.getKey(), "Thiếu ingredient"));
                    continue;
                }
                String resultItem = extractRecipeItemRef(cm.get("result"));
                if (resultItem == null || resultItem.isBlank()) {
                    unsupported.add(new UnsupportedField(source, "recipes.cooking." + e.getKey(), "Thiếu result"));
                    continue;
                }
                int amount = 1;
                if (cm.get("result") instanceof Map<?, ?> resMap && resMap.get("amount") instanceof Number n) {
                    amount = n.intValue();
                }
                double exp = cm.get("exp") instanceof Number n ? n.doubleValue()
                    : (cm.get("experience") instanceof Number n2 ? n2.doubleValue() : 0.0);
                int cookTime = cm.get("cook_time") instanceof Number n ? n.intValue()
                    : (cm.get("cooking_time") instanceof Number n2 ? n2.intValue() : 200);
                List<String> machines = new ArrayList<>();
                if (cm.get("machines") instanceof List<?> mList && !mList.isEmpty()) {
                    for (Object m : mList) {
                        if (m != null) {
                            machines.add(String.valueOf(m).trim().toUpperCase(Locale.ROOT));
                        }
                    }
                }
                if (machines.isEmpty()) {
                    machines.add("FURNACE");
                }
                boolean multi = machines.size() > 1;
                for (String machine : machines) {
                    String mappedType = switch (machine) {
                        case "FURNACE" -> "FURNACE";
                        case "BLAST_FURNACE", "BLASTING" -> "BLASTING";
                        case "SMOKER", "SMOKING" -> "SMOKING";
                        case "CAMPFIRE" -> "CAMPFIRE";
                        default -> null;
                    };
                    if (mappedType == null) {
                        unsupported.add(new UnsupportedField(
                            source, "recipes.cooking." + e.getKey() + ".machines", "Máy nấu chưa hỗ trợ: " + machine
                        ));
                        continue;
                    }
                    String recKey = multi ? baseKey + "_" + mappedType.toLowerCase(Locale.ROOT) : baseKey;
                    Map<String, Object> dst = new LinkedHashMap<>();
                    dst.put("type", mappedType);
                    dst.put("result", resultItem);
                    dst.put("amount", amount);
                    dst.put("ingredients", List.of(ingredient));
                    dst.put("experience", exp);
                    dst.put("cooking_time", cookTime);
                    outRecipes.put(recKey, dst);
                    counts.merge("recipes", 1, Integer::sum);
                }
            }
        }
        for (Object secObj : recRoot.keySet()) {
            String sec = String.valueOf(secObj);
            if (!"crafting_table".equals(sec) && !"cooking".equals(sec)) {
                unsupported.add(new UnsupportedField(source, "recipes." + sec, "Loại recipe chưa hỗ trợ tự động"));
            }
        }
    }

    private static String extractRecipeItemRef(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Map<?, ?> m && m.get("item") != null) {
            return String.valueOf(m.get("item")).trim();
        }
        return String.valueOf(raw).trim();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> convertGraphics(
        String ns, String folderNs, Map<String, Object> g, Path nsDir, Path legacyRpDir, List<AssetCopyOp> copies
    ) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (g.get("texture") != null) {
            String rel = stripPrefix(stripExtension(normalizeRel(String.valueOf(g.get("texture"))), ".png"), "textures/");
            out.put("texture", rel);
            queueAsset(nsDir, legacyRpDir, folderNs, ns, "textures/" + rel + ".png", "textures/" + rel + ".png", copies);
        }
        if (g.get("model") != null) {
            String rel = stripPrefix(stripExtension(normalizeRel(String.valueOf(g.get("model"))), ".json"), "models/");
            out.put("model", rel.contains(":") ? rel : ns + ":" + rel);
            queueAsset(nsDir, legacyRpDir, folderNs, ns, "models/" + rel + ".json", "models/" + rel + ".json", copies);
        }
        if (g.get("icon") != null) {
            String rel = stripPrefix(stripExtension(normalizeRel(String.valueOf(g.get("icon"))), ".png"), "textures/");
            out.put("icon", rel);
            queueAsset(nsDir, legacyRpDir, folderNs, ns, "textures/" + rel + ".png", "textures/" + rel + ".png", copies);
        }
        if (g.get("parent") != null) {
            out.put("parent", String.valueOf(g.get("parent")));
        }
        if (g.get("oversized_in_gui") != null) {
            out.put("oversized_in_gui", Boolean.parseBoolean(String.valueOf(g.get("oversized_in_gui"))));
        }
        if (g.get("hand_animation_on_swap") != null) {
            out.put("hand_animation_on_swap", Boolean.parseBoolean(String.valueOf(g.get("hand_animation_on_swap"))));
        }
        if (g.get("textures") instanceof Map<?, ?> texMap) {
            Map<String, String> dstTex = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : texMap.entrySet()) {
                String raw = String.valueOf(e.getValue());
                if (raw.contains(":")) {
                    dstTex.put(String.valueOf(e.getKey()), raw);
                } else {
                    String rel = stripPrefix(stripExtension(normalizeRel(raw), ".png"), "textures/");
                    dstTex.put(String.valueOf(e.getKey()), rel);
                    queueAsset(nsDir, legacyRpDir, folderNs, ns, "textures/" + rel + ".png", "textures/" + rel + ".png", copies);
                }
            }
            if (!dstTex.isEmpty()) {
                out.put("textures", dstTex);
            }
        }
        if (g.get("models") instanceof Map<?, ?> modMap) {
            Map<String, String> dstMod = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : modMap.entrySet()) {
                String rel = stripPrefix(stripExtension(normalizeRel(String.valueOf(e.getValue())), ".json"), "models/");
                dstMod.put(String.valueOf(e.getKey()), rel.contains(":") ? rel : ns + ":" + rel);
                if (!rel.contains(":")) {
                    queueAsset(nsDir, legacyRpDir, folderNs, ns, "models/" + rel + ".json", "models/" + rel + ".json", copies);
                }
            }
            if (!dstMod.isEmpty()) {
                out.put("models", dstMod);
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static void collectLoots(
        String ns, Object raw, String source, Map<String, Object> doc,
        Map<String, List<Map<String, Object>>> pendingBlockLoots,
        Map<String, Integer> counts,
        List<UnsupportedField> unsupported
    ) {
        if (!(raw instanceof Map<?, ?> lootRoot)) {
            return;
        }
        if (lootRoot.get("blocks") instanceof Map<?, ?> blockLoots) {
            for (Map.Entry<?, ?> e : blockLoots.entrySet()) {
                if (!(e.getValue() instanceof Map<?, ?> entryRaw)) {
                    continue;
                }
                Map<String, Object> entry = (Map<String, Object>) entryRaw;
                String targetRaw = entry.get("type") != null ? String.valueOf(entry.get("type")).trim() : String.valueOf(e.getKey()).trim();
                List<Map<String, Object>> drops = convertLootItems(entry.get("items"));
                if (drops.isEmpty()) {
                    continue;
                }
                if (targetRaw.contains(":")) {
                    int colon = targetRaw.indexOf(':');
                    String fullId = sanitizeIdSegment(targetRaw.substring(0, colon)) + ":" + sanitizeIdSegment(targetRaw.substring(colon + 1));
                    pendingBlockLoots.computeIfAbsent(fullId, k -> new ArrayList<>()).addAll(drops);
                } else if (targetRaw.equals(targetRaw.toUpperCase(Locale.ROOT))) {
                    // Vanilla block material loot table (e.g. NETHER_QUARTZ_ORE, SAND)
                    addTopLevelLoot(doc, sanitizeIdSegment("blk_" + e.getKey()), "BLOCK", targetRaw, entry, drops, counts);
                } else {
                    String fullId = ns + ":" + sanitizeIdSegment(targetRaw);
                    pendingBlockLoots.computeIfAbsent(fullId, k -> new ArrayList<>()).addAll(drops);
                }
            }
        }
        if (lootRoot.get("mobs") instanceof Map<?, ?> mobLoots) {
            for (Map.Entry<?, ?> e : mobLoots.entrySet()) {
                if (!(e.getValue() instanceof Map<?, ?> entryRaw)) {
                    continue;
                }
                Map<String, Object> entry = (Map<String, Object>) entryRaw;
                String targetRaw = entry.get("type") != null ? String.valueOf(entry.get("type")).trim() : String.valueOf(e.getKey()).trim();
                List<Map<String, Object>> drops = convertLootItems(entry.get("items"));
                if (!drops.isEmpty()) {
                    addTopLevelLoot(doc, sanitizeIdSegment("mob_" + e.getKey()), "MOB", targetRaw, entry, drops, counts);
                }
            }
        }
        if (lootRoot.get("fishing") instanceof Map<?, ?> fishLoots) {
            for (Map.Entry<?, ?> e : fishLoots.entrySet()) {
                if (!(e.getValue() instanceof Map<?, ?> entryRaw)) {
                    continue;
                }
                Map<String, Object> entry = (Map<String, Object>) entryRaw;
                List<Map<String, Object>> drops = convertLootItems(entry.get("items"));
                if (!drops.isEmpty()) {
                    addTopLevelLoot(doc, sanitizeIdSegment("fish_" + e.getKey()), "FISHING", "ANY", entry, drops, counts);
                }
            }
        }
        for (Object secObj : lootRoot.keySet()) {
            String sec = String.valueOf(secObj);
            if (!Set.of("blocks", "mobs", "fishing").contains(sec)) {
                unsupported.add(new UnsupportedField(source, "loots." + sec, "Loại loot chưa hỗ trợ tự động"));
            }
        }
    }

    private static void addTopLevelLoot(
        Map<String, Object> doc, String key, String type, String target,
        Map<String, Object> entry, List<Map<String, Object>> drops, Map<String, Integer> counts
    ) {
        Map<String, Object> outLoots = getOrCreateSection(doc, "loots");
        Map<String, Object> dst = new LinkedHashMap<>();
        dst.put("type", type);
        dst.put("target", target);
        if (entry.get("drop_only_first") != null) {
            dst.put("drop_only_first", Boolean.parseBoolean(String.valueOf(entry.get("drop_only_first"))));
        }
        if (entry.get("ignore_spawner") != null) {
            dst.put("ignore_spawner", Boolean.parseBoolean(String.valueOf(entry.get("ignore_spawner"))));
        }
        if (entry.get("worlds") instanceof List<?> w) {
            dst.put("worlds", w.stream().map(String::valueOf).toList());
        }
        if (entry.get("biomes") instanceof List<?> b) {
            dst.put("biomes", b.stream().map(String::valueOf).toList());
        }
        dst.put("drops", drops);
        outLoots.put(key, dst);
        counts.merge("loots", 1, Integer::sum);
    }

    @SuppressWarnings("unchecked")
    private static void applyPendingBlockLoots(
        Map<String, Map<String, Object>> namespaceDocs,
        Map<String, List<Map<String, Object>>> pendingBlockLoots,
        List<String> warnings
    ) {
        for (Map.Entry<String, List<Map<String, Object>>> e : pendingBlockLoots.entrySet()) {
            String fullId = e.getKey();
            int colon = fullId.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String ns = fullId.substring(0, colon);
            String blockKey = fullId.substring(colon + 1);
            Map<String, Object> doc = namespaceDocs.get(ns);
            if (doc == null || !(doc.get("blocks") instanceof Map<?, ?> blocksRaw)) {
                warnings.add("Bỏ qua loot cho block chưa tìm thấy: " + fullId);
                continue;
            }
            Object blockObj = blocksRaw.get(blockKey);
            if (!(blockObj instanceof Map<?, ?> blockMapRaw)) {
                warnings.add("Bỏ qua loot cho block chưa tìm thấy: " + fullId);
                continue;
            }
            Map<String, Object> blockMap = (Map<String, Object>) blockMapRaw;
            List<Map<String, Object>> existing = blockMap.get("drops") instanceof List<?> list
                ? new ArrayList<>((List<Map<String, Object>>) list)
                : new ArrayList<>();
            existing.addAll(e.getValue());
            blockMap.put("drops", existing);
        }
    }

    private static List<Map<String, Object>> convertLootItems(Object rawItems) {
        if (rawItems instanceof Map<?, ?> itemsMap) {
            return convertLootItemList(new ArrayList<>(itemsMap.values()));
        }
        if (rawItems instanceof List<?> list) {
            return convertLootItemList(list);
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> convertLootItemList(List<?> list) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object itemObj : list) {
            if (!(itemObj instanceof Map<?, ?> mRaw)) {
                continue;
            }
            Map<String, Object> m = (Map<String, Object>) mRaw;
            if (m.get("item") == null) {
                continue;
            }
            Map<String, Object> drop = new LinkedHashMap<>();
            drop.put("item", String.valueOf(m.get("item")));
            if (m.get("min_amount") instanceof Number n) {
                drop.put("min", n.intValue());
            }
            if (m.get("max_amount") instanceof Number n) {
                drop.put("max", n.intValue());
            }
            if (!drop.containsKey("min") && m.get("amount") instanceof Number n) {
                drop.put("amount", n.intValue());
            }
            if (m.get("chance") instanceof Number n) {
                double chance = n.doubleValue();
                drop.put("chance", chance > 1.0 ? Math.min(1.0, chance / 100.0) : Math.max(0.0, chance));
            }
            if (m.get("ignore_fortune") != null) {
                drop.put("fortune", !Boolean.parseBoolean(String.valueOf(m.get("ignore_fortune"))));
            }
            if (m.get("silk_touch") != null) {
                drop.put("silk_touch", Boolean.parseBoolean(String.valueOf(m.get("silk_touch"))));
            }
            out.add(drop);
        }
        return out;
    }

    private static Map<String, Object> inferToolSpec(List<?> whitelist) {
        Map<String, Integer> ranks = Map.of(
            "WOOD", 1, "WOODEN", 1, "GOLD", 1, "GOLDEN", 1,
            "STONE", 2, "COPPER", 3, "IRON", 4, "DIAMOND", 5, "NETHERITE", 6
        );
        String commonType = null;
        String lowestTier = null;
        int lowestRank = Integer.MAX_VALUE;
        for (Object obj : whitelist) {
            if (obj == null) {
                continue;
            }
            String token = String.valueOf(obj).trim().toUpperCase(Locale.ROOT);
            if (token.startsWith("MINECRAFT:")) {
                token = token.substring("MINECRAFT:".length());
            }
            String type = "ANY";
            if ("SHEARS".equals(token)) {
                type = "SHEARS";
            } else if (token.endsWith("_PICKAXE") || "PICKAXE".equals(token)) {
                type = "PICKAXE";
            } else if (token.endsWith("_AXE") || "AXE".equals(token)) {
                type = "AXE";
            } else if (token.endsWith("_SHOVEL") || "SHOVEL".equals(token)) {
                type = "SHOVEL";
            } else if (token.endsWith("_HOE") || "HOE".equals(token)) {
                type = "HOE";
            } else if (token.endsWith("_SWORD") || "SWORD".equals(token)) {
                type = "SWORD";
            }
            if (commonType == null) {
                commonType = type;
            } else if (!commonType.equals(type)) {
                commonType = "ANY";
            }
            int underscore = token.indexOf('_');
            if (underscore > 0) {
                String prefix = token.substring(0, underscore);
                Integer rank = ranks.get(prefix);
                if (rank != null && rank < lowestRank) {
                    lowestRank = rank;
                    lowestTier = "WOODEN".equals(prefix) ? "WOOD" : ("GOLDEN".equals(prefix) ? "GOLD" : prefix);
                }
            }
        }
        Map<String, Object> toolMap = new LinkedHashMap<>();
        toolMap.put("type", commonType == null ? "ANY" : commonType);
        toolMap.put("tier", lowestTier == null ? "ANY" : lowestTier);
        toolMap.put("cancel_break_wrong_tool", true);
        return toolMap;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> getOrCreateSection(Map<String, Object> doc, String section) {
        return (Map<String, Object>) doc.computeIfAbsent(section, k -> new LinkedHashMap<>());
    }

    private static void queueAsset(
        Path nsDir, Path legacyRpDir, String folderNs, String ns,
        String rpRel, String targetRel, List<AssetCopyOp> copies
    ) {
        if (nsDir != null && Files.isDirectory(nsDir)) {
            List<String> candidates = new ArrayList<>();
            // All 5 documented ItemsAdder resourcepack directory layouts
            candidates.add("resourcepack/assets/" + ns + "/" + rpRel); // Layout 2 (canonical 3.3+/4.x)
            candidates.add("resourcepack/" + ns + "/" + rpRel);        // Layout 3
            candidates.add("assets/" + ns + "/" + rpRel);              // Layout 4
            candidates.add(ns + "/" + rpRel);                          // Layout 5
            candidates.add(rpRel);                                     // Layout 1 (direct under contents/<ns>/)
            if (folderNs != null && !folderNs.isBlank() && !folderNs.equals(ns)) {
                candidates.add("resourcepack/assets/" + folderNs + "/" + rpRel);
                candidates.add("resourcepack/" + folderNs + "/" + rpRel);
                candidates.add("assets/" + folderNs + "/" + rpRel);
                candidates.add(folderNs + "/" + rpRel);
            }
            for (String rel : candidates) {
                Path candidate = PackLoader.resolveSafe(nsDir, rel);
                if (candidate != null && Files.isRegularFile(candidate)) {
                    copies.add(new AssetCopyOp(candidate, targetRel));
                    return;
                }
            }
        }
        if (legacyRpDir != null && Files.isDirectory(legacyRpDir)) {
            Path fallback = PackLoader.resolveSafe(legacyRpDir, "assets/" + ns + "/" + rpRel);
            if (fallback != null && Files.isRegularFile(fallback)) {
                copies.add(new AssetCopyOp(fallback, targetRel));
                return;
            }
        }
        Path expectedBase = nsDir != null ? nsDir.resolve("resourcepack") : legacyRpDir;
        Path expected = expectedBase != null ? PackLoader.resolveSafe(expectedBase, "assets/" + ns + "/" + rpRel) : null;
        copies.add(new AssetCopyOp(expected, targetRel));
    }

    private static boolean isUnsafeRelativePath(String rel) {
        if (rel == null || rel.isBlank()) {
            return true;
        }
        String norm = rel.replace('\\', '/');
        if (norm.startsWith("/") || norm.contains(":") || norm.contains("..")) {
            return true;
        }
        for (String seg : norm.split("/")) {
            if (".".equals(seg) || "..".equals(seg) || seg.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static Path uniqueBackupPath(Path backupRoot, String baseName) {
        Path candidate = backupRoot.resolve(baseName);
        int idx = 1;
        while (Files.exists(candidate)) {
            candidate = backupRoot.resolve(baseName + "-" + idx++);
        }
        return candidate;
    }

    private static void moveDirectory(Path src, Path dest) throws IOException {
        try {
            Files.move(src, dest, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            Files.move(src, dest);
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    private static List<Path> findNamespaceDirs(Path iaRoot) throws IOException {
        Path contents = iaRoot.resolve("contents");
        if (Files.isDirectory(contents)) {
            return listDirs(contents);
        }
        Path legacy = iaRoot.resolve("data").resolve("items_packs");
        if (Files.isDirectory(legacy)) {
            return listDirs(legacy);
        }
        if (Files.isDirectory(iaRoot)) {
            List<Path> direct = listDirs(iaRoot);
            List<Path> matched = new ArrayList<>();
            for (Path d : direct) {
                if (Files.isDirectory(d.resolve("configs")) || !listYamlFiles(d).isEmpty()) {
                    matched.add(d);
                }
            }
            if (!matched.isEmpty()) {
                return matched;
            }
        }
        return List.of();
    }

    private static List<Path> listDirs(Path root) throws IOException {
        try (Stream<Path> s = Files.list(root)) {
            return s.filter(Files::isDirectory).sorted(Comparator.comparing(p -> p.getFileName().toString())).toList();
        }
    }

    private static List<Path> listYamlFiles(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile)
                .filter(p -> {
                    String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    return name.endsWith(".yml") || name.endsWith(".yaml");
                })
                .sorted(Comparator.comparing(Path::toString))
                .toList();
        }
    }

    private static String normalizeRel(String s) {
        String n = s.trim().replace('\\', '/');
        while (n.startsWith("/")) {
            n = n.substring(1);
        }
        return n;
    }

    private static String stripPrefix(String path, String prefix) {
        return path.toLowerCase(Locale.ROOT).startsWith(prefix)
            ? path.substring(prefix.length())
            : path;
    }

    private static String stripExtension(String path, String ext) {
        return path.toLowerCase(Locale.ROOT).endsWith(ext)
            ? path.substring(0, path.length() - ext.length())
            : path;
    }

    private static String sanitizeIdSegment(String raw) {
        return raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_");
    }

    private static final java.util.regex.Pattern VALID_LOCALE_PATTERN =
        java.util.regex.Pattern.compile("[a-z]{2,3}([_-][a-z0-9]{2,8})*");

    private static boolean isValidLocaleCode(String locale) {
        return locale != null && locale.length() <= 35 && VALID_LOCALE_PATTERN.matcher(locale).matches();
    }

    private static boolean collectDictionaryTranslations(
        String ns,
        Map<String, Object> root,
        String relSource,
        Map<String, Map<String, Map<String, String>>> translationsByNs,
        Map<String, Map<String, Map<String, String>>> originsByNs,
        Map<String, Integer> counts,
        List<UnsupportedField> unsupported,
        List<String> warnings
    ) {
        if (!(root.get("dictionary") instanceof Map<?, ?> dictMap) || dictMap.isEmpty()) {
            return false;
        }
        boolean allNestedMaps = dictMap.values().stream().allMatch(Map.class::isInstance);
        // A flat dictionary needs an explicit locale. Never infer it from the filename.
        // Adapt it before merging so both layouts share conflict checks and atomic writes.
        if (!allNestedMaps) {
            boolean hasDeclaredLang = root.get("info") instanceof Map<?, ?> info && info.containsKey("dictionary-lang");
            if (!hasDeclaredLang) {
                counts.merge("dictionary_read", dictMap.size(), Integer::sum);
                counts.merge("dictionary_skipped", dictMap.size(), Integer::sum);
                String reason = "Dictionary phẳng thiếu info.dictionary-lang — không tự suy ngôn ngữ từ tên tệp";
                unsupported.add(new UnsupportedField(relSource, "dictionary", reason));
                warnings.add("Bỏ qua dictionary phẳng trong " + relSource + " vì thiếu info.dictionary-lang (không tự suy ngôn ngữ từ tên tệp).");
                return true;
            }
            Object rawLocale = ((Map<?, ?>) root.get("info")).get("dictionary-lang");
            String locale = rawLocale instanceof String lang ? lang.trim().toLowerCase(Locale.ROOT) : "";
            boolean validLocale = isValidLocaleCode(locale);
            boolean validEntries = dictMap.entrySet().stream().allMatch(e ->
                e.getKey() instanceof String key && !key.isBlank() && e.getValue() instanceof String);
            if (!validLocale || !validEntries) {
                counts.merge("dictionary_read", dictMap.size(), Integer::sum);
                counts.merge("dictionary_skipped", dictMap.size(), Integer::sum);
                String reason = validLocale
                    ? "Dictionary phẳng chứa khóa rỗng hoặc giá trị không phải chuỗi"
                    : "info.dictionary-lang không hợp lệ";
                unsupported.add(new UnsupportedField(relSource, "dictionary", reason));
                warnings.add("Bỏ qua dictionary trong " + relSource + (validLocale
                    ? " vì cần các cặp khóa và giá trị dạng chuỗi."
                    : " vì info.dictionary-lang không hợp lệ."));
                return true;
            }
            dictMap = Map.of(locale, dictMap);
        }
        boolean anyHandled = false;
        for (Map.Entry<?, ?> e : dictMap.entrySet()) {
            String rawLocale = String.valueOf(e.getKey());
            String locale = rawLocale.trim().toLowerCase(Locale.ROOT);
            if (e.getValue() instanceof Map<?, ?> entries && !entries.isEmpty()) {
                if (!isValidLocaleCode(locale)) {
                    counts.merge("dictionary_read", entries.size(), Integer::sum);
                    counts.merge("dictionary_skipped", entries.size(), Integer::sum);
                    String reason = "Mã ngôn ngữ không hợp lệ: " + rawLocale;
                    unsupported.add(new UnsupportedField(relSource, "dictionary." + rawLocale, reason));
                    warnings.add("Bỏ qua dictionary." + rawLocale + " trong " + relSource + " vì mã ngôn ngữ không hợp lệ.");
                    anyHandled = true;
                    continue;
                }
                boolean validEntries = entries.entrySet().stream().allMatch(kv ->
                    kv.getKey() instanceof String key && !key.isBlank() && kv.getValue() instanceof String);
                if (!validEntries) {
                    counts.merge("dictionary_read", entries.size(), Integer::sum);
                    counts.merge("dictionary_skipped", entries.size(), Integer::sum);
                    String reason = "Dictionary chứa khóa rỗng hoặc giá trị không phải chuỗi";
                    unsupported.add(new UnsupportedField(relSource, "dictionary." + rawLocale, reason));
                    warnings.add("Bỏ qua dictionary." + rawLocale + " trong " + relSource + " vì cần các cặp khóa và giá trị dạng chuỗi.");
                    anyHandled = true;
                    continue;
                }
                anyHandled = true;
                Map<String, String> target = translationsByNs
                    .computeIfAbsent(ns, k -> new TreeMap<>())
                    .computeIfAbsent(locale, k -> new LinkedHashMap<>());
                Map<String, String> origins = originsByNs
                    .computeIfAbsent(ns, k -> new LinkedHashMap<>())
                    .computeIfAbsent(locale, k -> new LinkedHashMap<>());
                for (Map.Entry<?, ?> kv : entries.entrySet()) {
                    String key = (String) kv.getKey();
                    String val = (String) kv.getValue();
                    counts.merge("dictionary_read", 1, Integer::sum);
                    String prevSource = origins.put(key, relSource);
                    if (prevSource != null) {
                        counts.merge("dictionary_duplicates", 1, Integer::sum);
                        if (!prevSource.equals(relSource)) {
                            warnings.add("Trùng khóa dictionary '" + locale + "." + key
                                + "' trong namespace '" + ns + "' giữa " + prevSource + " và " + relSource
                                + " (giữ khóa từ " + relSource + "; kiểm tra lại để chọn ưu tiên).");
                        }
                    }
                    target.put(key, val);
                    counts.merge("dictionary", 1, Integer::sum);
                }
            } else {
                counts.merge("dictionary_read", 1, Integer::sum);
                counts.merge("dictionary_skipped", 1, Integer::sum);
            }
        }
        return anyHandled;
    }

    private static void detectLangOverwriteConflicts(
        String ns,
        Object rawOverwrite,
        String relSource,
        Map<String, Map<String, String>> originsByNs,
        List<String> warnings
    ) {
        if (!(rawOverwrite instanceof Map<?, ?> overwriteMap)) {
            return;
        }
        Map<String, String> origins = originsByNs.computeIfAbsent(ns, k -> new LinkedHashMap<>());
        for (Map.Entry<?, ?> e : overwriteMap.entrySet()) {
            String sectionKey = String.valueOf(e.getKey());
            if (e.getValue() instanceof Map<?, ?> sub) {
                for (Map.Entry<?, ?> kv : sub.entrySet()) {
                    String fullKey = sectionKey + "." + kv.getKey();
                    String prev = origins.putIfAbsent(fullKey, relSource);
                    if (prev != null && !prev.equals(relSource)) {
                        warnings.add("Xung đột khóa minecraft_lang_overwrite '" + fullKey
                            + "' trong namespace '" + ns + "' giữa " + prev + " và " + relSource);
                    }
                }
            }
        }
    }

    private static final Set<String> DYNAMIC_HUD_KEYS = Set.of(
        "images", "glyphs", "frames", "offset_x", "offset_y", "shift",
        "conditional", "script", "placeholders_conditions", "triggers"
    );

    @SuppressWarnings("unchecked")
    private static boolean convertHuds(
        String ns,
        Object rawHuds,
        String relSource,
        Map<String, Object> doc,
        Map<String, Integer> counts,
        List<UnsupportedField> unsupported,
        List<String> warnings
    ) {
        if (!(rawHuds instanceof Map<?, ?> hudMap) || hudMap.isEmpty()) {
            return false;
        }
        Map<String, Object> outHuds = (Map<String, Object>) doc.computeIfAbsent("huds", k -> new LinkedHashMap<>());
        for (Map.Entry<?, ?> entry : hudMap.entrySet()) {
            String rawKey = String.valueOf(entry.getKey());
            String fieldPath = "huds." + rawKey;
            if (!(entry.getValue() instanceof Map<?, ?> props) || props.isEmpty()) {
                unsupported.add(new UnsupportedField(relSource, fieldPath,
                    "HUD rỗng hoặc thiếu template tĩnh — không chuyển đổi tự động"));
                continue;
            }
            boolean hasDynamic = false;
            for (Object pk : props.keySet()) {
                String k = String.valueOf(pk).toLowerCase(Locale.ROOT);
                if (DYNAMIC_HUD_KEYS.contains(k)) {
                    hasDynamic = true;
                    break;
                }
            }
            if (hasDynamic) {
                unsupported.add(new UnsupportedField(relSource, fieldPath,
                    "HUD động/scripted chưa hỗ trợ tự động"));
                continue;
            }
            String template = firstNonBlank(props, "template", "text", "display_text");
            if (template == null) {
                unsupported.add(new UnsupportedField(relSource, fieldPath,
                    "HUD thiếu trường template/text"));
                continue;
            }
            String idKey = sanitizeIdSegment(rawKey);
            Map<String, Object> mapped = new LinkedHashMap<>();
            String rawType = asTrimmedString(props.get("type"));
            String mappedType = (rawType != null && rawType.equalsIgnoreCase("bossbar")) ? "BOSSBAR" : "ACTIONBAR";
            mapped.put("type", mappedType);
            mapped.put("template", template);
            String color = asTrimmedString(props.get("color"));
            if (color != null) {
                mapped.put("color", color.toUpperCase(Locale.ROOT));
            }
            String overlay = asTrimmedString(props.get("overlay"));
            if (overlay != null) {
                mapped.put("overlay", overlay.toUpperCase(Locale.ROOT));
            }
            Object ticksRaw = props.get("update_ticks");
            if (ticksRaw instanceof Number n && n.intValue() > 0) {
                mapped.put("update_ticks", n.intValue());
            }
            Object enabledRaw = props.get("enabled");
            if (enabledRaw instanceof Boolean b) {
                mapped.put("enabled", b);
            }
            if (outHuds.containsKey(idKey)) {
                warnings.add("Trùng ID HUD '" + ns + ":" + idKey + "' từ " + relSource + " (giữ bản mới nhất).");
            }
            outHuds.put(idKey, mapped);
            counts.merge("huds", 1, Integer::sum);
        }
        return true;
    }

    private static String firstNonBlank(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            String val = asTrimmedString(map.get(key));
            if (val != null) {
                return val;
            }
        }
        return null;
    }

    private static String asTrimmedString(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    public static String formatMigrationChecklist(ImportReport report) {
        if (report == null) {
            return "[BLOCKED] Không có báo cáo migration để tạo checklist.";
        }
        StringBuilder sb = new StringBuilder();
        boolean hasBlockers = !report.conflictingNamespaces().isEmpty()
            || !report.droppedExistingIds().isEmpty()
            || !report.missingAssets().isEmpty();
        boolean hasTodos = !report.unsupportedFields().isEmpty() || !report.disabledItems().isEmpty();
        String overall = hasBlockers ? "[BLOCKED]" : (hasTodos ? "[TODO]" : "[OK]");
        sb.append(overall).append(" Checklist Migration ItemsAdder (applied=").append(report.applied()).append(")\n");

        List<String> countParts = new ArrayList<>();
        for (Map.Entry<String, Integer> e : report.convertedCounts().entrySet()) {
            if (!e.getKey().startsWith("dictionary") && e.getValue() != null && e.getValue() > 0) {
                countParts.add(e.getKey() + "=" + e.getValue());
            }
        }
        sb.append("- Đã chuyển đổi: ").append(countParts.isEmpty() ? "(không có)" : String.join(", ", countParts)).append('\n');

        int dictRead = report.convertedCounts().getOrDefault("dictionary_read", 0);
        int dictPlanned = report.convertedCounts().getOrDefault("dictionary_planned", 0);
        int dictWritten = report.convertedCounts().getOrDefault("dictionary_written", 0);
        int dictDuplicates = report.convertedCounts().getOrDefault("dictionary_duplicates", 0);
        int dictSkipped = report.convertedCounts().getOrDefault("dictionary_skipped", 0);
        if (dictRead > 0 || dictPlanned > 0 || dictWritten > 0 || dictDuplicates > 0 || dictSkipped > 0) {
            sb.append("- Từ điển: read=").append(dictRead)
                .append(", planned=").append(dictPlanned)
                .append(", written=").append(dictWritten)
                .append(", duplicates=").append(dictDuplicates)
                .append(", skipped=").append(dictSkipped).append('\n');
        }

        if (!report.conflictingNamespaces().isEmpty()) {
            sb.append("- [BLOCKED] Xung đột namespace: ").append(report.conflictingNamespaces())
                .append(" -> Xem preview và truyền --overwrite --confirm <token>.\n");
        }
        if (!report.droppedExistingIds().isEmpty()) {
            sb.append("- [BLOCKED] ID có nguy cơ bị ghi đè mất: ").append(report.droppedExistingIds())
                .append(" -> Bảo lưu hiệu ứng/tài nguyên thủ công trước khi xác nhận.\n");
        }
        if (!report.missingAssets().isEmpty()) {
            sb.append("- [BLOCKED] Thiếu tệp tài nguyên (").append(report.missingAssets().size())
                .append(") -> Bổ sung texture/model/sound còn thiếu.\n");
        }
        if (!report.disabledItems().isEmpty()) {
            sb.append("- [TODO] Item bị tắt (").append(report.disabledItems().size()).append("): ")
                .append(report.disabledItems()).append('\n');
        }
        if (!report.unsupportedFields().isEmpty()) {
            sb.append("- [TODO] Trường chưa hỗ trợ tự động (").append(report.unsupportedFields().size()).append("):\n");
            for (UnsupportedField uf : report.unsupportedFields()) {
                sb.append("  * ").append(uf.fieldPath()).append(" (").append(uf.reason()).append(")\n");
            }
        }
        if (!hasBlockers && !hasTodos) {
            sb.append("- [OK] Không có lỗi chặn hoặc mục cần chỉnh thủ công. Sẵn sàng chạy /ma validate && /ma build.\n");
        }
        return sb.toString().trim();
    }
}
