package dev.mythicassets.core.model;

import java.util.Map;
import java.util.Objects;

/**
 * Metadata manifest written alongside every versioned build ZIP.
 */
public record BuildManifest(
    String toolVersion,
    String buildId,
    String targetClientVersion,
    int packFormat,
    String zipSha256,
    String zipSha1,
    long zipSizeBytes,
    int entryCount,
    Map<String, String> fontGlyphs,
    Map<String, String> fileSources
) {
    public BuildManifest {
        Objects.requireNonNull(toolVersion, "toolVersion");
        Objects.requireNonNull(buildId, "buildId");
        Objects.requireNonNull(targetClientVersion, "targetClientVersion");
        Objects.requireNonNull(zipSha256, "zipSha256");
        Objects.requireNonNull(zipSha1, "zipSha1");
        fontGlyphs = fontGlyphs == null ? Map.of() : Map.copyOf(fontGlyphs);
        fileSources = fileSources == null ? Map.of() : Map.copyOf(fileSources);
    }
}
