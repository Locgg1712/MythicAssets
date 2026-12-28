package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Custom bitmap font image / emoji glyph definition.
 */
public record FontImageDefinition(
    AssetId id,
    String texture,
    int ascent,
    int height,
    String explicitSymbol,
    String sourceFile
) {
    public FontImageDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(texture, "texture");
        if (height <= 0) {
            height = 8;
        }
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
