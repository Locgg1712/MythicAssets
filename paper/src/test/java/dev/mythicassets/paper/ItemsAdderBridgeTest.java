package dev.mythicassets.paper;

import dev.mythicassets.paper.bridge.ItemsAdderBridge;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemsAdderBridgeTest {

    @Test
    void failsGracefullyWhenItemsAdderPluginIsDisabled() {
        ItemsAdderBridge bridge = new ItemsAdderBridge(() -> false);
        assertFalse(bridge.isAvailable());
        assertTrue(bridge.resolveItem("demo:ruby").isEmpty());
        assertTrue(bridge.listKnownIds().isEmpty());
    }
}
