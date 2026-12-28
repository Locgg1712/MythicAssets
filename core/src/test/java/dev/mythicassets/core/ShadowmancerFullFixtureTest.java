package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShadowmancerFullFixtureTest {

    @Test
    void buildsFullShowcasePackWithAllFeatureTypes(@TempDir Path tempDir) throws IOException {
        Path packsRoot = tempDir.resolve("packs");
        Files.createDirectories(packsRoot);
        Path src = Path.of("..", "fixtures", "packs", "shadowmancer_full");
        Path dst = packsRoot.resolve("shadowmancer_full");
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

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        Path outZip = tempDir.resolve("full.zip");
        DeterministicPackBuilder.BuildResult res = builder.buildToFile(packsRoot, tempDir.resolve("imports"), "b-full", outZip);
        assertTrue(res.success(), () -> res.validation().formatReport());

        assertEquals(6, res.snapshot().items().size());
        assertEquals(1, res.snapshot().equipment().size());
        assertEquals(1, res.snapshot().fontImages().size());
        assertEquals(1, res.snapshot().huds().size());
        assertEquals(1, res.snapshot().sounds().size());
        assertEquals(1, res.snapshot().blocks().size());
        assertEquals(1, res.snapshot().furniture().size());
        assertEquals(1, res.snapshot().recipes().size());

        try (ZipFile zf = new ZipFile(outZip.toFile())) {
            assertNotNull(zf.getEntry("assets/shadowmancer_full/items/orb.json"));
            assertNotNull(zf.getEntry("assets/shadowmancer_full/models/item/shadow_staff.json"));
            assertNotNull(zf.getEntry("assets/shadowmancer_full/equipment/shadow_armor.json"));
            assertNotNull(zf.getEntry("assets/minecraft/font/default.json"));
            assertNotNull(zf.getEntry("assets/shadowmancer_full/sounds.json"));
            assertNotNull(zf.getEntry("assets/shadowmancer_full/sounds/shadow_burst_cast.ogg"));
        }
    }
}
