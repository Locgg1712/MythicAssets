package dev.mythicassets.paper.api.event;

import dev.mythicassets.core.model.AssetId;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired when a player attempts to place a MythicAssets custom furniture piece.
 */
public class FurniturePlaceEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Location location;
    private final AssetId furnitureId;
    private boolean cancelled;

    public FurniturePlaceEvent(Player player, Location location, AssetId furnitureId) {
        this.player = player;
        this.location = location;
        this.furnitureId = furnitureId;
    }

    public Player getPlayer() {
        return player;
    }

    public Location getLocation() {
        return location;
    }

    public AssetId getFurnitureId() {
        return furnitureId;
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
