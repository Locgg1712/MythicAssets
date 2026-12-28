package dev.mythicassets.core.emoji;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.FontImageDefinition;
import dev.mythicassets.core.model.ValidationIssue;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Generates {@code assets/minecraft/font/default.json} with deterministic PUA codepoints
 * starting at {@code U+E000}.
 */
public final class FontJsonGenerator {

    private static final int PUA_START = 0xE000;
    private static final int PUA_END = 0xF7FF;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record FontBuildOutput(byte[] fontJsonBytes, Map<String, String> assignedGlyphs) {
    }

    private FontJsonGenerator() {
    }

    public static FontBuildOutput generate(List<FontImageDefinition> definitions, List<ValidationIssue> issues) {
        return generate(definitions, issues, !definitions.isEmpty());
    }

    public static FontBuildOutput generate(
        List<FontImageDefinition> definitions,
        List<ValidationIssue> issues,
        boolean includeSpaceProvider
    ) {
        if (definitions.isEmpty() && !includeSpaceProvider) {
            return new FontBuildOutput(null, Map.of());
        }

        List<FontImageDefinition> sorted = definitions.stream()
            .sorted(Comparator.comparing(d -> d.id().asString()))
            .toList();

        Set<String> claimedSymbols = new HashSet<>();
        for (FontImageDefinition def : sorted) {
            if (def.explicitSymbol() != null && !def.explicitSymbol().isEmpty()) {
                if (!claimedSymbols.add(def.explicitSymbol())) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_FONT_CONFLICT, def.sourceFile(), "font_images." + def.id().path() + ".symbol",
                        "Trùng ký tự font '" + def.explicitSymbol() + "' tại " + def.id().asString()
                    ));
                }
            }
        }

        int nextCodePoint = PUA_START;
        Map<String, String> assigned = new LinkedHashMap<>();
        JsonArray providers = new JsonArray();

        for (FontImageDefinition def : sorted) {
            String glyph;
            if (def.explicitSymbol() != null && !def.explicitSymbol().isEmpty()) {
                glyph = def.explicitSymbol();
            } else {
                while (nextCodePoint <= PUA_END && claimedSymbols.contains(new String(Character.toChars(nextCodePoint)))) {
                    nextCodePoint++;
                }
                if (nextCodePoint > PUA_END) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_FONT_CONFLICT, def.sourceFile(), "font_images." + def.id().path(),
                        "Hết mã ký tự Private Use Area (U+E000..U+F7FF)."
                    ));
                    break;
                }
                glyph = new String(Character.toChars(nextCodePoint++));
                claimedSymbols.add(glyph);
            }
            assigned.put(def.id().asString(), glyph);

            JsonObject provider = new JsonObject();
            provider.addProperty("type", "bitmap");
            provider.addProperty("file", def.id().namespace() + ":" + def.texture() + ".png");
            provider.addProperty("ascent", def.ascent());
            provider.addProperty("height", def.height());
            JsonArray chars = new JsonArray();
            chars.add(glyph);
            provider.add("chars", chars);
            providers.add(provider);
        }

        if (includeSpaceProvider) {
            providers.add(SpaceFont.buildSpaceProviderJson());
        }

        JsonObject root = new JsonObject();
        root.add("providers", providers);
        return new FontBuildOutput(GSON.toJson(root).getBytes(StandardCharsets.UTF_8), assigned);
    }
}
