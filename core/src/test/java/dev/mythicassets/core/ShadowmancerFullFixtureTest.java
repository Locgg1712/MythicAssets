package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.BehaviorSpec;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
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

            // Verify every item's Paper item_model key resolves to an actual items/*.json and model ref in the ZIP
            for (var item : res.snapshot().items().values()) {
                var modelKey = item.itemModelKey();
                String itemDefPath = "assets/" + modelKey.namespace() + "/items/" + modelKey.path() + ".json";
                var entry = zf.getEntry(itemDefPath);
                assertNotNull(entry, "Missing item definition JSON for " + item.id() + ": " + itemDefPath);
                String json = new String(zf.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
                String ref = com.google.gson.JsonParser.parseString(json).getAsJsonObject()
                    .getAsJsonObject("model").get("model").getAsString();
                var refId = dev.mythicassets.core.model.AssetId.parse(ref);
                String refPath = "assets/" + refId.namespace() + "/models/" + refId.path() + ".json";
                assertNotNull(zf.getEntry(refPath), "Missing referenced model JSON for " + item.id() + ": " + refPath);
            }

            var staff = res.snapshot().findItem(dev.mythicassets.core.model.AssetId.parse("shadowmancer_full:shadow_staff"));
            assertNotNull(staff);
            assertEquals("shadowmancer_full:shadow_staff", staff.itemModelKey().asString());
            assertEquals("shadowmancer_full:item/shadow_staff", staff.modelAssetKey().asString());
            var cast = staff.behaviors().getFirst();
            assertEquals(BehaviorSpec.Trigger.RIGHT_CLICK, cast.trigger());
            assertEquals(1500L, cast.cooldownMs());
            assertEquals("shadowmancer_full:shadow_burst_cast", cast.sound());
            assertTrue(res.snapshot().sounds().containsKey(cast.sound()));
            assertEquals(3, res.snapshot().effects().size());
            assertEquals("shadowmancer_full:shadow_ring", cast.effect());
            assertEquals("shadowmancer_full:shadow_impact", cast.impactEffect());
            assertEquals("shadowmancer_full:shadow_trail", cast.missEffect());
            assertTrue(res.snapshot().effects().containsKey(cast.effect()));
            assertTrue(res.snapshot().effects().containsKey(cast.impactEffect()));
            assertTrue(res.snapshot().effects().containsKey(cast.missEffect()));

            assertEquals(1, res.snapshot().bosses().size());
            var boss = res.snapshot().bosses().get("shadowmancer_full:shadow_knight");
            assertNotNull(boss);
            assertEquals("shadowmancer_full:shadow_altar", boss.ritual().altarBlockId().asString());
            assertEquals("shadowmancer_full:orb", boss.ritual().catalystItemId().asString());
            assertEquals(2, boss.attacks().size());
            assertEquals(1, boss.phases().size());
            assertEquals(1, res.snapshot().emotes().size());
            assertTrue(res.snapshot().emotes().containsKey("shadowmancer_full:shadow_bow"));
            assertEquals(1, res.snapshot().cosmetics().size());
            assertTrue(res.snapshot().cosmetics().containsKey("shadowmancer_full:shadow_crown"));
            assertEquals(1, res.snapshot().pets().size());
            assertTrue(res.snapshot().pets().containsKey("shadowmancer_full:void_raven"));
            assertEquals(1, res.snapshot().mounts().size());
            assertTrue(res.snapshot().mounts().containsKey("shadowmancer_full:duskfang"));
        }
    }
}
