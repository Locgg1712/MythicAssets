package dev.mythicassets.paper.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

/**
 * Reflection-only soft-depend hook for Towny.
 */
public final class TownyHook implements ProtectionHook {

    private static final String PLAYER_CACHE_UTIL_CLASS = "com.palmergames.bukkit.towny.utils.PlayerCacheUtil";
    private static final String ACTION_TYPE_CLASS = "com.palmergames.bukkit.towny.object.TownyPermission$ActionType";

    private final BooleanSupplier pluginEnabledCheck;
    private final Logger logger;
    private final AtomicBoolean warnedError = new AtomicBoolean(false);

    public TownyHook() {
        this(null, () -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("Towny");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    public TownyHook(Logger logger) {
        this(logger, () -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("Towny");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    TownyHook(BooleanSupplier pluginEnabledCheck) {
        this(null, pluginEnabledCheck);
    }

    public TownyHook(Logger logger, BooleanSupplier pluginEnabledCheck) {
        this.logger = logger;
        this.pluginEnabledCheck = pluginEnabledCheck;
    }

    @Override
    public String name() {
        return "Towny";
    }

    @Override
    public boolean isAvailable() {
        if (!pluginEnabledCheck.getAsBoolean()) {
            return false;
        }
        try {
            ClassLoader cl = getClass().getClassLoader();
            Class.forName(PLAYER_CACHE_UTIL_CLASS, false, cl);
            Class.forName(ACTION_TYPE_CLASS, false, cl);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public boolean canPlace(Player player, Location location) {
        return checkAction(player, location, "BUILD");
    }

    @Override
    public boolean canBreak(Player player, Location location) {
        return checkAction(player, location, "DESTROY");
    }

    @Override
    public boolean canInteract(Player player, Location location) {
        return checkAction(player, location, "SWITCH");
    }

    private boolean checkAction(Player player, Location location, String actionName) {
        if (!isAvailable() || player == null || location == null || location.getWorld() == null) {
            return true;
        }
        try {
            Class<?> cacheUtil = Class.forName(PLAYER_CACHE_UTIL_CLASS);
            Class<?> actionTypeClass = Class.forName(ACTION_TYPE_CLASS);
            Object actionType = Enum.valueOf(actionTypeClass.asSubclass(Enum.class), actionName);
            Material mat = location.getBlock() == null ? Material.STONE : location.getBlock().getType();

            for (Method m : cacheUtil.getMethods()) {
                if ("getCachePermission".equals(m.getName()) && m.getParameterCount() == 4) {
                    Object allowed = m.invoke(null, player, location, mat, actionType);
                    return Boolean.TRUE.equals(allowed);
                }
            }
            return false;
        } catch (Throwable ex) {
            if (logger != null && warnedError.compareAndSet(false, true)) {
                logger.warning("[MythicAssets] Towny check failed (denying action): " + ex.getMessage());
            }
            return false;
        }
    }
}
