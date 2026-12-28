package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildPerformanceBenchmarkTest {

    private static final byte[] PNG = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4};

    @Test
    void benchmarks100And1000And5000Items(@TempDir Path tempDir) throws IOException {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );

        System.out.println("=== MythicAssets Offline Build Benchmark ===");
        System.out.printf("%-8s | %-12s | %-12s | %-12s | %-10s%n", "Items", "Clean (ms)", "Rebuild (ms)", "ZIP (bytes)", "Entries");
        for (int count : new int[] {100, 1000, 5000}) {
            Path packs = tempDir.resolve("bench-" + count + "/packs");
            Path imports = tempDir.resolve("bench-" + count + "/imports");
            Path pack = packs.resolve("bench");
            Files.createDirectories(pack.resolve("textures/item"));
            Path sharedPng = pack.resolve("textures/item/shared.png");
            Files.write(sharedPng, PNG);

            StringBuilder yml = new StringBuilder("schema: 1\nnamespace: bench\nitems:\n");
            for (int i = 0; i < count; i++) {
                yml.append("  item_").append(i).append(":\n")
                    .append("    material: PAPER\n")
                    .append("    texture: item/shared\n");
            }
            Files.writeString(pack.resolve("pack.yml"), yml.toString());

            long t0 = System.nanoTime();
            DeterministicPackBuilder.BuildResult r1 = builder.build(packs, imports, "b-" + count);
            long cleanMs = (System.nanoTime() - t0) / 1_000_000L;
            assertTrue(r1.success(), () -> r1.validation().formatReport());
            assertEquals(count, r1.snapshot().items().size());

            // Single PNG edit rebuild
            byte[] modified = PNG.clone();
            modified[modified.length - 1] = 9;
            Files.write(sharedPng, modified);

            long t1 = System.nanoTime();
            DeterministicPackBuilder.BuildResult r2 = builder.build(packs, imports, "b-" + count + "-r");
            long rebuildMs = (System.nanoTime() - t1) / 1_000_000L;
            assertTrue(r2.success(), () -> r2.validation().formatReport());

            System.out.printf("%-8d | %-12d | %-12d | %-12d | %-10d%n",
                count, cleanMs, rebuildMs, r2.manifest().zipSizeBytes(), r2.manifest().entryCount());
        }
    }
}
