package dev.mythicassets.paper.api;

import dev.mythicassets.core.model.AssetId;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.Optional;

/**
 * Public service API registered via Bukkit {@code ServicesManager} for integrations
 * such as MythicExpansion.
 */
public interface MythicAssetsApi {

    /**
     * Returns metadata/view if the given logical item ID exists in the active registry.
     */
    Optional<ItemDefinitionView> find(AssetId id);

    /**
     * Creates a fresh {@link ItemStack} instance for the given ID and amount, or empty if unknown.
     */
    Optional<ItemStack> createItem(AssetId id, int amount);

    /**
     * Identifies a logical {@link AssetId} from an item's persistent metadata.
     */
    Optional<AssetId> identify(ItemStack stack);

    /**
     * Looks up the Unicode PUA glyph assigned to a font image ID.
     */
    Optional<String> findFontGlyph(AssetId id);

    /**
     * Replaces {@code :emoji:} and {@code :namespace:emoji:} shortcodes with assigned glyphs.
     */
    String replaceEmojis(String text);

    /**
     * Current active registry version identifier (build ID or {@code empty}).
     */
    String registryVersion();

    /**
     * Active build ID if a versioned build has been applied.
     */
    Optional<String> activeBuildId();

    /**
     * Lists all registered logical item IDs in the active registry.
     */
    Collection<AssetId> listItemIds();

    /**
     * Returns the custom block ID placed at the given block, if any.
     */
    Optional<AssetId> getCustomBlockAt(org.bukkit.block.Block block);

    /**
     * Places a registered custom block at the given location.
     */
    boolean placeCustomBlock(org.bukkit.Location location, AssetId blockId);

    /**
     * Breaks a custom block at the given location, optionally dropping its item.
     */
    boolean breakCustomBlock(org.bukkit.Location location, boolean drop);

    /**
     * Returns the furniture ID associated with the given hitbox entity, if any.
     */
    Optional<AssetId> getFurnitureId(org.bukkit.entity.Entity entity);

    /**
     * Returns the SpaceFont glyph string corresponding to a signed pixel offset.
     */
    String pixelSpace(int pixels);

    default Collection<AssetId> listEffectIds() {
        return java.util.List.of();
    }

    default Collection<AssetId> listBossIds() {
        return java.util.List.of();
    }

    default Collection<AssetId> listEmoteIds() {
        return java.util.List.of();
    }

    default Collection<AssetId> listCosmeticIds() {
        return java.util.List.of();
    }

    default boolean hasUnlockedEmote(java.util.UUID playerId, AssetId emoteId) {
        return false;
    }

    default boolean hasUnlockedCosmetic(java.util.UUID playerId, AssetId cosmeticId) {
        return false;
    }

    default boolean isBetterModelAvailable() {
        return false;
    }

    default boolean isMythicMobsAvailable() {
        return false;
    }

    default Collection<AssetId> listPetIds() {
        return java.util.List.of();
    }

    default Collection<AssetId> listMountIds() {
        return java.util.List.of();
    }

    default boolean hasUnlockedPet(java.util.UUID playerId, AssetId petId) {
        return false;
    }

    default boolean hasUnlockedMount(java.util.UUID playerId, AssetId mountId) {
        return false;
    }

    default boolean isHidingOtherEmotes(java.util.UUID playerId) {
        return false;
    }

    default double getTickP95Ms() {
        return 0.0;
    }

    default Collection<AssetId> listModelIds() {
        return java.util.List.of();
    }

    default boolean isStandaloneModelEngineAvailable() {
        return false;
    }

    default double getPlayerStat(java.util.UUID playerId, String key) {
        return 0.0;
    }

    default void setPlayerStat(java.util.UUID playerId, String key, double value) {
    }

    default double incrementPlayerStat(java.util.UUID playerId, String key, double delta) {
        return 0.0;
    }

    default Collection<AssetId> listEntityIds() {
        return java.util.List.of();
    }

    default boolean isPlayerDisguised(java.util.UUID playerId) {
        return false;
    }

    default Optional<String> getRendererOwner(java.util.UUID entityId) {
        return Optional.empty();
    }

    default int getActiveGroupPoseCount() {
        return 0;
    }

    default String apiVersion() {
        return dev.mythicassets.core.compat.FormatCompatibilityMatrix.API_VERSION;
    }

    default int schemaVersion() {
        return dev.mythicassets.core.MythicAssetsCore.SCHEMA_VERSION;
    }

    default int dataFormatVersion() {
        return dev.mythicassets.core.compat.FormatCompatibilityMatrix.DATA_FORMAT_VERSION;
    }

    default boolean isDataWriteLocked() {
        return false;
    }

    default boolean hasCapability(String capability) {
        if (capability == null || capability.isBlank()) {
            return false;
        }
        return switch (capability.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "standalone_models" -> isStandaloneModelEngineAvailable();
            case "bettermodel" -> isBetterModelAvailable();
            case "mythicmobs" -> isMythicMobsAvailable();
            case "data_write" -> !isDataWriteLocked();
            case "entities", "effects", "wardrobe", "pack_catalog", "i18n",
                 "crops", "worldgen", "ttf_fonts" -> true;
            default -> false;
        };
    }

    default boolean isMainThreadRequired(String operation) {
        if (operation == null || operation.isBlank()) {
            return true;
        }
        return switch (operation.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "find", "list", "listitemids", "listmodelids", "listentityids",
                 "listcropids", "listworldgenids", "listttffontids",
                 "replaceemojis", "findfontglyph", "registryversion", "activebuildid",
                 "hascapability", "apiversion", "schemaversion", "dataformatversion",
                 "isdatawritelocked" -> false;
            default -> true;
        };
    }

    default java.util.Set<String> supportedCapabilities() {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (String cap : java.util.List.of(
            "standalone_models", "bettermodel", "mythicmobs", "data_write",
            "entities", "effects", "wardrobe", "pack_catalog", "i18n",
            "crops", "worldgen", "ttf_fonts"
        )) {
            if (hasCapability(cap)) {
                out.add(cap);
            }
        }
        return java.util.Collections.unmodifiableSet(out);
    }

    default Collection<AssetId> listCropIds() {
        return java.util.List.of();
    }

    default Collection<AssetId> listWorldGenIds() {
        return java.util.List.of();
    }

    default Collection<AssetId> listTtfFontIds() {
        return java.util.List.of();
    }

    default Optional<AssetId> getCropAt(org.bukkit.block.Block block) {
        return Optional.empty();
    }

    default boolean plantCustomCrop(org.bukkit.Location location, AssetId cropId) {
        return false;
    }

    default boolean canTriggerEffect(AssetId effectId) {
        return effectId != null && hasCapability("effects") && listEffectIds().contains(effectId);
    }

    default boolean isModelReady(AssetId modelId) {
        return modelId != null && (isStandaloneModelEngineAvailable() || isBetterModelAvailable())
            && listModelIds().contains(modelId);
    }

    default String getLanguage() {
        return "vi";
    }

    default boolean hasActiveBuild() {
        return activeBuildId().isPresent();
    }

    record ItemDefinitionView(AssetId id, String material, String displayName, String itemModel) {
    }
}
