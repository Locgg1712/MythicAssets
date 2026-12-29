package dev.mythicassets.paper.hook;

import dev.mythicassets.core.model.CustomBlockDefinition;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Soft-depend region protection contract checked before placing, breaking,
 * or interacting with custom blocks and furniture.
 */
public interface ProtectionHook {

    String name();

    boolean isAvailable();

    boolean canPlace(Player player, Location location);

    boolean canBreak(Player player, Location location);

    boolean canInteract(Player player, Location location);

    default boolean canPlace(Player player, Location location, CustomBlockDefinition block) {
        return canPlace(player, location);
    }

    default boolean canBreak(Player player, Location location, CustomBlockDefinition block) {
        return canBreak(player, location);
    }

    default boolean canInteract(Player player, Location location, CustomBlockDefinition block) {
        return canInteract(player, location);
    }
}
