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

    @Test
    void benchmarksUniqueModelsAndTexturesVsSharedTexture(@TempDir Path tempDir) throws IOException {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );

        System.out.println("=== Unique Models+Textures vs Shared Texture (median of 3 runs) ===");
        System.out.printf("%-10s | %-8s | %-11s | %-13s | %-12s | %-9s | %-12s%n",
            "Mode", "Items", "Clean (ms)", "Rebuild (ms)", "ZIP (bytes)", "Entries", "Heap Δ (MB)");

        for (int count : new int[] {100, 500, 1000}) {
            runModeBenchmark(builder, tempDir.resolve("shared-" + count), "shared", count, false);
            runModeBenchmark(builder, tempDir.resolve("unique-" + count), "unique", count, true);
        }
    }

    private static void runModeBenchmark(
        DeterministicPackBuilder builder, Path root, String mode, int count, boolean uniqueAssets
    ) throws IOException {
        Path packs = root.resolve("packs");
        Path imports = root.resolve("imports");
        Path pack = packs.resolve(uniqueAssets ? "benchu" : "benchs");
        Files.createDirectories(pack.resolve("textures/item"));
        if (uniqueAssets) {
            Files.createDirectories(pack.resolve("models/item"));
        }

        String ns = uniqueAssets ? "benchu" : "benchs";
        StringBuilder yml = new StringBuilder("schema: 1\nnamespace: ").append(ns).append("\nitems:\n");
        Path firstPng;
        if (uniqueAssets) {
            firstPng = pack.resolve("textures/item/tex_0.png");
            for (int i = 0; i < count; i++) {
                byte[] uniquePng = new byte[PNG.length + 4];
                System.arraycopy(PNG, 0, uniquePng, 0, PNG.length);
                uniquePng[PNG.length] = (byte) ((i >> 24) & 0xFF);
                uniquePng[PNG.length + 1] = (byte) ((i >> 16) & 0xFF);
                uniquePng[PNG.length + 2] = (byte) ((i >> 8) & 0xFF);
                uniquePng[PNG.length + 3] = (byte) (i & 0xFF);
                Files.write(pack.resolve("textures/item/tex_" + i + ".png"), uniquePng);
                Files.writeString(
                    pack.resolve("models/item/model_" + i + ".json"),
                    "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"" + ns + ":item/tex_" + i + "\"}}"
                );
                yml.append("  u_").append(i).append(":\n")
                    .append("    material: PAPER\n")
                    .append("    model: ").append(ns).append(":item/model_").append(i).append("\n");
            }
        } else {
            firstPng = pack.resolve("textures/item/shared.png");
            Files.write(firstPng, PNG);
            for (int i = 0; i < count; i++) {
                yml.append("  s_").append(i).append(":\n")
                    .append("    material: PAPER\n")
                    .append("    texture: item/shared\n");
            }
        }
        Files.writeString(pack.resolve("pack.yml"), yml.toString());

        long[] cleanTimes = new long[3];
        long[] rebuildTimes = new long[3];
        long heapBefore = usedHeapBytes();
        long peakDelta = 0L;
        DeterministicPackBuilder.BuildResult last = null;

        for (int run = 0; run < 3; run++) {
            long t0 = System.nanoTime();
            DeterministicPackBuilder.BuildResult r1 = builder.build(packs, imports, "b-" + mode + "-" + count + "-" + run);
            cleanTimes[run] = (System.nanoTime() - t0) / 1_000_000L;
            assertTrue(r1.success(), () -> r1.validation().formatReport());
            assertEquals(count, r1.snapshot().items().size());
            peakDelta = Math.max(peakDelta, Math.max(0L, usedHeapBytes() - heapBefore));

            byte[] mod = Files.readAllBytes(firstPng);
            mod[mod.length - 1] = (byte) (mod[mod.length - 1] ^ 0x5A);
            Files.write(firstPng, mod);

            long t1 = System.nanoTime();
            DeterministicPackBuilder.BuildResult r2 = builder.build(packs, imports, "b-" + mode + "-" + count + "-r" + run);
            rebuildTimes[run] = (System.nanoTime() - t1) / 1_000_000L;
            assertTrue(r2.success(), () -> r2.validation().formatReport());
            peakDelta = Math.max(peakDelta, Math.max(0L, usedHeapBytes() - heapBefore));
            last = r2;
        }

        java.util.Arrays.sort(cleanTimes);
        java.util.Arrays.sort(rebuildTimes);
        System.out.printf("%-10s | %-8d | %-11d | %-13d | %-12d | %-9d | %-12.2f%n",
            mode, count, cleanTimes[1], rebuildTimes[1],
            last.manifest().zipSizeBytes(), last.manifest().entryCount(),
            peakDelta / (1024.0 * 1024.0));
    }

    private static long usedHeapBytes() {
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }
}
