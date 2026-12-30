package dev.mythicassets.core;

import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.PackBuildCache;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v3.1.2 tests: B01 cache benchmark parity (100 and 500 items, restamped buildId,
 * PNG/YAML invalidation, bounded LRU) and persistent DraftLockStore drift detection.
 */
@Tag("contract")
class V312CacheBenchmarkAndDraftCoreTest {

    private static final byte[] PNG_A = new byte[] {
        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4, (byte) 0x89,
        0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41, 0x54,
        0x78, (byte) 0x9C, 0x63, 0x00, 0x01, 0x00, 0x00, 0x05, 0x00, 0x01,
        0x0D, 0x0A, 0x2D, (byte) 0xB4,
        0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
        (byte) 0xAE, 0x42, 0x60, (byte) 0x82
    };

    private static final byte[] PNG_B = new byte[] {
        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4, (byte) 0x89,
        0x00, 0x00, 0x00, 0x0B, 0x49, 0x44, 0x41, 0x54,
        0x78, (byte) 0x9C, 0x63, 0x60, 0x00, 0x02, 0x00, 0x00, 0x06, 0x00, 0x02,
        0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
        (byte) 0xAE, 0x42, 0x60, (byte) 0x82
    };

    private static Path generatePack(Path packsDir, String ns, int itemCount) throws IOException {
        Path nsDir = packsDir.resolve(ns);
        Path texDir = nsDir.resolve("textures/item");
        Files.createDirectories(texDir);
        Files.write(texDir.resolve("shared.png"), PNG_A);
        StringBuilder yml = new StringBuilder("schema: 1\nnamespace: ").append(ns).append("\nitems:\n");
        for (int i = 0; i < itemCount; i++) {
            yml.append("  item_").append(i).append(":\n")
                .append("    material: PAPER\n")
                .append("    texture: item/shared\n");
        }
        Files.writeString(nsDir.resolve("pack.yml"), yml.toString());
        return nsDir;
    }

    @Test
    void b01CacheBenchmarkParityRestampInvalidationFor100And500Items(@TempDir Path tmp) throws IOException {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        PackBuildCache cache = new PackBuildCache(2, 32L * 1024L * 1024L);

        for (int count : new int[]{100, 500}) {
            Path packs = tmp.resolve("packs-" + count);
            Path imports = tmp.resolve("imports-" + count);
            Path nsDir = generatePack(packs, "bench_" + count, count);

            var cold = builder.build(packs, imports, "b-" + count + "-cold", cache);
            assertTrue(cold.success());
            assertEquals(count, cold.snapshot().items().size());

            var warm = builder.build(packs, imports, "b-" + count + "-warm", cache);
            assertTrue(warm.success());
            assertEquals("b-" + count + "-warm", warm.manifest().buildId());
            assertEquals("b-" + count + "-warm", warm.snapshot().manifest().buildId());
            assertEquals(cold.manifest().zipSha256(), warm.manifest().zipSha256());

            // Modifying shared PNG must invalidate cache and match clean build
            Files.write(nsDir.resolve("textures/item/shared.png"), PNG_B);
            var afterPng = builder.build(packs, imports, "b-" + count + "-png", cache);
            var cleanPng = builder.build(packs, imports, "b-" + count + "-png-clean");
            assertTrue(afterPng.success());
            assertNotEquals(cold.manifest().zipSha256(), afterPng.manifest().zipSha256());
            assertEquals(cleanPng.manifest().zipSha256(), afterPng.manifest().zipSha256());

            // Modifying YAML comment invalidates cache key cleanly
            Files.writeString(nsDir.resolve("pack.yml"), Files.readString(nsDir.resolve("pack.yml")) + "\n# touch\n");
            var afterYaml = builder.build(packs, imports, "b-" + count + "-yaml", cache);
            assertTrue(afterYaml.success());
            assertEquals("b-" + count + "-yaml", afterYaml.manifest().buildId());
        }
        assertTrue(cache.hits() >= 2);
        assertTrue(cache.evictions() >= 1);
    }

    @Test
    void persistentDraftLockReloadAndExternalEditDriftDetection(@TempDir Path tmp) throws IOException {
        Path lockFile = tmp.resolve("draft-locks.json");
        AtomicLong clock = new AtomicLong(10_000L);

        DraftLockStore storeA = new DraftLockStore(lockFile, clock::get);
        var saved = storeA.saveDraft("season_ice", "Alice", 0L, "schema: 1\nnamespace: shadow\n");
        assertTrue(saved.saved());
        assertEquals(1L, saved.current().revision());
        storeA.save();

        // Simulate restart with fresh DraftLockStore instance
        DraftLockStore storeB = new DraftLockStore(lockFile, clock::get);
        storeB.load();
        assertTrue(storeB.getDraft("season_ice").isPresent());
        assertEquals(1L, storeB.getDraft("season_ice").orElseThrow().revision());
        assertTrue(storeB.verifyContentSha("season_ice", "schema: 1\nnamespace: shadow\n"));
        assertFalse(storeB.verifyContentSha("season_ice", "schema: 1\nnamespace: edited_externally\n"));

        // Stale revision write rejected after restart
        var stale = storeB.saveDraft("season_ice", "Bob", 0L, "overwrite");
        assertTrue(stale.conflict());
        assertFalse(stale.saved());
    }
}
