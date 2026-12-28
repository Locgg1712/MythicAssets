package dev.mythicassets.paper.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired synchronously on the main thread after MythicAssets loads, applies, or rolls back
 * an active registry version.
 */
public final class MythicAssetsRegistryReloadEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String previousBuildId;
    private final String activeBuildId;
    private final String registryVersion;

    public MythicAssetsRegistryReloadEvent(String previousBuildId, String activeBuildId, String registryVersion) {
        this.previousBuildId = previousBuildId;
        this.activeBuildId = activeBuildId;
        this.registryVersion = registryVersion;
    }

    public String getPreviousBuildId() {
        return previousBuildId;
    }

    public String getActiveBuildId() {
        return activeBuildId;
    }

    public String getRegistryVersion() {
        return registryVersion;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
