package dev.mythicassets.core.model;

import java.util.Locale;

/**
 * Defines which block surfaces a custom furniture piece may be placed on.
 */
public record FurniturePlacementSpec(boolean floor, boolean walls, boolean ceiling) {

    public static final FurniturePlacementSpec DEFAULT = new FurniturePlacementSpec(true, false, false);

    public boolean allowsFace(String blockFaceName) {
        if (blockFaceName == null || blockFaceName.isBlank()) {
            return floor;
        }
        return switch (blockFaceName.trim().toUpperCase(Locale.ROOT)) {
            case "UP" -> floor;
            case "DOWN" -> ceiling;
            case "NORTH", "SOUTH", "EAST", "WEST" -> walls;
            default -> floor;
        };
    }
}
