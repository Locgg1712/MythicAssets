package dev.mythicassets.paper;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.paper.hook.BukkitFakeEventHook;
import dev.mythicassets.paper.hook.GriefPreventionHook;
import dev.mythicassets.paper.hook.ProtectionHook;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.hook.TownyHook;
import dev.mythicassets.paper.hook.WorldGuardHook;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.world.CustomBlockManager;
import dev.mythicassets.paper.world.FurnitureManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProtectionHooksTest {

    @Test
    void softDependHooksGracefullyInactiveWhenTargetPluginsAbsent() {
        Player player = mock(Player.class);
        Location loc = mock(Location.class);

        ProtectionHook wg = new WorldGuardHook(null, () -> false);
        ProtectionHook gp = new GriefPreventionHook(null, () -> false);
        ProtectionHook towny = new TownyHook(null, () -> false);

        for (ProtectionHook hook : List.of(wg, gp, towny)) {
            assertFalse(hook.isAvailable(), hook.name() + " must be unavailable when disabled");
            assertTrue(hook.canPlace(player, loc));
            assertTrue(hook.canBreak(player, loc));
            assertTrue(hook.canInteract(player, loc));
        }
    }

    @Test
    void protectionServiceDeniesWhenAnyHookDeniesAndNotifiesPlayer() {
        Player player = mock(Player.class);
        Location loc = mock(Location.class);

        ProtectionHook allowHook = new StubHook("AllowAll", true, true, true);
        ProtectionHook denyHook = new StubHook("SimulatedWG", false, false, false);

        ProtectionService service = new ProtectionService(
            true, List.of(allowHook, denyHook), "&cProtected region!"
        );

        assertEquals(List.of("AllowAll", "SimulatedWG"), service.activeHookNames());
        assertFalse(service.canPlaceOrNotify(player, loc));
        assertFalse(service.canBreakOrNotify(player, loc));
        assertFalse(service.canInteractOrNotify(player, loc));
        verify(player, org.mockito.Mockito.times(3)).sendMessage(any(Component.class));

        // Disabled service allows everything and returns empty hook list
        service.reload(false, List.of(denyHook), "&cProtected!");
        assertTrue(service.activeHookNames().isEmpty());
        assertTrue(service.canPlaceOrNotify(player, loc));
        assertTrue(service.canBreakOrNotify(player, loc));
        assertTrue(service.canInteractOrNotify(player, loc));
    }

    @Test
    void bukkitFakeEventHookDispatchesEventsAndResetsReentrancyGuardEvenOnError() {
        Player player = mock(Player.class);
        PlayerInventory inv = mock(PlayerInventory.class);
        ItemStack hand = mock(ItemStack.class);
        when(player.getInventory()).thenReturn(inv);
        when(inv.getItemInMainHand()).thenReturn(hand);

        Location loc = mock(Location.class);
        Block block = mock(Block.class);
        BlockState state = mock(BlockState.class);
        when(loc.getBlock()).thenReturn(block);
        when(block.getState()).thenReturn(state);

        AtomicBoolean insidePlaceFlag = new AtomicBoolean(false);
        BukkitFakeEventHook cancellingHook = new BukkitFakeEventHook(event -> {
            insidePlaceFlag.set(BukkitFakeEventHook.isDispatchingFakeEvent());
            if (event instanceof BlockPlaceEvent place) {
                place.setCancelled(true);
            } else if (event instanceof BlockBreakEvent brk) {
                brk.setCancelled(true);
            } else if (event instanceof PlayerInteractEvent interact) {
                interact.setUseInteractedBlock(Event.Result.DENY);
            }
        });

        assertFalse(BukkitFakeEventHook.isDispatchingFakeEvent());
        assertFalse(cancellingHook.canPlace(player, loc));
        assertTrue(insidePlaceFlag.get(), "Re-entrancy guard must be true during dispatch");
        assertFalse(BukkitFakeEventHook.isDispatchingFakeEvent(), "Re-entrancy guard must reset after dispatch");
        assertFalse(cancellingHook.canBreak(player, loc));
        assertFalse(cancellingHook.canInteract(player, loc));

        BukkitFakeEventHook throwingHook = new BukkitFakeEventHook(event -> {
            assertTrue(BukkitFakeEventHook.isDispatchingFakeEvent());
            throw new RuntimeException("boom");
        });
        assertThrows(RuntimeException.class, () -> throwingHook.canBreak(player, loc));
        assertFalse(BukkitFakeEventHook.isDispatchingFakeEvent(), "Re-entrancy guard must reset even after exception");
    }

    private static Plugin mockPlugin() {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("MythicAssets");
        try {
            java.lang.reflect.Method ns = Plugin.class.getMethod("namespace");
            when(ns.invoke(plugin)).thenReturn("mythicassets");
        } catch (NoSuchMethodException ignored) {
            // Paper 1.21.4 uses Plugin#getName() inside NamespacedKey
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
        return plugin;
    }

    @Test
    void customBlockManagerCancelsPlaceInProtectedRegionAndNotifiesPlayer() {
        Plugin plugin = mockPlugin();
        PaperItemFactory itemFactory = mock(PaperItemFactory.class);
        AssetId itemId = AssetId.parse("demo:ruby_block_item");
        AssetId blockId = AssetId.parse("demo:ruby_block");

        CustomBlockDefinition blockDef = new CustomBlockDefinition(
            blockId, itemId, "STONE", null, null, 2.0, 0, true, null, null, null, "test.yml"
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(blockId.asString(), blockDef), Map.of(), Map.of(), Map.of()
        );

        Player player = mock(Player.class);
        Block placed = mock(Block.class);
        World world = mock(World.class);
        Location loc = new Location(world, 10, 64, 10);
        when(placed.getLocation()).thenReturn(loc);
        ItemStack hand = mock(ItemStack.class);
        when(itemFactory.identify(hand)).thenReturn(Optional.of(itemId));

        ProtectionService denyingService = new ProtectionService(
            true, List.of(new StubHook("WorldGuard", false, false, false)), "&cNo build!"
        );

        CustomBlockManager manager = new CustomBlockManager(
            plugin, itemFactory, () -> snapshot, () -> null, denyingService
        );
        BlockPlaceEvent event = mock(BlockPlaceEvent.class);
        when(event.getItemInHand()).thenReturn(hand);
        when(event.getBlockPlaced()).thenReturn(placed);
        when(event.getPlayer()).thenReturn(player);

        manager.onPlace(event);

        verify(event).setCancelled(true);
        verify(player).sendMessage(any(Component.class));
        verify(world, never()).spawn(any(Location.class), any(Class.class));
    }

    @Test
    void furnitureManagerCancelsPlaceInProtectedRegionAndNotifiesPlayer() {
        Plugin plugin = mockPlugin();
        PaperItemFactory itemFactory = mock(PaperItemFactory.class);
        AssetId itemId = AssetId.parse("demo:chair_item");
        AssetId furnId = AssetId.parse("demo:chair");

        FurnitureDefinition furnDef = new FurnitureDefinition(
            furnId, itemId, 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, true, true, 0, false, null, null, "test.yml"
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(furnId.asString(), furnDef), Map.of(), Map.of()
        );

        Player player = mock(Player.class);
        Block clicked = mock(Block.class);
        Block target = mock(Block.class);
        World world = mock(World.class);
        Location targetLoc = new Location(world, 20, 65, 20);
        Material air = mock(Material.class);
        when(air.isAir()).thenReturn(true);
        when(clicked.getRelative(BlockFace.UP)).thenReturn(target);
        when(target.getType()).thenReturn(air);
        when(target.getLocation()).thenReturn(targetLoc);
        when(target.getWorld()).thenReturn(world);

        ItemStack hand = mock(ItemStack.class);
        when(itemFactory.identify(hand)).thenReturn(Optional.of(itemId));

        ProtectionService denyingService = new ProtectionService(
            true, List.of(new StubHook("WorldGuard", false, false, false)), "&cNo furniture!"
        );

        FurnitureManager manager = new FurnitureManager(
            plugin, itemFactory, () -> snapshot, () -> null, denyingService
        );
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(event.getItem()).thenReturn(hand);
        when(event.getClickedBlock()).thenReturn(clicked);
        when(event.getBlockFace()).thenReturn(BlockFace.UP);
        when(event.getPlayer()).thenReturn(player);

        manager.onPlace(event);

        verify(event).setCancelled(true);
        verify(player).sendMessage(any(Component.class));
        verify(world, never()).spawn(any(Location.class), any(Class.class), any(java.util.function.Consumer.class));
    }

    private record StubHook(String name, boolean place, boolean brk, boolean interact) implements ProtectionHook {
        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public boolean canPlace(Player player, Location location) {
            return place;
        }

        @Override
        public boolean canBreak(Player player, Location location) {
            return brk;
        }

        @Override
        public boolean canInteract(Player player, Location location) {
            return interact;
        }
    }
}
