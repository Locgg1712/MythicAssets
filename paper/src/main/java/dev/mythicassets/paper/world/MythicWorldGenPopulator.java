package dev.mythicassets.paper.world;

import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;

import java.util.Random;

/**
 * Paper {@link BlockPopulator} delegating chunk generation placement planning to
 * {@link WorldGenManager} without spawning entities during chunk population.
 */
public final class MythicWorldGenPopulator extends BlockPopulator {

    private final WorldGenManager manager;

    public MythicWorldGenPopulator(WorldGenManager manager) {
        this.manager = manager;
    }

    @Override
    public void populate(WorldInfo worldInfo, Random random, int chunkX, int chunkZ, LimitedRegion limitedRegion) {
        if (manager != null) {
            manager.populateChunk(worldInfo, chunkX, chunkZ, limitedRegion);
        }
    }
}
