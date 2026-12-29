package dev.mythicassets.core.author;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Pure Java theme/palette recolor utility allowing authors to clone a pack
 * (for example Shadowmancer) into a new visual theme (Ice, Solar, Emerald, or custom
 * hex mappings) while preserving namespace and every logical asset ID.
 */
public final class ThemePaletteSwapper {

    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");

    public enum ThemePreset {
        ICE(orderedMap(
            "#8A2BE2", "#38BDF8",
            "#A855F7", "#7DD3FC",
            "#6B21A8", "#0369A1",
            "#C084FC", "#BAE6FD",
            "#4B0082", "#0C4A6E",
            "#9333EA", "#0EA5E9",
            "#7E22CE", "#0284C7",
            "#9B59B6", "#38BDF8",
            "#6C3483", "#0369A1",
            "#D2B4DE", "#E0F2FE"
        )),
        SOLAR(orderedMap(
            "#8A2BE2", "#F59E0B",
            "#A855F7", "#FBBF24",
            "#6B21A8", "#B45309",
            "#C084FC", "#FDE68A",
            "#4B0082", "#78350F",
            "#9333EA", "#D97706",
            "#7E22CE", "#EA580C",
            "#9B59B6", "#F59E0B",
            "#6C3483", "#B45309",
            "#D2B4DE", "#FEF3C7"
        )),
        EMERALD(orderedMap(
            "#8A2BE2", "#10B981",
            "#A855F7", "#34D399",
            "#6B21A8", "#047857",
            "#C084FC", "#A7F3D0",
            "#4B0082", "#064E3B",
            "#9333EA", "#059669",
            "#7E22CE", "#0D9488",
            "#9B59B6", "#10B981",
            "#6C3483", "#047857",
            "#D2B4DE", "#D1FAE5"
        ));

        private final Map<String, String> colors;

        ThemePreset(Map<String, String> colors) {
            this.colors = colors;
        }

        public Map<String, String> colors() {
            return colors;
        }
    }

    public record RecolorResult(
        boolean success,
        Path outputDir,
        int filesCopied,
        int colorReplacements,
        String message
    ) {
    }

    private ThemePaletteSwapper() {
    }

    public static Map<String, String> parseMappingSpec(String spec) {
        if (spec == null || spec.isBlank()) {
            return Map.of();
        }
        String trimmed = spec.trim();
        for (ThemePreset preset : ThemePreset.values()) {
            if (preset.name().equalsIgnoreCase(trimmed)) {
                return preset.colors();
            }
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (String pair : trimmed.split(",")) {
            String[] parts = pair.trim().split("=");
            if (parts.length != 2) {
                return Map.of();
            }
            String from = normalizeHex(parts[0]);
            String to = normalizeHex(parts[1]);
            if (from == null || to == null) {
                return Map.of();
            }
            map.put(from, to);
        }
        return map.isEmpty() ? Map.of() : Collections.unmodifiableMap(map);
    }

    public static RecolorResult recolorPack(
        Path sourcePackDir,
        Path targetPackDir,
        Map<String, String> colorMap,
        boolean overwrite
    ) {
        if (sourcePackDir == null || targetPackDir == null) {
            return new RecolorResult(false, targetPackDir, 0, 0, "Thiếu đường dẫn pack nguồn hoặc đích.");
        }
        if (!Files.isDirectory(sourcePackDir) || !Files.isRegularFile(sourcePackDir.resolve("pack.yml"))) {
            return new RecolorResult(false, targetPackDir, 0, 0, "Pack nguồn không hợp lệ (thiếu pack.yml).");
        }
        if (colorMap == null || colorMap.isEmpty()) {
            return new RecolorResult(false, targetPackDir, 0, 0, "Bảng màu thay thế rỗng hoặc không hợp lệ.");
        }

        Map<String, String> normalizedMap = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : colorMap.entrySet()) {
            String from = normalizeHex(e.getKey());
            String to = normalizeHex(e.getValue());
            if (from == null || to == null) {
                return new RecolorResult(false, targetPackDir, 0, 0,
                    "Màu hex không hợp lệ (dùng #RRGGBB): " + e.getKey() + "=" + e.getValue());
            }
            normalizedMap.put(from, to);
        }

        Path normSrc = sourcePackDir.toAbsolutePath().normalize();
        Path normDst = targetPackDir.toAbsolutePath().normalize();
        if (normDst.equals(normSrc) || normDst.startsWith(normSrc)) {
            return new RecolorResult(false, normDst, 0, 0,
                "Thư mục đích không được trùng hoặc nằm bên trong thư mục nguồn.");
        }
        if (Files.exists(normDst) && !overwrite) {
            return new RecolorResult(false, normDst, 0, 0,
                "Thư mục đích đã tồn tại (dùng --overwrite để ghi đè).");
        }

        int filesCopied = 0;
        int replacements = 0;
        try {
            if (Files.exists(normDst)) {
                deleteRecursively(normDst);
            }
            Files.createDirectories(normDst);
            try (Stream<Path> walk = Files.walk(normSrc)) {
                for (Path p : walk.toList()) {
                    Path rel = normSrc.relativize(p);
                    Path dst = normDst.resolve(rel);
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(dst);
                    } else if (Files.isRegularFile(p)) {
                        Path parent = dst.getParent();
                        if (parent != null) {
                            Files.createDirectories(parent);
                        }
                        if (rel.toString().equals("pack.yml")) {
                            String original = Files.readString(p, StandardCharsets.UTF_8);
                            ReplaceOutcome outcome = replaceColors(original, normalizedMap);
                            Files.writeString(dst, outcome.text(), StandardCharsets.UTF_8);
                            replacements = outcome.count();
                        } else {
                            Files.copy(p, dst);
                        }
                        filesCopied++;
                    }
                }
            }
            return new RecolorResult(true, normDst, filesCopied, replacements,
                "Đã đổi bảng màu " + filesCopied + " tệp (" + replacements + " màu thay thế) tại " + normDst.getFileName() + ".");
        } catch (IOException ex) {
            return new RecolorResult(false, normDst, filesCopied, replacements,
                "Lỗi khi sao chép/đổi màu pack: " + ex.getMessage());
        }
    }

    private record ReplaceOutcome(String text, int count) {
    }

    private static ReplaceOutcome replaceColors(String content, Map<String, String> normalizedMap) {
        Matcher matcher = HEX_COLOR.matcher(content);
        StringBuffer sb = new StringBuffer();
        int count = 0;
        while (matcher.find()) {
            String found = matcher.group().toUpperCase(Locale.ROOT);
            String replacement = normalizedMap.get(found);
            if (replacement != null) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
                count++;
            } else {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(sb);
        return new ReplaceOutcome(sb.toString(), count);
    }

    private static String normalizeHex(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim().toUpperCase(Locale.ROOT);
        return HEX_COLOR.matcher(trimmed).matches() ? trimmed : null;
    }

    private static void deleteRecursively(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            var paths = walk.sorted((a, b) -> b.compareTo(a)).toList();
            for (Path p : paths) {
                Files.deleteIfExists(p);
            }
        }
    }

    private static Map<String, String> orderedMap(String... kv) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(kv[i].toUpperCase(Locale.ROOT), kv[i + 1].toUpperCase(Locale.ROOT));
        }
        return Collections.unmodifiableMap(map);
    }
}
