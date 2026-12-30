package dev.mythicassets.core;

import dev.mythicassets.core.bbmodel.BbAnimationEvaluator;
import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.model.AssetId;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v2.1 core verification tests covering E11 (3-level bone hierarchy, clamping warnings,
 * animation priority ranking, shortest-path angular interpolation, and pose blending).
 */
@Tag("contract")
class V21ModelAndEntityCoreTest {

    @Test
    void e11CompilerReportsClampingAndMultiAxisWarnings() {
        String json = """
            {
              "name": "clamp_bot",
              "resolution": {"width": 16, "height": 16},
              "elements": [
                {
                  "uuid": "c1", "name": "huge_rotated",
                  "from": [-30, 0, 0], "to": [40, 8, 8],
                  "origin": [0, 0, 0], "rotation": [75, 25, 0],
                  "faces": {}
                }
              ],
              "outliner": [
                {"uuid": "b1", "name": "arm", "origin": [0, 0, 0], "rotation": [0, 0, 0], "children": ["c1"]}
              ],
              "animations": []
            }
            """;
        BbModelDocument doc = BbModelParser.parse(json, null, "clamp_bot.bbmodel").document();
        BbModelCompiler.CompileOutput out = BbModelCompiler.compile(AssetId.parse("demo:clamp_bot"), doc);
        assertFalse(out.warnings().isEmpty());
        assertTrue(out.warnings().stream().anyMatch(w -> w.contains("multiple axes")));
        assertTrue(out.warnings().stream().anyMatch(w -> w.contains("clamped to 45.0")));
        assertTrue(out.warnings().stream().anyMatch(w -> w.contains("limit [-16, 32]")));
    }

    @Test
    void e11ThreeLevelHierarchyPrioritiesAndShortestPathBlend() {
        String json = """
            {
              "name": "hier3",
              "resolution": {"width": 16, "height": 16},
              "elements": [{"uuid": "c1", "name": "tip", "from": [0,0,0], "to": [2,2,2], "faces": {}}],
              "outliner": [
                {
                  "uuid": "b1", "name": "root", "origin": [0, 0, 0], "rotation": [0, 90, 0],
                  "children": [
                    {
                      "uuid": "b2", "name": "mid", "origin": [0, 16, 0], "rotation": [0, 0, 0],
                      "children": [
                        {"uuid": "b3", "name": "leaf", "origin": [0, 32, 0], "rotation": [0, 0, 0], "children": ["c1"]}
                      ]
                    }
                  ]
                }
              ],
              "animations": []
            }
            """;
        var parsed = BbModelParser.parse(json, null, "hier3.bbmodel");
        assertTrue(parsed.isOk());
        Map<String, BbAnimationEvaluator.BonePose> poses = BbAnimationEvaluator.evaluatePose(parsed.document(), null, 0.0);
        assertTrue(poses.containsKey("root"));
        assertTrue(poses.containsKey("mid"));
        assertTrue(poses.containsKey("leaf"));
        assertEquals(90.0, poses.get("leaf").rotationDegrees()[1], 1e-6);

        // Priority ordering
        assertTrue(BbAnimationEvaluator.AnimationPriority.DEATH.canOverride(BbAnimationEvaluator.AnimationPriority.HIT));
        assertTrue(BbAnimationEvaluator.AnimationPriority.HIT.canOverride(BbAnimationEvaluator.AnimationPriority.ACTION));
        assertFalse(BbAnimationEvaluator.AnimationPriority.WALK.canOverride(BbAnimationEvaluator.AnimationPriority.HIT));

        // Shortest-path angle lerp: 350° -> 10° at 0.5 goes through 360° (0°), NOT 180°!
        double mid = BbAnimationEvaluator.lerpAngleDegrees(350.0, 10.0, 0.5) % 360.0;
        if (mid < 0) mid += 360.0;
        assertEquals(0.0, mid == 360.0 ? 0.0 : mid, 1e-6);

        // Pose blend
        Map<String, BbAnimationEvaluator.BonePose> from = Map.of(
            "arm", new BbAnimationEvaluator.BonePose("arm", new double[] {0, 0, 0}, new double[] {0, 350, 0}, new double[] {1, 1, 1})
        );
        Map<String, BbAnimationEvaluator.BonePose> to = Map.of(
            "arm", new BbAnimationEvaluator.BonePose("arm", new double[] {2, 0, 0}, new double[] {0, 10, 0}, new double[] {3, 3, 3})
        );
        var blended = BbAnimationEvaluator.blendPoses(from, to, 0.5);
        assertEquals(1.0, blended.get("arm").translationBlocks()[0], 1e-6);
        assertEquals(2.0, blended.get("arm").scale()[0], 1e-6);
    }
}
