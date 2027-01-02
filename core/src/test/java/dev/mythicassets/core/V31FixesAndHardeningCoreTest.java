package dev.mythicassets.core;

import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.author.ThemePaletteSwapper;
import dev.mythicassets.core.catalog.PackCatalogIndex;
import dev.mythicassets.core.catalog.PackCatalogIndex.CatalogEntry;
import dev.mythicassets.core.catalog.PackDependencyResolver;
import dev.mythicassets.core.catalog.PackDependencyResolver.UninstallStatus;
import dev.mythicassets.core.compat.DataMigrationDryRunner;
import dev.mythicassets.core.compat.FormatCompatibilityMatrix;
import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.perf.TickMetricsTracker;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.PackBuildCache;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for MythicAssets v3.1.0 fixes (A01, A03-A08) and core I02/I05 helpers.
 */
@Tag("contract")
class V31FixesAndHardeningCoreTest {

    private static final byte[] PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    );

    private static DeterministicPackBuilder builder() {
        return new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
    }

    private static void writeFile(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private static void writeBytes(Path path, byte[] bytes) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, bytes);
    }

    @Test
    void a01ImportGuardsAllSectionsStaleTokenCorruptTargetAndCrossPackRefs(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path demoYaml = packs.resolve("demo/pack.yml");
        String origDemo = """
            schema: 1
            namespace: demo
            items:
              gem:
                material: DIAMOND
                name: Gem
                texture: item/gem
            effects:
              ring:
                type: RING
                particle: WITCH
                radius: 2.5
                duration_ticks: 16
                points: 24
                audience: ALL
            """;
        writeFile(demoYaml, origDemo);
        writeBytes(packs.resolve("demo/textures/item/gem.png"), PNG);
        byte[] origBytes = Files.readAllBytes(demoYaml);

        Path ia = tmp.resolve("ItemsAdder");
        Path iaCfg = ia.resolve("contents/demo/configs/demo.yml");
        writeBytes(ia.resolve("contents/demo/textures/item/gem.png"), PNG);
        writeFile(iaCfg, """
            info:
              namespace: demo
            items:
              gem:
                name: Gem
                graphics:
                  texture: item/gem
            huds:
              example: {}
            """);

        // 1. Exact V3-01 repro with unsupported huds section
        var preview = ItemsAdderImporter.preview(ia, packs);
        assertTrue(preview.droppedExistingIds().contains("effects:demo:ring"));
        assertFalse(preview.planFingerprint().isBlank());
        var blocked = ItemsAdderImporter.apply(ia, packs, true);
        assertFalse(blocked.applied());
        assertArrayEquals(origBytes, Files.readAllBytes(demoYaml));

        // 2. Without unsupported huds section: still blocked by default!
        writeFile(iaCfg, """
            info:
              namespace: demo
            items:
              gem:
                name: Gem
                graphics:
                  texture: item/gem
            """);
        var previewNoHud = ItemsAdderImporter.preview(ia, packs);
        assertTrue(previewNoHud.droppedExistingIds().contains("effects:demo:ring"));
        var blockedNoHud = ItemsAdderImporter.apply(ia, packs, true);
        assertFalse(blockedNoHud.applied());
        assertArrayEquals(origBytes, Files.readAllBytes(demoYaml));

        // 3. Stale plan token rejected even with force-partial
        String staleToken = previewNoHud.planFingerprint();
        writeFile(iaCfg, Files.readString(iaCfg) + "\n# changed after preview\n");
        var staleRes = ItemsAdderImporter.apply(
            ia, packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), true, staleToken)
        );
        assertFalse(staleRes.applied());
        assertTrue(staleRes.warnings().stream().anyMatch(w -> w.contains("không khớp")));
        assertArrayEquals(origBytes, Files.readAllBytes(demoYaml));

        // 4. Cross-pack reference breakage: boss_pack references demo:ring -> blocked even with valid token!
        writeFile(packs.resolve("boss_pack/pack.yml"), """
            schema: 1
            namespace: boss_pack
            items:
              icon:
                material: PAPER
                texture: item/icon
            bosses:
              warden:
                name: Warden
                entity_type: ZOMBIE
                health: 100
                phases:
                  - id: p1
                    hp_threshold: 1.0
                    telegraph_effect: demo:ring
            """);
        writeBytes(packs.resolve("boss_pack/textures/item/icon.png"), PNG);
        var freshPreview = ItemsAdderImporter.preview(ia, packs);
        var brokenCross = ItemsAdderImporter.apply(
            ia, packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), true, freshPreview.planFingerprint())
        );
        assertFalse(brokenCross.applied());
        assertArrayEquals(origBytes, Files.readAllBytes(demoYaml));

        // 5. Corrupt/unparseable target pack.yml -> blocked (never silently passes)
        Path corruptTarget = tmp.resolve("packs_corrupt");
        writeFile(corruptTarget.resolve("demo/pack.yml"), "schema: [unclosed");
        var corruptApply = ItemsAdderImporter.apply(
            ia, corruptTarget, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), true, "")
        );
        assertFalse(corruptApply.applied());
        assertTrue(corruptApply.warnings().stream().anyMatch(w -> w.contains("pack.yml đích")));

        // 6. Non-map target pack.yml -> blocked
        Path nonMapTarget = tmp.resolve("packs_nonmap");
        writeFile(nonMapTarget.resolve("demo/pack.yml"), "- just\n- a\n- list\n");
        var nonMapApply = ItemsAdderImporter.apply(nonMapTarget, nonMapTarget, true);
        assertFalse(nonMapApply.applied());
        var nonMapRes = ItemsAdderImporter.apply(
            ia, nonMapTarget, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), true, "")
        );
        assertFalse(nonMapRes.applied());

        // 7. Positive control: adding a new valid item to fresh namespace succeeds
        Path freshPacks = tmp.resolve("packs_fresh");
        var ok = ItemsAdderImporter.apply(ia, freshPacks);
        assertTrue(ok.applied());
        assertTrue(builder().validate(freshPacks, tmp.resolve("imports_fresh")).isValid());
    }

    @Test
    void a03SchemaVersionUnifiedWithLoaderAndClearRemediation(@TempDir Path tmp) throws IOException {
        assertEquals(MythicAssetsCore.SCHEMA_VERSION, FormatCompatibilityMatrix.PACK_SCHEMA_VERSION);
        assertEquals(1, FormatCompatibilityMatrix.PACK_SCHEMA_VERSION);
        assertEquals("4.1.0", FormatCompatibilityMatrix.PLUGIN_VERSION);
        assertEquals("4.1", FormatCompatibilityMatrix.API_VERSION);

        PackLoader loader = new PackLoader(DefaultMaterialCatalog.INSTANCE);
        for (String badSchema : List.of("schema: 2", "schema: 3", "schema: abc", "# missing schema")) {
            Path p = tmp.resolve("bad-" + Math.abs(badSchema.hashCode()));
            writeFile(p.resolve("demo/pack.yml"), badSchema + "\nnamespace: demo\n");
            var res = loader.loadAll(p);
            assertTrue(res.issues().stream().anyMatch(i ->
                "E_SCHEMA_INVALID".equals(i.code())
                    && i.message().contains("schema: 1")),
                "Expected clear E_SCHEMA_INVALID for: " + badSchema + " got: " + res.issues());
        }
    }

    @Test
    void a04ThemePaletteSwapperValidatesCandidateTreeOnActivateAndRestore(@TempDir Path tmp) throws IOException {
        Path fixture = Path.of("..", "fixtures", "packs", "shadowmancer_full").toAbsolutePath().normalize();
        if (!Files.isDirectory(fixture)) {
            fixture = Path.of("fixtures", "packs", "shadowmancer_full").toAbsolutePath().normalize();
        }
        Path packs = tmp.resolve("packs");
        Path drafts = tmp.resolve("drafts");
        Path backups = tmp.resolve("backups");
        Path imports = tmp.resolve("imports");
        Path activeDir = packs.resolve("shadowmancer_full");

        var copyRes = ThemePaletteSwapper.recolorPack(fixture, activeDir, Map.of("#010101", "#010101"), false);
        assertTrue(copyRes.success(), copyRes.message());
        var draftRes = ThemePaletteSwapper.recolorPack(
            activeDir, drafts.resolve("ice_draft"), ThemePaletteSwapper.ThemePreset.ICE.colors(), true
        );
        assertTrue(draftRes.success(), draftRes.message());

        // Activating into sibling dir season2 while shadowmancer_full still exists must fail with E_ID_DUPLICATE
        var collide = ThemePaletteSwapper.activateDraft(drafts.resolve("ice_draft"), packs.resolve("season2"), backups, imports);
        assertFalse(collide.success());
        assertTrue(collide.message().contains("E_ID_DUPLICATE"), collide.message());
        assertFalse(Files.exists(packs.resolve("season2")));
        assertTrue(Files.isDirectory(drafts.resolve("ice_draft")));
        assertTrue(builder().validate(packs, imports).isValid());

        // Activating into original dir succeeds
        var okActivate = ThemePaletteSwapper.activateDraft(drafts.resolve("ice_draft"), activeDir, backups, imports);
        assertTrue(okActivate.success(), okActivate.message());
        assertTrue(builder().validate(packs, imports).isValid());

        // Restoring backup into colliding sibling dir must also be rejected
        Path backupDir;
        try (var s = Files.list(backups)) {
            backupDir = s.filter(Files::isDirectory).findFirst().orElseThrow();
        }
        var badRestore = ThemePaletteSwapper.restoreBackup(backupDir, packs.resolve("season2_restore"), imports);
        assertFalse(badRestore.success());
        assertTrue(badRestore.message().contains("E_ID_DUPLICATE"), badRestore.message());

        // Restoring into activeDir succeeds
        var okRestore = ThemePaletteSwapper.restoreBackup(backupDir, activeDir, imports);
        assertTrue(okRestore.success(), okRestore.message());
        assertTrue(builder().validate(packs, imports).isValid());
    }

    @Test
    void a05MigrationPreservesUnrelatedTmpAndFailsClosedOnCorruptMeta(@TempDir Path tmp) throws IOException {
        Path badData = tmp.resolve("bad_data");
        writeFile(badData.resolve("player-stats.json"), "{");
        writeFile(badData.resolve("unrelated.tmp"), "keep-me");
        var failed = DataMigrationDryRunner.apply(badData);
        assertFalse(failed.applied());
        assertEquals("keep-me", Files.readString(badData.resolve("unrelated.tmp")));

        // Corrupt format-meta.json -> fail-closed
        Path corruptMetaDir = tmp.resolve("corrupt_meta");
        writeFile(corruptMetaDir.resolve(DataMigrationDryRunner.META_FILE), "{broken");
        var corruptCheck = DataMigrationDryRunner.inspectReadOnly(corruptMetaDir);
        assertFalse(corruptCheck.canWrite());
        assertFalse(corruptCheck.reason().isBlank());
        assertFalse(DataMigrationDryRunner.apply(corruptMetaDir).applied());

        // Missing formatVersion field -> fail-closed
        Path missingVerDir = tmp.resolve("missing_ver");
        writeFile(missingVerDir.resolve(DataMigrationDryRunner.META_FILE), "{\"pluginVersion\":\"3.0.0\"}");
        assertFalse(DataMigrationDryRunner.inspectReadOnly(missingVerDir).canWrite());

        // Future version -> fail-closed
        Path futureDir = tmp.resolve("future_meta");
        writeFile(futureDir.resolve(DataMigrationDryRunner.META_FILE), "{\"formatVersion\":4}");
        assertFalse(DataMigrationDryRunner.inspectReadOnly(futureDir).canWrite());

        // Valid upgrade preserves unrelated.tmp, creates run backup + manifest + legacy .bak, cleans owned .tmp
        Path upgradeDir = tmp.resolve("upgrade_data");
        writeFile(upgradeDir.resolve("wardrobe.json"), "{}");
        writeFile(upgradeDir.resolve("wardrobe.json.tmp"), "{owned");
        writeFile(upgradeDir.resolve("unrelated.tmp"), "still-here");
        var applied = DataMigrationDryRunner.apply(upgradeDir);
        assertTrue(applied.applied());
        assertFalse(Files.exists(upgradeDir.resolve("wardrobe.json.tmp")));
        assertEquals("still-here", Files.readString(upgradeDir.resolve("unrelated.tmp")));
        assertTrue(Files.exists(upgradeDir.resolve("wardrobe.json.bak")));
        Path backupRuns = upgradeDir.resolve(".migration-backups");
        assertTrue(Files.isDirectory(backupRuns));
        try (var s = Files.list(backupRuns)) {
            Path run = s.filter(Files::isDirectory).findFirst().orElseThrow();
            assertTrue(Files.isRegularFile(run.resolve("manifest.json")));
        }
        // Idempotent second run
        assertTrue(DataMigrationDryRunner.apply(upgradeDir).applied());
    }

    @Test
    void a06CatalogValidationAndTransitiveUninstallImpact(@TempDir Path tmp) throws IOException {
        Path truncated = tmp.resolve("catalog-trunc.json");
        writeFile(truncated, "[{");
        var truncRes = PackCatalogIndex.loadValidated(truncated);
        assertFalse(truncRes.ok());
        assertFalse(truncRes.errors().isEmpty());

        Path nonArray = tmp.resolve("catalog-obj.json");
        writeFile(nonArray, "{}");
        assertFalse(PackCatalogIndex.loadValidated(nonArray).ok());

        Path dupFile = tmp.resolve("catalog-dup.json");
        writeFile(dupFile, """
            [
              {"id":"pkg","version":"1.0.0","dependencies":[]},
              {"id":"pkg","version":"2.0.0","dependencies":[]}
            ]
            """);
        var dupRes = PackCatalogIndex.loadValidated(dupFile);
        assertFalse(dupRes.ok());
        assertTrue(dupRes.errors().stream().anyMatch(e -> e.contains("pkg")));

        Path blankId = tmp.resolve("catalog-blank.json");
        writeFile(blankId, "[{\"id\":\"\",\"version\":\"1.0.0\"}]");
        assertFalse(PackCatalogIndex.loadValidated(blankId).ok());

        // Empty catalog and unknown pack are NEVER safe
        var emptyImpact = PackDependencyResolver.analyzeUninstall(List.of(), "unknown");
        assertEquals(UninstallStatus.CATALOG_EMPTY_OR_UNKNOWN, emptyImpact.status());
        assertFalse(emptyImpact.safe());

        CatalogEntry c = new CatalogEntry("c", "1.0.0", "t", "MIT", List.of(), List.of("c"), List.of(), "", "", "", false);
        CatalogEntry b = new CatalogEntry("b", "1.0.0", "t", "MIT", List.of("c"), List.of("b"), List.of(), "", "", "", false);
        CatalogEntry a = new CatalogEntry("a", "1.0.0", "t", "MIT", List.of("b"), List.of("a"), List.of(), "", "", "", false);
        List<CatalogEntry> chain = List.of(a, b, c);

        var unknownImpact = PackDependencyResolver.analyzeUninstall(chain, "ghost");
        assertEquals(UninstallStatus.NOT_FOUND, unknownImpact.status());
        assertFalse(unknownImpact.safe());

        var cImpact = PackDependencyResolver.analyzeUninstall(chain, "c");
        assertEquals(UninstallStatus.BLOCKED_DEPENDENTS, cImpact.status());
        assertFalse(cImpact.safe());
        assertEquals(List.of("b"), cImpact.directDependents());
        assertEquals(List.of("a"), cImpact.transitiveDependents());
        assertEquals(List.of("b", "a"), cImpact.dependentPacks());

        var aImpact = PackDependencyResolver.analyzeUninstall(chain, "a");
        assertEquals(UninstallStatus.SAFE, aImpact.status());
        assertTrue(aImpact.safe());

        // Cycle terminates cleanly
        CatalogEntry x = new CatalogEntry("x", "1.0.0", "t", "MIT", List.of("y"), List.of("x"), List.of(), "", "", "", false);
        CatalogEntry y = new CatalogEntry("y", "1.0.0", "t", "MIT", List.of("x"), List.of("y"), List.of(), "", "", "", false);
        var cycImpact = PackDependencyResolver.analyzeUninstall(List.of(x, y), "x");
        assertEquals(UninstallStatus.CYCLE_DETECTED, cycImpact.status());
        assertFalse(cycImpact.safe());
    }

    @Test
    void a07BuildCacheRestampsBuildIdPreservesWarningsAndEvictsLru(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path imports = tmp.resolve("imports");
        writeFile(packs.resolve("demo/pack.yml"), """
            schema: 1
            namespace: demo
            items:
              blade:
                material: IRON_SWORD
                texture: item/blade
            """);
        writeBytes(packs.resolve("demo/textures/item/blade.png"), PNG);

        PackBuildCache cache = new PackBuildCache(2, 1024L * 1024L);
        DeterministicPackBuilder bldr = builder();
        var cold = bldr.build(packs, imports, "b-A", cache);
        assertTrue(cold.success());
        assertEquals("b-A", cold.manifest().buildId());
        assertEquals("b-A", cold.snapshot().manifest().buildId());

        var warm = bldr.build(packs, imports, "b-B", cache);
        assertTrue(warm.success());
        assertEquals(1, cache.hits());
        assertEquals("b-B", warm.manifest().buildId());
        assertEquals("b-B", warm.snapshot().manifest().buildId());
        assertEquals(cold.manifest().zipSha256(), warm.manifest().zipSha256());

        // Both builds save/load cleanly in BuildStore
        BuildStore store = new BuildStore(tmp.resolve("builds"));
        store.saveStaged("b-A", cold);
        store.saveStaged("b-B", warm);
        assertEquals("b-B", store.loadBuild("b-B").orElseThrow().buildId());
        assertEquals("b-A", store.loadBuild("b-A").orElseThrow().buildId());

        // ZipSafetyLimits changes fingerprint
        String fpDefault = PackBuildCache.computeFingerprint(packs, imports, PackFormatConfig.UNVERIFIED, ZipSafetyLimits.DEFAULT, DeterministicPackBuilder.TOOL_VERSION);
        String fpTight = PackBuildCache.computeFingerprint(
            packs, imports, PackFormatConfig.UNVERIFIED,
            new ZipSafetyLimits(500, 1024L * 1024L, 512L * 1024L, 25.0),
            DeterministicPackBuilder.TOOL_VERSION
        );
        assertNotEquals(fpDefault, fpTight);

        // Bounded LRU eviction (maxEntries = 2)
        for (int i = 1; i <= 3; i++) {
            writeFile(packs.resolve("demo/pack.yml"), """
                schema: 1
                namespace: demo
                items:
                  blade:
                    material: IRON_SWORD
                    name: "Blade %d"
                    texture: item/blade
                """.formatted(i));
            assertTrue(bldr.build(packs, imports, "lru-" + i, cache).success());
        }
        assertTrue(cache.evictions() >= 1);
        assertTrue(cache.entryCount() <= 2);
        assertTrue(cache.formatSummary().contains("evictions="));
    }

    @Test
    void a08DictionaryOnlyExportDuplicateWarningsAndFlatLegacySkipped(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        writeFile(packs.resolve("demo/pack.yml"), "schema: 1\nnamespace: demo\n");

        Path ia = tmp.resolve("ItemsAdder");
        writeFile(ia.resolve("contents/demo/configs/lang_a.yml"), """
            info:
              namespace: demo
            dictionary:
              vi_vn:
                test: "Xin chào {0}"
              en_us:
                test: "Hello {0}"
            """);
        writeFile(ia.resolve("contents/demo/configs/lang_b.yml"), """
            info:
              namespace: demo
            dictionary:
              vi_vn:
                test: "Chào bạn {0}"
            """);

        var preview = ItemsAdderImporter.preview(ia, packs);
        assertEquals(3, preview.convertedCounts().get("dictionary_read"));
        assertEquals(0, preview.convertedCounts().get("dictionary_written"));
        assertTrue(preview.warnings().stream().anyMatch(w -> w.contains("lang_a.yml") && w.contains("lang_b.yml")));

        var applied = ItemsAdderImporter.apply(ia, packs);
        assertTrue(applied.applied());
        assertEquals(2, applied.convertedCounts().get("dictionary_written"));
        Path viOut = tmp.resolve("translations-import/demo/vi_vn.yml");
        Path enOut = tmp.resolve("translations-import/demo/en_us.yml");
        assertTrue(Files.isRegularFile(viOut));
        assertTrue(Files.isRegularFile(enOut));
        assertTrue(Files.readString(viOut).contains("Chào bạn {0}"));
        assertTrue(Files.readString(enOut).contains("Hello {0}"));
        // Existing packs/demo/pack.yml was NOT touched
        assertEquals("schema: 1\nnamespace: demo\n", Files.readString(packs.resolve("demo/pack.yml")));

        // Flat legacy dictionary stays skipped
        Path flatIa = tmp.resolve("ia_flat");
        writeFile(flatIa.resolve("contents/legacy/configs/lang.yml"), """
            info:
              namespace: legacy
            dictionary:
              demo: hello
            """);
        var flatRes = ItemsAdderImporter.apply(flatIa, tmp.resolve("packs_flat"));
        assertFalse(flatRes.applied());
        assertTrue(flatRes.convertedCounts().get("dictionary_skipped") >= 1);
        assertTrue(flatRes.skippedEmptyNamespaces().contains("legacy"));
    }

    @Test
    void i02AndI05DraftLockPersistenceAndUnavailableMsptFormatting(@TempDir Path tmp) throws IOException {
        Path lockFile = tmp.resolve("draft-locks.json");
        DraftLockStore store = new DraftLockStore(lockFile, () -> 1234L);
        var saved = store.saveDraft("ice_draft", "alice", 0L, "schema: 1\nnamespace: demo\n");
        assertTrue(saved.saved());
        var conflict = store.saveDraft("ice_draft", "bob", 0L, "schema: 1\nnamespace: other\n");
        assertTrue(conflict.conflict());
        store.save();

        // Reload from disk simulates server restart
        DraftLockStore reloaded = new DraftLockStore(lockFile, () -> 5678L);
        reloaded.load();
        assertTrue(reloaded.verifyContentSha("ice_draft", "schema: 1\nnamespace: demo\n"));
        assertFalse(reloaded.verifyContentSha("ice_draft", "schema: 1\nnamespace: edited_externally\n"));

        // TickMetricsTracker unavailable vs real samples
        TickMetricsTracker tracker = new TickMetricsTracker();
        assertTrue(tracker.formatSummary(0, 0, 0, 0).contains("chưa có dữ liệu"));
        tracker.setServerMsptSource("paper.getTickTimes");
        tracker.recordServerMsptNanos(12_000_000L);
        tracker.recordServerMsptNanos(25_000_000L);
        assertEquals(2, tracker.serverSampleCount());
        assertTrue(tracker.serverP99Ms() >= 25.0);
        String summary = tracker.formatSummary(1, 0, 0, 0);
        assertTrue(summary.contains("paper.getTickTimes"));
        assertFalse(summary.contains("chưa có dữ liệu"));
    }

    @Test
    void v311MetaRejectsFractionalAndPerStoreFutureVersion(@TempDir Path tmp) throws IOException {
        Path fracDir = tmp.resolve("frac");
        writeFile(fracDir.resolve(DataMigrationDryRunner.META_FILE), "{\"formatVersion\":3.5}");
        var fracCheck = DataMigrationDryRunner.inspectReadOnly(fracDir);
        assertFalse(fracCheck.canWrite());
        assertTrue(fracCheck.corruptMeta());
        assertFalse(DataMigrationDryRunner.apply(fracDir).applied());

        Path futureStoreDir = tmp.resolve("future_store");
        writeFile(futureStoreDir.resolve(DataMigrationDryRunner.META_FILE),
            "{\"formatVersion\":3,\"stores\":{\"player-stats.json\":{\"formatVersion\":4}}}");
        var futureStoreCheck = DataMigrationDryRunner.inspectReadOnly(futureStoreDir);
        assertFalse(futureStoreCheck.canWrite());
        assertTrue(futureStoreCheck.blockedTooNew());
        var futureStoreApply = DataMigrationDryRunner.apply(futureStoreDir);
        assertFalse(futureStoreApply.applied());
        assertTrue(futureStoreApply.blockedTooNew());

        Path fracStoreDir = tmp.resolve("frac_store");
        writeFile(fracStoreDir.resolve(DataMigrationDryRunner.META_FILE),
            "{\"formatVersion\":3,\"stores\":{\"player-stats.json\":{\"formatVersion\":3.5}}}");
        assertFalse(DataMigrationDryRunner.inspectReadOnly(fracStoreDir).canWrite());
        assertTrue(DataMigrationDryRunner.inspectReadOnly(fracStoreDir).corruptMeta());

        Path inconsistentDir = tmp.resolve("inconsistent");
        writeFile(inconsistentDir.resolve(DataMigrationDryRunner.META_FILE),
            "{\"formatVersion\":2,\"stores\":{\"player-stats.json\":{\"formatVersion\":3}}}");
        var incCheck = DataMigrationDryRunner.inspectReadOnly(inconsistentDir);
        assertFalse(incCheck.canWrite());
        assertTrue(incCheck.corruptMeta());

        Path badStoresType = tmp.resolve("bad_stores_type");
        writeFile(badStoresType.resolve(DataMigrationDryRunner.META_FILE),
            "{\"formatVersion\":3,\"stores\":\"not-an-object\"}");
        assertFalse(DataMigrationDryRunner.inspectReadOnly(badStoresType).canWrite());

        Path badStoreEntry = tmp.resolve("bad_store_entry");
        writeFile(badStoreEntry.resolve(DataMigrationDryRunner.META_FILE),
            "{\"formatVersion\":3,\"stores\":{\"player-stats.json\":123}}");
        assertFalse(DataMigrationDryRunner.inspectReadOnly(badStoreEntry).canWrite());

        // validateStoresReadOnly: clean vs corrupt
        Path storesDir = tmp.resolve("stores_check");
        writeFile(storesDir.resolve("player-stats.json"), "{}");
        assertTrue(DataMigrationDryRunner.validateStoresReadOnly(storesDir).isEmpty());
        writeFile(storesDir.resolve("player-stats.json"), "{broken");
        assertFalse(DataMigrationDryRunner.validateStoresReadOnly(storesDir).isEmpty());
    }

    @Test
    void v311ImportRequiresConfirmTokenDetectsTargetPngChangeAndProtectsTranslationsAtomically(@TempDir Path tmp) throws IOException {
        Path root = tmp.resolve("imp_root");
        Path ia = root.resolve("ia");
        Path packs = root.resolve("packs");
        Path targetYaml = packs.resolve("demo/pack.yml");
        Path targetPng = packs.resolve("demo/textures/item/gem.png");
        String yaml = """
            schema: 1
            namespace: demo
            items:
              gem:
                material: DIAMOND
                name: Gem
                texture: item/gem
            effects:
              ring:
                type: RING
                particle: WITCH
                radius: 2.5
                duration_ticks: 16
                points: 24
                audience: ALL
            """;
        writeFile(targetYaml, yaml);
        writeBytes(targetPng, PNG);
        writeFile(ia.resolve("contents/demo/configs/demo.yml"), """
            info:
              namespace: demo
            items:
              gem:
                name: Gem
                graphics:
                  texture: item/gem
            """);
        writeBytes(ia.resolve("contents/demo/textures/item/gem.png"), PNG);

        var preview = ItemsAdderImporter.preview(ia, packs);
        assertTrue(preview.droppedExistingIds().contains("effects:demo:ring"));

        // 1. Missing token with force-partial MUST be rejected
        var missingToken = ItemsAdderImporter.apply(
            ia, packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), true, "")
        );
        assertFalse(missingToken.applied());
        assertTrue(Files.readString(targetYaml).contains("ring:"));
        assertTrue(missingToken.backupDirs().isEmpty());

        // 2. Target PNG modified after preview MUST invalidate token
        byte[] altPng = PNG.clone();
        altPng[altPng.length - 1] ^= 0x01;
        writeBytes(targetPng, altPng);
        var stalePng = ItemsAdderImporter.apply(
            ia, packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), true, preview.planFingerprint())
        );
        assertFalse(stalePng.applied());
        assertTrue(Files.readString(targetYaml).contains("ring:"));
        assertTrue(stalePng.backupDirs().isEmpty());

        // 3. Fresh token with unchanged target succeeds
        var freshPreview = ItemsAdderImporter.preview(ia, packs);
        var validRes = ItemsAdderImporter.apply(
            ia, packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), true, freshPreview.planFingerprint())
        );
        assertTrue(validRes.applied());
        assertTrue(validRes.backupDirs().containsKey("demo"));

        // 4. translations-import overwrite guard & backup
        Path tRoot = tmp.resolve("trans_root");
        Path tIa = tRoot.resolve("ia");
        Path tPacks = tRoot.resolve("packs");
        Path tOut = tRoot.resolve("translations-import/demo/vi_vn.yml");
        writeFile(tIa.resolve("contents/demo/configs/lang.yml"), """
            info:
              namespace: demo
            dictionary:
              vi_vn:
                test: hello
            """);
        var first = ItemsAdderImporter.apply(tIa, tPacks);
        assertTrue(first.applied());
        assertEquals(1, first.convertedCounts().get("dictionary_written"));
        writeFile(tOut, "local: private edit\n");

        var secondBlocked = ItemsAdderImporter.apply(tIa, tPacks);
        assertFalse(secondBlocked.applied());
        assertTrue(Files.readString(tOut).contains("local: private edit"));
        assertTrue(secondBlocked.backupDirs().isEmpty());

        var secondOverwrite = ItemsAdderImporter.apply(tIa, tPacks, true);
        assertTrue(secondOverwrite.applied());
        assertTrue(secondOverwrite.backupDirs().containsKey("translations:demo"));
        assertTrue(Files.readString(tOut).contains("test: hello"));

        // 5. Ordinary file at translations-import blocks mixed import WITHOUT committing pack 'other'
        Path txRoot = tmp.resolve("tx_root");
        Path txIa = txRoot.resolve("ia");
        Path txPacks = txRoot.resolve("packs");
        writeFile(txIa.resolve("contents/demo/configs/lang.yml"), """
            info:
              namespace: demo
            dictionary:
              vi_vn:
                test: hello
            """);
        writeFile(txIa.resolve("contents/other/configs/gem.yml"), """
            info:
              namespace: other
            items:
              gem:
                name: Gem
                graphics:
                  texture: item/gem
            """);
        writeBytes(txIa.resolve("contents/other/textures/item/gem.png"), PNG);
        writeFile(txRoot.resolve("translations-import"), "ordinary file");

        var txRes = ItemsAdderImporter.apply(txIa, txPacks);
        assertFalse(txRes.applied());
        assertFalse(Files.exists(txPacks.resolve("other/pack.yml")));
        assertEquals(0, txRes.convertedCounts().get("dictionary_written"));
    }

    @Test
    void v311MsptAvgOnlyNeverFabricatesPercentiles() {
        TickMetricsTracker tracker = new TickMetricsTracker();
        tracker.setServerMsptSource("paper.getAverageTickTime");
        tracker.recordServerAvgOnlyMs(14.5);
        assertTrue(tracker.isServerMsptAvgOnly());
        assertEquals(14.5, tracker.serverAvgMs(), 0.001);
        assertEquals(0.0, tracker.serverP95Ms(), 0.001);
        assertEquals(0.0, tracker.serverP99Ms(), 0.001);
        String summary = tracker.formatSummary(0, 0, 0, 0);
        assertTrue(summary.contains("serverMspt(avg=14.50ms avg-only src=paper.getAverageTickTime)"));
        assertFalse(summary.contains("serverMspt(avg=14.50ms p95="));
        tracker.reset();
        assertFalse(tracker.isServerMsptAvgOnly());
        assertTrue(tracker.formatSummary(0, 0, 0, 0).contains("chưa có dữ liệu"));
        // Invalid avg-only inputs are ignored safely
        tracker.recordServerAvgOnlyMs(-1.0);
        tracker.recordServerAvgOnlyMs(Double.NaN);
        assertFalse(tracker.isServerMsptAvgOnly());
        // Switching back to tick samples disables avg-only mode
        tracker.recordServerAvgOnlyMs(10.0);
        assertTrue(tracker.isServerMsptAvgOnly());
        tracker.recordServerMsptNanos(12_000_000L);
        assertFalse(tracker.isServerMsptAvgOnly());
        assertEquals(1, tracker.serverSampleCount());
    }

    @Test
    void v311AdditionalMetaAndTranslationRollbackEdgeCases(@TempDir Path tmp) throws IOException {
        // Strict meta edge cases
        for (String meta : List.of(
            " ",
            "[]",
            "{\"formatVersion\":0}",
            "{\"formatVersion\":\"3\"}",
            "{\"formatVersion\":999999999999999}",
            "{\"formatVersion\":3.0}",
            "{\"formatVersion\":3,\"stores\":{\"player-stats.json\":{\"formatVersion\":0}}}",
            "{\"formatVersion\":3,\"stores\":{\"player-stats.json\":{\"formatVersion\":999999999999999}}}"
        )) {
            Path d = tmp.resolve("m-" + Math.abs(meta.hashCode()));
            writeFile(d.resolve(DataMigrationDryRunner.META_FILE), meta);
            assertFalse(DataMigrationDryRunner.inspectReadOnly(d).canWrite(), "Must reject: " + meta);
            assertFalse(DataMigrationDryRunner.dryRun(d).applied(), "Dry-run must fail: " + meta);
        }
        // Valid meta with null stores or store without formatVersion passes
        Path okMeta = tmp.resolve("m-ok-stores");
        writeFile(okMeta.resolve(DataMigrationDryRunner.META_FILE),
            "{\"formatVersion\":3,\"stores\":{\"player-stats.json\":{\"recordCount\":0}}}");
        assertTrue(DataMigrationDryRunner.inspectReadOnly(okMeta).canWrite());
        assertTrue(DataMigrationDryRunner.validateStoresReadOnly(tmp.resolve("absent-dir")).isEmpty());

        // Ordinary file at translations-import/<ns> blocks import cleanly
        Path obsRoot = tmp.resolve("obs_root");
        Path obsIa = obsRoot.resolve("ia");
        Path obsPacks = obsRoot.resolve("packs");
        writeFile(obsIa.resolve("contents/demo/configs/lang.yml"), """
            info:
              namespace: demo
            dictionary:
              vi_vn:
                hello: xin chao
            """);
        writeFile(obsRoot.resolve("translations-import/demo"), "not a dir");
        var obsRes = ItemsAdderImporter.apply(obsIa, obsPacks);
        assertFalse(obsRes.applied());
        assertTrue(obsRes.warnings().stream().anyMatch(w -> w.contains("không phải thư mục")));

        // Rollback when moving translation-only dir fails AFTER committing pack
        Path rbRoot = tmp.resolve("rb_root");
        Path rbIa = rbRoot.resolve("ia");
        Path rbPacks = rbRoot.resolve("packs");
        writeFile(rbIa.resolve("contents/alpha/configs/gem.yml"), """
            info:
              namespace: alpha
            items:
              gem:
                name: Gem
                graphics:
                  texture: item/gem
            """);
        writeBytes(rbIa.resolve("contents/alpha/textures/item/gem.png"), PNG);
        writeFile(rbIa.resolve("contents/langonly/configs/lang.yml"), """
            info:
              namespace: langonly
            dictionary:
              vi_vn:
                hi: chao
            """);
        var rbRes = dev.mythicassets.core.importer.ItemsAdderImporterRollbackAccess.runWithFailOnNthMove(
            rbIa, rbPacks, ItemsAdderImporter.ImportOptions.DEFAULT, 2
        );
        assertFalse(rbRes.applied());
        assertFalse(Files.exists(rbPacks.resolve("alpha")));
        assertFalse(Files.exists(rbRoot.resolve("translations-import/langonly")));
        assertEquals(0, rbRes.convertedCounts().get("dictionary_written"));
    }
}

