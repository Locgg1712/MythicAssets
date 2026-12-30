package dev.mythicassets.core;

import com.google.gson.JsonParser;
import dev.mythicassets.core.author.ThemePaletteSwapper;
import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.bbmodel.PropStateMachine;
import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for v2.0.1 core fixes: MA-09 (R09a/R09b), MA-01 (R01a/R01b),
 * MA-06 (PropStateMachine.needsTick), and MA-08 (unit-scale BbModelCompiler output).
 */
@Tag("contract")
class V201RegressionCoreTest {

    private static final byte[] PNG = new byte[] {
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

    private static Path resolveFixture(String name) {
        Path rel = Path.of("..", "fixtures", "packs", name);
        return Files.isDirectory(rel) ? rel : Path.of("fixtures", "packs", name);
    }

    @Test
    void r09aDictionaryOnlySourceNeverOverwritesExistingPack(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path common = packs.resolve("_common");
        Files.createDirectories(common.resolve("textures/item"));
        Files.write(common.resolve("textures/item/ruby_block.png"), PNG);
        String originalYml = """
            schema: 1
            namespace: _common
            items:
              ruby_block:
                material: PAPER
                texture: item/ruby_block
            """;
        Files.writeString(common.resolve("pack.yml"), originalYml);

        Path ia = tmp.resolve("ItemsAdder");
        Path cfg = ia.resolve("contents/demo/configs");
        Files.createDirectories(cfg);
        Files.writeString(cfg.resolve("demo.yml"), """
            info:
              namespace: _common
            dictionary:
              demo: hello
            """);

        // Preview, normal, strict, overwrite, and strict+overwrite must ALL preserve _common:ruby_block
        var preview = ItemsAdderImporter.preview(ia, packs);
        assertEquals(List.of("_common"), preview.skippedEmptyNamespaces());
        assertFalse(preview.generatedPackYmlPreview().containsKey("_common"));
        assertFalse(preview.unsupportedFields().isEmpty());

        for (ItemsAdderImporter.ImportOptions opts : List.of(
            new ItemsAdderImporter.ImportOptions(false, false, Map.of()),
            new ItemsAdderImporter.ImportOptions(false, true, Map.of()),
            new ItemsAdderImporter.ImportOptions(true, false, Map.of()),
            new ItemsAdderImporter.ImportOptions(true, true, Map.of())
        )) {
            var res = ItemsAdderImporter.apply(ia, packs, opts);
            assertFalse(res.applied(), "Must never apply empty dictionary-only namespace with " + opts);
            assertEquals(originalYml, Files.readString(common.resolve("pack.yml")));
        }

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        var built = builder.build(packs, tmp.resolve("imports"), "b-r09a");
        assertTrue(built.success());
        assertTrue(built.snapshot().items().containsKey("_common:ruby_block"));
    }

    @Test
    void r09bMixedPartialOverwriteGuardAndMultiNamespaceRollback(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        Path existing = packs.resolve("mix");
        Files.createDirectories(existing.resolve("textures/item"));
        Files.write(existing.resolve("textures/item/old_sword.png"), PNG);
        Files.write(existing.resolve("textures/item/new_gem.png"), PNG);
        String existingYml = """
            schema: 1
            namespace: mix
            items:
              old_sword:
                material: IRON_SWORD
                texture: item/old_sword
            """;
        Files.writeString(existing.resolve("pack.yml"), existingYml);

        // Source has valid item + unsupported dictionary in same namespace 'mix'
        Path ia = tmp.resolve("ItemsAdder");
        Path cfg = ia.resolve("contents/mix/configs");
        Path tex = ia.resolve("contents/mix/resourcepack/assets/mix/textures/item");
        Files.createDirectories(cfg);
        Files.createDirectories(tex);
        Files.write(tex.resolve("new_gem.png"), PNG);
        Files.writeString(cfg.resolve("mix.yml"), """
            info:
              namespace: mix
            dictionary:
              greeting: hi
            items:
              new_gem:
                resource:
                  material: DIAMOND
                  generate: true
                  textures: [item/new_gem.png]
            """);

        // Blocked by partial-overwrite guard unless allowPartialOverwrite=true
        var blocked = ItemsAdderImporter.apply(ia, packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), false));
        assertFalse(blocked.applied());
        assertTrue(blocked.droppedExistingIds().contains("items:mix:old_sword"));
        assertEquals(existingYml, Files.readString(existing.resolve("pack.yml")));

        // Add second namespace 'zz_second' and simulate mid-commit write failure on 'zz_second'
        Path cfg2 = ia.resolve("contents/zz_second/configs");
        Path tex2 = ia.resolve("contents/zz_second/resourcepack/assets/zz_second/textures/item");
        Files.createDirectories(cfg2);
        Files.createDirectories(tex2);
        Files.write(tex2.resolve("coin.png"), PNG);
        Files.writeString(cfg2.resolve("coin.yml"), """
            info:
              namespace: zz_second
            items:
              coin:
                resource:
                  material: GOLD_NUGGET
                  generate: true
                  textures: [item/coin.png]
            """);

        var rollbackPreview = ItemsAdderImporter.preview(ia, packs);
        var failed = dev.mythicassets.core.importer.ItemsAdderImporterRollbackAccess.runWithFailOnNthMove(
            ia, packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), true, rollbackPreview.planFingerprint()), 3
        );
        assertFalse(failed.applied());
        assertEquals(existingYml, Files.readString(existing.resolve("pack.yml")), "First namespace must roll back cleanly");
        assertFalse(Files.exists(packs.resolve("zz_second")));
    }

    @Test
    void r01aAndR01bRecolorDraftActivationNamespaceRewriteAndOverlapGuards(@TempDir Path tmp) throws IOException {
        Path srcFixture = resolveFixture("shadowmancer_full");
        Path packs = tmp.resolve("packs");
        Path drafts = tmp.resolve("drafts");
        Path backups = tmp.resolve("backups");
        Path shadowActive = packs.resolve("shadowmancer_full");

        // Copy fixture into active packs/
        var init = ThemePaletteSwapper.recolorPack(srcFixture, shadowActive, Map.of("#010101", "#010101"), false);
        assertTrue(init.success(), init.message());

        // R01b: reject same-parent sibling without --namespace, self, child, parent, and file target
        assertFalse(ThemePaletteSwapper.recolorPack(shadowActive, packs.resolve("ice_dup"),
            ThemePaletteSwapper.ThemePreset.ICE.colors(), false).success());
        assertFalse(ThemePaletteSwapper.recolorPack(shadowActive, shadowActive,
            ThemePaletteSwapper.ThemePreset.ICE.colors(), true).success());
        assertFalse(ThemePaletteSwapper.recolorPack(shadowActive, shadowActive.resolve("child"),
            ThemePaletteSwapper.ThemePreset.ICE.colors(), true).success());
        assertFalse(ThemePaletteSwapper.recolorPack(shadowActive, packs,
            ThemePaletteSwapper.ThemePreset.ICE.colors(), true).success());
        Path fileTarget = tmp.resolve("file.txt");
        Files.writeString(fileTarget, "keep");
        assertFalse(ThemePaletteSwapper.recolorPack(shadowActive, fileTarget,
            ThemePaletteSwapper.ThemePreset.ICE.colors(), true).success());

        // R01a: recolor into drafts/ keeps active build clean (0 E_ID_DUPLICATE)
        Path iceDraft = drafts.resolve("shadowmancer_ice");
        var draftRes = ThemePaletteSwapper.recolorPack(shadowActive, iceDraft,
            ThemePaletteSwapper.ThemePreset.ICE.colors(), false);
        assertTrue(draftRes.success(), draftRes.message());

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        var builtBefore = builder.build(packs, tmp.resolve("imports1"), "b-before");
        assertTrue(builtBefore.success(), () -> builtBefore.validation().formatReport());

        // Activate draft -> backs up active pack and swaps cleanly; restore brings original back
        String origYml = Files.readString(shadowActive.resolve("pack.yml"));
        var act = ThemePaletteSwapper.activateDraft(iceDraft, shadowActive, backups);
        assertTrue(act.success(), act.message());
        assertTrue(Files.readString(shadowActive.resolve("pack.yml")).contains("#38BDF8"));

        var builtIce = builder.build(packs, tmp.resolve("imports2"), "b-ice");
        assertTrue(builtIce.success(), () -> builtIce.validation().formatReport());

        Path backupDir = Files.list(backups).findFirst().orElseThrow();
        assertTrue(ThemePaletteSwapper.restoreBackup(backupDir, shadowActive).success());
        assertEquals(origYml, Files.readString(shadowActive.resolve("pack.yml")));

        // Parallel sibling with explicit --namespace succeeds with zero duplicates!
        var parallel = ThemePaletteSwapper.recolorPack(shadowActive, packs.resolve("shadowmancer_ice_ns"),
            ThemePaletteSwapper.ThemePreset.ICE.colors(), false, "shadowmancer_ice");
        assertTrue(parallel.success(), parallel.message());
        assertTrue(builder.build(packs, tmp.resolve("imports3"), "b-parallel").success());
    }

    @Test
    void r08UnitScaleCompilationAndPropStateMachineNeedsTick() {
        String bbJson = """
            {
              "name": "cube8",
              "resolution": {"width": 16, "height": 16},
              "elements": [{"uuid": "c1", "name": "head", "from": [-4,0,-4], "to": [4,8,4], "faces": {}}],
              "outliner": [{"uuid": "b1", "name": "head", "origin": [0,0,0], "rotation": [0,0,0], "children": ["c1"]}],
              "animations": []
            }
            """;
        var doc = BbModelParser.parse(bbJson, null, "cube8.bbmodel").document();
        var compiled = BbModelCompiler.compile(AssetId.parse("demo:cube8"), doc);
        byte[] headBytes = compiled.files().get("assets/demo/models/bb/cube8/head.json");
        assertNotNull(headBytes);
        var el = JsonParser.parseString(new String(headBytes, StandardCharsets.UTF_8))
            .getAsJsonObject().getAsJsonArray("elements").get(0).getAsJsonObject();
        double width = el.getAsJsonArray("to").get(0).getAsDouble() - el.getAsJsonArray("from").get(0).getAsDouble();
        assertEquals(8.0, width, 1e-6);

        // PropStateMachine.needsTick()
        PropStateMachine gate = PropStateMachine.defaultGate();
        assertFalse(gate.needsTick());
        assertEquals(PropStateMachine.PropState.OPENING, gate.toggle(0L));
        assertTrue(gate.needsTick());
        assertEquals(PropStateMachine.PropState.OPEN, gate.tick(700L));
        assertFalse(gate.needsTick());
    }
}
