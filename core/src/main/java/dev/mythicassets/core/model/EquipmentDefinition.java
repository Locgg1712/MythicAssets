package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Vanilla 1.21.2+/26.x equipment asset definition for custom armor without core shaders.
 */
public record EquipmentDefinition(
    AssetId id,
    String humanoidTexture,
    String humanoidLeggingsTexture,
    String wingsTexture,
    String sourceFile
) {
    public EquipmentDefinition {
        Objects.requireNonNull(id, "id");
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
