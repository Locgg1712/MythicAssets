package dev.mythicassets.core.emoji;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces {@code :namespace:name:} and unambiguous {@code :name:} shortcodes with font glyphs.
 */
public final class EmojiReplacer implements FontReplacer {

    private static final Pattern SHORTCODE_PATTERN = Pattern.compile(":([a-z0-9_.-]+(?::[a-z0-9_./-]+)?):");

    private final Map<String, String> byFullId;
    private final Map<String, String> uniqueByShortName;

    public EmojiReplacer(Map<String, String> fontGlyphs) {
        this.byFullId = fontGlyphs == null ? Map.of() : Map.copyOf(fontGlyphs);
        Map<String, String> candidates = new HashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        for (Map.Entry<String, String> entry : this.byFullId.entrySet()) {
            String full = entry.getKey();
            int colon = full.indexOf(':');
            if (colon >= 0) {
                String shortName = full.substring(colon + 1);
                counts.merge(shortName, 1, Integer::sum);
                candidates.put(shortName, entry.getValue());
            }
        }
        Map<String, String> unique = new HashMap<>();
        for (Map.Entry<String, String> entry : candidates.entrySet()) {
            if (counts.getOrDefault(entry.getKey(), 0) == 1) {
                unique.put(entry.getKey(), entry.getValue());
            }
        }
        this.uniqueByShortName = unique;
    }

    @Override
    public String replace(String input) {
        if (input == null || input.isEmpty() || input.indexOf(':') < 0) {
            return input;
        }
        Matcher matcher = SHORTCODE_PATTERN.matcher(input);
        StringBuilder sb = new StringBuilder(input.length());
        while (matcher.find()) {
            String token = matcher.group(1);
            String replacement = resolveSpaceShortcode(token);
            if (replacement == null && !byFullId.isEmpty()) {
                replacement = token.contains(":") ? byFullId.get(token) : uniqueByShortName.get(token);
            }
            if (replacement != null) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
            } else {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String resolveSpaceShortcode(String token) {
        String numPart = null;
        if (token.startsWith("space_")) {
            numPart = token.substring("space_".length());
        } else if (token.startsWith("offset_")) {
            numPart = token.substring("offset_".length());
        }
        if (numPart == null || numPart.isEmpty()) {
            return null;
        }
        try {
            return SpaceFont.shift(Integer.parseInt(numPart));
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
