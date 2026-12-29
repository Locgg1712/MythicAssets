package dev.mythicassets.core;

import dev.mythicassets.core.model.AssetId;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class FixtureIntegrityTest {

    private static final byte[] PNG_MAGIC = new byte[] {
        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    @Test
    @SuppressWarnings("unchecked")
    void shadowmancerFixtureIsValidYamlAndPng() throws IOException {
        Path fixtureRoot = Path.of("..", "fixtures", "packs", "shadowmancer");
        Path packYml = fixtureRoot.resolve("pack.yml");
        Path orbPng = fixtureRoot.resolve("textures").resolve("item").resolve("orb.png");

        assertTrue(Files.isRegularFile(packYml), "Missing fixture pack.yml: " + packYml.toAbsolutePath());
        assertTrue(Files.isRegularFile(orbPng), "Missing fixture orb.png: " + orbPng.toAbsolutePath());

        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Yaml yaml = new Yaml(new SafeConstructor(options));

        Map<String, Object> root;
        try (InputStream in = Files.newInputStream(packYml)) {
            Object loaded = yaml.load(in);
            root = assertInstanceOf(Map.class, loaded);
        }

        assertEquals(MythicAssetsCore.SCHEMA_VERSION, root.get("schema"));
        String namespace = assertInstanceOf(String.class, root.get("namespace"));
        assertEquals("shadowmancer", namespace);

        Map<String, Object> items = assertInstanceOf(Map.class, root.get("items"));
        Map<String, Object> orb = assertInstanceOf(Map.class, items.get("orb"));
        assertEquals("BLAZE_ROD", orb.get("material"));
        assertEquals("Orb of Shadowmancer", orb.get("name"));
        assertEquals("item/orb", orb.get("texture"));

        AssetId orbId = AssetId.of(namespace, "orb");
        assertEquals("shadowmancer:orb", orbId.asString());

        byte[] pngBytes = Files.readAllBytes(orbPng);
        assertTrue(pngBytes.length >= PNG_MAGIC.length, "PNG file is too small");
        assertArrayEquals(PNG_MAGIC, Arrays.copyOf(pngBytes, PNG_MAGIC.length));

        assertFalse(PackFormatConfig.UNVERIFIED.verified());
        assertTrue(PackFormatConfig.UNVERIFIED.resolvedPackFormat().isEmpty());
    }
}
