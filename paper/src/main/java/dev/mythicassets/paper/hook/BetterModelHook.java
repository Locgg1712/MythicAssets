package dev.mythicassets.paper.hook;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Reflection-only soft-depend hook for BetterModel (zero hard dependency, zero shading).
 * Supports entity models/animations and player emotes with an injectable {@link Backend}
 * for deterministic headless testing.
 */
public final class BetterModelHook {

    private static final String BETTER_MODEL_API = "kr.toxicity.model.api.BetterModel";

    public interface Backend {
        boolean isAvailable();

        boolean hasModel(String modelId);

        boolean attachModel(Entity entity, String modelId);

        boolean detachModel(Entity entity);

        boolean playEntityAnimation(Entity entity, String animation);

        boolean stopEntityAnimation(Entity entity);

        boolean playPlayerEmote(Player player, String animation, boolean loop);

        boolean stopPlayerEmote(Player player);
    }

    public enum RendererOwner {
        BETTERMODEL,
        STANDALONE
    }

    private record OwnedBinding(RendererOwner owner, String modelId) {
    }

    private final Backend backend;
    private volatile Backend fallbackBackend;
    private final java.util.Map<java.util.UUID, OwnedBinding> activeOwners = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<java.util.UUID, OwnedBinding> previousOwners = new java.util.concurrent.ConcurrentHashMap<>();

    public BetterModelHook() {
        this(new ReflectionBackend(() -> {
            try {
                return Bukkit.getServer() != null && Bukkit.getPluginManager().isPluginEnabled("BetterModel");
            } catch (Throwable ignored) {
                return false;
            }
        }));
    }

    public BetterModelHook(BooleanSupplier enabledCheck) {
        this(new ReflectionBackend(enabledCheck));
    }

    public BetterModelHook(Backend backend) {
        this.backend = backend == null ? new ReflectionBackend(() -> false) : backend;
    }

    public void setFallbackBackend(Backend fallbackBackend) {
        this.fallbackBackend = fallbackBackend;
    }

    public boolean isAvailable() {
        return backend.isAvailable();
    }

    public boolean hasAnyBackendAvailable() {
        return backend.isAvailable() || (fallbackBackend != null && fallbackBackend.isAvailable());
    }

    public Optional<RendererOwner> getRendererOwner(java.util.UUID entityId) {
        if (entityId == null) {
            return Optional.empty();
        }
        OwnedBinding b = activeOwners.get(entityId);
        return b == null ? Optional.empty() : Optional.of(b.owner());
    }

    public boolean hasModel(String modelId) {
        if (modelId == null || modelId.isBlank()) {
            return false;
        }
        String trimmed = modelId.trim();
        if (backend.isAvailable() && backend.hasModel(trimmed)) {
            return true;
        }
        return fallbackBackend != null && fallbackBackend.isAvailable() && fallbackBackend.hasModel(trimmed);
    }

    public boolean attachModel(Entity entity, String modelId) {
        return attachModel(entity, modelId, dev.mythicassets.core.model.BbModelDefinition.RendererMode.AUTO);
    }

    public boolean attachModel(
        Entity entity,
        String modelId,
        dev.mythicassets.core.model.BbModelDefinition.RendererMode mode
    ) {
        if (entity == null || modelId == null || modelId.isBlank()) {
            return false;
        }
        String trimmed = modelId.trim();
        dev.mythicassets.core.model.BbModelDefinition.RendererMode policy =
            mode == null ? dev.mythicassets.core.model.BbModelDefinition.RendererMode.AUTO : mode;

        boolean tryBm = policy != dev.mythicassets.core.model.BbModelDefinition.RendererMode.STANDALONE;
        boolean trySa = policy != dev.mythicassets.core.model.BbModelDefinition.RendererMode.BETTERMODEL;

        java.util.UUID id = entity.getUniqueId();
        if (tryBm && backend.isAvailable() && backend.hasModel(trimmed)) {
            detachOtherOwner(entity, RendererOwner.BETTERMODEL);
            if (backend.attachModel(entity, trimmed)) {
                if (id != null) recordOwner(id, RendererOwner.BETTERMODEL, trimmed);
                return true;
            }
        }
        if (trySa && fallbackBackend != null && fallbackBackend.isAvailable() && fallbackBackend.hasModel(trimmed)) {
            detachOtherOwner(entity, RendererOwner.STANDALONE);
            if (fallbackBackend.attachModel(entity, trimmed)) {
                if (id != null) recordOwner(id, RendererOwner.STANDALONE, trimmed);
                return true;
            }
        }
        return false;
    }

    public boolean switchRenderer(
        Entity entity,
        String modelId,
        dev.mythicassets.core.model.BbModelDefinition.RendererMode targetMode
    ) {
        if (entity == null || modelId == null || modelId.isBlank()) {
            return false;
        }
        dev.mythicassets.core.model.BbModelDefinition.RendererMode mode =
            targetMode == null ? dev.mythicassets.core.model.BbModelDefinition.RendererMode.AUTO : targetMode;
        // Validate candidate backend BEFORE detaching current renderer (E13)
        boolean bmCandidate = (mode == dev.mythicassets.core.model.BbModelDefinition.RendererMode.AUTO
            || mode == dev.mythicassets.core.model.BbModelDefinition.RendererMode.BETTERMODEL)
            && backend.isAvailable() && backend.hasModel(modelId);
        boolean saCandidate = (mode == dev.mythicassets.core.model.BbModelDefinition.RendererMode.AUTO
            || mode == dev.mythicassets.core.model.BbModelDefinition.RendererMode.STANDALONE)
            && fallbackBackend != null && fallbackBackend.isAvailable() && fallbackBackend.hasModel(modelId);
        if (!bmCandidate && !saCandidate) {
            return false;
        }
        java.util.UUID id = entity.getUniqueId();
        OwnedBinding prev = id == null ? null : activeOwners.get(id);
        boolean attached = attachModel(entity, modelId, mode);
        if (attached && prev != null && id != null) {
            previousOwners.put(id, prev);
        } else if (!attached && prev != null && id != null) {
            activeOwners.put(id, prev);
        }
        return attached;
    }

    public boolean revertRenderer(Entity entity) {
        if (entity == null || entity.getUniqueId() == null) {
            return false;
        }
        OwnedBinding prev = previousOwners.remove(entity.getUniqueId());
        if (prev == null) {
            return false;
        }
        dev.mythicassets.core.model.BbModelDefinition.RendererMode mode =
            prev.owner() == RendererOwner.BETTERMODEL
                ? dev.mythicassets.core.model.BbModelDefinition.RendererMode.BETTERMODEL
                : dev.mythicassets.core.model.BbModelDefinition.RendererMode.STANDALONE;
        return attachModel(entity, prev.modelId(), mode);
    }

    public boolean detachModel(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (entity.getUniqueId() != null) {
            activeOwners.remove(entity.getUniqueId());
        }
        boolean detached = backend.isAvailable() && backend.detachModel(entity);
        boolean fbDetached = fallbackBackend != null && fallbackBackend.isAvailable() && fallbackBackend.detachModel(entity);
        return detached || fbDetached;
    }

    public boolean playEntityAnimation(Entity entity, String animation) {
        if (entity == null || animation == null || animation.isBlank()) {
            return false;
        }
        String trimmed = animation.trim();
        java.util.UUID id = entity.getUniqueId();
        OwnedBinding owned = id == null ? null : activeOwners.get(id);
        if (owned != null) {
            if (owned.owner() == RendererOwner.STANDALONE) {
                return fallbackBackend != null && fallbackBackend.isAvailable()
                    && fallbackBackend.playEntityAnimation(entity, trimmed);
            }
            return backend.isAvailable() && backend.playEntityAnimation(entity, trimmed);
        }
        if (backend.isAvailable() && backend.playEntityAnimation(entity, trimmed)) {
            return true;
        }
        return fallbackBackend != null && fallbackBackend.isAvailable() && fallbackBackend.playEntityAnimation(entity, trimmed);
    }

    public boolean stopEntityAnimation(Entity entity) {
        if (entity == null) {
            return false;
        }
        java.util.UUID id = entity.getUniqueId();
        OwnedBinding owned = id == null ? null : activeOwners.get(id);
        if (owned != null) {
            if (owned.owner() == RendererOwner.STANDALONE) {
                return fallbackBackend != null && fallbackBackend.isAvailable()
                    && fallbackBackend.stopEntityAnimation(entity);
            }
            return backend.isAvailable() && backend.stopEntityAnimation(entity);
        }
        boolean stopped = backend.isAvailable() && backend.stopEntityAnimation(entity);
        boolean fbStopped = fallbackBackend != null && fallbackBackend.isAvailable() && fallbackBackend.stopEntityAnimation(entity);
        return stopped || fbStopped;
    }

    public boolean playPlayerEmote(Player player, String animation, boolean loop) {
        if (player == null || animation == null || animation.isBlank()) {
            return false;
        }
        String trimmed = animation.trim();
        if (backend.isAvailable() && backend.playPlayerEmote(player, trimmed, loop)) {
            return true;
        }
        return fallbackBackend != null && fallbackBackend.isAvailable() && fallbackBackend.playPlayerEmote(player, trimmed, loop);
    }

    public boolean stopPlayerEmote(Player player) {
        if (player == null) {
            return false;
        }
        boolean stopped = backend.isAvailable() && backend.stopPlayerEmote(player);
        boolean fbStopped = fallbackBackend != null && fallbackBackend.isAvailable() && fallbackBackend.stopPlayerEmote(player);
        return stopped || fbStopped;
    }

    private void detachOtherOwner(Entity entity, RendererOwner nextOwner) {
        java.util.UUID id = entity.getUniqueId();
        if (id == null) {
            return;
        }
        OwnedBinding existing = activeOwners.get(id);
        if (existing == null || existing.owner() == nextOwner) {
            return;
        }
        if (existing.owner() == RendererOwner.BETTERMODEL && backend.isAvailable()) {
            backend.detachModel(entity);
        } else if (existing.owner() == RendererOwner.STANDALONE && fallbackBackend != null && fallbackBackend.isAvailable()) {
            fallbackBackend.detachModel(entity);
        }
        activeOwners.remove(id);
    }

    private void recordOwner(java.util.UUID id, RendererOwner owner, String modelId) {
        OwnedBinding prev = activeOwners.put(id, new OwnedBinding(owner, modelId));
        if (prev != null && !prev.owner().equals(owner)) {
            previousOwners.put(id, prev);
        }
    }

    private static final class ReflectionBackend implements Backend {
        private final BooleanSupplier enabledCheck;

        ReflectionBackend(BooleanSupplier enabledCheck) {
            this.enabledCheck = enabledCheck;
        }

        @Override
        public boolean isAvailable() {
            if (!enabledCheck.getAsBoolean()) {
                return false;
            }
            try {
                Class.forName(BETTER_MODEL_API, false, getClass().getClassLoader());
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        private Optional<Object> findModel(String modelId) {
            try {
                Class<?> api = Class.forName(BETTER_MODEL_API);
                Method modelMethod = api.getMethod("model", String.class);
                Object result = modelMethod.invoke(null, modelId);
                if (result instanceof Optional<?> opt) {
                    return opt.map(o -> o);
                }
                return Optional.ofNullable(result);
            } catch (Throwable ignored) {
                return Optional.empty();
            }
        }

        @Override
        public boolean hasModel(String modelId) {
            return findModel(modelId).isPresent();
        }

        @Override
        public boolean attachModel(Entity entity, String modelId) {
            return findModel(modelId).map(renderer -> {
                try {
                    Method create = renderer.getClass().getMethod("create", Entity.class);
                    return create.invoke(renderer, entity) != null;
                } catch (Throwable ignored) {
                    return false;
                }
            }).orElse(false);
        }

        @Override
        public boolean detachModel(Entity entity) {
            try {
                Class<?> api = Class.forName(BETTER_MODEL_API);
                Method registry = api.getMethod("registry", Entity.class);
                Object opt = registry.invoke(null, entity);
                if (opt instanceof Optional<?> o && o.isPresent()) {
                    Object reg = o.get();
                    reg.getClass().getMethod("close").invoke(reg);
                    return true;
                }
                return false;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean playEntityAnimation(Entity entity, String animation) {
            try {
                Class<?> api = Class.forName(BETTER_MODEL_API);
                Object opt = api.getMethod("registry", Entity.class).invoke(null, entity);
                if (opt instanceof Optional<?> o && o.isPresent()) {
                    Object reg = o.get();
                    Object first = reg.getClass().getMethod("first").invoke(reg);
                    if (first != null) {
                        first.getClass().getMethod("animate", String.class).invoke(first, animation);
                        return true;
                    }
                }
                return false;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean stopEntityAnimation(Entity entity) {
            try {
                Class<?> api = Class.forName(BETTER_MODEL_API);
                Object opt = api.getMethod("registry", Entity.class).invoke(null, entity);
                if (opt instanceof Optional<?> o && o.isPresent()) {
                    Object reg = o.get();
                    Object first = reg.getClass().getMethod("first").invoke(reg);
                    if (first != null) {
                        first.getClass().getMethod("stopAnimation").invoke(first);
                        return true;
                    }
                }
                return false;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean playPlayerEmote(Player player, String animation, boolean loop) {
            try {
                Class<?> api = Class.forName(BETTER_MODEL_API);
                Object opt = api.getMethod("limb", String.class).invoke(null, animation);
                if (opt instanceof Optional<?> o && o.isPresent()) {
                    Object limb = o.get();
                    Method create = limb.getClass().getMethod("create", Player.class);
                    Object tracker = create.invoke(limb, player);
                    if (tracker != null) {
                        tracker.getClass().getMethod("animate", String.class).invoke(tracker, animation);
                        return true;
                    }
                }
                return false;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean stopPlayerEmote(Player player) {
            return detachModel(player);
        }
    }
}
