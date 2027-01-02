package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Definition of a deterministic chunk worldgen populator ({@code ORE}, {@code SURFACE},
 * {@code CAVE}, or {@code TREE}) emitting custom block placements.
 */
public record WorldGenPopulatorDefinition(
    AssetId id,
    PopulatorKind kind,
    AssetId blockId,
    AssetId secondaryBlockId,
    int minY,
    int maxY,
    int veinSize,
    int attemptsPerChunk,
    double chance,
    List<String> replaceMaterials,
    List<String> surfaceMaterials,
    List<String> biomes,
    List<String> enabledWorlds,
    List<String> disabledWorlds,
    long salt,
    String sourceFile
) {
    public enum PopulatorKind {
        ORE,
        SURFACE,
        CAVE,
        TREE
    }

    public WorldGenPopulatorDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(blockId, "blockId");
        int lo = Math.min(minY, maxY);
        int hi = Math.max(minY, maxY);
        minY = Math.max(-64, lo);
        maxY = Math.min(320, Math.max(minY, hi));
        veinSize = Math.max(1, Math.min(32, veinSize));
        attemptsPerChunk = Math.max(1, Math.min(32, attemptsPerChunk));
        chance = (!Double.isFinite(chance) || chance <= 0.0) ? 1.0 : Math.min(1.0, chance);
        replaceMaterials = replaceMaterials == null ? List.of() : List.copyOf(replaceMaterials);
        surfaceMaterials = surfaceMaterials == null ? List.of() : List.copyOf(surfaceMaterials);
        biomes = biomes == null ? List.of() : List.copyOf(biomes);
        enabledWorlds = enabledWorlds == null ? List.of() : List.copyOf(enabledWorlds);
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
