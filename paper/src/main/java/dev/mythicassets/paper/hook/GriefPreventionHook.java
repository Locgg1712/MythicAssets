package dev.mythicassets.paper.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

/**
 * Reflection-only soft-depend hook for GriefPrevention.
 */
public final class GriefPreventionHook implements ProtectionHook {

    private static final String GP_CLASS = "me.ryanhamshire.GriefPrevention.GriefPrevention";
    private static final String CLAIM_PERM_CLASS = "me.ryanhamshire.GriefPrevention.ClaimPermission";

    private final BooleanSupplier pluginEnabledCheck;
    private final Logger logger;
    private final AtomicBoolean warnedError = new AtomicBoolean(false);

    public GriefPreventionHook() {
        this(null, () -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("GriefPrevention");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    public GriefPreventionHook(Logger logger) {
        this(logger, () -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("GriefPrevention");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    GriefPreventionHook(BooleanSupplier pluginEnabledCheck) {
        this(null, pluginEnabledCheck);
    }

    public GriefPreventionHook(Logger logger, BooleanSupplier pluginEnabledCheck) {
        this.logger = logger;
        this.pluginEnabledCheck = pluginEnabledCheck;
    }

    @Override
    public String name() {
        return "GriefPrevention";
    }

    @Override
    public boolean isAvailable() {
        if (!pluginEnabledCheck.getAsBoolean()) {
            return false;
        }
        try {
            Class.forName(GP_CLASS, false, getClass().getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public boolean canPlace(Player player, Location location) {
        return checkClaim(player, location, true);
    }

    @Override
    public boolean canBreak(Player player, Location location) {
        return checkClaim(player, location, true);
    }

    @Override
    public boolean canInteract(Player player, Location location) {
        return checkClaim(player, location, false);
    }

    private boolean checkClaim(Player player, Location location, boolean buildAction) {
        if (!isAvailable() || player == null || location == null || location.getWorld() == null) {
            return true;
        }
        try {
            Class<?> gpClass = Class.forName(GP_CLASS);
            Field instanceField = gpClass.getField("instance");
            Object gp = instanceField.get(null);
            if (gp == null) {
                return true;
            }
            Object dataStore = gpClass.getField("dataStore").get(gp);
            if (dataStore == null) {
                return true;
            }

            Object claim = null;
            for (Method m : dataStore.getClass().getMethods()) {
                if ("getClaimAt".equals(m.getName()) && m.getParameterCount() == 3) {
                    claim = m.invoke(dataStore, location, Boolean.FALSE, null);
                    break;
                }
            }
            if (claim == null) {
                return true;
            }

            // Respect ignoreClaims admin mode
            try {
                Method getPlayerData = dataStore.getClass().getMethod("getPlayerData", UUID.class);
                Object playerData = getPlayerData.invoke(dataStore, player.getUniqueId());
                if (playerData != null) {
                    Field ignoreField = playerData.getClass().getField("ignoreClaims");
                    if (Boolean.TRUE.equals(ignoreField.get(playerData))) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {
            }

            // Prefer GriefPrevention 16.18+ checkPermission if available
            try {
                Class<?> permClass = Class.forName(CLAIM_PERM_CLASS);
                Object permValue = Enum.valueOf(permClass.asSubclass(Enum.class), buildAction ? "Build" : "Access");
                for (Method m : claim.getClass().getMethods()) {
                    if ("checkPermission".equals(m.getName()) && m.getParameterCount() == 3) {
                        Object denial = m.invoke(claim, player, permValue, null);
                        return denial == null;
                    }
                }
            } catch (Throwable ignored) {
            }

            if (buildAction) {
                Method allowBuild = claim.getClass().getMethod("allowBuild", Player.class, Material.class);
                return allowBuild.invoke(claim, player, Material.STONE) == null;
            } else {
                Method allowAccess = claim.getClass().getMethod("allowAccess", Player.class);
                return allowAccess.invoke(claim, player) == null;
            }
        } catch (Throwable ex) {
            if (logger != null && warnedError.compareAndSet(false, true)) {
                logger.warning("[MythicAssets] GriefPrevention check failed (denying action): " + ex.getMessage());
            }
            return false;
        }
    }
}
