package dev.mythicassets.core;

import dev.mythicassets.core.model.AssetId;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("contract")
class AssetIdTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "shadowmancer:orb",
        "shadowmancer:item/orb",
        "shadowmancer:shadow_burst_cast",
        "pack-1.0:items/sub_dir/gem.v2"
    })
    void parsesValidAssetIds(String raw) {
        AssetId id = AssetId.parse(raw);
        assertEquals(raw, id.asString());
        assertEquals(raw, id.toString());
    }

    @Test
    void constructsFromNamespaceAndPath() {
        AssetId id = AssetId.of("shadowmancer", "item/orb");
        assertEquals("shadowmancer", id.namespace());
        assertEquals("item/orb", id.path());
        assertEquals("shadowmancer:item/orb", id.asString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "   ",
        "orb",
        ":orb",
        "shadowmancer:",
        "a:b:c",
        "Shadowmancer:orb",
        "shadowmancer:Orb",
        "shadowmancer:/item/orb",
        "shadowmancer:item/orb/",
        "shadowmancer:item//orb",
        "shadowmancer:./orb",
        "shadowmancer:../orb",
        "shadowmancer:item/../orb",
        "shadowmancer:item/.",
        "shadowmancer:item\\orb",
        ".:orb",
        "..:orb",
        "shadowmancer:orb item"
    })
    void rejectsInvalidAssetIds(String raw) {
        assertThrows(IllegalArgumentException.class, () -> AssetId.parse(raw));
    }
}
