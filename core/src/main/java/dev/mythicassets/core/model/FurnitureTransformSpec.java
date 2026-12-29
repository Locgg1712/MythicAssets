package dev.mythicassets.core.model;

import java.util.Locale;

/**
 * Display transformation settings for {@code ItemDisplay}-backed furniture.
 */
public record FurnitureTransformSpec(
    String displayTransform,
    double tx,
    double ty,
    double tz,
    double rotX,
    double rotY,
    double rotZ,
    boolean autoUpdateInWorld
) {
    public static final FurnitureTransformSpec DEFAULT = new FurnitureTransformSpec("FIXED", 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false);

    public FurnitureTransformSpec {
        displayTransform = (displayTransform == null || displayTransform.isBlank())
            ? "FIXED"
            : displayTransform.trim().toUpperCase(Locale.ROOT);
    }
}
