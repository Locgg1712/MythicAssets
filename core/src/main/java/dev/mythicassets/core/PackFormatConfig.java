package dev.mythicassets.core;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Centralizes target resource pack format metadata supporting single formats and
 * multi-version ranges across Minecraft 1.21.4 through 26.4.1.
 */
public record PackFormatConfig(
    String targetClientVersion,
    Integer minFormat,
    Integer maxFormat,
    boolean verified,
    String description
) {

    public static final String DEFAULT_DESCRIPTION = "MythicAssets Resource Pack";
    public static final PackFormatConfig UNVERIFIED =
        new PackFormatConfig("1.21.4-26.4.1", null, null, false, DEFAULT_DESCRIPTION);

    public PackFormatConfig {
        Objects.requireNonNull(targetClientVersion, "targetClientVersion");
        if (targetClientVersion.isBlank()) {
            throw new IllegalArgumentException("targetClientVersion must not be blank");
        }
        if (minFormat != null && minFormat <= 0) {
            throw new IllegalArgumentException("minFormat must be positive when set");
        }
        if (maxFormat != null && maxFormat <= 0) {
            throw new IllegalArgumentException("maxFormat must be positive when set");
        }
        if (minFormat != null && maxFormat != null && minFormat > maxFormat) {
            throw new IllegalArgumentException("minFormat (" + minFormat + ") must be <= maxFormat (" + maxFormat + ")");
        }
        if (verified && (minFormat == null || maxFormat == null)) {
            throw new IllegalArgumentException("verified pack format requires minFormat and maxFormat numbers");
        }
        description = (description == null || description.isBlank()) ? DEFAULT_DESCRIPTION : description;
    }

    public PackFormatConfig(String targetClientVersion, Integer packFormat, boolean verified) {
        this(targetClientVersion, packFormat, packFormat, verified, DEFAULT_DESCRIPTION);
    }

    public static PackFormatConfig verified(String targetClientVersion, int packFormat) {
        return new PackFormatConfig(targetClientVersion, packFormat, packFormat, true, DEFAULT_DESCRIPTION);
    }

    public static PackFormatConfig verified(String targetClientVersion, int packFormat, String description) {
        return new PackFormatConfig(targetClientVersion, packFormat, packFormat, true, description);
    }

    public static PackFormatConfig verifiedRange(String targetClientVersion, int minFormat, int maxFormat) {
        return new PackFormatConfig(targetClientVersion, minFormat, maxFormat, true, DEFAULT_DESCRIPTION);
    }

    public static PackFormatConfig verifiedRange(String targetClientVersion, int minFormat, int maxFormat, String description) {
        return new PackFormatConfig(targetClientVersion, minFormat, maxFormat, true, description);
    }

    public Integer packFormat() {
        return maxFormat;
    }

    public OptionalInt resolvedPackFormat() {
        return maxFormat == null ? OptionalInt.empty() : OptionalInt.of(maxFormat);
    }

    public OptionalInt resolvedMinFormat() {
        return minFormat == null ? OptionalInt.empty() : OptionalInt.of(minFormat);
    }

    public OptionalInt resolvedMaxFormat() {
        return maxFormat == null ? OptionalInt.empty() : OptionalInt.of(maxFormat);
    }

    public String eraLabel() {
        if (minFormat == null || maxFormat == null) {
            return "unverified";
        }
        if (minFormat >= MinecraftPackFormats.MODERN_FORMAT_THRESHOLD) {
            return "modern-26x";
        }
        if (maxFormat < MinecraftPackFormats.MODERN_FORMAT_THRESHOLD) {
            return "legacy";
        }
        return "dual-era";
    }
}
