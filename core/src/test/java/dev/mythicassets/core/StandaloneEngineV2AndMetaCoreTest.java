package dev.mythicassets.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.author.UpgradeReadinessAnalyzer;
import dev.mythicassets.core.bbmodel.BbAnimationEvaluator;
import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.bbmodel.PropStateMachine;
import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.EntityDefinition;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.PackMeta;
import dev.mythicassets.core.model.ValidationIssue;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class StandaloneEngineV2AndMetaCoreTest {

    @Test
    void packMetaNormalizationAndSummary() {
        assertTrue(PackMeta.EMPTY.isEmpty());
        assertEquals("none", PackMeta.EMPTY.formatDependencySummary());

        PackMeta standalone = new PackMeta("Author", "MIT", "2.0.0", List.of(), true, "keep data", BbModelDefinition.RendererMode.STANDALONE);
        assertFalse(standalone.isEmpty());
        assertEquals("standalone (standalone)", standalone.formatDependencySummary());

        PackMeta withDeps = new PackMeta("Author", "MIT", "2.0.0", List.of("BetterModel", "MythicMobs"), false, "", null);
        assertEquals("BetterModel, MythicMobs", withDeps.formatDependencySummary());
        assertEquals(BbModelDefinition.RendererMode.AUTO, withDeps.defaultRenderer());
    }

    @Test
    void entityDefinitionNormalizationAndRoleParsing() {
        assertEquals(EntityDefinition.EntityRole.DECORATIVE, EntityDefinition.EntityRole.parse(null));
        assertEquals(EntityDefinition.EntityRole.NPC, EntityDefinition.EntityRole.parse(" npc "));
        assertEquals(EntityDefinition.EntityRole.DISGUISE, EntityDefinition.EntityRole.parse("disguise"));

        EntityDefinition def = new EntityDefinition(
            AssetId.parse("demo:gate"), null, " ", " ", " ",
            -1.0, 99.0, 0.0, "", " ", "", " ", null, null, false, true, -5.0, null
        );
        assertEquals(EntityDefinition.EntityRole.DECORATIVE, def.role());
        assertEquals("gate", def.displayName());
        assertNull(def.modelId());
        assertEquals(0.8, def.hitboxWidth());
        assertEquals(16.0, def.hitboxHeight());
        assertEquals(4.0, def.interactionRadius());
        assertEquals("idle", def.defaultAnimation());
        assertEquals(32.0, def.lodDistance());
    }

    @Test
    void bbModelCompilerEmitsClampedDominantAxisRotation() {
        BbModelDocument.BbCube cubeX = new BbModelDocument.BbCube(
            "c1", "rotX", new double[]{0, 0, 0}, new double[]{4, 4, 4},
            new double[]{2, 2, 2}, new double[]{60, 10, -5}, Map.of()
        );
        BbModelDocument.BbCube cubeY = new BbModelDocument.BbCube(
            "c2", "rotY", new double[]{0, 0, 0}, new double[]{4, 4, 4},
            new double[]{2, 2, 2}, new double[]{5, -60, 5}, Map.of()
        );
        BbModelDocument.BbCube cubeZ = new BbModelDocument.BbCube(
            "c3", "rotZ", new double[]{0, 0, 0}, new double[]{4, 4, 4},
            new double[]{2, 2, 2}, new double[]{0, 0, 22.5}, Map.of()
        );
        BbModelDocument.BbCube cubeFlat = new BbModelDocument.BbCube(
            "c4", "flat", new double[]{0, 0, 0}, new double[]{4, 4, 4},
            new double[]{0, 0, 0}, new double[]{0, 0, 0}, Map.of()
        );
        BbModelDocument.BbBone bone = new BbModelDocument.BbBone(
            "b1", "body", new double[]{0, 0, 0}, new double[]{0, 0, 0},
            List.of("c1", "c2", "c3", "c4"), List.of()
        );
        BbModelDocument doc = new BbModelDocument(
            "rot_test", new BbModelDocument.BbResolution(16, 16),
            Map.of("c1", cubeX, "c2", cubeY, "c3", cubeZ, "c4", cubeFlat),
            List.of(bone), List.of(), Map.of(), List.of()
        );

        BbModelCompiler.CompileOutput out = BbModelCompiler.compile(AssetId.parse("demo:rot"), doc, 1.0);
        String modelJson = new String(out.files().get("assets/demo/models/bb/rot/body.json"), StandardCharsets.UTF_8);
        JsonObject root = JsonParser.parseString(modelJson).getAsJsonObject();
        var elements = root.getAsJsonArray("elements");
        assertEquals("x", elements.get(0).getAsJsonObject().getAsJsonObject("rotation").get("axis").getAsString());
        assertEquals(45.0, elements.get(0).getAsJsonObject().getAsJsonObject("rotation").get("angle").getAsDouble());
        assertEquals("y", elements.get(1).getAsJsonObject().getAsJsonObject("rotation").get("axis").getAsString());
        assertEquals(-45.0, elements.get(1).getAsJsonObject().getAsJsonObject("rotation").get("angle").getAsDouble());
        assertEquals("z", elements.get(2).getAsJsonObject().getAsJsonObject("rotation").get("axis").getAsString());
        assertEquals(22.5, elements.get(2).getAsJsonObject().getAsJsonObject("rotation").get("angle").getAsDouble());
        assertFalse(elements.get(3).getAsJsonObject().has("rotation"));
    }

    @Test
    void bbParserAndEvaluatorSupportVisibilityAndEmissiveChannels() {
        String json = """
            {
              "name": "vis_test",
              "resolution": {"width": 16, "height": 16},
              "elements": [
                {"uuid": "c1", "name": "core", "from": [0,0,0], "to": [4,4,4], "faces": {}}
              ],
              "outliner": [
                {"uuid": "b1", "name": "core_bone", "origin": [0,0,0], "rotation": [0,0,0], "children": ["c1"]}
              ],
              "animations": [
                {
                  "name": "blink",
                  "loop": "hold",
                  "length": 1.0,
                  "animators": {
                    "b1": {
                      "name": "core_bone",
                      "keyframes": [
                        {"channel": "visibility", "time": 0.0, "interpolation": "step", "data_points": [{"x": 1, "y": 1, "z": 1}]},
                        {"channel": "visibility", "time": 0.5, "interpolation": "step", "data_points": [{"x": 0, "y": 0, "z": 0}]},
                        {"channel": "emissive", "time": 0.0, "interpolation": "step", "data_points": [{"x": 0, "y": 0, "z": 0}]},
                        {"channel": "emissive", "time": 0.5, "interpolation": "step", "data_points": [{"x": 1, "y": 1, "z": 1}]}
                      ]
                    }
                  }
                }
              ]
            }
            """;
        BbModelParser.ParseResult parsed = BbModelParser.parse(json, null, "vis.bbmodel");
        assertTrue(parsed.isOk());

        var t0 = BbAnimationEvaluator.evaluatePose(parsed.document(), "blink", 0.0).get("core_bone");
        assertTrue(t0.visible());
        assertFalse(t0.emissive());

        var t1 = BbAnimationEvaluator.evaluatePose(parsed.document(), "blink", 0.6).get("core_bone");
        assertFalse(t1.visible());
        assertTrue(t1.emissive());

        // Legacy 4-arg constructor defaults
        BbAnimationEvaluator.BonePose legacy = new BbAnimationEvaluator.BonePose("b", new double[3], new double[3], new double[]{1, 1, 1});
        assertTrue(legacy.visible());
        assertFalse(legacy.emissive());
    }

    @Test
    void propStateMachineHandlesOpenHoldCloseCycleAndAutoClose() {
        PropStateMachine manual = PropStateMachine.defaultGate();
        assertEquals(PropStateMachine.PropState.CLOSED, manual.state());
        assertEquals("idle", manual.currentAnimation());

        assertEquals(PropStateMachine.PropState.OPENING, manual.toggle(0L));
        assertEquals("open", manual.currentAnimation());
        assertEquals(PropStateMachine.PropState.OPENING, manual.tick(300L));
        assertEquals(PropStateMachine.PropState.OPEN, manual.tick(700L));
        assertEquals("open_hold", manual.currentAnimation());

        assertEquals(PropStateMachine.PropState.CLOSING, manual.toggle(1000L));
        assertEquals("close", manual.currentAnimation());
        assertEquals(PropStateMachine.PropState.CLOSED, manual.tick(1700L));

        // Auto-close and zero-duration branch coverage
        PropStateMachine auto = new PropStateMachine(0L, 0L, 500L, "c", "o", "h", "cl");
        assertEquals(PropStateMachine.PropState.OPEN, auto.toggle(0L));
        assertEquals(PropStateMachine.PropState.OPEN, auto.tick(200L));
        assertEquals(PropStateMachine.PropState.CLOSED, auto.tick(600L));
    }

    @Test
    void packLoaderParsesMetaAndEntitiesAndInheritsRenderer(@TempDir Path tmp) throws IOException {
        Path pack = tmp.resolve("demo");
        Files.createDirectories(pack.resolve("models/bb"));
        Files.writeString(pack.resolve("models/bb/cube.bbmodel"), """
            {"name":"cube","resolution":{"width":16,"height":16},"elements":[{"uuid":"c1","name":"c","from":[0,0,0],"to":[4,4,4],"faces":{}}],"outliner":["c1"],"animations":[{"name":"idle","loop":"loop","length":1.0,"animators":{}}]}
            """);
        Files.writeString(pack.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            meta:
              author: "Tester"
              license: "MIT"
              version: "2.0.0"
              standalone_ready: true
              renderer: STANDALONE
              uninstall_notes: "Safe"
            models:
              cube:
                file: models/bb/cube.bbmodel
            entities:
              greeter:
                role: NPC
                display_name: "Greeter"
                model: demo:cube
                equipment:
                  hand: demo:sword
                greeting_message: "Hi!"
                quest_hook_id: "q1"
            """);
        PackLoader.LoadOutcome out = new PackLoader(m -> true).loadAll(tmp);
        assertTrue(out.issues().stream().noneMatch(i -> i.severity() == ValidationIssue.Severity.ERROR),
            () -> out.issues().toString());
        var pd = out.packs().get(0);
        assertEquals("Tester", pd.meta().author());
        assertTrue(pd.meta().standaloneReady());
        assertEquals(BbModelDefinition.RendererMode.STANDALONE, pd.models().get(AssetId.parse("demo:cube")).renderer());
        assertEquals(EntityDefinition.EntityRole.NPC, pd.entities().get(AssetId.parse("demo:greeter")).role());

        // Invalid meta & entity role branches
        Path bad = tmp.resolve("bad");
        Files.createDirectories(bad);
        Files.writeString(bad.resolve("pack.yml"), """
            schema: 1
            namespace: bad
            meta:
              renderer: INVALID
            entities:
              oops:
                role: UNKNOWN
            """);
        PackLoader.LoadOutcome badOut = new PackLoader(m -> true).loadAll(tmp);
        assertTrue(badOut.issues().stream().anyMatch(i -> i.fieldPath().equals("meta.renderer")));
        assertTrue(badOut.issues().stream().anyMatch(i -> i.fieldPath().equals("entities.oops.role")));
    }

    @Test
    void itemsAdderImporterReportClassifiesAllFourStatuses() {
        var report = new ItemsAdderImporter.ImportReport(
            false,
            Map.of("items", 2, "blocks", 0),
            List.of(new ItemsAdderImporter.UnsupportedField("a.yml", "items.x.script", "unsupported")),
            List.of(),
            Map.of("demo", "schema: 1"),
            List.of("textures/missing.png"),
            List.of("demo"),
            Map.of(),
            List.of()
        );
        var counts = report.classificationCounts();
        assertEquals(1L, counts.get(ItemsAdderImporter.AssetClassification.USABLE));
        assertEquals(1L, counts.get(ItemsAdderImporter.AssetClassification.NEEDS_ALIGNMENT));
        assertEquals(1L, counts.get(ItemsAdderImporter.AssetClassification.NEEDS_SOURCE));
        assertEquals(1L, counts.get(ItemsAdderImporter.AssetClassification.BLOCKED));
        assertTrue(report.formatSummary().contains("Classification: USABLE=1, NEEDS_ALIGNMENT=1, NEEDS_SOURCE=1, BLOCKED=1"));
    }

    @Test
    void upgradeReadinessDetectsPartialReleaseCoupling() {
        AssetRegistrySnapshot oldSnap = AssetRegistrySnapshot.empty();
        ItemDefinition sword = new ItemDefinition(
            AssetId.parse("demo:sword"), "IRON_SWORD", "Sword", List.of(), null, null, null, null, false, false, false,
            null, Map.of(), List.of(), null, null, List.of(), "test", "pack.yml"
        );
        CosmeticDefinition cos = new CosmeticDefinition(
            AssetId.parse("demo:skin"), "Skin", CosmeticDefinition.CosmeticSlot.WEAPON_SKIN,
            AssetId.parse("demo:sword"), "hint", true, List.of(), false, "pack.yml"
        );
        BbModelDefinition model = new BbModelDefinition(
            AssetId.parse("demo:golem"), "models/bb/g.bbmodel", BbModelDefinition.RendererMode.STANDALONE,
            1.0, Map.of(), "idle", List.of("body"), List.of("idle"), List.of()
        );
        EntityDefinition ent = new EntityDefinition(
            AssetId.parse("demo:ent"), EntityDefinition.EntityRole.DECORATIVE, "Ent", "demo:golem",
            "ARMOR_STAND", 1.0, 2.0, 3.0, "idle", null, null, null, Map.of(), List.of(), false, true, 32.0, "pack.yml"
        );
        EffectDefinition fx = new EffectDefinition(
            AssetId.parse("demo:fx"), EffectDefinition.EffectType.RING, "DUST", "#FFFFFF",
            2.0, 4.0, 0.1, 1.0, 10, 12, null, 1f, 1f, null, EffectDefinition.EffectAudience.ALL, 32.0,
            EffectDefinition.ReducedEffectSpec.DEFAULT, "pack.yml"
        );
        dev.mythicassets.core.model.BossDefinition boss = new dev.mythicassets.core.model.BossDefinition(
            AssetId.parse("demo:boss"), "Boss", null, null, "ZOMBIE", false, false, null,
            List.of(new dev.mythicassets.core.model.BossDefinition.TelegraphAttackSpec(
                "slam", dev.mythicassets.core.model.BossDefinition.TelegraphShape.CIRCLE, 3.0, 90.0, 2.0, 20, 5.0,
                "demo:fx", null, null, null
            )),
            List.of(), dev.mythicassets.core.model.BossDefinition.RewardSpec.EMPTY, "pack.yml"
        );
        AssetRegistrySnapshot newSnap = new AssetRegistrySnapshot(
            null, Map.of("demo:sword", sword), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of("demo:fx", fx), Map.of("demo:boss", boss), Map.of(),
            Map.of("demo:skin", cos), Map.of(), Map.of(), Map.of("demo:golem", model),
            Map.of("demo:ent", ent), Map.of("demo", new PackMeta("A", "MIT", "2.0.0", List.of(), true, "", BbModelDefinition.RendererMode.STANDALONE))
        );

        assertTrue(UpgradeReadinessAnalyzer.checkPartialReleaseCoupling(oldSnap, newSnap, Set.of()).isEmpty());
        List<String> warnings = UpgradeReadinessAnalyzer.checkPartialReleaseCoupling(
            oldSnap, newSnap, Set.of("cosmetics", "entities", "bosses")
        );
        assertEquals(3, warnings.size());
        assertTrue(UpgradeReadinessAnalyzer.checkPartialReleaseCoupling(
            oldSnap, newSnap, Set.of("cosmetics", "items", "entities", "models", "bosses", "effects")
        ).isEmpty());

        var report = UpgradeReadinessAnalyzer.analyze(null, newSnap, null, null);
        assertTrue(report.ready().stream().anyMatch(s -> s.contains("sẵn sàng chạy độc lập")));
    }
}
