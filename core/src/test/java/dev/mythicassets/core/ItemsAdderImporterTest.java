package dev.mythicassets.core;

import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class ItemsAdderImporterTest {

    private static final byte[] PNG = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    @Test
    void previewsReportsUnsupportedFieldsAppliesAndBuildsEndToEnd(@TempDir Path tempDir) throws IOException {
        Path iaRoot = tempDir.resolve("ItemsAdder");
        Path ns = iaRoot.resolve("contents/myia");
        Files.createDirectories(ns.resolve("configs"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/textures/item"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/textures/font"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/sounds"));
        Files.write(ns.resolve("resourcepack/assets/myia/textures/item/ruby.png"), PNG);
        Files.write(ns.resolve("resourcepack/assets/myia/textures/font/star.png"), PNG);
        Files.write(ns.resolve("resourcepack/assets/myia/sounds/ping.ogg"), new byte[] {'O', 'g', 'g', 'S'});

        Files.writeString(ns.resolve("configs/items.yml"), """
            info:
              namespace: myia
            items:
              ruby:
                display_name: "Ruby Gem"
                resource:
                  material: DIAMOND
                  generate: true
                  textures:
                    - item/ruby.png
                durability:
                  max_custom_durability: 100
                custom_unsupported_flag: 42
            font_images:
              star:
                path: font/star.png
                y_position: 7
                scale_ratio: 8
            sounds:
              ruby_ping:
                path: ping.ogg
            recipes:
              crafting_table:
                ruby_recipe:
                  pattern:
                    - " D "
                    - "DSD"
                    - " D "
                  ingredients:
                    D: DIAMOND
                    S: STICK
                  result:
                    item: myia:ruby
                    amount: 1
            """);

        Path outPacks = tempDir.resolve("out/packs");

        // Dry-run preview must not write anything
        ItemsAdderImporter.ImportReport preview = ItemsAdderImporter.preview(iaRoot);
        assertFalse(preview.applied());
        assertFalse(Files.exists(outPacks));
        assertEquals(1, preview.convertedCounts().get("items"));
        assertEquals(1, preview.convertedCounts().get("font_images"));
        assertEquals(1, preview.convertedCounts().get("sounds"));
        assertEquals(1, preview.convertedCounts().get("recipes"));
        assertTrue(preview.formatSummary().contains("Imported 1 items, 0 blocks, 0 furniture, 1 fonts"));
        assertTrue(preview.unsupportedFields().stream()
            .anyMatch(u -> u.fieldPath().contains("custom_unsupported_flag")));

        // Apply migration
        ItemsAdderImporter.ImportReport applied = ItemsAdderImporter.apply(iaRoot, outPacks);
        assertTrue(applied.applied());
        assertTrue(Files.isRegularFile(outPacks.resolve("myia/pack.yml")));
        assertTrue(Files.isRegularFile(outPacks.resolve("myia/textures/item/ruby.png")));

        // Feed converted output directly into DeterministicPackBuilder
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult built = builder.build(outPacks, tempDir.resolve("imports"), "b-ia");
        assertTrue(built.success(), () -> built.validation().formatReport());
        assertEquals(1, built.snapshot().items().size());
        assertEquals(1, built.snapshot().fontImages().size());
        assertEquals(1, built.snapshot().sounds().size());
        assertEquals(1, built.snapshot().recipes().size());
    }

    @Test
    void importsBlocksWithToolsDropsFurnitureSitFontsAndBuildsEndToEnd(@TempDir Path tempDir) throws IOException {
        Path iaRoot = tempDir.resolve("ItemsAdder");
        Path ns = iaRoot.resolve("contents/myia");
        Files.createDirectories(ns.resolve("configs"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/textures/item"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/textures/block"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/textures/font"));
        Files.write(ns.resolve("resourcepack/assets/myia/textures/item/ruby.png"), PNG);
        Files.write(ns.resolve("resourcepack/assets/myia/textures/block/ruby_ore.png"), PNG);
        Files.write(ns.resolve("resourcepack/assets/myia/textures/font/star.png"), PNG);

        Files.writeString(ns.resolve("configs/items.yml"), """
            info:
              namespace: myia
            items:
              ruby:
                display_name: "Ruby Gem"
                resource:
                  material: DIAMOND
                  generate: true
                  textures:
                    - textures/item/ruby.png
                durability:
                  unbreakable: true
            """);

        Files.writeString(ns.resolve("configs/blocks.yml"), """
            info:
              namespace: myia
            items:
              ruby_ore:
                display_name: "Ruby Ore"
                resource:
                  material: PAPER
                  generate: true
                  textures:
                    - block/ruby_ore.png
                specific_properties:
                  block:
                    hardness: 3.5
                    light_level: 6
                    cancel_drop: true
                    break_tools_whitelist:
                      - IRON_PICKAXE
                      - DIAMOND_PICKAXE
                    sound:
                      place:
                        name: block.stone.place
                      break:
                        name: block.stone.break
                    placed_model:
                      type: REAL_NOTE
            loots:
              blocks:
                ruby_ore:
                  type: myia:ruby_ore
                  items:
                    drop_ruby:
                      item: myia:ruby
                      min_amount: 1
                      max_amount: 2
                      chance: 100
                      ignore_fortune: false
            """);

        Files.writeString(ns.resolve("configs/furniture.yml"), """
            info:
              namespace: myia
            items:
              ruby_chair:
                display_name: "Ruby Chair"
                resource:
                  material: PAPER
                  generate: true
                  textures:
                    - item/ruby.png
                behaviours:
                  furniture:
                    solid: true
                    light_level: 2
                    fixed_rotation: true
                    hitbox:
                      length: 1.5
                      width: 1.0
                      height: 1.8
                    place_sound: block.wood.place
                    break_sound: block.wood.break
                  furniture_sit:
                    sit_height: 0.5
            """);

        Files.writeString(ns.resolve("configs/fonts.yml"), """
            info:
              namespace: myia
            font_images:
              star:
                path: textures/font/star.png
                y_position: 7
                scale_ratio: 8
                symbol: "\\uE123"
            """);

        Files.writeString(ns.resolve("configs/duplicate.yml"), """
            info:
              namespace: myia
            items:
              ruby:
                display_name: "Duplicate Ruby"
                resource:
                  material: DIAMOND
                  generate: true
                  textures:
                    - item/ruby.png
                unknown_extra: true
            """);

        Path outPacks = tempDir.resolve("out/packs");
        ItemsAdderImporter.ImportReport report = ItemsAdderImporter.importAll(iaRoot, outPacks);
        assertTrue(report.applied());
        assertTrue(report.formatSummary().contains("Imported 3 items, 1 blocks, 1 furniture, 1 fonts"),
            () -> "Unexpected summary:\n" + report.formatSummary());
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("Trùng ID item")));
        assertTrue(report.unsupportedFields().stream().anyMatch(u -> u.fieldPath().contains("unknown_extra")));

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult built = builder.build(outPacks, tempDir.resolve("imports"), "b-ia-full");
        assertTrue(built.success(), () -> built.validation().formatReport());

        CustomBlockDefinition ore = built.snapshot().blocks().get("myia:ruby_ore");
        assertNotNull(ore);
        assertEquals(3.5, ore.hardness());
        assertEquals(6, ore.lightLevel());
        assertFalse(ore.dropSelf());
        assertEquals("block.stone.place", ore.placeSound());
        assertEquals("block.stone.break", ore.breakSound());
        assertNotNull(ore.tool());
        assertEquals("PICKAXE", ore.tool().type());
        assertEquals("IRON", ore.tool().tier());
        assertEquals(1, ore.drops().size());
        assertEquals("myia:ruby", ore.drops().get(0).item());
        assertEquals(1, ore.drops().get(0).minAmount());
        assertEquals(2, ore.drops().get(0).maxAmount());
        assertEquals(1.0, ore.drops().get(0).chance());
        assertTrue(ore.drops().get(0).fortune());

        FurnitureDefinition chair = built.snapshot().furniture().get("myia:ruby_chair");
        assertNotNull(chair);
        assertTrue(chair.sittable());
        assertFalse(chair.rotatable());
        assertTrue(chair.solid());
        assertEquals(2, chair.lightLevel());
        assertEquals(1.5, chair.hitboxWidth());
        assertEquals(1.8, chair.hitboxHeight());

        assertTrue(built.snapshot().fontImages().containsKey(AssetId.parse("myia:star").asString()));
    }

    @Test
    void supportsLegacyDataItemsPacksAndResourcePackFallback(@TempDir Path tempDir) throws IOException {
        Path iaRoot = tempDir.resolve("ItemsAdder");
        Path legacyNs = iaRoot.resolve("data/items_packs/legacy");
        Files.createDirectories(legacyNs);
        Files.createDirectories(iaRoot.resolve("data/resource_pack/assets/legacy/textures/item"));
        Files.write(iaRoot.resolve("data/resource_pack/assets/legacy/textures/item/coin.png"), PNG);
        Files.writeString(legacyNs.resolve("coins.yml"), """
            info:
              namespace: legacy
            items:
              coin:
                display_name: "Gold Coin"
                resource:
                  material: GOLD_NUGGET
                  generate: true
                  textures:
                    - item/coin.png
            """);

        Path outPacks = tempDir.resolve("out/packs");
        ItemsAdderImporter.ImportReport report = ItemsAdderImporter.importAll(iaRoot, outPacks);
        assertTrue(report.applied());
        assertEquals(1, report.convertedCounts().get("items"));
        assertTrue(Files.isRegularFile(outPacks.resolve("legacy/textures/item/coin.png")));
    }

    @Test
    void missingTextureAbortsWithoutOverwritingAndValidImportBacksUpOnOverwrite(@TempDir Path tempDir) throws IOException {
        // 1. Copy shadowmancer fixture into packs/demo with namespace: demo
        Path packsDir = tempDir.resolve("packs");
        Path demoDir = packsDir.resolve("demo");
        Path src = Path.of("..", "fixtures", "packs", "shadowmancer");
        try (var walk = Files.walk(src)) {
            for (Path p : walk.toList()) {
                Path target = demoDir.resolve(src.relativize(p));
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(p, target);
                }
            }
        }
        Path demoYaml = demoDir.resolve("pack.yml");
        String origYaml = Files.readString(demoYaml).replace("namespace: shadowmancer", "namespace: demo");
        Files.writeString(demoYaml, origYaml);
        byte[] origYamlBytes = Files.readAllBytes(demoYaml);
        byte[] origPngBytes = Files.readAllBytes(demoDir.resolve("textures/item/orb.png"));

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        assertTrue(builder.validate(packsDir, tempDir.resolve("imports")).isValid());

        // 2. Create IA pack with same namespace 'demo' and missing ruby.png
        Path iaRoot = tempDir.resolve("ItemsAdder");
        Path iaTexDir = iaRoot.resolve("contents/demo/resourcepack/assets/demo/textures/item");
        Path iaCfgDir = iaRoot.resolve("contents/demo/configs");
        Files.createDirectories(iaTexDir);
        Files.createDirectories(iaCfgDir);
        Files.writeString(iaCfgDir.resolve("items.yml"), """
            info:
              namespace: demo
            items:
              ruby:
                resource:
                  material: DIAMOND
                  generate: true
                  textures: [item/ruby.png]
            """);

        // 3. Preview must report missing ruby.png
        ItemsAdderImporter.ImportReport previewMissing = ItemsAdderImporter.preview(iaRoot);
        assertFalse(previewMissing.missingAssets().isEmpty());
        assertTrue(previewMissing.missingAssets().stream().anyMatch(s -> s.contains("ruby.png")));
        assertTrue(previewMissing.formatSummary().contains("ruby.png"));

        // 4. Apply must abort and preserve packs/demo byte-for-byte
        ItemsAdderImporter.ImportReport applyMissing = ItemsAdderImporter.apply(iaRoot, packsDir);
        assertFalse(applyMissing.applied());
        assertTrue(applyMissing.missingAssets().stream().anyMatch(s -> s.contains("ruby.png")));
        assertTrue(java.util.Arrays.equals(origYamlBytes, Files.readAllBytes(demoYaml)));
        assertTrue(java.util.Arrays.equals(origPngBytes, Files.readAllBytes(demoDir.resolve("textures/item/orb.png"))));
        assertTrue(builder.validate(packsDir, tempDir.resolve("imports")).isValid());

        // 5. Add valid ruby.png -> preview & default apply report namespace conflict and preserve demo
        Files.write(iaTexDir.resolve("ruby.png"), PNG);
        ItemsAdderImporter.ImportReport previewConflict = ItemsAdderImporter.preview(iaRoot, packsDir);
        assertTrue(previewConflict.missingAssets().isEmpty());
        assertEquals(java.util.List.of("demo"), previewConflict.conflictingNamespaces());

        ItemsAdderImporter.ImportReport applyNoOverwrite = ItemsAdderImporter.apply(iaRoot, packsDir, false);
        assertFalse(applyNoOverwrite.applied());
        assertEquals(java.util.List.of("demo"), applyNoOverwrite.conflictingNamespaces());
        assertTrue(java.util.Arrays.equals(origYamlBytes, Files.readAllBytes(demoYaml)));

        // 6. V3-01: plain overwrite without confirming dropped items:demo:orb must be blocked
        ItemsAdderImporter.ImportReport blockedDrop = ItemsAdderImporter.apply(iaRoot, packsDir, true);
        assertFalse(blockedDrop.applied());
        assertTrue(blockedDrop.droppedExistingIds().contains("items:demo:orb"));
        assertTrue(java.util.Arrays.equals(origYamlBytes, Files.readAllBytes(demoYaml)));

        // Explicit overwrite with force-partial + preview planFingerprint backs up original pack and replaces packs/demo
        ItemsAdderImporter.ImportReport applyOverwrite = ItemsAdderImporter.apply(
            iaRoot,
            packsDir,
            new ItemsAdderImporter.ImportOptions(true, false, java.util.Map.of(), true, previewConflict.planFingerprint())
        );
        assertTrue(applyOverwrite.applied());
        Path backupPath = applyOverwrite.backupDirs().get("demo");
        assertNotNull(backupPath);
        assertTrue(java.util.Arrays.equals(origYamlBytes, Files.readAllBytes(backupPath.resolve("pack.yml"))));
        assertTrue(java.util.Arrays.equals(origPngBytes, Files.readAllBytes(backupPath.resolve("textures/item/orb.png"))));
        assertTrue(Files.isRegularFile(demoDir.resolve("textures/item/ruby.png")));
        assertTrue(Files.readString(demoYaml).contains("ruby"));
        assertTrue(builder.validate(packsDir, tempDir.resolve("imports")).isValid());
    }

    @Test
    void handlesAllFiveLayoutsDualBlockSyntaxAndDisabledItems(@TempDir Path tempDir) throws IOException {
        String ns = "my_entity_blocks";
        String[] layouts = {
            "", "resourcepack/assets/" + ns, "resourcepack/" + ns, "assets/" + ns, ns
        };
        String blockYaml = """
            info:
              namespace: my_entity_blocks
            items:
              ruby_block:
                name: Ruby Block
                graphics:
                  texture: block/ruby_block
                behaviours:
                  block:
                    placed_model:
                      type: ENTITY
                      break_particles: ITEM
            """;
        String itemYaml = blockYaml.substring(0, blockYaml.indexOf("    behaviours:"));
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );

        for (int i = 0; i < layouts.length; i++) {
            // Item case
            Path itemRoot = tempDir.resolve("item-" + (i + 1));
            Path itemIa = itemRoot.resolve("ItemsAdder");
            Path itemNsDir = itemIa.resolve("contents/" + ns);
            Files.createDirectories(itemNsDir.resolve("configs"));
            Files.writeString(itemNsDir.resolve("configs/blocks.yml"), itemYaml);
            Path itemPng = itemNsDir.resolve(layouts[i]).resolve("textures/block/ruby_block.png");
            Files.createDirectories(itemPng.getParent());
            Files.write(itemPng, PNG);

            Path itemOut = itemRoot.resolve("packs");
            ItemsAdderImporter.ImportReport itemApply = ItemsAdderImporter.apply(itemIa, itemOut);
            assertTrue(itemApply.missingAssets().isEmpty(), "item layout " + (i + 1));
            assertTrue(itemApply.applied(), "item layout " + (i + 1));
            var itemBuild = builder.build(itemOut, itemRoot.resolve("imports"), "b-item-" + i);
            assertTrue(itemBuild.success(), () -> itemBuild.validation().formatReport());
            assertEquals(1, itemBuild.snapshot().items().size());
            assertEquals(0, itemBuild.snapshot().blocks().size());

            // behaviours.block case
            Path blkRoot = tempDir.resolve("block-" + (i + 1));
            Path blkIa = blkRoot.resolve("ItemsAdder");
            Path blkNsDir = blkIa.resolve("contents/" + ns);
            Files.createDirectories(blkNsDir.resolve("configs"));
            Files.writeString(blkNsDir.resolve("configs/blocks.yml"), blockYaml);
            Path blkPng = blkNsDir.resolve(layouts[i]).resolve("textures/block/ruby_block.png");
            Files.createDirectories(blkPng.getParent());
            Files.write(blkPng, PNG);

            Path blkOut = blkRoot.resolve("packs");
            ItemsAdderImporter.ImportReport blkApply = ItemsAdderImporter.apply(blkIa, blkOut);
            assertTrue(blkApply.missingAssets().isEmpty(), "block layout " + (i + 1));
            assertTrue(blkApply.unsupportedFields().isEmpty(), "block layout " + (i + 1) + ": " + blkApply.unsupportedFields());
            assertTrue(blkApply.applied(), "block layout " + (i + 1));
            var blkBuild = builder.build(blkOut, blkRoot.resolve("imports"), "b-blk-" + i);
            assertTrue(blkBuild.success(), () -> blkBuild.validation().formatReport());
            assertEquals(1, blkBuild.snapshot().items().size());
            assertEquals(1, blkBuild.snapshot().blocks().size());
        }

        // Disabled item case (enabled: false)
        Path disRoot = tempDir.resolve("disabled");
        Path disIa = disRoot.resolve("ItemsAdder");
        Path disNsDir = disIa.resolve("contents/" + ns);
        Files.createDirectories(disNsDir.resolve("configs"));
        Files.writeString(disNsDir.resolve("configs/blocks.yml"), itemYaml.replace("name: Ruby Block", "name: Ruby Block\n    enabled: false"));
        Path disOut = disRoot.resolve("packs");
        ItemsAdderImporter.ImportReport disApply = ItemsAdderImporter.apply(disIa, disOut);
        assertFalse(disApply.applied());
        assertEquals(java.util.List.of(ns), disApply.skippedEmptyNamespaces());
        assertEquals(java.util.List.of(ns + ":ruby_block"), disApply.disabledItems());
        assertTrue(disApply.warnings().stream().anyMatch(w -> w.contains("enabled: false")));
        assertTrue(disApply.formatSummary().contains("Disabled items (1)"));
        assertFalse(Files.exists(disOut.resolve(ns)));
    }

    @Test
    void supportsCookingRecipesAndStrictModeAndReportsUnknownPlacedModelKeys(@TempDir Path tempDir) throws IOException {
        Path iaRoot = tempDir.resolve("ItemsAdder");
        Path nsDir = iaRoot.resolve("contents/cook");
        Files.createDirectories(nsDir.resolve("configs"));
        Path png = nsDir.resolve("resourcepack/assets/cook/textures/item/raw_ore.png");
        Files.createDirectories(png.getParent());
        Files.write(png, PNG);
        Files.writeString(nsDir.resolve("configs/cook.yml"), """
            info:
              namespace: cook
            items:
              raw_ore:
                name: Raw Ore
                graphics:
                  texture: item/raw_ore
                behaviours:
                  block:
                    placed_model:
                      type: ENTITY
                      mystery_flag: true
            recipes:
              cooking:
                smelt_ore:
                  ingredient: cook:raw_ore
                  result: DIAMOND
                  exp: 1.5
                  cook_time: 120
                  machines:
                    - FURNACE
                    - BLAST_FURNACE
                    - CAMPFIRE
                disabled_smelt:
                  enabled: false
                  ingredient: IRON_ORE
                  result: IRON_INGOT
            """);

        Path outPacks = tempDir.resolve("packs");
        // Strict mode must reject because of mystery_flag without writing output
        ItemsAdderImporter.ImportReport strictRes = ItemsAdderImporter.apply(
            iaRoot, outPacks, new ItemsAdderImporter.ImportOptions(false, true, java.util.Map.of())
        );
        assertFalse(strictRes.applied());
        assertTrue(strictRes.unsupportedFields().stream()
            .anyMatch(u -> u.fieldPath().contains("placed_model.mystery_flag")));
        assertFalse(Files.exists(outPacks.resolve("cook")));

        // Non-strict apply emits 3 cooking recipes (furnace, blasting, campfire) and skips disabled recipe
        ItemsAdderImporter.ImportReport okRes = ItemsAdderImporter.apply(iaRoot, outPacks);
        assertTrue(okRes.applied());
        assertEquals(3, okRes.convertedCounts().get("recipes"));
        assertTrue(okRes.warnings().stream().anyMatch(w -> w.contains("disabled_smelt")));
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        var built = builder.build(outPacks, tempDir.resolve("imports"), "b-cook");
        assertTrue(built.success(), () -> built.validation().formatReport());
        assertEquals(3, built.snapshot().recipes().size());
        assertTrue(built.snapshot().recipes().containsKey("cook:smelt_ore_furnace"));
        assertTrue(built.snapshot().recipes().containsKey("cook:smelt_ore_blasting"));
        assertTrue(built.snapshot().recipes().containsKey("cook:smelt_ore_campfire"));
    }
}
