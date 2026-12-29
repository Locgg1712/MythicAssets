package dev.mythicassets.paper.hook;

import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.paper.item.TextFormatter;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Coordinates all active {@link ProtectionHook} instances with reload/shutdown lifecycle
 * and user notification on denial.
 */
public final class ProtectionService {

    public static final String DEFAULT_DENY_MESSAGE = "&cBạn không có quyền thao tác ở khu vực được bảo vệ này.";

    private volatile boolean enabled;
    private volatile List<ProtectionHook> hooks;
    private volatile String denyMessage;

    public ProtectionService(boolean enabled, List<ProtectionHook> hooks, String denyMessage) {
        this.enabled = enabled;
        this.hooks = hooks == null ? List.of() : List.copyOf(hooks);
        this.denyMessage = denyMessage == null ? "" : denyMessage;
    }

    public static ProtectionService allowAll() {
        return new ProtectionService(false, List.of(), "");
    }

    public boolean canPlace(Player player, Location location) {
        return canPlace(player, location, null);
    }

    public boolean canPlace(Player player, Location location, CustomBlockDefinition block) {
        if (!enabled || hooks.isEmpty()) {
            return true;
        }
        for (ProtectionHook hook : hooks) {
            if (!hook.canPlace(player, location, block)) {
                return false;
            }
        }
        return true;
    }

    public boolean canBreak(Player player, Location location) {
        return canBreak(player, location, null);
    }

    public boolean canBreak(Player player, Location location, CustomBlockDefinition block) {
        if (!enabled || hooks.isEmpty()) {
            return true;
        }
        for (ProtectionHook hook : hooks) {
            if (!hook.canBreak(player, location, block)) {
                return false;
            }
        }
        return true;
    }

    public boolean canInteract(Player player, Location location) {
        return canInteract(player, location, null);
    }

    public boolean canInteract(Player player, Location location, CustomBlockDefinition block) {
        if (!enabled || hooks.isEmpty()) {
            return true;
        }
        for (ProtectionHook hook : hooks) {
            if (!hook.canInteract(player, location, block)) {
                return false;
            }
        }
        return true;
    }

    public boolean canPlaceOrNotify(Player player, Location location) {
        return canPlaceOrNotify(player, location, null);
    }

    public boolean canPlaceOrNotify(Player player, Location location, CustomBlockDefinition block) {
        boolean allowed = canPlace(player, location, block);
        if (!allowed) {
            notifyDenied(player);
        }
        return allowed;
    }

    public boolean canBreakOrNotify(Player player, Location location) {
        return canBreakOrNotify(player, location, null);
    }

    public boolean canBreakOrNotify(Player player, Location location, CustomBlockDefinition block) {
        boolean allowed = canBreak(player, location, block);
        if (!allowed) {
            notifyDenied(player);
        }
        return allowed;
    }

    public boolean canInteractOrNotify(Player player, Location location) {
        return canInteractOrNotify(player, location, null);
    }

    public boolean canInteractOrNotify(Player player, Location location, CustomBlockDefinition block) {
        boolean allowed = canInteract(player, location, block);
        if (!allowed) {
            notifyDenied(player);
        }
        return allowed;
    }

    public List<String> activeHookNames() {
        if (!enabled) {
            return List.of();
        }
        return hooks.stream().map(ProtectionHook::name).toList();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void reload(boolean enabled, List<ProtectionHook> hooks, String denyMessage) {
        this.enabled = enabled;
        this.hooks = hooks == null ? List.of() : List.copyOf(hooks);
        this.denyMessage = denyMessage == null ? "" : denyMessage;
    }

    public void shutdown() {
        this.enabled = false;
        this.hooks = List.of();
    }

    private void notifyDenied(Player player) {
        String msg = this.denyMessage;
        if (player != null && msg != null && !msg.isBlank()) {
            player.sendMessage(TextFormatter.format(msg, null));
        }
    }
}
