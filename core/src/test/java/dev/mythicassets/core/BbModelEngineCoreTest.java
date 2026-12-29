package dev.mythicassets.core;

import dev.mythicassets.core.author.UpgradeReadinessAnalyzer;
import dev.mythicassets.core.bbmodel.BbAnimationEvaluator;
import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.storage.BuildDiffCalculator;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class BbModelEngineCoreTest {

    private static final Path AUTOMATON_FIXTURE = Path.of("..", "fixtures", "showcase_packs", "standalone_automaton");

    @Test
    void parsesValidBbModelWithUnsupportedWarningsAndRejectsInvalidInputs(@TempDir Path tmp) throws IOException {
        Path pngPath = AUTOMATON_FIXTURE.resolve("textures/item/automaton_core.png");
        if (!Files.isRegularFile(pngPath)) {
            pngPath = Path.of("fixtures/showcase_packs/standalone_automaton/textures/item/automaton_core.png");
        }
        String b64 = "data:image/png;base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(pngPath));

        String json = """
            {
              "name": "test_bot",
              "resolution": { "width": 32, "height": 32 },
              "elements": [
                {
                  "uuid": "c1", "name": "torso", "type": "cube",
                  "from": [-4, 0, -4], "to": [4, 8, 4], "origin": [0, 4, 0],
                  "faces": { "north": { "uv": [0, 0, 16, 16], "texture": 0 } }
                },
                { "uuid": "m1", "name": "wing_mesh", "type": "mesh" }
              ],
              "outliner": [
                {
                  "uuid": "b1", "name": "body", "origin": [0, 4, 0], "rotation": [0, 0, 0],
                  "children": [
                    "c1",
                    { "uuid": "b2", "name": "body", "origin": [0, 8, 0], "rotation": [0, 0, 0], "children": ["c1"] }
                  ]
                }
              ],
              "textures": [
                { "name": "base.png", "source": "%s" },
                { "name": "ext.png", "relative_path": "textures/ext.png" }
              ],
              "animations": [
                {
                  "name": "molang_test", "loop": "loop", "length": 1.0,
                  "animators": {
                    "b1": {
                      "keyframes": [
                        { "time": 0.0, "channel": "rotation", "interpolation": "linear", "data_points": [ { "x": "math.sin(q.anim_time)", "y": 15, "z": 0 } ] }
                      ]
                    }
                  }
                }
              ]
            }
            """.formatted(b64);

        Files.createDirectories(tmp.resolve("textures"));
        Files.write(tmp.resolve("textures/ext.png"), Files.readAllBytes(pngPath));

        BbModelParser.ParseResult ok = BbModelParser.parse(json, tmp, "test_bot.bbmodel");
        assertTrue(ok.isOk(), () -> "Expected ok, got: " + ok.errors());
        BbModelDocument doc = ok.document();
        assertEquals("test_bot", doc.name());
        assertEquals(32, doc.resolution().width());
        assertEquals(2, doc.textures().size());
        assertTrue(doc.unsupportedFeatures().stream().anyMatch(w -> w.contains("mesh")));
        assertTrue(doc.unsupportedFeatures().stream().anyMatch(w -> w.contains("Molang")));

        // Error cases
        assertFalse(BbModelParser.parse("", tmp, "empty.bbmodel").isOk());
        assertFalse(BbModelParser.parse("[]", tmp, "arr.bbmodel").isOk());
        assertFalse(BbModelParser.parse("{bad", tmp, "bad.bbmodel").isOk());
        assertFalse(BbModelParser.parse("{\"elements\":[{\"type\":\"mesh\"}]}", tmp, "nocube.bbmodel").isOk());
        assertFalse(BbModelParser.parse("{\"resolution\":{\"width\":0,\"height\":16},\"elements\":[{\"uuid\":\"c\",\"from\":[0,0,0],\"to\":[1,1,1]}]}", tmp, "badres.bbmodel").isOk());
        assertFalse(BbModelParser.parse("{\"elements\":[{\"uuid\":\"c\",\"from\":[0,0,0],\"to\":[1,1,1]}],\"textures\":[{\"source\":\"data:image/png;base64,!!!\"}]}", tmp, "badb64.bbmodel").isOk());
        assertFalse(BbModelParser.parse("{\"elements\":[{\"uuid\":\"c\",\"from\":[0,0,0],\"to\":[1,1,1]}],\"textures\":[{\"relative_path\":\"../escape.png\"}]}", tmp, "trav.bbmodel").isOk());
        assertFalse(BbModelParser.parse("{\"elements\":[{\"uuid\":\"c\",\"from\":[0,0,0],\"to\":[1,1,1]}],\"textures\":[{\"relative_path\":\"textures/missing.png\"}]}", tmp, "miss.bbmodel").isOk());

        // Compile determinism + duplicate bone slugging
        AssetId modelId = AssetId.parse("test:bot");
        BbModelCompiler.CompileOutput c1 = BbModelCompiler.compile(modelId, doc, 1.0);
        BbModelCompiler.CompileOutput c2 = BbModelCompiler.compile(modelId, doc, 1.0);
        assertEquals(c1.files().keySet(), c2.files().keySet());
        for (String key : c1.files().keySet()) {
            assertArrayEquals(c1.files().get(key), c2.files().get(key));
        }
        assertTrue(c1.files().containsKey("assets/test/textures/bb/bot/tex_0.png"));
        assertTrue(c1.files().containsKey("assets/test/models/bb/bot/body.json"));
        assertTrue(c1.files().containsKey("assets/test/items/bb/bot/body.json"));
        assertTrue(c1.files().containsKey("assets/test/models/bb/bot/body_2.json"));
    }

    @Test
    void animationEvaluatorSupportsLoopSeamHoldOnceAndHierarchicalAnchors() {
        Path fixture = resolveAutomatonFixture();
        String bbJson;
        try {
            bbJson = Files.readString(fixture.resolve("models/bb/guardian_golem.bbmodel"), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
        BbModelParser.ParseResult parsed = BbModelParser.parse(bbJson, fixture, "models/bb/guardian_golem.bbmodel");
        assertTrue(parsed.isOk());
        BbModelDocument doc = parsed.document();

        // Loop seam continuity: t = 0.0 and t = 2.0 match exactly
        Map<String, BbAnimationEvaluator.BonePose> t0 = BbAnimationEvaluator.evaluatePose(doc, "idle", 0.0);
        Map<String, BbAnimationEvaluator.BonePose> tEnd = BbAnimationEvaluator.evaluatePose(doc, "idle", 2.0);
        assertArrayEquals(t0.get("body").translationBlocks(), tEnd.get("body").translationBlocks(), 1e-6);
        assertArrayEquals(t0.get("head").rotationDegrees(), tEnd.get("head").rotationDegrees(), 1e-6);

        // Mid-loop displacement via catmullrom & linear
        Map<String, BbAnimationEvaluator.BonePose> tMid = BbAnimationEvaluator.evaluatePose(doc, "idle", 1.0);
        assertTrue(tMid.get("body").translationBlocks()[1] > t0.get("body").translationBlocks()[1]);

        // HOLD clamps at end pose
        Map<String, BbAnimationEvaluator.BonePose> holdEnd = BbAnimationEvaluator.evaluatePose(doc, "open", 0.5);
        Map<String, BbAnimationEvaluator.BonePose> holdAfter = BbAnimationEvaluator.evaluatePose(doc, "open", 5.0);
        assertArrayEquals(holdEnd.get("head").rotationDegrees(), holdAfter.get("head").rotationDegrees(), 1e-6);
        assertEquals(-45.0, holdAfter.get("head").rotationDegrees()[0], 1e-6);

        // ONCE returns to rest pose after length
        Map<String, BbAnimationEvaluator.BonePose> oncePeak = BbAnimationEvaluator.evaluatePose(doc, "attack", 0.3);
        Map<String, BbAnimationEvaluator.BonePose> onceAfter = BbAnimationEvaluator.evaluatePose(doc, "attack", 2.0);
        assertEquals(-95.0, oncePeak.get("arm_right").rotationDegrees()[0], 1e-6);
        assertEquals(0.0, onceAfter.get("arm_right").rotationDegrees()[0], 1e-6);

        // Hierarchical anchor evaluation
        Map<String, String> anchors = Map.of("hand", "arm_right", "eyes", "head");
        assertTrue(BbAnimationEvaluator.evaluateAnchor(doc, anchors, "eyes", "idle", 1.0).isPresent());
        assertTrue(BbAnimationEvaluator.evaluateAnchor(doc, anchors, "missing", "idle", 0.0).isEmpty());
        assertTrue(BbAnimationEvaluator.evaluatePose(null, "idle", 0.0).isEmpty());
    }

    @Test
    void standaloneAutomatonShowcasePackBuildsDeterministicallyAndReviewsCleanly(@TempDir Path tmp) throws IOException {
        Path packsDir = tmp.resolve("packs");
        copyDir(resolveAutomatonFixture(), packsDir.resolve("standalone_automaton"));

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.verifiedRange("1.21.4-26.4.1", MinecraftPackFormats.FORMAT_1_21_4, MinecraftPackFormats.FORMAT_26_4),
            DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult r1 = builder.build(packsDir, tmp.resolve("imports"), "b-auto-1");
        DeterministicPackBuilder.BuildResult r2 = builder.build(packsDir, tmp.resolve("imports"), "b-auto-1");
        assertTrue(r1.success(), () -> "Build failed: " + r1.validation().formatReport());
        assertEquals(r1.manifest().zipSha256(), r2.manifest().zipSha256());
        assertTrue(r1.snapshot().models().containsKey("standalone_automaton:guardian_golem"));

        BuildStore store = new BuildStore(tmp.resolve("builds"));
        BuildStore.StoredBuild b1 = store.saveStaged("b-auto-1", r1);
        BuildDiffCalculator.BuildDiff diff = BuildDiffCalculator.diff(null, b1);
        assertEquals(List.of("standalone_automaton:guardian_golem"), diff.sectionDiffs().get("models").added());

        UpgradeReadinessAnalyzer.UpgradeReadinessReport review = UpgradeReadinessAnalyzer.analyze(diff, b1.snapshot(), null, null);
        assertFalse(review.hasBlockers(), () -> review.formatSummary());
        assertTrue(review.ready().stream().anyMatch(s -> s.contains("model")));

        // Verify missing model file emits E_BBMODEL_INVALID
        Path badPack = tmp.resolve("bad_packs/broken_bb");
        Files.createDirectories(badPack);
        Files.writeString(badPack.resolve("pack.yml"), """
            schema: 1
            namespace: broken_bb
            models:
              ghost:
                file: models/bb/missing.bbmodel
                renderer: STANDALONE
            """);
        DeterministicPackBuilder.BuildResult bad = builder.build(tmp.resolve("bad_packs"), null, "b-bad");
        assertFalse(bad.success());
        assertTrue(bad.validation().errors().stream().anyMatch(i -> ErrorCodes.E_BBMODEL_INVALID.equals(i.code())));

        // Verify BbModelDefinition validation helpers
        BbModelDefinition def = r1.snapshot().models().get("standalone_automaton:guardian_golem");
        assertNotNull(def);
        assertTrue(def.hasAnimation("IDLE"));
        assertFalse(def.hasAnimation("nonexistent"));
        assertFalse(def.hasAnimation(" "));
        assertEquals(BbModelDefinition.RendererMode.STANDALONE, def.renderer());
        assertEquals(BbModelDefinition.RendererMode.AUTO, BbModelDefinition.RendererMode.parse(null));
        assertEquals(BbModelDefinition.RendererMode.BETTERMODEL, BbModelDefinition.RendererMode.parse("bettermodel"));
        BbModelDefinition fallbackDef = new BbModelDefinition(
            AssetId.parse("test:fallback"), "a.bbmodel", null, -1.0, null, null, null, null, null
        );
        assertEquals(1.0, fallbackDef.scale());
        assertEquals("idle", fallbackDef.defaultAnimation());
        assertTrue(fallbackDef.anchors().isEmpty());
        assertEquals(List.of(), fallbackDef.boneNames());
        assertEquals(List.of(), fallbackDef.animationNames());

        // Loose outliner cube, non-cube/unknown texture source, and zero-length animation edge cases
        String minimalJson = """
            {
              "name": "",
              "elements": [
                { "name": "box", "from": [0, 0, 0], "to": [1, 1, 1], "faces": { "north": { "uv": [0, 0, 8, 8], "texture": 9 } } },
                "not-an-object"
              ],
              "outliner": [
                "not-matching-uuid"
              ],
              "textures": [
                { "name": "empty" },
                { "name": "unknown_src", "source": "ftp://example.com/a.png" },
                { "name": "ext_no_dir", "relative_path": "textures/x.png" }
              ],
              "animations": [
                { "name": "zero_len", "loop": "once", "length": 0.0, "animators": { "missing": { "keyframes": [] } } }
              ]
            }
            """;
        BbModelParser.ParseResult minRes = BbModelParser.parse(minimalJson, null, "min.bbmodel");
        assertTrue(minRes.isOk());
        assertEquals("model", minRes.document().name());
        assertTrue(minRes.document().unsupportedFeatures().size() >= 2);
        BbModelCompiler.CompileOutput minComp = BbModelCompiler.compile(AssetId.parse("test:min"), minRes.document(), 0.0);
        assertFalse(minComp.files().isEmpty());
        assertFalse(BbAnimationEvaluator.evaluatePose(minRes.document(), "ZERO_LEN", 0.0).isEmpty());
        assertTrue(BbAnimationEvaluator.evaluatePose(minRes.document(), "unknown_anim", -5.0).containsKey("root"));
        assertTrue(BbAnimationEvaluator.evaluateAnchor(null, null, null, null, 0.0).isEmpty());
        assertTrue(BbAnimationEvaluator.evaluateAnchor(minRes.document(), Map.of("a", "no_bone"), "a", "zero_len", 0.0).isEmpty());

        // BbModelDocument defensive defaults
        BbModelDocument emptyDoc = new BbModelDocument(null, null, null, null, null, null, null);
        assertEquals("model", emptyDoc.name());
        assertEquals(16, emptyDoc.resolution().width());
        assertTrue(emptyDoc.allBoneNames().isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(
            IllegalArgumentException.class, () -> new BbModelDocument.BbResolution(0, 16)
        );
        org.junit.jupiter.api.Assertions.assertThrows(
            IllegalArgumentException.class, () -> new BbModelDefinition(AssetId.parse("t:x"), " ", null, 1.0, null, null, null, null, null)
        );
        BbModelDocument.BbCube cube = new BbModelDocument.BbCube("u", "", null, null, null, null, null);
        assertEquals("cube", cube.name());
        assertEquals(3, cube.from().length);
        assertEquals(3, cube.to().length);
        assertEquals(3, cube.origin().length);
        assertEquals(3, cube.rotation().length);
        BbModelDocument.BbKeyframe kf = new BbModelDocument.BbKeyframe(0.0, null, null, null);
        assertEquals("rotation", kf.channel());
        assertEquals("linear", kf.interpolation());
        assertEquals(3, kf.value().length);
        BbModelDocument.BbTexture tex = new BbModelDocument.BbTexture(0, "", null, null);
        assertEquals("tex_0", tex.name());
        assertEquals(0, tex.pngBytes().length);
    }

    private static Path resolveAutomatonFixture() {
        if (Files.isDirectory(AUTOMATON_FIXTURE)) {
            return AUTOMATON_FIXTURE;
        }
        return Path.of("fixtures/showcase_packs/standalone_automaton");
    }

    private static void copyDir(Path src, Path dst) throws IOException {
        try (var stream = Files.walk(src)) {
            for (Path p : stream.toList()) {
                Path target = dst.resolve(src.relativize(p));
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target);
                }
            }
        }
    }
}
