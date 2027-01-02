package dev.mythicassets.core;

import dev.mythicassets.core.catalog.CatalogBundleSigner;
import dev.mythicassets.core.catalog.PackCatalogIndex;
import dev.mythicassets.core.studio.CreatorStudioPipeline;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class V40CreatorStudioAndEcosystemCoreTest {

    private static final byte[] SECRET = "mythicassets-v4-studio-test-secret-32b!".getBytes(StandardCharsets.UTF_8);

    @Test
    void catalogBundleSignerDetectsTamperingAndRoundTripsJson() {
        byte[] payload = "PK\u0003\u0004bundle-content".getBytes(StandardCharsets.UTF_8);
        var manifest = CatalogBundleSigner.sign("starter_pack", "1.0.0", payload, "key-1", SECRET, 1_735_000_000_000L);

        assertEquals(CatalogBundleSigner.ALGORITHM, manifest.algorithm());
        assertTrue(CatalogBundleSigner.verify(manifest, payload, SECRET));

        // JSON round-trip
        var decoded = CatalogBundleSigner.fromJson(CatalogBundleSigner.toJson(manifest));
        assertTrue(CatalogBundleSigner.verify(decoded, payload, SECRET));

        // Tampered payload
        byte[] tamperedPayload = "PK\u0003\u0004bundle-TAMPERED".getBytes(StandardCharsets.UTF_8);
        assertFalse(CatalogBundleSigner.verify(manifest, tamperedPayload, SECRET));

        // Wrong secret
        assertFalse(CatalogBundleSigner.verify(manifest, payload, "wrong-secret".getBytes(StandardCharsets.UTF_8)));

        // Tampered manifest fields
        var badVersion = new CatalogBundleSigner.SignedBundleManifest(
            manifest.packId(), "9.9.9", manifest.sha256(), manifest.keyId(), manifest.algorithm(), manifest.signatureHex(), manifest.signedAtEpochMs()
        );
        assertFalse(CatalogBundleSigner.verify(badVersion, payload, SECRET));

        var badAlgo = new CatalogBundleSigner.SignedBundleManifest(
            manifest.packId(), manifest.version(), manifest.sha256(), manifest.keyId(), "none", manifest.signatureHex(), manifest.signedAtEpochMs()
        );
        assertFalse(CatalogBundleSigner.verify(badAlgo, payload, SECRET));

        assertFalse(CatalogBundleSigner.verify(null, payload, SECRET));
        assertThrows(IllegalArgumentException.class, () -> CatalogBundleSigner.fromJson("   "));
    }

    @Test
    void creatorStudioPipelineScaffoldsAuditsPackagesSignsAndPublishesAtomically(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path dist = tmp.resolve("dist");
        Path catalog = tmp.resolve("catalog.json");

        Path created = CreatorStudioPipeline.scaffoldDraft(packs, "nova_pack", "nova", "Loc");
        assertTrue(Files.isRegularFile(created.resolve("pack.yml")));
        // Forbidden file should be stripped during deterministic zip packaging
        Files.writeString(created.resolve("evil.sh"), "echo bad", StandardCharsets.UTF_8);

        var audit = CreatorStudioPipeline.auditPack(packs, "nova_pack");
        assertTrue(audit.valid(), () -> audit.formatSummary());
        assertEquals(0, audit.errorCount());
        assertTrue(audit.formatSummary().contains("PASS"));

        var pkg1 = CreatorStudioPipeline.packageAndSign(packs, dist, "nova_pack", "1.0.0", "studio-1", SECRET, 1_735_000_000_100L);
        assertTrue(pkg1.ok(), pkg1.message());
        assertTrue(Files.isRegularFile(pkg1.archivePath()));
        assertTrue(Files.isRegularFile(pkg1.manifestPath()));

        // Determinism: packaging again yields identical SHA-256
        var pkg2 = CreatorStudioPipeline.packageAndSign(packs, dist, "nova_pack", "1.0.0", "studio-1", SECRET, 1_735_000_000_100L);
        assertTrue(pkg2.ok());
        assertEquals(pkg1.manifest().sha256(), pkg2.manifest().sha256());

        byte[] zipBytes = Files.readAllBytes(pkg1.archivePath());
        var entry = new PackCatalogIndex.CatalogEntry(
            "nova_pack", "1.0.0", "Loc", "MIT",
            List.of(), List.of("nova"), List.of("standalone"),
            pkg1.manifest().sha256(), "", "Clean uninstall", false
        );

        // Tampered ZIP must be rejected
        byte[] corrupted = zipBytes.clone();
        corrupted[corrupted.length - 1] ^= 0xFF;
        var badPub = CreatorStudioPipeline.publishToCatalog(catalog, entry, corrupted, pkg1.manifest(), SECRET, Set.of("standalone"));
        assertFalse(badPub.ok());
        assertFalse(Files.exists(catalog));

        // Missing dependency must be rejected
        var missingDep = new PackCatalogIndex.CatalogEntry(
            "nova_pack", "1.0.0", "Loc", "MIT",
            List.of("nonexistent_dep"), List.of("nova"), List.of("standalone"),
            pkg1.manifest().sha256(), "", "Clean uninstall", false
        );
        var depPub = CreatorStudioPipeline.publishToCatalog(catalog, missingDep, zipBytes, pkg1.manifest(), SECRET, Set.of("standalone"));
        assertFalse(depPub.ok());
        assertTrue(depPub.message().contains("phụ thuộc"));

        // Valid publish writes catalog atomically
        var okPub = CreatorStudioPipeline.publishToCatalog(catalog, entry, zipBytes, pkg1.manifest(), SECRET, Set.of("standalone"));
        assertTrue(okPub.ok(), okPub.message());
        assertEquals(1, okPub.catalog().size());
        assertEquals("nova_pack", PackCatalogIndex.loadValidated(catalog).entries().get(0).id());

        // Auditing missing pack fails gracefully
        var missingAudit = CreatorStudioPipeline.auditPack(packs, "does_not_exist");
        assertFalse(missingAudit.valid());
        assertTrue(missingAudit.formatSummary().contains("FAIL"));

        // Path traversal rejected
        assertThrows(IllegalArgumentException.class, () -> CreatorStudioPipeline.scaffoldDraft(packs, "../escape", "esc", "bad"));
    }

    @Test
    void coversSignerValidationStudioBbModelAndCatalogEdgeBranches(@TempDir Path tmp) throws IOException {
        byte[] payload = "PK\u0003\u0004abc".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> CatalogBundleSigner.sign(" ", "1.0", payload, "k", SECRET, 1L));
        assertThrows(IllegalArgumentException.class, () -> CatalogBundleSigner.sign("p", " ", payload, "k", SECRET, 1L));
        assertThrows(IllegalArgumentException.class, () -> CatalogBundleSigner.sign("p", "1.0", payload, " ", SECRET, 1L));
        assertThrows(IllegalArgumentException.class, () -> CatalogBundleSigner.sign("p", "1.0", payload, "k", new byte[0], 1L));

        var valid = CatalogBundleSigner.sign("p", "1.0", payload, "k", SECRET, 1L);
        assertFalse(CatalogBundleSigner.verify(valid, payload, new byte[0]));
        var badHex = new CatalogBundleSigner.SignedBundleManifest("p", "1.0", valid.sha256(), "k", CatalogBundleSigner.ALGORITHM, "ZZZZ", 1L);
        assertFalse(CatalogBundleSigner.verify(badHex, payload, SECRET));
        var blankSig = new CatalogBundleSigner.SignedBundleManifest("p", "1.0", valid.sha256(), "k", CatalogBundleSigner.ALGORITHM, " ", 1L);
        assertFalse(CatalogBundleSigner.verify(blankSig, payload, SECRET));

        Path packs = tmp.resolve("packs");
        Path dist = tmp.resolve("dist");
        Path catalog = tmp.resolve("catalog.json");

        assertFalse(CreatorStudioPipeline.auditPack(null, "x").valid());
        assertFalse(CreatorStudioPipeline.auditPack(packs, " ").valid());

        // Copy standalone_automaton fixture to exercise valid .bbmodel audit branch
        Path fixture = Path.of("..", "fixtures", "showcase_packs", "standalone_automaton");
        if (!Files.isDirectory(fixture)) {
            fixture = Path.of("fixtures", "showcase_packs", "standalone_automaton");
        }
        Path targetAuto = packs.resolve("standalone_automaton");
        try (var stream = Files.walk(fixture)) {
            for (Path src : stream.toList()) {
                Path rel = fixture.relativize(src);
                Path dst = targetAuto.resolve(rel);
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dst);
                } else {
                    Files.createDirectories(dst.getParent());
                    Files.copy(src, dst);
                }
            }
        }
        var autoAudit = CreatorStudioPipeline.auditPack(packs, "standalone_automaton");
        assertTrue(autoAudit.valid(), autoAudit::formatSummary);

        // Missing .bbmodel reference triggers BB_MISSING_DOCUMENT branch
        Path broken = CreatorStudioPipeline.scaffoldDraft(packs, "broken_bb", "broken_bb", "Tester");
        Files.writeString(broken.resolve("pack.yml"), """
            schema: 1
            namespace: broken_bb
            models:
              ghost:
                file: models/missing.bbmodel
            """, StandardCharsets.UTF_8);
        var brokenAudit = CreatorStudioPipeline.auditPack(packs, "broken_bb");
        assertFalse(brokenAudit.valid());
        var failedPkg = CreatorStudioPipeline.packageAndSign(packs, dist, "broken_bb", "1.0.0", "k", SECRET, 1L);
        assertFalse(failedPkg.ok());

        // Default version fallback ("1.0.0") when version is blank
        CreatorStudioPipeline.scaffoldDraft(packs, "def_ver", "def_ver", "Tester");
        var defPkg = CreatorStudioPipeline.packageAndSign(packs, dist, "def_ver", " ", "k", SECRET, 1L);
        assertTrue(defPkg.ok());
        assertEquals("1.0.0", defPkg.manifest().version());

        byte[] zipBytes = Files.readAllBytes(defPkg.archivePath());
        var entry1 = new PackCatalogIndex.CatalogEntry(
            "def_ver", "1.0.0", "Tester", "MIT", List.of(), List.of("def_ver"), List.of(),
            defPkg.manifest().sha256(), "", "", false
        );
        assertFalse(CreatorStudioPipeline.publishToCatalog(catalog, null, zipBytes, defPkg.manifest(), SECRET, null).ok());

        var mismatchEntry = new PackCatalogIndex.CatalogEntry(
            "other_id", "1.0.0", "Tester", "MIT", List.of(), List.of("def_ver"), List.of(),
            defPkg.manifest().sha256(), "", "", false
        );
        assertFalse(CreatorStudioPipeline.publishToCatalog(catalog, mismatchEntry, zipBytes, defPkg.manifest(), SECRET, null).ok());

        var revokedEntry = new PackCatalogIndex.CatalogEntry(
            "def_ver", "1.0.0", "Tester", "MIT", List.of(), List.of("def_ver"), List.of(),
            defPkg.manifest().sha256(), "", "", true
        );
        assertFalse(CreatorStudioPipeline.publishToCatalog(catalog, revokedEntry, zipBytes, defPkg.manifest(), SECRET, null).ok());

        // Corrupted existing catalog rejected
        Files.writeString(catalog, "{broken", StandardCharsets.UTF_8);
        assertFalse(CreatorStudioPipeline.publishToCatalog(catalog, entry1, zipBytes, defPkg.manifest(), SECRET, null).ok());

        // Valid publish + replace existing entry v1.0.0 -> v1.1.0 (properly re-signed for 1.1.0)
        Files.delete(catalog);
        assertTrue(CreatorStudioPipeline.publishToCatalog(catalog, entry1, zipBytes, defPkg.manifest(), SECRET, null).ok());
        var defPkg2 = CreatorStudioPipeline.packageAndSign(packs, dist, "def_ver", "1.1.0", "k1", SECRET, 200L);
        assertTrue(defPkg2.ok());
        byte[] zipBytes2 = Files.readAllBytes(defPkg2.archivePath());
        var entry2 = new PackCatalogIndex.CatalogEntry(
            "def_ver", "1.1.0", "Tester", "MIT", List.of(), List.of("def_ver"), List.of(),
            defPkg2.manifest().sha256(), "", "", false
        );
        var replaced = CreatorStudioPipeline.publishToCatalog(catalog, entry2, zipBytes2, defPkg2.manifest(), SECRET, null);
        assertTrue(replaced.ok());
        assertEquals(1, replaced.catalog().size());
        assertEquals("1.1.0", replaced.catalog().get(0).version());
    }
}
