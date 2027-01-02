package dev.mythicassets.core.worldgen;

import dev.mythicassets.core.block.WorldRuleMatcher;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.WorldGenPopulatorDefinition;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Deterministic, Bukkit-free chunk placement planner for {@code ORE}, {@code SURFACE},
 * {@code CAVE}, and {@code TREE} custom worldgen populators. All generated coordinates stay
 * strictly inside the target {@code 16x16} chunk footprint to prevent cross-chunk races.
 */
public final class WorldGenPlanner {

    public record BlockPlacement(int x, int y, int z, AssetId blockId, boolean requiresSurface) {
    }

    private record PosKey(int x, int y, int z) {
    }

    private WorldGenPlanner() {
    }

    public static long deriveChunkSeed(long worldSeed, int chunkX, int chunkZ, String populatorId, long salt) {
        long h = worldSeed ^ 0x9E3779B97F4A7C15L;
        h = mix64(h + chunkX * 0xBF58476D1CE4E5B9L);
        h = mix64(h + chunkZ * 0x94D049BB133111EBL);
        h = mix64(h + salt);
        if (populatorId != null) {
            byte[] bytes = populatorId.getBytes(StandardCharsets.UTF_8);
            for (byte b : bytes) {
                h = mix64((h ^ (b & 0xFFL)) * 0x100000001B3L);
            }
        }
        return h;
    }

    public static List<BlockPlacement> planChunk(
        long worldSeed,
        int chunkX,
        int chunkZ,
        String worldName,
        String biomeName,
        WorldGenPopulatorDefinition def
    ) {
        if (def == null) {
            return List.of();
        }
        if (!WorldRuleMatcher.isAllowed(worldName, def.enabledWorlds(), def.disabledWorlds())) {
            return List.of();
        }
        if (!def.biomes().isEmpty()) {
            String normBiome = biomeName == null ? "" : biomeName.trim().toUpperCase(Locale.ROOT);
            if (!WorldRuleMatcher.matches(normBiome, def.biomes())) {
                return List.of();
            }
        }

        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        int ySpan = Math.max(1, def.maxY() - def.minY() + 1);
        SplittableRandom rng = new SplittableRandom(deriveChunkSeed(worldSeed, chunkX, chunkZ, def.id().asString(), def.salt()));
        Map<PosKey, BlockPlacement> placed = new LinkedHashMap<>();

        for (int attempt = 0; attempt < def.attemptsPerChunk(); attempt++) {
            if (rng.nextDouble() >= def.chance()) {
                continue;
            }
            switch (def.kind()) {
                case ORE -> planOreVein(rng, baseX, baseZ, ySpan, def, placed);
                case CAVE -> planCaveCluster(rng, baseX, baseZ, ySpan, def, placed);
                case SURFACE -> planSurface(rng, baseX, baseZ, def, placed);
                case TREE -> planTree(rng, baseX, baseZ, def, placed);
            }
        }
        return List.copyOf(placed.values());
    }

    private static void planOreVein(
        SplittableRandom rng,
        int baseX,
        int baseZ,
        int ySpan,
        WorldGenPopulatorDefinition def,
        Map<PosKey, BlockPlacement> out
    ) {
        int lx = rng.nextInt(16);
        int lz = rng.nextInt(16);
        int y = def.minY() + rng.nextInt(ySpan);
        for (int i = 0; i < def.veinSize(); i++) {
            put(out, baseX + lx, y, baseZ + lz, def.blockId(), false);
            int dir = rng.nextInt(6);
            switch (dir) {
                case 0 -> lx = clamp(lx + 1, 0, 15);
                case 1 -> lx = clamp(lx - 1, 0, 15);
                case 2 -> lz = clamp(lz + 1, 0, 15);
                case 3 -> lz = clamp(lz - 1, 0, 15);
                case 4 -> y = clamp(y + 1, def.minY(), def.maxY());
                default -> y = clamp(y - 1, def.minY(), def.maxY());
            }
        }
    }

    private static void planCaveCluster(
        SplittableRandom rng,
        int baseX,
        int baseZ,
        int ySpan,
        WorldGenPopulatorDefinition def,
        Map<PosKey, BlockPlacement> out
    ) {
        int anchorX = rng.nextInt(16);
        int anchorZ = rng.nextInt(16);
        int anchorY = def.minY() + rng.nextInt(ySpan);
        for (int i = 0; i < def.veinSize(); i++) {
            int lx = clamp(anchorX + rng.nextInt(3) - 1, 0, 15);
            int lz = clamp(anchorZ + rng.nextInt(3) - 1, 0, 15);
            int y = clamp(anchorY + rng.nextInt(3) - 1, def.minY(), def.maxY());
            put(out, baseX + lx, y, baseZ + lz, def.blockId(), false);
        }
    }

    private static void planSurface(
        SplittableRandom rng,
        int baseX,
        int baseZ,
        WorldGenPopulatorDefinition def,
        Map<PosKey, BlockPlacement> out
    ) {
        int lx = rng.nextInt(16);
        int lz = rng.nextInt(16);
        put(out, baseX + lx, 0, baseZ + lz, def.blockId(), true);
    }

    private static void planTree(
        SplittableRandom rng,
        int baseX,
        int baseZ,
        WorldGenPopulatorDefinition def,
        Map<PosKey, BlockPlacement> out
    ) {
        // Keep trunk in [2..13] so 3x3 canopy never escapes the chunk boundary.
        int lx = 2 + rng.nextInt(12);
        int lz = 2 + rng.nextInt(12);
        int wx = baseX + lx;
        int wz = baseZ + lz;
        int height = clamp(def.veinSize(), 3, 12);
        AssetId canopy = def.secondaryBlockId() != null ? def.secondaryBlockId() : def.blockId();

        for (int dy = 0; dy < height; dy++) {
            put(out, wx, dy, wz, def.blockId(), true);
        }
        for (int dy = height - 1; dy <= height; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dy == height - 1 && dx == 0 && dz == 0) {
                        continue;
                    }
                    put(out, wx + dx, dy, wz + dz, canopy, true);
                }
            }
        }
        put(out, wx, height + 1, wz, canopy, true);
    }

    private static void put(Map<PosKey, BlockPlacement> out, int x, int y, int z, AssetId blockId, boolean requiresSurface) {
        out.putIfAbsent(new PosKey(x, y, z), new BlockPlacement(x, y, z, blockId, requiresSurface));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
