package dev.mythicassets.paper.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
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

    public interface Adapter {
        boolean isAvailable();

        Optional<String> getMythicMobId(Entity entity);

        Optional<ItemStack> resolveMythicItem(String itemId);

        boolean hasMobType(String mobType);

        Optional<Entity> spawnMythicMob(String mobType, Location location);

        boolean despawnMob(Entity entity);
    }

    private final Adapter adapter;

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
        this(new ReflectionAdapter(enabledCheck));
    }

    public MythicMobsHook(Adapter adapter) {
        this.adapter = adapter == null ? new ReflectionAdapter(() -> false) : adapter;
    }

    public boolean isAvailable() {
        return adapter.isAvailable();
    }

    public Optional<String> getMythicMobId(Entity entity) {
        if (entity == null || !isAvailable()) {
            return Optional.empty();
        }
        return adapter.getMythicMobId(entity);
    }

    public Optional<ItemStack> resolveMythicItem(String itemId) {
        if (itemId == null || itemId.isBlank() || !isAvailable()) {
            return Optional.empty();
        }
        return adapter.resolveMythicItem(itemId);
    }

    public boolean hasMobType(String mobType) {
        if (mobType == null || mobType.isBlank() || !isAvailable()) {
            return false;
        }
        return adapter.hasMobType(mobType.trim());
    }

    public Optional<Entity> spawnMythicMob(String mobType, Location location) {
        if (mobType == null || mobType.isBlank() || location == null || !isAvailable()) {
            return Optional.empty();
        }
        return adapter.spawnMythicMob(mobType.trim(), location);
    }

    public boolean despawnMob(Entity entity) {
        if (entity == null || !isAvailable()) {
            return false;
        }
        return adapter.despawnMob(entity);
    }

    private static final class ReflectionAdapter implements Adapter {
        private final BooleanSupplier enabledCheck;

        ReflectionAdapter(BooleanSupplier enabledCheck) {
            this.enabledCheck = enabledCheck;
        }

        @Override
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

        private Object getApiHelper() throws Exception {
            Class<?> cls = Class.forName(MYTHIC_BUKKIT_CLASS);
            Object inst = cls.getMethod("inst").invoke(null);
            return inst.getClass().getMethod("getAPIHelper").invoke(inst);
        }

        @Override
        public Optional<String> getMythicMobId(Entity entity) {
            try {
                Object apiHelper = getApiHelper();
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

        @Override
        public Optional<ItemStack> resolveMythicItem(String itemId) {
            try {
                Object apiHelper = getApiHelper();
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

        @Override
        public boolean hasMobType(String mobType) {
            try {
                Object apiHelper = getApiHelper();
                if (apiHelper == null) {
                    return false;
                }
                Method getMobType = apiHelper.getClass().getMethod("getMythicMob", String.class);
                return getMobType.invoke(apiHelper, mobType) != null;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public Optional<Entity> spawnMythicMob(String mobType, Location location) {
            try {
                Object apiHelper = getApiHelper();
                if (apiHelper == null) {
                    return Optional.empty();
                }
                Method spawn = apiHelper.getClass().getMethod("spawnMythicMob", String.class, Location.class);
                Object spawned = spawn.invoke(apiHelper, mobType, location);
                return spawned instanceof Entity e ? Optional.of(e) : Optional.empty();
            } catch (Throwable ignored) {
                return Optional.empty();
            }
        }

        @Override
        public boolean despawnMob(Entity entity) {
            try {
                entity.remove();
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}
