package dev.mythicassets.core.companion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.mythicassets.core.model.AssetRegistrySnapshot;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Pure Java persistent JSON store for player pet ownership, custom names, variants,
 * single-active-pet enforcement, and follow/wait/shoulder mode.
 */
public final class PetCollectionStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, StoredPetState>>() {}.getType();

    public enum PetMode {
        FOLLOW,
        WAIT,
        SHOULDER,
        SLEEP
    }

    public record OwnedPet(String petId, String customName, String variant) {
        public OwnedPet {
            Objects.requireNonNull(petId, "petId");
            customName = (customName == null || customName.isBlank()) ? null : customName.trim();
            variant = (variant == null || variant.isBlank()) ? "default" : variant.trim().toLowerCase(Locale.ROOT);
        }
    }

    public record PlayerPetState(
        Map<String, OwnedPet> ownedPets,
        String activePetId,
        PetMode mode,
        boolean hideOtherPets,
        Set<String> unlockedMilestones
    ) {
        public static final PlayerPetState EMPTY = new PlayerPetState(Map.of(), null, PetMode.FOLLOW, false, Set.of());

        public PlayerPetState(Map<String, OwnedPet> ownedPets, String activePetId, PetMode mode) {
            this(ownedPets, activePetId, mode, false, Set.of());
        }

        public PlayerPetState {
            ownedPets = ownedPets == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(ownedPets));
            activePetId = (activePetId == null || activePetId.isBlank()) ? null : activePetId;
            mode = mode == null ? PetMode.FOLLOW : mode;
            unlockedMilestones = unlockedMilestones == null
                ? Set.of()
                : Collections.unmodifiableSet(new TreeSet<>(unlockedMilestones));
        }
    }

    public record PetUpgradeAudit(Set<String> missingPets, int affectedProfiles) {
        public boolean hasMissing() {
            return !missingPets.isEmpty();
        }
    }

    private static final class StoredPetState {
        Map<String, OwnedPet> ownedPets = new LinkedHashMap<>();
        String activePetId;
        String mode = PetMode.FOLLOW.name();
        boolean hideOtherPets;
        Set<String> unlockedMilestones = new TreeSet<>();
    }

    private final Path file;
    private final Map<String, StoredPetState> states = new LinkedHashMap<>();
    private volatile boolean writeLocked = false;
    private volatile String writeLockReason = "";

    public PetCollectionStore(Path file) {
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
        states.clear();
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return;
        }
        Map<String, StoredPetState> parsed = GSON.fromJson(raw, MAP_TYPE);
        if (parsed != null) {
            for (Map.Entry<String, StoredPetState> e : parsed.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    StoredPetState st = e.getValue();
                    if (st.ownedPets == null) st.ownedPets = new LinkedHashMap<>();
                    if (st.mode == null || st.mode.isBlank()) st.mode = PetMode.FOLLOW.name();
                    if (st.unlockedMilestones == null) st.unlockedMilestones = new TreeSet<>();
                    states.put(e.getKey(), st);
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
        Files.writeString(tmp, GSON.toJson(states), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    public synchronized PlayerPetState getState(UUID playerId) {
        if (playerId == null) {
            return PlayerPetState.EMPTY;
        }
        StoredPetState st = states.get(playerId.toString());
        if (st == null) {
            return PlayerPetState.EMPTY;
        }
        PetMode mode;
        try {
            mode = PetMode.valueOf(st.mode.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            mode = PetMode.FOLLOW;
        }
        return new PlayerPetState(st.ownedPets, st.activePetId, mode, st.hideOtherPets, st.unlockedMilestones);
    }

    public synchronized boolean unlockPet(UUID playerId, String petId, String defaultVariant) {
        if (writeLocked) {
            return false;
        }
        Objects.requireNonNull(playerId, "playerId");
        String id = normalizeId(petId);
        StoredPetState st = getOrCreate(playerId);
        if (st.ownedPets.containsKey(id)) {
            return false;
        }
        st.ownedPets.put(id, new OwnedPet(id, null, defaultVariant));
        return true;
    }

    public synchronized boolean hasPet(UUID playerId, String petId) {
        if (playerId == null || petId == null) {
            return false;
        }
        StoredPetState st = states.get(playerId.toString());
        return st != null && st.ownedPets.containsKey(normalizeId(petId));
    }

    public synchronized boolean renamePet(UUID playerId, String petId, String newName) {
        if (writeLocked || playerId == null || petId == null) {
            return false;
        }
        StoredPetState st = states.get(playerId.toString());
        String id = normalizeId(petId);
        OwnedPet existing = st == null ? null : st.ownedPets.get(id);
        if (existing == null) {
            return false;
        }
        st.ownedPets.put(id, new OwnedPet(id, newName, existing.variant()));
        return true;
    }

    public synchronized boolean setVariant(UUID playerId, String petId, String variant) {
        if (writeLocked || playerId == null || petId == null) {
            return false;
        }
        StoredPetState st = states.get(playerId.toString());
        String id = normalizeId(petId);
        OwnedPet existing = st == null ? null : st.ownedPets.get(id);
        if (existing == null) {
            return false;
        }
        st.ownedPets.put(id, new OwnedPet(id, existing.customName(), variant));
        return true;
    }

    /**
     * Sets the single active pet for {@code playerId} (pass {@code null} to clear).
     */
    public synchronized void setActivePet(UUID playerId, String petId) {
        if (writeLocked) {
            return;
        }
        Objects.requireNonNull(playerId, "playerId");
        StoredPetState st = getOrCreate(playerId);
        st.activePetId = (petId == null || petId.isBlank()) ? null : normalizeId(petId);
    }

    public synchronized void setMode(UUID playerId, PetMode mode) {
        if (writeLocked) {
            return;
        }
        Objects.requireNonNull(playerId, "playerId");
        getOrCreate(playerId).mode = (mode == null ? PetMode.FOLLOW : mode).name();
    }

    public synchronized void setHideOtherPets(UUID playerId, boolean hide) {
        if (writeLocked) {
            return;
        }
        Objects.requireNonNull(playerId, "playerId");
        getOrCreate(playerId).hideOtherPets = hide;
    }

    public synchronized boolean unlockMilestone(UUID playerId, String milestoneKey) {
        if (writeLocked) {
            return false;
        }
        Objects.requireNonNull(playerId, "playerId");
        if (milestoneKey == null || milestoneKey.isBlank()) {
            return false;
        }
        return getOrCreate(playerId).unlockedMilestones.add(milestoneKey.trim().toLowerCase(Locale.ROOT));
    }

    public synchronized PetUpgradeAudit findMissingAfterUpgrade(AssetRegistrySnapshot snapshot) {
        Set<String> valid = snapshot == null ? Set.of() : snapshot.pets().keySet();
        Set<String> missing = new TreeSet<>();
        int affected = 0;
        for (StoredPetState st : states.values()) {
            boolean hit = false;
            for (String petId : st.ownedPets.keySet()) {
                if (!valid.contains(petId)) {
                    missing.add(petId);
                    hit = true;
                }
            }
            if (hit) {
                affected++;
            }
        }
        return new PetUpgradeAudit(Collections.unmodifiableSet(missing), affected);
    }

    private StoredPetState getOrCreate(UUID playerId) {
        return states.computeIfAbsent(playerId.toString(), k -> new StoredPetState());
    }

    private static String normalizeId(String id) {
        Objects.requireNonNull(id, "id");
        String norm = id.trim().toLowerCase(Locale.ROOT);
        if (norm.isEmpty()) {
            throw new IllegalArgumentException("Pet ID cannot be empty");
        }
        return norm;
    }
}
