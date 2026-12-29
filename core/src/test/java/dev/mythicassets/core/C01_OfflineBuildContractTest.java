package dev.mythicassets.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class C01_OfflineBuildContractTest {

    @Test
    void minimalShadowmancerFixtureProducesExactFourEntryZip(@TempDir Path tempDir) throws IOException {
        Path packsDir = tempDir.resolve("packs");
        Path src = Path.of("..", "fixtures", "packs", "shadowmancer");
        Path dst = packsDir.resolve("shadowmancer");
        try (var walk = Files.walk(src)) {
            for (Path p : walk.toList()) {
                Path target = dst.resolve(src.relativize(p));
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(p, target);
                }
            }
        }

        Path outZip = tempDir.resolve("pack.zip");
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );

        DeterministicPackBuilder.BuildResult result = builder.buildToFile(packsDir, tempDir.resolve("imports"), "b-c01", outZip);
        assertTrue(result.success(), () -> result.validation().formatReport());

        Set<String> names = new TreeSet<>();
        try (ZipFile zf = new ZipFile(outZip.toFile())) {
            zf.stream().map(ZipEntry::getName).forEach(names::add);

            assertEquals(Set.of(
                "pack.mcmeta",
                "assets/shadowmancer/items/orb.json",
                "assets/shadowmancer/models/item/orb.json",
                "assets/shadowmancer/textures/item/orb.png"
            ), names);

            String itemJsonStr = new String(zf.getInputStream(zf.getEntry("assets/shadowmancer/items/orb.json")).readAllBytes(), StandardCharsets.UTF_8);
            JsonObject itemJson = JsonParser.parseString(itemJsonStr).getAsJsonObject();
            assertEquals("shadowmancer:item/orb", itemJson.getAsJsonObject("model").get("model").getAsString());

            String modelJsonStr = new String(zf.getInputStream(zf.getEntry("assets/shadowmancer/models/item/orb.json")).readAllBytes(), StandardCharsets.UTF_8);
            JsonObject modelJson = JsonParser.parseString(modelJsonStr).getAsJsonObject();
            assertEquals("shadowmancer:item/orb", modelJson.getAsJsonObject("textures").get("layer0").getAsString());

            String mcmetaStr = new String(zf.getInputStream(zf.getEntry("pack.mcmeta")).readAllBytes(), StandardCharsets.UTF_8);
            JsonObject packMeta = JsonParser.parseString(mcmetaStr).getAsJsonObject().getAsJsonObject("pack");
            assertEquals(46, packMeta.get("pack_format").getAsInt());
            assertEquals(46, packMeta.get("min_format").getAsInt());
            assertEquals(104, packMeta.get("max_format").getAsInt());
            assertEquals(46, packMeta.getAsJsonArray("supported_formats").get(0).getAsInt());
            assertEquals(104, packMeta.getAsJsonArray("supported_formats").get(1).getAsInt());
        }
    }
}
