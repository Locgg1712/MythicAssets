package dev.mythicassets.paper.compat;

import dev.mythicassets.core.MinecraftPackFormats;
import dev.mythicassets.core.PackFormatConfig;
import org.bukkit.Bukkit;

import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects and classifies the running Paper server's Minecraft version to guide
 * pack format validation and compatibility diagnostics across 1.21.4–26.4.1+.
 */
public final class PaperRuntimeCompat {

    public enum SupportTier {
        MODERN_26X,
        LEGACY_1_21_4_PLUS,
        UNSUPPORTED_OLD,
        UNKNOWN
    }

    private static final Pattern SEMVER_PATTERN = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    private PaperRuntimeCompat() {
    }

    public static String detectServerMinecraftVersion() {
        try {
            if (Bukkit.getServer() == null) {
                return "unknown";
            }
            String raw = Bukkit.getMinecraftVersion();
            String normalized = MinecraftPackFormats.normalizeVersion(raw);
            return normalized.isBlank() ? "unknown" : normalized;
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    public static SupportTier classifyVersion(String rawVersion) {
        String normalized = MinecraftPackFormats.normalizeVersion(rawVersion);
        if (normalized.isBlank() || "unknown".equalsIgnoreCase(normalized)) {
            return SupportTier.UNKNOWN;
        }
        Matcher matcher = SEMVER_PATTERN.matcher(normalized);
        if (!matcher.find()) {
            return SupportTier.UNKNOWN;
        }
        int major = Integer.parseInt(matcher.group(1));
        int minor = Integer.parseInt(matcher.group(2));
        int patch = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));

        if (major >= 26) {
            return SupportTier.MODERN_26X;
        }
        if (major == 1 && (minor > 21 || (minor == 21 && patch >= 4))) {
            return SupportTier.LEGACY_1_21_4_PLUS;
        }
        return SupportTier.UNSUPPORTED_OLD;
    }

    public static boolean isServerCoveredByPack(String serverMcVersion, PackFormatConfig packConfig) {
        if (packConfig == null) {
            return true;
        }
        OptionalInt serverFormatOpt = MinecraftPackFormats.formatForVersion(serverMcVersion);
        OptionalInt minOpt = packConfig.resolvedMinFormat();
        OptionalInt maxOpt = packConfig.resolvedMaxFormat();
        if (serverFormatOpt.isEmpty() || minOpt.isEmpty() || maxOpt.isEmpty()) {
            return true;
        }
        int serverFormat = serverFormatOpt.getAsInt();
        return minOpt.getAsInt() <= serverFormat && serverFormat <= maxOpt.getAsInt();
    }
}
