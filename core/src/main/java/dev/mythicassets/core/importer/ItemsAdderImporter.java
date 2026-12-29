package dev.mythicassets.core.importer;

import dev.mythicassets.core.MythicAssetsCore;
import dev.mythicassets.core.loader.PackLoader;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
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

    public record UnsupportedField(String sourceFile, String fieldPath, String reason) {
    }

    public record AssetCopyOp(Path source, String targetRelativePath) {
    }

    public record ImportReport(
        boolean applied,
        Map<String, Integer> convertedCounts,
        List<UnsupportedField> unsupportedFields,
        List<String> warnings,
        Map<String, String> generatedPackYmlPreview,
        List<String> missingAssets,
        List<String> conflictingNamespaces,
        Map<String, Path> backupDirs
    ) {
        public ImportReport {
            convertedCounts = convertedCounts == null ? Map.of() : Map.copyOf(convertedCounts);
            unsupportedFields = unsupportedFields == null ? List.of() : List.copyOf(unsupportedFields);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            generatedPackYmlPreview = generatedPackYmlPreview == null ? Map.of() : Map.copyOf(generatedPackYmlPreview);
            missingAssets = missingAssets == null ? List.of() : List.copyOf(missingAssets);
            conflictingNamespaces = conflictingNamespaces == null ? List.of() : List.copyOf(conflictingNamespaces);
            backupDirs = backupDirs == null ? Map.of() : Map.copyOf(backupDirs);
        }

        public ImportReport(
            boolean applied,
            Map<String, Integer> convertedCounts,
            List<UnsupportedField> unsupportedFields,
            List<String> warnings,
            Map<String, String> generatedPackYmlPreview
        ) {
            this(applied, convertedCounts, unsupportedFields, warnings, generatedPackYmlPreview, List.of(), List.of(), Map.of());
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

    private ItemsAdderImporter() {
    }

    public static ImportReport preview(Path iaRoot) throws IOException {
        return run(iaRoot, null, false, false);
    }

    public static ImportReport preview(Path iaRoot, Path outputPacksDir) throws IOException {
        return run(iaRoot, outputPacksDir, false, false);
    }

    public static ImportReport apply(Path iaRoot, Path outputPacksDir) throws IOException {
        return run(iaRoot, outputPacksDir, true, false);
    }

    public static ImportReport apply(Path iaRoot, Path outputPacksDir, boolean overwriteExisting) throws IOException {
        return run(iaRoot, outputPacksDir, true, overwriteExisting);
    }

    public static ImportReport importAll(Path iaDir, Path maDir) throws IOException {
        return apply(iaDir, maDir, false);
    }

    public static ImportReport importAll(Path iaDir, Path maDir, boolean overwriteExisting) throws IOException {
        return apply(iaDir, maDir, overwriteExisting);
    }

    @SuppressWarnings("unchecked")
    private static ImportReport run(Path iaRoot, Path outputPacksDir, boolean apply, boolean overwriteExisting) throws IOException {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("items", 0);
        counts.put("font_images", 0);
        counts.put("equipment", 0);
        counts.put("blocks", 0);
        counts.put("furniture", 0);
        counts.put("recipes", 0);
        counts.put("sounds", 0);

        List<UnsupportedField> unsupported = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<String> missingAssets = new ArrayList<>();
        List<String> conflictingNamespaces = new ArrayList<>();
        Map<String, Path> backupDirs = new LinkedHashMap<>();
        Map<String, Map<String, Object>> namespaceDocs = new TreeMap<>();
        Map<String, List<AssetCopyOp>> copyOpsByNs = new TreeMap<>();
        Map<String, List<Map<String, Object>>> pendingBlockLoots = new LinkedHashMap<>();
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
            Path rpDir = nsDir.resolve("resourcepack");
            List<Path> ymlFiles = listYamlFiles(configsDir);

            for (Path ymlFile : ymlFiles) {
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

                String ns = nsDir.getFileName().toString().toLowerCase(Locale.ROOT);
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

                for (String key : root.keySet()) {
                    if (!SUPPORTED_TOP_SECTIONS.contains(key)) {
                        unsupported.add(new UnsupportedField(relSource, key, "Section chưa được hỗ trợ tự động"));
                    }
                }

                convertEquipment(ns, root.get("armors_rendering"), relSource, doc, rpDir, legacyRpDir, copies, counts, unsupported, warnings);
                convertEquipment(ns, root.get("equipments"), relSource, doc, rpDir, legacyRpDir, copies, counts, unsupported, warnings);
                convertItems(ns, root.get("items"), relSource, doc, rpDir, legacyRpDir, copies, counts, unsupported, warnings);
                convertFonts(ns, root.get("font_images"), relSource, doc, rpDir, legacyRpDir, copies, counts, unsupported, warnings);
                convertSounds(ns, root.get("sounds"), relSource, doc, rpDir, legacyRpDir, copies, counts, unsupported);
                convertRecipes(ns, root.get("recipes"), relSource, doc, counts, unsupported);
                collectLoots(ns, root.get("loots"), relSource, doc, pendingBlockLoots, counts, unsupported);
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
        for (Map.Entry<String, Map<String, Object>> entry : namespaceDocs.entrySet()) {
            String ns = entry.getKey();
            previews.put(ns, dumper.dump(entry.getValue()));

            if (outputPacksDir != null) {
                Path targetPackDir = PackLoader.resolveSafe(outputPacksDir, ns);
                if (targetPackDir == null) {
                    unsafeNamespaces.add(ns);
                    warnings.add("Namespace không an toàn: " + ns);
                    continue;
                }
                if (Files.exists(targetPackDir)) {
                    conflictingNamespaces.add(ns);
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

        if (!apply || outputPacksDir == null) {
            return new ImportReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces, backupDirs);
        }

        if (!unsafeNamespaces.isEmpty()) {
            warnings.add("Hủy import do phát hiện namespace không an toàn. Pack hiện tại được giữ nguyên.");
            return new ImportReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces, backupDirs);
        }
        if (!missingAssets.isEmpty()) {
            warnings.add("Hủy import do thiếu " + missingAssets.size() + " file tài nguyên gốc. Pack hiện tại được giữ nguyên.");
            return new ImportReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces, backupDirs);
        }
        if (!conflictingNamespaces.isEmpty() && !overwriteExisting) {
            warnings.add("Hủy import do trùng namespace " + conflictingNamespaces + ". Thêm --overwrite để sao lưu và thay thế.");
            return new ImportReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces, backupDirs);
        }

        Files.createDirectories(outputPacksDir);
        Path stagingRoot = outputPacksDir.resolve(".import-staging-" + System.nanoTime());
        try {
            Files.createDirectories(stagingRoot);
            for (Map.Entry<String, String> entry : previews.entrySet()) {
                String ns = entry.getKey();
                Path stagedPackDir = PackLoader.resolveSafe(stagingRoot, ns);
                if (stagedPackDir == null) {
                    warnings.add("Hủy import: không thể tạo thư mục staging cho namespace " + ns);
                    return new ImportReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces, backupDirs);
                }
                Files.createDirectories(stagedPackDir);
                Files.writeString(stagedPackDir.resolve("pack.yml"), entry.getValue(), StandardCharsets.UTF_8);

                for (AssetCopyOp op : copyOpsByNs.getOrDefault(ns, List.of())) {
                    Path dest = PackLoader.resolveSafe(stagedPackDir, op.targetRelativePath());
                    if (dest == null) {
                        warnings.add("Hủy import: đường dẫn tài nguyên không an toàn: " + op.targetRelativePath());
                        return new ImportReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces, backupDirs);
                    }
                    Files.createDirectories(dest.getParent());
                    Files.copy(op.source(), dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }

            // Validate staged packs before replacing any existing directory
            PackLoader.LoadOutcome validation = new PackLoader(name -> name != null && !name.isBlank()).loadAll(stagingRoot);
            List<dev.mythicassets.core.model.ValidationIssue> errors = validation.issues().stream()
                .filter(i -> i.severity() == dev.mythicassets.core.model.ValidationIssue.Severity.ERROR)
                .toList();
            if (!errors.isEmpty()) {
                for (dev.mythicassets.core.model.ValidationIssue err : errors) {
                    warnings.add("Lỗi xác thực staging [" + err.code() + "] " + err.fieldPath() + ": " + err.message());
                }
                warnings.add("Hủy import do dữ liệu staging không hợp lệ. Pack hiện tại được giữ nguyên.");
                return new ImportReport(false, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces, backupDirs);
            }

            // Commit staged namespaces with backup & rollback safety
            String stamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
                .withZone(java.time.ZoneOffset.UTC)
                .format(java.time.Instant.now());
            Path backupRoot = outputPacksDir.toAbsolutePath().normalize().resolveSibling("backups");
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
                    moveDirectory(targetPackDir, backupPath);
                    backupDirs.put(ns, backupPath);
                }
                try {
                    moveDirectory(stagedPackDir, targetPackDir);
                } catch (IOException | RuntimeException ex) {
                    if (backupPath != null && Files.exists(backupPath) && !Files.exists(targetPackDir)) {
                        try {
                            moveDirectory(backupPath, targetPackDir);
                        } catch (IOException ignored) {
                        }
                    }
                    throw ex;
                }
            }
        } finally {
            deleteQuietly(stagingRoot);
        }

        return new ImportReport(true, counts, unsupported, warnings, previews, missingAssets, conflictingNamespaces, backupDirs);
    }

    @SuppressWarnings("unchecked")
    private static void convertItems(
        String ns, Object raw, String source,
        Map<String, Object> doc, Path rpDir, Path legacyRpDir, List<AssetCopyOp> copies,
        Map<String, Integer> counts, List<UnsupportedField> unsupported, List<String> warnings
    ) {
        if (!(raw instanceof Map<?, ?> itemsMap)) {
            return;
        }
        Map<String, Object> outItems = getOrCreateSection(doc, "items");
        Map<String, Object> outBlocks = null;
        Map<String, Object> outFurniture = null;

        for (Map.Entry<?, ?> e : itemsMap.entrySet()) {
            String itemKey = sanitizeIdSegment(String.valueOf(e.getKey()));
            if (!(e.getValue() instanceof Map<?, ?> itemRaw)) {
                continue;
            }
            Map<String, Object> src = (Map<String, Object>) itemRaw;
            String field = "items." + e.getKey();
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
                    queueAsset(rpDir, legacyRpDir, ns, "models/" + normModel + ".json", "models/" + normModel + ".json", copies);
                } else if (res.get("textures") instanceof List<?> texList && !texList.isEmpty()) {
                    String firstTex = stripPrefix(stripExtension(normalizeRel(String.valueOf(texList.get(0))), ".png"), "textures/");
                    dst.put("texture", firstTex);
                    queueAsset(rpDir, legacyRpDir, ns, "textures/" + firstTex + ".png", "textures/" + firstTex + ".png", copies);
                }
                for (String rk : res.keySet()) {
                    if (!Set.of("material", "generate", "textures", "model_path", "model_id").contains(rk)) {
                        unsupported.add(new UnsupportedField(source, field + ".resource." + rk, "Trường resource chưa được ánh xạ"));
                    }
                }
            }
            if (src.get("graphics") instanceof Map<?, ?> gRaw) {
                Map<String, Object> gDst = convertGraphics(ns, (Map<String, Object>) gRaw, rpDir, legacyRpDir, copies);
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
                    if (outBlocks == null) {
                        outBlocks = getOrCreateSection(doc, "blocks");
                    }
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
                    for (Object bkObj : block.keySet()) {
                        String bk = String.valueOf(bkObj);
                        if (!Set.of("light_level", "hardness", "cancel_drop", "placed_model", "sound", "break_tools_whitelist", "loots").contains(bk)) {
                            unsupported.add(new UnsupportedField(source, field + ".specific_properties.block." + bk, "Thuộc tính block chưa được ánh xạ"));
                        }
                    }
                    if (outBlocks.containsKey(itemKey)) {
                        warnings.add("Trùng ID block '" + ns + ":" + itemKey + "' trong " + source + " (ghi đè định nghĩa trước)");
                    } else {
                        counts.merge("blocks", 1, Integer::sum);
                    }
                    outBlocks.put(itemKey, bDef);
                }
                for (String sk : spec.keySet()) {
                    if (!Set.of("armor", "block").contains(sk)) {
                        unsupported.add(new UnsupportedField(source, field + ".specific_properties." + sk, "Thuộc tính đặc thù chưa hỗ trợ"));
                    }
                }
            }

            // Behaviours (furniture, furniture_sit)
            if (src.get("behaviours") instanceof Map<?, ?> behRaw) {
                Map<String, Object> beh = (Map<String, Object>) behRaw;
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
                    if (!Set.of("furniture", "furniture_sit").contains(bk)) {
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

    @SuppressWarnings("unchecked")
    private static void convertFonts(
        String ns, Object raw, String source,
        Map<String, Object> doc, Path rpDir, Path legacyRpDir, List<AssetCopyOp> copies,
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
            queueAsset(rpDir, legacyRpDir, ns, "textures/" + relTex + ".png", "textures/" + relTex + ".png", copies);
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
        String ns, Object raw, String source,
        Map<String, Object> doc, Path rpDir, Path legacyRpDir, List<AssetCopyOp> copies,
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
                queueAsset(rpDir, legacyRpDir, ns, "textures/" + tex + ".png", "textures/" + tex + ".png", copies);
            }
            if (em.get("layer_2") != null) {
                String tex = stripPrefix(stripExtension(normalizeRel(String.valueOf(em.get("layer_2"))), ".png"), "textures/");
                dst.put("humanoid_leggings", tex);
                queueAsset(rpDir, legacyRpDir, ns, "textures/" + tex + ".png", "textures/" + tex + ".png", copies);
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
        String ns, Object raw, String source,
        Map<String, Object> doc, Path rpDir, Path legacyRpDir, List<AssetCopyOp> copies,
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
            queueAsset(rpDir, legacyRpDir, ns, "sounds/" + relSound + ".ogg", "sounds/" + relSound + ".ogg", copies);
            outSounds.put(key, dst);
            counts.merge("sounds", 1, Integer::sum);
        }
    }

    @SuppressWarnings("unchecked")
    private static void convertRecipes(
        String ns, Object raw, String source,
        Map<String, Object> doc, Map<String, Integer> counts, List<UnsupportedField> unsupported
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
        for (Object secObj : recRoot.keySet()) {
            String sec = String.valueOf(secObj);
            if (!"crafting_table".equals(sec)) {
                unsupported.add(new UnsupportedField(source, "recipes." + sec, "Loại recipe chưa hỗ trợ tự động"));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> convertGraphics(
        String ns, Map<String, Object> g, Path rpDir, Path legacyRpDir, List<AssetCopyOp> copies
    ) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (g.get("texture") != null) {
            String rel = stripPrefix(stripExtension(normalizeRel(String.valueOf(g.get("texture"))), ".png"), "textures/");
            out.put("texture", rel);
            queueAsset(rpDir, legacyRpDir, ns, "textures/" + rel + ".png", "textures/" + rel + ".png", copies);
        }
        if (g.get("model") != null) {
            String rel = stripPrefix(stripExtension(normalizeRel(String.valueOf(g.get("model"))), ".json"), "models/");
            out.put("model", rel.contains(":") ? rel : ns + ":" + rel);
            queueAsset(rpDir, legacyRpDir, ns, "models/" + rel + ".json", "models/" + rel + ".json", copies);
        }
        if (g.get("icon") != null) {
            String rel = stripPrefix(stripExtension(normalizeRel(String.valueOf(g.get("icon"))), ".png"), "textures/");
            out.put("icon", rel);
            queueAsset(rpDir, legacyRpDir, ns, "textures/" + rel + ".png", "textures/" + rel + ".png", copies);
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
                    queueAsset(rpDir, legacyRpDir, ns, "textures/" + rel + ".png", "textures/" + rel + ".png", copies);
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
                    queueAsset(rpDir, legacyRpDir, ns, "models/" + rel + ".json", "models/" + rel + ".json", copies);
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

    private static void queueAsset(Path rpDir, Path legacyRpDir, String ns, String rpRel, String targetRel, List<AssetCopyOp> copies) {
        if (rpDir != null && Files.isDirectory(rpDir)) {
            Path candidate = PackLoader.resolveSafe(rpDir, "assets/" + ns + "/" + rpRel);
            if (candidate != null && Files.isRegularFile(candidate)) {
                copies.add(new AssetCopyOp(candidate, targetRel));
                return;
            }
        }
        if (legacyRpDir != null && Files.isDirectory(legacyRpDir)) {
            Path fallback = PackLoader.resolveSafe(legacyRpDir, "assets/" + ns + "/" + rpRel);
            if (fallback != null && Files.isRegularFile(fallback)) {
                copies.add(new AssetCopyOp(fallback, targetRel));
                return;
            }
        }
        Path expectedBase = rpDir != null ? rpDir : legacyRpDir;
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
}
