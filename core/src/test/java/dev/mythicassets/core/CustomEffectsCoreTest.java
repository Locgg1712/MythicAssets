package dev.mythicassets.core;

import dev.mythicassets.core.effect.EffectSamplePlanner;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.storage.BuildDiffCalculator;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class CustomEffectsCoreTest {

    private static final byte[] PNG = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4};

    @Test
    void effectSamplePlannerProducesDeterministicRingTrailImpactAndRespectsReducedFloor() {
        EffectDefinition ring = new EffectDefinition(
            AssetId.parse("demo:ring"), EffectDefinition.EffectType.RING,
            "WITCH", "#9B59B6", 3.0, 0.0, 0.2, 1.0, 20, 24,
            null, 1.0f, 1.0f, null, EffectDefinition.EffectAudience.ALL, 32.0,
            new EffectDefinition.ReducedEffectSpec(0.1, 8, "CRIT", true), "pack.yml"
        );
        assertEquals("WITCH", ring.effectiveParticle(false));
        assertEquals("CRIT", ring.effectiveParticle(true));
        // Reduced floor keeps >= 6 readable perimeter points for RING
        assertEquals(6, EffectSamplePlanner.effectivePointCount(ring, true));
        assertEquals(24, EffectSamplePlanner.effectivePointCount(ring, false));

        List<EffectSamplePlanner.Point3D> rStart = EffectSamplePlanner.sample(ring, 0, 0, 1, 0.0, false);
        List<EffectSamplePlanner.Point3D> rEnd = EffectSamplePlanner.sample(ring, 0, 0, 1, 1.0, false);
        assertEquals(24, rStart.size());
        assertEquals(24, rEnd.size());
        assertTrue(Math.hypot(rEnd.get(0).x(), rEnd.get(0).z()) > Math.hypot(rStart.get(0).x(), rStart.get(0).z()));

        // Contracting ring (speed < 0) shrinks over progress
        EffectDefinition closingRing = new EffectDefinition(
            AssetId.parse("demo:close"), EffectDefinition.EffectType.RING,
            "WITCH", null, 3.0, 0.0, 0.2, -1.0, 20, 12,
            null, 1.0f, 1.0f, null, null, 32.0, null, "pack.yml"
        );
        List<EffectSamplePlanner.Point3D> cStart = EffectSamplePlanner.sampleRing(closingRing, 0.0, false);
        List<EffectSamplePlanner.Point3D> cEnd = EffectSamplePlanner.sampleRing(closingRing, 1.0, false);
        assertTrue(Math.hypot(cEnd.get(0).x(), cEnd.get(0).z()) < Math.hypot(cStart.get(0).x(), cStart.get(0).z()));

        // Trail handles zero direction vector safely (defaults to +Z)
        EffectDefinition trail = new EffectDefinition(
            AssetId.parse("demo:trail"), EffectDefinition.EffectType.TRAIL,
            "PORTAL", null, 1.0, 6.0, 0.1, 1.0, 10, 16,
            null, 1.0f, 1.0f, null, EffectDefinition.EffectAudience.NEARBY, 24.0, null, "pack.yml"
        );
        List<EffectSamplePlanner.Point3D> tPts = EffectSamplePlanner.sample(trail, 0, 0, 0, 1.0, false);
        assertEquals(16, tPts.size());
        assertEquals(6.0, tPts.getLast().z(), 1e-6);
        assertTrue(EffectSamplePlanner.sample(trail, 1, 0, 0, Double.NaN, true).size() <= 12);

        // Impact produces deterministic sphere burst
        EffectDefinition impact = new EffectDefinition(
            AssetId.parse("demo:impact"), EffectDefinition.EffectType.IMPACT,
            "DRAGON_BREATH", null, 1.5, 0.0, 0.1, 1.0, 5, 20,
            null, 1.0f, 1.0f, null, EffectDefinition.EffectAudience.ALL, 32.0, null, "pack.yml"
        );
        List<EffectSamplePlanner.Point3D> iFull = EffectSamplePlanner.sample(impact, 0, 0, 1, 1.0, false);
        List<EffectSamplePlanner.Point3D> iRed = EffectSamplePlanner.sample(impact, 0, 0, 1, 1.0, true);
        assertEquals(20, iFull.size());
        assertTrue(iRed.size() < iFull.size());
        assertTrue(iRed.size() >= 4);
    }

    @Test
    void packLoaderValidatesEffectsAndRejectsInvalidTypeColorAudienceAndMissingRef(@TempDir Path tempDir) throws IOException {
        Path packs = tempDir.resolve("packs");
        Path demo = packs.resolve("demo");
        Files.createDirectories(demo.resolve("textures/item"));
        Files.write(demo.resolve("textures/item/staff.png"), PNG);
        Files.writeString(demo.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              staff:
                material: STICK
                texture: item/staff
                behaviors:
                  - trigger: RIGHT_CLICK
                    effect: demo:missing_fx
            effects:
              bad_type:
                type: LASER
              bad_color:
                type: RING
                color: purple
              bad_audience:
                type: IMPACT
                audience: SPECTATORS
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        var result = builder.validate(packs, tempDir.resolve("imports"));
        assertFalse(result.isValid());
        long effectErrors = result.errors().stream().filter(i -> ErrorCodes.E_EFFECT_INVALID.equals(i.code())).count();
        assertEquals(4, effectErrors, () -> result.formatReport());
    }

    @Test
    void effectsRoundTripThroughSnapshotJsonAndDiffAcrossBuilds(@TempDir Path tempDir) throws IOException {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        BuildStore store = new BuildStore(tempDir.resolve("builds"));
        Path packs = tempDir.resolve("packs");
        Path demo = packs.resolve("demo");
        Files.createDirectories(demo.resolve("textures/item"));
        Files.write(demo.resolve("textures/item/staff.png"), PNG);
        Files.writeString(demo.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              staff:
                material: STICK
                texture: item/staff
                behaviors:
                  - trigger: RIGHT_CLICK
                    cooldown_ms: 1000
                    effect: demo:ring_a
            effects:
              ring_a:
                type: RING
                particle: WITCH
                color: "#9B59B6"
                radius: 2.0
            """);

        var r1 = builder.build(packs, tempDir.resolve("imports"), "b-1");
        assertTrue(r1.success(), () -> r1.validation().formatReport());
        BuildStore.StoredBuild b1 = store.saveStaged("b-1", r1);

        AssetRegistrySnapshot roundTrip = AssetRegistrySnapshot.fromJson(r1.snapshot().toJson());
        EffectDefinition fx = roundTrip.effects().get("demo:ring_a");
        assertNotNull(fx);
        assertEquals(EffectDefinition.EffectType.RING, fx.type());
        assertEquals("#9B59B6", fx.colorHex());

        // Build 2 updates radius and adds trail_b
        Files.writeString(demo.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              staff:
                material: STICK
                texture: item/staff
                behaviors:
                  - trigger: RIGHT_CLICK
                    cooldown_ms: 1000
                    effect: demo:ring_a
                    miss_effect: demo:trail_b
            effects:
              ring_a:
                type: RING
                particle: WITCH
                color: "#3498DB"
                radius: 3.0
              trail_b:
                type: TRAIL
                particle: PORTAL
                length: 5.0
            """);
        var r2 = builder.build(packs, tempDir.resolve("imports"), "b-2");
        assertTrue(r2.success(), () -> r2.validation().formatReport());
        BuildStore.StoredBuild b2 = store.saveStaged("b-2", r2);

        BuildDiffCalculator.BuildDiff diff = BuildDiffCalculator.diff(b1, b2);
        var effDiff = diff.sectionDiffs().get("effects");
        assertNotNull(effDiff);
        assertEquals(List.of("demo:trail_b"), effDiff.added());
        assertEquals(List.of("demo:ring_a"), effDiff.modified());
        assertTrue(effDiff.removed().isEmpty());
    }
}
