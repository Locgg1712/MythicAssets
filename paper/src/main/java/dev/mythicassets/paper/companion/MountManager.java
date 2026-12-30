package dev.mythicassets.paper.companion;

import dev.mythicassets.core.block.WorldRuleMatcher;
import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.SafeDismountPlanner;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Runtime controller for ground mounts (e.g. Duskfang).
 * Enforces spawn clearance, height ceiling, world/arena zone rules, safe dismount math,
 * and zero orphan seat entities on dismount, death, world change, quit, or shutdown.
 */
public final class MountManager implements Listener {

    public record ActionResult(boolean ok, String message) {
    }

    @FunctionalInterface
    public interface MountEntitySpawner {
        Optional<Entity> spawn(Location location, MountDefinition def);
    }

    private record PendingPassengerInvite(UUID driverId, UUID guestId, long expiresAtMs) {
    }

    private final class ActiveMount {
        final MountDefinition def;
        final Entity entity;
        final boolean usingFallback;
        final List<UUID> passengers = new ArrayList<>();
        final Map<UUID, Player> passengerRefs = new ConcurrentHashMap<>();

        ActiveMount(MountDefinition def, Entity entity, boolean usingFallback) {
            this.def = def;
            this.entity = entity;
            this.usingFallback = usingFallback;
        }
    }

    private final Plugin plugin;
    private final EffectManager effectManager;
    private final BetterModelHook betterModelHook;
    private final MountOwnershipStore store;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final MountEntitySpawner spawner;
    private final Function<World, SafeDismountPlanner.BlockOccupancy> occupancyFactory;

    private final Map<UUID, ActiveMount> activeByRider = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> driverByPassenger = new ConcurrentHashMap<>();
    private final Map<UUID, PendingPassengerInvite> pendingPassengerInvites = new ConcurrentHashMap<>();
    private volatile List<String> arenaWorlds = List.of();

    public MountManager(
        Plugin plugin,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        MountOwnershipStore store,
        Supplier<AssetRegistrySnapshot> snapshotSupplier
    ) {
        this(plugin, effectManager, betterModelHook, store, snapshotSupplier,
            MountManager::defaultSpawn, MountManager::worldOccupancy);
    }

    public MountManager(
        Plugin plugin,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        MountOwnershipStore store,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        MountEntitySpawner spawner,
        Function<World, SafeDismountPlanner.BlockOccupancy> occupancyFactory
    ) {
        this.plugin = plugin;
        this.effectManager = effectManager;
        this.betterModelHook = betterModelHook;
        this.store = store;
        this.snapshotSupplier = snapshotSupplier;
        this.spawner = spawner != null ? spawner : MountManager::defaultSpawn;
        this.occupancyFactory = occupancyFactory != null ? occupancyFactory : MountManager::worldOccupancy;
    }

    public void setArenaWorlds(List<String> patterns) {
        this.arenaWorlds = patterns == null ? List.of() : List.copyOf(patterns);
    }

    public MountOwnershipStore getStore() {
        return store;
    }

    public int activeMountCount() {
        return activeByRider.size();
    }

    public int passengerCount(UUID driverId) {
        ActiveMount am = driverId == null ? null : activeByRider.get(driverId);
        return am == null ? 0 : am.passengers.size();
    }

    public boolean unlockMount(UUID playerId, String mountId) {
        if (store.isWriteLocked()) {
            return false;
        }
        boolean ok = store.unlockMount(playerId, mountId);
        if (ok) {
            persistQuietly();
        }
        return ok;
    }

    public ActionResult summon(Player rider, AssetId mountId) {
        if (rider == null || mountId == null) {
            return new ActionResult(false, "Thiếu thông tin thú cưỡi.");
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        MountDefinition def = snap == null ? null : snap.mounts().get(mountId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy mount: " + mountId);
        }
        UUID uid = rider.getUniqueId();
        if (!store.hasMount(uid, mountId.asString())) {
            return new ActionResult(false, "Thú cưỡi đang khóa (" + def.unlockHint() + ").");
        }
        Location loc = rider.getLocation();
        if (loc == null || loc.getWorld() == null) {
            return new ActionResult(false, "Không xác định được vị trí.");
        }
        String worldName = loc.getWorld().getName();
        if (!isAllowedInWorld(def, worldName)) {
            return new ActionResult(false, "Không thể cưỡi tại khu vực " + worldName + ".");
        }
        if (SafeDismountPlanner.exceedsHeightLimit(loc.getY(), def.maxHeightY())) {
            return new ActionResult(false, "Vượt quá trần độ cao cho phép (" + def.maxHeightY() + ").");
        }
        SafeDismountPlanner.BlockOccupancy occ = occupancyFactory.apply(loc.getWorld());
        if (!SafeDismountPlanner.hasSpawnClearance(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), def.clearanceHeight(), occ)) {
            return new ActionResult(false, "Không đủ khoảng trống an toàn để triệu hồi thú cưỡi.");
        }

        // Dismount existing mount cleanly before summoning a new one
        dismount(rider, null);

        boolean bmReady = def.betterModelId() != null && betterModelHook != null
            && betterModelHook.hasAnyBackendAvailable() && betterModelHook.hasModel(def.betterModelId());
        if (!bmReady && def.fallbackEntityType() == null) {
            return new ActionResult(false, "Thiếu model '" + def.betterModelId() + "' trong BetterModel (chưa có entity thay thế).");
        }

        Optional<Entity> spawned = spawner.spawn(loc, def);
        if (spawned.isEmpty()) {
            return new ActionResult(false, "Không thể triệu hồi thú cưỡi lúc này.");
        }
        Entity entity = spawned.get();
        if (bmReady) {
            betterModelHook.attachModel(entity, def.betterModelId());
        }
        if (onMountStart != null) {
            onMountStart.accept(rider);
        }
        entity.addPassenger(rider);
        activeByRider.put(uid, new ActiveMount(def, entity, !bmReady));
        store.setLastActiveMount(uid, mountId.asString());
        recordSafePosition(uid, loc);
        persistQuietly();

        playSummonFeedback(rider, loc, def, snap);
        String suffix = bmReady ? "" : " (dùng hình dạng thay thế: " + def.fallbackEntityType() + ")";
        return new ActionResult(true, "Đã triệu hồi " + def.displayName() + " [" + def.mountType() + "]" + suffix + ".");
    }

    private final Object passengerLock = new Object();
    private volatile java.util.function.Consumer<Player> onMountStart;

    public void setOnMountStart(java.util.function.Consumer<Player> callback) {
        this.onMountStart = callback;
    }

    public boolean isRidingOrPassenger(UUID playerId) {
        return playerId != null && (activeByRider.containsKey(playerId) || driverByPassenger.containsKey(playerId));
    }

    public ActionResult invitePassenger(Player driver, Player guest) {
        if (driver == null || guest == null || driver.getUniqueId().equals(guest.getUniqueId())) {
            return new ActionResult(false, "Thiếu thông tin hành khách hợp lệ.");
        }
        synchronized (passengerLock) {
            ActiveMount am = activeByRider.get(driver.getUniqueId());
            if (am == null) {
                return new ActionResult(false, "Bạn chưa cưỡi thú nào.");
            }
            if (am.def.maxPassengers() <= 1) {
                return new ActionResult(false, am.def.displayName() + " chỉ hỗ trợ 1 người lái.");
            }
            if (1 + am.passengers.size() >= am.def.maxPassengers()) {
                return new ActionResult(false, am.def.displayName() + " đã đủ số chỗ ngồi (" + am.def.maxPassengers() + ").");
            }
            pendingPassengerInvites.put(guest.getUniqueId(),
                new PendingPassengerInvite(driver.getUniqueId(), guest.getUniqueId(), System.currentTimeMillis() + 15_000L));
        }
        guest.sendMessage("[MythicAssets] " + driver.getName() + " mời bạn đi cùng trên " + activeByRider.get(driver.getUniqueId()).def.displayName()
            + ". Dùng /ma mount accept hoặc /ma mount decline.");
        return new ActionResult(true, "Đã mời " + guest.getName() + " lên thú cưỡi.");
    }

    public ActionResult acceptPassengerInvite(Player guest) {
        if (guest == null) {
            return new ActionResult(false, "Thiếu hành khách.");
        }
        synchronized (passengerLock) {
            PendingPassengerInvite inv = pendingPassengerInvites.remove(guest.getUniqueId());
            if (inv == null) {
                return new ActionResult(false, "Bạn không có lời mời đi cùng nào.");
            }
            if (System.currentTimeMillis() > inv.expiresAtMs()) {
                return new ActionResult(false, "Lời mời đã hết hạn.");
            }
            ActiveMount am = activeByRider.get(inv.driverId());
            if (am == null) {
                return new ActionResult(false, "Người lái đã xuống thú.");
            }
            if (1 + am.passengers.size() >= am.def.maxPassengers()) {
                return new ActionResult(false, "Thú cưỡi đã đầy chỗ.");
            }
            if (onMountStart != null) {
                onMountStart.accept(guest);
            }
            am.entity.addPassenger(guest);
            am.passengers.add(guest.getUniqueId());
            am.passengerRefs.put(guest.getUniqueId(), guest);
            driverByPassenger.put(guest.getUniqueId(), inv.driverId());
            return new ActionResult(true, "Đã lên ghế phụ của " + am.def.displayName() + ".");
        }
    }

    public ActionResult declinePassengerInvite(Player guest) {
        if (guest == null) {
            return new ActionResult(false, "Thiếu hành khách.");
        }
        PendingPassengerInvite inv = pendingPassengerInvites.remove(guest.getUniqueId());
        return new ActionResult(inv != null, inv != null ? "Đã từ chối lời mời đi cùng." : "Không có lời mời nào.");
    }

    public boolean dismountPassenger(Player passenger, String reason) {
        if (passenger == null) {
            return false;
        }
        UUID driverId = driverByPassenger.remove(passenger.getUniqueId());
        if (driverId == null) {
            return false;
        }
        ActiveMount am = activeByRider.get(driverId);
        if (am != null) {
            am.passengers.remove(passenger.getUniqueId());
            am.passengerRefs.remove(passenger.getUniqueId());
            try {
                am.entity.removePassenger(passenger);
            } catch (Throwable ignored) {
            }
        }
        teleportToSafeGroundIfNeeded(passenger, passenger.getLocation(), driverId);
        if (reason != null && !reason.isBlank()) {
            passenger.sendMessage("[MythicAssets] Đã rời ghế phụ (" + reason + ").");
        }
        return true;
    }

    public boolean dismount(Player rider, String reason) {
        if (rider == null) {
            return false;
        }
        if (driverByPassenger.containsKey(rider.getUniqueId())) {
            return dismountPassenger(rider, reason);
        }
        UUID uid = rider.getUniqueId();
        ActiveMount am = activeByRider.remove(uid);
        if (am == null) {
            return false;
        }
        for (UUID pId : new ArrayList<>(am.passengers)) {
            driverByPassenger.remove(pId);
            Player p = am.passengerRefs.remove(pId);
            if (p != null) {
                try {
                    am.entity.removePassenger(p);
                } catch (Throwable ignored) {
                }
                teleportToSafeGroundIfNeeded(p, p.getLocation(), uid);
                p.sendMessage("[MythicAssets] Đã xuống ghế phụ vì người lái đã dừng.");
            }
        }
        am.passengers.clear();

        Location current = rider.getLocation();
        try {
            am.entity.removePassenger(rider);
        } catch (Throwable ignored) {
        }
        if (!am.usingFallback && betterModelHook != null) {
            betterModelHook.detachModel(am.entity);
        }
        am.entity.remove();

        teleportToSafeGroundIfNeeded(rider, current, uid);
        if (reason != null && !reason.isBlank()) {
            rider.sendMessage("[MythicAssets] Đã xuống thú (" + reason + ").");
        }
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player rider = event.getPlayer();
        ActiveMount am = activeByRider.get(rider.getUniqueId());
        Location to = event.getTo();
        if (am == null || to == null || to.getWorld() == null) {
            return;
        }
        String worldName = to.getWorld().getName();
        if (!isAllowedInWorld(am.def, worldName)) {
            dismount(rider, "vào khu vực cấm cưỡi");
            return;
        }
        if (SafeDismountPlanner.exceedsHeightLimit(to.getY(), am.def.maxHeightY())) {
            dismount(rider, "vượt trần độ cao " + am.def.maxHeightY());
            return;
        }
        SafeDismountPlanner.BlockOccupancy occ = occupancyFactory.apply(to.getWorld());
        if (SafeDismountPlanner.hasSpawnClearance(to.getBlockX(), to.getBlockY(), to.getBlockZ(), 2.0, occ)) {
            recordSafePosition(rider.getUniqueId(), to);
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        dismount(event.getPlayer(), "đổi thế giới");
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        dismount(event.getEntity(), null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        dismount(event.getPlayer(), null);
        persistQuietly();
    }

    public void shutdown() {
        for (ActiveMount am : new ArrayList<>(activeByRider.values())) {
            for (UUID pId : new ArrayList<>(am.passengers)) {
                Player p = am.passengerRefs.remove(pId);
                if (p != null) {
                    try {
                        am.entity.removePassenger(p);
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (!am.usingFallback && betterModelHook != null) {
                betterModelHook.detachModel(am.entity);
            }
            am.entity.remove();
        }
        activeByRider.clear();
        driverByPassenger.clear();
        pendingPassengerInvites.clear();
        persistQuietly();
    }

    private void teleportToSafeGroundIfNeeded(Player rider, Location current, UUID uid) {
        if (current != null && current.getWorld() != null) {
            SafeDismountPlanner.BlockOccupancy occ = occupancyFactory.apply(current.getWorld());
            if (SafeDismountPlanner.hasSpawnClearance(current.getBlockX(), current.getBlockY(), current.getBlockZ(), 2.0, occ)) {
                return;
            }
            var safeSpot = SafeDismountPlanner.findSafeDismount(
                current.getBlockX(), current.getBlockY(), current.getBlockZ(), 3, occ
            );
            if (safeSpot.isPresent()) {
                var bp = safeSpot.get();
                rider.teleport(new Location(current.getWorld(), bp.x() + 0.5, bp.y(), bp.z() + 0.5, current.getYaw(), current.getPitch()));
                return;
            }
        }
        MountOwnershipStore.SafePosition last = store.getState(uid).lastSafePosition();
        if (last != null && current != null && current.getWorld() != null && current.getWorld().getName().equals(last.worldName())) {
            rider.teleport(new Location(current.getWorld(), last.x(), last.y(), last.z(), last.yaw(), last.pitch()));
        }
    }

    private boolean isAllowedInWorld(MountDefinition def, String worldName) {
        if (def.mountType() == MountDefinition.MountType.FLY) {
            if (def.flyAllowedWorlds().isEmpty()
                || !WorldRuleMatcher.isAllowed(worldName, def.flyAllowedWorlds(), def.disabledWorlds())) {
                return false;
            }
        }
        if (!WorldRuleMatcher.isAllowed(worldName, def.enabledWorlds(), def.disabledWorlds())) {
            return false;
        }
        return def.allowInArena() || arenaWorlds.isEmpty()
            || WorldRuleMatcher.isAllowed(worldName, List.of(), arenaWorlds);
    }

    private void recordSafePosition(UUID uid, Location loc) {
        if (loc != null && loc.getWorld() != null) {
            store.recordLastSafePosition(uid, new MountOwnershipStore.SafePosition(
                loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch()
            ));
        }
    }

    private void playSummonFeedback(Player rider, Location loc, MountDefinition def, AssetRegistrySnapshot snap) {
        if (effectManager != null && def.summonEffect() != null && snap != null && loc.getWorld() != null) {
            EffectDefinition fx = snap.effects().get(def.summonEffect().toLowerCase(Locale.ROOT));
            if (fx != null) {
                effectManager.playEffect(rider, loc, loc.getDirection(), fx, false);
            }
        }
        if (def.sound() != null && loc.getWorld() != null) {
            loc.getWorld().playSound(loc, def.sound(), SoundCategory.PLAYERS, 0.9f, 1.0f);
        }
    }

    private void persistQuietly() {
        if (store.isWriteLocked()) {
            return;
        }
        try {
            store.save();
        } catch (IOException ex) {
            if (plugin != null && plugin.getLogger() != null) {
                plugin.getLogger().warning("[MountManager] Không thể lưu mounts.json: " + ex.getMessage());
            }
        }
    }

    private static Optional<Entity> defaultSpawn(Location loc, MountDefinition def) {
        if (loc == null || loc.getWorld() == null) {
            return Optional.empty();
        }
        try {
            String rawType = def.fallbackEntityType() != null ? def.fallbackEntityType() : "WOLF";
            EntityType type = EntityType.valueOf(rawType.trim().toUpperCase(Locale.ROOT));
            return Optional.of(loc.getWorld().spawnEntity(loc, type));
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    private static SafeDismountPlanner.BlockOccupancy worldOccupancy(World world) {
        return new SafeDismountPlanner.BlockOccupancy() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                Block b = world.getBlockAt(x, y, z);
                return b.getType().isSolid();
            }

            @Override
            public boolean isHazardous(int x, int y, int z) {
                Material m = world.getBlockAt(x, y, z).getType();
                return m == Material.LAVA || m == Material.FIRE || m == Material.SOUL_FIRE
                    || m == Material.MAGMA_BLOCK || m == Material.CACTUS || m == Material.CAMPFIRE;
            }
        };
    }
}
