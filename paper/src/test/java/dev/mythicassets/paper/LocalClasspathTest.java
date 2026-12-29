package dev.mythicassets.paper;

import dev.mythicassets.paper.bridge.ItemsAdderBridge;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class LocalClasspathTest {

    @Test
    void itemsAdderBridgeGracefullyInactiveWhenPluginDisabled() {
        ItemsAdderBridge bridge = new ItemsAdderBridge(() -> false);
        assertFalse(bridge.isAvailable());
        assertEquals(Optional.empty(), bridge.resolveItem("demo:item"));
        assertEquals(Set.of(), bridge.listKnownIds());
        assertEquals(Set.of(), bridge.listKnownBlockIds());
        assertFalse(bridge.isCustomBlockId("demo:block"));
        assertEquals(Set.of(), bridge.listKnownFurnitureIds());
        assertEquals(Optional.empty(), bridge.resolveFontImageGlyph("demo:star"));
        assertEquals(Set.of(), bridge.listKnownFontImageIds());
        assertEquals(Optional.empty(), bridge.identifyItem(null));
        assertEquals(Optional.empty(), bridge.identifyPlacedBlock(null));
        assertFalse(bridge.removePlacedBlock(null));
        assertEquals(Optional.empty(), bridge.identifySpawnedFurniture(null));
        assertFalse(bridge.removeSpawnedFurniture(null));
        assertFalse(bridge.placeBlock("demo:block", null));
        assertFalse(bridge.spawnFurniture("demo:chair", null));
    }

    @Test
    void localTargetJarIsLoadableWhenPresent() throws ReflectiveOperationException {
        String libsDirProp = System.getProperty("mythicassets.localLibsDir", "");
        Path targetJar = libsDirProp.isBlank() ? Path.of("missing") : Path.of(libsDirProp, "target.jar");

        Assumptions.assumeTrue(
            Files.isRegularFile(targetJar),
            "Optional local-libs/target.jar not present; skipping local classpath check."
        );

        ClassLoader cl = getClass().getClassLoader();
        Class<?> customStack = Class.forName("dev.lone.itemsadder.api.CustomStack", false, cl);
        assertEquals("dev.lone.itemsadder.api.CustomStack", customStack.getName());
        assertNotNull(customStack.getMethod("getInstance", String.class));
        assertNotNull(customStack.getMethod("getItemStack"));
        assertNotNull(customStack.getMethod("getNamespacedIdsInRegistry"));
        assertNotNull(customStack.getMethod("byItemStack", org.bukkit.inventory.ItemStack.class));
        assertNotNull(customStack.getMethod("getNamespacedID"));

        Class<?> customBlock = Class.forName("dev.lone.itemsadder.api.CustomBlock", false, cl);
        assertNotNull(customBlock.getMethod("getNamespacedIdsInRegistry"));
        assertNotNull(customBlock.getMethod("isInRegistry", String.class));
        assertNotNull(customBlock.getMethod("byAlreadyPlaced", org.bukkit.block.Block.class));
        assertNotNull(customBlock.getMethod("remove", org.bukkit.Location.class));
        assertNotNull(customBlock.getMethod("place", String.class, org.bukkit.Location.class));

        Class<?> customFurniture = Class.forName("dev.lone.itemsadder.api.CustomFurniture", false, cl);
        assertNotNull(customFurniture.getMethod("getNamespacedIdsInRegistry"));
        assertNotNull(customFurniture.getMethod("byAlreadySpawned", org.bukkit.entity.Entity.class));
        assertNotNull(customFurniture.getMethod("remove", org.bukkit.entity.Entity.class, boolean.class));
        assertNotNull(customFurniture.getMethod("spawnPreciseNonSolid", String.class, org.bukkit.Location.class));
        assertNotNull(customFurniture.getMethod("spawn", String.class, org.bukkit.block.Block.class));

        Class<?> fontWrapper = Class.forName("dev.lone.itemsadder.api.FontImages.FontImageWrapper", false, cl);
        assertNotNull(fontWrapper.getMethod("instance", String.class));
        assertNotNull(fontWrapper.getMethod("exists"));
        assertNotNull(fontWrapper.getMethod("getString"));
        assertNotNull(fontWrapper.getMethod("getNamespacedIdsInRegistry"));
    }
}
