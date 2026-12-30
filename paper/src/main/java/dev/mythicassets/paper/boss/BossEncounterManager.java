package dev.mythicassets.paper.boss;

import dev.mythicassets.core.boss.BossEncounterStateMachine;
import dev.mythicassets.core.boss.RewardLedger;
import dev.mythicassets.core.boss.TelegraphGeometry;
import dev.mythicassets.core.effect.EffectSamplePlanner;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hook.MythicMobsHook;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.item.TextFormatter;
import dev.mythicassets.paper.world.CustomBlockManager;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Runtime controller for ritual-summoned boss encounters (e.g. Shadow Altar + Shadow Knight).
 * Guarantees:
 * <ul>
 *   <li>Missing required plugins/models never consume the ritual catalyst item</li>
 *   <li>Concurrent clicks on the same altar start at most one encounter</li>
 *   <li>Telegraph visual geometry matches actual damage hitbox (including in REDUCED mode)</li>
 *   <li>Interrupted telegraphs never deal strike damage</li>
 *   <li>Defeat rewards are idempotent and persisted via {@link RewardLedger}</li>
 * </ul>
 */
public final class BossEncounterManager implements Listener {

    public enum ReadinessStatus {
        READY,
        READY_FALLBACK,
        BLOCKED
    }

    public record ReadinessResult(ReadinessStatus status, String reason) {
        public boolean canStart() {
            return status != ReadinessStatus.BLOCKED;
        }
    }

    public record RewardGrant(UUID playerId, BossDefinition boss, List<String> unlockedEmotes, List<String> unlockedCosmetics) {
    }

    public record RitualResult(boolean started, String message, String encounterId, ReadinessStatus readiness) {
    }

    @FunctionalInterface
    public interface EntitySpawner {
        Optional<Entity> spawnFallback(Location location, String fallbackMobType);
    }

    @FunctionalInterface
    public interface TaskHandle {
        void cancel();
    }

    @FunctionalInterface
    public interface AiTaskScheduler {
        TaskHandle scheduleRepeating(Runnable task, long delayTicks, long periodTicks);
    }

    private final class ActiveEncounter {
        final BossEncounterStateMachine sm;
        final Location altarLocation;
        Entity bossEntity;
        BossBar bossBar;
        BukkitTask pendingStrikeTask;
        TaskHandle standaloneAiTask;
        long nextStandaloneAiAttackAtMs;
        int standaloneAttackCursor;
        boolean usingFallback;

        ActiveEncounter(BossEncounterStateMachine sm, Location altarLocation, boolean usingFallback) {
            this.sm = sm;
            this.altarLocation = altarLocation;
            this.usingFallback = usingFallback;
        }
    }

    private final Plugin plugin;
    private final PaperItemFactory itemFactory;
    private final CustomBlockManager customBlockManager;
    private final EffectManager effectManager;
    private final BetterModelHook betterModelHook;
    private final MythicMobsHook mythicMobsHook;
    private final RewardLedger rewardLedger;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final Consumer<RewardGrant> unlockCallback;
    private final EntitySpawner fallbackSpawner;
    private final LongSupplier clockMs;
    private final AiTaskScheduler aiTaskScheduler;

    private final Map<String, ActiveEncounter> activeByAltar = new ConcurrentHashMap<>();
    private final Map<UUID, String> altarByEntityId = new ConcurrentHashMap<>();
    private final Map<String, Long> altarCooldownUntilMs = new ConcurrentHashMap<>();
    private final AtomicInteger encounterSeq = new AtomicInteger(0);
    private volatile long defaultCooldownMs = 10_000L;

    public BossEncounterManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        CustomBlockManager customBlockManager,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        MythicMobsHook mythicMobsHook,
        RewardLedger rewardLedger,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier,
        Consumer<RewardGrant> unlockCallback
    ) {
        this(plugin, itemFactory, customBlockManager, effectManager, betterModelHook, mythicMobsHook,
            rewardLedger, snapshotSupplier, emojiSupplier, unlockCallback,
            BossEncounterManager::defaultFallbackSpawn, System::currentTimeMillis, defaultAiScheduler(plugin));
    }

    public BossEncounterManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        CustomBlockManager customBlockManager,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        MythicMobsHook mythicMobsHook,
        RewardLedger rewardLedger,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier,
        Consumer<RewardGrant> unlockCallback,
        EntitySpawner fallbackSpawner,
        LongSupplier clockMs
    ) {
        this(plugin, itemFactory, customBlockManager, effectManager, betterModelHook, mythicMobsHook,
            rewardLedger, snapshotSupplier, emojiSupplier, unlockCallback,
            fallbackSpawner, clockMs, defaultAiScheduler(plugin));
    }

    public BossEncounterManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        CustomBlockManager customBlockManager,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        MythicMobsHook mythicMobsHook,
        RewardLedger rewardLedger,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier,
        Consumer<RewardGrant> unlockCallback,
        EntitySpawner fallbackSpawner,
        LongSupplier clockMs,
        AiTaskScheduler aiTaskScheduler
    ) {
        this.plugin = plugin;
        this.itemFactory = itemFactory;
        this.customBlockManager = customBlockManager;
        this.effectManager = effectManager;
        this.betterModelHook = betterModelHook;
        this.mythicMobsHook = mythicMobsHook;
        this.rewardLedger = rewardLedger;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
        this.unlockCallback = unlockCallback;
        this.fallbackSpawner = fallbackSpawner != null ? fallbackSpawner : BossEncounterManager::defaultFallbackSpawn;
        this.clockMs = clockMs != null ? clockMs : System::currentTimeMillis;
        this.aiTaskScheduler = aiTaskScheduler;
    }

    public int activeStandaloneAiTaskCount() {
        int count = 0;
        for (ActiveEncounter ae : activeByAltar.values()) {
            if (ae.standaloneAiTask != null) {
                count++;
            }
        }
        return count;
    }

    public void setDefaultCooldownSeconds(long seconds) {
        this.defaultCooldownMs = Math.max(0L, seconds) * 1000L;
    }

    public int activeEncounterCount() {
        return activeByAltar.size();
    }

    public Optional<BossEncounterStateMachine> getEncounter(String altarKey) {
        ActiveEncounter ae = activeByAltar.get(altarKey);
        return ae == null ? Optional.empty() : Optional.of(ae.sm);
    }

    public static String altarKey(Location loc) {
        String worldName = (loc != null && loc.getWorld() != null) ? loc.getWorld().getName() : "world";
        int x = loc == null ? 0 : loc.getBlockX();
        int y = loc == null ? 0 : loc.getBlockY();
        int z = loc == null ? 0 : loc.getBlockZ();
        return worldName + ":" + x + "," + y + "," + z;
    }

    public ReadinessResult checkReadiness(BossDefinition boss) {
        if (boss == null) {
            return new ReadinessResult(ReadinessStatus.BLOCKED, "Không tìm thấy định nghĩa boss.");
        }
        boolean mmRequired = boss.requireMythicMobs() && boss.mythicMobId() != null;
        boolean bmRequired = boss.requireBetterModel() && boss.betterModelId() != null;
        boolean mmOk = !mmRequired || (mythicMobsHook.isAvailable() && mythicMobsHook.hasMobType(boss.mythicMobId()));
        boolean bmOk = !bmRequired || (betterModelHook.hasAnyBackendAvailable() && betterModelHook.hasModel(boss.betterModelId()));

        if (mmOk && bmOk) {
            return new ReadinessResult(ReadinessStatus.READY, "Đầy đủ BetterModel và MythicMobs.");
        }

        List<String> missing = new ArrayList<>();
        if (!mmOk) {
            missing.add(mythicMobsHook.isAvailable()
                ? "MythicMobs mob '" + boss.mythicMobId() + "'"
                : "plugin MythicMobs");
        }
        if (!bmOk) {
            missing.add(betterModelHook.hasAnyBackendAvailable()
                ? "BetterModel model '" + boss.betterModelId() + "'"
                : "plugin BetterModel");
        }
        String missingStr = String.join(", ", missing);

        if (boss.fallbackMobType() != null && !boss.attacks().isEmpty()) {
            return new ReadinessResult(ReadinessStatus.READY_FALLBACK,
                "Thiếu " + missingStr + " — dùng mob thay thế " + boss.fallbackMobType() + " kèm tín hiệu né đòn.");
        }
        return new ReadinessResult(ReadinessStatus.BLOCKED,
            "Không thể mở trận vì thiếu " + missingStr + " (đã giữ nguyên vật phẩm triệu hồi).");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAltarInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || customBlockManager == null) {
            return;
        }
        Optional<AssetId> blockIdOpt = customBlockManager.getCustomBlockId(block);
        if (blockIdOpt.isEmpty()) {
            return;
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        if (snap == null || snap.bosses().isEmpty()) {
            return;
        }
        BossDefinition matching = null;
        for (BossDefinition boss : snap.bosses().values()) {
            if (boss.ritual() != null && blockIdOpt.get().equals(boss.ritual().altarBlockId())) {
                matching = boss;
                break;
            }
        }
        if (matching == null) {
            return;
        }
        ItemStack hand = event.getItem();
        if (matching.ritual().catalystItemId() != null) {
            Optional<AssetId> heldId = hand == null ? Optional.empty() : itemFactory.identify(hand);
            if (heldId.isEmpty() || !heldId.get().equals(matching.ritual().catalystItemId())) {
                return;
            }
        }
        event.setCancelled(true);
        RitualResult res = tryStartRitual(event.getPlayer(), block.getLocation(), hand, matching);
        event.getPlayer().sendMessage("[MythicAssets] " + res.message());
    }

    public RitualResult tryStartRitual(Player player, Location altarLoc, ItemStack catalystStack, BossDefinition boss) {
        if (player == null || altarLoc == null || boss == null) {
            return new RitualResult(false, "Thiếu thông tin nghi lễ.", null, ReadinessStatus.BLOCKED);
        }
        ReadinessResult readiness = checkReadiness(boss);
        if (!readiness.canStart()) {
            return new RitualResult(false, readiness.reason(), null, readiness.status());
        }

        String key = altarKey(altarLoc);
        long now = clockMs.getAsLong();
        long cdUntil = altarCooldownUntilMs.getOrDefault(key, 0L);
        if (now < cdUntil) {
            long remSec = Math.max(1L, (cdUntil - now + 999L) / 1000L);
            return new RitualResult(false,
                "Bàn thờ đang hồi năng lượng (" + remSec + "s). Vật phẩm không bị tiêu hao.",
                null, readiness.status());
        }

        String encId = boss.id().path() + "-" + now + "-" + encounterSeq.incrementAndGet();
        BossEncounterStateMachine sm = new BossEncounterStateMachine(encId, boss, key, player.getUniqueId());
        boolean usingFallback = readiness.status() == ReadinessStatus.READY_FALLBACK;
        ActiveEncounter ae = new ActiveEncounter(sm, altarLoc.clone(), usingFallback);

        // Atomic single-encounter lock per altar
        if (activeByAltar.putIfAbsent(key, ae) != null) {
            return new RitualResult(false,
                "Một trận boss đang diễn ra tại bàn thờ này. Vật phẩm không bị tiêu hao.",
                null, readiness.status());
        }

        Location spawnLoc = altarLoc.clone().add(0.5, 1.0, 0.5);
        Optional<Entity> spawned = Optional.empty();
        if (!usingFallback && boss.mythicMobId() != null && mythicMobsHook.isAvailable()) {
            spawned = mythicMobsHook.spawnMythicMob(boss.mythicMobId(), spawnLoc);
        }
        if (spawned.isEmpty() && boss.fallbackMobType() != null) {
            spawned = fallbackSpawner.spawnFallback(spawnLoc, boss.fallbackMobType());
            ae.usingFallback = true;
        }
        if (spawned.isEmpty()) {
            activeByAltar.remove(key, ae);
            return new RitualResult(false,
                "Không thể triệu hồi boss (spawn thất bại). Vật phẩm không bị tiêu hao.",
                null, ReadinessStatus.BLOCKED);
        }

        // Consume catalyst ONLY after encounter lock and spawn both succeeded
        if (boss.ritual() != null && boss.ritual().consumeCatalyst()
            && catalystStack != null && player.getGameMode() != GameMode.CREATIVE) {
            int nextAmt = catalystStack.getAmount() - 1;
            catalystStack.setAmount(Math.max(0, nextAmt));
        }

        Entity entity = spawned.get();
        ae.bossEntity = entity;
        altarByEntityId.put(entity.getUniqueId(), key);
        if (!ae.usingFallback && boss.betterModelId() != null) {
            betterModelHook.attachModel(entity, boss.betterModelId());
        }

        if (boss.ritual() != null) {
            playConfiguredEffect(player, spawnLoc, boss.ritual().summonEffect());
            if (boss.ritual().sound() != null && spawnLoc.getWorld() != null) {
                spawnLoc.getWorld().playSound(spawnLoc, boss.ritual().sound(), SoundCategory.HOSTILE, 1.0f, 1.0f);
            }
            if (spawnLoc.getWorld() != null) {
                double rSq = boss.ritual().activationRadius() * boss.ritual().activationRadius();
                for (Player nearby : spawnLoc.getWorld().getPlayers()) {
                    if (nearby != null && nearby.getLocation() != null && nearby.getLocation().distanceSquared(spawnLoc) <= rSq) {
                        sm.recordParticipant(nearby.getUniqueId());
                    }
                }
            }
        }

        ae.bossBar = createBossBar(boss);
        if (ae.bossBar != null && spawnLoc.getWorld() != null) {
            for (Player p : spawnLoc.getWorld().getPlayers()) {
                syncViewerToEncounter(p, ae);
            }
        }

        sm.activate();
        if (ae.usingFallback && !boss.attacks().isEmpty() && aiTaskScheduler != null) {
            String encKey = key;
            ae.standaloneAiTask = aiTaskScheduler.scheduleRepeating(() -> {
                Collection<? extends Player> players = (ae.bossEntity != null && ae.bossEntity.getWorld() != null)
                    ? ae.bossEntity.getWorld().getPlayers()
                    : (spawnLoc.getWorld() != null ? spawnLoc.getWorld().getPlayers() : List.of());
                tickStandaloneBossAi(encKey, players, true);
            }, 10L, 10L);
        }
        String msg = ae.usingFallback
            ? "Đã triệu hồi " + boss.displayName() + " (chế độ thay thế: " + boss.fallbackMobType() + ")."
            : "Đã triệu hồi " + boss.displayName() + "!";
        return new RitualResult(true, msg, encId, readiness.status());
    }

    /**
     * Starts a telegraphed attack on an active encounter, rendering exact geometry matching
     * the strike hitbox. Returns {@code false} if the attack cannot start.
     */
    public boolean triggerTelegraph(
        String altarKey,
        String attackId,
        Location origin,
        float facingYawDeg,
        Collection<? extends Player> viewers,
        boolean scheduleStrike
    ) {
        ActiveEncounter ae = activeByAltar.get(altarKey);
        if (ae == null || origin == null) {
            return false;
        }
        BossDefinition.TelegraphAttackSpec attack = ae.sm.boss().findAttack(attackId);
        if (attack == null) {
            return false;
        }
        if (!ae.sm.beginTelegraph(attack, origin.getX(), origin.getY(), origin.getZ(), facingYawDeg, 0L)) {
            return false;
        }
        if (ae.bossEntity != null && attack.animation() != null && !ae.usingFallback) {
            betterModelHook.playEntityAnimation(ae.bossEntity, attack.animation());
        }
        if (attack.sound() != null && origin.getWorld() != null) {
            origin.getWorld().playSound(origin, attack.sound(), SoundCategory.HOSTILE, 1.0f, 1.0f);
        }
        renderTelegraphPoints(origin, attack, facingYawDeg, 0.5, viewers);

        if (scheduleStrike && plugin != null) {
            ae.pendingStrikeTask = Bukkit.getScheduler().runTaskLater(plugin, () ->
                executeTelegraphStrike(altarKey, origin, viewers), attack.telegraphTicks());
        }
        return true;
    }

    public boolean interruptTelegraph(String altarKey) {
        ActiveEncounter ae = activeByAltar.get(altarKey);
        if (ae == null) {
            return false;
        }
        if (ae.pendingStrikeTask != null) {
            ae.pendingStrikeTask.cancel();
            ae.pendingStrikeTask = null;
        }
        return ae.sm.interruptTelegraph();
    }

    /**
     * Drives basic vanilla-mob AI + scripted telegraph attacks for encounters running without
     * MythicMobs (§13 "Giới hạn cam kết"). Returns {@code true} if a telegraph attack was triggered.
     */
    public boolean tickStandaloneBossAi(String altarKey, Collection<? extends Player> players) {
        return tickStandaloneBossAi(altarKey, players, false);
    }

    public boolean tickStandaloneBossAi(String altarKey, Collection<? extends Player> players, boolean scheduleStrike) {
        ActiveEncounter ae = activeByAltar.get(altarKey);
        if (ae == null || !ae.usingFallback || ae.bossEntity == null || ae.sm.boss().attacks().isEmpty()) {
            return false;
        }
        if (ae.sm.activeTelegraph().isPresent() || players == null || players.isEmpty()) {
            return false;
        }
        long now = clockMs.getAsLong();
        if (now < ae.nextStandaloneAiAttackAtMs) {
            return false;
        }
        Location bossLoc = ae.bossEntity.getLocation();
        if (bossLoc == null) {
            return false;
        }
        double radius = ae.sm.boss().ritual() != null ? ae.sm.boss().ritual().activationRadius() : 16.0;
        double bestDistSq = radius * radius;
        Player nearest = null;
        for (Player p : players) {
            if (p == null || !p.isOnline() || p.getLocation() == null) {
                continue;
            }
            if (bossLoc.getWorld() != null && p.getLocation().getWorld() != null
                && !bossLoc.getWorld().equals(p.getLocation().getWorld())) {
                continue;
            }
            double dSq = p.getLocation().distanceSquared(bossLoc);
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                nearest = p;
            }
        }
        if (nearest == null) {
            return false;
        }
        Location tLoc = nearest.getLocation();
        double dx = tLoc.getX() - bossLoc.getX();
        double dz = tLoc.getZ() - bossLoc.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        List<BossDefinition.TelegraphAttackSpec> attacks = ae.sm.boss().attacks();
        int idx = Math.floorMod(ae.standaloneAttackCursor++, attacks.size());
        BossDefinition.TelegraphAttackSpec attack = attacks.get(idx);
        boolean triggered = triggerTelegraph(altarKey, attack.id(), bossLoc, yaw, players, scheduleStrike);
        if (triggered) {
            ae.nextStandaloneAiAttackAtMs = now + Math.max(2000L, attack.telegraphTicks() * 50L + 1500L);
        }
        return triggered;
    }

    /**
     * Executes the active telegraph strike if it was not interrupted. Returns the number of
     * players damaged inside the exact {@link TelegraphGeometry} hitbox.
     */
    public int executeTelegraphStrike(String altarKey, Location strikeOrigin, Collection<? extends Player> targets) {
        ActiveEncounter ae = activeByAltar.get(altarKey);
        if (ae == null) {
            return 0;
        }
        ae.pendingStrikeTask = null;
        Optional<BossEncounterStateMachine.ActiveTelegraph> opt = ae.sm.completeTelegraphStrike();
        if (opt.isEmpty()) {
            return 0;
        }
        BossEncounterStateMachine.ActiveTelegraph tel = opt.get();
        BossDefinition.TelegraphAttackSpec atk = tel.attack();
        if (strikeOrigin != null) {
            playConfiguredEffect(null, strikeOrigin, atk.strikeEffect());
        }
        int hitCount = 0;
        if (targets != null) {
            for (Player target : targets) {
                if (target == null || !target.isOnline()) {
                    continue;
                }
                Location tl = target.getLocation();
                if (tl == null) {
                    continue;
                }
                if (TelegraphGeometry.isPointInside(atk, tel.originX(), tel.originZ(), tel.facingYawDeg(), tl.getX(), tl.getZ())) {
                    if (atk.damage() > 0.0) {
                        target.damage(atk.damage(), ae.bossEntity);
                    }
                    hitCount++;
                }
            }
        }
        return hitCount;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBossDamaged(EntityDamageByEntityEvent event) {
        String key = altarByEntityId.get(event.getEntity().getUniqueId());
        if (key == null) {
            return;
        }
        ActiveEncounter ae = activeByAltar.get(key);
        if (ae == null) {
            return;
        }
        if (event.getDamager() instanceof Player attacker) {
            ae.sm.recordDamage(attacker.getUniqueId(), event.getFinalDamage());
        }
        ae.sm.recordHitReact(clockMs.getAsLong(), 200L);

        if (event.getEntity() instanceof LivingEntity living) {
            AttributeInstance maxHpAttr = living.getAttribute(Attribute.MAX_HEALTH);
            double maxHp = maxHpAttr != null ? maxHpAttr.getValue() : 100.0;
            double nextHp = Math.max(0.0, living.getHealth() - event.getFinalDamage());
            double ratio = maxHp > 0.0 ? nextHp / maxHp : 0.0;
            if (ae.bossBar != null) {
                ae.bossBar.setProgress(Math.max(0.0, Math.min(1.0, ratio)));
            }
            handlePhaseCheck(ae, ratio, living.getLocation());
        }
    }

    public Optional<BossDefinition.PhaseSpec> handlePhaseCheck(String altarKey, double hpRatio, Location loc) {
        ActiveEncounter ae = activeByAltar.get(altarKey);
        if (ae == null) {
            return Optional.empty();
        }
        return handlePhaseCheck(ae, hpRatio, loc);
    }

    private Optional<BossDefinition.PhaseSpec> handlePhaseCheck(ActiveEncounter ae, double hpRatio, Location loc) {
        Optional<BossDefinition.PhaseSpec> phaseOpt = ae.sm.evaluatePhaseTransition(hpRatio);
        if (phaseOpt.isEmpty()) {
            return Optional.empty();
        }
        if (ae.pendingStrikeTask != null) {
            ae.pendingStrikeTask.cancel();
            ae.pendingStrikeTask = null;
        }
        BossDefinition.PhaseSpec phase = phaseOpt.get();
        if (ae.bossEntity != null && phase.animation() != null && !ae.usingFallback) {
            betterModelHook.playEntityAnimation(ae.bossEntity, phase.animation());
        }
        if (loc != null) {
            playConfiguredEffect(null, loc, phase.transitionEffect());
            if (phase.sound() != null && loc.getWorld() != null) {
                loc.getWorld().playSound(loc, phase.sound(), SoundCategory.HOSTILE, 1.0f, 1.0f);
            }
        }
        if (phase.announcement() != null && ae.bossBar != null) {
            for (Player viewer : ae.bossBar.getPlayers()) {
                viewer.sendMessage(TextFormatter.format(phase.announcement(), emojiSupplier.get()));
            }
        }
        ae.sm.finishPhaseTransition();
        return phaseOpt;
    }

    @EventHandler
    public void onBossDeath(EntityDeathEvent event) {
        String key = altarByEntityId.get(event.getEntity().getUniqueId());
        if (key != null) {
            completeEncounter(key);
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        syncViewer(event.getPlayer());
    }

    @EventHandler
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        syncViewer(event.getPlayer());
    }

    public void syncViewer(Player player) {
        if (player == null) {
            return;
        }
        for (ActiveEncounter ae : activeByAltar.values()) {
            syncViewerToEncounter(player, ae);
        }
    }

    private void syncViewerToEncounter(Player player, ActiveEncounter ae) {
        if (ae.bossBar == null || player == null) {
            return;
        }
        Location pLoc = player.getLocation();
        World bossWorld = ae.altarLocation.getWorld();
        boolean sameWorld = pLoc != null && bossWorld != null && bossWorld.equals(pLoc.getWorld());
        double range = ae.sm.boss().rewards().participationRadius();
        if (sameWorld && pLoc.distanceSquared(ae.altarLocation) <= range * range) {
            ae.bossBar.addPlayer(player);
            ae.sm.recordParticipant(player.getUniqueId());
        } else {
            ae.bossBar.removePlayer(player);
        }
    }

    public List<UUID> completeEncounter(String altarKey) {
        ActiveEncounter ae = activeByAltar.remove(altarKey);
        if (ae == null) {
            return List.of();
        }
        cleanupEncounterVisuals(ae);
        if (!ae.sm.defeat()) {
            return List.of();
        }
        long now = clockMs.getAsLong();
        long cdMs = ae.sm.boss().ritual() != null ? ae.sm.boss().ritual().cooldownMs() : defaultCooldownMs;
        if (cdMs > 0L) {
            altarCooldownUntilMs.put(altarKey, now + cdMs);
        }
        if (rewardLedger != null && rewardLedger.isWriteLocked()) {
            if (plugin != null && plugin.getLogger() != null) {
                plugin.getLogger().warning("[BossEncounterManager] Bỏ qua phát thưởng vì boss-rewards.json đang bị khóa ghi: " + rewardLedger.getWriteLockReason());
            }
            return List.of();
        }
        List<UUID> rewarded = ae.sm.resolveEligibleRewardPlayers(rewardLedger, now);
        persistLedgerQuietly();

        AssetRegistrySnapshot snap = snapshotSupplier.get();
        EmojiReplacer replacer = emojiSupplier.get();
        BossDefinition.RewardSpec rw = ae.sm.boss().rewards();
        for (UUID uuid : rewarded) {
            Player player = null;
            try {
                if (Bukkit.getServer() != null) {
                    player = Bukkit.getPlayer(uuid);
                }
            } catch (Throwable ignored) {
            }
            final Player targetPlayer = player;
            if (targetPlayer != null && snap != null && itemFactory != null) {
                for (BossDefinition.RewardItemSpec itemSpec : rw.items()) {
                    try {
                        itemFactory.createItem(snap, replacer, AssetId.parse(itemSpec.itemId()), itemSpec.amount())
                            .ifPresent(stack -> targetPlayer.getInventory().addItem(stack));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            if (unlockCallback != null && (!rw.unlockEmotes().isEmpty() || !rw.unlockCosmetics().isEmpty())) {
                unlockCallback.accept(new RewardGrant(uuid, ae.sm.boss(), rw.unlockEmotes(), rw.unlockCosmetics()));
            }
        }
        return rewarded;
    }

    public boolean cancelEncounter(String altarKey, String reason) {
        ActiveEncounter ae = activeByAltar.remove(altarKey);
        if (ae == null) {
            return false;
        }
        cleanupEncounterVisuals(ae);
        boolean cancelled = ae.sm.cancel();
        if (ae.bossEntity != null) {
            if (!ae.usingFallback) {
                mythicMobsHook.despawnMob(ae.bossEntity);
            } else {
                ae.bossEntity.remove();
            }
        }
        if (reason != null && !reason.isBlank() && ae.bossBar != null) {
            for (Player viewer : new ArrayList<>(ae.bossBar.getPlayers())) {
                viewer.sendMessage("[MythicAssets] Trận boss đã hủy: " + reason);
            }
        }
        return cancelled;
    }

    public void cancelAll() {
        for (String key : new ArrayList<>(activeByAltar.keySet())) {
            cancelEncounter(key, "Plugin đang tắt hoặc reload.");
        }
    }

    public void previewTelegraph(Player viewer, BossDefinition boss, String attackId, boolean reduced) {
        if (viewer == null || boss == null) {
            return;
        }
        BossDefinition.TelegraphAttackSpec attack = boss.findAttack(attackId);
        if (attack == null) {
            viewer.sendMessage("[MythicAssets] Không tìm thấy attack '" + attackId + "' trong boss " + boss.id());
            return;
        }
        Location loc = viewer.getLocation();
        float yaw = loc != null ? loc.getYaw() : 0f;
        int pts = renderTelegraphPoints(loc, attack, yaw, 0.75, List.of(viewer), reduced);
        viewer.sendMessage("[MythicAssets] Preview telegraph " + boss.id() + "/" + attack.id()
            + " (" + attack.shape() + ", r=" + attack.radius() + ", w=" + attack.width()
            + ", angle=" + attack.angleDegrees() + ", particles=" + pts + (reduced ? ", REDUCED" : "") + ").");
    }

    public String formatStatusReport() {
        if (activeByAltar.isEmpty()) {
            return "[MythicAssets] Không có trận boss nào đang hoạt động (tổng thưởng đã ghi nhận: " + rewardLedger.totalClaims() + ").";
        }
        StringBuilder sb = new StringBuilder("[MythicAssets] Active Bosses (").append(activeByAltar.size()).append("):");
        for (ActiveEncounter ae : activeByAltar.values()) {
            sb.append("\n  - ").append(ae.sm.boss().id())
                .append(" @ ").append(ae.sm.altarKey())
                .append(" state=").append(ae.sm.state())
                .append(" phase=").append(ae.sm.currentPhaseIndex() + 1)
                .append(ae.usingFallback ? " [fallback]" : "");
        }
        return sb.toString();
    }

    public String formatRewardsReport(String bossId) {
        var claims = (bossId == null || bossId.isBlank())
            ? List.<RewardLedger.RewardClaim>of()
            : rewardLedger.listClaimsForBoss(bossId);
        if (bossId == null || bossId.isBlank()) {
            return "[MythicAssets] Tổng lượt nhận thưởng đã lưu: " + rewardLedger.totalClaims();
        }
        return "[MythicAssets] Boss " + bossId + ": " + claims.size() + " lượt nhận thưởng đã ghi nhận.";
    }

    private void cleanupEncounterVisuals(ActiveEncounter ae) {
        if (ae.standaloneAiTask != null) {
            ae.standaloneAiTask.cancel();
            ae.standaloneAiTask = null;
        }
        if (ae.pendingStrikeTask != null) {
            ae.pendingStrikeTask.cancel();
            ae.pendingStrikeTask = null;
        }
        if (ae.bossEntity != null) {
            altarByEntityId.remove(ae.bossEntity.getUniqueId());
            if (!ae.usingFallback) {
                betterModelHook.detachModel(ae.bossEntity);
            }
        }
        if (ae.bossBar != null) {
            ae.bossBar.removeAll();
        }
    }

    private static AiTaskScheduler defaultAiScheduler(Plugin plugin) {
        if (plugin == null) {
            return null;
        }
        return (task, delay, period) -> {
            try {
                if (Bukkit.getServer() == null) {
                    return null;
                }
                BukkitTask bt = Bukkit.getScheduler().runTaskTimer(plugin, task, delay, period);
                return bt::cancel;
            } catch (Throwable ignored) {
                return null;
            }
        };
    }

    private int renderTelegraphPoints(
        Location origin, BossDefinition.TelegraphAttackSpec attack,
        float yaw, double progress01, Collection<? extends Player> viewers
    ) {
        return renderTelegraphPoints(origin, attack, yaw, progress01, viewers, false);
    }

    private int renderTelegraphPoints(
        Location origin, BossDefinition.TelegraphAttackSpec attack,
        float yaw, double progress01, Collection<? extends Player> viewers, boolean forceReduced
    ) {
        if (origin == null || viewers == null || viewers.isEmpty()) {
            return 0;
        }
        int spawned = 0;
        Particle.DustOptions dust = null;
        try {
            dust = new Particle.DustOptions(Color.fromRGB(0xB3, 0x3A, 0xD6), 1.2f);
        } catch (Throwable ignored) {
        }
        for (Player viewer : viewers) {
            if (viewer == null || !viewer.isOnline()) {
                continue;
            }
            boolean reduced = forceReduced || (effectManager != null
                && effectManager.getQuality(viewer.getUniqueId()) == EffectManager.QualityMode.REDUCED);
            List<EffectSamplePlanner.Point3D> pts = TelegraphGeometry.samplePoints(attack, yaw, progress01, reduced);
            for (EffectSamplePlanner.Point3D pt : pts) {
                Location pl = new Location(origin.getWorld(), origin.getX() + pt.x(), origin.getY() + pt.y(), origin.getZ() + pt.z());
                if (dust != null) {
                    viewer.spawnParticle(Particle.DUST, pl, 1, 0.0, 0.0, 0.0, 0.0, dust);
                } else {
                    viewer.spawnParticle(Particle.WITCH, pl, 1, 0.0, 0.0, 0.0, 0.0);
                }
                spawned++;
            }
        }
        return spawned;
    }

    private void playConfiguredEffect(Player caster, Location loc, String effectId) {
        if (effectManager == null || effectId == null || effectId.isBlank() || loc == null) {
            return;
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        if (snap == null) {
            return;
        }
        EffectDefinition def = snap.effects().get(effectId.toLowerCase(Locale.ROOT));
        if (def != null && loc.getWorld() != null) {
            effectManager.playEffect(caster, loc, loc.getDirection(), def, false);
        }
    }

    private BossBar createBossBar(BossDefinition boss) {
        try {
            if (Bukkit.getServer() == null) {
                return null;
            }
            return Bukkit.createBossBar(boss.displayName(), BarColor.PURPLE, BarStyle.SEGMENTED_10);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void persistLedgerQuietly() {
        if (rewardLedger == null || rewardLedger.isWriteLocked()) {
            return;
        }
        try {
            rewardLedger.save();
        } catch (IOException ex) {
            if (plugin != null && plugin.getLogger() != null) {
                plugin.getLogger().warning("[BossEncounterManager] Không thể lưu boss-rewards.json: " + ex.getMessage());
            }
        }
    }

    private static Optional<Entity> defaultFallbackSpawn(Location location, String fallbackMobType) {
        if (location == null || location.getWorld() == null || fallbackMobType == null) {
            return Optional.empty();
        }
        try {
            EntityType type = EntityType.valueOf(fallbackMobType.trim().toUpperCase(Locale.ROOT));
            return Optional.of(location.getWorld().spawnEntity(location, type));
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }
}
