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
        "info", "items", "font_images", "armors_rendering", "equipments", "recipes", "sounds"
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
        Map<String, String> generatedPackYmlPreview
    ) {
        public String formatSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append(applied ? "=== ItemsAdder Import (APPLIED) ===" : "=== ItemsAdder Import (DRY-RUN PREVIEW) ===").append('\n');
            sb.append("Converted: ").append(convertedCounts).append('\n');
            sb.append("Namespaces: ").append(generatedPackYmlPreview.keySet()).append('\n');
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
        return run(iaRoot, null, false);
    }

    public static ImportReport apply(Path iaRoot, Path outputPacksDir) throws IOException {
        return run(iaRoot, outputPacksDir, true);
    }

    @SuppressWarnings("unchecked")
    private static ImportReport run(Path iaRoot, Path outputPacksDir, boolean apply) throws IOException {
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
        Map<String, Map<String, Object>> namespaceDocs = new TreeMap<>();
        Map<String, List<AssetCopyOp>> copyOpsByNs = new TreeMap<>();
        Map<String, Path> resourcePackRoots = new TreeMap<>();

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
                if (Files.isDirectory(rpDir)) {
                    resourcePackRoots.put(ns, rpDir);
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

                convertEquipment(ns, root.get("armors_rendering"), relSource, doc, rpDir, copies, counts, unsupported);
                convertEquipment(ns, root.get("equipments"), relSource, doc, rpDir, copies, counts, unsupported);
                convertItems(ns, root.get("items"), relSource, doc, rpDir, copies, counts, unsupported);
                convertFonts(ns, root.get("font_images"), relSource, doc, rpDir, copies, counts, unsupported);
                convertSounds(ns, root.get("sounds"), relSource, doc, rpDir, copies, counts, unsupported);
                convertRecipes(ns, root.get("recipes"), relSource, doc, counts, unsupported);
            }
        }

        DumperOptions dumpOpts = new DumperOptions();
        dumpOpts.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumpOpts.setPrettyFlow(true);
        dumpOpts.setIndent(2);
        Yaml dumper = new Yaml(dumpOpts);

        Map<String, String> previews = new TreeMap<>();
        for (Map.Entry<String, Map<String, Object>> entry : namespaceDocs.entrySet()) {
            String ns = entry.getKey();
            String yamlText = dumper.dump(entry.getValue());
            previews.put(ns, yamlText);

            if (apply && outputPacksDir != null) {
                Path targetPackDir = PackLoader.resolveSafe(outputPacksDir, ns);
                if (targetPackDir == null) {
                    warnings.add("Bỏ qua namespace không an toàn: " + ns);
                    continue;
                }
                Files.createDirectories(targetPackDir);
                Files.writeString(targetPackDir.resolve("pack.yml"), yamlText, StandardCharsets.UTF_8);

                for (AssetCopyOp op : copyOpsByNs.getOrDefault(ns, List.of())) {
                    Path dest = PackLoader.resolveSafe(targetPackDir, op.targetRelativePath());
                    if (dest == null) {
                        warnings.add("Bỏ qua đường dẫn tài nguyên không an toàn: " + op.targetRelativePath());
                        continue;
                    }
                    if (Files.isRegularFile(op.source())) {
                        Files.createDirectories(dest.getParent());
                        Files.copy(op.source(), dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } else {
                        warnings.add("Thiếu file tài nguyên gốc khi import: " + op.source());
                    }
                }
            }
        }

        return new ImportReport(apply, counts, unsupported, warnings, previews);
    }

    @SuppressWarnings("unchecked")
    private static void convertItems(
        String ns, Object raw, String source,
        Map<String, Object> doc, Path rpDir, List<AssetCopyOp> copies,
        Map<String, Integer> counts, List<UnsupportedField> unsupported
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

            // Display name & lore
            if (src.containsKey("display_name")) {
                dst.put("name", String.valueOf(src.get("display_name")));
            }
            if (src.get("lore") instanceof List<?> lore) {
                dst.put("lore", lore.stream().map(String::valueOf).toList());
            }

            // Resource mapping
            String material = "PAPER";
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
                    String normModel = stripExtension(normalizeRel(modelPath), ".json");
                    dst.put("model", ns + ":" + normModel);
                    queueAsset(rpDir, ns, "models/" + normModel + ".json", "models/" + normModel + ".json", copies);
                } else if (res.get("textures") instanceof List<?> texList && !texList.isEmpty()) {
                    String firstTex = stripExtension(normalizeRel(String.valueOf(texList.get(0))), ".png");
                    dst.put("texture", firstTex);
                    queueAsset(rpDir, ns, "textures/" + firstTex + ".png", "textures/" + firstTex + ".png", copies);
                }
                for (String rk : res.keySet()) {
                    if (!Set.of("material", "generate", "textures", "model_path", "model_id").contains(rk)) {
                        unsupported.add(new UnsupportedField(source, field + ".resource." + rk, "Trường resource chưa được ánh xạ"));
                    }
                }
            }
            dst.put("material", material);

            // Durability
            if (src.get("durability") instanceof Map<?, ?> dur && dur.get("max_custom_durability") instanceof Number n) {
                dst.put("max_durability", n.intValue());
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

            // Specific properties (armor, block, consumable)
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
                    outBlocks.put(itemKey, bDef);
                    counts.merge("blocks", 1, Integer::sum);
                }
                for (String sk : spec.keySet()) {
                    if (!Set.of("armor", "block").contains(sk)) {
                        unsupported.add(new UnsupportedField(source, field + ".specific_properties." + sk, "Thuộc tính đặc thù chưa hỗ trợ"));
                    }
                }
            }

            // Behaviours (furniture)
            if (src.get("behaviours") instanceof Map<?, ?> behRaw) {
                Map<String, Object> beh = (Map<String, Object>) behRaw;
                if (beh.get("furniture") instanceof Map<?, ?> furn) {
                    if (outFurniture == null) {
                        outFurniture = getOrCreateSection(doc, "furniture");
                    }
                    Map<String, Object> fDef = new LinkedHashMap<>();
                    fDef.put("item", ns + ":" + itemKey);
                    fDef.put("rotatable", true);
                    if (furn.get("solid") != null) {
                        fDef.put("solid", Boolean.parseBoolean(String.valueOf(furn.get("solid"))));
                    }
                    if (furn.get("light_level") instanceof Number n) {
                        fDef.put("light_level", n.intValue());
                    }
                    outFurniture.put(itemKey, fDef);
                    counts.merge("furniture", 1, Integer::sum);
                }
                for (String bk : beh.keySet()) {
                    if (!Set.of("furniture").contains(bk)) {
                        unsupported.add(new UnsupportedField(source, field + ".behaviours." + bk, "Behaviour chưa được ánh xạ"));
                    }
                }
            }

            // Unknown item fields reported explicitly
            for (String ik : src.keySet()) {
                if (!Set.of("display_name", "lore", "resource", "durability", "enchants", "specific_properties", "behaviours", "enabled", "permission").contains(ik)) {
                    unsupported.add(new UnsupportedField(source, field + "." + ik, "Trường item chưa được ánh xạ"));
                }
            }

            outItems.put(itemKey, dst);
            counts.merge("items", 1, Integer::sum);
        }
    }

    @SuppressWarnings("unchecked")
    private static void convertFonts(
        String ns, Object raw, String source,
        Map<String, Object> doc, Path rpDir, List<AssetCopyOp> copies,
        Map<String, Integer> counts, List<UnsupportedField> unsupported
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
            String relTex = stripExtension(normalizeRel(String.valueOf(pathObj)), ".png");
            Map<String, Object> dst = new LinkedHashMap<>();
            dst.put("texture", relTex);
            dst.put("ascent", fm.get("y_position") instanceof Number n ? n.intValue() : 7);
            dst.put("height", fm.get("scale_ratio") instanceof Number n ? n.intValue() : 8);
            if (fm.get("symbol") != null) {
                dst.put("symbol", String.valueOf(fm.get("symbol")));
            }
            queueAsset(rpDir, ns, "textures/" + relTex + ".png", "textures/" + relTex + ".png", copies);
            outFonts.put(key, dst);
            counts.merge("font_images", 1, Integer::sum);
        }
    }

    @SuppressWarnings("unchecked")
    private static void convertEquipment(
        String ns, Object raw, String source,
        Map<String, Object> doc, Path rpDir, List<AssetCopyOp> copies,
        Map<String, Integer> counts, List<UnsupportedField> unsupported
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
                String tex = stripExtension(normalizeRel(String.valueOf(em.get("layer_1"))), ".png");
                dst.put("humanoid", tex);
                queueAsset(rpDir, ns, "textures/" + tex + ".png", "textures/" + tex + ".png", copies);
            }
            if (em.get("layer_2") != null) {
                String tex = stripExtension(normalizeRel(String.valueOf(em.get("layer_2"))), ".png");
                dst.put("humanoid_leggings", tex);
                queueAsset(rpDir, ns, "textures/" + tex + ".png", "textures/" + tex + ".png", copies);
            }
            if (dst.isEmpty()) {
                unsupported.add(new UnsupportedField(source, "armors_rendering." + e.getKey(), "Thiếu layer_1/layer_2"));
                continue;
            }
            outEq.put(key, dst);
            counts.merge("equipment", 1, Integer::sum);
        }
    }

    @SuppressWarnings("unchecked")
    private static void convertSounds(
        String ns, Object raw, String source,
        Map<String, Object> doc, Path rpDir, List<AssetCopyOp> copies,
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
            String relSound = stripExtension(normalizeRel(String.valueOf(pathObj)), ".ogg");
            Map<String, Object> dst = new LinkedHashMap<>();
            dst.put("files", List.of(relSound));
            queueAsset(rpDir, ns, "sounds/" + relSound + ".ogg", "sounds/" + relSound + ".ogg", copies);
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
    private static Map<String, Object> getOrCreateSection(Map<String, Object> doc, String section) {
        return (Map<String, Object>) doc.computeIfAbsent(section, k -> new LinkedHashMap<>());
    }

    private static void queueAsset(Path rpDir, String ns, String rpRel, String targetRel, List<AssetCopyOp> copies) {
        if (rpDir == null || !Files.isDirectory(rpDir)) {
            return;
        }
        Path candidate = PackLoader.resolveSafe(rpDir, "assets/" + ns + "/" + rpRel);
        if (candidate != null) {
            copies.add(new AssetCopyOp(candidate, targetRel));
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

    private static String stripExtension(String path, String ext) {
        return path.toLowerCase(Locale.ROOT).endsWith(ext)
            ? path.substring(0, path.length() - ext.length())
            : path;
    }

    private static String sanitizeIdSegment(String raw) {
        return raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]", "_");
    }
}
