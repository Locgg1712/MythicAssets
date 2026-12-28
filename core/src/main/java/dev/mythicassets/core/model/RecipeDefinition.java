package dev.mythicassets.core.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Custom crafting, smelting, stonecutting, or smithing recipe definition.
 */
public record RecipeDefinition(
    AssetId id,
    RecipeType type,
    String result,
    int resultAmount,
    List<String> pattern,
    Map<Character, String> key,
    List<String> ingredients,
    String template,
    String base,
    String addition,
    float experience,
    int cookingTime,
    String sourceFile
) {
    public enum RecipeType {
        SHAPED,
        SHAPELESS,
        FURNACE,
        BLASTING,
        SMOKING,
        STONECUTTING,
        SMITHING
    }

    public RecipeDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(result, "result");
        resultAmount = resultAmount <= 0 ? 1 : resultAmount;
        pattern = pattern == null ? List.of() : List.copyOf(pattern);
        key = key == null ? Map.of() : Map.copyOf(key);
        ingredients = ingredients == null ? List.of() : List.copyOf(ingredients);
        cookingTime = cookingTime <= 0 ? 200 : cookingTime;
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
