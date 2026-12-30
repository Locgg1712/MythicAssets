package dev.mythicassets.paper.companion;

import dev.mythicassets.core.block.WorldRuleMatcher;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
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
import java.util.function.Supplier;

/**
 * Runtime controller for decorative companion pets (e.g. Void Raven).
 * Guarantees one active pet per owner, non-obstructive flags, stealth safety when owner is
 * invisible, world/arena auto-recall, and zero orphan entities on quit or shutdown.
 */
public final class PetManager implements Listener {

    public record ActionResult(boolean ok, String message) {
    }

    @FunctionalInterface
    public interface PetEntitySpawner {
        Optional<Entity> spawn(Location location, PetDefinition def);
    }

    private final class ActivePet {
        final PetDefinition def;
        final Entity entity;
        final boolean usingFallback;

        ActivePet(PetDefinition def, Entity entity, boolean usingFallback) {
            this.def = def;
            this.entity = entity;
            this.usingFallback = usingFallback;
        }
    }

    private final Plugin plugin;
    private final EffectManager effectManager;
    private final BetterModelHook betterModelHook;
    private final PetCollectionStore store;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final PetEntitySpawner spawner;

    private final Map<UUID, ActivePet> activeByOwner = new ConcurrentHashMap<>();
    private final Map<UUID, String> recalledByWorldRule = new ConcurrentHashMap<>();
    private volatile List<String> arenaWorlds = List.of();
    private volatile dev.mythicassets.core.stats.PlayerStatsStore statsStore;
    private volatile int maxVisiblePetsPerLobby = 20;

    public PetManager(
        Plugin plugin,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        PetCollectionStore store,
        Supplier<AssetRegistrySnapshot> snapshotSupplier
    ) {
        this(plugin, effectManager, betterModelHook, store, snapshotSupplier, PetManager::defaultSpawn);
    }

    public PetManager(
        Plugin plugin,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        PetCollectionStore store,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        PetEntitySpawner spawner
    ) {
        this.plugin = plugin;
        this.effectManager = effectManager;
        this.betterModelHook = betterModelHook;
        this.store = store;
        this.snapshotSupplier = snapshotSupplier;
        this.spawner = spawner != null ? spawner : PetManager::defaultSpawn;
    }

    public void setArenaWorlds(List<String> patterns) {
        this.arenaWorlds = patterns == null ? List.of() : List.copyOf(patterns);
    }

    public void setStatsStore(dev.mythicassets.core.stats.PlayerStatsStore statsStore) {
        this.statsStore = statsStore;
    }

    public void setMaxVisiblePetsPerLobby(int cap) {
        this.maxVisiblePetsPerLobby = Math.max(0, cap);
    }

    public int getMaxVisiblePetsPerLobby() {
        return maxVisiblePetsPerLobby;
    }

    public ActionResult setHideOtherPets(Player owner, boolean hide) {
        if (owner == null) {
            return new ActionResult(false, "Lệnh yêu cầu người chơi.");
        }
        store.setHideOtherPets(owner.getUniqueId(), hide);
        persistQuietly();
        return new ActionResult(true, hide ? "Đã ẩn pet của người chơi khác." : "Đã hiện lại pet của người chơi khác.");
    }

    public ActionResult interactPet(Player owner) {
        if (owner == null) {
            return new ActionResult(false, "Lệnh yêu cầu người chơi.");
        }
        ActivePet ap = activeByOwner.get(owner.getUniqueId());
        if (ap == null) {
            return new ActionResult(false, "Bạn chưa gọi pet nào.");
        }
        if (!ap.usingFallback && betterModelHook != null) {
            betterModelHook.playEntityAnimation(ap.entity, "happy");
        }
        awardPetBond(owner, 2.0);
        checkBondMilestones(owner, ap.def);
        return new ActionResult(true, "Bạn đã vuốt ve " + ap.def.displayName() + " (+2 thân thiết).");
    }

    public void onOwnerEmote(Player owner, AssetId emoteId) {
        if (owner == null || emoteId == null) {
            return;
        }
        ActivePet ap = activeByOwner.get(owner.getUniqueId());
        if (ap == null) {
            return;
        }
        if (!ap.usingFallback && betterModelHook != null) {
            betterModelHook.playEntityAnimation(ap.entity, "happy");
        }
        if (ap.def.sound() != null && owner.getLocation() != null && owner.getLocation().getWorld() != null) {
            owner.getLocation().getWorld().playSound(owner.getLocation(), ap.def.sound(), SoundCategory.PLAYERS, 0.35f, 1.15f);
        }
    }

    public ActionResult pingWaypoint(Player owner, Location target, String label) {
        if (owner == null || target == null) {
            return new ActionResult(false, "Thiếu thông tin điểm đánh dấu.");
        }
        ActivePet ap = activeByOwner.get(owner.getUniqueId());
        if (ap == null) {
            return new ActionResult(false, "Bạn cần gọi pet hỗ trợ trước khi đánh dấu.");
        }
        if (!ap.def.utilityWaypointPing()) {
            return new ActionResult(false, ap.def.displayName() + " không hỗ trợ đánh dấu điểm khám phá.");
        }
        String text = (label == null || label.isBlank()) ? "Điểm khám phá" : label.trim();
        owner.sendMessage("[MythicAssets] " + ap.def.displayName() + " đánh dấu '" + text + "' tại "
            + target.getBlockX() + ", " + target.getBlockY() + ", " + target.getBlockZ() + ".");
        return new ActionResult(true, "Đã đánh dấu điểm '" + text + "'.");
    }

    public String formatCompanionJournal(Player owner) {
        if (owner == null) {
            return "[MythicAssets] Lệnh yêu cầu người chơi.";
        }
        var st = store.getState(owner.getUniqueId());
        double bond = statsStore == null ? 0.0 : statsStore.getStat(owner.getUniqueId(), "pet_bond");
        int level = dev.mythicassets.core.stats.PlayerStatsStore.petBondLevel(bond);
        return "[MythicAssets] Nhật ký đồng hành | Pet=" + st.ownedPets().size()
            + " | Thân thiết=" + dev.mythicassets.core.stats.PlayerStatsStore.formatStatValue(bond) + " (Lv." + level + ")"
            + " | Mốc đã mở=" + st.unlockedMilestones()
            + " | Ẩn pet khác=" + st.hideOtherPets();
    }

    private void checkBondMilestones(Player owner, PetDefinition def) {
        if (statsStore == null || def.bondMilestones().isEmpty()) {
            return;
        }
        int level = dev.mythicassets.core.stats.PlayerStatsStore.petBondLevel(
            statsStore.getStat(owner.getUniqueId(), "pet_bond")
        );
        for (Map.Entry<Integer, String> me : def.bondMilestones().entrySet()) {
            if (level >= me.getKey()) {
                String key = def.id().asString() + ":lv" + me.getKey() + ":" + me.getValue();
                if (store.unlockMilestone(owner.getUniqueId(), key)) {
                    persistQuietly();
                    owner.sendMessage("[MythicAssets] Mở khóa mốc thân thiết Lv." + me.getKey()
                        + " của " + def.displayName() + ": " + me.getValue() + "!");
                }
            }
        }
    }

    private void awardPetBond(Player owner, double delta) {
        dev.mythicassets.core.stats.PlayerStatsStore ss = statsStore;
        if (owner == null || ss == null || ss.isWriteLocked() || delta <= 0.0) {
            return;
        }
        double before = ss.getStat(owner.getUniqueId(), "pet_bond");
        double after = ss.incrementStat(owner.getUniqueId(), "pet_bond", delta);
        try {
            ss.save();
        } catch (IOException ignored) {
            // Keep runtime stat update even if disk save retries later.
        }
        int prevLvl = dev.mythicassets.core.stats.PlayerStatsStore.petBondLevel(before);
        int nextLvl = dev.mythicassets.core.stats.PlayerStatsStore.petBondLevel(after);
        if (nextLvl > prevLvl) {
            owner.sendMessage("[MythicAssets] Độ thân thiết với pet đã đạt cấp " + nextLvl + "!");
        }
    }

    public PetCollectionStore getStore() {
        return store;
    }

    public int activePetCount() {
        return activeByOwner.size();
    }

    public Optional<Entity> getActivePetEntity(UUID ownerId) {
        ActivePet ap = activeByOwner.get(ownerId);
        return ap == null ? Optional.empty() : Optional.of(ap.entity);
    }

    public boolean unlockPet(UUID ownerId, String petId) {
        if (store.isWriteLocked()) {
            return false;
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        PetDefinition def = snap == null ? null : snap.pets().get(petId.toLowerCase(Locale.ROOT));
        String defaultVar = def != null ? def.defaultVariant() : "default";
        boolean ok = store.unlockPet(ownerId, petId, defaultVar);
        if (ok) {
            persistQuietly();
        }
        return ok;
    }

    public ActionResult summon(Player owner, AssetId petId) {
        if (owner == null || petId == null) {
            return new ActionResult(false, "Thiếu thông tin pet.");
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        PetDefinition def = snap == null ? null : snap.pets().get(petId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy pet: " + petId);
        }
        UUID uid = owner.getUniqueId();
        if (!store.hasPet(uid, petId.asString())) {
            return new ActionResult(false, "Pet đang khóa (" + def.unlockHint() + ").");
        }
        if (owner.isInvisible()) {
            return new ActionResult(false, "Không thể gọi pet khi bạn đang tàng hình.");
        }
        String worldName = owner.getWorld() != null ? owner.getWorld().getName() : "";
        if (!isAllowedInWorld(def, worldName)) {
            return new ActionResult(false, "Không thể gọi pet tại khu vực " + worldName + ".");
        }

        boolean bmReady = def.betterModelId() != null && betterModelHook != null
            && betterModelHook.hasAnyBackendAvailable() && betterModelHook.hasModel(def.betterModelId());
        if (!bmReady && def.fallbackEntityType() == null) {
            return new ActionResult(false, "Thiếu model '" + def.betterModelId() + "' trong BetterModel (chưa có entity thay thế).");
        }

        if (!activeByOwner.containsKey(uid) && maxVisiblePetsPerLobby > 0 && activeByOwner.size() >= maxVisiblePetsPerLobby) {
            return new ActionResult(false, "Sảnh đã đạt giới hạn pet hiển thị (" + maxVisiblePetsPerLobby + ").");
        }

        // Guarantee single active pet per owner
        recall(owner, false);

        Location loc = owner.getLocation();
        if (loc == null) {
            return new ActionResult(false, "Không xác định được vị trí người chơi.");
        }
        Optional<Entity> spawned = spawner.spawn(loc, def);
        if (spawned.isEmpty()) {
            return new ActionResult(false, "Không thể triệu hồi pet lúc này.");
        }
        Entity entity = spawned.get();
        configureNonObstructive(entity, store.getState(uid).ownedPets().get(petId.asString()), def);
        if (bmReady) {
            betterModelHook.attachModel(entity, def.betterModelId());
        }
        activeByOwner.put(uid, new ActivePet(def, entity, !bmReady));
        recalledByWorldRule.remove(uid);
        store.setActivePet(uid, petId.asString());
        persistQuietly();

        playSummonFeedback(owner, loc, def, snap);
        awardPetBond(owner, 1.0);
        String suffix = bmReady ? "" : " (dùng hình dạng thay thế: " + def.fallbackEntityType() + ")";
        return new ActionResult(true, "Đã gọi " + def.displayName() + suffix + ".");
    }

    public boolean recall(Player owner, boolean clearStoredActive) {
        if (owner == null) {
            return false;
        }
        ActivePet removed = activeByOwner.remove(owner.getUniqueId());
        if (clearStoredActive) {
            recalledByWorldRule.remove(owner.getUniqueId());
            store.setActivePet(owner.getUniqueId(), null);
            persistQuietly();
        }
        if (removed == null) {
            return false;
        }
        if (!removed.usingFallback && betterModelHook != null) {
            betterModelHook.detachModel(removed.entity);
        }
        removed.entity.remove();
        return true;
    }

    public ActionResult setMode(Player owner, PetCollectionStore.PetMode mode) {
        if (owner == null || mode == null) {
            return new ActionResult(false, "Thiếu chế độ pet.");
        }
        UUID uid = owner.getUniqueId();
        var state = store.getState(uid);
        if (mode == PetCollectionStore.PetMode.SHOULDER && state.activePetId() != null) {
            AssetRegistrySnapshot snap = snapshotSupplier.get();
            PetDefinition def = snap == null ? null : snap.pets().get(state.activePetId());
            if (def != null && !def.shoulderPerch()) {
                return new ActionResult(false, def.displayName() + " không hỗ trợ đậu trên vai.");
            }
        }
        store.setMode(uid, mode);
        ActivePet ap = activeByOwner.get(uid);
        if (ap != null && !ap.usingFallback && betterModelHook != null && mode == PetCollectionStore.PetMode.SLEEP) {
            betterModelHook.playEntityAnimation(ap.entity, "sleep");
        }
        persistQuietly();
        return new ActionResult(true, "Đã chuyển chế độ pet sang " + mode + ".");
    }

    public ActionResult renamePet(Player owner, String petId, String newName) {
        if (owner == null || petId == null || newName == null || newName.isBlank()) {
            return new ActionResult(false, "Cú pháp: /ma pet rename <petId> <name>");
        }
        boolean ok = store.renamePet(owner.getUniqueId(), petId, newName);
        if (!ok) {
            return new ActionResult(false, "Bạn chưa sở hữu pet " + petId + ".");
        }
        ActivePet ap = activeByOwner.get(owner.getUniqueId());
        if (ap != null && ap.def.id().asString().equalsIgnoreCase(petId)) {
            ap.entity.setCustomName(newName.trim());
            ap.entity.setCustomNameVisible(true);
        }
        persistQuietly();
        awardPetBond(owner, 1.0);
        return new ActionResult(true, "Đã đổi tên pet thành '" + newName.trim() + "'.");
    }

    public ActionResult changeVariant(Player owner, String petId, String variant) {
        if (owner == null || petId == null || variant == null || variant.isBlank()) {
            return new ActionResult(false, "Cú pháp: /ma pet variant <petId> <variant>");
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        PetDefinition def = snap == null ? null : snap.pets().get(petId.toLowerCase(Locale.ROOT));
        if (def != null && !def.supportsVariant(variant)) {
            return new ActionResult(false, "Biến thể không hợp lệ. Hỗ trợ: " + def.variants());
        }
        boolean ok = store.setVariant(owner.getUniqueId(), petId, variant);
        if (ok) {
            persistQuietly();
            awardPetBond(owner, 1.0);
        }
        return new ActionResult(ok, ok ? "Đã đổi biến thể sang '" + variant + "'." : "Bạn chưa sở hữu pet " + petId + ".");
    }

    public void tickFollow(Player owner) {
        if (owner == null) {
            return;
        }
        ActivePet ap = activeByOwner.get(owner.getUniqueId());
        if (ap == null) {
            return;
        }
        if (owner.isInvisible()) {
            recall(owner, false);
            recalledByWorldRule.put(owner.getUniqueId(), ap.def.id().asString());
            return;
        }
        var mode = store.getState(owner.getUniqueId()).mode();
        if (mode != PetCollectionStore.PetMode.FOLLOW) {
            return;
        }
        Location pLoc = owner.getLocation();
        Location eLoc = ap.entity.getLocation();
        if (pLoc == null || eLoc == null) {
            return;
        }
        double distSq = pLoc.getWorld() != null && pLoc.getWorld().equals(eLoc.getWorld())
            ? pLoc.distanceSquared(eLoc) : Double.MAX_VALUE;
        if (distSq > ap.def.teleportDistance() * ap.def.teleportDistance()) {
            ap.entity.teleport(pLoc);
        }
    }

    public String formatPetStatus(Player owner) {
        if (owner == null) {
            return "[MythicAssets] Lệnh yêu cầu người chơi.";
        }
        var st = store.getState(owner.getUniqueId());
        return "[MythicAssets] Pet của " + owner.getName()
            + " | Đang sở hữu=" + st.ownedPets().keySet()
            + " | Đang gọi=" + (st.activePetId() == null ? "none" : st.activePetId())
            + " | Chế độ=" + st.mode();
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player owner = event.getPlayer();
        UUID uid = owner.getUniqueId();
        String worldName = owner.getWorld() != null ? owner.getWorld().getName() : "";
        ActivePet ap = activeByOwner.get(uid);
        if (ap != null && !isAllowedInWorld(ap.def, worldName)) {
            recalledByWorldRule.put(uid, ap.def.id().asString());
            recall(owner, false);
            owner.sendMessage("[MythicAssets] Đã tạm thu hồi pet khi vào khu vực " + worldName + ".");
            return;
        }
        if (ap == null && recalledByWorldRule.containsKey(uid)) {
            String prevId = recalledByWorldRule.get(uid);
            AssetRegistrySnapshot snap = snapshotSupplier.get();
            PetDefinition def = snap == null ? null : snap.pets().get(prevId);
            if (def != null && isAllowedInWorld(def, worldName)) {
                recalledByWorldRule.remove(uid);
                summon(owner, def.id());
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        recall(event.getPlayer(), false);
        recalledByWorldRule.remove(event.getPlayer().getUniqueId());
    }

    public void shutdown() {
        for (ActivePet ap : new ArrayList<>(activeByOwner.values())) {
            if (!ap.usingFallback && betterModelHook != null) {
                betterModelHook.detachModel(ap.entity);
            }
            ap.entity.remove();
        }
        activeByOwner.clear();
        recalledByWorldRule.clear();
        persistQuietly();
    }

    private boolean isAllowedInWorld(PetDefinition def, String worldName) {
        if (!WorldRuleMatcher.isAllowed(worldName, List.of(), def.disabledWorlds())) {
            return false;
        }
        return !(def.hideInArena() && !arenaWorlds.isEmpty()
            && !WorldRuleMatcher.isAllowed(worldName, List.of(), arenaWorlds));
    }

    private void configureNonObstructive(Entity entity, PetCollectionStore.OwnedPet owned, PetDefinition def) {
        try {
            entity.setInvulnerable(true);
            entity.setSilent(true);
            if (entity instanceof LivingEntity le) {
                le.setCollidable(false);
                le.setCanPickupItems(false);
            }
            String label = (owned != null && owned.customName() != null) ? owned.customName() : def.displayName();
            if (label != null && !label.isBlank()) {
                entity.setCustomName(label);
                entity.setCustomNameVisible(true);
            }
        } catch (Throwable ignored) {
        }
    }

    private void playSummonFeedback(Player owner, Location loc, PetDefinition def, AssetRegistrySnapshot snap) {
        if (effectManager != null && def.summonEffect() != null && snap != null && loc.getWorld() != null) {
            EffectDefinition fx = snap.effects().get(def.summonEffect().toLowerCase(Locale.ROOT));
            if (fx != null) {
                effectManager.playEffect(owner, loc, loc.getDirection(), fx, false);
            }
        }
        if (def.sound() != null && loc.getWorld() != null) {
            loc.getWorld().playSound(loc, def.sound(), SoundCategory.PLAYERS, 0.8f, 1.0f);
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
                plugin.getLogger().warning("[PetManager] Không thể lưu pets.json: " + ex.getMessage());
            }
        }
    }

    private static Optional<Entity> defaultSpawn(Location loc, PetDefinition def) {
        if (loc == null || loc.getWorld() == null) {
            return Optional.empty();
        }
        try {
            String rawType = def.fallbackEntityType() != null ? def.fallbackEntityType() : "PARROT";
            EntityType type = EntityType.valueOf(rawType.trim().toUpperCase(Locale.ROOT));
            return Optional.of(loc.getWorld().spawnEntity(loc, type));
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }
}
