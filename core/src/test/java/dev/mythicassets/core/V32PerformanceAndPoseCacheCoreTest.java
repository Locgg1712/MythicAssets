package dev.mythicassets.core;

import dev.mythicassets.core.bbmodel.BbAnimationEvaluator;
import dev.mythicassets.core.bbmodel.PoseCache;
import dev.mythicassets.core.perf.PerformanceBudgetGuard;
import dev.mythicassets.core.perf.TickMetricsTracker;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v3.2 core tests: PerformanceBudgetGuard and bounded LRU PoseCache.
 */
@Tag("contract")
class V32PerformanceAndPoseCacheCoreTest {

    @Test
    void performanceBudgetGuardClassifiesDistancesPreservesTelegraphsAndEnforcesCaps() {
        assertEquals(PerformanceBudgetGuard.DistanceBand.NEAR, PerformanceBudgetGuard.classifyDistance(Double.NaN));
        assertEquals(PerformanceBudgetGuard.DistanceBand.NEAR, PerformanceBudgetGuard.classifyDistance(16.0));
        assertEquals(PerformanceBudgetGuard.DistanceBand.MID, PerformanceBudgetGuard.classifyDistance(25.0));
        assertEquals(PerformanceBudgetGuard.DistanceBand.FAR, PerformanceBudgetGuard.classifyDistance(45.0));

        // Combat telegraphs always emit across every distance and LOD
        assertTrue(PerformanceBudgetGuard.shouldEmitEffect(true, PerformanceBudgetGuard.DistanceBand.FAR, TickMetricsTracker.AdaptiveLod.COMBAT_ONLY));
        assertTrue(PerformanceBudgetGuard.shouldEmitEffect(false, null, null));

        // Decorative effects shed according to LOD
        assertTrue(PerformanceBudgetGuard.shouldEmitEffect(false, PerformanceBudgetGuard.DistanceBand.FAR, TickMetricsTracker.AdaptiveLod.FULL));
        assertTrue(PerformanceBudgetGuard.shouldEmitEffect(false, PerformanceBudgetGuard.DistanceBand.MID, TickMetricsTracker.AdaptiveLod.REDUCED_FAR));
        assertFalse(PerformanceBudgetGuard.shouldEmitEffect(false, PerformanceBudgetGuard.DistanceBand.FAR, TickMetricsTracker.AdaptiveLod.REDUCED_FAR));
        assertFalse(PerformanceBudgetGuard.shouldEmitEffect(false, PerformanceBudgetGuard.DistanceBand.NEAR, TickMetricsTracker.AdaptiveLod.COMBAT_ONLY));

        // Owner & global spawn caps (0 = unlimited)
        assertTrue(PerformanceBudgetGuard.allowsOwnerSpawn(5, 0, 100, 0));
        assertFalse(PerformanceBudgetGuard.allowsOwnerSpawn(2, 2, 10, 50));
        assertFalse(PerformanceBudgetGuard.allowsOwnerSpawn(1, 5, 50, 50));
        assertTrue(PerformanceBudgetGuard.allowsOwnerSpawn(1, 5, 49, 50));
    }

    @Test
    void poseCacheReusesEntriesEvictsLruAndMatchesUncachedResult() {
        PoseCache cache = new PoseCache(2);
        AtomicInteger evals = new AtomicInteger();
        var headPose = new BbAnimationEvaluator.BonePose("head", new double[]{0, 1, 0}, new double[]{10, 0, 0}, new double[]{1, 1, 1}, true, false);

        var first = cache.getOrEvaluate("golem", "idle", 0, () -> {
            evals.incrementAndGet();
            return Map.of("head", headPose);
        });
        var second = cache.getOrEvaluate("golem", "idle", 0, () -> {
            evals.incrementAndGet();
            return Map.of();
        });
        assertEquals(1, evals.get());
        assertEquals(first, second);
        assertEquals(1, cache.hits());
        assertEquals(1, cache.misses());

        // Trigger LRU eviction
        cache.getOrEvaluate("golem", "walk", 1, () -> Map.of("head", headPose));
        cache.getOrEvaluate("golem", "attack", 2, () -> Map.of("head", headPose));
        assertEquals(2, cache.size());
        assertEquals(1, cache.evictions());

        // Null-safe defaults
        assertTrue(cache.getOrEvaluate(null, null, 0, null).isEmpty());
        cache.clear();
        assertEquals(0, cache.size());
    }
}
