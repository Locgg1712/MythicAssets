package dev.mythicassets.core.zip;

import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BuildManifest;
import dev.mythicassets.core.model.ValidationIssue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Integrity-verified LRU build cache keyed by SHA-256 fingerprint of source packs,
 * imports, target pack format range, zip safety limits, and tool version.
 * Stores warnings so cache hits match clean builds while callers re-stamp {@code buildId} (V3-07).
 */
public final class PackBuildCache {

    public static final int DEFAULT_MAX_ENTRIES = 8;
    public static final long DEFAULT_MAX_BYTES = 64L * 1024L * 1024L;

    public record CachedEntry(
        String fingerprint,
        BuildManifest manifest,
        AssetRegistrySnapshot snapshot,
        byte[] zipBytes,
        List<ValidationIssue> warnings
    ) {
        public CachedEntry(String fingerprint, BuildManifest manifest, AssetRegistrySnapshot snapshot, byte[] zipBytes) {
            this(fingerprint, manifest, snapshot, zipBytes, List.of());
        }

        public CachedEntry {
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }
    }

    private final Map<String, CachedEntry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final int maxEntries;
    private final long maxBytes;
    private long totalBytes;
    private long hits;
    private long misses;
    private long evictions;
    private long corruptFallbacks;

    public PackBuildCache() {
        this(DEFAULT_MAX_ENTRIES, DEFAULT_MAX_BYTES);
    }

    public PackBuildCache(int maxEntries, long maxBytes) {
        this.maxEntries = Math.max(1, maxEntries);
        this.maxBytes = Math.max(1L, maxBytes);
    }

    public synchronized long hits() {
        return hits;
    }

    public synchronized long misses() {
        return misses;
    }

    public synchronized long evictions() {
        return evictions;
    }

    public synchronized long corruptFallbacks() {
        return corruptFallbacks;
    }

    public synchronized int entryCount() {
        return entries.size();
    }

    public synchronized long totalCachedBytes() {
        return totalBytes;
    }

    public synchronized Optional<CachedEntry> getVerified(String fingerprint) {
        if (fingerprint == null || fingerprint.isBlank()) {
            return Optional.empty();
        }
        CachedEntry entry = entries.get(fingerprint);
        if (entry == null) {
            misses++;
            return Optional.empty();
        }
        String actualSha = sha256Hex(entry.zipBytes());
        if (entry.manifest() == null || entry.zipBytes() == null || !actualSha.equals(entry.manifest().zipSha256())) {
            CachedEntry removed = entries.remove(fingerprint);
            if (removed != null && removed.zipBytes() != null) {
                totalBytes -= removed.zipBytes().length;
            }
            corruptFallbacks++;
            misses++;
            return Optional.empty();
        }
        hits++;
        return Optional.of(entry);
    }

    public void put(String fingerprint, BuildManifest manifest, AssetRegistrySnapshot snapshot, byte[] zipBytes) {
        put(fingerprint, manifest, snapshot, zipBytes, List.of());
    }

    public synchronized void put(
        String fingerprint,
        BuildManifest manifest,
        AssetRegistrySnapshot snapshot,
        byte[] zipBytes,
        List<ValidationIssue> warnings
    ) {
        if (fingerprint == null || manifest == null || snapshot == null || zipBytes == null) {
            return;
        }
        if (zipBytes.length > maxBytes) {
            return;
        }
        CachedEntry prev = entries.remove(fingerprint);
        if (prev != null && prev.zipBytes() != null) {
            totalBytes -= prev.zipBytes().length;
        }
        byte[] copy = zipBytes.clone();
        entries.put(fingerprint, new CachedEntry(fingerprint, manifest, snapshot, copy, warnings));
        totalBytes += copy.length;
        evictIfNeeded();
    }

    public synchronized void invalidate(String fingerprint) {
        if (fingerprint != null) {
            CachedEntry removed = entries.remove(fingerprint);
            if (removed != null && removed.zipBytes() != null) {
                totalBytes -= removed.zipBytes().length;
            }
        }
    }

    public synchronized void clear() {
        entries.clear();
        totalBytes = 0L;
    }

    public synchronized String formatSummary() {
        return "entries=" + entries.size() + "/" + maxEntries
            + " bytes=" + totalBytes + "/" + maxBytes
            + " hits=" + hits + " misses=" + misses
            + " evictions=" + evictions + " corrupt=" + corruptFallbacks;
    }

    private void evictIfNeeded() {
        Iterator<Map.Entry<String, CachedEntry>> it = entries.entrySet().iterator();
        while ((entries.size() > maxEntries || totalBytes > maxBytes) && it.hasNext()) {
            Map.Entry<String, CachedEntry> oldest = it.next();
            if (oldest.getValue() != null && oldest.getValue().zipBytes() != null) {
                totalBytes -= oldest.getValue().zipBytes().length;
            }
            it.remove();
            evictions++;
        }
    }

    public static String computeFingerprint(
        Path packsDir,
        Path importsDir,
        PackFormatConfig formatConfig,
        String toolVersion
    ) throws IOException {
        return computeFingerprint(packsDir, importsDir, formatConfig, ZipSafetyLimits.DEFAULT, toolVersion);
    }

    public static String computeFingerprint(
        Path packsDir,
        Path importsDir,
        PackFormatConfig formatConfig,
        ZipSafetyLimits zipLimits,
        String toolVersion
    ) throws IOException {
        MessageDigest md = sha256();
        updateString(md, "tool=" + (toolVersion == null ? "" : toolVersion));
        PackFormatConfig cfg = formatConfig == null ? PackFormatConfig.UNVERIFIED : formatConfig;
        updateString(md, "fmt=" + cfg.targetClientVersion() + ":" + cfg.minFormat() + ":" + cfg.maxFormat());
        ZipSafetyLimits lim = zipLimits == null ? ZipSafetyLimits.DEFAULT : zipLimits;
        updateString(md, "limits=" + lim.maxFiles() + ":" + lim.maxTotalUncompressedBytes() + ":" + lim.maxSingleFileBytes() + ":" + lim.maxCompressionRatio());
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
