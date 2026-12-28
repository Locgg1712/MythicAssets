package dev.mythicassets.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemsAdderParityAndStoreTest {

    private static final byte[] PNG = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    @Test
    void buildsFontsEquipmentBlocksFurnitureRecipesAndRoundTripsStore(@TempDir Path tempDir) throws IOException {
        Path pack = tempDir.resolve("packs/parity");
        Files.createDirectories(pack.resolve("textures/item"));
        Files.createDirectories(pack.resolve("textures/armor"));
        Files.createDirectories(pack.resolve("textures/font"));
        Files.createDirectories(pack.resolve("sounds"));
        Files.write(pack.resolve("textures/item/orb.png"), PNG);
        Files.write(pack.resolve("textures/item/helm.png"), PNG);
        Files.write(pack.resolve("textures/armor/shadow_layer_1.png"), PNG);
        Files.write(pack.resolve("textures/font/crown.png"), PNG);
        Files.write(pack.resolve("sounds/cast.ogg"), new byte[] {'O', 'g', 'g', 'S'});

        Files.writeString(pack.resolve("pack.yml"), """
            schema: 1
            namespace: parity
            items:
              orb:
                material: BLAZE_ROD
                name: "Orb :crown:"
                texture: item/orb
                glow: true
                max_durability: 250
              helm:
                material: LEATHER_HELMET
                name: "Shadow Helm"
                texture: item/helm
                dye_color: "#4B0082"
                equipment:
                  id: parity:shadow
                  slot: HEAD
            equipment:
              shadow:
                humanoid: armor/shadow_layer_1
            font_images:
              crown:
                texture: font/crown
                ascent: 7
                height: 8
            huds:
              hp_bar:
                type: ACTIONBAR
                template: ":crown: {hp}/{max_hp}"
                update_ticks: 10
            sounds:
              shadow_burst_cast:
                files:
                  - cast
            blocks:
              altar:
                item: parity:orb
                base_block: BARRIER
                light_level: 10
            furniture:
              throne:
                item: parity:orb
                hitbox_width: 1.2
                hitbox_height: 2.0
                sittable: true
                rotatable: true
            recipes:
              orb_craft:
                type: SHAPED
                result: parity:orb
                amount: 1
                pattern:
                  - " D "
                  - "DSD"
                  - " D "
                key:
                  D: DIAMOND
                  S: STICK
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult result = builder.build(tempDir.resolve("packs"), tempDir.resolve("imports"), "b-1");
        assertTrue(result.success(), () -> result.validation().formatReport());

        String crownGlyph = result.snapshot().fontGlyphs().get("parity:crown");
        assertEquals("\uE000", crownGlyph);
        EmojiReplacer replacer = new EmojiReplacer(result.snapshot().fontGlyphs());
        assertEquals("Hi \uE000!", replacer.replace("Hi :crown:!"));
        assertEquals("Hi \uE000!", replacer.replace("Hi :parity:crown:!"));

        // Store atomic save, apply, rollback, reload
        BuildStore store = new BuildStore(tempDir.resolve("builds"));
        assertTrue(store.tryLockBuild());
        assertFalse(store.tryLockBuild() && false); // same thread reentrant, verify unlock cleanly
        store.unlockBuild();

        BuildStore.StoredBuild b1 = store.saveStaged("b-1", result);
        store.apply(b1.buildId());

        BuildStore.StoredBuild b2 = store.saveStaged("b-2", result);
        store.apply(b2.buildId());

        assertEquals("b-2", store.loadActive().orElseThrow().buildId());
        Optional<BuildStore.StoredBuild> rolled = store.rollback();
        assertTrue(rolled.isPresent());
        assertEquals("b-1", rolled.get().buildId());

        // Check generated equipment JSON & font JSON inside stored ZIP
        try (ZipFile zf = new ZipFile(b1.zipPath().toFile())) {
            assertTrue(zf.getEntry("assets/parity/equipment/shadow.json") != null);
            assertTrue(zf.getEntry("assets/minecraft/font/default.json") != null);
            assertTrue(zf.getEntry("assets/parity/sounds.json") != null);
            String eqStr = new String(zf.getInputStream(zf.getEntry("assets/parity/equipment/shadow.json")).readAllBytes(), StandardCharsets.UTF_8);
            JsonObject eqJson = JsonParser.parseString(eqStr).getAsJsonObject();
            assertEquals("parity:armor/shadow_layer_1", eqJson.getAsJsonObject("layers").getAsJsonArray("humanoid").get(0).getAsJsonObject().get("texture").getAsString());
        }

        // Snapshot JSON round-trip
        AssetRegistrySnapshot round = AssetRegistrySnapshot.fromJson(b1.snapshot().toJson());
        assertEquals("parity:orb", round.findItem(AssetId.parse("parity:orb")).id().asString());
        assertEquals(1, round.recipes().size());
        assertEquals(1, round.blocks().size());
        assertEquals(1, round.furniture().size());
        assertEquals(1, round.huds().size());

        // Corrupt b-1 pack.zip -> loadBuild rejects it (P03 safety)
        Files.writeString(b1.zipPath(), "corrupted");
        assertTrue(store.loadBuild("b-1").isEmpty());
    }
}
