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

    private final Backend backend;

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

    public boolean isAvailable() {
        return backend.isAvailable();
    }

    public boolean hasModel(String modelId) {
        if (modelId == null || modelId.isBlank() || !isAvailable()) {
            return false;
        }
        return backend.hasModel(modelId.trim());
    }

    public boolean attachModel(Entity entity, String modelId) {
        if (entity == null || modelId == null || modelId.isBlank() || !isAvailable()) {
            return false;
        }
        return backend.attachModel(entity, modelId.trim());
    }

    public boolean detachModel(Entity entity) {
        if (entity == null || !isAvailable()) {
            return false;
        }
        return backend.detachModel(entity);
    }

    public boolean playEntityAnimation(Entity entity, String animation) {
        if (entity == null || animation == null || animation.isBlank() || !isAvailable()) {
            return false;
        }
        return backend.playEntityAnimation(entity, animation.trim());
    }

    public boolean stopEntityAnimation(Entity entity) {
        if (entity == null || !isAvailable()) {
            return false;
        }
        return backend.stopEntityAnimation(entity);
    }

    public boolean playPlayerEmote(Player player, String animation, boolean loop) {
        if (player == null || animation == null || animation.isBlank() || !isAvailable()) {
            return false;
        }
        return backend.playPlayerEmote(player, animation.trim(), loop);
    }

    public boolean stopPlayerEmote(Player player) {
        if (player == null || !isAvailable()) {
            return false;
        }
        return backend.stopPlayerEmote(player);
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
