package dev.mythicassets.paper;

import dev.mythicassets.paper.bridge.ItemsAdderBridge;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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
}
