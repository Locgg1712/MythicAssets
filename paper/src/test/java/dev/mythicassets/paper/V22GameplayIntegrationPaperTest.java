package dev.mythicassets.paper;

import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.SafeDismountPlanner;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.paper.companion.MountManager;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hud.HudManager;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Integration tests for v2.2 gameplay hardening and cross-system arbitration (G21-G28).
 */
@Tag("contract")
class V22GameplayIntegrationPaperTest {

    private static Player mockPlayer(World world, String name, double x, double y, double z) {
        Player p = mock(Player.class);
        when(p.getUniqueId()).thenReturn(UUID.randomUUID());
        when(p.getName()).thenReturn(name);
        when(p.isOnline()).thenReturn(true);
        when(p.getWorld()).thenReturn(world);
        when(p.getLocation()).thenReturn(new Location(world, x, y, z));
        return p;
    }

    private static PlayerQuitEvent mockQuit(Player player) {
        PlayerQuitEvent event = mock(PlayerQuitEvent.class);
        when(event.getPlayer()).thenReturn(player);
        return event;
    }

    private static SafeDismountPlanner.BlockOccupancy flatOccupancy() {
        return new SafeDismountPlanner.BlockOccupancy() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return y < 64;
            }

            @Override
            public boolean isHazardous(int x, int y, int z) {
                return false;
            }
        };
    }

    @Test
    void g21EffectPhaseLifecycleAndCleanup() {
        EffectManager em = new EffectManager(null, () -> new EmojiReplacer(Map.of()));
        World w = mock(World.class);
        Player p = mockPlayer(w, "Tester", 0, 64, 0);
        UUID id = p.getUniqueId();

        assertTrue(em.getActivePhase(id).isEmpty());
        em.setActivePhase(id, EffectManager.EffectPhase.PREPARE);
        assertEquals(Optional.of(EffectManager.EffectPhase.PREPARE), em.getActivePhase(id));
        em.setActivePhase(id, EffectManager.EffectPhase.IMPACT);
        assertEquals(Optional.of(EffectManager.EffectPhase.IMPACT), em.getActivePhase(id));
        em.setActivePhase(id, EffectManager.EffectPhase.END);
        assertTrue(em.getActivePhase(id).isEmpty());

        em.setActivePhase(id, EffectManager.EffectPhase.ACTIVE);
        em.cancelEffects(id);
        assertTrue(em.getActivePhase(id).isEmpty());

        em.setActivePhase(id, EffectManager.EffectPhase.ACTIVE);
        em.onQuit(mockQuit(p));
        assertTrue(em.getActivePhase(id).isEmpty());
    }

    @Test
    void g22G23G24HudPriorityDirtyCacheAndPackDeclinedFallback() {
        assertTrue(HudManager.HudChannelPriority.BOSS_BAR.preempts(HudManager.HudChannelPriority.ACTIONBAR_COOLDOWN));
        assertTrue(HudManager.HudChannelPriority.ACTIONBAR_COOLDOWN.preempts(HudManager.HudChannelPriority.PET_NOTIFICATION));
        assertFalse(HudManager.HudChannelPriority.PET_NOTIFICATION.preempts(HudManager.HudChannelPriority.BOSS_BAR));

        PackDeliveryManager delivery = new PackDeliveryManager(null, "", false, false, "pack");
        HudManager hud = new HudManager(null, AssetRegistrySnapshot::empty, () -> new EmojiReplacer(Map.of()));
        hud.setPackDeclinedCheck(delivery::isPackUnavailableFor);

        UUID uid = UUID.randomUUID();
        assertTrue(hud.shouldRenderUpdate(uid, "main_hud", "HP 20/20"));
        assertFalse(hud.shouldRenderUpdate(uid, "main_hud", "HP 20/20"));
        assertTrue(hud.shouldRenderUpdate(uid, "main_hud", "HP 18/20"));

        // Unresolved placeholders detected cleanly
        assertEquals(List.of("{missing_stat}", "{bad-key}"),
            HudManager.findUnresolvedPlaceholders("HP {missing_stat} / {bad-key} OK"));
        assertTrue(HudManager.findUnresolvedPlaceholders("HP 20/20").isEmpty());

        // Pack accepted/loaded keeps rich text; declined/failed falls back to plain text
        delivery.recordStatus(uid, PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);
        assertFalse(delivery.isPackUnavailableFor(uid));
        assertEquals(":heart: 20/20", hud.formatWithPackFallback(uid, ":heart: 20/20", null));

        delivery.recordStatus(uid, PlayerResourcePackStatusEvent.Status.DECLINED);
        assertTrue(delivery.isPackUnavailableFor(uid));
        assertEquals("20/20", hud.formatWithPackFallback(uid, ":heart: 20/20", null));

        delivery.recordStatus(uid, PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD);
        assertTrue(delivery.isPackUnavailableFor(uid));
        assertEquals("HP 20", hud.formatWithPackFallback(uid, ":heart: 20/20", "HP 20"));

        // Clearing HUD on quit cleans dirty cache so re-join renders immediately
        World w = mock(World.class);
        Player p = mockPlayer(w, "HudUser", 0, 64, 0);
        when(p.getUniqueId()).thenReturn(uid);
        hud.onQuit(mockQuit(p));
        assertTrue(hud.shouldRenderUpdate(uid, "main_hud", "HP 18/20"));
    }

    @Test
    void g25EmoteAndMountMutualExclusionBothDirections() {
        World w = mock(World.class);
        when(w.getName()).thenReturn("world");
        Player p = mockPlayer(w, "Rider", 0, 64, 0);

        AssetId emoteId = AssetId.parse("d:wave");
        AssetId mountId = AssetId.parse("d:horse");
        EmoteDefinition emote = new EmoteDefinition(
            emoteId, "Wave", "wave_anim", 40, true, 0L, null, null, "h", List.of(), true, "e.yml"
        );
        MountDefinition mount = new MountDefinition(
            mountId, "Horse", null, "HORSE", 0.3, 0.7, 1.0, 2.0, 200, null, null, "h",
            List.of("world"), List.of(), true, "m.yml", MountDefinition.MountType.LAND, 2, List.of()
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(),
            Map.of(emoteId.asString(), emote), Map.of(), Map.of(), Map.of(mountId.asString(), mount),
            Map.of(), Map.of(), Map.of()
        );

        WardrobeManager wm = new WardrobeManager(
            null, null, null, new BetterModelHook(() -> false), new PlayerWardrobeStore(null),
            () -> snap, () -> new EmojiReplacer(Map.of())
        );
        Entity mountEntity = mock(Entity.class);
        MountManager mm = new MountManager(
            null, null, new BetterModelHook(() -> false), new MountOwnershipStore(null), () -> snap,
            (loc, def) -> Optional.of(mountEntity),
            world -> flatOccupancy()
        );
        wm.setIsMountedCheck(mm::isRidingOrPassenger);
        mm.setOnMountStart(pl -> wm.stopEmote(pl, "lên thú cưỡi"));

        wm.unlockEmote(p.getUniqueId(), emoteId.asString(), "t");
        mm.unlockMount(p.getUniqueId(), mountId.asString());

        // Start emote -> summoning mount stops emote cleanly
        assertTrue(wm.playEmote(p, emoteId, false).ok());
        assertTrue(wm.getActiveEmote(p.getUniqueId()).isPresent());
        assertTrue(mm.summon(p, mountId).ok());
        assertTrue(wm.getActiveEmote(p.getUniqueId()).isEmpty());

        // While mounted, real emote is blocked, preview is still allowed
        assertFalse(wm.playEmote(p, emoteId, false).ok());
        assertTrue(wm.playEmote(p, emoteId, true).ok());
        wm.stopEmote(p, null);

        // Dismount -> real emote works again
        assertTrue(mm.dismount(p, "done"));
        assertTrue(wm.playEmote(p, emoteId, false).ok());
    }

    @Test
    void g26ExpiredTimedCosmeticCannotBeTransferred() {
        World w = mock(World.class);
        when(w.getName()).thenReturn("world");
        Player alice = mockPlayer(w, "Alice", 0, 64, 0);
        Player bob = mockPlayer(w, "Bob", 2, 64, 0);

        AssetId crownId = AssetId.parse("d:trial_crown");
        CosmeticDefinition crown = new CosmeticDefinition(
            crownId, "Trial Crown", CosmeticDefinition.CosmeticSlot.HEAD, AssetId.parse("d:hat"),
            "h", false, List.of(), true, "c.yml", "head", CosmeticDefinition.GrantType.TIMED, 60L, false
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(crownId.asString(), crown),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of()
        );
        AtomicLong clock = new AtomicLong(10_000L);
        PlayerWardrobeStore store = new PlayerWardrobeStore(null);
        WardrobeManager wm = new WardrobeManager(
            null, null, null, new BetterModelHook(() -> false), store,
            () -> snap, () -> new EmojiReplacer(Map.of()), clock::get
        );

        store.unlockCosmeticTimed(alice.getUniqueId(), crownId.asString(), 20_000L, "trial");
        // Advance past expiry -> transfer must fail
        clock.set(25_000L);
        assertFalse(wm.transferCosmetic(alice, bob, crownId).ok());
        assertFalse(store.hasCosmetic(bob.getUniqueId(), crownId.asString()));

        // Active timed cosmetic -> transfer succeeds
        store.unlockCosmeticTimed(alice.getUniqueId(), crownId.asString(), 50_000L, "trial2");
        assertTrue(wm.transferCosmetic(alice, bob, crownId).ok());
        assertTrue(store.hasCosmetic(bob.getUniqueId(), crownId.asString()));
    }

    @Test
    void g27G28ConcurrentLastSeatRaceAndFlyWorldBoundary() throws Exception {
        World sky = mock(World.class);
        when(sky.getName()).thenReturn("sky_arena");
        World nether = mock(World.class);
        when(nether.getName()).thenReturn("world_nether");

        Player driver = mockPlayer(sky, "Driver", 0, 64, 0);
        Player guestA = mockPlayer(sky, "GuestA", 1, 64, 0);
        Player guestB = mockPlayer(sky, "GuestB", 2, 64, 0);

        AssetId flyId = AssetId.parse("d:wyvern");
        MountDefinition flyMount = new MountDefinition(
            flyId, "Wyvern", null, "HORSE", 0.4, 0.9, 1.0, 2.0, 120, null, null, "h",
            List.of(), List.of("world_nether"), true, "m.yml", MountDefinition.MountType.FLY, 2, List.of("sky_arena")
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(flyId.asString(), flyMount),
            Map.of(), Map.of(), Map.of()
        );
        Entity mountEntity = mock(Entity.class);
        MountManager mm = new MountManager(
            null, null, new BetterModelHook(() -> false), new MountOwnershipStore(null), () -> snap,
            (loc, def) -> Optional.of(mountEntity),
            world -> flatOccupancy()
        );
        mm.unlockMount(driver.getUniqueId(), flyId.asString());

        // G28: Fly disallowed in non-allowlisted world and above height ceiling
        when(driver.getLocation()).thenReturn(new Location(nether, 0, 64, 0));
        assertFalse(mm.summon(driver, flyId).ok());
        when(driver.getLocation()).thenReturn(new Location(sky, 0, 150, 0));
        assertFalse(mm.summon(driver, flyId).ok());

        // Allowed in sky_arena at Y=64
        when(driver.getLocation()).thenReturn(new Location(sky, 0, 64, 0));
        assertTrue(mm.summon(driver, flyId).ok());

        // G27: Invite both guests for the 1 remaining seat; race acceptPassengerInvite across 2 threads
        assertTrue(mm.invitePassenger(driver, guestA).ok());
        assertTrue(mm.invitePassenger(driver, guestB).ok());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<MountManager.ActionResult> fA = pool.submit(() -> {
                ready.countDown();
                go.await();
                return mm.acceptPassengerInvite(guestA);
            });
            Future<MountManager.ActionResult> fB = pool.submit(() -> {
                ready.countDown();
                go.await();
                return mm.acceptPassengerInvite(guestB);
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            boolean aOk = fA.get(5, TimeUnit.SECONDS).ok();
            boolean bOk = fB.get(5, TimeUnit.SECONDS).ok();
            assertEquals(1, (aOk ? 1 : 0) + (bOk ? 1 : 0), "Exactly one guest should claim the last seat");
            assertEquals(1, mm.passengerCount(driver.getUniqueId()));
        } finally {
            pool.shutdownNow();
        }
    }
}
