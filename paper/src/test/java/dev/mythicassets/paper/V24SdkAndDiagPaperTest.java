package dev.mythicassets.paper;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.api.event.MythicNpcInteractEvent;
import dev.mythicassets.paper.command.MaCommand;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests for v2.4 Paper SDK contract (C43-C45) and /ma diag command (C46).
 */
@Tag("contract")
class V24SdkAndDiagPaperTest {

    private static MythicAssetsApi minimalApi(boolean standalone, boolean bm, boolean mm) {
        return new MythicAssetsApi() {
            @Override public Optional<ItemDefinitionView> find(AssetId id) { return Optional.empty(); }
            @Override public Optional<ItemStack> createItem(AssetId id, int amount) { return Optional.empty(); }
            @Override public Optional<AssetId> identify(ItemStack stack) { return Optional.empty(); }
            @Override public Optional<String> findFontGlyph(AssetId id) { return Optional.empty(); }
            @Override public String replaceEmojis(String text) { return text; }
            @Override public String registryVersion() { return "3.0.0"; }
            @Override public Optional<String> activeBuildId() { return Optional.of("b-1"); }
            @Override public Collection<AssetId> listItemIds() { return List.of(); }
            @Override public Optional<AssetId> getCustomBlockAt(org.bukkit.block.Block block) { return Optional.empty(); }
            @Override public boolean placeCustomBlock(org.bukkit.Location loc, AssetId id) { return false; }
            @Override public boolean breakCustomBlock(org.bukkit.Location loc, boolean drop) { return false; }
            @Override public Optional<AssetId> getFurnitureId(Entity entity) { return Optional.empty(); }
            @Override public String pixelSpace(int pixels) { return ""; }
            @Override public boolean isStandaloneModelEngineAvailable() { return standalone; }
            @Override public boolean isBetterModelAvailable() { return bm; }
            @Override public boolean isMythicMobsAvailable() { return mm; }
        };
    }

    @Test
    void c43C44C45ApiVersionCapabilitiesThreadSafetyAndNpcCancel() {
        MythicAssetsApi api = minimalApi(true, false, false);
        assertEquals("4.1", api.apiVersion());
        assertEquals(1, api.schemaVersion());
        assertEquals(3, api.dataFormatVersion());

        assertTrue(api.hasCapability("standalone_models"));
        assertTrue(api.hasCapability("pack_catalog"));
        assertTrue(api.hasCapability("i18n"));
        assertTrue(api.hasCapability("data_write"));
        assertFalse(api.hasCapability("bettermodel"));
        assertFalse(api.hasCapability("mythicmobs"));
        assertFalse(api.hasCapability("unknown_cap"));
        assertFalse(api.hasCapability(null));

        assertFalse(api.isMainThreadRequired("find"));
        assertFalse(api.isMainThreadRequired("listItemIds"));
        assertFalse(api.isMainThreadRequired("isDataWriteLocked"));
        assertTrue(api.isMainThreadRequired("placeCustomBlock"));
        assertTrue(api.isMainThreadRequired(null));

        // C44: MythicNpcInteractEvent cancel state
        Player p = mock(Player.class);
        Entity e = mock(Entity.class);
        MythicNpcInteractEvent ev = new MythicNpcInteractEvent(p, AssetId.parse("d:npc"), e, "hi", "");
        assertFalse(ev.isCancelled());
        ev.setCancelled(true);
        assertTrue(ev.isCancelled());
    }

    @Test
    void c46MaDiagChecksPermissionsRedactsOutputAndWritesBundle(@TempDir Path tmp) {
        MythicAssetsPlugin plugin = mock(MythicAssetsPlugin.class);
        PackDeliveryManager delivery = new PackDeliveryManager(null, "", false, false, "pack");
        when(plugin.getActiveSnapshot()).thenReturn(AssetRegistrySnapshot.empty());
        when(plugin.getDeliveryManager()).thenReturn(delivery);
        when(plugin.apiVersion()).thenReturn("3.1");
        when(plugin.schemaVersion()).thenReturn(1);
        when(plugin.dataFormatVersion()).thenReturn(3);
        when(plugin.activeBuildId()).thenReturn(Optional.of("b-test"));
        when(plugin.hasCapability("standalone_models")).thenReturn(true);
        when(plugin.getDataFolder()).thenReturn(tmp.toFile());

        MaCommand cmd = new MaCommand(plugin);
        Command bukkitCmd = mock(Command.class);

        // Non-OP denied
        CommandSender user = mock(CommandSender.class);
        when(user.hasPermission("mythicassets.admin")).thenReturn(false);
        List<String> userOut = new ArrayList<>();
        doAnswer(inv -> { userOut.add(inv.getArgument(0)); return null; }).when(user).sendMessage(anyString());
        assertTrue(cmd.onCommand(user, bukkitCmd, "ma", new String[]{"diag"}));
        assertTrue(userOut.get(0).contains("quyền"));

        // Admin gets redacted report and bundle file
        CommandSender admin = mock(CommandSender.class);
        when(admin.hasPermission("mythicassets.admin")).thenReturn(true);
        List<String> adminOut = new ArrayList<>();
        doAnswer(inv -> { adminOut.add(inv.getArgument(0)); return null; }).when(admin).sendMessage(anyString());
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"diag", "bundle"}));
        assertTrue(adminOut.stream().anyMatch(s -> s.contains("diag-bundle.txt")));
        assertTrue(adminOut.stream().anyMatch(s -> s.contains("Support Bundle (redacted)")));
        assertTrue(Files.isRegularFile(tmp.resolve("diag-bundle.txt")));

        // Tab completions
        assertTrue(cmd.onTabComplete(admin, bukkitCmd, "ma", new String[]{"di"}).contains("diag"));
        assertTrue(cmd.onTabComplete(admin, bukkitCmd, "ma", new String[]{"diag", "b"}).contains("bundle"));
        assertTrue(cmd.onTabComplete(admin, bukkitCmd, "ma", new String[]{"cat"}).contains("catalog"));
        assertTrue(cmd.onTabComplete(admin, bukkitCmd, "ma", new String[]{"catalog", "i"}).contains("impact"));

        // /ma catalog commands
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "list"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "check"}));
        assertTrue(cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"catalog", "impact", "core_lib"}));
        assertTrue(adminOut.stream().anyMatch(s -> s.contains("Danh mục pack")));
        assertTrue(adminOut.stream().anyMatch(s -> s.contains("Catalog hợp lệ")));
        assertTrue(adminOut.stream().anyMatch(s -> s.contains("CATALOG_EMPTY_OR_UNKNOWN")));
    }
}
