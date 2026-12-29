package dev.mythicassets.paper.hook;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Reflection-only soft-depend hook for MythicMobs (zero hard dependency, zero shading).
 */
public final class MythicMobsHook {

    private static final String MYTHIC_BUKKIT_CLASS = "io.lumine.mythic.bukkit.MythicBukkit";

    private final BooleanSupplier enabledCheck;

    public MythicMobsHook() {
        this(() -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("MythicMobs");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    public MythicMobsHook(BooleanSupplier enabledCheck) {
        this.enabledCheck = enabledCheck;
    }

    public boolean isAvailable() {
        if (!enabledCheck.getAsBoolean()) {
            return false;
        }
        try {
            Class.forName(MYTHIC_BUKKIT_CLASS, false, getClass().getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public Optional<String> getMythicMobId(Entity entity) {
        if (!isAvailable() || entity == null) {
            return Optional.empty();
        }
        try {
            Class<?> cls = Class.forName(MYTHIC_BUKKIT_CLASS);
            Object inst = cls.getMethod("inst").invoke(null);
            Object apiHelper = inst.getClass().getMethod("getAPIHelper").invoke(inst);
            if (apiHelper == null) {
                return Optional.empty();
            }
            Method isMythic = apiHelper.getClass().getMethod("isMythicMob", Entity.class);
            if (!Boolean.TRUE.equals(isMythic.invoke(apiHelper, entity))) {
                return Optional.empty();
            }
            Method getMob = apiHelper.getClass().getMethod("getMythicMobInstance", Entity.class);
            Object activeMob = getMob.invoke(apiHelper, entity);
            if (activeMob == null) {
                return Optional.empty();
            }
            Object mobType = activeMob.getClass().getMethod("getMobType").invoke(activeMob);
            return mobType instanceof String s && !s.isBlank() ? Optional.of(s) : Optional.empty();
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    public Optional<ItemStack> resolveMythicItem(String itemId) {
        if (!isAvailable() || itemId == null || itemId.isBlank()) {
            return Optional.empty();
        }
        try {
            Class<?> cls = Class.forName(MYTHIC_BUKKIT_CLASS);
            Object inst = cls.getMethod("inst").invoke(null);
            Object apiHelper = inst.getClass().getMethod("getAPIHelper").invoke(inst);
            if (apiHelper == null) {
                return Optional.empty();
            }
            Method getItem = apiHelper.getClass().getMethod("getItemStack", String.class);
            Object stack = getItem.invoke(apiHelper, itemId);
            return stack instanceof ItemStack item ? Optional.of(item.clone()) : Optional.empty();
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }
}
