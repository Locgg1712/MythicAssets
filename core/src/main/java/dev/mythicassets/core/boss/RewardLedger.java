package dev.mythicassets.core.boss;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Pure Java persistent JSON ledger guaranteeing idempotent boss reward claims
 * across server restarts and reloads.
 */
public final class RewardLedger {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type LIST_TYPE = new TypeToken<List<RewardClaim>>() {}.getType();

    public record RewardClaim(
        String encounterId,
        String bossId,
        UUID playerId,
        long claimedAtMillis,
        List<String> items,
        List<String> emotes,
        List<String> cosmetics
    ) {
        public RewardClaim {
            Objects.requireNonNull(encounterId, "encounterId");
            Objects.requireNonNull(bossId, "bossId");
            Objects.requireNonNull(playerId, "playerId");
            items = items == null ? List.of() : List.copyOf(items);
            emotes = emotes == null ? List.of() : List.copyOf(emotes);
            cosmetics = cosmetics == null ? List.of() : List.copyOf(cosmetics);
        }
    }

    private final Path file;
    private final Map<String, RewardClaim> claimsByEncounterPlayer = new LinkedHashMap<>();
    private volatile boolean writeLocked = false;
    private volatile String writeLockReason = "";

    public RewardLedger(Path file) {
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
        claimsByEncounterPlayer.clear();
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return;
        }
        List<RewardClaim> parsed = GSON.fromJson(raw, LIST_TYPE);
        if (parsed != null) {
            for (RewardClaim claim : parsed) {
                if (claim != null && claim.encounterId() != null && claim.playerId() != null) {
                    claimsByEncounterPlayer.put(key(claim.encounterId(), claim.playerId()), claim);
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
        Files.writeString(tmp, GSON.toJson(new ArrayList<>(claimsByEncounterPlayer.values())), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    public synchronized boolean hasClaimedEncounter(String encounterId, UUID playerId) {
        if (encounterId == null || playerId == null) {
            return false;
        }
        return claimsByEncounterPlayer.containsKey(key(encounterId, playerId));
    }

    public synchronized boolean hasClaimedBossForever(String bossId, UUID playerId) {
        if (bossId == null || playerId == null) {
            return false;
        }
        for (RewardClaim claim : claimsByEncounterPlayer.values()) {
            if (claim.bossId().equalsIgnoreCase(bossId) && claim.playerId().equals(playerId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Records a reward claim atomically. Returns {@code false} if this player already claimed
     * rewards for the given encounter.
     */
    public synchronized boolean recordClaim(RewardClaim claim) {
        Objects.requireNonNull(claim, "claim");
        if (writeLocked) {
            return false;
        }
        String k = key(claim.encounterId(), claim.playerId());
        if (claimsByEncounterPlayer.containsKey(k)) {
            return false;
        }
        claimsByEncounterPlayer.put(k, claim);
        return true;
    }

    public synchronized List<RewardClaim> listClaimsForBoss(String bossId) {
        if (bossId == null) {
            return List.of();
        }
        List<RewardClaim> out = new ArrayList<>();
        for (RewardClaim claim : claimsByEncounterPlayer.values()) {
            if (claim.bossId().equalsIgnoreCase(bossId)) {
                out.add(claim);
            }
        }
        return Collections.unmodifiableList(out);
    }

    public synchronized List<RewardClaim> listClaimsForPlayer(UUID playerId) {
        if (playerId == null) {
            return List.of();
        }
        List<RewardClaim> out = new ArrayList<>();
        for (RewardClaim claim : claimsByEncounterPlayer.values()) {
            if (claim.playerId().equals(playerId)) {
                out.add(claim);
            }
        }
        return Collections.unmodifiableList(out);
    }

    public synchronized int totalClaims() {
        return claimsByEncounterPlayer.size();
    }

    private static String key(String encounterId, UUID playerId) {
        return encounterId + "|" + playerId;
    }
}
