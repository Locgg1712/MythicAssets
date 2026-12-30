package dev.mythicassets.core.wardrobe;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Pure Java persistent JSON store for player emote/cosmetic unlocks, equipped wardrobe slots,
 * favorite emotes, and audit history for safe pack upgrades.
 */
public final class PlayerWardrobeStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, StoredProfile>>() {}.getType();

    public record WardrobeLoadout(
        String name,
        String context,
        Map<CosmeticDefinition.CosmeticSlot, String> equippedCosmetics,
        String favoriteEmote
    ) {
        public WardrobeLoadout {
            name = normalizeId(name);
            context = (context == null || context.isBlank()) ? "default" : context.trim().toLowerCase(Locale.ROOT);
            equippedCosmetics = (equippedCosmetics == null || equippedCosmetics.isEmpty())
                ? Map.of()
                : Collections.unmodifiableMap(new EnumMap<>(equippedCosmetics));
            favoriteEmote = (favoriteEmote == null || favoriteEmote.isBlank()) ? null : favoriteEmote.trim().toLowerCase(Locale.ROOT);
        }
    }

    public static final int MAX_FAVORITE_EMOTES = 6;

    public record PlayerProfile(
        Set<String> unlockedEmotes,
        Set<String> unlockedCosmetics,
        Map<CosmeticDefinition.CosmeticSlot, String> equippedCosmetics,
        String favoriteEmote,
        boolean hideOtherEmotes,
        List<String> auditHistory,
        Map<String, WardrobeLoadout> loadouts,
        List<String> favoriteEmotes,
        Map<String, Long> cosmeticExpiryEpochMs
    ) {
        public static final PlayerProfile EMPTY = new PlayerProfile(
            Set.of(), Set.of(), Map.of(), null, false, List.of(), Map.of(), List.of(), Map.of()
        );

        public PlayerProfile(
            Set<String> unlockedEmotes,
            Set<String> unlockedCosmetics,
            Map<CosmeticDefinition.CosmeticSlot, String> equippedCosmetics,
            String favoriteEmote,
            boolean hideOtherEmotes,
            List<String> auditHistory
        ) {
            this(unlockedEmotes, unlockedCosmetics, equippedCosmetics, favoriteEmote, hideOtherEmotes,
                auditHistory, Map.of(), favoriteEmote == null ? List.of() : List.of(favoriteEmote), Map.of());
        }

        public PlayerProfile(
            Set<String> unlockedEmotes,
            Set<String> unlockedCosmetics,
            Map<CosmeticDefinition.CosmeticSlot, String> equippedCosmetics,
            String favoriteEmote,
            boolean hideOtherEmotes,
            List<String> auditHistory,
            Map<String, WardrobeLoadout> loadouts
        ) {
            this(unlockedEmotes, unlockedCosmetics, equippedCosmetics, favoriteEmote, hideOtherEmotes,
                auditHistory, loadouts, favoriteEmote == null ? List.of() : List.of(favoriteEmote), Map.of());
        }

        public PlayerProfile {
            unlockedEmotes = unlockedEmotes == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(unlockedEmotes));
            unlockedCosmetics = unlockedCosmetics == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(unlockedCosmetics));
            equippedCosmetics = (equippedCosmetics == null || equippedCosmetics.isEmpty())
                ? Map.of()
                : Collections.unmodifiableMap(new EnumMap<>(equippedCosmetics));
            favoriteEmote = (favoriteEmote == null || favoriteEmote.isBlank()) ? null : favoriteEmote;
            auditHistory = auditHistory == null ? List.of() : List.copyOf(auditHistory);
            loadouts = (loadouts == null || loadouts.isEmpty())
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(loadouts));
            favoriteEmotes = (favoriteEmotes == null || favoriteEmotes.isEmpty())
                ? List.of()
                : List.copyOf(favoriteEmotes);
            cosmeticExpiryEpochMs = (cosmeticExpiryEpochMs == null || cosmeticExpiryEpochMs.isEmpty())
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(cosmeticExpiryEpochMs));
        }
    }

    public record UpgradeAuditReport(
        Set<String> missingEmotes,
        Set<String> missingCosmetics,
        int affectedProfiles
    ) {
        public boolean hasMissing() {
            return !missingEmotes.isEmpty() || !missingCosmetics.isEmpty();
        }
    }

    private static final class StoredLoadout {
        String name;
        String context = "default";
        Map<String, String> equippedCosmetics = new LinkedHashMap<>();
        String favoriteEmote;
    }

    private static final class StoredProfile {
        Set<String> unlockedEmotes = new LinkedHashSet<>();
        Set<String> unlockedCosmetics = new LinkedHashSet<>();
        Map<String, String> equippedCosmetics = new LinkedHashMap<>();
        String favoriteEmote;
        List<String> favoriteEmotes = new ArrayList<>();
        Map<String, Long> cosmeticExpiryEpochMs = new LinkedHashMap<>();
        boolean hideOtherEmotes;
        List<String> auditHistory = new ArrayList<>();
        Map<String, StoredLoadout> loadouts = new LinkedHashMap<>();
    }

    private final Path file;
    private final Map<String, StoredProfile> profiles = new LinkedHashMap<>();
    private volatile boolean writeLocked = false;
    private volatile String writeLockReason = "";

    public PlayerWardrobeStore(Path file) {
        this.file = file;
    }

    public void setWriteLocked(boolean locked, String reason) {
        this.writeLocked = locked;
        this.writeLockReason = reason == null ? "" : reason;
    }

    public boolean isWriteLocked() {
        return writeLocked;
    }

    public String getWriteLockReason() {
        return writeLockReason;
    }

    public synchronized void load() throws IOException {
        profiles.clear();
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return;
        }
        Map<String, StoredProfile> parsed = GSON.fromJson(raw, MAP_TYPE);
        if (parsed != null) {
            for (Map.Entry<String, StoredProfile> e : parsed.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    StoredProfile p = e.getValue();
                    if (p.unlockedEmotes == null) p.unlockedEmotes = new LinkedHashSet<>();
                    if (p.unlockedCosmetics == null) p.unlockedCosmetics = new LinkedHashSet<>();
                    if (p.equippedCosmetics == null) p.equippedCosmetics = new LinkedHashMap<>();
                    if (p.auditHistory == null) p.auditHistory = new ArrayList<>();
                    if (p.loadouts == null) p.loadouts = new LinkedHashMap<>();
                    if (p.favoriteEmotes == null) p.favoriteEmotes = new ArrayList<>();
                    if (p.cosmeticExpiryEpochMs == null) p.cosmeticExpiryEpochMs = new LinkedHashMap<>();
                    for (StoredLoadout lo : p.loadouts.values()) {
                        if (lo != null && lo.equippedCosmetics == null) {
                            lo.equippedCosmetics = new LinkedHashMap<>();
                        }
                    }
                    if (p.favoriteEmote != null && !p.favoriteEmote.isBlank() && p.favoriteEmotes.isEmpty()) {
                        p.favoriteEmotes.add(normalizeId(p.favoriteEmote));
                    }
                    profiles.put(e.getKey(), p);
                }
            }
        }
    }

    public synchronized void save() throws IOException {
        if (writeLocked) {
            throw new IOException("Write locked: " + writeLockReason);
        }
        if (file == null) {
            return;
        }
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = file.resolveSibling(file.getFileName().toString() + ".tmp");
        Files.writeString(tmp, GSON.toJson(profiles), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    public synchronized PlayerProfile getProfile(UUID playerId) {
        if (playerId == null) {
            return PlayerProfile.EMPTY;
        }
        StoredProfile p = profiles.get(playerId.toString());
        if (p == null) {
            return PlayerProfile.EMPTY;
        }
        Map<CosmeticDefinition.CosmeticSlot, String> equipped = parseSlotMap(p.equippedCosmetics);
        Map<String, WardrobeLoadout> loadoutMap = new LinkedHashMap<>();
        if (p.loadouts != null) {
            for (Map.Entry<String, StoredLoadout> le : p.loadouts.entrySet()) {
                StoredLoadout sl = le.getValue();
                if (sl != null) {
                    loadoutMap.put(le.getKey(), toLoadout(le.getKey(), sl));
                }
            }
        }
        return new PlayerProfile(
            p.unlockedEmotes,
            p.unlockedCosmetics,
            equipped,
            p.favoriteEmote,
            p.hideOtherEmotes,
            p.auditHistory,
            loadoutMap,
            p.favoriteEmotes,
            p.cosmeticExpiryEpochMs
        );
    }

    public synchronized boolean unlockEmote(UUID playerId, String emoteId, String reason) {
        if (writeLocked) {
            return false;
        }
        Objects.requireNonNull(playerId, "playerId");
        String id = normalizeId(emoteId);
        StoredProfile p = getOrCreate(playerId);
        if (!p.unlockedEmotes.add(id)) {
            return false;
        }
        appendAudit(p, "UNLOCK_EMOTE " + id + " (" + safeReason(reason) + ")");
        return true;
    }

    public synchronized boolean unlockCosmetic(UUID playerId, String cosmeticId, String reason) {
        if (writeLocked) {
            return false;
        }
        Objects.requireNonNull(playerId, "playerId");
        String id = normalizeId(cosmeticId);
        StoredProfile p = getOrCreate(playerId);
        if (!p.unlockedCosmetics.add(id)) {
            return false;
        }
        appendAudit(p, "UNLOCK_COSMETIC " + id + " (" + safeReason(reason) + ")");
        return true;
    }

    public synchronized boolean hasEmote(UUID playerId, String emoteId) {
        if (playerId == null || emoteId == null) {
            return false;
        }
        StoredProfile p = profiles.get(playerId.toString());
        return p != null && p.unlockedEmotes.contains(normalizeId(emoteId));
    }

    public synchronized boolean hasCosmetic(UUID playerId, String cosmeticId) {
        if (playerId == null || cosmeticId == null) {
            return false;
        }
        StoredProfile p = profiles.get(playerId.toString());
        return p != null && p.unlockedCosmetics.contains(normalizeId(cosmeticId));
    }

    /**
     * Equips a cosmetic in {@code slot} and returns the previously equipped cosmetic ID in that slot if any.
     */
    public synchronized Optional<String> equipCosmetic(UUID playerId, CosmeticDefinition.CosmeticSlot slot, String cosmeticId) {
        if (writeLocked) {
            return Optional.empty();
        }
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(slot, "slot");
        String id = normalizeId(cosmeticId);
        StoredProfile p = getOrCreate(playerId);
        String prev = p.equippedCosmetics.put(slot.name(), id);
        if (prev != null && !prev.equals(id)) {
            appendAudit(p, "REPLACE_SLOT " + slot.name() + " " + prev + " -> " + id);
            return Optional.of(prev);
        }
        appendAudit(p, "EQUIP_SLOT " + slot.name() + " " + id);
        return Optional.empty();
    }

    public synchronized Optional<String> unequipSlot(UUID playerId, CosmeticDefinition.CosmeticSlot slot) {
        if (writeLocked || playerId == null || slot == null) {
            return Optional.empty();
        }
        StoredProfile p = profiles.get(playerId.toString());
        if (p == null) {
            return Optional.empty();
        }
        String removed = p.equippedCosmetics.remove(slot.name());
        if (removed != null) {
            appendAudit(p, "UNEQUIP_SLOT " + slot.name() + " " + removed);
        }
        return Optional.ofNullable(removed);
    }

    public synchronized void setFavoriteEmote(UUID playerId, String emoteId) {
        if (writeLocked) {
            return;
        }
        Objects.requireNonNull(playerId, "playerId");
        StoredProfile p = getOrCreate(playerId);
        if (emoteId == null || emoteId.isBlank()) {
            p.favoriteEmote = null;
            return;
        }
        String norm = normalizeId(emoteId);
        p.favoriteEmote = norm;
        p.favoriteEmotes.remove(norm);
        p.favoriteEmotes.add(0, norm);
        while (p.favoriteEmotes.size() > MAX_FAVORITE_EMOTES) {
            p.favoriteEmotes.remove(p.favoriteEmotes.size() - 1);
        }
    }

    public synchronized boolean addFavoriteEmote(UUID playerId, String emoteId) {
        if (writeLocked) {
            return false;
        }
        Objects.requireNonNull(playerId, "playerId");
        String norm = normalizeId(emoteId);
        StoredProfile p = getOrCreate(playerId);
        if (p.favoriteEmotes.contains(norm)) {
            return false;
        }
        if (p.favoriteEmotes.size() >= MAX_FAVORITE_EMOTES) {
            return false;
        }
        p.favoriteEmotes.add(norm);
        if (p.favoriteEmote == null) {
            p.favoriteEmote = norm;
        }
        return true;
    }

    public synchronized boolean removeFavoriteEmote(UUID playerId, String emoteId) {
        if (writeLocked || playerId == null || emoteId == null || emoteId.isBlank()) {
            return false;
        }
        StoredProfile p = profiles.get(playerId.toString());
        if (p == null) {
            return false;
        }
        String norm = normalizeId(emoteId);
        boolean removed = p.favoriteEmotes.remove(norm);
        if (norm.equals(p.favoriteEmote)) {
            p.favoriteEmote = p.favoriteEmotes.isEmpty() ? null : p.favoriteEmotes.get(0);
        }
        return removed;
    }

    public synchronized boolean unlockCosmeticTimed(UUID playerId, String cosmeticId, long expiresAtEpochMs, String reason) {
        if (writeLocked) {
            return false;
        }
        Objects.requireNonNull(playerId, "playerId");
        String id = normalizeId(cosmeticId);
        StoredProfile p = getOrCreate(playerId);
        boolean added = p.unlockedCosmetics.add(id);
        p.cosmeticExpiryEpochMs.put(id, expiresAtEpochMs);
        appendAudit(p, "UNLOCK_COSMETIC_TIMED " + id + " exp=" + expiresAtEpochMs + " (" + safeReason(reason) + ")");
        return added;
    }

    public synchronized boolean isCosmeticActive(UUID playerId, String cosmeticId, long nowMs) {
        if (playerId == null || cosmeticId == null) {
            return false;
        }
        StoredProfile p = profiles.get(playerId.toString());
        if (p == null) {
            return false;
        }
        String id = normalizeId(cosmeticId);
        if (!p.unlockedCosmetics.contains(id)) {
            return false;
        }
        Long exp = p.cosmeticExpiryEpochMs.get(id);
        return exp == null || exp > nowMs;
    }

    public synchronized List<String> pruneExpiredCosmetics(UUID playerId, long nowMs) {
        if (writeLocked || playerId == null) {
            return List.of();
        }
        StoredProfile p = profiles.get(playerId.toString());
        if (p == null || p.cosmeticExpiryEpochMs.isEmpty()) {
            return List.of();
        }
        List<String> expired = new ArrayList<>();
        p.cosmeticExpiryEpochMs.entrySet().removeIf(e -> {
            if (e.getValue() != null && e.getValue() <= nowMs) {
                expired.add(e.getKey());
                return true;
            }
            return false;
        });
        for (String id : expired) {
            p.unlockedCosmetics.remove(id);
            p.equippedCosmetics.entrySet().removeIf(e -> id.equals(e.getValue()));
            appendAudit(p, "EXPIRE_COSMETIC " + id);
        }
        return expired;
    }

    public synchronized boolean transferCosmetic(UUID fromId, UUID toId, String cosmeticId, boolean transferable) {
        if (writeLocked || !transferable || fromId == null || toId == null || fromId.equals(toId) || cosmeticId == null) {
            return false;
        }
        String id = normalizeId(cosmeticId);
        StoredProfile from = profiles.get(fromId.toString());
        if (from == null || !from.unlockedCosmetics.remove(id)) {
            return false;
        }
        from.equippedCosmetics.entrySet().removeIf(e -> id.equals(e.getValue()));
        Long exp = from.cosmeticExpiryEpochMs.remove(id);
        StoredProfile to = getOrCreate(toId);
        to.unlockedCosmetics.add(id);
        if (exp != null) {
            to.cosmeticExpiryEpochMs.put(id, exp);
        }
        appendAudit(from, "TRANSFER_OUT " + id + " -> " + toId);
        appendAudit(to, "TRANSFER_IN " + id + " <- " + fromId);
        return true;
    }

    public synchronized List<CosmeticDefinition> filterCosmetics(
        AssetRegistrySnapshot snapshot,
        UUID playerId,
        String category,
        CosmeticDefinition.CosmeticSlot slot,
        Boolean ownedOnly,
        long nowMs
    ) {
        if (snapshot == null || snapshot.cosmetics().isEmpty()) {
            return List.of();
        }
        String catNorm = (category == null || category.isBlank()) ? null : category.trim().toLowerCase(Locale.ROOT);
        List<CosmeticDefinition> out = new ArrayList<>();
        for (CosmeticDefinition def : snapshot.cosmetics().values()) {
            if (catNorm != null && !def.category().equalsIgnoreCase(catNorm)) {
                continue;
            }
            if (slot != null && def.slot() != slot) {
                continue;
            }
            boolean owned = isCosmeticActive(playerId, def.id().asString(), nowMs);
            if (ownedOnly != null && ownedOnly != owned) {
                continue;
            }
            out.add(def);
        }
        return out;
    }

    public synchronized void setHideOtherEmotes(UUID playerId, boolean hide) {
        if (writeLocked) {
            return;
        }
        Objects.requireNonNull(playerId, "playerId");
        getOrCreate(playerId).hideOtherEmotes = hide;
    }

    public synchronized WardrobeLoadout saveLoadout(UUID playerId, String name, String context) {
        if (writeLocked) {
            return new WardrobeLoadout(name == null ? "" : name, context == null ? "default" : context, Map.of(), null);
        }
        Objects.requireNonNull(playerId, "playerId");
        String normName = normalizeId(name);
        StoredProfile p = getOrCreate(playerId);
        StoredLoadout sl = new StoredLoadout();
        sl.name = normName;
        sl.context = (context == null || context.isBlank()) ? "default" : context.trim().toLowerCase(Locale.ROOT);
        sl.equippedCosmetics = new LinkedHashMap<>(p.equippedCosmetics);
        sl.favoriteEmote = p.favoriteEmote;
        p.loadouts.put(normName, sl);
        appendAudit(p, "SAVE_LOADOUT " + normName + " (" + sl.context + ")");
        return toLoadout(normName, sl);
    }

    public synchronized boolean deleteLoadout(UUID playerId, String name) {
        if (writeLocked || playerId == null || name == null || name.isBlank()) {
            return false;
        }
        StoredProfile p = profiles.get(playerId.toString());
        if (p == null) {
            return false;
        }
        String normName = normalizeId(name);
        boolean removed = p.loadouts.remove(normName) != null;
        if (removed) {
            appendAudit(p, "DELETE_LOADOUT " + normName);
        }
        return removed;
    }

    public synchronized Optional<WardrobeLoadout> getLoadout(UUID playerId, String name) {
        if (playerId == null || name == null || name.isBlank()) {
            return Optional.empty();
        }
        StoredProfile p = profiles.get(playerId.toString());
        if (p == null) {
            return Optional.empty();
        }
        String normName = normalizeId(name);
        StoredLoadout sl = p.loadouts.get(normName);
        return sl == null ? Optional.empty() : Optional.of(toLoadout(normName, sl));
    }

    public synchronized Optional<WardrobeLoadout> applyLoadout(UUID playerId, String name) {
        if (writeLocked || playerId == null || name == null || name.isBlank()) {
            return Optional.empty();
        }
        StoredProfile p = profiles.get(playerId.toString());
        if (p == null) {
            return Optional.empty();
        }
        String normName = normalizeId(name);
        StoredLoadout sl = p.loadouts.get(normName);
        if (sl == null) {
            return Optional.empty();
        }
        p.equippedCosmetics.clear();
        for (Map.Entry<String, String> e : sl.equippedCosmetics.entrySet()) {
            if (p.unlockedCosmetics.contains(e.getValue())) {
                p.equippedCosmetics.put(e.getKey(), e.getValue());
            }
        }
        if (sl.favoriteEmote != null && p.unlockedEmotes.contains(sl.favoriteEmote)) {
            p.favoriteEmote = sl.favoriteEmote;
        }
        appendAudit(p, "APPLY_LOADOUT " + normName);
        return Optional.of(toLoadout(normName, sl));
    }

    public synchronized int remapCosmeticId(String oldId, String newId) {
        if (writeLocked) {
            return 0;
        }
        String oldNorm = normalizeId(oldId);
        String newNorm = normalizeId(newId);
        if (oldNorm.equals(newNorm)) {
            return 0;
        }
        int affected = 0;
        for (StoredProfile p : profiles.values()) {
            boolean changed = false;
            if (p.unlockedCosmetics.remove(oldNorm)) {
                p.unlockedCosmetics.add(newNorm);
                changed = true;
            }
            for (Map.Entry<String, String> e : p.equippedCosmetics.entrySet()) {
                if (oldNorm.equals(e.getValue())) {
                    e.setValue(newNorm);
                    changed = true;
                }
            }
            for (StoredLoadout sl : p.loadouts.values()) {
                if (sl == null || sl.equippedCosmetics == null) continue;
                for (Map.Entry<String, String> e : sl.equippedCosmetics.entrySet()) {
                    if (oldNorm.equals(e.getValue())) {
                        e.setValue(newNorm);
                        changed = true;
                    }
                }
            }
            if (changed) {
                appendAudit(p, "REMAP_COSMETIC " + oldNorm + " -> " + newNorm);
                affected++;
            }
        }
        return affected;
    }

    public synchronized int remapEmoteId(String oldId, String newId) {
        if (writeLocked) {
            return 0;
        }
        String oldNorm = normalizeId(oldId);
        String newNorm = normalizeId(newId);
        if (oldNorm.equals(newNorm)) {
            return 0;
        }
        int affected = 0;
        for (StoredProfile p : profiles.values()) {
            boolean changed = false;
            if (p.unlockedEmotes.remove(oldNorm)) {
                p.unlockedEmotes.add(newNorm);
                changed = true;
            }
            if (oldNorm.equals(p.favoriteEmote)) {
                p.favoriteEmote = newNorm;
                changed = true;
            }
            for (StoredLoadout sl : p.loadouts.values()) {
                if (sl != null && oldNorm.equals(sl.favoriteEmote)) {
                    sl.favoriteEmote = newNorm;
                    changed = true;
                }
            }
            if (changed) {
                appendAudit(p, "REMAP_EMOTE " + oldNorm + " -> " + newNorm);
                affected++;
            }
        }
        return affected;
    }

    /**
     * Reports any unlocked or equipped emote/cosmetic IDs missing from the active registry
     * after a pack upgrade without deleting player unlocks.
     */
    public synchronized UpgradeAuditReport findMissingAfterUpgrade(AssetRegistrySnapshot snapshot) {
        Set<String> validEmotes = snapshot == null ? Set.of() : snapshot.emotes().keySet();
        Set<String> validCosmetics = snapshot == null ? Set.of() : snapshot.cosmetics().keySet();
        Set<String> missingEmotes = new TreeSet<>();
        Set<String> missingCosmetics = new TreeSet<>();
        int affected = 0;

        for (StoredProfile p : profiles.values()) {
            boolean profileAffected = false;
            for (String e : p.unlockedEmotes) {
                if (!validEmotes.contains(e)) {
                    missingEmotes.add(e);
                    profileAffected = true;
                }
            }
            for (String c : p.unlockedCosmetics) {
                if (!validCosmetics.contains(c)) {
                    missingCosmetics.add(c);
                    profileAffected = true;
                }
            }
            for (String c : p.equippedCosmetics.values()) {
                if (!validCosmetics.contains(c)) {
                    missingCosmetics.add(c);
                    profileAffected = true;
                }
            }
            if (profileAffected) {
                affected++;
            }
        }
        return new UpgradeAuditReport(
            Collections.unmodifiableSet(missingEmotes),
            Collections.unmodifiableSet(missingCosmetics),
            affected
        );
    }

    private StoredProfile getOrCreate(UUID playerId) {
        return profiles.computeIfAbsent(playerId.toString(), k -> new StoredProfile());
    }

    private static Map<CosmeticDefinition.CosmeticSlot, String> parseSlotMap(Map<String, String> raw) {
        Map<CosmeticDefinition.CosmeticSlot, String> equipped = new EnumMap<>(CosmeticDefinition.CosmeticSlot.class);
        if (raw == null) {
            return equipped;
        }
        for (Map.Entry<String, String> e : raw.entrySet()) {
            try {
                equipped.put(CosmeticDefinition.CosmeticSlot.valueOf(e.getKey().toUpperCase(Locale.ROOT)), e.getValue());
            } catch (IllegalArgumentException ignored) {
            }
        }
        return equipped;
    }

    private static WardrobeLoadout toLoadout(String fallbackName, StoredLoadout sl) {
        return new WardrobeLoadout(
            sl.name == null || sl.name.isBlank() ? fallbackName : sl.name,
            sl.context,
            parseSlotMap(sl.equippedCosmetics),
            sl.favoriteEmote
        );
    }

    private static String normalizeId(String id) {
        Objects.requireNonNull(id, "id");
        String norm = id.trim().toLowerCase(Locale.ROOT);
        if (norm.isEmpty()) {
            throw new IllegalArgumentException("Wardrobe ID cannot be empty");
        }
        return norm;
    }

    private static String safeReason(String reason) {
        return (reason == null || reason.isBlank()) ? "manual" : reason.trim();
    }

    private static void appendAudit(StoredProfile p, String entry) {
        p.auditHistory.add(entry);
        if (p.auditHistory.size() > 50) {
            p.auditHistory.remove(0);
        }
    }
}
