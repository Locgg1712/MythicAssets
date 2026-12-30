package dev.mythicassets.core;

import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.loader.PackLoader;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.HudDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class V34MigrationExpansionCoreTest {

    private static void writeFile(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    @Test
    void convertsStaticActionbarAndBossbarHudsAndRejectsEmptyOrDynamicHuds(@TempDir Path tmp) throws IOException {
        Path ia = tmp.resolve("ItemsAdder");
        Path packs = tmp.resolve("packs");
        writeFile(ia.resolve("contents/demo/configs/huds.yml"), """
            info:
              namespace: demo
            huds:
              stamina_bar:
                type: actionbar
                template: "Stamina: %stamina%"
                update_ticks: 10
                enabled: true
              boss_bar:
                type: bossbar
                display_text: "Dragon HP"
                color: RED
                overlay: NOTCHED_10
              empty_hud: {}
              dynamic_hud:
                template: "HP"
                images:
                  - img_1
              missing_template_hud:
                type: actionbar
                update_ticks: 20
            """);

        var preview = ItemsAdderImporter.preview(ia, packs);
        assertEquals(2, preview.convertedCounts().get("huds"));

        // Empty, dynamic, and missing-template HUDs must remain in unsupportedFields
        assertTrue(preview.unsupportedFields().stream().anyMatch(u -> u.fieldPath().equals("huds.empty_hud")));
        assertTrue(preview.unsupportedFields().stream().anyMatch(u -> u.fieldPath().equals("huds.dynamic_hud")));
        assertTrue(preview.unsupportedFields().stream().anyMatch(u -> u.fieldPath().equals("huds.missing_template_hud")));

        var applied = ItemsAdderImporter.apply(ia, packs, false);
        assertTrue(applied.applied());
        assertEquals(2, applied.convertedCounts().get("huds"));

        // Converted pack must pass PackLoader cleanly
        PackLoader loader = new PackLoader(DefaultMaterialCatalog.INSTANCE);
        var loaded = loader.loadAll(packs);
        assertTrue(loaded.issues().stream().noneMatch(i -> i.severity().name().equals("ERROR")),
            "Converted HUD pack should have 0 errors: " + loaded.issues());
        assertEquals(1, loaded.packs().size());
        var huds = loaded.packs().get(0).huds();
        HudDefinition stamina = huds.get(AssetId.parse("demo:stamina_bar"));
        assertNotNull(stamina);
        assertEquals(HudDefinition.HudType.ACTIONBAR, stamina.type());
        assertEquals("Stamina: %stamina%", stamina.template());
        assertEquals(10, stamina.updateTicks());

        HudDefinition boss = huds.get(AssetId.parse("demo:boss_bar"));
        assertNotNull(boss);
        assertEquals(HudDefinition.HudType.BOSSBAR, boss.type());
        assertEquals("Dragon HP", boss.template());
        assertEquals("RED", boss.bossBarColor());
        assertEquals("NOTCHED_10", boss.bossBarOverlay());

        // Checklist reports converted counts and TODO items for unsupported fields
        String checklist = ItemsAdderImporter.formatMigrationChecklist(preview);
        assertTrue(checklist.contains("huds=2"));
        assertTrue(checklist.contains("[TODO]"));
        assertTrue(checklist.contains("huds.empty_hud"));
        assertTrue(checklist.contains("huds.dynamic_hud"));
    }

    @Test
    void formatMigrationChecklistHandlesNullAndCleanReports(@TempDir Path tmp) throws IOException {
        String nullChecklist = ItemsAdderImporter.formatMigrationChecklist(null);
        assertTrue(nullChecklist.contains("[BLOCKED]"));

        Path ia = tmp.resolve("ItemsAdder");
        Path packs = tmp.resolve("packs");
        writeFile(ia.resolve("contents/clean/configs/clean.yml"), """
            info:
              namespace: clean
            huds:
              simple_hud:
                text: "Hello"
            """);
        var report = ItemsAdderImporter.preview(ia, packs);
        assertEquals(1, report.convertedCounts().get("huds"));
        assertTrue(report.unsupportedFields().isEmpty());
        String checklist = ItemsAdderImporter.formatMigrationChecklist(report);
        assertTrue(checklist.contains("[OK]"));
        assertTrue(checklist.contains("huds=1"));
    }

    @Test
    void nonMapOrEmptyTopLevelHudsStaysTopLevelUnsupported(@TempDir Path tmp) throws IOException {
        Path ia = tmp.resolve("ItemsAdder");
        Path packs = tmp.resolve("packs");
        writeFile(ia.resolve("contents/bad/configs/bad.yml"), """
            info:
              namespace: bad
            huds: []
            """);
        var report = ItemsAdderImporter.preview(ia, packs);
        assertEquals(0, report.convertedCounts().get("huds"));
        assertTrue(report.unsupportedFields().stream().anyMatch(u -> "huds".equals(u.fieldPath())));
    }
}
