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
import java.util.concurrent.locks.ReentrantLock;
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
    private final ReentrantLock buildLock = new ReentrantLock();

    public BuildStore(Path buildsDir) {
        this.buildsDir = buildsDir;
    }

    public Path buildsDir() {
        return buildsDir;
    }

    public boolean tryLockBuild() {
        return buildLock.tryLock();
    }

    public void unlockBuild() {
        if (buildLock.isHeldByCurrentThread()) {
            buildLock.unlock();
        }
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
        CurrentPointer current = readPointer().orElse(null);
        if (current == null || current.history().isEmpty()) {
            return Optional.empty();
        }
        List<String> remaining = new ArrayList<>(current.history());
        while (!remaining.isEmpty()) {
            String candidateId = remaining.remove(remaining.size() - 1);
            Optional<StoredBuild> loaded = loadBuild(candidateId);
            if (loaded.isPresent()) {
                writePointer(new CurrentPointer(candidateId, remaining));
                return loaded;
            }
        }
        return Optional.empty();
    }

    public Optional<StoredBuild> loadActive() {
        Optional<CurrentPointer> ptr = readPointer();
        if (ptr.isEmpty() || ptr.get().activeBuildId() == null) {
            return Optional.empty();
        }
        Optional<StoredBuild> active = loadBuild(ptr.get().activeBuildId());
        if (active.isPresent()) {
            return active;
        }
        // Fallback to latest valid build in history if active pointer target is corrupted
        List<String> history = ptr.get().history();
        for (int i = history.size() - 1; i >= 0; i--) {
            Optional<StoredBuild> fallback = loadBuild(history.get(i));
            if (fallback.isPresent()) {
                return fallback;
            }
        }
        return Optional.empty();
    }

    public Optional<StoredBuild> loadBuild(String buildId) {
        if (buildId == null || buildId.isBlank() || buildId.contains("/") || buildId.contains("\\") || buildId.contains("..")) {
            return Optional.empty();
        }
        Path dir = buildsDir.resolve(buildId);
        Path zipPath = dir.resolve("pack.zip");
        Path manifestPath = dir.resolve("manifest.json");
        Path registryPath = dir.resolve("registry.json");
        if (!Files.isRegularFile(zipPath) || !Files.isRegularFile(manifestPath) || !Files.isRegularFile(registryPath)) {
            return Optional.empty();
        }
        try {
            BuildManifest manifest = GSON.fromJson(Files.readString(manifestPath, StandardCharsets.UTF_8), BuildManifest.class);
            if (manifest == null || manifest.zipSha256() == null) {
                return Optional.empty();
            }
            byte[] zipBytes = Files.readAllBytes(zipPath);
            String actualSha256 = DeterministicPackBuilder.digestHex("SHA-256", zipBytes);
            if (!manifest.zipSha256().equalsIgnoreCase(actualSha256)) {
                return Optional.empty();
            }
            AssetRegistrySnapshot snapshot = AssetRegistrySnapshot.fromJson(
                Files.readString(registryPath, StandardCharsets.UTF_8)
            );
            return Optional.of(new StoredBuild(buildId, dir, zipPath, manifest, snapshot));
        } catch (Exception ex) {
            return Optional.empty();
        }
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
