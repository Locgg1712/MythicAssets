package dev.mythicassets.paper;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BehaviorSpec;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.paper.behavior.ItemBehaviorListener;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.item.PaperItemFactory;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("contract")
class CustomEffectsPaperTest {

    private static EffectDefinition ringDef(EffectDefinition.EffectAudience audience, String particle, String colorHex) {
        return new EffectDefinition(
            AssetId.parse("demo:ring"), EffectDefinition.EffectType.RING,
            particle, colorHex, 2.5, 0.0, 0.15, 1.0, 12, 20,
            "demo:cast", 1.0f, 1.0f, null, audience, 20.0,
            new EffectDefinition.ReducedEffectSpec(0.35, 8, null, true), "pack.yml"
        );
    }

    @Test
    void effectManagerFiltersViewersAndRespectsReducedParticleQuality() {
        Plugin plugin = mock(Plugin.class);
        EffectManager manager = new EffectManager(plugin, () -> new EmojiReplacer(Map.of()));
        World world = mock(World.class);
        Location origin = new Location(world, 0, 64, 0);

        Player caster = mock(Player.class);
        UUID casterId = UUID.randomUUID();
        when(caster.getUniqueId()).thenReturn(casterId);
        when(caster.isOnline()).thenReturn(true);
        when(caster.getLocation()).thenReturn(new Location(world, 1, 64, 0));

        Player near = mock(Player.class);
        UUID nearId = UUID.randomUUID();
        when(near.getUniqueId()).thenReturn(nearId);
        when(near.isOnline()).thenReturn(true);
        when(near.getLocation()).thenReturn(new Location(world, 10, 64, 0));

        Player far = mock(Player.class);
        when(far.getUniqueId()).thenReturn(UUID.randomUUID());
        when(far.isOnline()).thenReturn(true);
        when(far.getLocation()).thenReturn(new Location(world, 100, 64, 0));

        assertEquals(List.of(caster, near), manager.resolveViewers(caster, origin, ringDef(EffectDefinition.EffectAudience.ALL, "WITCH", null), List.of(caster, near, far)));
        assertEquals(List.of(caster), manager.resolveViewers(caster, origin, ringDef(EffectDefinition.EffectAudience.CASTER, "WITCH", null), List.of(caster, near, far)));
        assertEquals(List.of(near), manager.resolveViewers(caster, origin, ringDef(EffectDefinition.EffectAudience.ENEMIES, "WITCH", null), List.of(caster, near, far)));

        // Normal mode spawns 20 particles; reduced spawns 7 particles
        int normalCount = manager.renderFrame(caster, origin, new Vector(0, 0, 1), ringDef(EffectDefinition.EffectAudience.CASTER, "WITCH", null), 0.5, false, List.of(caster, near));
        assertEquals(20, normalCount);

        manager.setQuality(casterId, EffectManager.QualityMode.REDUCED);
        assertEquals(EffectManager.QualityMode.REDUCED, manager.getQuality(casterId));
        int reducedCount = manager.renderFrame(caster, origin, new Vector(0, 0, 1), ringDef(EffectDefinition.EffectAudience.CASTER, "WITCH", null), 0.5, false, List.of(caster, near));
        assertEquals(7, reducedCount);

        // DUST particle with valid #RRGGBB passes DustOptions
        int dustCount = manager.renderFrame(caster, origin, new Vector(0, 0, 1), ringDef(EffectDefinition.EffectAudience.CASTER, "DUST", "#9B59B6"), 0.5, true, List.of(caster));
        assertEquals(7, dustCount);
        verify(caster, times(7)).spawnParticle(eq(Particle.DUST), any(Location.class), eq(1), eq(0.0), eq(0.0), eq(0.0), eq(0.0), any(Particle.DustOptions.class));

        // Reset to normal removes override
        manager.setQuality(casterId, EffectManager.QualityMode.NORMAL);
        assertEquals(EffectManager.QualityMode.NORMAL, manager.getQuality(casterId));
    }

    @Test
    void readyTimerDeduplicatesAndQuitCancelsActiveTasksAndBehaviorRespectsCooldown() {
        Plugin plugin = mock(Plugin.class);
        EffectManager manager = new EffectManager(plugin, () -> new EmojiReplacer(Map.of()));
        World world = mock(World.class);
        Player player = mock(Player.class);
        UUID playerId = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(playerId);
        when(player.isOnline()).thenReturn(true);
        Location loc = new Location(world, 0, 64, 0);
        when(player.getLocation()).thenReturn(loc);
        when(world.getPlayers()).thenReturn(List.of(player));

        BukkitTask task1 = mock(BukkitTask.class);
        BukkitTask task2 = mock(BukkitTask.class);
        BukkitTask loopTask = mock(BukkitTask.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenReturn(task1, task2);
        when(scheduler.runTaskTimer(eq(plugin), any(Runnable.class), anyLong(), anyLong())).thenReturn(loopTask);

        AssetId staffId = AssetId.parse("demo:staff");
        EffectDefinition fx = ringDef(EffectDefinition.EffectAudience.CASTER, "WITCH", null);
        BehaviorSpec cast = new BehaviorSpec(
            BehaviorSpec.Trigger.RIGHT_CLICK, 1500L, "demo:cast", null, null,
            List.of(), true, false,
            "demo:ring", null, null, "Cooldown {remaining}s", "Ready!"
        );
        ItemDefinition def = new ItemDefinition(
            staffId, "STICK", "Staff", List.of(), "item/staff", null, 0, null,
            false, false, false, null, Map.of(), List.of(), null, null, List.of(cast), null, "pack.yml"
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(staffId.asString(), def), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of("demo:ring", fx)
        );
        PaperItemFactory factory = mock(PaperItemFactory.class);
        ItemStack stack = mock(ItemStack.class);
        when(factory.identify(stack)).thenReturn(Optional.of(staffId));

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);

            ItemBehaviorListener listener = new ItemBehaviorListener(factory, () -> snapshot, () -> new EmojiReplacer(Map.of()), manager);
            PlayerInteractEvent ev1 = new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR, stack, mock(Block.class), null, EquipmentSlot.HAND);
            listener.onInteract(ev1);
            assertTrue(ev1.isCancelled());
            assertEquals(1, manager.activeTaskCount(playerId));
            assertEquals(1, manager.readyTimerCount());
            verify(player, times(1)).playSound(eq(loc), eq("demo:cast"), any(), eq(1.0f), eq(1.0f));

            // Second cast during cooldown: NO extra sound, ActionBar shows remaining cooldown
            PlayerInteractEvent ev2 = new PlayerInteractEvent(player, Action.RIGHT_CLICK_AIR, stack, mock(Block.class), null, EquipmentSlot.HAND);
            listener.onInteract(ev2);
            verify(player, times(1)).playSound(eq(loc), eq("demo:cast"), any(), eq(1.0f), eq(1.0f));
            verify(player).sendActionBar(any(Component.class));

            // Calling scheduleReadySignal again replaces prior timer (deduplicated)
            manager.scheduleReadySignal(player, staffId, 1500L, "Ready!");
            verify(task1).cancel();
            assertEquals(1, manager.readyTimerCount());

            // PlayerQuitEvent cancels running effect task and ready timer
            manager.onQuit(new PlayerQuitEvent(player, Component.empty(), PlayerQuitEvent.QuitReason.DISCONNECTED));
            verify(loopTask).cancel();
            verify(task2).cancel();
            assertEquals(0, manager.activeTaskCount(playerId));
            assertEquals(0, manager.readyTimerCount());
        }
    }
}
