package dev.mythicassets.core.companion;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Pure Java persistent JSON store for player mount ownership and last confirmed safe position.
 */
public final class MountOwnershipStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, StoredMountState>>() {}.getType();

    public record SafePosition(String worldName, double x, double y, double z, float yaw, float pitch) {
        public SafePosition {
            worldName = (worldName == null || worldName.isBlank()) ? "world" : worldName.trim();
        }
    }

    public record PlayerMountState(Set<String> unlockedMounts, String lastActiveMountId, SafePosition lastSafePosition) {
        public static final PlayerMountState EMPTY = new PlayerMountState(Set.of(), null, null);

        public PlayerMountState {
            unlockedMounts = unlockedMounts == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(unlockedMounts));
            lastActiveMountId = (lastActiveMountId == null || lastActiveMountId.isBlank()) ? null : lastActiveMountId;
        }
    }

    private static final class StoredMountState {
        Set<String> unlockedMounts = new LinkedHashSet<>();
        String lastActiveMountId;
        SafePosition lastSafePosition;
    }

    private final Path file;
    private final Map<String, StoredMountState> states = new LinkedHashMap<>();
    private volatile boolean writeLocked = false;
    private volatile String writeLockReason = "";

    public MountOwnershipStore(Path file) {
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
        Map<String, StoredMountState> parsed = GSON.fromJson(raw, MAP_TYPE);
        if (parsed != null) {
            for (Map.Entry<String, StoredMountState> e : parsed.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    StoredMountState st = e.getValue();
                    if (st.unlockedMounts == null) st.unlockedMounts = new LinkedHashSet<>();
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

    public synchronized PlayerMountState getState(UUID playerId) {
        if (playerId == null) {
            return PlayerMountState.EMPTY;
        }
        StoredMountState st = states.get(playerId.toString());
        if (st == null) {
            return PlayerMountState.EMPTY;
        }
        return new PlayerMountState(st.unlockedMounts, st.lastActiveMountId, st.lastSafePosition);
    }

    public synchronized boolean unlockMount(UUID playerId, String mountId) {
        if (writeLocked) {
            return false;
        }
        Objects.requireNonNull(playerId, "playerId");
        return getOrCreate(playerId).unlockedMounts.add(normalizeId(mountId));
    }

    public synchronized boolean hasMount(UUID playerId, String mountId) {
        if (playerId == null || mountId == null) {
            return false;
        }
        StoredMountState st = states.get(playerId.toString());
        return st != null && st.unlockedMounts.contains(normalizeId(mountId));
    }

    public synchronized void recordLastSafePosition(UUID playerId, SafePosition pos) {
        if (writeLocked) {
            return;
        }
        Objects.requireNonNull(playerId, "playerId");
        if (pos != null) {
            getOrCreate(playerId).lastSafePosition = pos;
        }
    }

    public synchronized void setLastActiveMount(UUID playerId, String mountId) {
        if (writeLocked) {
            return;
        }
        Objects.requireNonNull(playerId, "playerId");
        getOrCreate(playerId).lastActiveMountId = (mountId == null || mountId.isBlank()) ? null : normalizeId(mountId);
    }

    private StoredMountState getOrCreate(UUID playerId) {
        return states.computeIfAbsent(playerId.toString(), k -> new StoredMountState());
    }

    private static String normalizeId(String id) {
        Objects.requireNonNull(id, "id");
        String norm = id.trim().toLowerCase(Locale.ROOT);
        if (norm.isEmpty()) {
            throw new IllegalArgumentException("Mount ID cannot be empty");
        }
        return norm;
    }
}
