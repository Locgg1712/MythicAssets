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
    private static final long PARTNER_INVITE_TTL_MS = 15_000L;
    private static final String GUI_TITLE = "MythicAssets Wardrobe";

    public record ActionResult(boolean ok, String message) {
    }

    public record ActiveEmote(AssetId emoteId, boolean preview, long startedAtMs, Location startLocation, UUID partnerId) {
        public ActiveEmote(AssetId emoteId, boolean preview, long startedAtMs, Location startLocation) {
            this(emoteId, preview, startedAtMs, startLocation, null);
        }
    }

    public record PendingPartnerInvite(UUID inviterId, String inviterName, UUID targetId, AssetId emoteId, long expiresAtMs) {
    }

    public record GroupPoseSession(
        UUID hostId,
        AssetId emoteId,
        int maxParticipants,
        long startedAtMs,
        List<UUID> participants
    ) {
        public GroupPoseSession {
            participants = participants == null ? List.of() : List.copyOf(participants);
        }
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
    private final Map<UUID, Player> activeEmotePlayers = new ConcurrentHashMap<>();
    private final Map<UUID, PendingPartnerInvite> pendingInvites = new ConcurrentHashMap<>();
    private final Map<UUID, GroupPoseSession> groupPosesByHost = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> hostByGroupMember = new ConcurrentHashMap<>();
    private final Map<UUID, List<Long>> emoteTimestampsByPlayer = new ConcurrentHashMap<>();
    private final Map<String, Long> emoteCooldownUntilMs = new ConcurrentHashMap<>();
    private final Map<UUID, Map<CosmeticDefinition.CosmeticSlot, ItemStack>> realItemBackups = new ConcurrentHashMap<>();
    private final Map<UUID, Player> activeOverlayPlayers = new ConcurrentHashMap<>();
    private final Map<UUID, Map<CosmeticDefinition.CosmeticSlot, Boolean>> hiddenInArena = new ConcurrentHashMap<>();
    private volatile List<String> arenaWorlds = List.of();
    private volatile dev.mythicassets.core.stats.PlayerStatsStore statsStore;
    private volatile java.util.function.BiConsumer<Player, AssetId> emotePlayListener;
    private volatile int emoteRateLimitPerMinute = 12;
    private volatile float lobbyEmoteVolume = 0.7f;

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

    public void setStatsStore(dev.mythicassets.core.stats.PlayerStatsStore statsStore) {
        this.statsStore = statsStore;
    }

    public void setEmotePlayListener(java.util.function.BiConsumer<Player, AssetId> listener) {
        this.emotePlayListener = listener;
    }

    public void setEmoteRateLimitPerMinute(int maxPerMinute) {
        this.emoteRateLimitPerMinute = Math.max(0, maxPerMinute);
    }

    public void setLobbyEmoteVolume(float volume) {
        this.lobbyEmoteVolume = Float.isFinite(volume) ? Math.max(0.0f, Math.min(1.0f, volume)) : 0.7f;
    }

    public int activeGroupPoseCount() {
        return groupPosesByHost.size();
    }

    public Optional<GroupPoseSession> getGroupPose(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        UUID hostId = hostByGroupMember.getOrDefault(playerId, playerId);
        return Optional.ofNullable(groupPosesByHost.get(hostId));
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
        if (store.isWriteLocked()) {
            return false;
        }
        boolean unlocked = store.unlockEmote(playerId, emoteId, reason);
        if (unlocked) {
            persistQuietly();
        }
        return unlocked;
    }

    public boolean unlockCosmetic(UUID playerId, String cosmeticId, String reason) {
        if (store.isWriteLocked()) {
            return false;
        }
        boolean unlocked = store.unlockCosmetic(playerId, cosmeticId, reason);
        if (unlocked) {
            persistQuietly();
        }
        return unlocked;
    }

    private final Object sessionLock = new Object();
    private volatile java.util.function.Predicate<UUID> isMountedCheck = id -> false;

    public void setIsMountedCheck(java.util.function.Predicate<UUID> check) {
        this.isMountedCheck = check == null ? id -> false : check;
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
        if (!preview && isMountedCheck.test(uid)) {
            return new ActionResult(false, "Hãy xuống thú cưỡi trước khi dùng emote.");
        }
        if (!preview && def.partnerRequired()) {
            return new ActionResult(false, "Emote '" + def.displayName() + "' yêu cầu 2 người chơi. Dùng /ma emote invite <player> " + emoteId + " (hoặc preview để xem thử một mình).");
        }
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
        if (!preview && !allowEmoteRate(uid, now)) {
            return new ActionResult(false, "Bạn đang dùng emote quá nhanh ở sảnh (giới hạn " + emoteRateLimitPerMinute + "/phút).");
        }

        // Stop any previous emote cleanly before starting a new one
        stopEmote(player, null);

        boolean bmPlayed = false;
        if (def.betterModelAnimation() != null && betterModelHook != null && betterModelHook.hasAnyBackendAvailable()) {
            bmPlayed = betterModelHook.playPlayerEmote(player, def.betterModelAnimation(), def.loop());
        }
        if (def.previewEffect() != null && effectManager != null && snap != null) {
            EffectDefinition fx = snap.effects().get(def.previewEffect().toLowerCase(Locale.ROOT));
            if (fx != null && player.getLocation() != null && player.getLocation().getWorld() != null) {
                effectManager.playEffect(player, player.getLocation(), player.getLocation().getDirection(), fx, false);
            }
        }
        if (def.sound() != null && player.getLocation() != null && player.getLocation().getWorld() != null) {
            player.getLocation().getWorld().playSound(player.getLocation(), def.sound(), SoundCategory.PLAYERS, lobbyEmoteVolume, 1.0f);
        }

        Location startLoc = player.getLocation() != null ? player.getLocation().clone() : null;
        activeEmotes.put(uid, new ActiveEmote(emoteId, preview, now, startLoc, null));
        activeEmotePlayers.put(uid, player);
        if (!preview && def.cooldownMs() > 0L) {
            emoteCooldownUntilMs.put(cdKey, now + def.cooldownMs());
        }
        if (!preview && statsStore != null && !statsStore.isWriteLocked()) {
            statsStore.incrementStat(uid, "emote_uses", 1.0);
            try {
                statsStore.save();
            } catch (IOException ignored) {
                // Keep in-memory increment even if persistence retries later.
            }
        }
        if (!preview && emotePlayListener != null) {
            emotePlayListener.accept(player, emoteId);
        }
        String suffix = bmPlayed ? "" : " (BetterModel chưa có hoạt ảnh — giữ nguyên quyền mở khóa, phát hiệu ứng xem trước)";
        return new ActionResult(true, (preview ? "Đang xem thử emote " : "Đang phát emote ") + def.displayName() + suffix + ".");
    }

    public ActionResult createGroupPose(Player host, AssetId emoteId) {
        if (host == null || emoteId == null) {
            return new ActionResult(false, "Thiếu thông tin chụp ảnh nhóm.");
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        EmoteDefinition def = snap == null ? null : snap.emotes().get(emoteId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy emote: " + emoteId);
        }
        if (!def.groupPose()) {
            return new ActionResult(false, "Emote '" + emoteId + "' không phải tư thế nhóm.");
        }
        if (!store.hasEmote(host.getUniqueId(), emoteId.asString())) {
            return new ActionResult(false, "Emote đang khóa (" + def.unlockHint() + ").");
        }
        synchronized (sessionLock) {
            leaveGroupPose(host, null);
            long now = clockMs.getAsLong();
            GroupPoseSession session = new GroupPoseSession(
                host.getUniqueId(), emoteId, def.maxParticipants(), now, List.of(host.getUniqueId())
            );
            groupPosesByHost.put(host.getUniqueId(), session);
            hostByGroupMember.put(host.getUniqueId(), host.getUniqueId());
            activeEmotePlayers.put(host.getUniqueId(), host);
            activeEmotes.put(host.getUniqueId(), new ActiveEmote(emoteId, false, now,
                host.getLocation() != null ? host.getLocation().clone() : null, null));
            return new ActionResult(true, "Đã mở tư thế nhóm " + def.displayName() + " (tối đa " + def.maxParticipants() + " người).");
        }
    }

    public ActionResult joinGroupPose(Player guest, Player host) {
        if (guest == null || host == null) {
            return new ActionResult(false, "Thiếu thông tin người tham gia.");
        }
        synchronized (sessionLock) {
            UUID guestId = guest.getUniqueId();
            UUID hostId = host.getUniqueId();
            GroupPoseSession session = groupPosesByHost.get(hostId);
            if (session == null) {
                return new ActionResult(false, host.getName() + " chưa mở tư thế nhóm nào.");
            }
            UUID existingHost = hostByGroupMember.get(guestId);
            if (existingHost != null && !existingHost.equals(hostId)) {
                return new ActionResult(false, "Bạn đang ở trong một tư thế nhóm khác. Hãy rời nhóm cũ trước (/ma emote stop).");
            }
            if (existingHost != null && existingHost.equals(hostId)) {
                return new ActionResult(false, "Bạn đã tham gia tư thế nhóm này rồi.");
            }
            if (store.getProfile(guestId).hideOtherEmotes()) {
                return new ActionResult(false, "Bạn đang tắt emote của người khác.");
            }
            AssetRegistrySnapshot snap = snapshotSupplier.get();
            EmoteDefinition def = snap == null ? null : snap.emotes().get(session.emoteId().asString());
            double maxDist = def == null ? 6.0 : Math.max(4.0, def.maxPartnerDistance());
            if (!isWithinPartnerRange(host, guest, maxDist)) {
                return new ActionResult(false, "Cần đứng trong khoảng " + maxDist + " block cạnh " + host.getName() + ".");
            }
            if (session.participants().size() >= session.maxParticipants()) {
                return new ActionResult(false, "Tư thế nhóm đã đủ số người (" + session.maxParticipants() + ").");
            }
            List<UUID> next = new ArrayList<>(session.participants());
            next.add(guestId);
            groupPosesByHost.put(hostId, new GroupPoseSession(
                session.hostId(), session.emoteId(), session.maxParticipants(), session.startedAtMs(), next
            ));
            hostByGroupMember.put(guestId, hostId);
            activeEmotePlayers.put(guestId, guest);
            activeEmotes.put(guestId, new ActiveEmote(session.emoteId(), false, clockMs.getAsLong(),
                guest.getLocation() != null ? guest.getLocation().clone() : null, null));
            return new ActionResult(true, "Đã tham gia tư thế nhóm cùng " + host.getName() + " (" + next.size() + "/" + session.maxParticipants() + ").");
        }
    }

    public boolean leaveGroupPose(Player player, String reason) {
        if (player == null) {
            return false;
        }
        synchronized (sessionLock) {
            UUID uid = player.getUniqueId();
            UUID hostId = hostByGroupMember.remove(uid);
            if (hostId == null) {
                return false;
            }
            GroupPoseSession session = groupPosesByHost.get(hostId);
            if (session == null) {
                return false;
            }
            if (uid.equals(hostId)) {
                groupPosesByHost.remove(hostId);
                for (UUID memberId : session.participants()) {
                    if (hostId.equals(hostByGroupMember.get(memberId))) {
                        hostByGroupMember.remove(memberId);
                        activeEmotes.remove(memberId);
                        activeEmotePlayers.remove(memberId);
                        Player mp = resolveOnlinePlayer(memberId);
                        if (mp != null && reason != null && !reason.isBlank()) {
                            mp.sendMessage("[MythicAssets] Tư thế nhóm đã kết thúc (" + reason + ").");
                        }
                    }
                }
                return true;
            }
            List<UUID> remaining = new ArrayList<>(session.participants());
            remaining.remove(uid);
            groupPosesByHost.put(hostId, new GroupPoseSession(
                session.hostId(), session.emoteId(), session.maxParticipants(), session.startedAtMs(), remaining
            ));
            activeEmotes.remove(uid);
            activeEmotePlayers.remove(uid);
            return true;
        }
    }

    private boolean allowEmoteRate(UUID playerId, long nowMs) {
        if (emoteRateLimitPerMinute <= 0) {
            return true;
        }
        List<Long> times = emoteTimestampsByPlayer.computeIfAbsent(playerId, k -> new ArrayList<>());
        long cutoff = nowMs - 60_000L;
        synchronized (times) {
            times.removeIf(t -> t < cutoff);
            if (times.size() >= emoteRateLimitPerMinute) {
                return false;
            }
            times.add(nowMs);
            return true;
        }
    }

    private Optional<String> validatePartnerConditions(Player inviter, Player target, EmoteDefinition def, long now) {
        if (inviter == null || !inviter.isOnline()) {
            return Optional.of("Người gửi lời mời không còn trực tuyến.");
        }
        if (target == null || !target.isOnline()) {
            return Optional.of("Người nhận lời mời không còn trực tuyến.");
        }
        if (inviter.getUniqueId().equals(target.getUniqueId())) {
            return Optional.of("Không thể tự mời chính mình dùng emote đôi.");
        }
        if (!def.partnerRequired()) {
            return Optional.of("Emote '" + def.id() + "' không phải emote tương tác đôi.");
        }
        if (!store.hasEmote(inviter.getUniqueId(), def.id().asString())) {
            return Optional.of("Emote đang khóa (" + def.unlockHint() + ").");
        }
        if (store.getProfile(target.getUniqueId()).hideOtherEmotes()) {
            return Optional.of(target.getName() + " đang tắt emote của người khác.");
        }
        String invWorld = inviter.getWorld() != null ? inviter.getWorld().getName() : "";
        String tgtWorld = target.getWorld() != null ? target.getWorld().getName() : "";
        if (!WorldRuleMatcher.isAllowed(invWorld, List.of(), def.disabledWorlds())
            || !WorldRuleMatcher.isAllowed(tgtWorld, List.of(), def.disabledWorlds())
            || (!def.allowInCombat() && (isArenaWorld(invWorld) || isArenaWorld(tgtWorld)))) {
            return Optional.of("Không thể dùng emote đôi tại khu vực này.");
        }
        if (!isWithinPartnerRange(inviter, target, def.maxPartnerDistance())) {
            return Optional.of("Cần đứng trong khoảng " + def.maxPartnerDistance() + " block cạnh " + target.getName() + ".");
        }
        String invCdKey = inviter.getUniqueId() + "|" + def.id().asString();
        String tgtCdKey = target.getUniqueId() + "|" + def.id().asString();
        if (now < emoteCooldownUntilMs.getOrDefault(invCdKey, 0L)
            || now < emoteCooldownUntilMs.getOrDefault(tgtCdKey, 0L)) {
            return Optional.of("Emote đôi đang hồi chiêu.");
        }
        return Optional.empty();
    }

    public ActionResult invitePartnerEmote(Player inviter, Player target, AssetId emoteId) {
        if (inviter == null || target == null || emoteId == null) {
            return new ActionResult(false, "Thiếu thông tin lời mời emote đôi.");
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        EmoteDefinition def = snap == null ? null : snap.emotes().get(emoteId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy emote: " + emoteId);
        }
        long now = clockMs.getAsLong();
        Optional<String> err = validatePartnerConditions(inviter, target, def, now);
        if (err.isPresent()) {
            return new ActionResult(false, err.get());
        }
        synchronized (sessionLock) {
            long expiresAt = now + PARTNER_INVITE_TTL_MS;
            pendingInvites.put(target.getUniqueId(), new PendingPartnerInvite(
                inviter.getUniqueId(), inviter.getName(), target.getUniqueId(), emoteId, expiresAt
            ));
            activeEmotePlayers.put(inviter.getUniqueId(), inviter);
            activeEmotePlayers.put(target.getUniqueId(), target);
        }
        target.sendMessage("[MythicAssets] " + inviter.getName() + " mời bạn dùng emote đôi " + def.displayName()
            + ". Dùng /ma emote accept hoặc /ma emote decline.");
        return new ActionResult(true, "Đã gửi lời mời emote đôi " + def.displayName() + " tới " + target.getName() + ".");
    }

    public ActionResult acceptPartnerEmote(Player target) {
        return acceptPartnerEmote(target, null);
    }

    public ActionResult acceptPartnerEmote(Player target, Player inviterOverride) {
        if (target == null) {
            return new ActionResult(false, "Thiếu người nhận lời mời.");
        }
        synchronized (sessionLock) {
            PendingPartnerInvite invite = pendingInvites.remove(target.getUniqueId());
            if (invite == null) {
                return new ActionResult(false, "Bạn không có lời mời emote đôi nào đang chờ.");
            }
            long now = clockMs.getAsLong();
            if (now > invite.expiresAtMs()) {
                return new ActionResult(false, "Lời mời emote đôi đã hết hạn.");
            }
            Player inviter = inviterOverride != null ? inviterOverride : resolveOnlinePlayer(invite.inviterId());
            if (inviter == null || !inviter.isOnline()) {
                return new ActionResult(false, "Người gửi lời mời không còn trực tuyến.");
            }
            AssetRegistrySnapshot snap = snapshotSupplier.get();
            EmoteDefinition def = snap == null ? null : snap.emotes().get(invite.emoteId().asString());
            if (def == null) {
                return new ActionResult(false, "Emote không còn tồn tại trong registry.");
            }
            Optional<String> err = validatePartnerConditions(inviter, target, def, now);
            if (err.isPresent()) {
                return new ActionResult(false, err.get());
            }
            stopEmote(inviter, null);
            stopEmote(target, null);
            startLinkedEmote(inviter, target, def, snap, now);
            startLinkedEmote(target, inviter, def, snap, now);
            if (def.cooldownMs() > 0L) {
                emoteCooldownUntilMs.put(inviter.getUniqueId() + "|" + def.id().asString(), now + def.cooldownMs());
                emoteCooldownUntilMs.put(target.getUniqueId() + "|" + def.id().asString(), now + def.cooldownMs());
            }
            if (statsStore != null && !statsStore.isWriteLocked()) {
                statsStore.incrementStat(inviter.getUniqueId(), "emote_uses", 1.0);
                statsStore.incrementStat(target.getUniqueId(), "emote_uses", 1.0);
                try {
                    statsStore.save();
                } catch (IOException ignored) {
                }
            }
            return new ActionResult(true, "Đã bắt đầu emote đôi " + def.displayName() + " cùng " + inviter.getName() + ".");
        }
    }

    public ActionResult declinePartnerEmote(Player target) {
        if (target == null) {
            return new ActionResult(false, "Thiếu người nhận lời mời.");
        }
        PendingPartnerInvite invite = pendingInvites.remove(target.getUniqueId());
        if (invite == null) {
            return new ActionResult(false, "Bạn không có lời mời emote đôi nào đang chờ.");
        }
        Player inviter = resolveOnlinePlayer(invite.inviterId());
        if (inviter != null && inviter.isOnline()) {
            inviter.sendMessage("[MythicAssets] " + target.getName() + " đã từ chối lời mời emote đôi.");
        }
        return new ActionResult(true, "Đã từ chối lời mời emote đôi.");
    }

    public Optional<PendingPartnerInvite> getPendingInvite(UUID targetId) {
        return targetId == null ? Optional.empty() : Optional.ofNullable(pendingInvites.get(targetId));
    }

    public boolean stopEmote(Player player, String reason) {
        if (player == null) {
            return false;
        }
        synchronized (sessionLock) {
            UUID uid = player.getUniqueId();
            leaveGroupPose(player, reason);
            ActiveEmote prev = activeEmotes.remove(uid);
            activeEmotePlayers.remove(uid);
            if (prev == null) {
                return false;
            }
            if (betterModelHook != null) {
                betterModelHook.stopPlayerEmote(player);
            }
            if (effectManager != null) {
                effectManager.cancelEffects(uid);
            }
            if (reason != null && !reason.isBlank()) {
                player.sendMessage("[MythicAssets] Đã dừng emote (" + reason + ").");
            }
            if (prev.partnerId() != null && activeEmotes.containsKey(prev.partnerId())) {
                Player partner = resolveOnlinePlayer(prev.partnerId());
                if (partner != null) {
                    stopEmote(partner, reason == null ? "bạn diễn đã dừng" : "bạn diễn: " + reason);
                } else {
                    activeEmotes.remove(prev.partnerId());
                    activeEmotePlayers.remove(prev.partnerId());
                }
            }
            return true;
        }
    }

    private void startLinkedEmote(Player actor, Player partner, EmoteDefinition def, AssetRegistrySnapshot snap, long now) {
        if (def.betterModelAnimation() != null && betterModelHook != null && betterModelHook.hasAnyBackendAvailable()) {
            betterModelHook.playPlayerEmote(actor, def.betterModelAnimation(), def.loop());
        }
        if (def.previewEffect() != null && effectManager != null && snap != null) {
            EffectDefinition fx = snap.effects().get(def.previewEffect().toLowerCase(Locale.ROOT));
            if (fx != null && actor.getLocation() != null && actor.getLocation().getWorld() != null) {
                effectManager.playEffect(actor, actor.getLocation(), actor.getLocation().getDirection(), fx, false);
            }
        }
        if (def.sound() != null && actor.getLocation() != null && actor.getLocation().getWorld() != null) {
            actor.getLocation().getWorld().playSound(actor.getLocation(), def.sound(), SoundCategory.PLAYERS, lobbyEmoteVolume, 1.0f);
        }
        Location startLoc = actor.getLocation() != null ? actor.getLocation().clone() : null;
        activeEmotes.put(actor.getUniqueId(), new ActiveEmote(def.id(), false, now, startLoc, partner.getUniqueId()));
        activeEmotePlayers.put(actor.getUniqueId(), actor);
    }

    private Player resolveOnlinePlayer(UUID id) {
        if (id == null) {
            return null;
        }
        Player tracked = activeEmotePlayers.get(id);
        if (tracked != null) {
            return tracked;
        }
        if (Bukkit.getServer() != null) {
            try {
                return Bukkit.getPlayer(id);
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean isWithinPartnerRange(Player a, Player b, double maxDist) {
        Location la = a.getLocation();
        Location lb = b.getLocation();
        if (la == null || lb == null) {
            return false;
        }
        if (la.getWorld() != null && lb.getWorld() != null && !la.getWorld().equals(lb.getWorld())) {
            return false;
        }
        return la.distanceSquared(lb) <= (maxDist * maxDist);
    }

    public ActionResult equipCosmetic(Player player, AssetId cosmeticId) {
        if (player == null || cosmeticId == null) {
            return new ActionResult(false, "Thiếu thông tin cosmetic.");
        }
        if (store.isWriteLocked()) {
            return new ActionResult(false, "Dữ liệu đang bị khóa ghi: " + store.getWriteLockReason());
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        CosmeticDefinition def = snap == null ? null : snap.cosmetics().get(cosmeticId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy cosmetic: " + cosmeticId);
        }
        UUID uid = player.getUniqueId();
        List<String> expired = store.pruneExpiredCosmetics(uid, clockMs.getAsLong());
        if (!expired.isEmpty()) {
            persistQuietly();
        }
        if (!store.isCosmeticActive(uid, cosmeticId.asString(), clockMs.getAsLong())) {
            return new ActionResult(false, "Cosmetic đang khóa hoặc đã hết hạn (" + def.unlockHint() + ").");
        }

        String conflictWarning = previewArmorConflict(player, cosmeticId)
            .map(w -> " [Lưu ý: " + w + "]")
            .orElse("");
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
        return new ActionResult(true, "Đã trang bị " + def.displayName() + replacedMsg + arenaNote + conflictWarning);
    }

    public Optional<String> previewArmorConflict(Player player, AssetId cosmeticId) {
        if (player == null || cosmeticId == null) {
            return Optional.empty();
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        CosmeticDefinition def = snap == null ? null : snap.cosmetics().get(cosmeticId.asString());
        PlayerInventory inv = player.getInventory();
        if (def == null || inv == null) {
            return Optional.empty();
        }
        if (def.slot() == CosmeticDefinition.CosmeticSlot.HEAD && inv.getHelmet() != null
                && !isAirMaterial(inv.getHelmet().getType())) {
            return Optional.of("vị trí HEAD sẽ tạm che mũ giáp đang mặc (" + inv.getHelmet().getType().name() + ")");
        }
        if (def.slot() == CosmeticDefinition.CosmeticSlot.BACK && inv.getChestplate() != null
                && !isAirMaterial(inv.getChestplate().getType())) {
            return Optional.of("vị trí BACK có thể che áo giáp/cánh đang mặc (" + inv.getChestplate().getType().name() + ")");
        }
        return Optional.empty();
    }

    private static boolean isAirMaterial(org.bukkit.Material type) {
        if (type == null) {
            return true;
        }
        String name = type.name();
        return "AIR".equals(name) || "CAVE_AIR".equals(name) || "VOID_AIR".equals(name);
    }

    public ActionResult applyContextLoadout(Player player, String context) {
        if (player == null || context == null || context.isBlank()) {
            return new ActionResult(false, "Thiếu ngữ cảnh bộ đồ.");
        }
        String norm = context.trim().toLowerCase(Locale.ROOT);
        var profile = store.getProfile(player.getUniqueId());
        for (var loadout : profile.loadouts().values()) {
            if (loadout.context().equalsIgnoreCase(norm)) {
                return applyLoadout(player, loadout.name());
            }
        }
        return new ActionResult(false, "Chưa có bộ đồ đã lưu cho ngữ cảnh '" + norm + "'.");
    }

    public ActionResult transferCosmetic(Player from, Player to, AssetId cosmeticId) {
        if (from == null || to == null || cosmeticId == null) {
            return new ActionResult(false, "Thiếu thông tin chuyển nhượng cosmetic.");
        }
        AssetRegistrySnapshot snap = snapshotSupplier.get();
        CosmeticDefinition def = snap == null ? null : snap.cosmetics().get(cosmeticId.asString());
        if (def == null) {
            return new ActionResult(false, "Không tìm thấy cosmetic: " + cosmeticId);
        }
        if (!def.transferable()) {
            return new ActionResult(false, "Cosmetic '" + def.displayName() + "' gắn với tài khoản (không thể chuyển nhượng).");
        }
        long nowMs = clockMs.getAsLong();
        store.pruneExpiredCosmetics(from.getUniqueId(), nowMs);
        if (!store.isCosmeticActive(from.getUniqueId(), cosmeticId.asString(), nowMs)) {
            return new ActionResult(false, "Cosmetic '" + def.displayName() + "' đã hết hạn hoặc không còn hiệu lực.");
        }
        boolean ok = store.transferCosmetic(from.getUniqueId(), to.getUniqueId(), cosmeticId.asString(), true);
        if (!ok) {
            return new ActionResult(false, from.getName() + " không sở hữu cosmetic này hoặc giao dịch không hợp lệ.");
        }
        restoreRealItem(from, def.slot());
        persistQuietly();
        return new ActionResult(true, "Đã chuyển " + def.displayName() + " từ " + from.getName() + " sang " + to.getName() + ".");
    }

    public ActionResult unequipSlot(Player player, CosmeticDefinition.CosmeticSlot slot) {
        if (player == null || slot == null) {
            return new ActionResult(false, "Thiếu vị trí cosmetic.");
        }
        if (store.isWriteLocked()) {
            return new ActionResult(false, "Dữ liệu đang bị khóa ghi: " + store.getWriteLockReason());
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
        UUID uid = player.getUniqueId();
        pendingInvites.remove(uid);
        pendingInvites.values().removeIf(inv -> uid.equals(inv.inviterId()));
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
        Player p = event.getEntity();
        UUID uid = p.getUniqueId();
        pendingInvites.remove(uid);
        pendingInvites.values().removeIf(inv -> uid.equals(inv.inviterId()));
        stopEmote(p, "tử vong");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uid = player.getUniqueId();
        stopEmote(player, null);
        pendingInvites.remove(uid);
        pendingInvites.values().removeIf(inv -> uid.equals(inv.inviterId()));
        activeEmotePlayers.remove(uid);
        restoreAllOverlays(player);
        hiddenInArena.remove(uid);
    }

    public void shutdown() {
        synchronized (sessionLock) {
            for (Player player : new ArrayList<>(activeOverlayPlayers.values())) {
                stopEmote(player, null);
                restoreAllOverlays(player);
            }
            for (Player player : new ArrayList<>(activeEmotePlayers.values())) {
                stopEmote(player, null);
            }
            if (Bukkit.getServer() != null) {
                for (Player player : new ArrayList<>(Bukkit.getOnlinePlayers())) {
                    stopEmote(player, null);
                    restoreAllOverlays(player);
                }
            }
            activeEmotes.clear();
            activeEmotePlayers.clear();
            pendingInvites.clear();
            groupPosesByHost.clear();
            hostByGroupMember.clear();
            realItemBackups.clear();
            activeOverlayPlayers.clear();
            hiddenInArena.clear();
        }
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
        if (store.isWriteLocked()) {
            return;
        }
        try {
            store.save();
        } catch (IOException ex) {
            if (plugin != null && plugin.getLogger() != null) {
                plugin.getLogger().warning("[WardrobeManager] Không thể lưu wardrobe.json: " + ex.getMessage());
            }
        }
    }
}
