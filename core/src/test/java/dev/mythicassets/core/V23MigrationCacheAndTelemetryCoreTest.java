package dev.mythicassets.core;

import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.migration.ItemsAdderIdMapper;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.perf.TickMetricsTracker;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.PackBuildCache;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for v2.3: M31 (dictionary + lang overwrite conflicts), M32 (alias validation),
 * M33 (incremental pack build cache + size breakdown), and L31-L35 telemetry buckets.
 */
@Tag("contract")
class V23MigrationCacheAndTelemetryCoreTest {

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

    @Test
    void m31LocaleDictionaryExtractedAndLangOverwriteConflictReported(@TempDir Path tmp) throws IOException {
        Path ia = tmp.resolve("ItemsAdder");
        Path cfg = ia.resolve("contents/langdemo/configs");
        Path tex = ia.resolve("contents/langdemo/resourcepack/assets/langdemo/textures/item");
        Files.createDirectories(cfg);
        Files.createDirectories(tex);
        Files.write(tex.resolve("gem.png"), PNG_A);

        Files.writeString(cfg.resolve("a.yml"), """
            info:
              namespace: langdemo
            dictionary:
              en_us:
                greeting: "Hello {0}!"
              vi_vn:
                greeting: "Xin chào {0}!"
            minecraft_lang_overwrite:
              en_us:
                "item.minecraft.apple": "Magic Apple A"
            items:
              gem:
                resource:
                  material: DIAMOND
                  generate: true
                  textures: [item/gem.png]
            """);
        Files.writeString(cfg.resolve("b.yml"), """
            info:
              namespace: langdemo
            minecraft_lang_overwrite:
              en_us:
                "item.minecraft.apple": "Magic Apple B"
            """);

        Path packs = tmp.resolve("packs");
        var report = ItemsAdderImporter.apply(ia, packs, ItemsAdderImporter.ImportOptions.DEFAULT);
        assertTrue(report.applied());
        assertEquals(2, report.convertedCounts().get("dictionary"));
        assertTrue(Files.isRegularFile(packs.resolve("langdemo/translations/en_us.yml")));
        assertTrue(Files.isRegularFile(packs.resolve("langdemo/translations/vi_vn.yml")));
        assertTrue(Files.readString(packs.resolve("langdemo/translations/vi_vn.yml")).contains("Xin chào {0}!"));
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("minecraft_lang_overwrite") && w.contains("item.minecraft.apple")));
    }

    @Test
    void m32AliasValidationDetectsSelfCycleAndDuplicateTargets() {
        assertTrue(ItemsAdderIdMapper.validateAliases(Map.of()).isEmpty());
        assertTrue(ItemsAdderIdMapper.validateAliases(Map.of("old:a", "new:a", "old:b", "new:b")).isEmpty());

        var self = new ItemsAdderIdMapper(AssetRegistrySnapshot.empty(), Map.of("ns:x", "ns:x"));
        assertTrue(self.validateAliases().stream().anyMatch(s -> s.contains("Self-alias")));

        var cycle = ItemsAdderIdMapper.validateAliases(Map.of("a:1", "b:1", "b:1", "a:1"));
        assertTrue(cycle.stream().anyMatch(s -> s.contains("Cyclic alias")));

        var dup = ItemsAdderIdMapper.validateAliases(Map.of("old:one", "new:target", "old:two", "new:target"));
        assertTrue(dup.stream().anyMatch(s -> s.contains("Duplicate alias target")));
    }

    @Test
    void m33IncrementalCacheInvalidationCorruptFallbackAndSizeReport(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path ns = packs.resolve("demo");
        Path tex = ns.resolve("textures/item");
        Files.createDirectories(tex);
        Path png = tex.resolve("blade.png");
        Files.write(png, PNG_A);
        Path yml = ns.resolve("pack.yml");
        Files.writeString(yml, """
            schema: 1
            namespace: demo
            items:
              blade:
                material: IRON_SWORD
                texture: item/blade
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        PackBuildCache cache = new PackBuildCache();

        // Cold build -> cache miss
        var cold = builder.build(packs, tmp.resolve("imports"), "b-1", cache);
        assertTrue(cold.success());
        assertEquals(0, cache.hits());
        assertEquals(1, cache.misses());

        // Warm build with identical inputs -> cache hit with identical SHA-256
        var warm = builder.build(packs, tmp.resolve("imports"), "b-2", cache);
        assertTrue(warm.success());
        assertEquals(1, cache.hits());
        assertEquals(cold.manifest().zipSha256(), warm.manifest().zipSha256());

        // Corrupt cached bytes -> automatic fallback to clean build
        String fp = PackBuildCache.computeFingerprint(packs, tmp.resolve("imports"), PackFormatConfig.UNVERIFIED, DeterministicPackBuilder.TOOL_VERSION);
        byte[] tampered = warm.zipBytes().clone();
        tampered[0] ^= 0x55;
        cache.put(fp, warm.manifest(), warm.snapshot(), tampered);
        var recovered = builder.build(packs, tmp.resolve("imports"), "b-3", cache);
        assertTrue(recovered.success());
        assertEquals(1, cache.corruptFallbacks());
        assertEquals(cold.manifest().zipSha256(), recovered.manifest().zipSha256());

        // Modify PNG -> cache invalidates and produces new SHA-256
        Files.write(png, PNG_B);
        var changed = builder.build(packs, tmp.resolve("imports"), "b-4", cache);
        assertTrue(changed.success());
        assertFalse(cold.manifest().zipSha256().equals(changed.manifest().zipSha256()));

        // Modify YAML -> cache invalidates
        Files.writeString(yml, Files.readString(yml) + "\n# comment\n");
        var ymlChanged = builder.build(packs, tmp.resolve("imports"), "b-5", cache);
        assertTrue(ymlChanged.success());

        // Delete texture -> build reports missing texture (cache invalidates)
        Files.delete(png);
        var deleted = builder.build(packs, tmp.resolve("imports"), "b-6", cache);
        assertFalse(deleted.success());

        // Size breakdown by namespace and top largest entries
        var sizes = DeterministicPackBuilder.computeSizeReport(Map.of(
            "assets/alpha/textures/big.png", new byte[100],
            "assets/alpha/models/small.json", new byte[20],
            "assets/beta/textures/mid.png", new byte[60],
            "pack.mcmeta", new byte[10]
        ), 2);
        assertEquals(120L, sizes.bytesByNamespace().get("alpha"));
        assertEquals(60L, sizes.bytesByNamespace().get("beta"));
        assertEquals(10L, sizes.bytesByNamespace().get("other"));
        assertEquals(2, sizes.topAssets().size());
        assertEquals("assets/alpha/textures/big.png", sizes.topAssets().get(0).path());
        assertEquals("assets/beta/textures/mid.png", sizes.topAssets().get(1).path());

        cache.invalidate(fp);
        cache.clear();
    }

    @Test
    void l31ToL35SeparateServerMsptAndPerOwnerResourceTracking() {
        TickMetricsTracker tracker = new TickMetricsTracker(32, 3.0, 8.0);
        assertEquals(0.0, tracker.serverAvgMs());
        assertEquals(0.0, tracker.serverP95Ms());

        tracker.recordNanos(1_000_000L);
        tracker.recordServerMsptNanos(10_000_000L);
        tracker.recordServerMsptNanos(20_000_000L);
        assertEquals(1.0, tracker.snapshot().p95Ms(), 0.01);
        assertEquals(15.0, tracker.serverAvgMs(), 0.01);
        assertEquals(20.0, tracker.serverP95Ms(), 0.01);

        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        tracker.setOwnerResourceCount(p1, "entity", 2);
        tracker.setOwnerResourceCount(p2, "entity", 3);
        assertEquals(5, tracker.totalResources("entity"));
        assertEquals(2, tracker.activeOwnerCount());

        tracker.setOwnerResourceCount(p1, "entity", 0);
        assertEquals(3, tracker.totalResources("entity"));
        assertEquals(1, tracker.activeOwnerCount());

        tracker.clearOwner(p2);
        assertEquals(0, tracker.totalResources("entity"));
        assertEquals(0, tracker.activeOwnerCount());

        tracker.reset();
        assertEquals(0.0, tracker.serverAvgMs());
    }
}
