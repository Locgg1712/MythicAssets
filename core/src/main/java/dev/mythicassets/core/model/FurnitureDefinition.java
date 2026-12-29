package dev.mythicassets.core.model;

import java.util.List;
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
    String sourceFile,
    FurniturePlacementSpec placeableOn,
    FurnitureTransformSpec displayTransform,
    int storageRows,
    String permission,
    List<BehaviorSpec> actions,
    int solidWidth,
    int solidHeight,
    int solidDepth
) {
    public FurnitureDefinition(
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
        this(
            id, itemId, hitboxWidth, hitboxHeight, scaleX, scaleY, scaleZ, offsetY,
            rotatable, sittable, lightLevel, solid, placeSound, breakSound, sourceFile,
            FurniturePlacementSpec.DEFAULT, FurnitureTransformSpec.DEFAULT,
            0, null, List.of(), 1, 1, 1
        );
    }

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
        placeableOn = placeableOn == null ? FurniturePlacementSpec.DEFAULT : placeableOn;
        displayTransform = displayTransform == null ? FurnitureTransformSpec.DEFAULT : displayTransform;
        storageRows = Math.max(0, Math.min(6, storageRows));
        if (permission != null && permission.isBlank()) {
            permission = null;
        }
        actions = actions == null ? List.of() : List.copyOf(actions);
        solidWidth = Math.max(1, Math.min(3, solidWidth));
        solidHeight = Math.max(1, Math.min(3, solidHeight));
        solidDepth = Math.max(1, Math.min(3, solidDepth));
    }
}
