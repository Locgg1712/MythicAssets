package dev.mythicassets.paper.wardrobe;

import dev.mythicassets.core.block.WorldRuleMatcher;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Runtime manager for player emotes and wardrobe cosmetics.
 * Preserves underlying real items (name, lore, durability, enchantments) whenever cosmetics
 * are equipped, unequipped, or temporarily hidden in arena worlds.
 */
public final class WardrobeManager implements Listener {

    private static final double MOVE_CANCEL_DIST_SQ = 0.15 * 0.15;
    private static final String GUI_TITLE = "MythicAssets Wardrobe";

    public record ActionResult(boolean ok, String message) {
    }

    public record ActiveEmote(AssetId emoteId, boolean preview, long startedAtMs, Location startLocation) {
    }

    private final Plugin plugin;
    private final PaperItemFactory itemFactory;
    private final EffectManager effectManager;
    private final BetterModelHook betterModelHook;
    private final PlayerWardrobeStore store;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final LongSupplier clockMs;

    private final Map<UUID, ActiveEmote> activeEmotes = new ConcurrentHashMap<>();
    private final Map<String, Long> emoteCooldownUntilMs = new ConcurrentHashMap<>();
    private final Map<UUID, Map<CosmeticDefinition.CosmeticSlot, ItemStack>> realItemBackups = new ConcurrentHashMap<>();
    private final Map<UUID, Player> activeOverlayPlayers = new ConcurrentHashMap<>();
    private final Map<UUID, Map<CosmeticDefinition.CosmeticSlot, Boolean>> hiddenInArena = new ConcurrentHashMap<>();
    private volatile List<String> arenaWorlds = List.of();

    public WardrobeManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        PlayerWardrobeStore store,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this(plugin, itemFactory, effectManager, betterModelHook, store, snapshotSupplier, emojiSupplier,
            System::currentTimeMillis);
    }

    public WardrobeManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        EffectManager effectManager,
        BetterModelHook betterModelHook,
        PlayerWardrobeStore store,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier,
        LongSupplier clockMs
    ) {
        this.plugin = plugin;
        this.itemFactory = itemFactory;
        this.effectManager = effectManager;
        this.betterModelHook = betterModelHook;
        this.store = store;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
        this.clockMs = clockMs != null ? clockMs : System::currentTimeMillis;
    }

    public void setArenaWorlds(List<String> patterns) {
        this.arenaWorlds = patterns == null ? List.of() : List.copyOf(patterns);
    }

    public PlayerWardrobeStore getStore() {
        return store;
    }

    public Optional<ActiveEmote> getActiveEmote(UUID playerId) {
        return playerId == null ? Optional.empty() : Optional.ofNullable(activeEmotes.get(playerId));
    }

    public boolean isCosmeticHiddenInArena(UUID playerId, CosmeticDefinition.CosmeticSlot slot) {
        Map<CosmeticDefinition.CosmeticSlot, Boolean> map = hiddenInArena.get(playerId);
        return map != null && Boolean.TRUE.equals(map.get(slot));
    }

    public boolean isArenaWorld(String worldName) {
        if (worldName == null || worldName.isBlank() || arenaWorlds.isEmpty()) {
            return false;
        }
        return !WorldRuleMatcher.isAllowed(worldName, List.of(), arenaWorlds);
    }

    public boolean unlockEmote(UUID playerId, String emoteId, String reason) {
        boolean unlocked = store.unlockEmote(playerId, emoteId, reason);
        if (unlocked) {
            persistQuietly();
        }
        return unlocked;
    }

    public boolean unlockCosmetic(UUID playerId, String cosmeticId, String reason) {
        boolean unlocked = store.unlockCosmetic(playerId, cosmeticId, reason);
        if (unlocked) {
            persistQuietly();
        }
        return unlocked;
    }

    public ActionResult playEmote(Player player, AssetId emoteId, boolean preview) {
        if (player == null || emoteId == null) {
            return new ActionResult(false, "Thiếu thông tin emote.");
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        EmoteDefinition def = snap == null ? null : snap.emotes().get(emoteId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy emote: " + emoteId);
        }
        UUID uid = player.getUniqueId();
        if (!preview && !store.hasEmote(uid, emoteId.asString())) {
            return new ActionResult(false, "Emote đang khóa (" + def.unlockHint() + ").");
        }
        String worldName = player.getWorld() != null ? player.getWorld().getName() : "";
        if (!preview && !WorldRuleMatcher.isAllowed(worldName, List.of(), def.disabledWorlds())) {
            return new ActionResult(false, "Không thể dùng emote tại thế giới " + worldName + ".");
        }
        if (!preview && !def.allowInCombat() && isArenaWorld(worldName)) {
            return new ActionResult(false, "Emote bị tạm khóa trong khu vực đấu trường.");
        }
        long now = clockMs.getAsLong();
        String cdKey = uid + "|" + emoteId.asString();
        if (!preview && now < emoteCooldownUntilMs.getOrDefault(cdKey, 0L)) {
            return new ActionResult(false, "Emote đang hồi chiêu.");
        }

        // Stop any previous emote cleanly before starting a new one
        stopEmote(player, null);

        boolean bmPlayed = false;
        if (def.betterModelAnimation() != null && betterModelHook != null && betterModelHook.isAvailable()) {
            bmPlayed = betterModelHook.playPlayerEmote(player, def.betterModelAnimation(), def.loop());
        }
        if (def.previewEffect() != null && effectManager != null && snap != null) {
            EffectDefinition fx = snap.effects().get(def.previewEffect().toLowerCase(Locale.ROOT));
            if (fx != null && player.getLocation() != null && player.getLocation().getWorld() != null) {
                effectManager.playEffect(player, player.getLocation(), player.getLocation().getDirection(), fx, false);
            }
        }
        if (def.sound() != null && player.getLocation() != null && player.getLocation().getWorld() != null) {
            player.getLocation().getWorld().playSound(player.getLocation(), def.sound(), SoundCategory.PLAYERS, 1.0f, 1.0f);
        }

        Location startLoc = player.getLocation() != null ? player.getLocation().clone() : null;
        activeEmotes.put(uid, new ActiveEmote(emoteId, preview, now, startLoc));
        if (!preview && def.cooldownMs() > 0L) {
            emoteCooldownUntilMs.put(cdKey, now + def.cooldownMs());
        }
        String suffix = bmPlayed ? "" : " (BetterModel chưa có hoạt ảnh — giữ nguyên quyền mở khóa, phát hiệu ứng xem trước)";
        return new ActionResult(true, (preview ? "Đang xem thử emote " : "Đang phát emote ") + def.displayName() + suffix + ".");
    }

    public boolean stopEmote(Player player, String reason) {
        if (player == null) {
            return false;
        }
        ActiveEmote prev = activeEmotes.remove(player.getUniqueId());
        if (prev == null) {
            return false;
        }
        if (betterModelHook != null) {
            betterModelHook.stopPlayerEmote(player);
        }
        if (effectManager != null) {
            effectManager.cancelEffects(player.getUniqueId());
        }
        if (reason != null && !reason.isBlank()) {
            player.sendMessage("[MythicAssets] Đã dừng emote (" + reason + ").");
        }
        return true;
    }

    public ActionResult equipCosmetic(Player player, AssetId cosmeticId) {
        if (player == null || cosmeticId == null) {
            return new ActionResult(false, "Thiếu thông tin cosmetic.");
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        CosmeticDefinition def = snap == null ? null : snap.cosmetics().get(cosmeticId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy cosmetic: " + cosmeticId);
        }
        UUID uid = player.getUniqueId();
        if (!store.hasCosmetic(uid, cosmeticId.asString())) {
            return new ActionResult(false, "Cosmetic đang khóa (" + def.unlockHint() + ").");
        }

        String replacedMsg = store.equipCosmetic(uid, def.slot(), cosmeticId.asString())
            .map(prev -> " (thay thế " + prev + " cùng vị trí " + def.slot() + ")")
            .orElse("");
        persistQuietly();

        String worldName = player.getWorld() != null ? player.getWorld().getName() : "";
        boolean hideNow = shouldHideInWorld(def, worldName);
        hiddenInArena.computeIfAbsent(uid, k -> new EnumMap<>(CosmeticDefinition.CosmeticSlot.class)).put(def.slot(), hideNow);
        if (!hideNow) {
            applyVisualOverlay(player, def, snap);
        } else {
            restoreRealItem(player, def.slot());
        }
        String arenaNote = hideNow ? " — tạm ẩn trong đấu trường." : ".";
        return new ActionResult(true, "Đã trang bị " + def.displayName() + replacedMsg + arenaNote);
    }

    public ActionResult unequipSlot(Player player, CosmeticDefinition.CosmeticSlot slot) {
        if (player == null || slot == null) {
            return new ActionResult(false, "Thiếu vị trí cosmetic.");
        }
        UUID uid = player.getUniqueId();
        Optional<String> removed = store.unequipSlot(uid, slot);
        restoreRealItem(player, slot);
        Map<CosmeticDefinition.CosmeticSlot, Boolean> hidden = hiddenInArena.get(uid);
        if (hidden != null) {
            hidden.remove(slot);
        }
        persistQuietly();
        return removed
            .map(id -> new ActionResult(true, "Đã tháo cosmetic " + id + " khỏi " + slot + " và khôi phục trang bị gốc."))
            .orElseGet(() -> new ActionResult(false, "Vị trí " + slot + " hiện đang trống."));
    }

    public void setHideOtherEmotes(UUID playerId, boolean hide) {
        store.setHideOtherEmotes(playerId, hide);
        persistQuietly();
    }

    public ActionResult saveLoadout(Player player, String name, String context) {
        if (player == null || name == null || name.isBlank()) {
            return new ActionResult(false, "Cú pháp: /ma wardrobe loadout save <name> [context]");
        }
        var saved = store.saveLoadout(player.getUniqueId(), name, context);
        persistQuietly();
        return new ActionResult(true, "Đã lưu bộ đồ '" + saved.name() + "' (context=" + saved.context()
            + ", slots=" + saved.equippedCosmetics().keySet() + ").");
    }

    public ActionResult applyLoadout(Player player, String name) {
        if (player == null || name == null || name.isBlank()) {
            return new ActionResult(false, "Cú pháp: /ma wardrobe loadout apply <name>");
        }
        var applied = store.applyLoadout(player.getUniqueId(), name);
        if (applied.isEmpty()) {
            return new ActionResult(false, "Không tìm thấy bộ đồ '" + name + "'.");
        }
        restoreAllOverlays(player);
        applyWorldCosmeticVisibility(player);
        persistQuietly();
        return new ActionResult(true, "Đã áp dụng bộ đồ '" + applied.get().name() + "'.");
    }

    public ActionResult deleteLoadout(Player player, String name) {
        if (player == null || name == null || name.isBlank()) {
            return new ActionResult(false, "Cú pháp: /ma wardrobe loadout delete <name>");
        }
        boolean deleted = store.deleteLoadout(player.getUniqueId(), name);
        if (deleted) {
            persistQuietly();
        }
        return new ActionResult(deleted, deleted ? "Đã xóa bộ đồ '" + name + "'." : "Không tìm thấy bộ đồ '" + name + "'.");
    }

    public String remapWardrobeId(boolean isEmote, String oldId, String newId) {
        int affected = isEmote ? store.remapEmoteId(oldId, newId) : store.remapCosmeticId(oldId, newId);
        if (affected > 0) {
            persistQuietly();
        }
        return "[MythicAssets] Đã ánh xạ " + (isEmote ? "emote " : "cosmetic ")
            + oldId + " -> " + newId + " (" + affected + " hồ sơ bị ảnh hưởng).";
    }

    public String formatWardrobeSummary(Player player) {
        if (player == null) {
            return "[MythicAssets] Wardrobe yêu cầu người chơi.";
        }
        var profile = store.getProfile(player.getUniqueId());
        return "[MythicAssets] Wardrobe của " + player.getName()
            + " | Emotes=" + profile.unlockedEmotes().size()
            + " | Cosmetics=" + profile.unlockedCosmetics().size()
            + " | Đang dùng=" + profile.equippedCosmetics()
            + " | Ẩn emote người khác=" + profile.hideOtherEmotes();
    }

    public String formatUpgradeAudit() {
        var audit = store.findMissingAfterUpgrade(snapshotSupplier.get());
        if (!audit.hasMissing()) {
            return "[MythicAssets] Audit wardrobe: mọi quyền mở khóa đều khớp registry hiện tại.";
        }
        return "[MythicAssets] Audit wardrobe (" + audit.affectedProfiles() + " hồ sơ bị ảnh hưởng; quyền vẫn được giữ nguyên): "
            + "missingEmotes=" + audit.missingEmotes() + ", missingCosmetics=" + audit.missingCosmetics();
    }

    public void openWardrobeGui(Player player) {
        if (player == null || Bukkit.getServer() == null) {
            return;
        }
        Inventory inv = Bukkit.createInventory(null, 27, GUI_TITLE);
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        if (snap != null && itemFactory != null) {
            int slot = 0;
            for (CosmeticDefinition cos : snap.cosmetics().values()) {
                if (slot >= 18) break;
                final int idx = slot;
                itemFactory.createItem(snap, emojiSupplier.get(), cos.itemId(), 1).ifPresent(stack -> inv.setItem(idx, stack));
                slot++;
            }
        }
        player.openInventory(inv);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent event) {
        if (event.getView() != null && GUI_TITLE.equals(event.getView().getTitle())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        ActiveEmote active = activeEmotes.get(event.getPlayer().getUniqueId());
        if (active == null || active.startLocation() == null || event.getTo() == null) {
            return;
        }
        if (event.getTo().getWorld() != null && active.startLocation().getWorld() != null
            && !event.getTo().getWorld().equals(active.startLocation().getWorld())) {
            stopEmote(event.getPlayer(), "đổi thế giới");
            return;
        }
        if (event.getTo().distanceSquared(active.startLocation()) > MOVE_CANCEL_DIST_SQ) {
            stopEmote(event.getPlayer(), "di chuyển");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) {
            stopEmote(player, "nhận sát thương");
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        stopEmote(player, "đổi thế giới");
        applyWorldCosmeticVisibility(player);
    }

    public void applyWorldCosmeticVisibility(Player player) {
        if (player == null) {
            return;
        }
        UUID uid = player.getUniqueId();
        var profile = store.getProfile(uid);
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        if (snap == null || profile.equippedCosmetics().isEmpty()) {
            return;
        }
        String worldName = player.getWorld() != null ? player.getWorld().getName() : "";
        Map<CosmeticDefinition.CosmeticSlot, Boolean> hidden =
            hiddenInArena.computeIfAbsent(uid, k -> new EnumMap<>(CosmeticDefinition.CosmeticSlot.class));
        for (Map.Entry<CosmeticDefinition.CosmeticSlot, String> e : profile.equippedCosmetics().entrySet()) {
            CosmeticDefinition def = snap.cosmetics().get(e.getValue());
            if (def == null) {
                continue;
            }
            if (shouldHideInWorld(def, worldName)) {
                hidden.put(e.getKey(), true);
                restoreRealItem(player, e.getKey());
            } else {
                hidden.put(e.getKey(), false);
                applyVisualOverlay(player, def, snap);
            }
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        stopEmote(event.getEntity(), "tử vong");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        stopEmote(player, null);
        restoreAllOverlays(player);
        hiddenInArena.remove(player.getUniqueId());
    }

    public void shutdown() {
        for (Player player : new ArrayList<>(activeOverlayPlayers.values())) {
            stopEmote(player, null);
            restoreAllOverlays(player);
        }
        if (Bukkit.getServer() != null) {
            for (Player player : new ArrayList<>(Bukkit.getOnlinePlayers())) {
                stopEmote(player, null);
                restoreAllOverlays(player);
            }
        }
        activeEmotes.clear();
        realItemBackups.clear();
        activeOverlayPlayers.clear();
        hiddenInArena.clear();
        persistQuietly();
    }

    private boolean shouldHideInWorld(CosmeticDefinition def, String worldName) {
        if (!WorldRuleMatcher.isAllowed(worldName, List.of(), def.disabledWorlds())) {
            return true;
        }
        return def.hideInArena() && isArenaWorld(worldName);
    }

    private void applyVisualOverlay(Player player, CosmeticDefinition def, AssetRegistrySnapshot snap) {
        if (player == null || def == null || snap == null || itemFactory == null) {
            return;
        }
        PlayerInventory inv = player.getInventory();
        if (inv == null) {
            return;
        }
        Optional<ItemStack> cosStackOpt = itemFactory.createItem(snap, emojiSupplier.get(), def.itemId(), 1);
        if (cosStackOpt.isEmpty()) {
            return;
        }
        Map<CosmeticDefinition.CosmeticSlot, ItemStack> backups =
            realItemBackups.computeIfAbsent(player.getUniqueId(), k -> new EnumMap<>(CosmeticDefinition.CosmeticSlot.class));
        if (def.slot() == CosmeticDefinition.CosmeticSlot.HEAD) {
            if (!backups.containsKey(CosmeticDefinition.CosmeticSlot.HEAD)) {
                ItemStack current = inv.getHelmet();
                backups.put(CosmeticDefinition.CosmeticSlot.HEAD, current == null ? null : current.clone());
            }
            activeOverlayPlayers.put(player.getUniqueId(), player);
            inv.setHelmet(cosStackOpt.get());
        } else if (def.slot() == CosmeticDefinition.CosmeticSlot.WEAPON_SKIN) {
            if (!backups.containsKey(CosmeticDefinition.CosmeticSlot.WEAPON_SKIN)) {
                ItemStack current = inv.getItemInMainHand();
                backups.put(CosmeticDefinition.CosmeticSlot.WEAPON_SKIN, current == null ? null : current.clone());
            }
            activeOverlayPlayers.put(player.getUniqueId(), player);
            inv.setItemInMainHand(cosStackOpt.get());
        }
        // BACK and AURA are purely decorative and never grant flight or alter armor stats
    }

    private void restoreRealItem(Player player, CosmeticDefinition.CosmeticSlot slot) {
        Map<CosmeticDefinition.CosmeticSlot, ItemStack> backups = realItemBackups.get(player.getUniqueId());
        if (backups == null || !backups.containsKey(slot)) {
            return;
        }
        ItemStack original = backups.remove(slot);
        if (backups.isEmpty()) {
            realItemBackups.remove(player.getUniqueId());
            activeOverlayPlayers.remove(player.getUniqueId());
        }
        PlayerInventory inv = player.getInventory();
        if (inv == null) {
            return;
        }
        if (slot == CosmeticDefinition.CosmeticSlot.HEAD) {
            inv.setHelmet(original);
        } else if (slot == CosmeticDefinition.CosmeticSlot.WEAPON_SKIN) {
            inv.setItemInMainHand(original);
        }
    }

    private void restoreAllOverlays(Player player) {
        activeOverlayPlayers.remove(player.getUniqueId());
        Map<CosmeticDefinition.CosmeticSlot, ItemStack> backups = realItemBackups.remove(player.getUniqueId());
        if (backups == null || backups.isEmpty()) {
            return;
        }
        PlayerInventory inv = player.getInventory();
        if (inv == null) {
            return;
        }
        if (backups.containsKey(CosmeticDefinition.CosmeticSlot.HEAD)) {
            inv.setHelmet(backups.get(CosmeticDefinition.CosmeticSlot.HEAD));
        }
        if (backups.containsKey(CosmeticDefinition.CosmeticSlot.WEAPON_SKIN)) {
            inv.setItemInMainHand(backups.get(CosmeticDefinition.CosmeticSlot.WEAPON_SKIN));
        }
    }

    private void persistQuietly() {
        try {
            store.save();
        } catch (IOException ex) {
            if (plugin != null && plugin.getLogger() != null) {
                plugin.getLogger().warning("[WardrobeManager] Không thể lưu wardrobe.json: " + ex.getMessage());
            }
        }
    }
}
