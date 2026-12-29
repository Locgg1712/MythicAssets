package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Extended loot table definition targeting vanilla blocks, mobs (vanilla or MythicMobs ID), or fishing.
 */
public record LootTableDefinition(
    AssetId id,
    TargetType targetType,
    String target,
    boolean dropOnlyFirst,
    boolean ignoreSpawner,
    List<String> worlds,
    List<String> biomes,
    List<BlockDropSpec> drops,
    String sourceFile
) {
    public enum TargetType {
        BLOCK,
        MOB,
        FISHING,
        CHEST
    }

    public LootTableDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(targetType, "targetType");
        target = (target == null || target.isBlank()) ? "ANY" : target.trim();
        worlds = worlds == null ? List.of() : List.copyOf(worlds);
        biomes = biomes == null ? List.of() : List.copyOf(biomes);
        drops = drops == null ? List.of() : List.copyOf(drops);
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
