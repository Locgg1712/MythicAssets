package dev.mythicassets.paper.entity;

import dev.mythicassets.core.bbmodel.PropStateMachine;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.EntityDefinition;
import dev.mythicassets.paper.api.event.MythicNpcInteractEvent;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Runtime manager for custom entities (§8): animated {@code DECORATIVE} props (Mốc B),
 * interactive {@code NPC}s with quest-plugin event hooks, {@code MOB} spawns, safe player
 * {@code DISGUISE} with PvP/damage restore guards, and author hitbox/LOD inspection tools.
 */
public final class EntityManager implements Listener {

    public enum LodTier {
        FULL,
        REDUCED,
        CULLED
    }

    public record ActionResult(boolean ok, String message, Entity entity) {
    }

    public record WireframePoint(double x, double y, double z) {
    }

    @FunctionalInterface
    public interface EntitySpawner {
        Optional<Entity> spawn(Location location, EntityDefinition def);
    }

    @FunctionalInterface
    public interface TaskHandle {
        void cancel();
    }

    @FunctionalInterface
    public interface TaskScheduler {
        TaskHandle scheduleRepeating(Runnable task, long delayTicks, long periodTicks);
    }

    private static final class SpawnedEntity {
        final EntityDefinition definition;
        final Entity entity;
        final PropStateMachine propState;

        SpawnedEntity(EntityDefinition definition, Entity entity, PropStateMachine propState) {
            this.definition = definition;
            this.entity = entity;
            this.propState = propState;
        }
    }

    private record ActiveDisguise(EntityDefinition definition, Player player, boolean hadInvisible) {
    }

    private final Plugin plugin;
    private final PaperItemFactory itemFactory;
    private final BetterModelHook betterModelHook;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final EntitySpawner spawner;
    private final LongSupplier clockMs;
    private final TaskScheduler taskScheduler;

    private final Map<UUID, SpawnedEntity> spawned = new ConcurrentHashMap<>();
    private final Map<UUID, ActiveDisguise> disguises = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastToggleByEntity = new ConcurrentHashMap<>();
    private final Map<String, Long> lastNpcInteractByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, Location> mobHomes = new ConcurrentHashMap<>();
    private volatile long propToggleDebounceMs = 50L;
    private volatile long npcInteractCooldownMs = 250L;
    private volatile int activeMobCap = 50;
    private volatile double defaultMobLeashDistance = 24.0;
    private volatile boolean persistPropStateOnUnload = false;
    private volatile TaskHandle propTickTask;
    private final java.util.concurrent.atomic.AtomicLong propTickCount = new java.util.concurrent.atomic.AtomicLong();

    public void setPropToggleDebounceMs(long ms) {
        this.propToggleDebounceMs = Math.max(0L, ms);
    }

    public void setNpcInteractCooldownMs(long ms) {
        this.npcInteractCooldownMs = Math.max(0L, ms);
    }

    public void setActiveMobCap(int cap) {
        this.activeMobCap = Math.max(0, cap);
    }

    public void setDefaultMobLeashDistance(double dist) {
        this.defaultMobLeashDistance = (Double.isFinite(dist) && dist > 0.0) ? dist : 24.0;
    }

    public void setPersistPropStateOnUnload(boolean persist) {
        this.persistPropStateOnUnload = persist;
    }

    public boolean isPersistPropStateOnUnload() {
        return persistPropStateOnUnload;
    }

    public EntityManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        BetterModelHook betterModelHook,
        Supplier<AssetRegistrySnapshot> snapshotSupplier
    ) {
        this(plugin, itemFactory, betterModelHook, snapshotSupplier,
            EntityManager::defaultSpawn, System::currentTimeMillis, defaultScheduler(plugin));
    }

    public EntityManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        BetterModelHook betterModelHook,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        EntitySpawner spawner,
        LongSupplier clockMs
    ) {
        this(plugin, itemFactory, betterModelHook, snapshotSupplier, spawner, clockMs, defaultScheduler(plugin));
    }

    public EntityManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        BetterModelHook betterModelHook,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        EntitySpawner spawner,
        LongSupplier clockMs,
        TaskScheduler taskScheduler
    ) {
        this.plugin = plugin;
        this.itemFactory = itemFactory;
        this.betterModelHook = betterModelHook;
        this.snapshotSupplier = snapshotSupplier;
        this.spawner = spawner != null ? spawner : EntityManager::defaultSpawn;
        this.clockMs = clockMs != null ? clockMs : System::currentTimeMillis;
        this.taskScheduler = taskScheduler;
    }

    public boolean isPropTickTaskRunning() {
        return propTickTask != null;
    }

    public long propTickCount() {
        return propTickCount.get();
    }

    public int spawnedCount() {
        return spawned.size();
    }

    public int activeDisguiseCount() {
        return disguises.size();
    }

    public boolean isDisguised(UUID playerId) {
        return playerId != null && disguises.containsKey(playerId);
    }

    public Optional<AssetId> getDisguiseId(UUID playerId) {
        ActiveDisguise d = playerId == null ? null : disguises.get(playerId);
        return d == null ? Optional.empty() : Optional.of(d.definition.id());
    }

    public Optional<PropStateMachine.PropState> getPropState(UUID entityId) {
        SpawnedEntity se = entityId == null ? null : spawned.get(entityId);
        return (se == null || se.propState == null) ? Optional.empty() : Optional.of(se.propState.state());
    }

    public int activeMobCount() {
        return mobHomes.size();
    }

    public int tickMobLeashes() {
        int returned = 0;
        for (Map.Entry<UUID, Location> entry : mobHomes.entrySet()) {
            SpawnedEntity se = spawned.get(entry.getKey());
            Location home = entry.getValue();
            if (se == null || home == null || home.getWorld() == null) {
                continue;
            }
            Location cur = se.entity.getLocation();
            if (cur == null || cur.getWorld() == null) {
                continue;
            }
            int cx = home.getBlockX() >> 4;
            int cz = home.getBlockZ() >> 4;
            if (!home.getWorld().isChunkLoaded(cx, cz)) {
                continue; // Never force-load unloaded chunks (E16)
            }
            boolean differentWorld = !home.getWorld().equals(cur.getWorld());
            double maxDistSq = defaultMobLeashDistance * defaultMobLeashDistance;
            if (differentWorld || cur.distanceSquared(home) > maxDistSq) {
                se.entity.teleport(home);
                returned++;
            }
        }
        return returned;
    }

    public ActionResult spawnEntity(Location loc, AssetId entityId) {
        if (loc == null || entityId == null) {
            return new ActionResult(false, "Thiếu vị trí hoặc ID entity.", null);
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        EntityDefinition def = snap == null ? null : snap.entities().get(entityId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy entity: " + entityId, null);
        }
        if (def.role() == EntityDefinition.EntityRole.MOB && mobHomes.size() >= activeMobCap) {
            return new ActionResult(false, "Đã đạt giới hạn mob hoạt động (" + activeMobCap + ").", null);
        }
        Optional<Entity> opt = spawner.spawn(loc, def);
        if (opt.isEmpty()) {
            return new ActionResult(false, "Không thể triệu hồi entity " + entityId + ".", null);
        }
        Entity entity = opt.get();
        configureByRole(entity, def, snap);
        attachModelIfConfigured(entity, def, snap);
        PropStateMachine psm = def.role() == EntityDefinition.EntityRole.DECORATIVE
            ? PropStateMachine.defaultGate()
            : null;
        spawned.put(entity.getUniqueId(), new SpawnedEntity(def, entity, psm));
        if (def.role() == EntityDefinition.EntityRole.MOB) {
            mobHomes.put(entity.getUniqueId(), loc.clone());
        }
        updatePropTickScheduling();
        return new ActionResult(true, "Đã triệu hồi " + def.displayName() + " (" + def.role() + ").", entity);
    }

    public boolean removeEntity(UUID entityId) {
        if (entityId == null) {
            return false;
        }
        SpawnedEntity se = spawned.remove(entityId);
        mobHomes.remove(entityId);
        lastToggleByEntity.remove(entityId);
        if (se == null) {
            return false;
        }
        if (betterModelHook != null) {
            betterModelHook.detachModel(se.entity);
        }
        se.entity.remove();
        updatePropTickScheduling();
        return true;
    }

    public ActionResult interactEntity(Player player, Entity target) {
        if (player == null || target == null) {
            return new ActionResult(false, "Thiếu thông tin tương tác.", null);
        }
        SpawnedEntity se = spawned.get(target.getUniqueId());
        if (se == null) {
            return new ActionResult(false, "Đối tượng không thuộc MythicAssets.", null);
        }
        EntityDefinition def = se.definition;
        long now = clockMs.getAsLong();
        if (def.role() == EntityDefinition.EntityRole.DECORATIVE && se.propState != null) {
            Long lastToggle = lastToggleByEntity.get(target.getUniqueId());
            if (lastToggle != null && propToggleDebounceMs > 0L && (now - lastToggle) < propToggleDebounceMs) {
                return new ActionResult(false, "Đạo cụ đang chuyển trạng thái, vui lòng chờ giây lát.", target);
            }
            lastToggleByEntity.put(target.getUniqueId(), now);
            PropStateMachine.PropState next = se.propState.toggle(now);
            String anim = se.propState.currentAnimation();
            if (betterModelHook != null && anim != null) {
                betterModelHook.playEntityAnimation(target, anim);
            }
            updatePropTickScheduling();
            return new ActionResult(true, def.displayName() + " -> " + next + " (" + anim + ").", target);
        }
        if (def.role() == EntityDefinition.EntityRole.NPC) {
            String cdKey = player.getUniqueId() + "|" + target.getUniqueId();
            Long lastClick = lastNpcInteractByPlayer.get(cdKey);
            if (lastClick != null && npcInteractCooldownMs > 0L && (now - lastClick) < npcInteractCooldownMs) {
                return new ActionResult(false, "Vui lòng chờ trước khi tương tác lại NPC.", target);
            }
            lastNpcInteractByPlayer.put(cdKey, now);
            boolean cancelled = false;
            try {
                if (Bukkit.getServer() != null) {
                    MythicNpcInteractEvent ev = new MythicNpcInteractEvent(
                        player, def.id(), target, def.questHookId(), def.greetingMessage()
                    );
                    Bukkit.getPluginManager().callEvent(ev);
                    cancelled = ev.isCancelled();
                }
            } catch (Throwable ignored) {
                // Headless unit test without Bukkit server.
            }
            if (cancelled) {
                return new ActionResult(false, "Tương tác NPC đã bị addon hủy.", target);
            }
            if (def.interactAnimation() != null && betterModelHook != null) {
                betterModelHook.playEntityAnimation(target, def.interactAnimation());
            }
            if (def.greetingMessage() != null && !def.greetingMessage().isBlank()) {
                player.sendMessage("[" + def.displayName() + "] " + def.greetingMessage());
            }
            return new ActionResult(true, "Đã tương tác NPC " + def.displayName() + ".", target);
        }
        return new ActionResult(false, "Entity vai trò " + def.role() + " không hỗ trợ tương tác trực tiếp.", target);
    }

    public void tickProps() {
        long now = clockMs.getAsLong();
        propTickCount.incrementAndGet();
        boolean anyNeedsTick = false;
        for (SpawnedEntity se : spawned.values()) {
            if (se.propState == null) {
                continue;
            }
            PropStateMachine.PropState before = se.propState.state();
            PropStateMachine.PropState after = se.propState.tick(now);
            if (before != after && betterModelHook != null) {
                betterModelHook.playEntityAnimation(se.entity, se.propState.currentAnimation());
            }
            if (se.propState.needsTick()) {
                anyNeedsTick = true;
            }
        }
        if (!anyNeedsTick) {
            stopPropTickTask();
        }
    }

    private synchronized void updatePropTickScheduling() {
        boolean anyNeedsTick = false;
        for (SpawnedEntity se : spawned.values()) {
            if (se.propState != null && se.propState.needsTick()) {
                anyNeedsTick = true;
                break;
            }
        }
        if (anyNeedsTick && propTickTask == null && taskScheduler != null) {
            propTickTask = taskScheduler.scheduleRepeating(this::tickProps, 2L, 2L);
        } else if (!anyNeedsTick && propTickTask != null) {
            stopPropTickTask();
        }
    }

    private synchronized void stopPropTickTask() {
        if (propTickTask != null) {
            propTickTask.cancel();
            propTickTask = null;
        }
    }

    private static TaskScheduler defaultScheduler(Plugin plugin) {
        if (plugin == null) {
            return null;
        }
        return (task, delay, period) -> {
            try {
                if (Bukkit.getServer() == null) {
                    return null;
                }
                var bukkitTask = Bukkit.getScheduler().runTaskTimer(plugin, task, delay, period);
                return bukkitTask::cancel;
            } catch (Throwable ignored) {
                return null;
            }
        };
    }

    public ActionResult applyDisguise(Player player, AssetId entityId) {
        if (player == null || entityId == null) {
            return new ActionResult(false, "Thiếu thông tin hóa thân.", null);
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        EntityDefinition def = snap == null ? null : snap.entities().get(entityId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy entity: " + entityId, null);
        }
        if (def.role() != EntityDefinition.EntityRole.DISGUISE) {
            return new ActionResult(false, "Entity '" + entityId + "' không phải vai trò DISGUISE.", null);
        }
        if (def.modelId() == null || betterModelHook == null || !betterModelHook.hasModel(def.modelId())) {
            return new ActionResult(false, "Thiếu model '" + def.modelId() + "' để hóa thân.", null);
        }
        removeDisguise(player, null);
        boolean hadInvisible = player.isInvisible();
        BbModelDefinition.RendererMode mode = resolveModelRenderer(snap, def.modelId());
        if (!betterModelHook.attachModel(player, def.modelId(), mode)) {
            return new ActionResult(false, "Không thể gắn model hóa thân '" + def.modelId() + "'.", null);
        }
        player.setInvisible(true);
        disguises.put(player.getUniqueId(), new ActiveDisguise(def, player, hadInvisible));
        return new ActionResult(true, "Đã hóa thân thành " + def.displayName() + ".", player);
    }

    public boolean removeDisguise(Player player, String reason) {
        if (player == null) {
            return false;
        }
        ActiveDisguise removed = disguises.remove(player.getUniqueId());
        if (removed == null) {
            return false;
        }
        if (betterModelHook != null) {
            betterModelHook.detachModel(player);
        }
        player.setInvisible(removed.hadInvisible);
        if (reason != null && !reason.isBlank()) {
            player.sendMessage("[MythicAssets] Đã trở lại hình dạng gốc (" + reason + ").");
        }
        return true;
    }

    public static LodTier evaluateLodTier(double distance, double lodDistance) {
        double threshold = (Double.isFinite(lodDistance) && lodDistance > 0.0) ? lodDistance : 32.0;
        if (!Double.isFinite(distance) || distance <= threshold * 0.5) {
            return LodTier.FULL;
        }
        if (distance <= threshold) {
            return LodTier.REDUCED;
        }
        return LodTier.CULLED;
    }

    public static List<WireframePoint> computeHitboxWireframe(EntityDefinition def, Location base) {
        if (def == null || base == null) {
            return List.of();
        }
        double hw = def.hitboxWidth() * 0.5;
        double h = def.hitboxHeight();
        double cx = base.getX();
        double cy = base.getY();
        double cz = base.getZ();
        return List.of(
            new WireframePoint(cx - hw, cy, cz - hw),
            new WireframePoint(cx + hw, cy, cz - hw),
            new WireframePoint(cx + hw, cy, cz + hw),
            new WireframePoint(cx - hw, cy, cz + hw),
            new WireframePoint(cx - hw, cy + h, cz - hw),
            new WireframePoint(cx + hw, cy + h, cz - hw),
            new WireframePoint(cx + hw, cy + h, cz + hw),
            new WireframePoint(cx - hw, cy + h, cz + hw)
        );
    }

    public String inspectEntity(Entity entity, EntityDefinition def) {
        if (def == null) {
            return "[MythicAssets] Không tìm thấy định nghĩa entity.";
        }
        String owner = (entity != null && betterModelHook != null)
            ? betterModelHook.getRendererOwner(entity.getUniqueId()).map(Enum::name).orElse("NONE")
            : "NONE";
        return "[MythicAssets] Entity " + def.id()
            + " | role=" + def.role()
            + " | model=" + (def.modelId() == null ? "none" : def.modelId())
            + " | renderer=" + owner
            + " | hitbox=" + def.hitboxWidth() + "x" + def.hitboxHeight()
            + " | lod=" + def.lodDistance();
    }

    @EventHandler
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Entity rightClicked = event.getRightClicked();
        if (spawned.containsKey(rightClicked.getUniqueId())) {
            event.setCancelled(true);
            interactEntity(event.getPlayer(), rightClicked);
        }
    }

    @EventHandler
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim && victim.getUniqueId() != null) {
            ActiveDisguise ad = disguises.get(victim.getUniqueId());
            if (ad != null && event.getDamager() instanceof Player && !ad.definition.disguiseAllowPvp()) {
                removeDisguise(victim, "tham gia PvP");
            }
        }
        if (event.getDamager() instanceof Player attacker && attacker.getUniqueId() != null) {
            ActiveDisguise ad = disguises.get(attacker.getUniqueId());
            if (ad != null && event.getEntity() instanceof Player && !ad.definition.disguiseAllowPvp()) {
                removeDisguise(attacker, "tấn công PvP");
            }
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && p.getUniqueId() != null && disguises.containsKey(p.getUniqueId())) {
            removeDisguise(p, "nhận sát thương");
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        removeDisguise(event.getPlayer(), "đổi thế giới");
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        removeDisguise(event.getEntity(), null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        removeDisguise(event.getPlayer(), null);
    }

    @EventHandler
    public void onChunkUnload(org.bukkit.event.world.ChunkUnloadEvent event) {
        if (event == null || event.getChunk() == null) {
            return;
        }
        org.bukkit.entity.Entity[] entities = event.getChunk().getEntities();
        if (entities == null) {
            return;
        }
        for (Entity entity : entities) {
            if (entity != null && entity.getUniqueId() != null && spawned.containsKey(entity.getUniqueId())) {
                removeEntity(entity.getUniqueId());
            }
        }
    }

    public void shutdown() {
        stopPropTickTask();
        for (UUID id : new ArrayList<>(spawned.keySet())) {
            removeEntity(id);
        }
        for (ActiveDisguise ad : new ArrayList<>(disguises.values())) {
            removeDisguise(ad.player, null);
        }
    }

    private void configureByRole(Entity entity, EntityDefinition def, AssetRegistrySnapshot snap) {
        try {
            entity.setCustomName(def.displayName());
            entity.setCustomNameVisible(true);
            if (def.role() == EntityDefinition.EntityRole.DECORATIVE || def.role() == EntityDefinition.EntityRole.NPC) {
                entity.setInvulnerable(true);
                entity.setSilent(true);
                if (entity instanceof LivingEntity le) {
                    le.setAI(false);
                    le.setCollidable(false);
                }
            }
            if (def.role() == EntityDefinition.EntityRole.NPC && entity instanceof LivingEntity le && itemFactory != null) {
                EntityEquipment eq = le.getEquipment();
                if (eq != null) {
                    applyNpcEquipment(eq, def.equipment(), snap);
                }
            }
            if (def.role() == EntityDefinition.EntityRole.MOB && entity instanceof Mob mob) {
                mob.setRemoveWhenFarAway(false);
            }
        } catch (Throwable ignored) {
        }
    }

    private void applyNpcEquipment(EntityEquipment eq, Map<String, String> items, AssetRegistrySnapshot snap) {
        for (Map.Entry<String, String> e : items.entrySet()) {
            Optional<ItemStack> stackOpt;
            try {
                stackOpt = itemFactory.createItem(snap, null, AssetId.parse(e.getValue()), 1);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            if (stackOpt.isEmpty()) {
                continue;
            }
            ItemStack st = stackOpt.get();
            switch (e.getKey()) {
                case "hand", "main_hand" -> eq.setItemInMainHand(st);
                case "off_hand" -> eq.setItemInOffHand(st);
                case "head", "helmet" -> eq.setHelmet(st);
                case "chest", "chestplate" -> eq.setChestplate(st);
                case "legs", "leggings" -> eq.setLeggings(st);
                case "feet", "boots" -> eq.setBoots(st);
                default -> {
                }
            }
        }
    }

    private void attachModelIfConfigured(Entity entity, EntityDefinition def, AssetRegistrySnapshot snap) {
        if (def.modelId() == null || betterModelHook == null) {
            return;
        }
        BbModelDefinition.RendererMode mode = resolveModelRenderer(snap, def.modelId());
        if (betterModelHook.attachModel(entity, def.modelId(), mode) && def.defaultAnimation() != null) {
            betterModelHook.playEntityAnimation(entity, def.defaultAnimation());
        }
    }

    private static BbModelDefinition.RendererMode resolveModelRenderer(AssetRegistrySnapshot snap, String modelId) {
        if (snap == null || modelId == null) {
            return BbModelDefinition.RendererMode.AUTO;
        }
        BbModelDefinition modelDef = snap.models().get(modelId.toLowerCase(Locale.ROOT));
        return modelDef == null ? BbModelDefinition.RendererMode.AUTO : modelDef.renderer();
    }

    private static Optional<Entity> defaultSpawn(Location loc, EntityDefinition def) {
        if (loc == null || loc.getWorld() == null) {
            return Optional.empty();
        }
        try {
            String raw = def.fallbackEntityType() != null
                ? def.fallbackEntityType()
                : (def.role() == EntityDefinition.EntityRole.NPC ? "VILLAGER" : "ARMOR_STAND");
            EntityType type = EntityType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            return Optional.of(loc.getWorld().spawnEntity(loc, type));
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }
}
