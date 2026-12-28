package dev.mythicassets.core;

import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemsAdderImporterTest {

    private static final byte[] PNG = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    @Test
    void previewsReportsUnsupportedFieldsAppliesAndBuildsEndToEnd(@TempDir Path tempDir) throws IOException {
        Path iaRoot = tempDir.resolve("ItemsAdder");
        Path ns = iaRoot.resolve("contents/myia");
        Files.createDirectories(ns.resolve("configs"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/textures/item"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/textures/font"));
        Files.createDirectories(ns.resolve("resourcepack/assets/myia/sounds"));
        Files.write(ns.resolve("resourcepack/assets/myia/textures/item/ruby.png"), PNG);
        Files.write(ns.resolve("resourcepack/assets/myia/textures/font/star.png"), PNG);
        Files.write(ns.resolve("resourcepack/assets/myia/sounds/ping.ogg"), new byte[] {'O', 'g', 'g', 'S'});

        Files.writeString(ns.resolve("configs/items.yml"), """
            info:
              namespace: myia
            items:
              ruby:
                display_name: "Ruby Gem"
                resource:
                  material: DIAMOND
                  generate: true
                  textures:
                    - item/ruby.png
                durability:
                  max_custom_durability: 100
                custom_unsupported_flag: 42
            font_images:
              star:
                path: font/star.png
                y_position: 7
                scale_ratio: 8
            sounds:
              ruby_ping:
                path: ping.ogg
            recipes:
              crafting_table:
                ruby_recipe:
                  pattern:
                    - " D "
                    - "DSD"
                    - " D "
                  ingredients:
                    D: DIAMOND
                    S: STICK
                  result:
                    item: myia:ruby
                    amount: 1
            """);

        Path outPacks = tempDir.resolve("out/packs");

        // Dry-run preview must not write anything
        ItemsAdderImporter.ImportReport preview = ItemsAdderImporter.preview(iaRoot);
        assertFalse(preview.applied());
        assertFalse(Files.exists(outPacks));
        assertEquals(1, preview.convertedCounts().get("items"));
        assertEquals(1, preview.convertedCounts().get("font_images"));
        assertEquals(1, preview.convertedCounts().get("sounds"));
        assertEquals(1, preview.convertedCounts().get("recipes"));
        assertTrue(preview.unsupportedFields().stream()
            .anyMatch(u -> u.fieldPath().contains("custom_unsupported_flag")));

        // Apply migration
        ItemsAdderImporter.ImportReport applied = ItemsAdderImporter.apply(iaRoot, outPacks);
        assertTrue(applied.applied());
        assertTrue(Files.isRegularFile(outPacks.resolve("myia/pack.yml")));
        assertTrue(Files.isRegularFile(outPacks.resolve("myia/textures/item/ruby.png")));

        // Feed converted output directly into DeterministicPackBuilder
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult built = builder.build(outPacks, tempDir.resolve("imports"), "b-ia");
        assertTrue(built.success(), () -> built.validation().formatReport());
        assertEquals(1, built.snapshot().items().size());
        assertEquals(1, built.snapshot().fontImages().size());
        assertEquals(1, built.snapshot().sounds().size());
        assertEquals(1, built.snapshot().recipes().size());
    }
}
