package dev.mythicassets.paper;

import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.perf.TickMetricsTracker;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.model.StandaloneModelEngine;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * v3.2 Paper tests: shared PoseCache reuse across 50 rigs and EffectManager
 * PerformanceBudgetGuard LOD preservation for combat telegraphs.
 */
@Tag("contract")
class V32GameplayStressAndOptimizationPaperTest {

    @Test
    void s01ToS05FiftyRigsSharePoseCacheAndEffectManagerPreservesTelegraphs(@TempDir Path tmp) throws Exception {
        // Resolve standalone_automaton fixture bbmodel
        Path rel = Path.of("..", "fixtures", "showcase_packs", "standalone_automaton", "models", "bb", "guardian_golem.bbmodel");
        Path bbPath = Files.isRegularFile(rel) ? rel
            : Path.of("fixtures", "showcase_packs", "standalone_automaton", "models", "bb", "guardian_golem.bbmodel");
        String bbJson = Files.readString(bbPath);
        var parsed = BbModelParser.parse(bbJson, bbPath.getParent(), "guardian_golem.bbmodel");
        assertTrue(parsed.isOk());

        var doc = parsed.document();
        BbModelDefinition def = new BbModelDefinition(
            AssetId.parse("standalone_automaton:guardian_golem"),
            "models/guardian_golem.bbmodel",
            BbModelDefinition.RendererMode.STANDALONE,
            1.0,
            Map.of(),
            "idle",
            doc.allBoneNames(),
            List.copyOf(doc.animations().keySet()),
            List.of()
        );
        StandaloneModelEngine engine = new StandaloneModelEngine(null, (h, b, k, s) -> mock(StandaloneModelEngine.DisplayHandle.class));
        engine.registerCompiledModel(def, doc, dev.mythicassets.core.bbmodel.BbModelCompiler.compile(def.id(), doc));

        World world = mock(World.class);
        for (int i = 0; i < 50; i++) {
            Entity host = mock(Entity.class);
            when(host.getUniqueId()).thenReturn(UUID.randomUUID());
            when(host.getWorld()).thenReturn(world);
            when(host.getLocation()).thenReturn(new Location(world, i, 64, 0));
            when(host.isValid()).thenReturn(true);
            assertTrue(engine.attachModel(host, def.id().asString()));
        }
        assertEquals(50, engine.activeRigCount());
        // First rig evaluated pose, next 49 reused shared PoseCache entry
        assertTrue(engine.getPoseCache().hits() >= 49);
        engine.shutdown();
        assertEquals(0, engine.activeRigCount());
        assertEquals(0, engine.getPoseCache().size());

        // EffectManager preserves combat telegraphs under COMBAT_ONLY / REDUCED_FAR
        TickMetricsTracker tracker = new TickMetricsTracker(16, 3.0, 8.0);
        EffectManager effects = new EffectManager(null, () -> new EmojiReplacer(Map.of()));
        effects.setMetricsTracker(tracker);
        assertTrue(effects.shouldRenderForViewer(false, 50.0)); // FULL

        for (int i = 0; i < 16; i++) {
            tracker.recordNanos(5_000_000L); // 5ms -> REDUCED_FAR
        }
        assertTrue(effects.shouldRenderForViewer(false, 20.0));
        assertFalse(effects.shouldRenderForViewer(false, 60.0));
        assertTrue(effects.shouldRenderForViewer(true, 60.0));

        for (int i = 0; i < 16; i++) {
            tracker.recordNanos(12_000_000L); // 12ms -> COMBAT_ONLY
        }
        assertFalse(effects.shouldRenderForViewer(false, 5.0));
        assertTrue(effects.shouldRenderForViewer(true, 60.0));
    }
}
