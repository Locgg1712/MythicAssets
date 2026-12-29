package dev.mythicassets.core.companion;

import java.util.Optional;

/**
 * Deterministic pure-Java clearance and safe dismount planner preventing riders from
 * spawning inside low ceilings or dismounting into lava, voids, or solid walls.
 */
public final class SafeDismountPlanner {

    public interface BlockOccupancy {
        boolean isSolid(int x, int y, int z);

        boolean isHazardous(int x, int y, int z);
    }

    public record BlockPos(int x, int y, int z) {
    }

    private static final int[] DY_ORDER = {0, 1, -1, 2, -2};

    private SafeDismountPlanner() {
    }

    public static boolean hasSpawnClearance(int x, int y, int z, double clearanceHeight, BlockOccupancy world) {
        if (world == null) {
            return false;
        }
        if (!world.isSolid(x, y - 1, z) || world.isHazardous(x, y - 1, z)) {
            return false;
        }
        int blocksHigh = Math.max(2, (int) Math.ceil(Double.isFinite(clearanceHeight) ? clearanceHeight : 2.0));
        for (int dy = 0; dy < blocksHigh; dy++) {
            if (world.isSolid(x, y + dy, z) || world.isHazardous(x, y + dy, z)) {
                return false;
            }
        }
        return true;
    }

    public static Optional<BlockPos> findSafeDismount(int originX, int originY, int originZ, int maxRadius, BlockOccupancy world) {
        if (world == null) {
            return Optional.empty();
        }
        int radius = Math.max(0, Math.min(8, maxRadius));
        for (int r = 0; r <= radius; r++) {
            for (int dy : DY_ORDER) {
                int y = originY + dy;
                if (r == 0) {
                    if (isSafeStandingSpot(originX, y, originZ, world)) {
                        return Optional.of(new BlockPos(originX, y, originZ));
                    }
                    continue;
                }
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        int x = originX + dx;
                        int z = originZ + dz;
                        if (isSafeStandingSpot(x, y, z, world)) {
                            return Optional.of(new BlockPos(x, y, z));
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    public static boolean exceedsHeightLimit(double y, int maxHeightY) {
        return maxHeightY > 0 && y > maxHeightY;
    }

    private static boolean isSafeStandingSpot(int x, int y, int z, BlockOccupancy world) {
        return world.isSolid(x, y - 1, z)
            && !world.isHazardous(x, y - 1, z)
            && !world.isSolid(x, y, z)
            && !world.isHazardous(x, y, z)
            && !world.isSolid(x, y + 1, z)
            && !world.isHazardous(x, y + 1, z);
    }
}
