package dev.mythicassets.paper.api.event;

import dev.mythicassets.core.model.AssetId;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired when a MythicAssets custom furniture piece is about to be broken.
 */
public class FurnitureBreakEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Location location;
    private final AssetId furnitureId;
    private boolean dropItems;
    private boolean cancelled;

    public FurnitureBreakEvent(Player player, Location location, AssetId furnitureId, boolean dropItems) {
        this.player = player;
        this.location = location;
        this.furnitureId = furnitureId;
        this.dropItems = dropItems;
    }

    /**
     * Returns the breaking player, or {@code null} when broken via API.
     */
    public Player getPlayer() {
        return player;
    }

    public Location getLocation() {
        return location;
    }

    public AssetId getFurnitureId() {
        return furnitureId;
    }

    public boolean isDropItems() {
        return dropItems;
    }

    public void setDropItems(boolean dropItems) {
        this.dropItems = dropItems;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
