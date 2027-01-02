package dev.mythicassets.paper.world;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.WorldGenPopulatorDefinition;
import dev.mythicassets.core.worldgen.WorldGenPlanner;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Manages deterministic {@link MythicWorldGenPopulator} attachment and safe main-thread
 * materialization of display-backed custom blocks planned during chunk population.
 */
public final class WorldGenManager implements Listener {

    public record ResolvedPlacement(int x, int y, int z, AssetId blockId) {
    }

    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final CustomBlockManager customBlockManager;
    private final MythicWorldGenPopulator populator;
    private final Map<String, List<ResolvedPlacement>> pendingByChunk = new ConcurrentHashMap<>();

    private volatile boolean enabled = true;
    private volatile int maxPlacementsPerChunk = 64;

    public WorldGenManager(
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        CustomBlockManager customBlockManager
    ) {
        this.snapshotSupplier = snapshotSupplier;
        this.customBlockManager = customBlockManager;
        this.populator = new MythicWorldGenPopulator(this);
    }

    public void reloadConfig(boolean enabled, int maxPlacementsPerChunk) {
        this.enabled = enabled;
        this.maxPlacementsPerChunk = Math.max(1, maxPlacementsPerChunk);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getMaxPlacementsPerChunk() {
        return maxPlacementsPerChunk;
    }

    public int pendingChunkCount() {
        return pendingByChunk.size();
    }

    public void attachToWorld(World world) {
        if (world == null || world.getPopulators() == null) {
            return;
        }
        for (var existing : world.getPopulators()) {
            if (existing instanceof MythicWorldGenPopulator) {
                return;
            }
        }
        world.getPopulators().add(populator);
    }

    public void attachToLoadedWorlds() {
        if (Bukkit.getServer() == null) {
            return;
        }
        for (World world : Bukkit.getWorlds()) {
            attachToWorld(world);
        }
    }

    public void detachFromLoadedWorlds() {
        if (Bukkit.getServer() == null) {
            pendingByChunk.clear();
            return;
        }
        for (World world : Bukkit.getWorlds()) {
            if (world != null && world.getPopulators() != null) {
                world.getPopulators().removeIf(p -> p instanceof MythicWorldGenPopulator);
            }
        }
        pendingByChunk.clear();
    }

    @EventHandler
    public void onWorldInit(WorldInitEvent event) {
        attachToWorld(event.getWorld());
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        flushChunk(event.getChunk());
    }

    public int populateChunk(WorldInfo worldInfo, int chunkX, int chunkZ, LimitedRegion region) {
        if (!enabled || worldInfo == null || region == null) {
            return 0;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.worldgen().isEmpty()) {
            return 0;
        }
        String worldName = worldInfo.getName();
        long seed = worldInfo.getSeed();
        int sampleX = (chunkX << 4) + 8;
        int sampleZ = (chunkZ << 4) + 8;
        int sampleY = Math.max(worldInfo.getMinHeight(), Math.min(worldInfo.getMaxHeight() - 1, 64));
        String biomeName = safeBiomeName(region, sampleX, sampleY, sampleZ);

        List<ResolvedPlacement> resolved = new ArrayList<>();
        int cap = maxPlacementsPerChunk;
        for (WorldGenPopulatorDefinition def : snapshot.worldgen().values()) {
            if (resolved.size() >= cap) {
                break;
            }
            List<WorldGenPlanner.BlockPlacement> planned =
                WorldGenPlanner.planChunk(seed, chunkX, chunkZ, worldName, biomeName, def);
            for (WorldGenPlanner.BlockPlacement p : planned) {
                if (resolved.size() >= cap) {
                    break;
                }
                int targetY;
                if (p.requiresSurface()) {
                    int surfaceY = findSurfaceY(worldInfo, region, p.x(), p.z(), def);
                    if (surfaceY == Integer.MIN_VALUE) {
                        continue;
                    }
                    targetY = surfaceY + 1 + p.y();
                    if (targetY >= worldInfo.getMaxHeight() || !region.isInRegion(p.x(), targetY, p.z())) {
                        continue;
                    }
                } else {
                    targetY = p.y();
                    if (targetY < worldInfo.getMinHeight() || targetY >= worldInfo.getMaxHeight()
                        || !region.isInRegion(p.x(), targetY, p.z())) {
                        continue;
                    }
                    Material current = region.getType(p.x(), targetY, p.z());
                    if (!matchesMaterialList(current, def.replaceMaterials(), def.kind() != WorldGenPopulatorDefinition.PopulatorKind.CAVE)) {
                        continue;
                    }
                }
                resolved.add(new ResolvedPlacement(p.x(), targetY, p.z(), p.blockId()));
            }
        }
        if (!resolved.isEmpty()) {
            pendingByChunk.put(chunkKey(worldName, chunkX, chunkZ), resolved);
        }
        return resolved.size();
    }

    public int flushChunk(Chunk chunk) {
        if (!enabled || chunk == null || chunk.getWorld() == null || customBlockManager == null) {
            return 0;
        }
        String key = chunkKey(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
        List<ResolvedPlacement> pending = pendingByChunk.remove(key);
        if (pending == null || pending.isEmpty()) {
            return 0;
        }
        int placed = 0;
        World world = chunk.getWorld();
        for (ResolvedPlacement rp : pending) {
            Location loc = new Location(world, rp.x(), rp.y(), rp.z());
            if (customBlockManager.placeCustomBlock(loc, rp.blockId())) {
                placed++;
            }
        }
        return placed;
    }

    public int applyPlannedPlacements(
        World world,
        Chunk chunk,
        List<WorldGenPlanner.BlockPlacement> planned,
        WorldGenPopulatorDefinition def
    ) {
        if (!enabled || world == null || chunk == null || planned == null || def == null || customBlockManager == null) {
            return 0;
        }
        int placed = 0;
        int cap = maxPlacementsPerChunk;
        for (WorldGenPlanner.BlockPlacement p : planned) {
            if (placed >= cap) {
                break;
            }
            Block block = world.getBlockAt(p.x(), p.y(), p.z());
            if (!p.requiresSurface()) {
                if (!matchesMaterialList(block.getType(), def.replaceMaterials(), true)) {
                    continue;
                }
            }
            if (customBlockManager.placeCustomBlock(block.getLocation(), p.blockId())) {
                placed++;
            }
        }
        return placed;
    }

    private static int findSurfaceY(
        WorldInfo worldInfo,
        LimitedRegion region,
        int x,
        int z,
        WorldGenPopulatorDefinition def
    ) {
        int top = Math.min(worldInfo.getMaxHeight() - 2, def.maxY());
        int bottom = Math.max(worldInfo.getMinHeight(), def.minY());
        for (int y = top; y >= bottom; y--) {
            if (!region.isInRegion(x, y, z) || !region.isInRegion(x, y + 1, z)) {
                continue;
            }
            Material here = region.getType(x, y, z);
            Material above = region.getType(x, y + 1, z);
            if (here != null && !isAirMaterial(here) && (above == null || isAirMaterial(above))) {
                if (def.surfaceMaterials().isEmpty() || matchesMaterialList(here, def.surfaceMaterials(), false)) {
                    return y;
                }
                return Integer.MIN_VALUE;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean isAirMaterial(Material mat) {
        return mat == Material.AIR || mat == Material.CAVE_AIR || mat == Material.VOID_AIR;
    }

    private static boolean matchesMaterialList(Material mat, List<String> allowed, boolean defaultNonAir) {
        if (mat == null) {
            return false;
        }
        if (allowed == null || allowed.isEmpty()) {
            return !defaultNonAir || !isAirMaterial(mat);
        }
        String name = mat.name().toUpperCase(Locale.ROOT);
        for (String entry : allowed) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            String norm = entry.trim().toUpperCase(Locale.ROOT);
            if (norm.startsWith("MINECRAFT:")) {
                norm = norm.substring("MINECRAFT:".length());
            }
            if (name.equals(norm)) {
                return true;
            }
        }
        return false;
    }

    private static String safeBiomeName(LimitedRegion region, int x, int y, int z) {
        try {
            if (region.isInRegion(x, y, z)) {
                Biome b = region.getBiome(x, y, z);
                if (b != null) {
                    return b.getKey().getKey().toUpperCase(Locale.ROOT);
                }
            }
        } catch (Throwable ignored) {
        }
        return "PLAINS";
    }

    private static String chunkKey(String worldName, int chunkX, int chunkZ) {
        return worldName + ":" + chunkX + ":" + chunkZ;
    }
}
