package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Custom furniture definition backed by ItemDisplay + Interaction hitbox entities.
 */
public record FurnitureDefinition(
    AssetId id,
    AssetId itemId,
    double hitboxWidth,
    double hitboxHeight,
    double scaleX,
    double scaleY,
    double scaleZ,
    double offsetY,
    boolean rotatable,
    boolean sittable,
    int lightLevel,
    boolean solid,
    String placeSound,
    String breakSound,
    String sourceFile
) {
    public FurnitureDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(itemId, "itemId");
        hitboxWidth = hitboxWidth <= 0.0 ? 1.0 : hitboxWidth;
        hitboxHeight = hitboxHeight <= 0.0 ? 1.0 : hitboxHeight;
        scaleX = scaleX <= 0.0 ? 1.0 : scaleX;
        scaleY = scaleY <= 0.0 ? 1.0 : scaleY;
        scaleZ = scaleZ <= 0.0 ? 1.0 : scaleZ;
        lightLevel = Math.max(0, Math.min(15, lightLevel));
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
