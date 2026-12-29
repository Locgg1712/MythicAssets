package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class C05_PackMergeConflictContractTest {

    @Test
    void deduplicatesIdenticalFilesAndDetectsContentAndCaseConflicts(@TempDir Path tempDir) throws IOException {
        Path packs = tempDir.resolve("packs");
        Path imports = tempDir.resolve("imports");
        Files.createDirectories(packs);
        Files.createDirectories(imports);

        byte[] sameTex = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 1, 2, 3};
        byte[] diffTex = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 9, 9, 9};

        // Identical files across two ZIPs -> OK
        Files.write(imports.resolve("a.zip"), DeterministicPackBuilder.writeDeterministicZip(Map.of(
            "assets/bm/textures/entity/knight.png", sameTex
        )));
        Files.write(imports.resolve("b.zip"), DeterministicPackBuilder.writeDeterministicZip(Map.of(
            "assets/bm/textures/entity/knight.png", sameTex
        )));

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult ok = builder.build(packs, imports, "b-ok");
        assertTrue(ok.success(), () -> ok.validation().formatReport());

        // Different content at same path -> E_CONFLICT_PATH naming both sources
        Files.write(imports.resolve("b.zip"), DeterministicPackBuilder.writeDeterministicZip(Map.of(
            "assets/bm/textures/entity/knight.png", diffTex
        )));
        DeterministicPackBuilder.BuildResult conflict = builder.build(packs, imports, "b-conflict");
        assertFalse(conflict.success());
        assertTrue(conflict.validation().errors().stream()
            .anyMatch(i -> i.code().equals(ErrorCodes.E_CONFLICT_PATH)
                && i.message().contains("a.zip")
                && i.message().contains("b.zip")));

        // Case-insensitive conflict -> E_CASE_CONFLICT
        Files.write(imports.resolve("b.zip"), DeterministicPackBuilder.writeDeterministicZip(Map.of(
            "assets/bm/textures/entity/Knight.png", "diff".getBytes(StandardCharsets.UTF_8)
        )));
        DeterministicPackBuilder.BuildResult caseConflict = builder.build(packs, imports, "b-case");
        assertFalse(caseConflict.success());
        assertTrue(caseConflict.validation().errors().stream()
            .anyMatch(i -> i.code().equals(ErrorCodes.E_CASE_CONFLICT)));
    }
}
