package dev.mythicassets.core.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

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
    String sourceFile,
    ItemGraphicsSpec graphics,
    ItemComponentsSpec components
) {
    public ItemDefinition(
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
        this(
            id, material, displayName, lore, texture, model, customModelData, maxDurability,
            unbreakable, glow, hideFlags, dyeColor, enchantments, attributes, food, equipment,
            behaviors, category, sourceFile, null, null
        );
    }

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
     * Resolved Minecraft {@code minecraft:item_model} component key pointing to
     * {@code assets/<namespace>/items/<path>.json}.
     */
    public AssetId itemModelKey() {
        return AssetId.of(id.namespace(), id.path());
    }

    /**
     * Resolved model asset key pointing to {@code assets/<namespace>/models/<path>.json},
     * referenced inside {@code assets/<namespace>/items/<path>.json}.
     */
    public AssetId modelAssetKey() {
        if (model != null) {
            return model;
        }
        if (texture != null && !texture.isBlank()) {
            return AssetId.of(id.namespace(), texture);
        }
        return AssetId.of(id.namespace(), id.path());
    }

    /**
     * Deterministic 16-hex-char SHA-256 fingerprint of gameplay and visual item properties
     * used by {@code ItemAutoUpdater} to detect outdated items inside player inventories.
     */
    public String contentFingerprint() {
        StringBuilder sb = new StringBuilder();
        sb.append(id.asString()).append('|')
            .append(material).append('|')
            .append(displayName == null ? "" : displayName).append('|')
            .append(lore).append('|')
            .append(itemModelKey().asString()).append('|')
            .append(modelAssetKey().asString()).append('|')
            .append(customModelData).append('|')
            .append(maxDurability).append('|')
            .append(unbreakable).append('|')
            .append(glow).append('|')
            .append(hideFlags).append('|')
            .append(dyeColor).append('|')
            .append(new TreeMap<>(enchantments)).append('|')
            .append(attributes).append('|')
            .append(food).append('|')
            .append(equipment).append('|')
            .append(graphics).append('|')
            .append(components);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(sb.toString().getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Missing SHA-256", ex);
        }
    }
}
