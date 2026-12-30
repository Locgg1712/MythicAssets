package dev.mythicassets.core.stats;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Pure Java atomic persistent store for player RPG stats and pet bond progression.
 */
public final class PlayerStatsStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, Map<String, Double>>>() {}.getType();
    private static final Pattern VALID_KEY = Pattern.compile("[a-z0-9_.-]+");

    private final Path file;
    private final Map<String, Map<String, Double>> data = new LinkedHashMap<>();
    private volatile boolean writeLocked = false;
    private volatile String writeLockReason = "";

    public PlayerStatsStore(Path file) {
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
        data.clear();
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            return;
        }
        Map<String, Map<String, Double>> parsed = GSON.fromJson(raw, MAP_TYPE);
        if (parsed != null) {
            for (Map.Entry<String, Map<String, Double>> entry : parsed.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                Map<String, Double> clean = new LinkedHashMap<>();
                for (Map.Entry<String, Double> se : entry.getValue().entrySet()) {
                    if (se.getKey() != null && se.getValue() != null && Double.isFinite(se.getValue())) {
                        clean.put(se.getKey().trim().toLowerCase(Locale.ROOT), se.getValue());
                    }
                }
                data.put(entry.getKey(), clean);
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
        Files.writeString(tmp, GSON.toJson(data), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public synchronized double getStat(UUID playerId, String key) {
        if (playerId == null || key == null || key.isBlank()) {
            return 0.0;
        }
        String norm = normalizeKey(key);
        Map<String, Double> stats = data.get(playerId.toString());
        return stats == null ? 0.0 : stats.getOrDefault(norm, 0.0);
    }

    public synchronized void setStat(UUID playerId, String key, double value) {
        if (writeLocked) {
            return;
        }
        if (playerId == null) {
            throw new IllegalArgumentException("playerId must not be null");
        }
        String norm = normalizeKey(key);
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Stat value must be finite: " + value);
        }
        data.computeIfAbsent(playerId.toString(), k -> new LinkedHashMap<>()).put(norm, value);
    }

    public synchronized double incrementStat(UUID playerId, String key, double delta) {
        if (playerId == null) {
            throw new IllegalArgumentException("playerId must not be null");
        }
        String norm = normalizeKey(key);
        if (!Double.isFinite(delta)) {
            throw new IllegalArgumentException("Stat delta must be finite: " + delta);
        }
        if (writeLocked) {
            Map<String, Double> stats = data.get(playerId.toString());
            return stats == null ? 0.0 : stats.getOrDefault(norm, 0.0);
        }
        Map<String, Double> stats = data.computeIfAbsent(playerId.toString(), k -> new LinkedHashMap<>());
        double next = stats.getOrDefault(norm, 0.0) + delta;
        stats.put(norm, next);
        return next;
    }

    public synchronized Map<String, Double> getAllStats(UUID playerId) {
        if (playerId == null) {
            return Map.of();
        }
        Map<String, Double> stats = data.get(playerId.toString());
        return (stats == null || stats.isEmpty())
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(stats));
    }

    public synchronized boolean resetPlayer(UUID playerId) {
        if (writeLocked || playerId == null) {
            return false;
        }
        return data.remove(playerId.toString()) != null;
    }

    public synchronized int trackedPlayerCount() {
        return data.size();
    }

    public static int petBondLevel(double bondPoints) {
        if (!Double.isFinite(bondPoints) || bondPoints <= 0.0) {
            return 0;
        }
        return (int) Math.floor(Math.sqrt(bondPoints / 5.0));
    }

    public static String formatStatValue(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        if (Math.rint(value) == value && Math.abs(value) < 1e12) {
            return String.valueOf((long) value);
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Stat key must not be blank");
        }
        String norm = key.trim().toLowerCase(Locale.ROOT);
        if (!VALID_KEY.matcher(norm).matches()) {
            throw new IllegalArgumentException("Invalid stat key '" + key + "' (expected [a-z0-9_.-]+)");
        }
        return norm;
    }
}
