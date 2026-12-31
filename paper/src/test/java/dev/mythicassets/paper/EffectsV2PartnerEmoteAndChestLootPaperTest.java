package dev.mythicassets.paper;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.LootTableDefinition;
import dev.mythicassets.core.perf.TickMetricsTracker;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import dev.mythicassets.paper.world.ExtendedLootListener;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;
import org.bukkit.loot.LootTable;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("contract")
class EffectsV2PartnerEmoteAndChestLootPaperTest {

    @Test
    void effectManagerAdaptiveLodShedsFarDecorativeButPreservesRingTelegraphs() {
        Plugin plugin = mock(Plugin.class);
        World world = mock(World.class);
        TickMetricsTracker tracker = new TickMetricsTracker(32, 3.0, 8.0);
        EffectManager mgr = new EffectManager(plugin, () -> new EmojiReplacer(Map.of()));
        mgr.setMetricsTracker(tracker);
        assertEquals(tracker, mgr.getMetricsTracker());
        assertEquals(0, mgr.totalActiveTaskCount());

        Player nearViewer = mock(Player.class);
        Player farViewer = mock(Player.class);
        when(nearViewer.getUniqueId()).thenReturn(UUID.randomUUID());
        when(farViewer.getUniqueId()).thenReturn(UUID.randomUUID());
        when(nearViewer.isOnline()).thenReturn(true);
        when(farViewer.isOnline()).thenReturn(true);
        Location origin = new Location(world, 0, 64, 0);
        when(nearViewer.getLocation()).thenReturn(new Location(world, 2, 64, 0));
        when(farViewer.getLocation()).thenReturn(new Location(world, 24, 64, 0)); // > half of viewDistance(32)

        EffectDefinition.ReducedEffectSpec red = new EffectDefinition.ReducedEffectSpec(0.35, 8, null, true);
        EffectDefinition aura = new EffectDefinition(
            AssetId.parse("demo:aura"), EffectDefinition.EffectType.AURA, "END_ROD", null,
            1.2, 6.0, 0.15, 1.0, 20, 20, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 32.0, red, "pack.yml"
        );
        EffectDefinition ring = new EffectDefinition(
            AssetId.parse("demo:ring"), EffectDefinition.EffectType.RING, "END_ROD", null,
            2.5, 6.0, 0.15, 1.0, 20, 20, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 32.0, red, "pack.yml"
        );

        // FULL: both viewers receive 20 points each = 40
        int fullCount = mgr.renderFrame(nearViewer, origin, new Vector(0, 0, 1), aura, 0.5, false, List.of(nearViewer, farViewer));
        assertEquals(40, fullCount);

        // Push tracker to REDUCED_FAR (p95 ~ 5ms): near=20, far=7 => 27
        for (int i = 0; i < 20; i++) {
            tracker.recordNanos(5_000_000L);
        }
        assertEquals(TickMetricsTracker.AdaptiveLod.REDUCED_FAR, tracker.recommendedLod());
        int redFarCount = mgr.renderFrame(nearViewer, origin, new Vector(0, 0, 1), aura, 0.5, false, List.of(nearViewer, farViewer));
        assertTrue(redFarCount > 20 && redFarCount < 40, "Expected near full + far reduced, got " + redFarCount);

        // Push tracker to COMBAT_ONLY (p95 ~ 12ms): decorative AURA is shed for both viewers, RING still renders for both!
        for (int i = 0; i < 20; i++) {
            tracker.recordNanos(12_000_000L);
        }
        assertEquals(TickMetricsTracker.AdaptiveLod.COMBAT_ONLY, tracker.recommendedLod());
        int shedBefore = (int) tracker.snapshot().decorativeFramesShed();
        int auraCombatOnly = mgr.renderFrame(nearViewer, origin, new Vector(0, 0, 1), aura, 0.5, false, List.of(nearViewer, farViewer));
        assertEquals(0, auraCombatOnly, "COMBAT_ONLY must shed decorative AURA even for near viewers");
        assertEquals(shedBefore + 2, tracker.snapshot().decorativeFramesShed());

        int ringCombatOnly = mgr.renderFrame(nearViewer, origin, new Vector(0, 0, 1), ring, 0.5, false, List.of(nearViewer, farViewer));
        assertTrue(ringCombatOnly >= 12, "Expected RING combat telegraph visible to BOTH viewers in COMBAT_ONLY");
    }

    @Test
    void wardrobePartnerEmoteLifecycleSyncsCancellationAndHandlesGuards() {
        World world = mock(World.class);
        when(world.getName()).thenReturn("lobby");
        Player alice = mock(Player.class);
        Player bob = mock(Player.class);
        UUID aliceId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        when(alice.getUniqueId()).thenReturn(aliceId);
        when(bob.getUniqueId()).thenReturn(bobId);
        when(alice.getName()).thenReturn("Alice");
        when(bob.getName()).thenReturn("Bob");
        when(alice.isOnline()).thenReturn(true);
        when(bob.isOnline()).thenReturn(true);
        when(alice.getWorld()).thenReturn(world);
        when(bob.getWorld()).thenReturn(world);
        when(alice.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(bob.getLocation()).thenReturn(new Location(world, 2, 64, 0));

        AssetId duoId = AssetId.parse("lantern_festival:lantern_cheer");
        AssetId soloId = AssetId.parse("shadowmancer_full:shadow_bow");
        EmoteDefinition duo = new EmoteDefinition(
            duoId, "Chào đôi", "lantern_cheer", 40, false, 1000L, null, null, "hint", List.of(), false, true, 4.0, "pack.yml"
        );
        EmoteDefinition solo = new EmoteDefinition(
            soloId, "Cúi chào", "shadow_bow", 40, false, 1000L, null, null, "hint", List.of(), false, "pack.yml"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(duoId.asString(), duo, soloId.asString(), solo), Map.of()
        );

        PlayerWardrobeStore store = new PlayerWardrobeStore(null);
        BetterModelHook bmHook = new BetterModelHook(() -> false);
        AtomicLong clock = new AtomicLong(1_000L);
        WardrobeManager mgr = new WardrobeManager(null, null, null, bmHook, store, () -> snap, () -> new EmojiReplacer(Map.of()), clock::get);

        // Guards: self, missing, non-partner, unowned, target hides others, out of range
        assertFalse(mgr.invitePartnerEmote(alice, alice, duoId).ok());
        assertFalse(mgr.invitePartnerEmote(alice, bob, AssetId.parse("demo:missing")).ok());
        assertFalse(mgr.invitePartnerEmote(alice, bob, soloId).ok());
        assertFalse(mgr.invitePartnerEmote(alice, bob, duoId).ok());
        mgr.unlockEmote(aliceId, duoId.asString(), "event");
        mgr.setHideOtherEmotes(bobId, true);
        assertFalse(mgr.invitePartnerEmote(alice, bob, duoId).ok());
        mgr.setHideOtherEmotes(bobId, false);
        when(bob.getLocation()).thenReturn(new Location(world, 10, 64, 0));
        assertFalse(mgr.invitePartnerEmote(alice, bob, duoId).ok());
        when(bob.getLocation()).thenReturn(new Location(world, 2, 64, 0));

        // Decline path
        assertTrue(mgr.invitePartnerEmote(alice, bob, duoId).ok());
        assertTrue(mgr.getPendingInvite(bobId).isPresent());
        assertTrue(mgr.declinePartnerEmote(bob).ok());
        assertTrue(mgr.getPendingInvite(bobId).isEmpty());
        assertFalse(mgr.declinePartnerEmote(bob).ok());

        // Expired invite path
        assertTrue(mgr.invitePartnerEmote(alice, bob, duoId).ok());
        clock.addAndGet(20_000L);
        assertFalse(mgr.acceptPartnerEmote(bob, alice).ok());

        // Happy path: invite -> accept starts linked emotes -> Alice moving cancels BOTH
        assertTrue(mgr.invitePartnerEmote(alice, bob, duoId).ok());
        assertTrue(mgr.acceptPartnerEmote(bob, alice).ok());
        assertEquals(bobId, mgr.getActiveEmote(aliceId).orElseThrow().partnerId());
        assertEquals(aliceId, mgr.getActiveEmote(bobId).orElseThrow().partnerId());

        mgr.onMove(new PlayerMoveEvent(alice, new Location(world, 0, 64, 0), new Location(world, 1.5, 64, 0)));
        assertTrue(mgr.getActiveEmote(aliceId).isEmpty());
        assertTrue(mgr.getActiveEmote(bobId).isEmpty());

        // Cooldown enforced on BOTH players (MA-04): blocked at +999ms, allowed at +1000ms
        clock.addAndGet(999L);
        assertFalse(mgr.invitePartnerEmote(alice, bob, duoId).ok());
        clock.addAndGet(1L);

        // Quit cancels partner and clears invites
        assertTrue(mgr.invitePartnerEmote(alice, bob, duoId).ok());
        assertTrue(mgr.acceptPartnerEmote(bob, alice).ok());
        PlayerQuitEvent quitEv = mock(PlayerQuitEvent.class);
        when(quitEv.getPlayer()).thenReturn(bob);
        mgr.onQuit(quitEv);
        assertTrue(mgr.getActiveEmote(aliceId).isEmpty());
        assertTrue(mgr.getActiveEmote(bobId).isEmpty());
        mgr.shutdown();
    }

    @Test
    void extendedLootListenerInjectsCustomChestLootAndApiDefaultsWork() {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("MythicAssets");
        try {
            java.lang.reflect.Method ns = Plugin.class.getMethod("namespace");
            when(ns.invoke(plugin)).thenReturn("mythicassets");
        } catch (NoSuchMethodException ignored) {
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
        PaperItemFactory factory = mock(PaperItemFactory.class);
        ItemStack mockedLantern = mock(ItemStack.class);
        AssetId lanternId = AssetId.parse("lantern_festival:festival_lantern");
        when(factory.createItem(any(), any(), any(), anyInt())).thenAnswer(inv -> {
            AssetId id = inv.getArgument(2);
            return lanternId.equals(id) ? Optional.of(mockedLantern) : Optional.empty();
        });

        LootTableDefinition chestLoot = new LootTableDefinition(
            AssetId.parse("lantern_festival:festival_chest"),
            LootTableDefinition.TargetType.CHEST,
            "chests/village/village_plains_house",
            false,
            false,
            List.of(),
            List.of(),
            List.of(new BlockDropSpec(lanternId.asString(), 1, 1, 1.0, false, false)),
            "pack.yml"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(chestLoot.id().asString(), chestLoot)
        );
        ExtendedLootListener listener = new ExtendedLootListener(plugin, factory, null, null, () -> snap, () -> new EmojiReplacer(Map.of()));

        World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        LootContext ctx = new LootContext.Builder(new Location(world, 0, 64, 0)).build();

        LootTable matchingTable = mock(LootTable.class);
        when(matchingTable.getKey()).thenReturn(NamespacedKey.minecraft("chests/village/village_plains_house"));
        List<ItemStack> matchingLoot = new ArrayList<>();
        listener.onLootGenerate(new LootGenerateEvent(world, null, null, matchingTable, ctx, matchingLoot, false));
        assertEquals(1, matchingLoot.size());

        LootTable otherTable = mock(LootTable.class);
        when(otherTable.getKey()).thenReturn(NamespacedKey.minecraft("chests/simple_dungeon"));
        List<ItemStack> otherLoot = new ArrayList<>();
        listener.onLootGenerate(new LootGenerateEvent(world, null, null, otherTable, ctx, otherLoot, false));
        assertTrue(otherLoot.isEmpty());

        // MythicAssetsApi defaults remain backward compatible
        MythicAssetsApi minimalApi = mock(MythicAssetsApi.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        assertFalse(minimalApi.isHidingOtherEmotes(UUID.randomUUID()));
        assertEquals(0.0, minimalApi.getTickP95Ms(), 1e-6);
    }
}
