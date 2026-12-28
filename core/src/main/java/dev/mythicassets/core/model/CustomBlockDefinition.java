package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Display-backed custom block definition persisted via chunk PDC metadata.
 */
public record CustomBlockDefinition(
    AssetId id,
    AssetId itemId,
    String baseBlock,
    String texture,
    AssetId model,
    double hardness,
    int lightLevel,
    boolean dropSelf,
    AssetId customDrop,
    String placeSound,
    String breakSound,
    String sourceFile
) {
    public CustomBlockDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(itemId, "itemId");
        baseBlock = (baseBlock == null || baseBlock.isBlank()) ? "BARRIER" : baseBlock.trim().toUpperCase();
        hardness = hardness <= 0.0 ? 1.5 : hardness;
        lightLevel = Math.max(0, Math.min(15, lightLevel));
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
