package dev.mythicassets.paper;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.BlockToolSpec;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.paper.hud.ExtendedEmojiListener;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.world.CustomBlockManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Sprint3EmojiAndBlockToolsTest {

    private static final String STAR = "\uE001";
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private static EmojiReplacer replacer() {
        return new EmojiReplacer(Map.of("demo:star", STAR));
    }

    private static Plugin mockPlugin() {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("MythicAssets");
        try {
            Method ns = Plugin.class.getMethod("namespace");
            when(ns.invoke(plugin)).thenReturn("mythicassets");
        } catch (NoSuchMethodException ignored) {
            // Paper 1.21.4 uses Plugin#getName() inside NamespacedKey
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
        return plugin;
    }

    private static ItemStack mockTool(Material mat) {
        ItemStack stack = mock(ItemStack.class);
        when(stack.getType()).thenReturn(mat);
        when(stack.isEmpty()).thenReturn(mat == Material.AIR);
        return stack;
    }

    private static String plain(Component c) {
        return PLAIN.serialize(c);
    }

    @Test
    void extendedEmojiListenerHandlesSignAnvilBookInventoryAndScoreboard() {
        ExtendedEmojiListener listener = new ExtendedEmojiListener(Sprint3EmojiAndBlockToolsTest::replacer);

        // 1. SignChangeEvent (permitted vs denied)
        Player allowed = mock(Player.class);
        when(allowed.hasPermission("mythicassets.emoji.sign")).thenReturn(true);
        SignChangeEvent signEvent = mock(SignChangeEvent.class);
        when(signEvent.getPlayer()).thenReturn(allowed);
        when(signEvent.lines()).thenReturn(List.of(Component.text("Hi :star:"), Component.text("Plain")));
        when(signEvent.line(0)).thenReturn(Component.text("Hi :star:"));
        when(signEvent.line(1)).thenReturn(Component.text("Plain"));
        listener.onSignChange(signEvent);
        ArgumentCaptor<Component> signCap = ArgumentCaptor.forClass(Component.class);
        verify(signEvent).line(eq(0), signCap.capture());
        assertEquals("Hi " + STAR, plain(signCap.getValue()));
        verify(signEvent, never()).line(eq(1), any());

        Player denied = mock(Player.class);
        when(denied.hasPermission("mythicassets.emoji.sign")).thenReturn(false);
        SignChangeEvent deniedSign = mock(SignChangeEvent.class);
        when(deniedSign.getPlayer()).thenReturn(denied);
        listener.onSignChange(deniedSign);
        verify(deniedSign, never()).line(eq(0), any());

        // 2. PrepareAnvilEvent
        Player anvilPlayer = mock(Player.class);
        when(anvilPlayer.hasPermission("mythicassets.emoji.anvil")).thenReturn(true);
        AnvilView anvilView = mock(AnvilView.class);
        when(anvilView.getPlayer()).thenReturn(anvilPlayer);
        ItemStack result = mock(ItemStack.class);
        when(result.isEmpty()).thenReturn(false);
        ItemMeta meta = mock(ItemMeta.class);
        when(result.getItemMeta()).thenReturn(meta);
        when(meta.displayName()).thenReturn(Component.text("Blade :star:"));
        PrepareAnvilEvent anvilEvent = mock(PrepareAnvilEvent.class);
        when(anvilEvent.getView()).thenReturn(anvilView);
        when(anvilEvent.getResult()).thenReturn(result);
        listener.onPrepareAnvil(anvilEvent);
        ArgumentCaptor<Component> anvilCap = ArgumentCaptor.forClass(Component.class);
        verify(meta).displayName(anvilCap.capture());
        assertEquals("Blade " + STAR, plain(anvilCap.getValue()));
        verify(result).setItemMeta(meta);
        verify(anvilEvent).setResult(result);

        // 3. PlayerEditBookEvent
        Player bookPlayer = mock(Player.class);
        when(bookPlayer.hasPermission("mythicassets.emoji.book")).thenReturn(true);
        BookMeta bookMeta = mock(BookMeta.class);
        when(bookMeta.title()).thenReturn(Component.text("Guide :star:"));
        when(bookMeta.title(any(Component.class))).thenReturn(bookMeta);
        when(bookMeta.getPageCount()).thenReturn(1);
        when(bookMeta.page(1)).thenReturn(Component.text("Page :star: one"));
        PlayerEditBookEvent bookEvent = mock(PlayerEditBookEvent.class);
        when(bookEvent.getPlayer()).thenReturn(bookPlayer);
        when(bookEvent.getNewBookMeta()).thenReturn(bookMeta);
        listener.onEditBook(bookEvent);
        ArgumentCaptor<Component> bookTitleCap = ArgumentCaptor.forClass(Component.class);
        verify(bookMeta).title(bookTitleCap.capture());
        assertEquals("Guide " + STAR, plain(bookTitleCap.getValue()));
        ArgumentCaptor<Component> bookPageCap = ArgumentCaptor.forClass(Component.class);
        verify(bookMeta).page(eq(1), bookPageCap.capture());
        assertEquals("Page " + STAR + " one", plain(bookPageCap.getValue()));
        verify(bookEvent).setNewBookMeta(bookMeta);

        // 4. InventoryOpenEvent
        InventoryView invView = mock(InventoryView.class);
        when(invView.title()).thenReturn(Component.text("Shop :star:"));
        InventoryOpenEvent openEvent = mock(InventoryOpenEvent.class);
        when(openEvent.getView()).thenReturn(invView);
        listener.onInventoryOpen(openEvent);
        verify(invView).setTitle("Shop " + STAR);

        // 5. Scoreboard Objective displayName
        Objective objective = mock(Objective.class);
        when(objective.displayName()).thenReturn(Component.text("Rank :star:"));
        Scoreboard scoreboard = mock(Scoreboard.class);
        when(scoreboard.getObjectives()).thenReturn(Set.of(objective));
        int updated = listener.replaceScoreboardObjectives(scoreboard);
        assertEquals(1, updated);
        ArgumentCaptor<Component> sbCap = ArgumentCaptor.forClass(Component.class);
        verify(objective).displayName(sbCap.capture());
        assertEquals("Rank " + STAR, plain(sbCap.getValue()));
    }

    @Test
    void customBlockManagerChecksWrongToolFortuneAndSilkTouch() {
        Plugin plugin = mockPlugin();
        PaperItemFactory itemFactory = mock(PaperItemFactory.class);
        AssetId blockId = AssetId.parse("demo:ruby_ore");
        AssetId blockItemId = AssetId.parse("demo:ruby_ore_item");
        AssetId rubyId = AssetId.parse("demo:ruby");

        CustomBlockDefinition ore = new CustomBlockDefinition(
            blockId, blockItemId, "BARRIER", null, null, 2.0, 0, true, null, null, null, "pack.yml",
            new BlockToolSpec("PICKAXE", "IRON", true),
            List.of(new BlockDropSpec("demo:ruby", 2, 2, 1.0, true, false))
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(blockId.asString(), ore), Map.of(), Map.of(), Map.of()
        );

        World world = mock(World.class);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        Chunk chunk = mock(Chunk.class);
        PersistentDataContainer pdc = mock(PersistentDataContainer.class);
        when(chunk.getPersistentDataContainer()).thenReturn(pdc);
        when(pdc.get(any(NamespacedKey.class), eq(PersistentDataType.STRING))).thenReturn(blockId.asString());

        Block block = mock(Block.class);
        when(block.getChunk()).thenReturn(chunk);
        when(block.getWorld()).thenReturn(world);
        when(block.getX()).thenReturn(5);
        when(block.getY()).thenReturn(64);
        when(block.getZ()).thenReturn(5);
        when(block.getLocation()).thenReturn(new Location(world, 5, 64, 5));

        ItemStack woodPick = mockTool(Material.WOODEN_PICKAXE);
        ItemStack fortunePick = mockTool(Material.DIAMOND_PICKAXE);
        ItemStack silkPick = mockTool(Material.DIAMOND_PICKAXE);

        CustomBlockManager manager = new CustomBlockManager(plugin, itemFactory, () -> snapshot, Sprint3EmojiAndBlockToolsTest::replacer);
        manager.reloadConfig(true, "&cWrong tool!", 0.5);
        manager.setEnchantLevelReader((tool, key) -> {
            if (tool == fortunePick && "fortune".equals(key)) {
                return 2;
            }
            if (tool == silkPick && "silk_touch".equals(key)) {
                return 1;
            }
            return 0;
        });

        // Wrong tool -> cancelled + message
        Player wrongPlayer = mock(Player.class);
        PlayerInventory wrongInv = mock(PlayerInventory.class);
        when(wrongPlayer.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(wrongPlayer.getInventory()).thenReturn(wrongInv);
        when(wrongInv.getItemInMainHand()).thenReturn(woodPick);
        BlockBreakEvent wrongEvent = mock(BlockBreakEvent.class);
        when(wrongEvent.getPlayer()).thenReturn(wrongPlayer);
        when(wrongEvent.getBlock()).thenReturn(block);
        manager.onBreak(wrongEvent);
        verify(wrongEvent).setCancelled(true);
        verify(wrongPlayer).sendMessage(any(Component.class));
        verify(world, never()).dropItemNaturally(any(Location.class), any(ItemStack.class));

        // Right tool with Fortune II -> drops 2 * (1 + 2 * 0.5) = 4 ruby
        ItemStack rubyStack = mock(ItemStack.class);
        when(itemFactory.createItem(eq(snapshot), any(), eq(rubyId), eq(4))).thenReturn(Optional.of(rubyStack));
        ItemStack oreItemStack = mock(ItemStack.class);
        when(itemFactory.createItem(eq(snapshot), any(), eq(blockItemId), eq(1))).thenReturn(Optional.of(oreItemStack));

        PluginManager pm = mock(PluginManager.class);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getPluginManager).thenReturn(pm);

            Player fortunePlayer = mock(Player.class);
            PlayerInventory fortuneInv = mock(PlayerInventory.class);
            when(fortunePlayer.getGameMode()).thenReturn(GameMode.SURVIVAL);
            when(fortunePlayer.getInventory()).thenReturn(fortuneInv);
            when(fortuneInv.getItemInMainHand()).thenReturn(fortunePick);
            BlockBreakEvent fortuneEvent = mock(BlockBreakEvent.class);
            when(fortuneEvent.getPlayer()).thenReturn(fortunePlayer);
            when(fortuneEvent.getBlock()).thenReturn(block);

            manager.onBreak(fortuneEvent);
            verify(fortuneEvent).setDropItems(false);
            ArgumentCaptor<ItemStack> dropCaptor = ArgumentCaptor.forClass(ItemStack.class);
            verify(world).dropItemNaturally(any(Location.class), dropCaptor.capture());
            assertSame(rubyStack, dropCaptor.getValue());

            // Right tool with Silk Touch -> drops block item itself (1)
            Player silkPlayer = mock(Player.class);
            PlayerInventory silkInv = mock(PlayerInventory.class);
            when(silkPlayer.getGameMode()).thenReturn(GameMode.SURVIVAL);
            when(silkPlayer.getInventory()).thenReturn(silkInv);
            when(silkInv.getItemInMainHand()).thenReturn(silkPick);
            BlockBreakEvent silkEvent = mock(BlockBreakEvent.class);
            when(silkEvent.getPlayer()).thenReturn(silkPlayer);
            when(silkEvent.getBlock()).thenReturn(block);

            manager.onBreak(silkEvent);
            verify(itemFactory).createItem(eq(snapshot), any(), eq(blockItemId), eq(1));
        }
    }
}
