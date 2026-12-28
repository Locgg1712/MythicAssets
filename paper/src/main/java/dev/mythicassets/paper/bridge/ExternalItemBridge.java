package dev.mythicassets.paper.bridge;

import org.bukkit.inventory.ItemStack;

import java.util.Optional;
import java.util.Set;

/**
 * Optional soft-integration interface for reading items from external asset plugins
 * without creating compile-time or runtime hard dependencies.
 */
public interface ExternalItemBridge {
    boolean isAvailable();

    Optional<ItemStack> resolveItem(String namespacedId);

    Set<String> listKnownIds();
}
