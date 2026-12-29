package dev.mythicassets.paper;

import dev.mythicassets.core.PackFormatConfig;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import dev.mythicassets.paper.hud.HudManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class HudAndLifecycleContractTest {

    @Test
    void hudTickSchedulingHandlesArbitraryIntervalsWithoutModuloSkips() {
        for (int interval : new int[] {5, 15, 20, 25}) {
            assertTrue(HudManager.shouldRenderTick(5L, null, interval));
            assertFalse(HudManager.shouldRenderTick(5L, 5L, interval));
            assertFalse(HudManager.shouldRenderTick(5L + interval - 1L, 5L, interval));
            assertTrue(HudManager.shouldRenderTick(5L + interval, 5L, interval));
        }
    }

    @Test
    void buildStorePreservesPreviousActiveBuildOnCorruptedApplyAndLocksConcurrently(@TempDir Path temp) throws Exception {
        Path packsDir = temp.resolve("packs");
        Path importsDir = temp.resolve("imports");
        Path buildsDir = temp.resolve("builds");
        Path sampleDir = packsDir.resolve("sample");
        Files.createDirectories(sampleDir.resolve("textures/item"));
        Files.createDirectories(importsDir);

        Files.writeString(sampleDir.resolve("pack.yml"), """
            schema: 1
            namespace: sample
            items:
              orb:
                material: BLAZE_ROD
                name: "Orb"
                texture: item/orb
            """);
        // Tiny valid 1x1 PNG bytes
        byte[] png = new byte[] {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte) 0xC4, (byte) 0x89,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x44, 0x41, 0x54,
            0x78, (byte) 0x9C, 0x63, 0x60, 0x60, 0x60, 0x60, 0x00, 0x00, 0x00, 0x05, 0x00, 0x01,
            0x5E, (byte) 0xF3, 0x2A, 0x3A,
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            (byte) 0xAE, 0x42, 0x60, (byte) 0x82
        };
        Files.write(sampleDir.resolve("textures/item/orb.png"), png);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, new DefaultMaterialCatalog(), ZipSafetyLimits.DEFAULT
        );
        BuildStore store = new BuildStore(buildsDir);

        // Single-flight lock contract (P04)
        assertTrue(store.tryLockBuild());
        assertFalse(store.tryLockBuild());
        store.unlockBuild();
        assertTrue(store.tryLockBuild());
        store.unlockBuild();

        // Save and apply a valid build
        DeterministicPackBuilder.BuildResult r1 = builder.build(packsDir, importsDir, "b-1");
        assertTrue(r1.success());
        store.saveStaged("b-1", r1);
        store.apply("b-1");
        assertEquals("b-1", store.loadActive().orElseThrow().buildId());

        // Stage a second build, corrupt its ZIP, verify apply fails and b-1 stays active (P03)
        DeterministicPackBuilder.BuildResult r2 = builder.build(packsDir, importsDir, "b-2");
        assertTrue(r2.success());
        BuildStore.StoredBuild staged2 = store.saveStaged("b-2", r2);
        Files.writeString(staged2.zipPath(), "corrupted-bytes");

        assertThrows(Exception.class, () -> store.apply("b-2"));
        assertEquals("b-1", store.loadActive().orElseThrow().buildId());
    }
}
