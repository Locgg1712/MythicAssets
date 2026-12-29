package dev.mythicassets.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.block.BlockLootCalculator;
import dev.mythicassets.core.block.ExtendedLootEvaluator;
import dev.mythicassets.core.block.WorldRuleMatcher;
import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.item.ItemModelJsonGenerator;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ItemComponentsSpec;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.ItemGraphicsSpec;
import dev.mythicassets.core.model.LootTableDefinition;
import dev.mythicassets.core.model.RecipeDefinition;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.validator.ModelValidator;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Sprint5To7CoreFeaturesTest {

    private static final byte[] PNG = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    @Test
    void itemModelJsonGeneratorHandlesStatefulItemsIconsAndModernFlags() {
        // Bow with pulling_0/1/2 + 2D GUI icon + oversized_in_gui + hand_animation_on_swap: false
        ItemDefinition bow = new ItemDefinition(
            AssetId.parse("demo:phoenix_bow"), "BOW", "Phoenix Bow", List.of(),
            null, null, 0, 0, false, false, false, null,
            Map.of(), List.of(), null, null, List.of(), null, "pack.yml",
            new ItemGraphicsSpec(
                "item/phoenix_bow_icon",
                null,
                Map.of(),
                Map.of(),
                Map.of(
                    "normal", "item/phoenix_bow",
                    "pulling_0", "item/phoenix_bow_p0",
                    "pulling_1", "item/phoenix_bow_p1",
                    "pulling_2", "item/phoenix_bow_p2"
                ),
                true,
                false
            ),
            null
        );
        ItemModelJsonGenerator.GeneratedItemAssets bowAssets = ItemModelJsonGenerator.generate(bow);
        String bowJson = bowAssets.itemDefinitionJson().toString();
        assertTrue(bowAssets.itemDefinitionJson().get("oversized_in_gui").getAsBoolean());
        assertFalse(bowAssets.itemDefinitionJson().get("hand_animation_on_swap").getAsBoolean());
        assertTrue(bowJson.contains("minecraft:display_context"));
        assertTrue(bowJson.contains("minecraft:using_item"));
        assertTrue(bowJson.contains("minecraft:range_dispatch"));
        assertTrue(bowAssets.generatedModels().containsKey("assets/demo/models/item/phoenix_bow_icon.json"));
        assertTrue(bowAssets.generatedModels().containsKey("assets/demo/models/item/phoenix_bow_pulling_2.json"));

        // Crossbow with arrow/rocket/pulling
        ItemDefinition crossbow = simpleGraphicsItem("demo:heavy_xbow", "CROSSBOW", Map.of(
            "normal", "item/xbow", "arrow", "item/xbow_arrow", "rocket", "item/xbow_rocket", "pulling_0", "item/xbow_p0"
        ));
        String xbowJson = ItemModelJsonGenerator.generate(crossbow).itemDefinitionJson().toString();
        assertTrue(xbowJson.contains("minecraft:charge_type"));
        assertTrue(xbowJson.contains("\"arrow\""));
        assertTrue(xbowJson.contains("\"rocket\""));
        assertTrue(xbowJson.contains("minecraft:using_item"));

        // Shield, Fishing Rod, Trident
        String shieldJson = ItemModelJsonGenerator.generate(
            simpleGraphicsItem("demo:paladin_shield", "SHIELD", Map.of("normal", "item/shield", "blocking", "item/shield_block"))
        ).itemDefinitionJson().toString();
        assertTrue(shieldJson.contains("minecraft:using_item"));
        assertTrue(shieldJson.contains("paladin_shield_blocking"));

        String rodJson = ItemModelJsonGenerator.generate(
            simpleGraphicsItem("demo:mythic_rod", "FISHING_ROD", Map.of("normal", "item/rod", "cast", "item/rod_cast"))
        ).itemDefinitionJson().toString();
        assertTrue(rodJson.contains("minecraft:fishing_rod/cast"));

        String tridentJson = ItemModelJsonGenerator.generate(
            simpleGraphicsItem("demo:storm_trident", "TRIDENT", Map.of("normal", "item/trident", "throwing", "item/trident_throw"))
        ).itemDefinitionJson().toString();
        assertTrue(tridentJson.contains("minecraft:using_item"));
        assertTrue(tridentJson.contains("storm_trident_throwing"));
    }

    @Test
    void packLoaderSupportsTemplatesVariantsModernComponentsRecipesLootsAndOverlays(@TempDir Path tempDir) throws IOException {
        Path packs = tempDir.resolve("packs");
        Path packDir = packs.resolve("demo");
        Files.createDirectories(packDir.resolve("textures/item"));
        Files.createDirectories(packDir.resolve("textures/block"));
        Files.createDirectories(packDir.resolve("overlays/v26/assets/demo/textures/item"));
        Files.write(packDir.resolve("textures/item/blade.png"), PNG);
        Files.write(packDir.resolve("textures/item/blade_fire.png"), PNG);
        Files.write(packDir.resolve("textures/block/top.png"), PNG);
        Files.write(packDir.resolve("textures/block/side.png"), PNG);
        Files.write(packDir.resolve("overlays/v26/assets/demo/textures/item/blade.png"), PNG);

        Files.writeString(packDir.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              base_blade:
                template: true
                material: DIAMOND_SWORD
                display_name: "Base Blade"
                max_stack_size: 16
                tooltip_style: "demo:epic"
                use_cooldown: 2.5
                use_cooldown_group: "demo:blades"
                fuel_burn_ticks: 400
                jukebox_song: "demo:theme"
                auto_update: true
                graphics:
                  parent: "item/handheld"
                  textures:
                    layer0: "item/blade"
                  oversized_in_gui: true
                  hand_animation_on_swap: false
              fire_blade:
                variant_of: "demo:base_blade"
                name: "Fire Blade"
                graphics:
                  textures:
                    layer0: "item/blade_fire"
              coal_rod:
                material: STICK
                texture: "item/blade"
                fuel_burn_ticks: 1600
                auto_update: false
            blocks:
              ruby_crate:
                item: "demo:coal_rod"
                base_block: STONE
                directional: true
                toggle_block: "demo:ruby_crate"
                enabled_worlds: ["world*"]
                disabled_worlds: ["world_blocked"]
                face_textures:
                  up: "block/top"
                  down: "block/top"
                  north: "block/side"
                  south: "block/side"
                  east: "block/side"
                  west: "block/side"
            furniture:
              grand_chest:
                item: "demo:fire_blade"
                placeable_on:
                  floor: true
                  walls: false
                  ceiling: false
                display_transformation:
                  transform: FIXED
                  translation:
                    x: 0.0
                    y: 0.5
                    z: 0.0
                  rotation:
                    x: 0
                    y: 90
                    z: 0
                  auto_update_in_world: true
                storage_rows: 3
                permission: "demo.furniture.chest"
                solid: true
                solid_size:
                  width: 2
                  height: 1
                  depth: 1
            recipes:
              campfire_blade:
                type: CAMPFIRE
                ingredients: ["IRON_INGOT"]
                result: "demo:fire_blade"
                cooking_time: 200
              anvil_fix:
                type: ANVIL_REPAIR
                base: "demo:fire_blade"
                addition: "demo:coal_rod"
                result: "demo:fire_blade"
              brew_potion:
                type: BREWING
                base: "POTION"
                addition: "demo:coal_rod"
                result: "demo:fire_blade"
            loots:
              zombie_bonus:
                type: MOB
                target: ZOMBIE
                drop_only_first: true
                ignore_spawner: true
                worlds: ["world*", "!world_event"]
                biomes: ["plains"]
                drops:
                  - item: "demo:fire_blade"
                    min: 1
                    max: 2
                    chance: 1.0
            overlays:
              - directory: v26
                min_format: 84
                max_format: 104
            """);

        PackLoader.LoadOutcome outcome = new PackLoader(DefaultMaterialCatalog.INSTANCE).loadAll(packs);
        assertTrue(outcome.issues().stream().noneMatch(i -> i.severity() == ValidationIssue.Severity.ERROR),
            "Unexpected load errors: " + outcome.issues());

        var pack = outcome.packs().getFirst();
        // Template excluded from final items, variant inherits properties and overrides name/texture
        assertFalse(pack.items().containsKey(AssetId.parse("demo:base_blade")));
        ItemDefinition fireBlade = pack.items().get(AssetId.parse("demo:fire_blade"));
        assertNotNull(fireBlade);
        assertEquals("Fire Blade", fireBlade.displayName());
        assertEquals(16, fireBlade.components().maxStackSize());
        assertEquals("demo:epic", fireBlade.components().tooltipStyle());
        assertEquals(2.5f, fireBlade.components().useCooldownSeconds());
        assertEquals("demo:blades", fireBlade.components().useCooldownGroup());
        assertEquals(400, fireBlade.components().fuelBurnTicks());
        assertEquals("demo:theme", fireBlade.components().jukeboxSong());
        assertTrue(fireBlade.graphics().oversizedInGui());
        assertFalse(fireBlade.graphics().handAnimationOnSwap());
        assertEquals("item/blade_fire", fireBlade.graphics().textures().get("layer0"));

        // Extended block, furniture, recipes, loots, overlays
        var crate = pack.blocks().get(AssetId.parse("demo:ruby_crate"));
        assertTrue(crate.directional());
        assertEquals(List.of("world*"), crate.enabledWorlds());
        assertEquals(List.of("world_blocked"), crate.disabledWorlds());
        assertEquals("block/top", crate.faceTextures().get("up"));

        var chest = pack.furniture().get(AssetId.parse("demo:grand_chest"));
        assertFalse(chest.placeableOn().walls());
        assertEquals(3, chest.storageRows());
        assertEquals("demo.furniture.chest", chest.permission());
        assertEquals(2, chest.solidWidth());
        assertEquals(90.0, chest.displayTransform().rotY());

        assertEquals(RecipeDefinition.RecipeType.CAMPFIRE, pack.recipes().get(AssetId.parse("demo:campfire_blade")).type());
        assertEquals(RecipeDefinition.RecipeType.ANVIL_REPAIR, pack.recipes().get(AssetId.parse("demo:anvil_fix")).type());
        assertEquals(RecipeDefinition.RecipeType.BREWING, pack.recipes().get(AssetId.parse("demo:brew_potion")).type());
        assertEquals(1, pack.loots().size());
        assertEquals(1, pack.overlays().size());

        // Build ZIP and verify overlays in pack.mcmeta + overlay file + face_textures block model
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            MinecraftPackFormats.resolveConfig("1.21.4", "26.4.1", 0, 0, 0, "26.3", "test"),
            DefaultMaterialCatalog.INSTANCE,
            ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult built = builder.build(packs, null, "b-sprint5-7");
        assertTrue(built.success(), built.validation().formatReport());

        Map<String, byte[]> zipEntries = readZip(built.zipBytes());
        assertTrue(zipEntries.containsKey("v26/assets/demo/textures/item/blade.png"));
        assertTrue(zipEntries.containsKey("assets/demo/models/block/ruby_crate.json"));
        JsonObject mcmeta = JsonParser.parseString(new String(zipEntries.get("pack.mcmeta"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertTrue(mcmeta.has("overlays"));
        assertEquals("v26", mcmeta.getAsJsonObject("overlays").getAsJsonArray("entries").get(0).getAsJsonObject().get("directory").getAsString());
    }

    @Test
    void packLoaderRejectsMissingAndCyclicTemplates(@TempDir Path tempDir) throws IOException {
        Path packs = tempDir.resolve("packs");
        Path packDir = packs.resolve("bad");
        Files.createDirectories(packDir);
        Files.writeString(packDir.resolve("pack.yml"), """
            schema: 1
            namespace: bad
            items:
              missing_child:
                variant_of: "bad:nope"
              cycle_a:
                template: true
                variant_of: "bad:cycle_b"
              cycle_b:
                template: true
                variant_of: "bad:cycle_a"
              cycle_leaf:
                variant_of: "bad:cycle_a"
            """);

        PackLoader.LoadOutcome outcome = new PackLoader(DefaultMaterialCatalog.INSTANCE).loadAll(packs);
        assertTrue(outcome.issues().stream().anyMatch(i ->
            i.severity() == ValidationIssue.Severity.ERROR && i.message().contains("bad:nope")));
        assertTrue(outcome.issues().stream().anyMatch(i ->
            i.severity() == ValidationIssue.Severity.ERROR && i.message().toLowerCase().contains("vòng lặp")));
    }

    @Test
    void modelValidatorEmitsNonFatalWarningWhenMixingAtlases() {
        String modelJson = """
            {
              "parent": "minecraft:item/generated",
              "textures": {
                "layer0": "demo:item/sword",
                "layer1": "demo:gui/overlay"
              }
            }
            """;
        Map<String, byte[]> entries = new HashMap<>();
        entries.put("assets/demo/models/item/mixed.json", modelJson.getBytes(StandardCharsets.UTF_8));
        Set<String> available = Set.of("demo:item/sword", "demo:gui/overlay");

        List<ValidationIssue> issues = ModelValidator.validate(entries, Map.of(), available);
        assertTrue(issues.stream().noneMatch(i -> i.severity() == ValidationIssue.Severity.ERROR));
        assertTrue(issues.stream().anyMatch(i ->
            i.severity() == ValidationIssue.Severity.WARNING && ErrorCodes.W_MULTIPLE_ATLASES.equals(i.code())));
    }

    @Test
    void worldRuleMatcherAndExtendedLootEvaluatorFilterCorrectly() {
        assertTrue(WorldRuleMatcher.isAllowed("world_survival", List.of("world_*"), List.of("world_pvp")));
        assertFalse(WorldRuleMatcher.isAllowed("world_pvp", List.of("world_*"), List.of("world_pvp")));
        assertFalse(WorldRuleMatcher.isAllowed("lobby", List.of("world_*"), List.of()));
        assertTrue(WorldRuleMatcher.matches("world_nether", List.of("world_*", "!world_end")));
        assertFalse(WorldRuleMatcher.matches("world_end", List.of("world_*", "!world_end")));

        LootTableDefinition bossTable = new LootTableDefinition(
            AssetId.parse("demo:boss_drop"),
            LootTableDefinition.TargetType.MOB,
            "SkeletonKing",
            true,
            true,
            List.of("world_*", "!world_test"),
            List.of("plains"),
            List.of(
                new BlockDropSpec("demo:crown", 1, 1, 1.0, false, false),
                new BlockDropSpec("demo:gem", 2, 2, 1.0, false, false)
            ),
            "pack.yml"
        );
        List<BlockLootCalculator.DropRoll> hit = ExtendedLootEvaluator.evaluate(
            List.of(bossTable), LootTableDefinition.TargetType.MOB, "WITHER_SKELETON", "SkeletonKing",
            "world_boss", "minecraft:plains", false, 0, 0.5, new Random(1)
        );
        assertEquals(1, hit.size(), "drop_only_first must stop after first matching drop");
        assertEquals("demo:crown", hit.getFirst().itemRef());

        assertTrue(ExtendedLootEvaluator.evaluate(
            List.of(bossTable), LootTableDefinition.TargetType.MOB, "WITHER_SKELETON", "SkeletonKing",
            "world_boss", "plains", true, 0, 0.5, new Random(1)
        ).isEmpty(), "ignore_spawner must suppress spawner mobs");

        assertTrue(ExtendedLootEvaluator.evaluate(
            List.of(bossTable), LootTableDefinition.TargetType.MOB, "WITHER_SKELETON", "SkeletonKing",
            "world_test", "plains", false, 0, 0.5, new Random(1)
        ).isEmpty(), "negated world rule must exclude world_test");

        assertTrue(ExtendedLootEvaluator.evaluate(
            List.of(bossTable), LootTableDefinition.TargetType.MOB, "WITHER_SKELETON", "SkeletonKing",
            "world_boss", "desert", false, 0, 0.5, new Random(1)
        ).isEmpty(), "biome filter must exclude desert");
    }

    @Test
    void itemsAdderImporterSupportsModernGraphicsTemplatesAndExtendedLoots(@TempDir Path tempDir) throws IOException {
        Path iaRoot = tempDir.resolve("ItemsAdder");
        Path ns = iaRoot.resolve("contents/modern");
        Files.createDirectories(ns.resolve("configs"));
        Files.createDirectories(ns.resolve("resourcepack/assets/modern/textures/item"));
        Files.write(ns.resolve("resourcepack/assets/modern/textures/item/bow.png"), PNG);
        Files.write(ns.resolve("resourcepack/assets/modern/textures/item/bow_pull.png"), PNG);
        Files.write(ns.resolve("resourcepack/assets/modern/textures/item/coin.png"), PNG);

        Files.writeString(ns.resolve("configs/modern.yml"), """
            info:
              namespace: modern
            items:
              bow_tpl:
                template: true
                material: BOW
                name: "Template Bow"
                max_stack_size: 1
                auto_update: true
                graphics:
                  textures:
                    layer0: item/bow.png
              ember_bow:
                variant_of: modern:bow_tpl
                name: "Ember Bow"
                graphics:
                  textures:
                    normal: item/bow.png
                    pulling_0: item/bow_pull.png
              gold_coin:
                material: GOLD_NUGGET
                name: "Gold Coin"
                fuel: 200
                graphics:
                  texture: item/coin.png
            loots:
              blocks:
                nether_quartz:
                  type: NETHER_QUARTZ_ORE
                  items:
                    coin_drop:
                      item: modern:gold_coin
                      min_amount: 1
                      max_amount: 2
                      chance: 50
              mobs:
                zombie_coin:
                  type: ZOMBIE
                  ignore_spawner: true
                  items:
                    coin_drop:
                      item: modern:gold_coin
                      amount: 1
                      chance: 100
              fishing:
                pond_coin:
                  items:
                    coin_drop:
                      item: modern:gold_coin
                      amount: 1
                      chance: 100
            """);

        Path outPacks = tempDir.resolve("out/packs");
        ItemsAdderImporter.ImportReport report = ItemsAdderImporter.importAll(iaRoot, outPacks);
        assertTrue(report.convertedCounts().getOrDefault("items", 0) >= 2);
        assertTrue(Files.isRegularFile(outPacks.resolve("modern/pack.yml")));

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            MinecraftPackFormats.resolveConfig("1.21.4", "26.4.1", 0, 0, 0, "26.3", "test"),
            DefaultMaterialCatalog.INSTANCE,
            ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult built = builder.build(outPacks, null, "ia-modern");
        assertTrue(built.success(), built.validation().formatReport());

        PackLoader.LoadOutcome loaded = new PackLoader(DefaultMaterialCatalog.INSTANCE).loadAll(outPacks);
        var pack = loaded.packs().getFirst();
        assertTrue(pack.loots().size() >= 3, "Expected vanilla block, mob, and fishing loots; got " + pack.loots().keySet());
        assertTrue(pack.items().containsKey(AssetId.parse("modern:ember_bow")));
        assertTrue(pack.items().containsKey(AssetId.parse("modern:gold_coin")));
        assertEquals(200, pack.items().get(AssetId.parse("modern:gold_coin")).components().fuelBurnTicks());
    }

    private static ItemDefinition simpleGraphicsItem(String id, String material, Map<String, String> stateTextures) {
        return new ItemDefinition(
            AssetId.parse(id), material, id, List.of(),
            null, null, 0, 0, false, false, false, null,
            Map.of(), List.of(), null, null, List.of(), null, "pack.yml",
            new ItemGraphicsSpec(null, null, Map.of(), Map.of(), stateTextures, false, null),
            new ItemComponentsSpec(null, null, null, null, null, null, null)
        );
    }

    private static Map<String, byte[]> readZip(byte[] zipBytes) throws IOException {
        Map<String, byte[]> map = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                map.put(e.getName(), zis.readAllBytes());
            }
        }
        return map;
    }
}
