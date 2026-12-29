package dev.mythicassets.core;

import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.zip.SafeZipReader;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class C06_ZipSecurityContractTest {

    @Test
    void rejectsPathTraversalAndAbsolutePaths(@TempDir Path tempDir) throws IOException {
        Path badZip = tempDir.resolve("evil.zip");
        try (OutputStream os = Files.newOutputStream(badZip); ZipOutputStream zos = new ZipOutputStream(os)) {
            zos.putNextEntry(new ZipEntry("../escape.txt"));
            zos.write("boom".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("/abs/path.txt"));
            zos.write("boom".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        SafeZipReader.ZipReadResult res = SafeZipReader.read(badZip, ZipSafetyLimits.DEFAULT);
        assertFalse(res.isOk());
        assertTrue(res.issues().stream().allMatch(i -> i.code().equals(ErrorCodes.E_ZIP_UNSAFE)));
        assertTrue(res.issues().size() >= 2);
    }

    @Test
    void rejectsZipExceedingUncompressedByteLimit(@TempDir Path tempDir) throws IOException {
        Path bombZip = tempDir.resolve("bomb.zip");
        try (OutputStream os = Files.newOutputStream(bombZip); ZipOutputStream zos = new ZipOutputStream(os)) {
            zos.putNextEntry(new ZipEntry("assets/demo/big.bin"));
            zos.write(new byte[20_000]);
            zos.closeEntry();
        }

        ZipSafetyLimits tight = new ZipSafetyLimits(10, 4096, 4096, 1000.0);
        SafeZipReader.ZipReadResult res = SafeZipReader.read(bombZip, tight);
        assertFalse(res.isOk());
        assertTrue(res.issues().stream().anyMatch(i -> i.code().equals(ErrorCodes.E_ZIP_UNSAFE)));
    }

    @Test
    void rejectsUnsupportedPackMcmetaOverlays(@TempDir Path tempDir) throws IOException {
        Path overlayZip = tempDir.resolve("overlay.zip");
        try (OutputStream os = Files.newOutputStream(overlayZip); ZipOutputStream zos = new ZipOutputStream(os)) {
            zos.putNextEntry(new ZipEntry("pack.mcmeta"));
            zos.write("{\"pack\":{\"pack_format\":46,\"description\":\"x\"},\"overlays\":{\"entries\":[]}}".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        SafeZipReader.ZipReadResult res = SafeZipReader.read(overlayZip, ZipSafetyLimits.DEFAULT);
        assertFalse(res.isOk());
        assertTrue(res.issues().stream().anyMatch(i -> i.code().equals(ErrorCodes.E_OVERLAY_UNSUPPORTED)));
    }
}
