package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * First-party resource pack overlay declared in {@code pack.yml} for version-specific assets.
 */
public record PackOverlaySpec(String directory, int minFormat, int maxFormat) {
    public PackOverlaySpec {
        Objects.requireNonNull(directory, "directory");
        directory = directory.trim().replace('\\', '/');
        if (minFormat <= 0) {
            minFormat = 1;
        }
        if (maxFormat < minFormat) {
            maxFormat = minFormat;
        }
    }
}
