package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.migration.ItemsAdderIdMapper;
import dev.mythicassets.core.migration.MigrationReport;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.model.ValidationResult;
import dev.mythicassets.core.storage.BuildDiffCalculator;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.validator.PackConflictScanner;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class MigrationAndAdminToolsTest {

    private static final byte[] PNG_A = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4};
    private static final byte[] PNG_B = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 5, 6, 7, 8};

    private static ItemDefinition minimalItem(String id, String name) {
        return new ItemDefinition(
            AssetId.parse(id), "PAPER", name, List.of(),
            "item/icon", null, 0, null, false, false, false, null,
            Map.of(), List.of(), null, null, List.of(), null, "pack.yml"
        );
    }

    @Test
    void idMapperResolvesAliasExactSanitizedAndLeavesUnknownUnmapped() {
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null,
            Map.of(
                "demo:ruby_sword", minimalItem("demo:ruby_sword", "Ruby Sword"),
                "demo:iron_key", minimalItem("demo:iron_key", "Iron Key"),
                "demo:gem_ring", minimalItem("demo:gem_ring", "Gem Ring")
            ),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of()
        );
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(
            snap, Map.of("legacy:old_blade", "demo:ruby_sword")
        );

        assertEquals(Optional.of(AssetId.parse("demo:ruby_sword")), mapper.resolveItem("legacy:old_blade"));
        assertEquals(Optional.of(AssetId.parse("demo:iron_key")), mapper.resolveItem("DEMO:IRON_KEY"));
        assertEquals(Optional.of(AssetId.parse("demo:gem_ring")), mapper.resolveItem("demo:gem ring"));
        assertTrue(mapper.resolveItem("unknown:missing_item").isEmpty());
        assertTrue(mapper.resolveItem("   ").isEmpty());
        assertTrue(mapper.resolveBlock("demo:ruby_sword").isEmpty());
    }

    @Test
    void migrationReportTracksItemUnitConservationAndFormatsSummary() {
        MigrationReport.Builder rb = MigrationReport.builder(true);
        rb.recordContainerScanned();
        rb.recordUnits(12, 12);
        rb.recordItemConverted("ia:ruby", "demo:ruby", 5);
        rb.recordItemUnmapped("ia:mystery", 7);
        rb.recordBlockConverted("ia:ore", "demo:ore");
        rb.recordFurnitureConverted("ia:chair", "demo:chair");
        rb.addNote("Dry-run note");

        MigrationReport report = rb.build();
        assertTrue(report.dryRun());
        assertTrue(report.isItemCountConserved());
        assertEquals(2, report.itemsScanned());
        assertEquals(1, report.itemsConverted());
        assertEquals(1, report.itemsUnmapped());
        assertEquals(1, report.blocksConverted());
        assertEquals(1, report.furnitureConverted());

        String summary = report.formatSummary();
        assertTrue(summary.contains("DRY-RUN"));
        assertTrue(summary.contains("CONSERVED"));
        assertTrue(summary.contains("ia:ruby -> demo:ruby"));
        assertTrue(summary.contains("item:ia:mystery"));
        assertTrue(summary.contains("Dry-run note"));

        MigrationReport.Builder mismatch = MigrationReport.builder(false);
        mismatch.recordUnits(10, 9);
        assertFalse(mismatch.build().isItemCountConserved());
        assertTrue(mismatch.build().formatSummary().contains("MISMATCH!"));

        MigrationReport.Builder scoped = MigrationReport.builder(false)
            .scope("all (online players + loaded chunks)")
            .blockScanEnabled(false);
        scoped.recordPlayerScanned();
        scoped.recordChunkScanned();
        scoped.recordChunkSkipped("unreadable");
        scoped.recordBlockFailed("ia:ore", "world@1,64,2", "pre-validation failed");
        scoped.recordFurnitureFailed("ia:chair", "world@3,64,4", "placement failed (restored=true)");
        MigrationReport scopedReport = scoped.build();
        assertTrue(scopedReport.hasFailures());
        assertEquals(1, scopedReport.playersScanned());
        assertEquals(1, scopedReport.chunksScanned());
        assertEquals(1, scopedReport.chunksSkipped());
        assertEquals(1, scopedReport.blocksFailed());
        assertEquals(1, scopedReport.furnitureFailed());
        String scopedSummary = scopedReport.formatSummary();
        assertTrue(scopedSummary.contains("blockScan=disabled"));
        assertTrue(scopedSummary.contains("/ma rollback"));
        assertTrue(scopedSummary.contains("world@1,64,2"));
        assertTrue(scopedSummary.contains("restored=true"));
    }

    @Test
    void buildDiffCalculatorDetectsAddedRemovedModifiedAutoUpdateAndBreakingWarnings(@TempDir Path tempDir)
        throws IOException {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        BuildStore store = new BuildStore(tempDir.resolve("builds"));
        Path packs = tempDir.resolve("packs");
        Path imports = tempDir.resolve("imports");
        Path pack = packs.resolve("demo");
        Files.createDirectories(pack.resolve("textures/item"));
        Files.write(pack.resolve("textures/item/a.png"), PNG_A);
        Files.write(pack.resolve("textures/item/b.png"), PNG_A);
        Files.writeString(pack.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              sword:
                material: DIAMOND_SWORD
                display_name: "Sword v1"
                texture: item/a
              legacy:
                material: PAPER
                display_name: "Legacy"
                texture: item/b
            """);

        DeterministicPackBuilder.BuildResult r1 = builder.build(packs, imports, "b-1");
        assertTrue(r1.success(), () -> r1.validation().formatReport());
        BuildStore.StoredBuild b1 = store.saveStaged("b-1", r1);

        // Build 2: modify sword name + texture, remove legacy, add shield + recipe referencing removed item
        Files.write(pack.resolve("textures/item/a.png"), PNG_B);
        Files.write(pack.resolve("textures/item/c.png"), PNG_A);
        Files.writeString(pack.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              sword:
                material: DIAMOND_SWORD
                display_name: "Sword v2"
                texture: item/a
              shield:
                material: SHIELD
                display_name: "Shield"
                texture: item/c
            recipes:
              bad_legacy:
                type: shapeless
                result: demo:legacy
                ingredients:
                  - PAPER
            """);

        DeterministicPackBuilder.BuildResult r2 = builder.build(packs, imports, "b-2");
        assertTrue(r2.success(), () -> r2.validation().formatReport());
        BuildStore.StoredBuild b2 = store.saveStaged("b-2", r2);

        // Initial diff from null active build
        BuildDiffCalculator.BuildDiff initial = BuildDiffCalculator.diff(null, b1);
        assertNull(initial.fromBuildId());
        assertEquals(List.of("demo:legacy", "demo:sword"), initial.addedItems());
        assertTrue(initial.removedItems().isEmpty());
        assertTrue(initial.hasChanges());

        // Incremental diff b1 -> b2
        BuildDiffCalculator.BuildDiff diff = BuildDiffCalculator.diff(b1, b2);
        assertEquals("b-1", diff.fromBuildId());
        assertEquals("b-2", diff.toBuildId());
        assertEquals(List.of("demo:shield"), diff.addedItems());
        assertEquals(List.of("demo:legacy"), diff.removedItems());
        assertEquals(1, diff.modifiedItems().size());
        BuildDiffCalculator.ItemChange swordChange = diff.modifiedItems().get(0);
        assertEquals("demo:sword", swordChange.id());
        assertTrue(swordChange.changedFields().contains("displayName"));
        assertTrue(swordChange.triggersAutoUpdate());
        assertFalse(diff.addedFiles().isEmpty());
        assertFalse(diff.modifiedFiles().isEmpty());
        assertTrue(diff.breakingWarnings().stream().anyMatch(w -> w.contains("demo:legacy")));
        assertTrue(diff.breakingWarnings().stream().anyMatch(w -> w.contains("bad_legacy")));

        String summary = diff.formatSummary();
        assertTrue(summary.contains("b-1 -> b-2"));
        assertTrue(summary.contains("[auto-update]"));
        assertTrue(summary.contains("Warnings"));
    }

    @Test
    void conflictScannerCategorizesBucketsCorrectly() {
        ValidationResult result = new ValidationResult(List.of(
            ValidationIssue.error(ErrorCodes.E_ID_DUPLICATE, "a.yml", "items.foo", "dup id"),
            ValidationIssue.error(ErrorCodes.E_CONFLICT_PATH, "a.zip", "assets/a.png", "path clash"),
            ValidationIssue.error(ErrorCodes.E_CASE_CONFLICT, "b.zip", "assets/A.png", "case clash"),
            ValidationIssue.error(ErrorCodes.E_SOUND_CONFLICT, "sounds.yml", "s1", "sound clash"),
            ValidationIssue.error(ErrorCodes.E_FONT_CONFLICT, "fonts.yml", "f1", "font clash"),
            ValidationIssue.error(ErrorCodes.E_TEXTURE_MISSING, "a.yml", "items.bar", "missing tex"),
            ValidationIssue.warning(ErrorCodes.W_MULTIPLE_ATLASES, "atlases.json", "atlases", "multiple atlases"),
            ValidationIssue.warning(ErrorCodes.W_PACK_FORMAT_DRIFT, "pack.mcmeta", "pack_format", "drift")
        ));

        PackConflictScanner.ConflictReport report = PackConflictScanner.categorize(result);
        assertTrue(report.hasConflicts());
        assertEquals(1, report.idConflicts().size());
        assertEquals(2, report.pathConflicts().size());
        assertEquals(1, report.soundConflicts().size());
        assertEquals(1, report.fontConflicts().size());
        assertEquals(1, report.atlasWarnings().size());
        assertEquals(1, report.otherErrors().size());
        assertEquals(1, report.otherWarnings().size());
        assertEquals(6, report.totalErrors());
        assertEquals(2, report.totalWarnings());

        String summary = report.formatSummary();
        assertTrue(summary.contains("Errors: 6"));
        assertTrue(summary.contains("Warnings: 2"));
        assertTrue(summary.contains("W_MULTIPLE_ATLASES"));

        PackConflictScanner.ConflictReport clean = PackConflictScanner.categorize(ValidationResult.ok());
        assertFalse(clean.hasConflicts());
        assertEquals(0, clean.totalErrors());
    }
}
