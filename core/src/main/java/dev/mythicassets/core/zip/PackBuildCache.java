package dev.mythicassets.core.zip;

import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BuildManifest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Deterministic content-hash build cache for {@link DeterministicPackBuilder}.
 * Fingerprints all input files, compiler version, and target format config, and
 * verifies ZIP SHA-256 integrity on every cache hit before reuse.
 */
public final class PackBuildCache {

    public record CachedEntry(
        String fingerprint,
        BuildManifest manifest,
        AssetRegistrySnapshot snapshot,
        byte[] zipBytes
    ) {
    }

    private final Map<String, CachedEntry> entries = new ConcurrentHashMap<>();
    private long hits;
    private long misses;
    private long corruptFallbacks;

    public synchronized long hits() {
        return hits;
    }

    public synchronized long misses() {
        return misses;
    }

    public synchronized long corruptFallbacks() {
        return corruptFallbacks;
    }

    public Optional<CachedEntry> getVerified(String fingerprint) {
        if (fingerprint == null || fingerprint.isBlank()) {
            return Optional.empty();
        }
        CachedEntry entry = entries.get(fingerprint);
        if (entry == null) {
            synchronized (this) {
                misses++;
            }
            return Optional.empty();
        }
        String actualSha = sha256Hex(entry.zipBytes());
        if (entry.manifest() == null || entry.zipBytes() == null || !actualSha.equals(entry.manifest().zipSha256())) {
            entries.remove(fingerprint);
            synchronized (this) {
                corruptFallbacks++;
                misses++;
            }
            return Optional.empty();
        }
        synchronized (this) {
            hits++;
        }
        return Optional.of(entry);
    }

    public void put(String fingerprint, BuildManifest manifest, AssetRegistrySnapshot snapshot, byte[] zipBytes) {
        if (fingerprint == null || manifest == null || snapshot == null || zipBytes == null) {
            return;
        }
        entries.put(fingerprint, new CachedEntry(fingerprint, manifest, snapshot, zipBytes.clone()));
    }

    public void invalidate(String fingerprint) {
        if (fingerprint != null) {
            entries.remove(fingerprint);
        }
    }

    public void clear() {
        entries.clear();
    }

    public static String computeFingerprint(
        Path packsDir,
        Path importsDir,
        PackFormatConfig formatConfig,
        String toolVersion
    ) throws IOException {
        MessageDigest md = sha256();
        updateString(md, "tool=" + (toolVersion == null ? "" : toolVersion));
        PackFormatConfig cfg = formatConfig == null ? PackFormatConfig.UNVERIFIED : formatConfig;
        updateString(md, "fmt=" + cfg.targetClientVersion() + ":" + cfg.minFormat() + ":" + cfg.maxFormat());
        hashDirectory(md, "packs", packsDir);
        hashDirectory(md, "imports", importsDir);
        return HexFormat.of().formatHex(md.digest());
    }

    private static void hashDirectory(MessageDigest md, String label, Path dir) throws IOException {
        updateString(md, "dir=" + label);
        if (dir == null || !Files.isDirectory(dir)) {
            updateString(md, "absent");
            return;
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.filter(Files::isRegularFile).forEach(files::add);
        }
        files.sort(Comparator.comparing(p -> dir.relativize(p).toString().replace('\\', '/')));
        for (Path file : files) {
            String rel = dir.relativize(file).toString().replace('\\', '/');
            updateString(md, "file=" + rel);
            md.update(Files.readAllBytes(file));
        }
    }

    private static void updateString(MessageDigest md, String value) {
        md.update(value.getBytes(StandardCharsets.UTF_8));
        md.update((byte) 0);
    }

    static String sha256Hex(byte[] bytes) {
        if (bytes == null) {
            return "";
        }
        return HexFormat.of().formatHex(sha256().digest(bytes));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
