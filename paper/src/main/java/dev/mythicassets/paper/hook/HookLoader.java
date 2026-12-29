package dev.mythicassets.paper.hook;

import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Discovers and instantiates available soft-depend {@link ProtectionHook} implementations.
 */
public final class HookLoader {

    private HookLoader() {
    }

    public static ProtectionService load(
        Plugin plugin,
        boolean enabled,
        boolean wg,
        boolean gp,
        boolean towny,
        boolean fakeEventFallback,
        String denyMessage
    ) {
        Logger logger = plugin == null ? null : plugin.getLogger();
        List<ProtectionHook> active = discoverHooks(logger, enabled, wg, gp, towny, fakeEventFallback);
        if (logger != null) {
            if (!enabled) {
                logger.info("[MythicAssets] Protection hooks disabled via config.");
            } else {
                List<String> names = active.stream().map(ProtectionHook::name).toList();
                logger.info("[MythicAssets] Loaded " + names.size() + " protection hook(s): " + names);
            }
        }
        return new ProtectionService(enabled, active, denyMessage);
    }

    public static List<ProtectionHook> discoverHooks(
        Logger logger,
        boolean enabled,
        boolean wg,
        boolean gp,
        boolean towny,
        boolean fakeEventFallback
    ) {
        if (!enabled) {
            return List.of();
        }
        List<ProtectionHook> active = new ArrayList<>();
        if (wg) {
            ProtectionHook hook = new WorldGuardHook(logger);
            if (hook.isAvailable()) {
                active.add(hook);
            }
        }
        if (gp) {
            ProtectionHook hook = new GriefPreventionHook(logger);
            if (hook.isAvailable()) {
                active.add(hook);
            }
        }
        if (towny) {
            ProtectionHook hook = new TownyHook(logger);
            if (hook.isAvailable()) {
                active.add(hook);
            }
        }
        if (fakeEventFallback) {
            ProtectionHook hook = new BukkitFakeEventHook();
            if (hook.isAvailable()) {
                active.add(hook);
            }
        }
        return List.copyOf(active);
    }
}
