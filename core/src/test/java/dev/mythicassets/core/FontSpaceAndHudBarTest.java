package dev.mythicassets.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.emoji.FontJsonGenerator;
import dev.mythicassets.core.emoji.HudBarRenderer;
import dev.mythicassets.core.emoji.SpaceFont;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.FontImageDefinition;
import dev.mythicassets.core.model.ValidationIssue;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FontSpaceAndHudBarTest {

    @Test
    void spaceFontDecomposesOffsetsAndStaysDisjointFromEmojiPua() {
        assertEquals("", SpaceFont.shift(0));
        Map<String, Integer> advances = SpaceFont.advances();

        for (String glyph : advances.keySet()) {
            int cp = glyph.codePointAt(0);
            assertTrue(cp >= SpaceFont.MIN_CODEPOINT && cp <= SpaceFont.MAX_CODEPOINT,
                "Unexpected SpaceFont codepoint: " + Integer.toHexString(cp));
            assertTrue(cp > 0xF7FF, "SpaceFont must not overlap emoji PUA U+E000..U+F7FF");
        }

        for (int target : new int[] {-256, -133, -8, -1, 1, 7, 25, 300}) {
            String shifted = SpaceFont.shift(target);
            int sum = shifted.chars().map(c -> advances.get(String.valueOf((char) c))).sum();
            assertEquals(target, sum, "Mismatch for shift(" + target + ")");
        }
    }

    @Test
    void emojiReplacerSupportsSpaceShortcodesEvenWithNoBitmaps() {
        EmojiReplacer empty = new EmojiReplacer(Map.of());
        assertEquals(SpaceFont.shift(-8) + "HP" + SpaceFont.shift(12),
            empty.replace(":space_-8:HP:offset_12:"));

        EmojiReplacer combined = new EmojiReplacer(Map.of("ns:orb", "\uE000"));
        assertEquals(SpaceFont.shift(-4) + "\uE000" + SpaceFont.shift(4),
            combined.replace(":space_-4::orb::space_4:"));
    }

    @Test
    void fontJsonGeneratorEmitsSpaceProviderAndRespectsEmptyFlag() {
        List<ValidationIssue> issues = new ArrayList<>();
        FontJsonGenerator.FontBuildOutput none = FontJsonGenerator.generate(List.of(), issues, false);
        assertNull(none.fontJsonBytes());

        FontJsonGenerator.FontBuildOutput spaceOnly = FontJsonGenerator.generate(List.of(), issues, true);
        assertNotNull(spaceOnly.fontJsonBytes());
        JsonObject rootSpace = JsonParser.parseString(new String(spaceOnly.fontJsonBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray providersSpace = rootSpace.getAsJsonArray("providers");
        assertEquals(1, providersSpace.size());
        assertEquals("space", providersSpace.get(0).getAsJsonObject().get("type").getAsString());

        FontImageDefinition def = new FontImageDefinition(
            AssetId.parse("test:icon"), "font/icon", 7, 8, null, "pack.yml"
        );
        FontJsonGenerator.FontBuildOutput withBitmap = FontJsonGenerator.generate(List.of(def), issues, true);
        assertTrue(issues.isEmpty());
        JsonObject root = JsonParser.parseString(new String(withBitmap.fontJsonBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray providers = root.getAsJsonArray("providers");
        assertEquals(2, providers.size());
        boolean hasBitmap = false;
        boolean hasSpace = false;
        for (JsonElement el : providers) {
            String type = el.getAsJsonObject().get("type").getAsString();
            if ("bitmap".equals(type)) hasBitmap = true;
            if ("space".equals(type)) hasSpace = true;
        }
        assertTrue(hasBitmap && hasSpace);
        assertEquals("\uE000", withBitmap.assignedGlyphs().get("test:icon"));
    }

    @Test
    void hudBarRendererRendersMetricsAndCustomRatios() {
        assertEquals("#####.....", HudBarRenderer.renderBars("{bar:#|.|hp|10}", 10, 20, 20, 1, 0f));
        assertEquals("====------", HudBarRenderer.renderBars("{bar:=|-|food|10}", 20, 20, 8, 1, 0f));
        assertEquals("+++--", HudBarRenderer.renderBars("{bar:+|-|exp|5}", 20, 20, 20, 5, 0.6f));
        assertEquals("hhee", HudBarRenderer.renderBars("{bar:h|e|5/10|4}", 0, 20, 0, 1, 0f));
        assertEquals(":heart_full::heart_empty:", HudBarRenderer.renderBars("{bar:heart_full|heart_empty|5/10|2}", 0, 20, 0, 1, 0f));
        assertEquals(":ns:full::ns:empty:", HudBarRenderer.renderBars("{bar::ns:full:|:ns:empty:|1/2|2}", 0, 20, 0, 1, 0f));
    }
}
