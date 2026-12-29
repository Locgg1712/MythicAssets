import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import java.nio.file.Files;
import java.nio.file.Path;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/**
 * Standalone diagnostic for the core JAR. Each case uses its own new directory.
 * Layouts from https://wiki.itemsadder.com/plugin-usage/beginners/configs-and-resourcepack
 * Minimal block from https://wiki.itemsadder.com/adding-content/blocks/entity-blocks
 */
public class ItemsAdderImportProbe {
    private static final String NS = "my_entity_blocks";
    private static final String[] LAYOUTS = {
        "", "resourcepack/assets/" + NS, "resourcepack/" + NS, "assets/" + NS, NS
    };
    private static final String BLOCK = """
        info:
          namespace: my_entity_blocks

        items:
          ruby_block:
            name: Ruby Block

            graphics:
              texture: block/ruby_block

            behaviours:
              block:
                placed_model:
                  type: ENTITY
                  break_particles: ITEM
        """;
    private static final String ITEM = BLOCK.substring(0, BLOCK.indexOf("    behaviours:"));

    private static void test(Path root, String variant, int layout, String config) throws Exception {
        Path top = root.resolve(variant + "-" + layout);
        Path ia = top.resolve("ItemsAdder");
        Path ns = ia.resolve("contents").resolve(NS);
        Path yaml = ns.resolve("configs/blocks.yml");
        Files.createDirectories(yaml.getParent());
        Files.writeString(yaml, config);
        Path png = ns.resolve(LAYOUTS[layout - 1]).resolve("textures/block/ruby_block.png");
        Files.createDirectories(png.getParent());
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < 16; i++) for (int j = 0; j < 16; j++) image.setRGB(i, j, 0xD13446);
        if (!ImageIO.write(image, "png", png.toFile())) throw new IllegalStateException("PNG");
        Path out = top.resolve("MythicAssets/packs");
        Files.createDirectories(out);
        var preview = ItemsAdderImporter.preview(ia, out);
        var apply = ItemsAdderImporter.apply(ia, out);
        Files.writeString(top.resolve("preview.txt"), preview.formatSummary());
        Files.writeString(top.resolve("apply.txt"), apply.formatSummary());
        String result = "skipped,-,-";
        if (apply.applied()) {
            var builder = new DeterministicPackBuilder(PackFormatConfig.UNVERIFIED,
                    DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT);
            var built = builder.build(out, top.resolve("imports"), "trial");
            Files.writeString(top.resolve("validation.txt"), built.validation().formatReport());
            result = built.success() ? "ok," + built.snapshot().items().size() + "," +
                    built.snapshot().blocks().size() : "failed,-,-";
        }
        System.out.printf("%s,%d,%d,%d,%d,%b,%s%n", variant, layout, preview.missingAssets().size(),
                preview.unsupportedFields().size(), preview.warnings().size(), apply.applied(), result);
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Path.of("."), "probe-");
        System.err.println(root);
        System.out.println("case,layout,missing,unsupported,warnings,applied,build,items,blocks");
        for (int layout = 1; layout <= LAYOUTS.length; layout++) {
            test(root, "item", layout, ITEM);
            test(root, "entity_block", layout, BLOCK);
        }
        test(root, "specific_properties", 2, BLOCK.replace("behaviours:", "specific_properties:")
                .replace("          break_particles: ITEM\n", ""));
        test(root, "disabled_item", 2, ITEM.replace("name: Ruby Block",
                "name: Ruby Block\n    enabled: false"));
    }
}
