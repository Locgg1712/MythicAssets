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

    record ItemDefinitionView(AssetId id, String material, String displayName, String itemModel) {
    }
}
