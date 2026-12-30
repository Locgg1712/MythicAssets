package dev.mythicassets.core.compat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.mythicassets.core.boss.RewardLedger;
import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.stats.PlayerStatsStore;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Dry-run and idempotent atomic migration helper for MythicAssets player data stores.
 * Uses a sidecar {@code format-meta.json} so existing Gson {@code Map<UUID, ...>} and
 * {@code List<RewardClaim>} store files remain 100% readable by legacy code paths.
 */
public final class DataMigrationDryRunner {

    public static final String META_FILE = "format-meta.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final List<String> STORE_FILES = List.of(
        "wardrobe.json", "pets.json", "mounts.json", "player-stats.json", "boss-rewards.json"
    );

    public record StoreMeta(int formatVersion, String pluginVersion, int recordCount, String sha256) {
    }

    public record FormatMetaFile(int formatVersion, String pluginVersion, Map<String, StoreMeta> stores) {
    }

    public record MigrationPlanReport(
        boolean applied,
        boolean blockedTooNew,
        int detectedVersion,
        int targetVersion,
        Map<String, Integer> recordCounts,
        List<String> filesToCreate,
        List<String> filesToBackup,
        List<String> cleanedTempFiles,
        List<String> errors,
        String message
    ) {
    }

    private DataMigrationDryRunner() {
    }

    public static MigrationPlanReport dryRun(Path dataDir) throws IOException {
        return execute(dataDir, false);
    }

    public static MigrationPlanReport apply(Path dataDir) throws IOException {
        return execute(dataDir, true);
    }

    private static MigrationPlanReport execute(Path dataDir, boolean apply) throws IOException {
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<String> toCreate = new ArrayList<>();
        List<String> toBackup = new ArrayList<>();
        List<String> cleanedTemps = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        if (dataDir == null || !Files.isDirectory(dataDir)) {
            return new MigrationPlanReport(false, false, 1, FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
                counts, toCreate, toBackup, cleanedTemps, errors, "Thư mục data chưa tồn tại.");
        }

        int detectedVersion = 1;
        Path metaPath = dataDir.resolve(META_FILE);
        if (Files.isRegularFile(metaPath)) {
            FormatMetaFile existing = GSON.fromJson(Files.readString(metaPath, StandardCharsets.UTF_8), FormatMetaFile.class);
            if (existing != null) {
                detectedVersion = existing.formatVersion();
            }
        }
        var decision = FormatCompatibilityMatrix.evaluateDataVersion(detectedVersion);
        if (!decision.canWrite()) {
            return new MigrationPlanReport(false, decision.mode() == FormatCompatibilityMatrix.AccessMode.REFUSE_WRITE_TOO_NEW,
                detectedVersion, FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
                counts, toCreate, toBackup, cleanedTemps, List.of(decision.message()), decision.message());
        }

        try (Stream<Path> s = Files.list(dataDir)) {
            for (Path p : s.toList()) {
                String name = p.getFileName().toString();
                if (name.endsWith(".tmp")) {
                    cleanedTemps.add(name);
                    if (apply) {
                        Files.deleteIfExists(p);
                    }
                }
            }
        }

        Map<String, StoreMeta> storeMetas = new LinkedHashMap<>();
        for (String storeName : STORE_FILES) {
            Path file = dataDir.resolve(storeName);
            if (!Files.isRegularFile(file)) {
                continue;
            }
            try {
                int recordCount = loadAndCountRecords(storeName, file);
                counts.put(storeName, recordCount);
                String sha = sha256Hex(Files.readAllBytes(file));
                storeMetas.put(storeName, new StoreMeta(
                    FormatCompatibilityMatrix.DATA_FORMAT_VERSION, FormatCompatibilityMatrix.PLUGIN_VERSION, recordCount, sha
                ));
                if (decision.needsUpgrade()) {
                    toBackup.add(storeName + ".bak");
                }
            } catch (Exception ex) {
                errors.add(storeName + ": " + ex.getMessage());
            }
        }

        if (!Files.isRegularFile(metaPath) || decision.needsUpgrade()) {
            toCreate.add(META_FILE);
        }
        if (!apply || !errors.isEmpty()) {
            String msg = errors.isEmpty() ? "Dry-run hoàn tất: " + counts : "Phát hiện lỗi đọc dữ liệu: " + errors;
            return new MigrationPlanReport(false, false, detectedVersion, FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
                counts, toCreate, toBackup, cleanedTemps, errors, msg);
        }

        for (String storeName : counts.keySet()) {
            Path file = dataDir.resolve(storeName);
            Path bak = dataDir.resolve(storeName + ".bak");
            if (decision.needsUpgrade() && !Files.exists(bak)) {
                Files.copy(file, bak, StandardCopyOption.COPY_ATTRIBUTES);
            }
        }

        FormatMetaFile updated = new FormatMetaFile(
            FormatCompatibilityMatrix.DATA_FORMAT_VERSION, FormatCompatibilityMatrix.PLUGIN_VERSION, storeMetas
        );
        writeAtomic(metaPath, GSON.toJson(updated));
        return new MigrationPlanReport(true, false, detectedVersion, FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
            counts, toCreate, toBackup, cleanedTemps, errors,
            "Đã chuẩn hóa dữ liệu lên format v" + FormatCompatibilityMatrix.DATA_FORMAT_VERSION + " (" + counts.size() + " kho).");
    }

    private static int loadAndCountRecords(String storeName, Path file) throws IOException {
        switch (storeName) {
            case "wardrobe.json" -> new PlayerWardrobeStore(file).load();
            case "pets.json" -> new PetCollectionStore(file).load();
            case "mounts.json" -> new MountOwnershipStore(file).load();
            case "player-stats.json" -> new PlayerStatsStore(file).load();
            case "boss-rewards.json" -> new RewardLedger(file).load();
            default -> {
                return 0;
            }
        }
        String raw = Files.readString(file, StandardCharsets.UTF_8).trim();
        if (raw.isEmpty()) {
            return 0;
        }
        com.google.gson.JsonElement el = com.google.gson.JsonParser.parseString(raw);
        if (el.isJsonObject()) {
            return el.getAsJsonObject().size();
        }
        return el.isJsonArray() ? el.getAsJsonArray().size() : 0;
    }

    private static void writeAtomic(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
