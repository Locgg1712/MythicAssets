package dev.mythicassets.core;

import dev.mythicassets.core.catalog.PackCatalogIndex;
import dev.mythicassets.core.catalog.PackCatalogIndex.CatalogEntry;
import dev.mythicassets.core.catalog.PackDependencyResolver;
import dev.mythicassets.core.compat.DataMigrationDryRunner;
import dev.mythicassets.core.compat.FormatCompatibilityMatrix;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for v3.0.0: V51 (format compatibility contract & idempotent migration dry-runner)
 * and V52 (self-hosted pack catalog integrity, dependency resolver, uninstall impact).
 */
@Tag("contract")
class V30CompatAndCatalogCoreTest {

    private static byte[] createZip(String entryName, String content) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry(entryName));
            zos.write(content.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return out.toByteArray();
    }

    @Test
    void v51FormatCompatibilityMatrixAndIdempotentMigration(@TempDir Path tmp) throws IOException {
        assertEquals(FormatCompatibilityMatrix.AccessMode.INVALID, FormatCompatibilityMatrix.evaluateDataVersion(0).mode());
        assertFalse(FormatCompatibilityMatrix.evaluateDataVersion(0).canWrite());
        assertEquals(FormatCompatibilityMatrix.AccessMode.REFUSE_WRITE_TOO_NEW, FormatCompatibilityMatrix.evaluateDataVersion(99).mode());
        assertFalse(FormatCompatibilityMatrix.evaluateDataVersion(99).canWrite());
        assertTrue(FormatCompatibilityMatrix.evaluateDataVersion(1).needsUpgrade());
        assertTrue(FormatCompatibilityMatrix.evaluateDataVersion(2).needsUpgrade());
        assertFalse(FormatCompatibilityMatrix.evaluateDataVersion(3).needsUpgrade());
        assertTrue(FormatCompatibilityMatrix.evaluateDataVersion(3).canWrite());

        // Missing directory dry-run
        assertFalse(DataMigrationDryRunner.dryRun(tmp.resolve("missing")).applied());

        // Seed legacy v0.9.0 / v1.0.0 / v2.0.0 data + orphaned .tmp file
        Path data = tmp.resolve("data");
        Files.createDirectories(data);
        Files.writeString(data.resolve("wardrobe.json"), """
            {
              "00000000-0000-0000-0000-000000000042": {
                "unlockedEmotes": ["d:wave"],
                "unlockedCosmetics": ["d:crown"],
                "equippedCosmetics": {"HEAD": "d:crown"},
                "favoriteEmote": "d:wave",
                "hideOtherEmotes": false,
                "auditHistory": ["v0.9.0"]
              }
            }
            """);
        Files.writeString(data.resolve("pets.json"), """
            {
              "00000000-0000-0000-0000-000000000042": {
                "ownedPets": {"d:raven": {"petId": "d:raven", "customName": "Raven", "variant": "base"}},
                "activePetId": "d:raven",
                "mode": "FOLLOW"
              }
            }
            """);
        Files.writeString(data.resolve("mounts.json"), "{}");
        Files.writeString(data.resolve("player-stats.json"), """
            {"00000000-0000-0000-0000-000000000042": {"boss_kills": 3}}
            """);
        Files.writeString(data.resolve("boss-rewards.json"), "[]");
        Files.writeString(data.resolve("wardrobe.json.tmp"), "{interrupted");

        // Dry-run does not modify disk
        var dry = DataMigrationDryRunner.dryRun(data);
        assertFalse(dry.applied());
        assertEquals(1, dry.recordCounts().get("wardrobe.json"));
        assertEquals(1, dry.recordCounts().get("pets.json"));
        assertEquals(0, dry.recordCounts().get("boss-rewards.json"));
        assertTrue(dry.cleanedTempFiles().contains("wardrobe.json.tmp"));
        assertFalse(Files.exists(data.resolve(DataMigrationDryRunner.META_FILE)));

        // Apply upgrades cleanly, backs up legacy stores, cleans .tmp, writes format-meta.json
        var applied = DataMigrationDryRunner.apply(data);
        assertTrue(applied.applied());
        assertFalse(Files.exists(data.resolve("wardrobe.json.tmp")));
        assertTrue(Files.exists(data.resolve("wardrobe.json.bak")));
        assertTrue(Files.exists(data.resolve(DataMigrationDryRunner.META_FILE)));

        // Second run is strictly idempotent
        var rerun = DataMigrationDryRunner.apply(data);
        assertTrue(rerun.applied());
        assertEquals(3, rerun.detectedVersion());
        assertTrue(rerun.filesToBackup().isEmpty());

        // Future schema version refuses writes immediately
        Files.writeString(data.resolve(DataMigrationDryRunner.META_FILE),
            "{\"formatVersion\":99,\"pluginVersion\":\"9.0.0\",\"stores\":{}}");
        var blocked = DataMigrationDryRunner.apply(data);
        assertFalse(blocked.applied());
        assertTrue(blocked.blockedTooNew());
    }

    @Test
    void v52CatalogIntegrityDependenciesUninstallImpactAndNoExec(@TempDir Path tmp) throws IOException {
        byte[] cleanZip = createZip("pack.yml", "schema: 1\nnamespace: core_lib\n");
        String cleanSha = PackCatalogIndex.sha256Hex(cleanZip);

        CatalogEntry lib = new CatalogEntry("core_lib", "1.0.0", "team", "MIT",
            List.of(), List.of("core_lib"), List.of(), cleanSha, "preview.png", "safe", false);
        CatalogEntry packA = new CatalogEntry("pack_a", "1.0.0", "team", "MIT",
            List.of("core_lib"), List.of("pack_a"), List.of("standalone"), "", "", "keep items", false);
        CatalogEntry packB = new CatalogEntry("pack_b", "1.0.0", "team", "MIT",
            List.of("core_lib"), List.of("pack_b"), List.of("bettermodel"), "", "", "remove", false);
        CatalogEntry conflict = new CatalogEntry("pack_dup", "1.0.0", "team", "MIT",
            List.of(), List.of("core_lib"), List.of(), "", "", "", false);
        CatalogEntry revoked = new CatalogEntry("bad_pack", "1.0.0", "x", "MIT",
            List.of(), List.of("bad"), List.of(), "", "", "", true);
        CatalogEntry cycA = new CatalogEntry("cyc_a", "1.0.0", "x", "MIT",
            List.of("cyc_b"), List.of("cyca"), List.of(), "", "", "", false);
        CatalogEntry cycB = new CatalogEntry("cyc_b", "1.0.0", "x", "MIT",
            List.of("cyc_a"), List.of("cycb"), List.of(), "", "", "", false);

        // Save/load round-trip
        Path idx = tmp.resolve("catalog.json");
        assertTrue(PackCatalogIndex.load(idx).isEmpty());
        PackCatalogIndex.save(idx, List.of(lib, packA, packB));
        assertEquals(3, PackCatalogIndex.load(idx).size());

        // Archive integrity checks: valid, revoked, corrupt, sha mismatch, executable code
        assertTrue(PackCatalogIndex.verifyArchiveIntegrity(lib, cleanZip).valid());
        assertFalse(PackCatalogIndex.verifyArchiveIntegrity(null, cleanZip).valid());
        assertFalse(PackCatalogIndex.verifyArchiveIntegrity(revoked, cleanZip).valid());
        assertFalse(PackCatalogIndex.verifyArchiveIntegrity(lib, new byte[]{1, 2}).valid());
        assertFalse(PackCatalogIndex.verifyArchiveIntegrity(lib, createZip("pack.yml", "tampered")).valid());
        assertFalse(PackCatalogIndex.verifyArchiveIntegrity(
            new CatalogEntry("exec", "1.0.0", "x", "MIT", List.of(), List.of("e"), List.of(), "", "", "", false),
            createZip("payload.jar", "bad")
        ).valid());

        // Install resolution
        var ok = PackDependencyResolver.resolveInstall(
            List.of(lib, packA, packB), List.of(), "pack_a", Set.of("standalone")
        );
        assertTrue(ok.ok());
        assertEquals(List.of("core_lib", "pack_a"), ok.installOrder());

        // Missing renderer
        var noBm = PackDependencyResolver.resolveInstall(
            List.of(lib, packB), List.of("core_lib"), "pack_b", Set.of("standalone")
        );
        assertFalse(noBm.ok());
        assertTrue(noBm.issues().stream().anyMatch(s -> s.contains("bettermodel")));

        // Namespace conflict
        var nsDup = PackDependencyResolver.resolveInstall(
            List.of(lib, conflict), List.of("core_lib"), "pack_dup", Set.of()
        );
        assertFalse(nsDup.ok());
        assertTrue(nsDup.issues().stream().anyMatch(s -> s.contains("namespace")));

        // Cyclic dependency
        var cyc = PackDependencyResolver.resolveInstall(
            List.of(cycA, cycB), List.of(), "cyc_a", Set.of()
        );
        assertFalse(cyc.ok());
        assertTrue(cyc.issues().stream().anyMatch(s -> s.contains("vòng")));

        // Revoked & missing dependency
        assertFalse(PackDependencyResolver.resolveInstall(List.of(revoked), List.of(), "bad_pack", Set.of()).ok());
        assertFalse(PackDependencyResolver.resolveInstall(List.of(), List.of(), "ghost", Set.of()).ok());

        // Uninstall impact
        var blocked = PackDependencyResolver.analyzeUninstall(List.of(lib, packA, packB), "core_lib");
        assertFalse(blocked.safe());
        assertEquals(List.of("pack_a", "pack_b"), blocked.dependentPacks());
        var safe = PackDependencyResolver.analyzeUninstall(List.of(lib, packA), "pack_a");
        assertTrue(safe.safe());
    }
}
