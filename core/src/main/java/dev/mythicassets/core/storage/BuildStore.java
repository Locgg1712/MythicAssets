package dev.mythicassets.core.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BuildManifest;
import dev.mythicassets.core.zip.DeterministicPackBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Atomic, versioned build store managing {@code builds/<buildId>/} and {@code builds/current.json}.
 * Enforces single-flight builds and safe rollback to the last known good build.
 */
public final class BuildStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final DateTimeFormatter BUILD_ID_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC);

    public record CurrentPointer(String activeBuildId, List<String> history) {
        public CurrentPointer {
            history = history == null ? List.of() : List.copyOf(history);
        }
    }

    public record StoredBuild(String buildId, Path dir, Path zipPath, BuildManifest manifest, AssetRegistrySnapshot snapshot) {
    }

    private final Path buildsDir;
    private final java.util.function.Consumer<String> warningSink;
    private final AtomicBoolean buildRunning = new AtomicBoolean(false);
    private volatile List<String> lastLoadDiagnostics = List.of();

    public BuildStore(Path buildsDir) {
        this(buildsDir, msg -> java.util.logging.Logger.getLogger(BuildStore.class.getName()).warning(msg));
    }

    public BuildStore(Path buildsDir, java.util.function.Consumer<String> warningSink) {
        this.buildsDir = buildsDir;
        this.warningSink = warningSink == null ? msg -> {} : warningSink;
    }

    public List<String> lastLoadDiagnostics() {
        return lastLoadDiagnostics;
    }

    public Path buildsDir() {
        return buildsDir;
    }

    public boolean tryLockBuild() {
        return buildRunning.compareAndSet(false, true);
    }

    public void unlockBuild() {
        buildRunning.set(false);
    }

    public String nextBuildId() {
        return "b-" + BUILD_ID_FMT.format(Instant.now());
    }

    public StoredBuild saveStaged(String buildId, DeterministicPackBuilder.BuildResult result) throws IOException {
        if (!result.success() || result.zipBytes() == null || result.manifest() == null || result.snapshot() == null) {
            throw new IllegalArgumentException("Cannot save a failed build result");
        }
        Files.createDirectories(buildsDir);
        Path staging = buildsDir.resolve(".staging-" + buildId);
        Path target = buildsDir.resolve(buildId);
        deleteQuietly(staging);
        Files.createDirectories(staging);

        try {
            Path zipTmp = staging.resolve("pack.zip");
            Files.write(zipTmp, result.zipBytes());
            DeterministicPackBuilder.verifyZipReadable(zipTmp, result.manifest().entryCount());

            Path manifestTmp = staging.resolve("manifest.json");
            Files.writeString(manifestTmp, GSON.toJson(result.manifest()), StandardCharsets.UTF_8);

            Path registryTmp = staging.resolve("registry.json");
            Files.writeString(registryTmp, result.snapshot().toJson(), StandardCharsets.UTF_8);

            // Verify registry round-trip before publishing
            AssetRegistrySnapshot verified = AssetRegistrySnapshot.fromJson(
                Files.readString(registryTmp, StandardCharsets.UTF_8)
            );
            moveAtomic(staging, target);

            return new StoredBuild(
                buildId, target, target.resolve("pack.zip"), result.manifest(), verified
            );
        } catch (IOException | RuntimeException ex) {
            deleteQuietly(staging);
            throw ex;
        }
    }

    public StoredBuild apply(String buildId) throws IOException {
        StoredBuild build = loadBuild(buildId)
            .orElseThrow(() -> new IOException("Không tìm thấy hoặc build bị hỏng: " + buildId));

        CurrentPointer current = readPointer().orElse(new CurrentPointer(null, List.of()));
        List<String> newHistory = new ArrayList<>(current.history());
        if (current.activeBuildId() != null && !current.activeBuildId().equals(buildId)) {
            newHistory.remove(current.activeBuildId());
            newHistory.add(current.activeBuildId());
        }
        writePointer(new CurrentPointer(buildId, newHistory));
        return build;
    }

    public Optional<StoredBuild> rollback() throws IOException {
        List<String> diagnostics = new ArrayList<>();
        CurrentPointer current = readPointer().orElse(null);
        if (current == null || current.history().isEmpty()) {
            this.lastLoadDiagnostics = List.of();
            return Optional.empty();
        }
        List<String> remaining = new ArrayList<>(current.history());
        while (!remaining.isEmpty()) {
            String candidateId = remaining.remove(remaining.size() - 1);
            Optional<StoredBuild> loaded = loadBuildInternal(candidateId, diagnostics);
            if (loaded.isPresent()) {
                writePointer(new CurrentPointer(candidateId, remaining));
                this.lastLoadDiagnostics = List.copyOf(diagnostics);
                return loaded;
            }
        }
        this.lastLoadDiagnostics = List.copyOf(diagnostics);
        return Optional.empty();
    }

    public Optional<StoredBuild> loadActive() {
        List<String> diagnostics = new ArrayList<>();
        Optional<CurrentPointer> ptr = readPointer();
        if (ptr.isEmpty() || ptr.get().activeBuildId() == null) {
            this.lastLoadDiagnostics = List.of();
            return Optional.empty();
        }
        Optional<StoredBuild> active = loadBuildInternal(ptr.get().activeBuildId(), diagnostics);
        if (active.isPresent()) {
            this.lastLoadDiagnostics = List.copyOf(diagnostics);
            return active;
        }
        // Fallback to latest valid build in history if active pointer target is corrupted
        List<String> history = ptr.get().history();
        for (int i = history.size() - 1; i >= 0; i--) {
            String candidate = history.get(i);
            Optional<StoredBuild> fallback = loadBuildInternal(candidate, diagnostics);
            if (fallback.isPresent()) {
                recordDiag(diagnostics, "Đã khôi phục build hợp lệ gần nhất '" + candidate
                    + "' thay cho '" + ptr.get().activeBuildId() + "'.");
                this.lastLoadDiagnostics = List.copyOf(diagnostics);
                return fallback;
            }
        }
        this.lastLoadDiagnostics = List.copyOf(diagnostics);
        return Optional.empty();
    }

    public Optional<StoredBuild> loadBuild(String buildId) {
        List<String> diagnostics = new ArrayList<>();
        Optional<StoredBuild> res = loadBuildInternal(buildId, diagnostics);
        this.lastLoadDiagnostics = List.copyOf(diagnostics);
        return res;
    }

    private Optional<StoredBuild> loadBuildInternal(String buildId, List<String> diagnostics) {
        if (buildId == null || buildId.isBlank() || buildId.contains("/") || buildId.contains("\\") || buildId.contains("..")) {
            recordDiag(diagnostics, "Bỏ qua buildId không hợp lệ: " + buildId);
            return Optional.empty();
        }
        Path dir = buildsDir.resolve(buildId);
        Path zipPath = dir.resolve("pack.zip");
        Path manifestPath = dir.resolve("manifest.json");
        Path registryPath = dir.resolve("registry.json");
        if (!Files.isRegularFile(zipPath) || !Files.isRegularFile(manifestPath) || !Files.isRegularFile(registryPath)) {
            recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': thiếu pack.zip, manifest.json hoặc registry.json.");
            return Optional.empty();
        }
        try {
            BuildManifest manifest = GSON.fromJson(Files.readString(manifestPath, StandardCharsets.UTF_8), BuildManifest.class);
            if (manifest == null || manifest.zipSha256() == null || manifest.buildId() == null) {
                recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': manifest.json không hợp lệ hoặc thiếu trường bắt buộc.");
                return Optional.empty();
            }
            if (!buildId.equals(manifest.buildId())) {
                recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': manifest.buildId ('" + manifest.buildId() + "') không khớp.");
                return Optional.empty();
            }
            byte[] zipBytes = Files.readAllBytes(zipPath);
            String actualSha256 = DeterministicPackBuilder.digestHex("SHA-256", zipBytes);
            if (!manifest.zipSha256().equalsIgnoreCase(actualSha256)) {
                recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': SHA-256 của pack.zip không khớp manifest.");
                return Optional.empty();
            }
            AssetRegistrySnapshot snapshot = AssetRegistrySnapshot.fromJson(
                Files.readString(registryPath, StandardCharsets.UTF_8)
            );
            if (snapshot.manifest() == null) {
                recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': registry.json thiếu manifest.");
                return Optional.empty();
            }
            if (!buildId.equals(snapshot.manifest().buildId())) {
                recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': registry.json thuộc build '" + snapshot.manifest().buildId() + "'.");
                return Optional.empty();
            }
            if (!manifest.zipSha256().equalsIgnoreCase(snapshot.manifest().zipSha256())) {
                recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': SHA-256 trong registry.json không khớp manifest.json.");
                return Optional.empty();
            }
            if (manifest.entryCount() != snapshot.manifest().entryCount()) {
                recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': entryCount trong registry.json không khớp manifest.json.");
                return Optional.empty();
            }
            return Optional.of(new StoredBuild(buildId, dir, zipPath, manifest, snapshot));
        } catch (Exception ex) {
            recordDiag(diagnostics, "Bỏ qua build '" + buildId + "': " + ex.getMessage());
            return Optional.empty();
        }
    }

    private void recordDiag(List<String> diagnostics, String message) {
        diagnostics.add(message);
        warningSink.accept(message);
    }

    public List<String> listBuildIds() {
        if (!Files.isDirectory(buildsDir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(buildsDir)) {
            return stream
                .filter(Files::isDirectory)
                .map(p -> p.getFileName().toString())
                .filter(name -> !name.startsWith(".staging-"))
                .sorted(Comparator.reverseOrder())
                .toList();
        } catch (IOException ex) {
            return List.of();
        }
    }

    public Optional<CurrentPointer> readPointer() {
        Path pointer = buildsDir.resolve("current.json");
        if (!Files.isRegularFile(pointer)) {
            return Optional.empty();
        }
        try {
            CurrentPointer ptr = GSON.fromJson(Files.readString(pointer, StandardCharsets.UTF_8), CurrentPointer.class);
            return Optional.ofNullable(ptr);
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    private void writePointer(CurrentPointer pointer) throws IOException {
        Files.createDirectories(buildsDir);
        Path tmp = buildsDir.resolve(".current.json.tmp");
        Path dest = buildsDir.resolve("current.json");
        Files.writeString(tmp, GSON.toJson(pointer), StandardCharsets.UTF_8);
        moveAtomic(tmp, dest);
    }

    private static void moveAtomic(Path src, Path dest) throws IOException {
        if (Files.exists(dest) && Files.isDirectory(dest) && Files.isDirectory(src)) {
            deleteQuietly(dest);
        }
        try {
            Files.move(src, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(src, dest, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteQuietly(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
