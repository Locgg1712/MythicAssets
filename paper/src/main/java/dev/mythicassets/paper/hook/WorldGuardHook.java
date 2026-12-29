package dev.mythicassets.paper.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

/**
 * Reflection-only soft-depend hook for WorldGuard 7.
 * Compiles and loads cleanly even when WorldGuard is not installed.
 */
public final class WorldGuardHook implements ProtectionHook {

    private static final String WG_CLASS = "com.sk89q.worldguard.WorldGuard";
    private static final String WG_PLUGIN_CLASS = "com.sk89q.worldguard.bukkit.WorldGuardPlugin";
    private static final String BUKKIT_ADAPTER_CLASS = "com.sk89q.worldedit.bukkit.BukkitAdapter";
    private static final String FLAGS_CLASS = "com.sk89q.worldguard.protection.flags.Flags";
    private static final String STATE_FLAG_CLASS = "com.sk89q.worldguard.protection.flags.StateFlag";

    private final BooleanSupplier pluginEnabledCheck;
    private final Logger logger;
    private final AtomicBoolean warnedError = new AtomicBoolean(false);

    public WorldGuardHook() {
        this(null, () -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    public WorldGuardHook(Logger logger) {
        this(logger, () -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    WorldGuardHook(BooleanSupplier pluginEnabledCheck) {
        this(null, pluginEnabledCheck);
    }

    public WorldGuardHook(Logger logger, BooleanSupplier pluginEnabledCheck) {
        this.logger = logger;
        this.pluginEnabledCheck = pluginEnabledCheck;
    }

    @Override
    public String name() {
        return "WorldGuard";
    }

    @Override
    public boolean isAvailable() {
        if (!pluginEnabledCheck.getAsBoolean()) {
            return false;
        }
        try {
            ClassLoader cl = getClass().getClassLoader();
            Class.forName(WG_CLASS, false, cl);
            Class.forName(WG_PLUGIN_CLASS, false, cl);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public boolean canPlace(Player player, Location location) {
        return queryFlag(player, location, "BLOCK_PLACE", true);
    }

    @Override
    public boolean canBreak(Player player, Location location) {
        return queryFlag(player, location, "BLOCK_BREAK", true);
    }

    @Override
    public boolean canInteract(Player player, Location location) {
        return queryFlag(player, location, "INTERACT", false);
    }

    private boolean queryFlag(Player player, Location location, String flagFieldName, boolean useTestBuild) {
        if (!isAvailable() || player == null || location == null || location.getWorld() == null) {
            return true;
        }
        try {
            Class<?> wgClass = Class.forName(WG_CLASS);
            Class<?> wgPluginClass = Class.forName(WG_PLUGIN_CLASS);
            Class<?> adapterClass = Class.forName(BUKKIT_ADAPTER_CLASS);
            Class<?> flagsClass = Class.forName(FLAGS_CLASS);
            Class<?> stateFlagClass = Class.forName(STATE_FLAG_CLASS);

            Object wgInstance = wgClass.getMethod("getInstance").invoke(null);
            Object platform = wgClass.getMethod("getPlatform").invoke(wgInstance);
            Object wgPlugin = wgPluginClass.getMethod("inst").invoke(null);
            Object localPlayer = wgPluginClass.getMethod("wrapPlayer", Player.class).invoke(wgPlugin, player);
            Object weWorld = adapterClass.getMethod("adapt", World.class).invoke(null, location.getWorld());
            Object weLoc = adapterClass.getMethod("adapt", Location.class).invoke(null, location);

            Object sessionManager = platform.getClass().getMethod("getSessionManager").invoke(platform);
            for (Method m : sessionManager.getClass().getMethods()) {
                if ("hasBypass".equals(m.getName()) && m.getParameterCount() == 2) {
                    Object bypassed = m.invoke(sessionManager, localPlayer, weWorld);
                    if (Boolean.TRUE.equals(bypassed)) {
                        return true;
                    }
                    break;
                }
            }

            Object regionContainer = platform.getClass().getMethod("getRegionContainer").invoke(platform);
            Object query = regionContainer.getClass().getMethod("createQuery").invoke(regionContainer);
            Field flagField = flagsClass.getField(flagFieldName);
            Object flag = flagField.get(null);
            Object flagArray = Array.newInstance(stateFlagClass, 1);
            Array.set(flagArray, 0, flag);

            String methodName = useTestBuild ? "testBuild" : "testState";
            for (Method m : query.getClass().getMethods()) {
                if (methodName.equals(m.getName()) && m.getParameterCount() == 3) {
                    Object res = m.invoke(query, weLoc, localPlayer, flagArray);
                    return Boolean.TRUE.equals(res);
                }
            }
            return false;
        } catch (Throwable ex) {
            if (logger != null && warnedError.compareAndSet(false, true)) {
                logger.warning("[MythicAssets] WorldGuard check failed (denying action): " + ex.getMessage());
            }
            return false;
        }
    }
}
