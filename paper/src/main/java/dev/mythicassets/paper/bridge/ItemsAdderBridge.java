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
