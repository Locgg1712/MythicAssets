package dev.mythicassets.paper.api.event;

import dev.mythicassets.core.model.AssetId;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired when a MythicAssets custom block is about to be broken.
 */
public class CustomBlockBreakEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Block block;
    private final AssetId blockId;
    private boolean dropItems;
    private boolean cancelled;

    public CustomBlockBreakEvent(Player player, Block block, AssetId blockId, boolean dropItems) {
        this.player = player;
        this.block = block;
        this.blockId = blockId;
        this.dropItems = dropItems;
    }

    /**
     * Returns the breaking player, or {@code null} when broken via API.
     */
    public Player getPlayer() {
        return player;
    }

    public Block getBlock() {
        return block;
    }

    public AssetId getBlockId() {
        return blockId;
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
