package dev.mythicassets.core.emoji;

import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Negative and positive pixel-shift font engine using dedicated Private Use Area
 * codepoints in {@code U+F801..U+F82D} (disjoint from auto-assigned emoji glyphs
 * in {@code U+E000..U+F7FF}).
 */
public final class SpaceFont {

    public static final int MIN_CODEPOINT = 0xF801;
    public static final int MAX_CODEPOINT = 0xF82D;
    public static final int MAX_SHIFT = 1024;

    private static final int[] MAGNITUDES = {256, 128, 64, 32, 16, 8, 4, 2, 1};
    private static final char[] NEG_CHARS = {
        '\uF80D', '\uF80C', '\uF80B', '\uF80A', '\uF809', '\uF808', '\uF804', '\uF802', '\uF801'
    };
    private static final char[] POS_CHARS = {
        '\uF82D', '\uF82C', '\uF82B', '\uF82A', '\uF829', '\uF828', '\uF824', '\uF822', '\uF821'
    };

    private static final Map<String, Integer> ADVANCES;

    static {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = MAGNITUDES.length - 1; i >= 0; i--) {
            map.put(String.valueOf(NEG_CHARS[i]), -MAGNITUDES[i]);
        }
        for (int i = MAGNITUDES.length - 1; i >= 0; i--) {
            map.put(String.valueOf(POS_CHARS[i]), MAGNITUDES[i]);
        }
        ADVANCES = Collections.unmodifiableMap(map);
    }

    private SpaceFont() {
    }

    /**
     * Returns an unmodifiable deterministic map of single-char shift glyphs to integer pixel advances.
     */
    public static Map<String, Integer> advances() {
        return ADVANCES;
    }

    /**
     * Decomposes any signed integer pixel offset (clamped to {@code [-1024, 1024]})
     * greedily into the minimal sequence of power-of-two shift codepoints.
     */
    public static String shift(int pixels) {
        int clamped = Math.max(-MAX_SHIFT, Math.min(MAX_SHIFT, pixels));
        if (clamped == 0) {
            return "";
        }
        boolean negative = clamped < 0;
        int remaining = negative ? -clamped : clamped;
        char[] glyphs = negative ? NEG_CHARS : POS_CHARS;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < MAGNITUDES.length && remaining > 0; i++) {
            int mag = MAGNITUDES[i];
            while (remaining >= mag) {
                sb.append(glyphs[i]);
                remaining -= mag;
            }
        }
        return sb.toString();
    }

    /**
     * Builds the Minecraft {@code "type": "space"} font provider JSON object.
     */
    public static JsonObject buildSpaceProviderJson() {
        JsonObject provider = new JsonObject();
        provider.addProperty("type", "space");
        JsonObject advancesJson = new JsonObject();
        for (Map.Entry<String, Integer> entry : ADVANCES.entrySet()) {
            advancesJson.addProperty(entry.getKey(), entry.getValue());
        }
        provider.add("advances", advancesJson);
        return provider;
    }
}
