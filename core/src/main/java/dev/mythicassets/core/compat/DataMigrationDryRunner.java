package dev.mythicassets.core.compat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Dry-run, read-only compatibility inspector, and idempotent atomic migration helper for
 * MythicAssets player data stores. Never deletes unrelated {@code *.tmp} files and fails closed
 * when {@code format-meta.json} is corrupt or newer than supported (V3-02, V3-05).
 */
public final class DataMigrationDryRunner {

    public static final String META_FILE = "format-meta.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final List<String> STORE_FILES = List.of(
        "wardrobe.json", "pets.json", "mounts.json", "player-stats.json", "boss-rewards.json"
    );
    private static final Set<String> OWNED_TEMP_FILES = buildOwnedTempNames();

    private static Set<String> buildOwnedTempNames() {
        Set<String> set = new LinkedHashSet<>();
        for (String name : STORE_FILES) {
            set.add(name + ".tmp");
        }
        set.add(META_FILE + ".tmp");
        return Set.copyOf(set);
    }

    public record StoreMeta(int formatVersion, String pluginVersion, int recordCount, String sha256) {
    }

    public record FormatMetaFile(int formatVersion, String pluginVersion, Map<String, StoreMeta> stores) {
    }

    public record BootCompatibilityCheck(
        boolean canWrite,
        boolean blockedTooNew,
        boolean corruptMeta,
        boolean needsUpgrade,
        int detectedVersion,
        String reason
    ) {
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

    /**
     * Read-only compatibility check executed before opening any store for writes on boot/reload.
     * Never writes, moves, or deletes any file on disk.
     */
    public static BootCompatibilityCheck inspectReadOnly(Path dataDir) {
        if (dataDir == null || !Files.isDirectory(dataDir)) {
            return new BootCompatibilityCheck(true, false, false, false,
                FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
                "Cài mới: thư mục dữ liệu chưa tồn tại.");
        }
        Path metaPath = dataDir.resolve(META_FILE);
        if (!Files.isRegularFile(metaPath)) {
            boolean hasAnyLegacyStore = STORE_FILES.stream().anyMatch(name -> Files.isRegularFile(dataDir.resolve(name)));
            if (hasAnyLegacyStore) {
                return new BootCompatibilityCheck(true, false, false, true, 1,
                    "Phát hiện dữ liệu cũ chưa có " + META_FILE + " (có thể nâng cấp sau khi sao lưu).");
            }
            return new BootCompatibilityCheck(true, false, false, false,
                FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
                "Thư mục dữ liệu trống — sẵn sàng khởi tạo định dạng hiện hành.");
        }
        ParsedMeta parsedMeta;
        try {
            parsedMeta = parseAndValidateMeta(metaPath);
        } catch (Exception ex) {
            return new BootCompatibilityCheck(false, false, true, false, -1,
                "Metadata " + META_FILE + " bị hỏng hoặc sai định dạng: " + ex.getMessage()
                    + ". Đã khóa ghi để bảo vệ dữ liệu — hãy kiểm tra hoặc khôi phục từ bản sao lưu.");
        }
        if (parsedMeta.blockedTooNew() || parsedMeta.invalid()) {
            return new BootCompatibilityCheck(false, parsedMeta.blockedTooNew(), parsedMeta.invalid(),
                false, parsedMeta.effectiveVersion(), parsedMeta.detail());
        }
        var decision = FormatCompatibilityMatrix.evaluateDataVersion(parsedMeta.effectiveVersion());
        return new BootCompatibilityCheck(true, false, false, decision.needsUpgrade(),
            parsedMeta.effectiveVersion(), parsedMeta.detail());
    }

    /**
     * Read-only validation of all existing store JSON files before unlocking writes.
     * Missing or blank files are treated as valid empty stores; never mutates disk.
     */
    public static List<String> validateStoresReadOnly(Path dataDir) {
        if (dataDir == null || !Files.isDirectory(dataDir)) {
            return List.of();
        }
        List<String> errors = new ArrayList<>();
        for (String storeName : STORE_FILES) {
            Path file = dataDir.resolve(storeName);
            if (!Files.isRegularFile(file)) {
                continue;
            }
            try {
                loadAndCountRecords(storeName, file);
            } catch (Exception ex) {
                errors.add(storeName + ": " + ex.getMessage());
            }
        }
        return List.copyOf(errors);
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
            ParsedMeta parsedMeta;
            try {
                parsedMeta = parseAndValidateMeta(metaPath);
            } catch (Exception ex) {
                String msg = META_FILE + " bị hỏng hoặc sai định dạng: " + ex.getMessage();
                return new MigrationPlanReport(false, false, -1, FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
                    counts, toCreate, toBackup, cleanedTemps, List.of(msg), msg);
            }
            if (parsedMeta.blockedTooNew() || parsedMeta.invalid()) {
                return new MigrationPlanReport(false, parsedMeta.blockedTooNew(),
                    parsedMeta.effectiveVersion(), FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
                    counts, toCreate, toBackup, cleanedTemps, List.of(parsedMeta.detail()), parsedMeta.detail());
            }
            detectedVersion = parsedMeta.effectiveVersion();
        }
        var decision = FormatCompatibilityMatrix.evaluateDataVersion(detectedVersion);
        if (!decision.canWrite()) {
            return new MigrationPlanReport(false, decision.mode() == FormatCompatibilityMatrix.AccessMode.REFUSE_WRITE_TOO_NEW,
                detectedVersion, FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
                counts, toCreate, toBackup, cleanedTemps, List.of(decision.message()), decision.message());
        }

        // 1. Validate EVERY store file BEFORE touching or deleting ANY file on disk (V3-05)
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

        // 2. Discover strictly OWNED temp files only (never arbitrary *.tmp like unrelated.tmp)
        try (Stream<Path> s = Files.list(dataDir)) {
            for (Path p : s.toList()) {
                String name = p.getFileName().toString();
                if (OWNED_TEMP_FILES.contains(name)) {
                    cleanedTemps.add(name);
                }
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

        // 3. Create legacy .bak AND per-run backup manifest when upgrading
        if (decision.needsUpgrade() && !counts.isEmpty()) {
            String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
                .withZone(ZoneOffset.UTC).format(Instant.now());
            Path runBackupDir = dataDir.resolve(".migration-backups").resolve("run-" + stamp);
            Files.createDirectories(runBackupDir);
            Map<String, StoreMeta> backupManifest = new LinkedHashMap<>();
            for (String storeName : counts.keySet()) {
                Path file = dataDir.resolve(storeName);
                Path bak = dataDir.resolve(storeName + ".bak");
                if (!Files.exists(bak)) {
                    Files.copy(file, bak, StandardCopyOption.COPY_ATTRIBUTES);
                }
                Files.copy(file, runBackupDir.resolve(storeName), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                backupManifest.put(storeName, storeMetas.get(storeName));
            }
            writeAtomic(runBackupDir.resolve("manifest.json"), GSON.toJson(backupManifest));
        }

        // 4. Write new format-meta.json atomically BEFORE cleaning owned temp files
        FormatMetaFile updated = new FormatMetaFile(
            FormatCompatibilityMatrix.DATA_FORMAT_VERSION, FormatCompatibilityMatrix.PLUGIN_VERSION, storeMetas
        );
        writeAtomic(metaPath, GSON.toJson(updated));

        // 5. Only clean owned leftover temp files AFTER transaction committed successfully
        for (String ownedTemp : cleanedTemps) {
            Files.deleteIfExists(dataDir.resolve(ownedTemp));
        }

        return new MigrationPlanReport(true, false, detectedVersion, FormatCompatibilityMatrix.DATA_FORMAT_VERSION,
            counts, toCreate, toBackup, cleanedTemps, errors,
            "Đã chuẩn hóa dữ liệu lên format v" + FormatCompatibilityMatrix.DATA_FORMAT_VERSION + " (" + counts.size() + " kho).");
    }

    private record ParsedMeta(int effectiveVersion, boolean blockedTooNew, boolean invalid, String detail) {
    }

    private static ParsedMeta parseAndValidateMeta(Path metaPath) throws IOException {
        String raw = Files.readString(metaPath, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            throw new IOException("tệp trống");
        }
        JsonElement parsed = JsonParser.parseString(raw);
        if (!parsed.isJsonObject()) {
            throw new IOException("gốc JSON phải là object");
        }
        JsonObject obj = parsed.getAsJsonObject();
        int rootVer = parseStrictInt(obj.get("formatVersion"), "formatVersion");
        var rootDecision = FormatCompatibilityMatrix.evaluateDataVersion(rootVer);

        if (obj.has("stores") && !obj.get("stores").isJsonNull()) {
            if (!obj.get("stores").isJsonObject()) {
                throw new IOException("trường 'stores' phải là JSON object");
            }
            JsonObject stores = obj.getAsJsonObject("stores");
            for (Map.Entry<String, JsonElement> entry : stores.entrySet()) {
                String storeName = entry.getKey();
                JsonElement storeEl = entry.getValue();
                if (!storeEl.isJsonObject()) {
                    throw new IOException("stores." + storeName + " phải là JSON object");
                }
                JsonObject storeObj = storeEl.getAsJsonObject();
                if (storeObj.has("formatVersion") && !storeObj.get("formatVersion").isJsonNull()) {
                    int storeVer = parseStrictInt(storeObj.get("formatVersion"), "stores." + storeName + ".formatVersion");
                    var storeDecision = FormatCompatibilityMatrix.evaluateDataVersion(storeVer);
                    if (storeDecision.mode() == FormatCompatibilityMatrix.AccessMode.REFUSE_WRITE_TOO_NEW) {
                        return new ParsedMeta(storeVer, true, false,
                            "Kho '" + storeName + "' có formatVersion v" + storeVer
                                + " mới hơn plugin (v" + FormatCompatibilityMatrix.DATA_FORMAT_VERSION
                                + "). Đã khóa ghi để bảo vệ dữ liệu.");
                    }
                    if (storeDecision.mode() == FormatCompatibilityMatrix.AccessMode.INVALID) {
                        return new ParsedMeta(storeVer, false, true,
                            "Kho '" + storeName + "' có formatVersion không hợp lệ (" + storeVer + ").");
                    }
                    if (storeVer > rootVer) {
                        return new ParsedMeta(storeVer, false, true,
                            "Metadata mâu thuẫn: kho '" + storeName + "' có formatVersion v" + storeVer
                                + " > formatVersion gốc v" + rootVer + ".");
                    }
                }
            }
        }

        if (!rootDecision.canWrite()) {
            boolean tooNew = rootDecision.mode() == FormatCompatibilityMatrix.AccessMode.REFUSE_WRITE_TOO_NEW;
            return new ParsedMeta(rootVer, tooNew, !tooNew, rootDecision.message());
        }
        return new ParsedMeta(rootVer, false, false, rootDecision.message());
    }

    private static int parseStrictInt(JsonElement el, String fieldName) throws IOException {
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
            throw new IOException("thiếu hoặc sai kiểu trường '" + fieldName + "' (yêu cầu số nguyên)");
        }
        String raw = el.getAsJsonPrimitive().getAsString().trim();
        if (!raw.matches("-?\\d+")) {
            throw new IOException("trường '" + fieldName + "' không phải số nguyên chính xác: " + raw);
        }
        long val;
        try {
            val = Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new IOException("trường '" + fieldName + "' vượt phạm vi số nguyên: " + raw);
        }
        if (val < Integer.MIN_VALUE || val > Integer.MAX_VALUE) {
            throw new IOException("trường '" + fieldName + "' vượt phạm vi int: " + raw);
        }
        return (int) val;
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
        JsonElement el = JsonParser.parseString(raw);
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
