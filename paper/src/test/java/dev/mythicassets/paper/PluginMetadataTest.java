package dev.mythicassets.paper;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class PluginMetadataTest {

    @Test
    @SuppressWarnings("unchecked")
    void pluginYmlAndConfigYmlHaveExpectedMetadataAndOpPermissions() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(in, "plugin.yml must be on the classpath");
            Map<String, Object> yml = assertInstanceOf(Map.class, new Yaml().load(in));

            assertEquals("MythicAssets", yml.get("name"));
            assertEquals("dev.mythicassets.paper.MythicAssetsPlugin", yml.get("main"));
            assertNull(yml.get("depend"), "Base plugin must not declare hard dependencies");

            List<String> softdepend = assertInstanceOf(List.class, yml.get("softdepend"));
            assertTrue(softdepend.contains("ItemsAdder"));
            assertTrue(softdepend.contains("BetterModel"));
            assertTrue(softdepend.contains("MythicExpansion"));
            assertTrue(softdepend.contains("WorldGuard"));
            assertTrue(softdepend.contains("GriefPrevention"));
            assertTrue(softdepend.contains("Towny"));
            assertTrue(softdepend.contains("MythicMobs"));

            Map<String, Object> commands = assertInstanceOf(Map.class, yml.get("commands"));
            assertTrue(commands.containsKey("ma"));

            Map<String, Object> permissions = assertInstanceOf(Map.class, yml.get("permissions"));
            for (String perm : List.of(
                "mythicassets.admin",
                "mythicassets.validate",
                "mythicassets.build",
                "mythicassets.give",
                "mythicassets.inspect",
                "mythicassets.rename",
                "mythicassets.playsound",
                "mythicassets.gui",
                "mythicassets.emoji",
                "mythicassets.emoji.chat",
                "mythicassets.emoji.sign",
                "mythicassets.emoji.anvil",
                "mythicassets.emoji.book",
                "mythicassets.hud",
                "mythicassets.model",
                "mythicassets.entity",
                "mythicassets.stats",
                "mythicassets.perf"
            )) {
                Map<String, Object> node = assertInstanceOf(Map.class, permissions.get(perm));
                assertEquals("op", node.get("default"), "Permission must default to op: " + perm);
            }
        }

        try (InputStream cfg = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(cfg, "config.yml must be bundled on the classpath");
        }
    }
}
