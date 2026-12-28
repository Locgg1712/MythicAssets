package dev.mythicassets.paper.api;

import dev.mythicassets.core.model.AssetId;
import org.bukkit.inventory.ItemStack;

import java.util.Optional;

/**
 * Planned public API for integrations such as MythicExpansion.
 */
public interface MythicAssetsApi {

    /**
     * Returns metadata/reference if the given logical item ID exists in the active registry.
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
     * Current active registry version identifier.
     */
    String registryVersion();

    record ItemDefinitionView(AssetId id, String material, String displayName, String itemModel) {
    }
}
