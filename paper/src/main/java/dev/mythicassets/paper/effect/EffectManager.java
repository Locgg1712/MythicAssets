package dev.mythicassets.paper.effect;

import dev.mythicassets.core.effect.EffectSamplePlanner;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.perf.PerformanceBudgetGuard;
import dev.mythicassets.core.perf.TickMetricsTracker;
import dev.mythicassets.paper.item.TextFormatter;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Paper runtime renderer for reusable {@link EffectDefinition} templates ({@code RING},
 * {@code TRAIL}, {@code IMPACT}) with per-player quality mode ({@code NORMAL}/{@code REDUCED}),
 * audience filtering, active-task cancellation on interrupt/quit/disable, and deduplicated
 * single ready-signal timers per {@code (player, itemId)}.
 */
public final class EffectManager implements Listener {

    public enum QualityMode {
        NORMAL,
        REDUCED
    }

    public enum EffectPhase {
        PREPARE,
        ACTIVE,
        IMPACT,
        END
    }

    private final Plugin plugin;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final Map<UUID, QualityMode> playerQuality = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> disableShake = new ConcurrentHashMap<>();
    private final Map<UUID, EffectDefinition> lastPreviewed = new ConcurrentHashMap<>();
    private final Map<UUID, EffectPhase> activePhase = new ConcurrentHashMap<>();
    private final Map<UUID, List<BukkitTask>> activeTasks = new ConcurrentHashMap<>();
    private final Map<String, BukkitTask> readyTimers = new ConcurrentHashMap<>();
    private volatile TickMetricsTracker metricsTracker;

    public EffectManager(Plugin plugin, Supplier<EmojiReplacer> emojiSupplier) {
        this.plugin = plugin;
        this.emojiSupplier = emojiSupplier;
    }

    public java.util.Optional<EffectPhase> getActivePhase(UUID playerId) {
        return playerId == null ? java.util.Optional.empty() : java.util.Optional.ofNullable(activePhase.get(playerId));
    }

    public void setActivePhase(UUID playerId, EffectPhase phase) {
        if (playerId == null) {
            return;
        }
        if (phase == null || phase == EffectPhase.END) {
            activePhase.remove(playerId);
        } else {
            activePhase.put(playerId, phase);
        }
    }

    public void setMetricsTracker(TickMetricsTracker metricsTracker) {
        this.metricsTracker = metricsTracker;
    }

    public TickMetricsTracker getMetricsTracker() {
        return metricsTracker;
    }

    public boolean shouldRenderForViewer(boolean isCombatTelegraph, double distanceBlocks) {
        TickMetricsTracker tracker = this.metricsTracker;
        TickMetricsTracker.AdaptiveLod lod = tracker != null ? tracker.recommendedLod() : TickMetricsTracker.AdaptiveLod.FULL;
        return shouldRender(isCombatTelegraph, distanceBlocks, lod);
    }

    private static boolean shouldRender(boolean combat, double distance, TickMetricsTracker.AdaptiveLod lod) {
        return PerformanceBudgetGuard.shouldEmitEffect(combat, PerformanceBudgetGuard.classifyDistance(distance), lod);
    }

    public boolean isShakeDisabled(UUID playerId) {
        return playerId != null && Boolean.TRUE.equals(disableShake.get(playerId));
    }

    public void setShakeDisabled(UUID playerId, boolean disabled) {
        if (playerId == null) {
            return;
        }
        if (disabled) {
            disableShake.put(playerId, Boolean.TRUE);
        } else {
            disableShake.remove(playerId);
        }
    }

    public boolean pausePreview(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        int before = activeTaskCount(playerId);
        cancelEffects(playerId);
        return before > 0;
    }

    public boolean replayLastPreview(Player player) {
        if (player == null) {
            return false;
        }
        EffectDefinition last = lastPreviewed.get(player.getUniqueId());
        if (last == null || player.getLocation() == null) {
            return false;
        }
        return playEffect(player, player.getLocation(), player.getLocation().getDirection(), last, false);
    }

    public int compareEffects(Player viewer, EffectDefinition a, EffectDefinition b) {
        if (viewer == null || a == null || b == null || viewer.getLocation() == null) {
            return 0;
        }
        Location base = viewer.getLocation();
        Vector dir = base.getDirection() != null ? base.getDirection() : new Vector(0, 0, 1);
        Vector right = new Vector(-dir.getZ(), 0, dir.getX());
        if (right.lengthSquared() < 1e-6) {
            right = new Vector(1, 0, 0);
        } else {
            right.normalize();
        }
        Location leftLoc = base.clone().add(right.clone().multiply(-2.5));
        Location rightLoc = base.clone().add(right.clone().multiply(2.5));
        List<Player> onlyViewer = List.of(viewer);
        lastPreviewed.put(viewer.getUniqueId(), a);
        int countA = renderFrame(viewer, leftLoc, dir, a, 0.5, false, onlyViewer);
        int countB = renderFrame(viewer, rightLoc, dir, b, 0.5, false, onlyViewer);
        return countA + countB;
    }

    public QualityMode getQuality(UUID playerId) {
        if (playerId == null) {
            return QualityMode.NORMAL;
        }
        return playerQuality.getOrDefault(playerId, QualityMode.NORMAL);
    }

    public void setQuality(UUID playerId, QualityMode mode) {
        if (playerId == null || mode == null) {
            return;
        }
        if (mode == QualityMode.NORMAL) {
            playerQuality.remove(playerId);
        } else {
            playerQuality.put(playerId, mode);
        }
    }

    public int activeTaskCount(UUID playerId) {
        List<BukkitTask> list = activeTasks.get(playerId);
        return list == null ? 0 : list.size();
    }

    public int totalActiveTaskCount() {
        int sum = 0;
        for (List<BukkitTask> list : activeTasks.values()) {
            if (list != null) {
                sum += list.size();
            }
        }
        return sum;
    }

    public int readyTimerCount() {
        return readyTimers.size();
    }

    public void cancelEffects(UUID playerId) {
        if (playerId == null) {
            return;
        }
        activePhase.remove(playerId);
        List<BukkitTask> tasks = activeTasks.remove(playerId);
        if (tasks != null) {
            for (BukkitTask t : tasks) {
                if (t != null) {
                    t.cancel();
                }
            }
        }
    }

    public void cancelAll() {
        for (UUID id : new ArrayList<>(activeTasks.keySet())) {
            cancelEffects(id);
        }
        activePhase.clear();
        for (BukkitTask t : new ArrayList<>(readyTimers.values())) {
            if (t != null) {
                t.cancel();
            }
        }
        readyTimers.clear();
    }

    public void scheduleReadySignal(Player player, AssetId itemId, long cooldownMs, String readyMessage) {
        if (player == null || itemId == null || cooldownMs <= 0L || readyMessage == null || readyMessage.isBlank()) {
            return;
        }
        String key = player.getUniqueId() + "|" + itemId.asString();
        BukkitTask prev = readyTimers.remove(key);
        if (prev != null) {
            prev.cancel();
        }
        long delayTicks = Math.max(1L, Math.round(cooldownMs / 50.0));
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            readyTimers.remove(key);
            if (player.isOnline()) {
                player.sendActionBar(TextFormatter.format(readyMessage, emojiSupplier.get()));
            }
        }, delayTicks);
        if (task != null) {
            readyTimers.put(key, task);
        }
    }

    public List<Player> resolveViewers(Player caster, Location origin, EffectDefinition def, Collection<? extends Player> candidates) {
        if (origin == null || def == null || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        double maxDistSq = def.viewDistance() * def.viewDistance();
        World originWorld = origin.getWorld();
        UUID casterId = caster == null ? null : caster.getUniqueId();
        List<Player> out = new ArrayList<>();
        for (Player viewer : candidates) {
            if (viewer == null || !viewer.isOnline()) {
                continue;
            }
            if (def.audience() == EffectDefinition.EffectAudience.CASTER) {
                if (casterId != null && casterId.equals(viewer.getUniqueId())) {
                    out.add(viewer);
                }
                continue;
            }
            Location vLoc = viewer.getLocation();
            if (vLoc == null || (originWorld != null && vLoc.getWorld() != null && !originWorld.equals(vLoc.getWorld()))) {
                continue;
            }
            if (vLoc.distanceSquared(origin) > maxDistSq) {
                continue;
            }
            if (def.audience() == EffectDefinition.EffectAudience.ENEMIES && casterId != null && casterId.equals(viewer.getUniqueId())) {
                continue;
            }
            out.add(viewer);
        }
        return out;
    }

    /**
     * Renders a single deterministic frame of {@code def} to each eligible viewer using
     * that viewer's {@link QualityMode} (or {@code forceReduced}). Returns total particles spawned.
     */
    public int renderFrame(
        Player caster,
        Location origin,
        Vector direction,
        EffectDefinition def,
        double progress01,
        boolean forceReduced,
        Collection<? extends Player> candidates
    ) {
        if (origin == null || def == null) {
            return 0;
        }
        long t0 = System.nanoTime();
        TickMetricsTracker tracker = this.metricsTracker;
        TickMetricsTracker.AdaptiveLod lod = tracker != null ? tracker.recommendedLod() : TickMetricsTracker.AdaptiveLod.FULL;
        double dx = direction != null ? direction.getX() : 0.0;
        double dy = direction != null ? direction.getY() : 0.0;
        double dz = direction != null ? direction.getZ() : 1.0;

        List<Player> viewers = resolveViewers(caster, origin, def, candidates);
        if (viewers.isEmpty()) {
            return 0;
        }
        boolean combat = def.type() == EffectDefinition.EffectType.RING;
        int spawned = 0;
        for (Player viewer : viewers) {
            Location vLoc = viewer.getLocation();
            double distance = vLoc == null ? 0.0 : vLoc.distance(origin);
            if (!shouldRender(combat, distance, lod)) {
                if (tracker != null) {
                    tracker.recordDecorativeFrameShed();
                }
                continue;
            }
            boolean reduced = forceReduced || getQuality(viewer.getUniqueId()) == QualityMode.REDUCED
                || lod == TickMetricsTracker.AdaptiveLod.COMBAT_ONLY
                || (lod == TickMetricsTracker.AdaptiveLod.REDUCED_FAR && distance > def.viewDistance() * 0.5);
            Particle particle = resolveParticle(def.effectiveParticle(reduced));
            Object dustData = buildParticleData(particle, def.colorHex(), def.thickness());
            List<EffectSamplePlanner.Point3D> points = EffectSamplePlanner.sample(def, dx, dy, dz, progress01, reduced);
            for (EffectSamplePlanner.Point3D pt : points) {
                Location loc = new Location(origin.getWorld(), origin.getX() + pt.x(), origin.getY() + pt.y(), origin.getZ() + pt.z());
                if (dustData != null) {
                    viewer.spawnParticle(particle, loc, 1, 0.0, 0.0, 0.0, 0.0, dustData);
                } else {
                    viewer.spawnParticle(particle, loc, 1, 0.0, 0.0, 0.0, 0.0);
                }
                spawned++;
            }
        }
        if (tracker != null) {
            tracker.recordParticles(spawned);
            tracker.recordNanos(System.nanoTime() - t0);
        }
        return spawned;
    }

    public boolean playEffect(Player caster, Location origin, Vector direction, EffectDefinition def, boolean forceReduced) {
        if (origin == null || origin.getWorld() == null || def == null) {
            return false;
        }
        if (caster != null) {
            lastPreviewed.put(caster.getUniqueId(), def);
        }
        if (def.sound() != null && !def.sound().isBlank()) {
            origin.getWorld().playSound(origin, def.sound(), SoundCategory.PLAYERS, def.soundVolume(), def.soundPitch());
        }
        if (def.type() == EffectDefinition.EffectType.FLOATING_TEXT && def.text() != null && caster != null) {
            caster.sendActionBar(TextFormatter.format(def.text(), emojiSupplier.get()));
        } else if (def.hudHint() != null && !def.hudHint().isBlank() && caster != null) {
            caster.sendActionBar(TextFormatter.format(def.hudHint(), emojiSupplier.get()));
        }

        World world = origin.getWorld();
        Location base = origin.clone();
        Vector dir = direction != null ? direction.clone() : new Vector(0, 0, 1);

        if (def.type() == EffectDefinition.EffectType.IMPACT || def.durationTicks() <= 1) {
            renderFrame(caster, base, dir, def, 1.0, forceReduced, world.getPlayers());
            return true;
        }

        int totalTicks = def.durationTicks();
        int[] step = {0};
        UUID ownerId = caster != null ? caster.getUniqueId() : null;
        final BukkitTask[] taskRef = new BukkitTask[1];
        taskRef[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int cur = step[0]++;
            double progress = Math.min(1.0, (double) cur / Math.max(1, totalTicks - 1));
            renderFrame(caster, base, dir, def, progress, forceReduced, world.getPlayers());
            if (cur >= totalTicks - 1) {
                if (taskRef[0] != null) {
                    taskRef[0].cancel();
                    removeTask(ownerId, taskRef[0]);
                }
            }
        }, 0L, 1L);
        if (ownerId != null && taskRef[0] != null) {
            activeTasks.computeIfAbsent(ownerId, k -> new ArrayList<>()).add(taskRef[0]);
        }
        return true;
    }

    private void removeTask(UUID ownerId, BukkitTask task) {
        if (ownerId == null || task == null) {
            return;
        }
        List<BukkitTask> list = activeTasks.get(ownerId);
        if (list != null) {
            list.remove(task);
            if (list.isEmpty()) {
                activeTasks.remove(ownerId);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        cancelEffects(id);
        playerQuality.remove(id);
        disableShake.remove(id);
        lastPreviewed.remove(id);
        activePhase.remove(id);
        String prefix = id + "|";
        readyTimers.entrySet().removeIf(e -> {
            if (e.getKey().startsWith(prefix)) {
                if (e.getValue() != null) {
                    e.getValue().cancel();
                }
                return true;
            }
            return false;
        });
    }

    static Particle resolveParticle(String name) {
        if (name != null && !name.isBlank()) {
            try {
                return Particle.valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return Particle.WITCH;
    }

    private static Object buildParticleData(Particle particle, String colorHex, double thickness) {
        if (particle != Particle.DUST || colorHex == null || !colorHex.matches("^#[0-9A-Fa-f]{6}$")) {
            return null;
        }
        try {
            int rgb = Integer.parseInt(colorHex.substring(1), 16);
            float size = (float) Math.max(0.2, Math.min(4.0, thickness > 0.0 ? thickness * 6.0 : 1.0));
            return new Particle.DustOptions(Color.fromRGB(rgb), size);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
