package dev.mythicassets.core;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Centralizes target resource pack format metadata.
 * Format numbers are kept explicitly unverified until confirmed on the target client.
 */
public record PackFormatConfig(String targetClientVersion, Integer packFormat, boolean verified) {

    public static final PackFormatConfig UNVERIFIED = new PackFormatConfig("26.3", null, false);

    public PackFormatConfig {
        Objects.requireNonNull(targetClientVersion, "targetClientVersion");
        if (targetClientVersion.isBlank()) {
            throw new IllegalArgumentException("targetClientVersion must not be blank");
        }
        if (packFormat != null && packFormat <= 0) {
            throw new IllegalArgumentException("packFormat must be positive when set");
        }
        if (verified && packFormat == null) {
            throw new IllegalArgumentException("verified pack format requires a packFormat number");
        }
    }

    public static PackFormatConfig verified(String targetClientVersion, int packFormat) {
        return new PackFormatConfig(targetClientVersion, packFormat, true);
    }

    public OptionalInt resolvedPackFormat() {
        return packFormat == null ? OptionalInt.empty() : OptionalInt.of(packFormat);
    }
}
