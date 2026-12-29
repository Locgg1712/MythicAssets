package dev.mythicassets.paper.bridge;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Isolated reflection-only optional bridge to ItemsAdder.
 * Compiles and loads cleanly even when ItemsAdder / {@code local-libs/target.jar} is absent.
 */
public final class ItemsAdderBridge implements ExternalItemBridge {

    private static final String CUSTOM_STACK_CLASS = "dev.lone.itemsadder.api.CustomStack";
    private static final String CUSTOM_BLOCK_CLASS = "dev.lone.itemsadder.api.CustomBlock";
    private static final String CUSTOM_FURNITURE_CLASS = "dev.lone.itemsadder.api.CustomFurniture";
    private static final String FONT_IMAGE_CLASS = "dev.lone.itemsadder.api.FontImages.FontImageWrapper";

    private final BooleanSupplier enabledCheck;

    public ItemsAdderBridge() {
        this(() -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("ItemsAdder");
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    public ItemsAdderBridge(BooleanSupplier enabledCheck) {
        this.enabledCheck = enabledCheck;
    }

    @Override
    public boolean isAvailable() {
        if (!enabledCheck.getAsBoolean()) {
            return false;
        }
        try {
            Class.forName(CUSTOM_STACK_CLASS, false, getClass().getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public Optional<ItemStack> resolveItem(String namespacedId) {
        if (!isAvailable() || namespacedId == null || namespacedId.isBlank()) {
            return Optional.empty();
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_STACK_CLASS);
            Method getInstance = cls.getMethod("getInstance", String.class);
            Object customStack = getInstance.invoke(null, namespacedId);
            if (customStack == null) {
                return Optional.empty();
            }
            Method getItemStack = cls.getMethod("getItemStack");
            Object item = getItemStack.invoke(customStack);
            return item instanceof ItemStack stack ? Optional.of(stack.clone()) : Optional.empty();
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    @Override
    public Set<String> listKnownIds() {
        return invokeRegistryIdSet(CUSTOM_STACK_CLASS);
    }

    public Set<String> listKnownBlockIds() {
        return invokeRegistryIdSet(CUSTOM_BLOCK_CLASS);
    }

    public boolean isCustomBlockId(String namespacedId) {
        if (!isAvailable() || namespacedId == null || namespacedId.isBlank()) {
            return false;
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_BLOCK_CLASS);
            Method method = cls.getMethod("isInRegistry", String.class);
            Object res = method.invoke(null, namespacedId);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public Set<String> listKnownFurnitureIds() {
        return invokeRegistryIdSet(CUSTOM_FURNITURE_CLASS);
    }

    public Optional<String> resolveFontImageGlyph(String namespacedId) {
        if (!isAvailable() || namespacedId == null || namespacedId.isBlank()) {
            return Optional.empty();
        }
        try {
            Class<?> cls = Class.forName(FONT_IMAGE_CLASS);
            Method instance = cls.getMethod("instance", String.class);
            Object wrapper = instance.invoke(null, namespacedId);
            if (wrapper == null) {
                return Optional.empty();
            }
            Method exists = cls.getMethod("exists");
            if (!Boolean.TRUE.equals(exists.invoke(wrapper))) {
                return Optional.empty();
            }
            Method getString = cls.getMethod("getString");
            Object glyph = getString.invoke(wrapper);
            return glyph instanceof String s && !s.isEmpty() ? Optional.of(s) : Optional.empty();
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    public Set<String> listKnownFontImageIds() {
        return invokeRegistryIdSet(FONT_IMAGE_CLASS);
    }

    public Optional<String> identifyItem(ItemStack stack) {
        if (!isAvailable() || stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_STACK_CLASS);
            Method byItemStack = cls.getMethod("byItemStack", ItemStack.class);
            Object customStack = byItemStack.invoke(null, stack);
            return readNamespacedId(customStack);
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    public Optional<String> identifyPlacedBlock(org.bukkit.block.Block block) {
        if (!isAvailable() || block == null) {
            return Optional.empty();
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_BLOCK_CLASS);
            Method byPlaced = cls.getMethod("byAlreadyPlaced", org.bukkit.block.Block.class);
            Object customBlock = byPlaced.invoke(null, block);
            return readNamespacedId(customBlock);
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    public boolean removePlacedBlock(org.bukkit.Location location) {
        if (!isAvailable() || location == null) {
            return false;
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_BLOCK_CLASS);
            Method remove = cls.getMethod("remove", org.bukkit.Location.class);
            Object res = remove.invoke(null, location);
            return Boolean.TRUE.equals(res);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public Optional<String> identifySpawnedFurniture(org.bukkit.entity.Entity entity) {
        if (!isAvailable() || entity == null) {
            return Optional.empty();
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_FURNITURE_CLASS);
            Method bySpawned = cls.getMethod("byAlreadySpawned", org.bukkit.entity.Entity.class);
            Object furniture = bySpawned.invoke(null, entity);
            return readNamespacedId(furniture);
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    public boolean removeSpawnedFurniture(org.bukkit.entity.Entity entity) {
        if (!isAvailable() || entity == null) {
            return false;
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_FURNITURE_CLASS);
            Method remove = cls.getMethod("remove", org.bukkit.entity.Entity.class, boolean.class);
            remove.invoke(null, entity, false);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean placeBlock(String namespacedId, org.bukkit.Location location) {
        if (!isAvailable() || namespacedId == null || namespacedId.isBlank() || location == null) {
            return false;
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_BLOCK_CLASS);
            Method place = cls.getMethod("place", String.class, org.bukkit.Location.class);
            Object res = place.invoke(null, namespacedId, location);
            return res != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean spawnFurniture(String namespacedId, org.bukkit.Location location) {
        if (!isAvailable() || namespacedId == null || namespacedId.isBlank() || location == null) {
            return false;
        }
        try {
            Class<?> cls = Class.forName(CUSTOM_FURNITURE_CLASS);
            Method spawnPrecise = cls.getMethod("spawnPreciseNonSolid", String.class, org.bukkit.Location.class);
            Object res = spawnPrecise.invoke(null, namespacedId, location);
            if (res != null) {
                return true;
            }
            if (location.getBlock() != null) {
                Method spawnBlock = cls.getMethod("spawn", String.class, org.bukkit.block.Block.class);
                Object blockRes = spawnBlock.invoke(null, namespacedId, location.getBlock());
                return blockRes != null;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Optional<String> readNamespacedId(Object iaObject) {
        if (iaObject == null) {
            return Optional.empty();
        }
        try {
            Method getId = iaObject.getClass().getMethod("getNamespacedID");
            Object id = getId.invoke(iaObject);
            return id instanceof String s && !s.isBlank() ? Optional.of(s) : Optional.empty();
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    @SuppressWarnings("unchecked")
    private Set<String> invokeRegistryIdSet(String className) {
        if (!isAvailable()) {
            return Set.of();
        }
        try {
            Class<?> cls = Class.forName(className);
            Method listMethod = cls.getMethod("getNamespacedIdsInRegistry");
            Object res = listMethod.invoke(null);
            if (res instanceof Set<?> set) {
                return Collections.unmodifiableSet((Set<String>) set);
            }
        } catch (Throwable ignored) {
        }
        return Set.of();
    }
}
