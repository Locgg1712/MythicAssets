package dev.mythicassets.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Central registry of Minecraft Java resource pack formats covering 1.21.4 through 26.4.1,
 * plus version normalization and pack.mcmeta range parsing (legacy and modern schemas).
 */
public final class MinecraftPackFormats {

    public static final int MODERN_FORMAT_THRESHOLD = 65;
    public static final int FORMAT_1_21_4 = 46;
    public static final int FORMAT_26_1 = 84;
    public static final int FORMAT_26_2 = 88;
    public static final int FORMAT_26_3 = 97;
    public static final int FORMAT_26_4 = 104;

    public static final String DEFAULT_MIN_CLIENT_VERSION = "1.21.4";
    public static final String DEFAULT_MAX_CLIENT_VERSION = "26.4.1";

    private static final Pattern VERSION_PATTERN = Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)?)");

    private static final Map<String, Integer> VERSION_FORMATS;

    static {
        Map<String, Integer> map = new LinkedHashMap<>();
        // Legacy era (< 65)
        map.put("1.21.4", FORMAT_1_21_4);
        map.put("1.21.5", 55);
        map.put("1.21.6", 63);
        map.put("1.21.7", 64);
        map.put("1.21.8", 64);
        // Modern 1.21.9+ era (>= 65, min_format / max_format)
        map.put("1.21.9", 69);
        map.put("1.21.10", 69);
        map.put("1.21.11", 75);
        // Minecraft 26.x drops
        map.put("26.1", FORMAT_26_1);
        map.put("26.1.1", FORMAT_26_1);
        map.put("26.1.2", FORMAT_26_1);
        map.put("26.2", FORMAT_26_2);
        map.put("26.3", FORMAT_26_3);
        map.put("26.4", FORMAT_26_4);
        map.put("26.4.1", FORMAT_26_4);
        VERSION_FORMATS = Collections.unmodifiableMap(map);
    }

    public record FormatRange(int minFormat, int maxFormat) {
        public FormatRange {
            if (minFormat <= 0) {
                throw new IllegalArgumentException("minFormat must be positive: " + minFormat);
            }
            if (maxFormat < minFormat) {
                throw new IllegalArgumentException("maxFormat (" + maxFormat + ") must be >= minFormat (" + minFormat + ")");
            }
        }

        public boolean overlaps(FormatRange other) {
            return other != null && this.minFormat <= other.maxFormat && other.minFormat <= this.maxFormat;
        }
    }

    private MinecraftPackFormats() {
    }

    public static Map<String, Integer> knownVersionFormats() {
        return VERSION_FORMATS;
    }

    public static String normalizeVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String trimmed = raw.trim();
        Matcher matcher = VERSION_PATTERN.matcher(trimmed);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    public static OptionalInt formatForVersion(String rawVersion) {
        String normalized = normalizeVersion(rawVersion);
        if (normalized.isEmpty()) {
            return OptionalInt.empty();
        }
        Integer exact = VERSION_FORMATS.get(normalized);
        if (exact != null) {
            return OptionalInt.of(exact);
        }
        int firstDot = normalized.indexOf('.');
        int secondDot = firstDot < 0 ? -1 : normalized.indexOf('.', firstDot + 1);
        if (secondDot > 0) {
            String majorMinor = normalized.substring(0, secondDot);
            Integer prefixMatch = VERSION_FORMATS.get(majorMinor);
            if (prefixMatch != null) {
                return OptionalInt.of(prefixMatch);
            }
        }
        return OptionalInt.empty();
    }

    public static PackFormatConfig range26x() {
        return PackFormatConfig.verifiedRange("26.1-26.4.1", FORMAT_26_1, FORMAT_26_4);
    }

    public static PackFormatConfig rangeUniversal() {
        return PackFormatConfig.verifiedRange("1.21.4-26.4.1", FORMAT_1_21_4, FORMAT_26_4);
    }

    public static PackFormatConfig resolveConfig(
        String minVersion,
        String maxVersion,
        int explicitMinFormat,
        int explicitMaxFormat,
        int legacySingleFormat,
        String serverMcVersion,
        String description
    ) {
        String safeDesc = (description == null || description.isBlank())
            ? PackFormatConfig.DEFAULT_DESCRIPTION
            : description;
        String safeMinVer = (minVersion == null || minVersion.isBlank()) ? DEFAULT_MIN_CLIENT_VERSION : minVersion.trim();
        String safeMaxVer = (maxVersion == null || maxVersion.isBlank()) ? DEFAULT_MAX_CLIENT_VERSION : maxVersion.trim();

        if (explicitMinFormat <= 0 && explicitMaxFormat <= 0 && legacySingleFormat > 0) {
            String label = buildLabel(safeMinVer, safeMaxVer, serverMcVersion);
            return PackFormatConfig.verified(label, legacySingleFormat, safeDesc);
        }

        int min;
        if (explicitMinFormat > 0) {
            min = explicitMinFormat;
        } else if ("auto".equalsIgnoreCase(safeMinVer)) {
            min = formatForVersion(serverMcVersion).orElse(FORMAT_1_21_4);
        } else {
            min = formatForVersion(safeMinVer).orElse(FORMAT_1_21_4);
        }

        int max;
        if (explicitMaxFormat > 0) {
            max = explicitMaxFormat;
        } else if ("auto".equalsIgnoreCase(safeMaxVer)) {
            max = formatForVersion(serverMcVersion).orElse(FORMAT_26_4);
        } else {
            max = formatForVersion(safeMaxVer).orElse(FORMAT_26_4);
        }

        if (min > max) {
            max = min;
        }

        String label = buildLabel(safeMinVer, safeMaxVer, serverMcVersion);
        return PackFormatConfig.verifiedRange(label, min, max, safeDesc);
    }

    private static String buildLabel(String minVer, String maxVer, String serverMcVersion) {
        String resolvedMin = "auto".equalsIgnoreCase(minVer) ? normalizeVersion(serverMcVersion) : minVer;
        String resolvedMax = "auto".equalsIgnoreCase(maxVer) ? normalizeVersion(serverMcVersion) : maxVer;
        if (resolvedMin.isBlank()) {
            resolvedMin = DEFAULT_MIN_CLIENT_VERSION;
        }
        if (resolvedMax.isBlank()) {
            resolvedMax = DEFAULT_MAX_CLIENT_VERSION;
        }
        return resolvedMin.equals(resolvedMax) ? resolvedMin : resolvedMin + "-" + resolvedMax;
    }

    /**
     * Parses supported major resource pack format range from either modern {@code min_format}/{@code max_format}
     * (integer or {@code [major, minor]}) or legacy {@code pack_format}/{@code supported_formats}.
     */
    public static Optional<FormatRange> parsePackMcmetaFormats(JsonObject root) {
        if (root == null || !root.has("pack") || !root.get("pack").isJsonObject()) {
            return Optional.empty();
        }
        JsonObject pack = root.getAsJsonObject("pack");

        Integer modernMin = pack.has("min_format") ? extractMajorFormat(pack.get("min_format")) : null;
        Integer modernMax = pack.has("max_format") ? extractMajorFormat(pack.get("max_format")) : null;
        if (modernMin != null || modernMax != null) {
            int min = modernMin != null ? modernMin : modernMax;
            int max = modernMax != null ? modernMax : modernMin;
            if (min > 0 && max >= min) {
                return Optional.of(new FormatRange(min, max));
            }
            if (min > 0 && max > 0) {
                return Optional.of(new FormatRange(Math.min(min, max), Math.max(min, max)));
            }
            return Optional.empty();
        }

        Integer legacySingle = pack.has("pack_format") ? extractPositiveInt(pack.get("pack_format")) : null;
        if (pack.has("supported_formats")) {
            FormatRange supported = parseSupportedFormats(pack.get("supported_formats"));
            if (supported != null) {
                return Optional.of(supported);
            }
        }
        if (legacySingle != null) {
            return Optional.of(new FormatRange(legacySingle, legacySingle));
        }
        return Optional.empty();
    }

    private static FormatRange parseSupportedFormats(JsonElement elem) {
        if (elem == null || elem.isJsonNull()) {
            return null;
        }
        if (elem.isJsonPrimitive() && elem.getAsJsonPrimitive().isNumber()) {
            int v = elem.getAsInt();
            return v > 0 ? new FormatRange(v, v) : null;
        }
        if (elem.isJsonArray()) {
            JsonArray arr = elem.getAsJsonArray();
            if (arr.size() >= 2) {
                Integer a = extractPositiveInt(arr.get(0));
                Integer b = extractPositiveInt(arr.get(1));
                if (a != null && b != null) {
                    return new FormatRange(Math.min(a, b), Math.max(a, b));
                }
            } else if (arr.size() == 1) {
                Integer v = extractPositiveInt(arr.get(0));
                if (v != null) {
                    return new FormatRange(v, v);
                }
            }
            return null;
        }
        if (elem.isJsonObject()) {
            JsonObject obj = elem.getAsJsonObject();
            Integer min = obj.has("min_inclusive") ? extractPositiveInt(obj.get("min_inclusive")) : null;
            Integer max = obj.has("max_inclusive") ? extractPositiveInt(obj.get("max_inclusive")) : null;
            if (min != null && max != null) {
                return new FormatRange(Math.min(min, max), Math.max(min, max));
            }
        }
        return null;
    }

    private static Integer extractMajorFormat(JsonElement elem) {
        if (elem == null || elem.isJsonNull()) {
            return null;
        }
        if (elem.isJsonPrimitive() && elem.getAsJsonPrimitive().isNumber()) {
            int v = elem.getAsInt();
            return v > 0 ? v : null;
        }
        if (elem.isJsonArray()) {
            JsonArray arr = elem.getAsJsonArray();
            if (!arr.isEmpty()) {
                return extractPositiveInt(arr.get(0));
            }
        }
        return null;
    }

    private static Integer extractPositiveInt(JsonElement elem) {
        if (elem == null || elem.isJsonNull() || !elem.isJsonPrimitive() || !elem.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        int v = elem.getAsInt();
        return v > 0 ? v : null;
    }
}
