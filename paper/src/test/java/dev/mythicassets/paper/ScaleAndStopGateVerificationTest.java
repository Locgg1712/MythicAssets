package dev.mythicassets.paper;

import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.companion.SafeDismountPlanner;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.core.perf.TickMetricsTracker;
import dev.mythicassets.paper.companion.MountManager;
import dev.mythicassets.paper.companion.PetManager;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Synthetic scale & stop-gate verification per {@code docs/KE-HOACH-CAI-TIEN.md} §15:
 * simulates 1, 10, 30, and 50 concurrent viewers/players verifying adaptive LOD shedding
 * preserves combat telegraphs while shedding far decorative frames, and verifies zero orphan
 * entities and stealth protection at scale.
 */
@Tag("contract")
class ScaleAndStopGateVerificationTest {

    @Test
    void syntheticScaleCheckFor1And10And30And50ViewersAndLodShedding() {
        World w = mock(World.class);
        Location origin = new Location(w, 0, 64, 0);
        EffectDefinition decorativeAura = new EffectDefinition(
            AssetId.parse("scale:aura"), EffectDefinition.EffectType.AURA, "END_ROD", "#FBBF24",
            1.5, 4.0, 0.1, 1.0, 20, 20, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 48.0,
            new EffectDefinition.ReducedEffectSpec(0.35, 8, null, true), "p"
        );
        EffectDefinition combatRing = new EffectDefinition(
            AssetId.parse("scale:ring"), EffectDefinition.EffectType.RING, "DUST", "#FF0000",
            3.0, 4.0, 0.2, 1.0, 20, 20, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 48.0,
            new EffectDefinition.ReducedEffectSpec(0.35, 8, null, true), "p"
        );

        for (int viewerCount : new int[]{1, 10, 30, 50}) {
            TickMetricsTracker tracker = new TickMetricsTracker();
            EffectManager mgr = new EffectManager(null, () -> new EmojiReplacer(Map.of()));
            mgr.setMetricsTracker(tracker);
            List<Player> viewers = new ArrayList<>(viewerCount);
            for (int i = 0; i < viewerCount; i++) {
                Player p = mock(Player.class);
                when(p.getUniqueId()).thenReturn(UUID.randomUUID());
                when(p.isOnline()).thenReturn(true);
                // Half near (5m), half far (30m > viewDistance*0.5)
                double dist = (i % 2 == 0) ? 5.0 : 30.0;
                when(p.getLocation()).thenReturn(new Location(w, dist, 64, 0));
                viewers.add(p);
            }
            int normalSpawned = mgr.renderFrame(null, origin, null, decorativeAura, 0.5, false, viewers);
            assertEquals(viewerCount * 20, normalSpawned);

            // Force COMBAT_ONLY overload state
            for (int i = 0; i < 10; i++) {
                tracker.recordNanos(30_000_000L);
            }
            int shedAura = mgr.renderFrame(null, origin, null, decorativeAura, 0.5, false, viewers);
            assertTrue(shedAura < normalSpawned, "Far decorative aura must be shed under load");
            assertTrue(tracker.snapshot().decorativeFramesShed() > 0 || viewerCount == 1);

            int ringUnderLoad = mgr.renderFrame(null, origin, null, combatRing, 0.5, false, viewers);
            assertTrue(ringUnderLoad >= viewerCount * 6, "Combat RING telegraphs must stay visible for every viewer");
        }
    }

    @Test
    void stopGateZeroOrphanPetsAndMountsAndStealthSafetyFor50Players(@TempDir Path tmp) {
        World w = mock(World.class);
        when(w.getName()).thenReturn("world");
        PetDefinition petDef = new PetDefinition(
            AssetId.parse("scale:pet"), "Pet", null, "ALLAY", List.of("default"), false, 3.0, 12.0,
            null, null, "h", List.of(), false, "p"
        );
        MountDefinition mountDef = new MountDefinition(
            AssetId.parse("scale:mount"), "Mount", null, "HORSE", 0.3, 0.6, 1.0, 2.0, 200,
            null, null, "h", List.of(), List.of(), true, "p"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("scale:pet", petDef), Map.of("scale:mount", mountDef)
        );
        PetManager pm = new PetManager(null, null, new BetterModelHook(),
            new PetCollectionStore(tmp.resolve("pets.json")), () -> snap, (l, d) -> {
            Entity e = mock(Entity.class);
            when(e.getUniqueId()).thenReturn(UUID.randomUUID());
            when(e.getLocation()).thenReturn(l);
            return Optional.of(e);
        });
        pm.setMaxVisiblePetsPerLobby(50);
        SafeDismountPlanner.BlockOccupancy ground = new SafeDismountPlanner.BlockOccupancy() {
            @Override public boolean isSolid(int x, int y, int z) { return y <= 63; }
            @Override public boolean isHazardous(int x, int y, int z) { return false; }
        };
        MountManager mm = new MountManager(null, null, new BetterModelHook(),
            new MountOwnershipStore(tmp.resolve("mounts.json")), () -> snap, (l, d) -> {
            Entity e = mock(Entity.class);
            when(e.getUniqueId()).thenReturn(UUID.randomUUID());
            when(e.getLocation()).thenReturn(l);
            return Optional.of(e);
        }, world -> ground);

        for (int i = 0; i < 50; i++) {
            Player p = mock(Player.class);
            UUID uid = UUID.randomUUID();
            when(p.getUniqueId()).thenReturn(uid);
            when(p.getWorld()).thenReturn(w);
            when(p.getLocation()).thenReturn(new Location(w, i, 64, 0));
            when(p.isInvisible()).thenReturn(i == 0); // Player 0 is stealth/invisible

            pm.unlockPet(uid, "scale:pet");
            boolean petOk = pm.summon(p, petDef.id()).ok();
            assertEquals(i != 0, petOk, "Stealth player must never leak position with a pet");

            mm.unlockMount(uid, "scale:mount");
            assertTrue(mm.summon(p, mountDef.id()).ok());
        }
        assertEquals(49, pm.activePetCount());
        assertEquals(50, mm.activeMountCount());

        pm.shutdown();
        mm.shutdown();
        assertEquals(0, pm.activePetCount());
        assertEquals(0, mm.activeMountCount());
    }
}
