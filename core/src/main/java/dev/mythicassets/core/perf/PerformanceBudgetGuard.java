package dev.mythicassets.core.perf;

/**
 * Pure-Java performance budget helper guarding distance-based decorative shedding
 * (while preserving combat telegraphs) and per-owner / global entity spawn caps.
 */
public final class PerformanceBudgetGuard {

    public enum DistanceBand {
        NEAR,
        MID,
        FAR
    }

    private PerformanceBudgetGuard() {
    }

    public static DistanceBand classifyDistance(double distanceBlocks) {
        if (!Double.isFinite(distanceBlocks) || distanceBlocks <= 16.0) {
            return DistanceBand.NEAR;
        }
        if (distanceBlocks <= 40.0) {
            return DistanceBand.MID;
        }
        return DistanceBand.FAR;
    }

    public static boolean shouldEmitEffect(
        boolean isCombatTelegraph,
        DistanceBand band,
        TickMetricsTracker.AdaptiveLod lod
    ) {
        if (isCombatTelegraph) {
            return true;
        }
        TickMetricsTracker.AdaptiveLod activeLod = lod == null ? TickMetricsTracker.AdaptiveLod.FULL : lod;
        DistanceBand activeBand = band == null ? DistanceBand.NEAR : band;
        return switch (activeLod) {
            case FULL -> true;
            case REDUCED_FAR -> activeBand != DistanceBand.FAR;
            case COMBAT_ONLY -> false;
        };
    }

    public static boolean allowsOwnerSpawn(int currentOwnerCount, int maxPerOwner, int globalCount, int globalCap) {
        if (maxPerOwner > 0 && currentOwnerCount >= maxPerOwner) {
            return false;
        }
        return globalCap <= 0 || globalCount < globalCap;
    }
}
