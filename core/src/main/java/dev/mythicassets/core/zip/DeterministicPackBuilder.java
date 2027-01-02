package dev.mythicassets.core.zip;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.MinecraftPackFormats;
import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.emoji.FontJsonGenerator;
import dev.mythicassets.core.item.ItemModelJsonGenerator;
import dev.mythicassets.core.loader.MaterialCatalog;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.core.model.BuildManifest;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.EquipmentDefinition;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.FontImageDefinition;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.core.model.HudDefinition;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.LootTableDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.model.PackDefinition;
import dev.mythicassets.core.model.PackOverlaySpec;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.core.model.RecipeDefinition;
import dev.mythicassets.core.model.SoundDefinition;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.model.ValidationResult;
import dev.mythicassets.core.validator.ModelValidator;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Validates packs, merges optional external ZIP exports (e.g., BetterModel),
 * generates modern Minecraft item/model/equipment/font/sound JSON assets,
 * and emits a bit-for-bit deterministic resource pack ZIP.
 */
public final class DeterministicPackBuilder {

    public static final String TOOL_VERSION = "0.1.0";
    private static final int DEFAULT_FALLBACK_MIN_FORMAT = MinecraftPackFormats.FORMAT_1_21_4;
    private static final int DEFAULT_FALLBACK_MAX_FORMAT = MinecraftPackFormats.FORMAT_26_4;
    private static final LocalDateTime FIXED_ZIP_TIME = LocalDateTime.of(2000, 1, 1, 0, 0, 0);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record BuildResult(
        boolean success,
        ValidationResult validation,
        BuildManifest manifest,
        AssetRegistrySnapshot snapshot,
        byte[] zipBytes
    ) {
    }

    public record AssetSizeEntry(String path, long bytes) {
    }

    public record AssetSizeReport(Map<String, Long> bytesByNamespace, List<AssetSizeEntry> topAssets) {
    }

    private final PackFormatConfig formatConfig;
    private final MaterialCatalog materialCatalog;
    private final ZipSafetyLimits zipLimits;

    public DeterministicPackBuilder(
        PackFormatConfig formatConfig,
        MaterialCatalog materialCatalog,
        ZipSafetyLimits zipLimits
    ) {
        this.formatConfig = formatConfig == null ? PackFormatConfig.UNVERIFIED : formatConfig;
        this.materialCatalog = materialCatalog;
        this.zipLimits = zipLimits == null ? ZipSafetyLimits.DEFAULT : zipLimits;
    }

    public ValidationResult validate(Path packsDir, Path importsDir) {
        return runPipeline(packsDir, importsDir, "validate", false).validation();
    }

    public BuildResult build(Path packsDir, Path importsDir, String buildId) {
        return runPipeline(packsDir, importsDir, buildId, true);
    }

    public BuildResult build(Path packsDir, Path importsDir, String buildId, PackBuildCache cache) {
        if (cache == null) {
            return build(packsDir, importsDir, buildId);
        }
        String fingerprint;
        try {
            fingerprint = PackBuildCache.computeFingerprint(packsDir, importsDir, formatConfig, zipLimits, TOOL_VERSION);
        } catch (IOException ex) {
            return build(packsDir, importsDir, buildId);
        }
        var hit = cache.getVerified(fingerprint);
        if (hit.isPresent()) {
            PackBuildCache.CachedEntry entry = hit.get();
            BuildManifest cached = entry.manifest();
            BuildManifest stamped = new BuildManifest(
                cached.toolVersion(),
                buildId,
                cached.targetClientVersion(),
                cached.packFormat(),
                cached.minPackFormat(),
                cached.maxPackFormat(),
                cached.zipSha256(),
                cached.zipSha1(),
                cached.zipSizeBytes(),
                cached.entryCount(),
                cached.fontGlyphs(),
                cached.fileSources()
            );
            AssetRegistrySnapshot stampedSnapshot = entry.snapshot().withManifest(stamped);
            return new BuildResult(true, new ValidationResult(entry.warnings()), stamped, stampedSnapshot, entry.zipBytes().clone());
        }
        BuildResult built = build(packsDir, importsDir, buildId);
        if (built.success()) {
            cache.put(fingerprint, built.manifest(), built.snapshot(), built.zipBytes(), built.validation().warnings());
        }
        return built;
    }

    public static AssetSizeReport computeSizeReport(Map<String, byte[]> files, int topN) {
        Map<String, Long> byNs = new java.util.TreeMap<>();
        List<AssetSizeEntry> all = new ArrayList<>();
        if (files != null) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                long len = e.getValue() == null ? 0L : e.getValue().length;
                String path = e.getKey();
                String ns = "other";
                if (path.startsWith("assets/")) {
                    int slash = path.indexOf('/', 7);
                    if (slash > 7) {
                        ns = path.substring(7, slash);
                    }
                }
                byNs.merge(ns, len, Long::sum);
                all.add(new AssetSizeEntry(path, len));
            }
        }
        all.sort(Comparator.comparingLong(AssetSizeEntry::bytes).reversed().thenComparing(AssetSizeEntry::path));
        int limit = Math.max(0, Math.min(topN, all.size()));
        return new AssetSizeReport(java.util.Collections.unmodifiableMap(byNs), List.copyOf(all.subList(0, limit)));
    }

    public BuildResult buildToFile(Path packsDir, Path importsDir, String buildId, Path outputZip) throws IOException {
        BuildResult result = build(packsDir, importsDir, buildId);
        if (!result.success()) {
            return result;
        }
        Files.createDirectories(outputZip.toAbsolutePath().getParent());
        Files.write(outputZip, result.zipBytes());
        verifyZipReadable(outputZip, result.manifest().entryCount());
        return result;
    }

    private BuildResult runPipeline(Path packsDir, Path importsDir, String buildId, boolean emitZip) {
        List<ValidationIssue> issues = new ArrayList<>();
        Map<String, String> fingerprintBefore = snapshotInputFingerprints(packsDir, importsDir, issues);

        PackLoader loader = new PackLoader(materialCatalog);
        PackLoader.LoadOutcome loadOutcome = loader.loadAll(packsDir);
        issues.addAll(loadOutcome.issues());

        Map<String, byte[]> files = new TreeMap<>();
        Map<String, String> fileSources = new TreeMap<>();
        Map<String, String> lowerCasePaths = new HashMap<>();
        SoundsJsonMerger soundsMerger = new SoundsJsonMerger();

        Map<String, ItemDefinition> allItems = new TreeMap<>();
        Map<String, FontImageDefinition> allFonts = new TreeMap<>();
        Map<String, HudDefinition> allHuds = new TreeMap<>();
        Map<String, SoundDefinition> allSounds = new TreeMap<>();
        Map<String, EquipmentDefinition> allEquipment = new TreeMap<>();
        Map<String, CustomBlockDefinition> allBlocks = new TreeMap<>();
        Map<String, FurnitureDefinition> allFurniture = new TreeMap<>();
        Map<String, RecipeDefinition> allRecipes = new TreeMap<>();
        Map<String, LootTableDefinition> allLoots = new TreeMap<>();
        Map<String, EffectDefinition> allEffects = new TreeMap<>();
        Map<String, BossDefinition> allBosses = new TreeMap<>();
        Map<String, EmoteDefinition> allEmotes = new TreeMap<>();
        Map<String, CosmeticDefinition> allCosmetics = new TreeMap<>();
        Map<String, PetDefinition> allPets = new TreeMap<>();
        Map<String, MountDefinition> allMounts = new TreeMap<>();
        Map<String, dev.mythicassets.core.model.BbModelDefinition> allModels = new TreeMap<>();
        Map<String, dev.mythicassets.core.model.EntityDefinition> allEntities = new TreeMap<>();
        Map<String, dev.mythicassets.core.model.PackMeta> allPackMeta = new TreeMap<>();
        Map<String, dev.mythicassets.core.model.TtfFontDefinition> allTtfFonts = new TreeMap<>();
        Map<String, dev.mythicassets.core.model.CropDefinition> allCrops = new TreeMap<>();
        Map<String, dev.mythicassets.core.model.WorldGenPopulatorDefinition> allWorldGen = new TreeMap<>();
        List<PackOverlaySpec> allOverlays = new ArrayList<>();

        List<FontImageDefinition> fontList = new ArrayList<>();

        for (PackDefinition pack : loadOutcome.packs()) {
            String ns = pack.namespace();
            if (pack.meta() != null && !pack.meta().isEmpty()) {
                allPackMeta.put(ns, pack.meta());
            }
            Path packDir = pack.packDir();
            String packLabel = "packs/" + packDir.getFileName();

            // 1. Collect items & generate item/model JSONs
            for (ItemDefinition item : pack.items().values()) {
                allItems.put(item.id().asString(), item);
                String itemDefPath = "assets/" + item.id().namespace() + "/items/" + item.id().path() + ".json";
                if (item.graphics() != null && item.graphics().hasVisualAsset()) {
                    ItemModelJsonGenerator.GeneratedItemAssets gen = ItemModelJsonGenerator.generate(item);
                    putEntry(files, fileSources, lowerCasePaths, itemDefPath, jsonBytes(gen.itemDefinitionJson()), item.sourceFile(), issues, true);
                    for (Map.Entry<String, JsonObject> me : gen.generatedModels().entrySet()) {
                        putEntry(files, fileSources, lowerCasePaths, me.getKey(), jsonBytes(me.getValue()), item.sourceFile(), issues, true);
                    }
                    for (Map.Entry<String, String> te : gen.textureCopies().entrySet()) {
                        Path pngPath = PackLoader.resolveSafe(packDir, te.getValue());
                        if (pngPath != null && Files.isRegularFile(pngPath)) {
                            copyFile(pngPath, te.getKey(), packLabel + "/" + te.getValue(),
                                files, fileSources, lowerCasePaths, issues, true);
                        }
                    }
                    continue;
                }
                JsonObject itemJson = createItemDefinitionJson(item.modelAssetKey());
                putEntry(files, fileSources, lowerCasePaths, itemDefPath, jsonBytes(itemJson), item.sourceFile(), issues);

                if (item.texture() != null && !item.texture().isBlank()) {
                    String modelPath = "assets/" + item.id().namespace() + "/models/" + item.id().path() + ".json";
                    // Match MythicAssets.md §2 example: items/orb.json -> model <ns>:item/orb -> texture <ns>:item/orb
                    String genModelRel = item.texture();
                    String genModelPath = "assets/" + item.id().namespace() + "/models/" + genModelRel + ".json";
                    String genTexPath = "assets/" + item.id().namespace() + "/textures/" + item.texture() + ".png";

                    // Point item definition directly to the texture-backed model path
                    putEntry(
                        files, fileSources, lowerCasePaths, itemDefPath,
                        jsonBytes(createItemDefinitionJson(AssetId.of(item.id().namespace(), genModelRel))),
                        item.sourceFile(), issues, true
                    );

                    JsonObject modelJson = createGeneratedItemModel(item.id().namespace() + ":" + item.texture());
                    putEntry(files, fileSources, lowerCasePaths, genModelPath, jsonBytes(modelJson), item.sourceFile(), issues, true);

                    Path pngPath = PackLoader.resolveSafe(packDir, "textures/" + item.texture() + ".png");
                    if (pngPath != null && Files.isRegularFile(pngPath)) {
                        copyFile(pngPath, genTexPath, packLabel + "/textures/" + item.texture() + ".png",
                            files, fileSources, lowerCasePaths, issues, true);
                    }
                    // unused modelPath intentionally avoided so minimal pack stays exact 4 entries
                    if (!modelPath.equals(genModelPath)) {
                        // no-op
                    }
                }
            }

            // 2. Copy author-provided models & textures inside packDir (verbatim!)
            copyDirectoryFiles(packDir.resolve("models"), "assets/" + ns + "/models", ".json", packLabel + "/models",
                files, fileSources, lowerCasePaths, issues, false);
            copyDirectoryFiles(packDir.resolve("textures"), "assets/" + ns + "/textures", ".png", packLabel + "/textures",
                files, fileSources, lowerCasePaths, issues, true);
            copyDirectoryFiles(packDir.resolve("textures"), "assets/" + ns + "/textures", ".mcmeta", packLabel + "/textures",
                files, fileSources, lowerCasePaths, issues, true);

            // 3. Collect font_images
            for (FontImageDefinition font : pack.fontImages().values()) {
                allFonts.put(font.id().asString(), font);
                fontList.add(font);
            }

            // 4. Collect HUDs
            for (HudDefinition hud : pack.huds().values()) {
                allHuds.put(hud.id().asString(), hud);
            }

            // 5. Collect sounds & copy .ogg files
            if (!pack.sounds().isEmpty()) {
                JsonObject soundRoot = new JsonObject();
                for (SoundDefinition sound : pack.sounds().values()) {
                    allSounds.put(sound.id().asString(), sound);
                    JsonObject ev = new JsonObject();
                    if (sound.subtitle() != null && !sound.subtitle().isBlank()) {
                        ev.addProperty("subtitle", sound.subtitle());
                    }
                    JsonArray arr = new JsonArray();
                    for (String f : sound.files()) {
                        JsonObject sObj = new JsonObject();
                        sObj.addProperty("name", sound.id().namespace() + ":" + f);
                        if (sound.stream()) {
                            sObj.addProperty("stream", true);
                        }
                        if (Math.abs(sound.volume() - 1.0) > 1e-6) {
                            sObj.addProperty("volume", sound.volume());
                        }
                        if (Math.abs(sound.pitch() - 1.0) > 1e-6) {
                            sObj.addProperty("pitch", sound.pitch());
                        }
                        arr.add(sObj);
                        Path ogg = PackLoader.resolveSafe(packDir, "sounds/" + f + ".ogg");
                        if (ogg != null && Files.isRegularFile(ogg)) {
                            copyFile(ogg, "assets/" + sound.id().namespace() + "/sounds/" + f + ".ogg",
                                packLabel + "/sounds/" + f + ".ogg", files, fileSources, lowerCasePaths, issues, true);
                        }
                    }
                    ev.add("sounds", arr);
                    soundRoot.add(sound.id().path(), ev);
                }
                soundsMerger.merge(ns, soundRoot, packLabel + "/pack.yml", issues);
            }

            // 6. Equipment (vanilla custom armor)
            for (EquipmentDefinition eq : pack.equipment().values()) {
                allEquipment.put(eq.id().asString(), eq);
                JsonObject eqJson = new JsonObject();
                JsonObject layers = new JsonObject();
                if (eq.humanoidTexture() != null && !eq.humanoidTexture().isBlank()) {
                    JsonArray arr = new JsonArray();
                    JsonObject l = new JsonObject();
                    l.addProperty("texture", eq.id().namespace() + ":" + eq.humanoidTexture());
                    arr.add(l);
                    layers.add("humanoid", arr);
                }
                if (eq.humanoidLeggingsTexture() != null && !eq.humanoidLeggingsTexture().isBlank()) {
                    JsonArray arr = new JsonArray();
                    JsonObject l = new JsonObject();
                    l.addProperty("texture", eq.id().namespace() + ":" + eq.humanoidLeggingsTexture());
                    arr.add(l);
                    layers.add("humanoid_leggings", arr);
                }
                if (eq.wingsTexture() != null && !eq.wingsTexture().isBlank()) {
                    JsonArray arr = new JsonArray();
                    JsonObject l = new JsonObject();
                    l.addProperty("texture", eq.id().namespace() + ":" + eq.wingsTexture());
                    arr.add(l);
                    layers.add("wings", arr);
                }
                eqJson.add("layers", layers);
                String eqPath = "assets/" + eq.id().namespace() + "/equipment/" + eq.id().path() + ".json";
                putEntry(files, fileSources, lowerCasePaths, eqPath, jsonBytes(eqJson), eq.sourceFile(), issues);
            }

            // 7. Blocks, furniture, recipes, loots, overlays
            for (CustomBlockDefinition block : pack.blocks().values()) {
                allBlocks.put(block.id().asString(), block);
                if (!block.faceTextures().isEmpty()) {
                    JsonObject blockModel = new JsonObject();
                    String parent = block.modelParent() != null ? block.modelParent() : "minecraft:block/cube";
                    blockModel.addProperty("parent", parent.contains(":") ? parent : "minecraft:" + parent);
                    JsonObject tex = new JsonObject();
                    for (Map.Entry<String, String> fe : new TreeMap<>(block.faceTextures()).entrySet()) {
                        String val = fe.getValue();
                        tex.addProperty(fe.getKey(), val.contains(":") ? val : block.id().namespace() + ":" + val);
                    }
                    blockModel.add("textures", tex);
                    String modelZipPath = "assets/" + block.id().namespace() + "/models/block/" + block.id().path() + ".json";
                    putEntry(files, fileSources, lowerCasePaths, modelZipPath, jsonBytes(blockModel), block.sourceFile(), issues, true);
                }
            }
            for (FurnitureDefinition furn : pack.furniture().values()) {
                allFurniture.put(furn.id().asString(), furn);
            }
            for (RecipeDefinition recipe : pack.recipes().values()) {
                allRecipes.put(recipe.id().asString(), recipe);
            }
            for (LootTableDefinition loot : pack.loots().values()) {
                allLoots.put(loot.id().asString(), loot);
            }
            for (EffectDefinition eff : pack.effects().values()) {
                allEffects.put(eff.id().asString(), eff);
            }
            for (BossDefinition boss : pack.bosses().values()) {
                allBosses.put(boss.id().asString(), boss);
            }
            for (EmoteDefinition emote : pack.emotes().values()) {
                allEmotes.put(emote.id().asString(), emote);
            }
            for (CosmeticDefinition cos : pack.cosmetics().values()) {
                allCosmetics.put(cos.id().asString(), cos);
            }
            for (PetDefinition pet : pack.pets().values()) {
                allPets.put(pet.id().asString(), pet);
            }
            for (MountDefinition mount : pack.mounts().values()) {
                allMounts.put(mount.id().asString(), mount);
            }
            for (dev.mythicassets.core.model.EntityDefinition entity : pack.entities().values()) {
                allEntities.put(entity.id().asString(), entity);
            }
            for (dev.mythicassets.core.model.BbModelDefinition model : pack.models().values()) {
                allModels.put(model.id().asString(), model);
                Path bbPath = PackLoader.resolveSafe(packDir, model.sourcePath());
                if (bbPath == null || !Files.isRegularFile(bbPath)) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_BBMODEL_INVALID, model.sourceFile(),
                        "models." + model.id().path() + ".file",
                        "Không tìm thấy file .bbmodel: " + model.sourcePath()
                    ));
                    continue;
                }
                try {
                    String bbJson = Files.readString(bbPath, StandardCharsets.UTF_8);
                    dev.mythicassets.core.bbmodel.BbModelParser.ParseResult parsed =
                        dev.mythicassets.core.bbmodel.BbModelParser.parse(bbJson, packDir, model.sourcePath());
                    if (!parsed.isOk()) {
                        for (String err : parsed.errors()) {
                            issues.add(ValidationIssue.error(
                                ErrorCodes.E_BBMODEL_INVALID, model.sourceFile(),
                                "models." + model.id().path(), err
                            ));
                        }
                        continue;
                    }
                    dev.mythicassets.core.bbmodel.BbModelCompiler.CompileOutput compiled =
                        dev.mythicassets.core.bbmodel.BbModelCompiler.compile(model.id(), parsed.document());
                    for (Map.Entry<String, byte[]> ce : compiled.files().entrySet()) {
                        putEntry(files, fileSources, lowerCasePaths, ce.getKey(), ce.getValue(),
                            packLabel + ":" + model.sourcePath(), issues);
                    }
                } catch (IOException ex) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_IO_ERROR, model.sourceFile(),
                        "models." + model.id().path(), "Không thể đọc .bbmodel: " + ex.getMessage()
                    ));
                }
            }
            for (PackOverlaySpec ov : pack.overlays()) {
                allOverlays.add(ov);
                Path ovDir = PackLoader.resolveSafe(packDir, "overlays/" + ov.directory());
                if (ovDir != null && Files.isDirectory(ovDir)) {
                    copyDirectoryFiles(ovDir, ov.directory(), "", packLabel + "/overlays/" + ov.directory(),
                        files, fileSources, lowerCasePaths, issues, true);
                }
            }
            for (dev.mythicassets.core.model.TtfFontDefinition ttf : pack.ttfFonts().values()) {
                allTtfFonts.put(ttf.id().asString(), ttf);
                dev.mythicassets.core.emoji.TtfFontPackager.packageFont(
                    ttf, packDir, dev.mythicassets.core.emoji.TtfFontPackager.DEFAULT_MAX_FONT_BYTES, issues
                ).ifPresent(packaged -> {
                    putEntry(files, fileSources, lowerCasePaths, packaged.binaryAssetPath(),
                        packaged.binaryBytes(), packLabel + ":" + ttf.file(), issues);
                    putEntry(files, fileSources, lowerCasePaths, packaged.fontJsonPath(),
                        packaged.fontJsonBytes(), "generated:ttf_font:" + ttf.id().asString(), issues);
                });
            }
            for (dev.mythicassets.core.model.CropDefinition crop : pack.crops().values()) {
                allCrops.put(crop.id().asString(), crop);
            }
            for (dev.mythicassets.core.model.WorldGenPopulatorDefinition wg : pack.worldgen().values()) {
                allWorldGen.put(wg.id().asString(), wg);
            }
        }

        // Cross-reference validation for equipment and effect refs on items
        for (ItemDefinition item : allItems.values()) {
            if (item.equipment() != null) {
                String eqId = item.equipment().equipmentId().asString();
                if (!allEquipment.containsKey(eqId)) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_EQUIPMENT_MISSING, item.sourceFile(),
                        "items." + item.id().path() + ".equipment.id",
                        "Item " + item.id().asString() + " tham chiếu equipment không tồn tại: " + eqId
                    ));
                }
            }
            for (int i = 0; i < item.behaviors().size(); i++) {
                var b = item.behaviors().get(i);
                validateBehaviorEffectRef(item, i, "effect", b.effect(), allEffects, issues);
                validateBehaviorEffectRef(item, i, "impact_effect", b.impactEffect(), allEffects, issues);
                validateBehaviorEffectRef(item, i, "miss_effect", b.missEffect(), allEffects, issues);
            }
        }
        validateBossEmoteCosmeticRefs(allBosses, allEmotes, allCosmetics, allPets, allMounts, allItems, allBlocks, allEffects, issues);
        validateCropAndWorldGenRefs(allCrops, allWorldGen, allItems, allBlocks, issues);

        int minFormat = formatConfig.resolvedMinFormat().orElse(DEFAULT_FALLBACK_MIN_FORMAT);
        int maxFormat = Math.max(minFormat, formatConfig.resolvedMaxFormat().orElse(DEFAULT_FALLBACK_MAX_FORMAT));
        MinecraftPackFormats.FormatRange targetRange = new MinecraftPackFormats.FormatRange(minFormat, maxFormat);

        // Merge external ZIPs (e.g., BetterModel exports)
        if (importsDir != null && Files.isDirectory(importsDir)) {
            List<Path> zipFiles = listSortedZips(importsDir, issues);
            for (Path zipPath : zipFiles) {
                String zipLabel = "imports/" + zipPath.getFileName();
                SafeZipReader.ZipReadResult read = SafeZipReader.read(zipPath, zipLimits);
                issues.addAll(read.issues());
                if (!read.isOk()) {
                    continue;
                }
                for (Map.Entry<String, byte[]> entry : new TreeMap<>(read.entries()).entrySet()) {
                    String path = entry.getKey();
                    if ("pack.mcmeta".equals(path)) {
                        // Validated inside SafeZipReader; warn on format drift and emit single root pack.mcmeta below.
                        checkImportedPackFormatDrift(zipLabel, entry.getValue(), targetRange, issues);
                        continue;
                    }
                    String soundsNs = extractSoundsJsonNamespace(path);
                    if (soundsNs != null) {
                        soundsMerger.merge(soundsNs, entry.getValue(), zipLabel + ":" + path, issues);
                        continue;
                    }
                    putEntry(files, fileSources, lowerCasePaths, path, entry.getValue(), zipLabel + ":" + path, issues);
                }
            }
        }

        // Emit merged sounds.json files (only if any sounds exist)
        for (Map.Entry<String, byte[]> sEntry : soundsMerger.emitFiles().entrySet()) {
            putEntry(files, fileSources, lowerCasePaths, sEntry.getKey(), sEntry.getValue(), "generated:sounds", issues);
        }

        // Emit font/default.json (when font_images or huds exist; keeps minimal packs free of extra entries)
        Map<String, String> assignedGlyphs = Map.of();
        if (!fontList.isEmpty() || !allHuds.isEmpty()) {
            FontJsonGenerator.FontBuildOutput fontOut = FontJsonGenerator.generate(fontList, issues, true);
            assignedGlyphs = fontOut.assignedGlyphs();
            if (fontOut.fontJsonBytes() != null) {
                putEntry(files, fileSources, lowerCasePaths, "assets/minecraft/font/default.json",
                    fontOut.fontJsonBytes(), "generated:font", issues);
            }
        }

        // Collect all available texture keys and validate all models
        Set<String> availableTextureKeys = new HashSet<>();
        for (String path : files.keySet()) {
            if (path.endsWith(".png")) {
                String key = ModelValidator.toResourceKey(path, "textures/", ".png");
                if (key != null) {
                    availableTextureKeys.add(key);
                }
            }
        }
        issues.addAll(ModelValidator.validate(files, fileSources, availableTextureKeys));

        // Emit single root pack.mcmeta (with overlays only if declared)
        JsonObject mcmeta = createPackMcmeta(minFormat, maxFormat, formatConfig.description());
        if (!allOverlays.isEmpty()) {
            JsonObject overlaysObj = new JsonObject();
            JsonArray entries = new JsonArray();
            for (PackOverlaySpec ov : allOverlays) {
                JsonObject e = new JsonObject();
                JsonArray fmts = new JsonArray();
                fmts.add(ov.minFormat());
                fmts.add(ov.maxFormat());
                e.add("formats", fmts);
                e.addProperty("directory", ov.directory());
                entries.add(e);
            }
            overlaysObj.add("entries", entries);
            mcmeta.add("overlays", overlaysObj);
        }
        putEntry(files, fileSources, lowerCasePaths, "pack.mcmeta", jsonBytes(mcmeta), "generated:pack.mcmeta", issues);

        // Verify inputs did not change mid-build
        Map<String, String> fingerprintAfter = snapshotInputFingerprints(packsDir, importsDir, new ArrayList<>());
        if (!fingerprintBefore.equals(fingerprintAfter)) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_SOURCE_CHANGED, String.valueOf(packsDir), "",
                "Nguồn tài nguyên đã thay đổi trong lúc build. Build bị hủy — vui lòng chạy lại."
            ));
        }

        ValidationResult validation = new ValidationResult(issues);
        if (!emitZip || !validation.isValid()) {
            return new BuildResult(validation.isValid(), validation, null, null, null);
        }

        byte[] zipBytes;
        try {
            zipBytes = writeDeterministicZip(files);
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, buildId, "", "Không thể tạo ZIP: " + ex.getMessage()));
            return new BuildResult(false, new ValidationResult(issues), null, null, null);
        }

        String sha256 = digestHex("SHA-256", zipBytes);
        String sha1 = digestHex("SHA-1", zipBytes);
        BuildManifest manifest = new BuildManifest(
            TOOL_VERSION,
            buildId,
            formatConfig.targetClientVersion(),
            maxFormat,
            minFormat,
            maxFormat,
            sha256,
            sha1,
            zipBytes.length,
            files.size(),
            assignedGlyphs,
            fileSources
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            manifest,
            allItems,
            allFonts,
            allHuds,
            allSounds,
            allEquipment,
            allBlocks,
            allFurniture,
            allRecipes,
            assignedGlyphs,
            allLoots,
            allEffects,
            allBosses,
            allEmotes,
            allCosmetics,
            allPets,
            allMounts,
            allModels,
            allEntities,
            allPackMeta,
            allTtfFonts,
            allCrops,
            allWorldGen
        );
        return new BuildResult(true, validation, manifest, snapshot, zipBytes);
    }

    private static void validateCropAndWorldGenRefs(
        Map<String, dev.mythicassets.core.model.CropDefinition> allCrops,
        Map<String, dev.mythicassets.core.model.WorldGenPopulatorDefinition> allWorldGen,
        Map<String, ItemDefinition> allItems,
        Map<String, CustomBlockDefinition> allBlocks,
        List<ValidationIssue> issues
    ) {
        for (dev.mythicassets.core.model.CropDefinition crop : allCrops.values()) {
            String base = "crops." + crop.id().path();
            String seedKey = crop.seedItemId().asString();
            if (!allItems.containsKey(seedKey)) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_CROP_INVALID, crop.sourceFile(), base + ".seed_item",
                    "Crop " + crop.id().asString() + " tham chiếu seed item không tồn tại: " + seedKey
                ));
            }
            for (int i = 0; i < crop.stages().size(); i++) {
                String stageItem = crop.stages().get(i).displayItemId().asString();
                if (!allItems.containsKey(stageItem)) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_CROP_INVALID, crop.sourceFile(), base + ".stages[" + i + "].item",
                        "Crop " + crop.id().asString() + " tham chiếu stage item không tồn tại: " + stageItem
                    ));
                }
            }
            validateCropDropRefs(crop, base + ".mature_drops", crop.matureDrops(), allItems, issues);
            validateCropDropRefs(crop, base + ".immature_drops", crop.immatureDrops(), allItems, issues);
        }
        for (dev.mythicassets.core.model.WorldGenPopulatorDefinition wg : allWorldGen.values()) {
            String base = "worldgen." + wg.id().path();
            String blockKey = wg.blockId().asString();
            if (!allBlocks.containsKey(blockKey)) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_WORLDGEN_INVALID, wg.sourceFile(), base + ".block",
                    "WorldGen " + wg.id().asString() + " tham chiếu custom block không tồn tại: " + blockKey
                ));
            }
            if (wg.secondaryBlockId() != null && !allBlocks.containsKey(wg.secondaryBlockId().asString())) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_WORLDGEN_INVALID, wg.sourceFile(), base + ".secondary_block",
                    "WorldGen " + wg.id().asString() + " tham chiếu secondary_block không tồn tại: " + wg.secondaryBlockId().asString()
                ));
            }
        }
    }

    private static void validateCropDropRefs(
        dev.mythicassets.core.model.CropDefinition crop,
        String field,
        List<dev.mythicassets.core.model.BlockDropSpec> drops,
        Map<String, ItemDefinition> allItems,
        List<ValidationIssue> issues
    ) {
        for (int i = 0; i < drops.size(); i++) {
            String ref = drops.get(i).item();
            if (ref == null || !ref.contains(":")) {
                continue;
            }
            String norm = ref.trim().toLowerCase(Locale.ROOT);
            if (!norm.startsWith("minecraft:") && !allItems.containsKey(norm)) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_CROP_INVALID, crop.sourceFile(), field + "[" + i + "].item",
                    "Crop " + crop.id().asString() + " tham chiếu drop item không tồn tại: " + norm
                ));
            }
        }
    }

    private static void validateBehaviorEffectRef(
        ItemDefinition item, int index, String fieldName, String ref,
        Map<String, EffectDefinition> allEffects, List<ValidationIssue> issues
    ) {
        if (ref == null || ref.isBlank()) {
            return;
        }
        String normalized = ref.contains(":") ? ref.trim().toLowerCase(Locale.ROOT)
            : item.id().namespace() + ":" + ref.trim().toLowerCase(Locale.ROOT);
        if (!allEffects.containsKey(normalized)) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_EFFECT_INVALID, item.sourceFile(),
                "items." + item.id().path() + ".behaviors[" + index + "]." + fieldName,
                "Item " + item.id().asString() + " tham chiếu effect không tồn tại: " + normalized
            ));
        }
    }

    private static void validateBossEmoteCosmeticRefs(
        Map<String, BossDefinition> allBosses,
        Map<String, EmoteDefinition> allEmotes,
        Map<String, CosmeticDefinition> allCosmetics,
        Map<String, PetDefinition> allPets,
        Map<String, MountDefinition> allMounts,
        Map<String, ItemDefinition> allItems,
        Map<String, CustomBlockDefinition> allBlocks,
        Map<String, EffectDefinition> allEffects,
        List<ValidationIssue> issues
    ) {
        for (BossDefinition boss : allBosses.values()) {
            String baseField = "bosses." + boss.id().path();
            String ns = boss.id().namespace();
            if (boss.ritual() != null) {
                var r = boss.ritual();
                if (r.altarBlockId() != null && !allBlocks.containsKey(r.altarBlockId().asString())) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(),
                        baseField + ".ritual.altar_block",
                        "Boss " + boss.id() + " tham chiếu altar block không tồn tại: " + r.altarBlockId()));
                }
                if (r.catalystItemId() != null && !allItems.containsKey(r.catalystItemId().asString())) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(),
                        baseField + ".ritual.catalyst_item",
                        "Boss " + boss.id() + " tham chiếu catalyst item không tồn tại: " + r.catalystItemId()));
                }
                validateEffectRef(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(), baseField + ".ritual.summon_effect",
                    ns, r.summonEffect(), allEffects, issues);
            }
            for (int i = 0; i < boss.attacks().size(); i++) {
                var a = boss.attacks().get(i);
                validateEffectRef(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(), baseField + ".attacks[" + i + "].telegraph_effect",
                    ns, a.telegraphEffect(), allEffects, issues);
                validateEffectRef(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(), baseField + ".attacks[" + i + "].strike_effect",
                    ns, a.strikeEffect(), allEffects, issues);
            }
            for (int i = 0; i < boss.phases().size(); i++) {
                var p = boss.phases().get(i);
                validateEffectRef(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(), baseField + ".phases[" + i + "].transition_effect",
                    ns, p.transitionEffect(), allEffects, issues);
            }
            for (int i = 0; i < boss.rewards().items().size(); i++) {
                var ri = boss.rewards().items().get(i);
                if (!allItems.containsKey(ri.itemId())) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(),
                        baseField + ".rewards.items[" + i + "].item",
                        "Boss " + boss.id() + " thưởng item không tồn tại: " + ri.itemId()));
                }
            }
            for (String emoteRef : boss.rewards().unlockEmotes()) {
                if (!allEmotes.containsKey(emoteRef)) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(),
                        baseField + ".rewards.unlock_emotes",
                        "Boss " + boss.id() + " mở khóa emote không tồn tại: " + emoteRef));
                }
            }
            for (String cosRef : boss.rewards().unlockCosmetics()) {
                if (!allCosmetics.containsKey(cosRef)) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, boss.sourceFile(),
                        baseField + ".rewards.unlock_cosmetics",
                        "Boss " + boss.id() + " mở khóa cosmetic không tồn tại: " + cosRef));
                }
            }
        }
        for (EmoteDefinition emote : allEmotes.values()) {
            validateEffectRef(ErrorCodes.E_EMOTE_INVALID, emote.sourceFile(),
                "emotes." + emote.id().path() + ".preview_effect",
                emote.id().namespace(), emote.previewEffect(), allEffects, issues);
        }
        for (CosmeticDefinition cos : allCosmetics.values()) {
            if (!allItems.containsKey(cos.itemId().asString())) {
                issues.add(ValidationIssue.error(ErrorCodes.E_COSMETIC_INVALID, cos.sourceFile(),
                    "cosmetics." + cos.id().path() + ".item",
                    "Cosmetic " + cos.id() + " tham chiếu item không tồn tại: " + cos.itemId()));
            }
        }
        for (PetDefinition pet : allPets.values()) {
            validateEffectRef(ErrorCodes.E_PET_INVALID, pet.sourceFile(),
                "pets." + pet.id().path() + ".summon_effect",
                pet.id().namespace(), pet.summonEffect(), allEffects, issues);
        }
        for (MountDefinition mount : allMounts.values()) {
            validateEffectRef(ErrorCodes.E_MOUNT_INVALID, mount.sourceFile(),
                "mounts." + mount.id().path() + ".summon_effect",
                mount.id().namespace(), mount.summonEffect(), allEffects, issues);
        }
    }

    private static void validateEffectRef(
        String errorCode, String source, String field, String defaultNs, String ref,
        Map<String, EffectDefinition> allEffects, List<ValidationIssue> issues
    ) {
        if (ref == null || ref.isBlank()) {
            return;
        }
        String normalized = ref.contains(":") ? ref.trim().toLowerCase(Locale.ROOT)
            : defaultNs + ":" + ref.trim().toLowerCase(Locale.ROOT);
        if (!allEffects.containsKey(normalized)) {
            issues.add(ValidationIssue.error(errorCode, source, field,
                "Tham chiếu effect không tồn tại: " + normalized));
        }
    }

    /**
     * Generates a Minecraft-spec-compliant {@code pack.mcmeta}:
     * <ul>
     *   <li>Modern-only ({@code min >= 65}, e.g. 26.1–26.4.1): emits {@code min_format}/{@code max_format} only (no {@code supported_formats}/{@code pack_format}).</li>
     *   <li>Dual-era ({@code min < 65 <= max}, e.g. 1.21.4–26.4.1): emits {@code pack_format}, {@code supported_formats}, {@code min_format}, and {@code max_format}.</li>
     *   <li>Legacy-only ({@code max < 65}): emits {@code pack_format} and optional {@code supported_formats} only.</li>
     * </ul>
     */
    public static JsonObject createPackMcmeta(int minFormat, int maxFormat, String description) {
        if (minFormat <= 0 || maxFormat < minFormat) {
            throw new IllegalArgumentException("Invalid pack format range: " + minFormat + ".." + maxFormat);
        }
        JsonObject root = new JsonObject();
        JsonObject pack = new JsonObject();
        pack.addProperty("description", (description == null || description.isBlank())
            ? PackFormatConfig.DEFAULT_DESCRIPTION : description);

        int threshold = MinecraftPackFormats.MODERN_FORMAT_THRESHOLD;
        if (maxFormat < threshold) {
            pack.addProperty("pack_format", maxFormat);
            if (minFormat < maxFormat) {
                JsonArray supported = new JsonArray();
                supported.add(minFormat);
                supported.add(maxFormat);
                pack.add("supported_formats", supported);
            }
        } else if (minFormat >= threshold) {
            pack.addProperty("min_format", minFormat);
            pack.addProperty("max_format", maxFormat);
        } else {
            pack.addProperty("pack_format", minFormat);
            JsonArray supported = new JsonArray();
            supported.add(minFormat);
            supported.add(maxFormat);
            pack.add("supported_formats", supported);
            pack.addProperty("min_format", minFormat);
            pack.addProperty("max_format", maxFormat);
        }
        root.add("pack", pack);
        return root;
    }

    private static void checkImportedPackFormatDrift(
        String zipLabel,
        byte[] mcmetaBytes,
        MinecraftPackFormats.FormatRange targetRange,
        List<ValidationIssue> issues
    ) {
        try {
            JsonElement parsed = JsonParser.parseString(new String(mcmetaBytes, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return;
            }
            MinecraftPackFormats.parsePackMcmetaFormats(parsed.getAsJsonObject()).ifPresent(imported -> {
                if (!imported.overlaps(targetRange)) {
                    issues.add(ValidationIssue.warning(
                        ErrorCodes.W_PACK_FORMAT_DRIFT,
                        zipLabel,
                        "pack.mcmeta",
                        "Pack nguồn " + zipLabel + " khai báo format " + imported.minFormat() + ".." + imported.maxFormat()
                            + ", không giao với đích " + targetRange.minFormat() + ".." + targetRange.maxFormat() + "."
                    ));
                }
            });
        } catch (Exception ignored) {
            // Malformed pack.mcmeta is already reported as E_ZIP_UNSAFE by SafeZipReader.
        }
    }

    private static JsonObject createItemDefinitionJson(AssetId modelId) {
        JsonObject root = new JsonObject();
        JsonObject model = new JsonObject();
        model.addProperty("type", "minecraft:model");
        model.addProperty("model", modelId.asString());
        root.add("model", model);
        return root;
    }

    private static JsonObject createGeneratedItemModel(String textureKey) {
        JsonObject root = new JsonObject();
        root.addProperty("parent", "minecraft:item/generated");
        JsonObject textures = new JsonObject();
        textures.addProperty("layer0", textureKey);
        root.add("textures", textures);
        return root;
    }

    private static byte[] jsonBytes(JsonObject obj) {
        return GSON.toJson(obj).getBytes(StandardCharsets.UTF_8);
    }

    private static void putEntry(
        Map<String, byte[]> files,
        Map<String, String> fileSources,
        Map<String, String> lowerCasePaths,
        String path,
        byte[] content,
        String source,
        List<ValidationIssue> issues
    ) {
        putEntry(files, fileSources, lowerCasePaths, path, content, source, issues, false);
    }

    private static void putEntry(
        Map<String, byte[]> files,
        Map<String, String> fileSources,
        Map<String, String> lowerCasePaths,
        String path,
        byte[] content,
        String source,
        List<ValidationIssue> issues,
        boolean allowIdenticalOverwrite
    ) {
        String lower = path.toLowerCase(Locale.ROOT);
        String existingCasePath = lowerCasePaths.get(lower);
        if (existingCasePath != null && !existingCasePath.equals(path)) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_CASE_CONFLICT, source, path,
                "Xung đột đường dẫn khác chữ hoa/thường: '" + existingCasePath + "' ("
                    + fileSources.get(existingCasePath) + ") vs '" + path + "' (" + source + ")"
            ));
            return;
        }
        if (files.containsKey(path)) {
            byte[] existing = files.get(path);
            if (MessageDigest.isEqual(existing, content)) {
                return;
            }
            if (allowIdenticalOverwrite && fileSources.getOrDefault(path, "").equals(source)) {
                files.put(path, content);
                return;
            }
            issues.add(ValidationIssue.error(
                ErrorCodes.E_CONFLICT_PATH, source, path,
                "Xung đột nội dung tại '" + path + "' giữa " + fileSources.get(path) + " và " + source
            ));
            return;
        }
        files.put(path, content);
        fileSources.put(path, source);
        lowerCasePaths.put(lower, path);
    }

    private static void copyFile(
        Path src,
        String zipPath,
        String sourceLabel,
        Map<String, byte[]> files,
        Map<String, String> fileSources,
        Map<String, String> lowerCasePaths,
        List<ValidationIssue> issues,
        boolean dedupSameContent
    ) {
        try {
            byte[] bytes = Files.readAllBytes(src);
            putEntry(files, fileSources, lowerCasePaths, zipPath, bytes, sourceLabel, issues, dedupSameContent);
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, sourceLabel, zipPath, "Không thể đọc file: " + ex.getMessage()));
        }
    }

    private static void copyDirectoryFiles(
        Path dir,
        String zipPrefix,
        String extension,
        String sourcePrefix,
        Map<String, byte[]> files,
        Map<String, String> fileSources,
        Map<String, String> lowerCasePaths,
        List<ValidationIssue> issues,
        boolean allowDedup
    ) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            List<Path> matches = walk
                .filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension))
                .sorted(Comparator.comparing(p -> dir.relativize(p).toString().replace('\\', '/')))
                .toList();
            for (Path file : matches) {
                String rel = dir.relativize(file).toString().replace('\\', '/');
                copyFile(file, zipPrefix + "/" + rel, sourcePrefix + "/" + rel,
                    files, fileSources, lowerCasePaths, issues, allowDedup);
            }
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, sourcePrefix, "", "Không thể quét thư mục: " + ex.getMessage()));
        }
    }

    private static List<Path> listSortedZips(Path importsDir, List<ValidationIssue> issues) {
        try (Stream<Path> stream = Files.list(importsDir)) {
            return stream
                .filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
                .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                .toList();
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, importsDir.toString(), "", "Không thể đọc thư mục imports: " + ex.getMessage()));
            return List.of();
        }
    }

    private static String extractSoundsJsonNamespace(String path) {
        if (!path.startsWith("assets/") || !path.endsWith("/sounds.json")) {
            return null;
        }
        String rest = path.substring("assets/".length());
        int slash = rest.indexOf('/');
        if (slash <= 0) {
            return null;
        }
        String ns = rest.substring(0, slash);
        return rest.equals(ns + "/sounds.json") ? ns : null;
    }

    private static Map<String, String> snapshotInputFingerprints(Path packsDir, Path importsDir, List<ValidationIssue> issues) {
        Map<String, String> fp = new TreeMap<>();
        collectFingerprints(packsDir, "packs:", fp, issues);
        collectFingerprints(importsDir, "imports:", fp, issues);
        return fp;
    }

    private static void collectFingerprints(Path root, String prefix, Map<String, String> out, List<ValidationIssue> issues) {
        if (root == null || !Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile).forEach(p -> {
                try {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    out.put(prefix + rel, Files.size(p) + ":" + Files.getLastModifiedTime(p).toMillis());
                } catch (IOException ex) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, p.toString(), "", "Không thể kiểm tra metadata file: " + ex.getMessage()));
                }
            });
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, root.toString(), "", "Không thể quét nguồn đầu vào: " + ex.getMessage()));
        }
    }

    public static byte[] writeDeterministicZip(Map<String, byte[]> sortedFiles) throws IOException {
        Map<String, byte[]> ordered = sortedFiles instanceof TreeMap<String, byte[]>
            ? sortedFiles
            : new TreeMap<>(sortedFiles);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            zos.setLevel(Deflater.DEFAULT_COMPRESSION);
            for (Map.Entry<String, byte[]> e : ordered.entrySet()) {
                ZipEntry entry = new ZipEntry(e.getKey());
                entry.setTimeLocal(FIXED_ZIP_TIME);
                entry.setMethod(ZipEntry.DEFLATED);
                zos.putNextEntry(entry);
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    public static void verifyZipReadable(Path zipPath, int expectedEntries) throws IOException {
        try (ZipFile zf = new ZipFile(zipPath.toFile())) {
            int count = zf.size();
            if (count != expectedEntries) {
                throw new IOException("Expected " + expectedEntries + " ZIP entries, found " + count);
            }
        }
    }

    public static String digestHex(String algorithm, byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            return HexFormat.of().formatHex(md.digest(data));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Missing digest algorithm: " + algorithm, ex);
        }
    }
}
