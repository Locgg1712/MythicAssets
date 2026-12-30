package dev.mythicassets.paper.api.event;

import dev.mythicassets.core.model.AssetId;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired when a player interacts with a MythicAssets custom NPC entity so external
 * quest/dialogue plugins can hook into progress and rewards (§8).
 */
public final class MythicNpcInteractEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final AssetId entityId;
    private final Entity entity;
    private final String questHookId;
    private final String greetingMessage;
    private boolean cancelled;

    public MythicNpcInteractEvent(
        Player player,
        AssetId entityId,
        Entity entity,
        String questHookId,
        String greetingMessage
    ) {
        this.player = player;
        this.entityId = entityId;
        this.entity = entity;
        this.questHookId = questHookId;
        this.greetingMessage = greetingMessage;
    }

    public Player getPlayer() {
        return player;
    }

    public AssetId getEntityId() {
        return entityId;
    }

    public Entity getEntity() {
        return entity;
    }

    public String getQuestHookId() {
        return questHookId;
    }

    public String getGreetingMessage() {
        return greetingMessage;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
