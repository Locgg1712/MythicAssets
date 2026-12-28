package dev.mythicassets.core.zip;

/**
 * Hard safety bounds enforced while reading external/imported ZIP archives.
 */
public record ZipSafetyLimits(
    int maxFiles,
    long maxTotalUncompressedBytes,
    long maxSingleFileBytes,
    double maxCompressionRatio
) {
    public static final ZipSafetyLimits DEFAULT = new ZipSafetyLimits(
        10_000,
        256L * 1024L * 1024L,
        32L * 1024L * 1024L,
        100.0
    );

    public ZipSafetyLimits {
        if (maxFiles <= 0) {
            throw new IllegalArgumentException("maxFiles must be > 0");
        }
        if (maxTotalUncompressedBytes <= 0) {
            throw new IllegalArgumentException("maxTotalUncompressedBytes must be > 0");
        }
        if (maxSingleFileBytes <= 0) {
            throw new IllegalArgumentException("maxSingleFileBytes must be > 0");
        }
        if (maxCompressionRatio <= 0.0) {
            throw new IllegalArgumentException("maxCompressionRatio must be > 0");
        }
    }
}
