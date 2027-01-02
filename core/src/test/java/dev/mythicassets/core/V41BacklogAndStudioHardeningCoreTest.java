package dev.mythicassets.core;

import dev.mythicassets.core.catalog.CatalogBundleSigner;
import dev.mythicassets.core.catalog.PackCatalogIndex;
import dev.mythicassets.core.crop.CropGrowthEngine;
import dev.mythicassets.core.diag.SupportBundleGenerator;
import dev.mythicassets.core.emoji.TtfFontPackager;
import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.CropDefinition;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.TtfFontDefinition;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.model.WorldGenPopulatorDefinition;
import dev.mythicassets.core.studio.CreatorStudioPipeline;
import dev.mythicassets.core.worldgen.WorldGenPlanner;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

@Tag("contract")
class V41BacklogAndStudioHardeningCoreTest {

    private static byte[] fakeFontBytes(int b0, int b1, int b2, int b3) {
        return new byte[]{(byte) b0, (byte) b1, (byte) b2, (byte) b3, 0, 12, 0, 0, 0, 0, 0, 0, 1, 2, 3, 4};
    }

    private static byte[] tinyPng() {
        return new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
    }

    @Test
    void ttfFontPackagingSupportsTtfOtfFallbackAndRejectsInvalidBinaries(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path pack = packs.resolve("fontpack");
        Path fontsDir = pack.resolve("fonts");
        Files.createDirectories(fontsDir);

        byte[] ttf = fakeFontBytes(0x00, 0x01, 0x00, 0x00);
        byte[] otf = fakeFontBytes('O', 'T', 'T', 'O');
        byte[] ttc = fakeFontBytes('t', 't', 'c', 'f');
        Files.write(fontsDir.resolve("ui.ttf"), ttf);
        Files.write(fontsDir.resolve("title.otf"), otf);
        Files.write(fontsDir.resolve("bad.ttf"), "not-a-font-at-all".getBytes(StandardCharsets.UTF_8));
        Files.write(fontsDir.resolve("empty.ttf"), new byte[0]);
        Files.write(fontsDir.resolve("wrong.txt"), ttf);

        assertTrue(TtfFontPackager.isValidTtfOrOtfHeader(ttf));
        assertTrue(TtfFontPackager.isValidTtfOrOtfHeader(otf));
        assertTrue(TtfFontPackager.isValidTtfOrOtfHeader(ttc));
        assertFalse(TtfFontPackager.isValidTtfOrOtfHeader(null));
        assertFalse(TtfFontPackager.isValidTtfOrOtfHeader(new byte[]{0, 1}));
        assertFalse(TtfFontPackager.isValidTtfOrOtfHeader("HELLO_WORLD_1234".getBytes(StandardCharsets.UTF_8)));

        // Direct validation error cases
        List<ValidationIssue> issues = new ArrayList<>();
        assertTrue(TtfFontPackager.packageFont(
            new TtfFontDefinition(AssetId.of("fp", "trav"), "../escape.ttf", 11, 2, 0, 0, "", true, "pack.yml"),
            pack, 1024, issues
        ).isEmpty());
        assertTrue(TtfFontPackager.packageFont(
            new TtfFontDefinition(AssetId.of("fp", "ext"), "fonts/wrong.txt", 11, 2, 0, 0, "", true, "pack.yml"),
            pack, 1024, issues
        ).isEmpty());
        assertTrue(TtfFontPackager.packageFont(
            new TtfFontDefinition(AssetId.of("fp", "miss"), "fonts/missing.ttf", 11, 2, 0, 0, "", true, "pack.yml"),
            pack, 1024, issues
        ).isEmpty());
        assertTrue(TtfFontPackager.packageFont(
            new TtfFontDefinition(AssetId.of("fp", "emp"), "fonts/empty.ttf", 11, 2, 0, 0, "", true, "pack.yml"),
            pack, 1024, issues
        ).isEmpty());
        assertTrue(TtfFontPackager.packageFont(
            new TtfFontDefinition(AssetId.of("fp", "big"), "fonts/ui.ttf", 11, 2, 0, 0, "", true, "pack.yml"),
            pack, 8, issues
        ).isEmpty());
        assertTrue(TtfFontPackager.packageFont(
            new TtfFontDefinition(AssetId.of("fp", "bad"), "fonts/bad.ttf", 11, 2, 0, 0, "", true, "pack.yml"),
            pack, 1024, issues
        ).isEmpty());
        assertEquals(6, issues.stream().filter(i -> ErrorCodes.E_TTF_FONT_INVALID.equals(i.code())).count());

        // End-to-end build with valid TTF (with skip & fallback) and OTF (no fallback)
        Files.writeString(pack.resolve("pack.yml"), """
            schema: 1
            namespace: fp
            ttf_fonts:
              ui_main:
                file: fonts/ui.ttf
                size: 12.0
                oversample: 2.0
                shift_x: 0.5
                shift_y: -1.0
                skip: "abc"
                default_fallback: true
              heading:
                file: fonts/title.otf
                size: 16.0
                oversample: 3.0
                default_fallback: false
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            MinecraftPackFormats.rangeUniversal(), DefaultMaterialCatalog.INSTANCE,
            dev.mythicassets.core.zip.ZipSafetyLimits.DEFAULT
        );
        var built = builder.build(packs, null, "b-ttf-1");
        assertTrue(built.success(), built.validation().formatReport());
        assertEquals(2, built.snapshot().ttfFonts().size());

        List<String> zipPaths = readZipEntries(built.zipBytes());
        assertTrue(zipPaths.contains("assets/fp/font/ui.ttf"));
        assertTrue(zipPaths.contains("assets/fp/font/ui_main.json"));
        assertTrue(zipPaths.contains("assets/fp/font/title.otf"));
        assertTrue(zipPaths.contains("assets/fp/font/heading.json"));
        String uiJson = readZipEntryText(built.zipBytes(), "assets/fp/font/ui_main.json");
        assertTrue(uiJson.contains("\"type\": \"ttf\""));
        assertTrue(uiJson.contains("\"skip\": \"abc\""));
        assertTrue(uiJson.contains("minecraft:default"));
        String headingJson = readZipEntryText(built.zipBytes(), "assets/fp/font/heading.json");
        assertFalse(headingJson.contains("minecraft:default"));

        // Invalid pack.yml fields rejected by PackLoader
        Path badPack = packs.resolve("badfont");
        Files.createDirectories(badPack);
        Files.writeString(badPack.resolve("pack.yml"), """
            schema: 1
            namespace: bf
            ttf_fonts:
              not_map: "oops"
              no_file:
                size: 200
              oob:
                file: fonts/ui.ttf
                size: 200
                oversample: 20
                shift_x: badnum
                unknown_key: 1
            """);
        var badOutcome = new PackLoader(DefaultMaterialCatalog.INSTANCE).loadAll(packs);
        assertTrue(badOutcome.issues().stream().anyMatch(i -> ErrorCodes.E_TTF_FONT_INVALID.equals(i.code())));
        assertTrue(badOutcome.issues().stream().anyMatch(i -> ErrorCodes.E_UNKNOWN_FIELD.equals(i.code())));
    }

    @Test
    void cropLoaderEngineBuilderCrossValidationAndLegacySnapshotCompat(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path pack = packs.resolve("farm");
        Files.createDirectories(pack.resolve("textures/item"));
        Files.write(pack.resolve("textures/item/seed.png"), tinyPng());
        Files.write(pack.resolve("textures/item/s0.png"), tinyPng());
        Files.write(pack.resolve("textures/item/s1.png"), tinyPng());
        Files.write(pack.resolve("textures/item/berry.png"), tinyPng());
        Files.writeString(pack.resolve("pack.yml"), """
            schema: 1
            namespace: farm
            items:
              magic_seed:
                material: PAPER
                texture: item/seed
              crop_s0:
                material: PAPER
                texture: item/s0
              crop_s1:
                material: PAPER
                texture: item/s1
              magic_berry:
                material: APPLE
                texture: item/berry
            crops:
              magic_berry_crop:
                seed_item: magic_seed
                stages:
                  - item: crop_s0
                    scale: 0.5
                  - item: crop_s1
                    scale: 1.0
                soil:
                  - FARMLAND
                min_light: 8
                grow_interval_ticks: 100
                grow_chance: 0.5
                bone_meal: true
                bone_meal_min_steps: 1
                bone_meal_max_steps: 2
                harvest_replants: true
                replant_stage: 0
                mature_drops:
                  - item: farm:magic_berry
                    min: 2
                    max: 3
                    chance: 1.0
                    fortune: true
                immature_drops:
                  - item: farm:magic_seed
                    amount: 1
                enabled_worlds:
                  - world*
                disabled_worlds:
                  - world_nether
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            MinecraftPackFormats.rangeUniversal(), DefaultMaterialCatalog.INSTANCE,
            dev.mythicassets.core.zip.ZipSafetyLimits.DEFAULT
        );
        var built = builder.build(packs, null, "b-crop-1");
        assertTrue(built.success(), built.validation().formatReport());
        AssetRegistrySnapshot snap = built.snapshot();
        assertEquals(1, snap.crops().size());
        CropDefinition crop = snap.findCropBySeed(AssetId.of("farm", "magic_seed"));
        assertNotNull(crop);
        assertNull(snap.findCropBySeed(null));
        assertNull(snap.findCropBySeed(AssetId.of("farm", "missing")));

        // Engine checks
        assertTrue(CropGrowthEngine.canPlant(crop, "world", "FARMLAND", 9));
        assertTrue(CropGrowthEngine.canPlant(crop, "world", "minecraft:farmland", 8));
        assertFalse(CropGrowthEngine.canPlant(crop, "world_nether", "FARMLAND", 12));
        assertFalse(CropGrowthEngine.canPlant(crop, "world", "STONE", 12));
        assertFalse(CropGrowthEngine.canPlant(crop, "world", "FARMLAND", 5));

        assertEquals(1, CropGrowthEngine.evaluateTickGrowth(crop, 0, 10, "FARMLAND", 0.2));
        assertEquals(0, CropGrowthEngine.evaluateTickGrowth(crop, 0, 10, "FARMLAND", 0.9));
        assertEquals(1, CropGrowthEngine.evaluateTickGrowth(crop, 1, 10, "FARMLAND", 0.1));

        var bm = CropGrowthEngine.evaluateBoneMeal(crop, 0, 0.5);
        assertTrue(bm.applied());
        assertEquals(1, bm.newStage());
        assertTrue(bm.reachedMature());
        assertFalse(CropGrowthEngine.evaluateBoneMeal(crop, 1, 0.5).applied());

        var harvestMature = CropGrowthEngine.evaluateHarvest(crop, 1, 2, 0.5, new Random(7));
        assertTrue(harvestMature.mature());
        assertEquals(0, harvestMature.nextStageAfterHarvest());
        assertFalse(harvestMature.drops().isEmpty());
        assertTrue(harvestMature.drops().get(0).amount() >= 4); // Fortune II doubles min=2

        var harvestImmature = CropGrowthEngine.evaluateHarvest(crop, 0, 0, 0.5, new Random(7));
        assertFalse(harvestImmature.mature());
        assertEquals(-1, harvestImmature.nextStageAfterHarvest());
        assertEquals("farm:magic_seed", harvestImmature.drops().get(0).itemRef());

        // Snapshot JSON round-trip and legacy v4.0.2 JSON (without new fields)
        AssetRegistrySnapshot roundTripped = AssetRegistrySnapshot.fromJson(snap.toJson());
        assertEquals(1, roundTripped.crops().size());
        String legacyJson = "{\"items\":{},\"blocks\":{}}";
        AssetRegistrySnapshot legacy = AssetRegistrySnapshot.fromJson(legacyJson);
        assertTrue(legacy.crops().isEmpty());
        assertTrue(legacy.ttfFonts().isEmpty());
        assertTrue(legacy.worldgen().isEmpty());

        // Cross-reference failures in builder
        Path badRefs = tmp.resolve("badcrops");
        Path bp = badRefs.resolve("bc");
        Files.createDirectories(bp);
        Files.writeString(bp.resolve("pack.yml"), """
            schema: 1
            namespace: bc
            crops:
              broken:
                seed_item: missing_seed
                stages:
                  - item: missing_s0
                    scale: 9.0
                  - item: missing_s1
                min_light: 20
                grow_interval_ticks: 5
                grow_chance: 2.0
                bone_meal_min_steps: 3
                bone_meal_max_steps: 1
                replant_stage: 5
                mature_drops:
                  - item: bc:missing_drop
                    amount: 1
            """);
        var badBuild = builder.build(badRefs, null, "b-crop-bad");
        assertFalse(badBuild.success());
        assertTrue(badBuild.validation().errors().stream().anyMatch(i -> ErrorCodes.E_CROP_INVALID.equals(i.code())));
    }

    @Test
    void worldGenLoaderPlannerDeterminismBoundsAndBuilderValidation(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path pack = packs.resolve("wgpack");
        Files.createDirectories(pack.resolve("textures/block"));
        Files.write(pack.resolve("textures/block/ore.png"), tinyPng());
        Files.write(pack.resolve("textures/block/leaf.png"), tinyPng());
        Files.writeString(pack.resolve("pack.yml"), """
            schema: 1
            namespace: wg
            items:
              mythril_ore:
                material: PAPER
                texture: block/ore
              mythril_leaves:
                material: PAPER
                texture: block/leaf
            blocks:
              mythril_ore:
                item: mythril_ore
                texture: block/ore
              mythril_leaves:
                item: mythril_leaves
                texture: block/leaf
            worldgen:
              ore_vein:
                kind: ORE
                block: mythril_ore
                min_y: -32
                max_y: 48
                vein_size: 6
                attempts_per_chunk: 4
                chance: 1.0
                replace_materials: [STONE, DEEPSLATE]
                biomes: [PLAINS, "*FOREST*"]
                enabled_worlds: [world*]
                disabled_worlds: [world_end]
                salt: 42
              cave_crystal:
                kind: CAVE
                block: mythril_ore
                min_y: -20
                max_y: 20
                vein_size: 5
                attempts_per_chunk: 3
                chance: 1.0
              surface_node:
                kind: SURFACE
                block: mythril_ore
                min_y: 60
                max_y: 120
                attempts_per_chunk: 2
                chance: 1.0
                surface_materials: [GRASS_BLOCK]
              magic_tree:
                kind: TREE
                block: mythril_ore
                secondary_block: mythril_leaves
                min_y: 60
                max_y: 120
                vein_size: 4
                attempts_per_chunk: 1
                chance: 1.0
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            MinecraftPackFormats.rangeUniversal(), DefaultMaterialCatalog.INSTANCE,
            dev.mythicassets.core.zip.ZipSafetyLimits.DEFAULT
        );
        var built = builder.build(packs, null, "b-wg-1");
        assertTrue(built.success(), built.validation().formatReport());
        AssetRegistrySnapshot snap = built.snapshot();
        assertEquals(4, snap.worldgen().size());

        WorldGenPopulatorDefinition ore = snap.worldgen().get("wg:ore_vein");
        List<WorldGenPlanner.BlockPlacement> run1 = WorldGenPlanner.planChunk(12345L, 3, -2, "world", "PLAINS", ore);
        List<WorldGenPlanner.BlockPlacement> run2 = WorldGenPlanner.planChunk(12345L, 3, -2, "world", "PLAINS", ore);
        List<WorldGenPlanner.BlockPlacement> otherChunk = WorldGenPlanner.planChunk(12345L, 4, -2, "world", "PLAINS", ore);
        assertEquals(run1, run2);
        assertNotEquals(run1, otherChunk);
        assertFalse(run1.isEmpty());
        for (var p : run1) {
            assertTrue(p.x() >= (3 << 4) && p.x() < (4 << 4));
            assertTrue(p.z() >= (-2 << 4) && p.z() < (-1 << 4));
            assertTrue(p.y() >= -32 && p.y() <= 48);
        }
        assertTrue(WorldGenPlanner.planChunk(12345L, 3, -2, "world_end", "PLAINS", ore).isEmpty());
        assertTrue(WorldGenPlanner.planChunk(12345L, 3, -2, "world", "DESERT", ore).isEmpty());

        WorldGenPopulatorDefinition cave = snap.worldgen().get("wg:cave_crystal");
        assertFalse(WorldGenPlanner.planChunk(12345L, 0, 0, "world", "PLAINS", cave).isEmpty());

        WorldGenPopulatorDefinition surface = snap.worldgen().get("wg:surface_node");
        var surfPlacements = WorldGenPlanner.planChunk(12345L, 0, 0, "world", "PLAINS", surface);
        assertFalse(surfPlacements.isEmpty());
        assertTrue(surfPlacements.stream().allMatch(WorldGenPlanner.BlockPlacement::requiresSurface));

        WorldGenPopulatorDefinition tree = snap.worldgen().get("wg:magic_tree");
        var treePlacements = WorldGenPlanner.planChunk(12345L, 1, 1, "world", "PLAINS", tree);
        assertTrue(treePlacements.size() > 5);
        assertTrue(treePlacements.stream().allMatch(p -> p.x() >= 16 && p.x() <= 31 && p.z() >= 16 && p.z() <= 31));
        assertTrue(treePlacements.stream().anyMatch(p -> p.blockId().equals(AssetId.of("wg", "mythril_leaves"))));

        // Cross-reference & loader error validation
        Path badWg = tmp.resolve("badwg");
        Path bw = badWg.resolve("bw");
        Files.createDirectories(bw);
        Files.writeString(bw.resolve("pack.yml"), """
            schema: 1
            namespace: bw
            worldgen:
              bad_kind:
                kind: VOLCANO
                block: missing_block
              bad_bounds:
                kind: ORE
                block: missing_block
                secondary_block: missing_sec
                min_y: 80
                max_y: 20
                vein_size: 99
                attempts_per_chunk: 0
                chance: 5.0
            """);
        var badBuild = builder.build(badWg, null, "b-wg-bad");
        assertFalse(badBuild.success());
        assertTrue(badBuild.validation().errors().stream().anyMatch(i -> ErrorCodes.E_WORLDGEN_INVALID.equals(i.code())));
    }

    @Test
    void importerProtectsExistingCropsWorldGenAndTtfFontsFromPartialOverwrite(@TempDir Path tmp) throws IOException {
        Path iaRoot = tmp.resolve("ItemsAdder");
        Path nsDir = iaRoot.resolve("contents/demo/configs");
        Path texDir = iaRoot.resolve("contents/demo/resourcepack/assets/demo/textures/item");
        Files.createDirectories(nsDir);
        Files.createDirectories(texDir);
        Files.write(texDir.resolve("gem.png"), tinyPng());
        Files.writeString(nsDir.resolve("items.yml"), """
            info:
              namespace: demo
            items:
              gem:
                enabled: true
                display_name: "Gem"
                resource:
                  material: PAPER
                  generate: true
                  textures:
                    - item/gem
            """);

        Path outPacks = tmp.resolve("packs");
        Path existing = outPacks.resolve("demo");
        Files.createDirectories(existing);
        Files.writeString(existing.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            ttf_fonts:
              custom_ui:
                file: fonts/ui.ttf
            crops:
              star_crop:
                seed_item: gem
                stages:
                  - item: gem
                  - item: gem
            worldgen:
              star_ore:
                kind: ORE
                block: star_block
            """);

        ItemsAdderImporter.ImportReport report = ItemsAdderImporter.apply(
            iaRoot, outPacks, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), false, "")
        );
        assertFalse(report.applied());
        assertTrue(report.droppedExistingIds().contains("ttf_fonts:demo:custom_ui"));
        assertTrue(report.droppedExistingIds().contains("crops:demo:star_crop"));
        assertTrue(report.droppedExistingIds().contains("worldgen:demo:star_ore"));
    }

    @Test
    void studioHardeningBlocksTraversalVersionMismatchAndRedactsSigningKeys(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path dist = tmp.resolve("dist");
        byte[] key = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);

        assertFalse(CreatorStudioPipeline.isSafeSegment("../evil"));
        assertFalse(CreatorStudioPipeline.isSafeSegment("a/b"));
        assertFalse(CreatorStudioPipeline.isSafeSegment("a..b"));
        assertFalse(CreatorStudioPipeline.isSafeSegment(".hidden"));
        assertTrue(CreatorStudioPipeline.isSafeSegment("demo-pack_1.0"));

        assertThrows(IllegalArgumentException.class,
            () -> CreatorStudioPipeline.scaffoldDraft(packs, "../evil", "evil", "Tester"));
        assertFalse(CreatorStudioPipeline.auditPack(packs, "../evil").valid());

        CreatorStudioPipeline.scaffoldDraft(packs, "validpack", "validpack", "Tester");
        assertFalse(CreatorStudioPipeline.packageAndSign(packs, dist, "validpack", "../../evil", "k1", key, 100L).ok());
        assertFalse(CreatorStudioPipeline.packageAndSign(packs, dist, "../evil", "1.0.0", "k1", key, 100L).ok());

        var pkg = CreatorStudioPipeline.packageAndSign(packs, dist, "validpack", "1.2.3", "k1", key, 100L);
        assertTrue(pkg.ok());
        assertTrue(CreatorStudioPipeline.verifyArchive(pkg.archivePath(), pkg.manifestPath(), key).ok());
        assertFalse(CreatorStudioPipeline.verifyArchive(pkg.archivePath(), pkg.manifestPath(), "wrong-key".getBytes(StandardCharsets.UTF_8)).ok());
        assertFalse(CreatorStudioPipeline.verifyArchive(dist.resolve("missing.zip"), pkg.manifestPath(), key).ok());
        assertFalse(CreatorStudioPipeline.verifyArchive(pkg.archivePath(), dist.resolve("missing.json"), key).ok());

        // Tampered ZIP rejected
        byte[] zipBytes = Files.readAllBytes(pkg.archivePath());
        zipBytes[zipBytes.length - 1] ^= 0x5A;
        Path tampered = dist.resolve("tampered.zip");
        Files.write(tampered, zipBytes);
        assertFalse(CreatorStudioPipeline.verifyArchive(tampered, pkg.manifestPath(), key).ok());

        // publishToCatalog rejects mismatched entry version
        byte[] goodZip = Files.readAllBytes(pkg.archivePath());
        PackCatalogIndex.CatalogEntry wrongVer = new PackCatalogIndex.CatalogEntry(
            "validpack", "9.9.9", "Tester", "MIT",
            List.of(), List.of("validpack"), List.of(),
            pkg.manifest().sha256(), "", "notes", false
        );
        var pubRes = CreatorStudioPipeline.publishToCatalog(
            tmp.resolve("catalog.json"), wrongVer, goodZip, pkg.manifest(), key, Set.of("standalone")
        );
        assertFalse(pubRes.ok());
        assertTrue(pubRes.message().contains("version"));

        // Redact signing key secret in support bundle
        String raw = "studio-signing-key=abcdef0123456789abcdef0123456789";
        String redacted = SupportBundleGenerator.redactSensitive(raw, List.of());
        assertFalse(redacted.contains("abcdef0123456789"));
        assertTrue(redacted.contains("<redacted>"));
    }

    private static List<String> readZipEntries(byte[] zipBytes) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                names.add(e.getName());
            }
        }
        return names;
    }

    private static String readZipEntryText(byte[] zipBytes, String target) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                if (target.equals(e.getName())) {
                    return new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new AssertionError("Missing ZIP entry: " + target);
    }
}
