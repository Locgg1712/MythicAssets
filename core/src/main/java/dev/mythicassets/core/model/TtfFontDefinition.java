package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Definition of a TrueType ({@code .ttf}) or OpenType ({@code .otf}) custom font packaged
 * under {@code assets/<ns>/font/}.
 */
public record TtfFontDefinition(
    AssetId id,
    String file,
    double size,
    double oversample,
    double shiftX,
    double shiftY,
    String skip,
    boolean includeDefaultFallback,
    String sourceFile
) {
    public TtfFontDefinition {
        Objects.requireNonNull(id, "id");
        if (file == null || file.isBlank()) {
            throw new IllegalArgumentException("file must not be blank");
        }
        size = Double.isFinite(size) && size > 0.0 ? size : 11.0;
        oversample = Double.isFinite(oversample) && oversample >= 1.0 ? oversample : 1.0;
        shiftX = Double.isFinite(shiftX) ? shiftX : 0.0;
        shiftY = Double.isFinite(shiftY) ? shiftY : 0.0;
        skip = skip == null ? "" : skip;
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
