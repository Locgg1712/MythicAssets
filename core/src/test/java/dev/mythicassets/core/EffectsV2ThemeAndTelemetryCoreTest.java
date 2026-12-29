package dev.mythicassets.core;

import dev.mythicassets.core.author.ThemePaletteSwapper;
import dev.mythicassets.core.author.UpgradeReadinessAnalyzer;
import dev.mythicassets.core.block.ExtendedLootEvaluator;
import dev.mythicassets.core.effect.EffectSamplePlanner;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.LootTableDefinition;
import dev.mythicassets.core.perf.TickMetricsTracker;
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
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class EffectsV2ThemeAndTelemetryCoreTest {

    private static Path fixtureDir(String name) {
        Path direct = Path.of("fixtures/packs", name);
        if (Files.isDirectory(direct)) {
            return direct;
        }
        return Path.of("../fixtures/packs", name);
    }

    private static Path showcaseDir(String name) {
        Path direct = Path.of("fixtures/showcase_packs", name);
        if (Files.isDirectory(direct)) {
            return direct;
        }
        return Path.of("../fixtures/showcase_packs", name);
    }

    @Test
    void effectsV2SamplersHandleNormalReducedAndDegenerateInputs() {
        EffectDefinition.ReducedEffectSpec reducedSpec = new EffectDefinition.ReducedEffectSpec(0.35, 8, null, true);
        EffectDefinition beam = new EffectDefinition(
            AssetId.parse("demo:beam"), EffectDefinition.EffectType.BEAM, "END_ROD", "#38BDF8",
            2.0, 10.0, 0.2, 1.0, 20, 20, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 32.0, reducedSpec, "pack.yml"
        );
        EffectDefinition aura = new EffectDefinition(
            AssetId.parse("demo:aura"), EffectDefinition.EffectType.AURA, "DUST", "#FBBF24",
            1.2, 6.0, 0.15, 1.0, 20, 20, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 32.0, reducedSpec, "pack.yml"
        );
        EffectDefinition foot = new EffectDefinition(
            AssetId.parse("demo:foot"), EffectDefinition.EffectType.FOOTPRINT, "END_ROD", "#FDE68A",
            1.0, 5.0, 0.15, 1.0, 20, 10, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.NEARBY, 24.0, reducedSpec, "pack.yml"
        );
        EffectDefinition portal = new EffectDefinition(
            AssetId.parse("demo:portal"), EffectDefinition.EffectType.PORTAL, "PORTAL", "#F59E0B",
            1.5, 6.0, 0.15, 1.0, 20, 20, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 32.0, new EffectDefinition.ReducedEffectSpec(0.1, 4, null, true), "pack.yml"
        );

        // BEAM normal vs reduced (reduced stays strictly along axis)
        var beamNormal = EffectSamplePlanner.sample(beam, 1.0, 0.0, 0.0, 0.5, false);
        var beamReduced = EffectSamplePlanner.sample(beam, 1.0, 0.0, 0.0, 0.5, true);
        assertEquals(20, beamNormal.size());
        assertTrue(beamReduced.size() < beamNormal.size());
        assertTrue(beamReduced.stream().allMatch(pt -> Math.abs(pt.y()) < 1e-6 && Math.abs(pt.z()) < 1e-6));
        // Vertical direction branch & zero direction fallback
        assertEquals(20, EffectSamplePlanner.sample(beam, 0.0, 1.0, 0.0, Double.NaN, false).size());
        assertEquals(20, EffectSamplePlanner.sample(beam, 0.0, 0.0, 0.0, 0.25, false).size());

        // AURA ascends vertically from 0.15 to 1.85
        var auraPts = EffectSamplePlanner.sample(aura, 0.0, 0.0, 1.0, 0.5, false);
        assertEquals(20, auraPts.size());
        assertEquals(0.15, auraPts.getFirst().y(), 1e-6);
        assertEquals(1.85, auraPts.getLast().y(), 1e-6);
        assertTrue(EffectSamplePlanner.sample(aura, 0.0, 0.0, 1.0, 0.5, true).size() <= 8);

        // FOOTPRINT alternates left/right around travel vector at ground height
        var footPts = EffectSamplePlanner.sample(foot, 0.0, 0.0, 1.0, 1.0, false);
        assertEquals(10, footPts.size());
        assertEquals(0.04, footPts.getFirst().y(), 1e-6);
        assertTrue(footPts.get(0).x() * footPts.get(1).x() < 0.0);

        // PORTAL enforces >= 6 perimeter points even in aggressive reduced mode
        assertEquals(6, EffectSamplePlanner.effectivePointCount(portal, true));
        var portalPts = EffectSamplePlanner.sample(portal, 0.0, 0.0, 1.0, 0.0, true);
        assertEquals(6, portalPts.size());
        assertTrue(portalPts.stream().allMatch(pt -> pt.y() >= -1e-6));
    }

    @Test
    void emoteBackwardCompatAndChestLootEvaluation() {
        EmoteDefinition legacy = new EmoteDefinition(
            AssetId.parse("demo:bow"), "Bow", "bow_anim", 40, false, 1000L,
            null, null, "hint", List.of(), false, "pack.yml"
        );
        assertFalse(legacy.partnerRequired());
        assertEquals(3.5, legacy.maxPartnerDistance());

        EmoteDefinition clampedHigh = new EmoteDefinition(
            AssetId.parse("demo:hug"), "Hug", "hug_anim", 40, false, 1000L,
            null, null, "hint", List.of(), false, true, 99.0, "pack.yml"
        );
        assertTrue(clampedHigh.partnerRequired());
        assertEquals(16.0, clampedHigh.maxPartnerDistance());

        EmoteDefinition invalidDist = new EmoteDefinition(
            AssetId.parse("demo:wave"), "Wave", "wave_anim", 40, false, 1000L,
            null, null, "hint", List.of(), false, true, Double.NaN, "pack.yml"
        );
        assertEquals(3.5, invalidDist.maxPartnerDistance());

        LootTableDefinition chestTable = new LootTableDefinition(
            AssetId.parse("demo:village_bonus"),
            LootTableDefinition.TargetType.CHEST,
            "chests/village/village_plains_house",
            false,
            false,
            List.of(),
            List.of(),
            List.of(new BlockDropSpec("demo:lantern", 1, 2, 1.0, false, false)),
            "pack.yml"
        );
        var matched = ExtendedLootEvaluator.evaluate(
            List.of(chestTable), LootTableDefinition.TargetType.CHEST,
            "minecraft:chests/village/village_plains_house", null, "world", "plains",
            false, 0, 0.5, new Random(42)
        );
        assertEquals(1, matched.size());
        assertEquals("demo:lantern", matched.getFirst().itemRef());
        assertTrue(matched.getFirst().amount() >= 1 && matched.getFirst().amount() <= 2);

        var missed = ExtendedLootEvaluator.evaluate(
            List.of(chestTable), LootTableDefinition.TargetType.CHEST,
            "minecraft:chests/simple_dungeon", null, "world", "plains",
            false, 0, 0.5, new Random(42)
        );
        assertTrue(missed.isEmpty());
    }

    @Test
    void themePaletteSwapperRecolorsShadowmancerWithoutBreakingIds(@TempDir Path tempDir) throws IOException {
        assertTrue(ThemePaletteSwapper.parseMappingSpec("ice").containsKey("#8A2BE2"));
        assertTrue(ThemePaletteSwapper.parseMappingSpec("solar").containsKey("#A855F7"));
        assertTrue(ThemePaletteSwapper.parseMappingSpec("emerald").containsKey("#6B21A8"));
        assertEquals(Map.of("#112233", "#445566"), ThemePaletteSwapper.parseMappingSpec("#112233=#445566"));
        assertTrue(ThemePaletteSwapper.parseMappingSpec("").isEmpty());
        assertTrue(ThemePaletteSwapper.parseMappingSpec("bad_spec").isEmpty());
        assertTrue(ThemePaletteSwapper.parseMappingSpec("#ZZZ=#111").isEmpty());

        Path srcPack = fixtureDir("shadowmancer_full");
        Path dstRoot = tempDir.resolve("recolored-packs");
        Path dstPack = dstRoot.resolve("shadowmancer_full");

        // Validation guards
        assertFalse(ThemePaletteSwapper.recolorPack(null, dstPack, ThemePaletteSwapper.ThemePreset.ICE.colors(), false).success());
        assertFalse(ThemePaletteSwapper.recolorPack(tempDir.resolve("missing"), dstPack, ThemePaletteSwapper.ThemePreset.ICE.colors(), false).success());
        assertFalse(ThemePaletteSwapper.recolorPack(srcPack, dstPack, Map.of(), false).success());
        assertFalse(ThemePaletteSwapper.recolorPack(srcPack, dstPack, Map.of("NOTHEX", "#FFFFFF"), false).success());
        assertFalse(ThemePaletteSwapper.recolorPack(srcPack, srcPack.resolve("nested"), ThemePaletteSwapper.ThemePreset.ICE.colors(), false).success());

        var res = ThemePaletteSwapper.recolorPack(srcPack, dstPack, ThemePaletteSwapper.ThemePreset.ICE.colors(), false);
        assertTrue(res.success(), res.message());
        assertTrue(res.colorReplacements() >= 4);
        assertFalse(ThemePaletteSwapper.recolorPack(srcPack, dstPack, ThemePaletteSwapper.ThemePreset.SOLAR.colors(), false).success());
        assertTrue(ThemePaletteSwapper.recolorPack(srcPack, dstPack, ThemePaletteSwapper.ThemePreset.ICE.colors(), true).success());

        String recoloredYml = Files.readString(dstPack.resolve("pack.yml"));
        assertTrue(recoloredYml.contains("#38BDF8"));
        assertTrue(recoloredYml.contains("#0C4A6E"));

        // Verify original -> ICE upgrade preserves every ID with 0 breaking warnings / 0 blockers
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        Path origRoot = tempDir.resolve("orig-packs");
        ThemePaletteSwapper.recolorPack(srcPack, origRoot.resolve("shadowmancer_full"), Map.of("#123456", "#123456"), true);
        BuildStore store = new BuildStore(tempDir.resolve("builds"));
        var b1 = store.saveStaged("b1", builder.build(origRoot, tempDir.resolve("imports1"), "b1"));
        var b2 = store.saveStaged("b2", builder.build(dstRoot, tempDir.resolve("imports2"), "b2"));
        var diff = BuildDiffCalculator.diff(b1, b2);
        assertTrue(diff.breakingWarnings().isEmpty());
        var review = UpgradeReadinessAnalyzer.analyze(diff, b2.snapshot(), null, null);
        assertFalse(review.hasBlockers(), review.formatSummary());
    }

    @Test
    void tickMetricsTrackerComputesPercentilesAndAdaptiveLodTransitions() {
        TickMetricsTracker tracker = new TickMetricsTracker(100, 3.0, 8.0);
        var empty = tracker.snapshot();
        assertEquals(0, empty.sampleCount());
        assertEquals(0.0, empty.p95Ms());
        assertEquals(TickMetricsTracker.AdaptiveLod.FULL, empty.recommendedLod());

        // 20 samples at 1.0ms -> FULL
        for (int i = 0; i < 20; i++) {
            tracker.recordNanos(1_000_000L);
        }
        tracker.recordParticles(25);
        assertEquals(TickMetricsTracker.AdaptiveLod.FULL, tracker.recommendedLod());
        assertEquals(1.0, tracker.snapshot().p50Ms(), 1e-6);

        // Push 20 samples at 5.0ms -> p95 is 5.0ms -> REDUCED_FAR
        for (int i = 0; i < 20; i++) {
            tracker.recordNanos(5_000_000L);
        }
        assertEquals(TickMetricsTracker.AdaptiveLod.REDUCED_FAR, tracker.recommendedLod());

        // Push 20 samples at 12.0ms -> p95 is 12.0ms -> COMBAT_ONLY
        for (int i = 0; i < 20; i++) {
            tracker.recordNanos(12_000_000L);
        }
        tracker.recordDecorativeFrameShed();
        var peak = tracker.snapshot();
        assertEquals(TickMetricsTracker.AdaptiveLod.COMBAT_ONLY, peak.recommendedLod());
        assertEquals(12.0, peak.maxMs(), 1e-6);
        assertEquals(25L, peak.particlesRendered());
        assertEquals(1L, peak.decorativeFramesShed());
        assertTrue(tracker.formatSummary(2, 1, 1, 1).contains("COMBAT_ONLY"));

        // Reset restores FULL and clears counters
        tracker.reset();
        var afterReset = tracker.snapshot();
        assertEquals(0, afterReset.sampleCount());
        assertEquals(0L, afterReset.particlesRendered());
        assertEquals(0L, afterReset.decorativeFramesShed());
        assertEquals(TickMetricsTracker.AdaptiveLod.FULL, afterReset.recommendedLod());

        // Invalid constructor budget guards
        TickMetricsTracker guarded = new TickMetricsTracker(1, Double.NaN, -5.0);
        guarded.recordNanos(-100L);
        assertEquals(0.0, guarded.snapshot().avgMs(), 1e-6);
    }

    @Test
    void lanternFestivalAndSunsetRacewayShowcasePacksBuildCleanly(@TempDir Path tempDir) {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );

        Path lanternRoot = tempDir.resolve("lantern-root");
        ThemePaletteSwapper.recolorPack(showcaseDir("lantern_festival"), lanternRoot.resolve("lantern_festival"), Map.of("#123456", "#123456"), true);
        var lanternRes = builder.build(lanternRoot, tempDir.resolve("imports-l"), "b-lantern");
        assertTrue(lanternRes.success(), () -> lanternRes.validation().formatReport());
        var lanternSnap = lanternRes.snapshot();
        assertEquals(EffectDefinition.EffectType.AURA, lanternSnap.effects().get("lantern_festival:lantern_aura").type());
        assertEquals(EffectDefinition.EffectType.FOOTPRINT, lanternSnap.effects().get("lantern_festival:lantern_steps").type());
        assertTrue(lanternSnap.emotes().get("lantern_festival:lantern_cheer").partnerRequired());
        assertEquals(4.0, lanternSnap.emotes().get("lantern_festival:lantern_cheer").maxPartnerDistance(), 1e-6);
        assertEquals(LootTableDefinition.TargetType.CHEST, lanternSnap.loots().get("lantern_festival:festival_chest").targetType());

        Path raceRoot = tempDir.resolve("race-root");
        ThemePaletteSwapper.recolorPack(showcaseDir("sunset_raceway"), raceRoot.resolve("sunset_raceway"), Map.of("#123456", "#123456"), true);
        var raceRes = builder.build(raceRoot, tempDir.resolve("imports-r"), "b-race");
        assertTrue(raceRes.success(), () -> raceRes.validation().formatReport());
        var raceSnap = raceRes.snapshot();
        assertEquals(EffectDefinition.EffectType.PORTAL, raceSnap.effects().get("sunset_raceway:checkpoint_portal").type());
        assertEquals(EffectDefinition.EffectType.BEAM, raceSnap.effects().get("sunset_raceway:finish_beam").type());
        assertEquals(EffectDefinition.EffectType.FOOTPRINT, raceSnap.effects().get("sunset_raceway:hoof_trail").type());
        assertTrue(raceSnap.pets().containsKey("sunset_raceway:ember_fox"));
        assertTrue(raceSnap.mounts().containsKey("sunset_raceway:sunstrider"));
    }
}
