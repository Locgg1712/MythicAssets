package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class C04_DeterministicZipContractTest {

    private static final byte[] PNG_A = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1};
    private static final byte[] PNG_B = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 2};

    @Test
    void identicalContentWithDifferentOrderAndTimestampsProducesSameSha256(@TempDir Path tempDir) throws IOException {
        Path root1 = tempDir.resolve("run1/packs");
        Path root2 = tempDir.resolve("run2/packs");

        // Run 1: write alpha then zeta
        writePack(root1.resolve("alpha"), "alpha", PNG_A, Instant.parse("2025-01-01T00:00:00Z"));
        writePack(root1.resolve("zeta"), "zeta", PNG_B, Instant.parse("2025-02-01T00:00:00Z"));

        // Run 2: write zeta then alpha with completely different timestamps
        writePack(root2.resolve("zeta"), "zeta", PNG_B, Instant.parse("2026-06-15T12:30:00Z"));
        writePack(root2.resolve("alpha"), "alpha", PNG_A, Instant.parse("2024-03-20T08:15:00Z"));

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );

        DeterministicPackBuilder.BuildResult r1 = builder.build(root1, tempDir.resolve("run1/imports"), "b-1");
        DeterministicPackBuilder.BuildResult r2 = builder.build(root2, tempDir.resolve("run2/imports"), "b-2");

        assertTrue(r1.success(), () -> r1.validation().formatReport());
        assertTrue(r2.success(), () -> r2.validation().formatReport());
        assertEquals(r1.manifest().zipSha256(), r2.manifest().zipSha256());
        assertEquals(r1.manifest().zipSha1(), r2.manifest().zipSha1());
    }

    private static void writePack(Path dir, String ns, byte[] png, Instant mtime) throws IOException {
        Files.createDirectories(dir.resolve("textures/item"));
        Path pngFile = dir.resolve("textures/item/gem.png");
        Path ymlFile = dir.resolve("pack.yml");
        Files.write(pngFile, png);
        Files.writeString(ymlFile, """
            schema: 1
            namespace: %s
            items:
              gem:
                material: DIAMOND
                texture: item/gem
            """.formatted(ns));
        Files.setLastModifiedTime(pngFile, FileTime.from(mtime));
        Files.setLastModifiedTime(ymlFile, FileTime.from(mtime));
    }
}
