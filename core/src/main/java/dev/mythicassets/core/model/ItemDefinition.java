package dev.mythicassets.core.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Complete definition of a custom item declared in {@code pack.yml}.
 */
public record ItemDefinition(
    AssetId id,
    String material,
    String displayName,
    List<String> lore,
    String texture,
    AssetId model,
    Integer customModelData,
    Integer maxDurability,
    boolean unbreakable,
    boolean glow,
    boolean hideFlags,
    String dyeColor,
    Map<String, Integer> enchantments,
    List<AttributeSpec> attributes,
    FoodSpec food,
    EquipmentRef equipment,
    List<BehaviorSpec> behaviors,
    String category,
    String sourceFile
) {
    public ItemDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(material, "material");
        material = material.trim().toUpperCase();
        lore = lore == null ? List.of() : List.copyOf(lore);
        enchantments = enchantments == null ? Map.of() : Map.copyOf(enchantments);
        attributes = attributes == null ? List.of() : List.copyOf(attributes);
        behaviors = behaviors == null ? List.of() : List.copyOf(behaviors);
        category = (category == null || category.isBlank()) ? id.namespace() : category;
        sourceFile = sourceFile == null ? "" : sourceFile;
    }

    /**
     * Resolved Minecraft item_model key ({@code namespace:path}).
     */
    public AssetId itemModelKey() {
        if (model != null) {
            return model;
        }
        return AssetId.of(id.namespace(), id.path());
    }
}
