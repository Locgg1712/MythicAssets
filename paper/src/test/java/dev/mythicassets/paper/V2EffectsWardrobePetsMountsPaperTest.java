package dev.mythicassets.paper;

import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.companion.SafeDismountPlanner;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.core.stats.PlayerStatsStore;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.paper.companion.MountManager;
import dev.mythicassets.paper.companion.PetManager;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("contract")
class V2EffectsWardrobePetsMountsPaperTest {

    @Test
    void effectManagerSupportsShakeToggleComparePauseAndReplay() {
        EffectManager mgr = new EffectManager(null, () -> new EmojiReplacer(Map.of()));
        World w = mock(World.class);
        Player viewer = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(viewer.getUniqueId()).thenReturn(id);
        when(viewer.isOnline()).thenReturn(true);
        when(viewer.getLocation()).thenReturn(new Location(w, 0, 64, 0));

        assertFalse(mgr.isShakeDisabled(id));
        mgr.setShakeDisabled(id, true);
        assertTrue(mgr.isShakeDisabled(id));
        mgr.setShakeDisabled(id, false);
        assertFalse(mgr.isShakeDisabled(id));

        EffectDefinition a = new EffectDefinition(
            AssetId.parse("d:a"), EffectDefinition.EffectType.RING, "END_ROD", "#FFFFFF",
            2.0, 4.0, 0.1, 1.0, 10, 8, null, 1f, 1f, null, EffectDefinition.EffectAudience.ALL, 32.0,
            EffectDefinition.ReducedEffectSpec.DEFAULT, "p"
        );
        EffectDefinition b = new EffectDefinition(
            AssetId.parse("d:b"), EffectDefinition.EffectType.UPGRADE, "END_ROD", "#FBBF24",
            1.5, 4.0, 0.1, 1.0, 10, 8, null, 1f, 1f, null, EffectDefinition.EffectAudience.ALL, 32.0,
            EffectDefinition.ReducedEffectSpec.DEFAULT, "p"
        );
        assertEquals(16, mgr.compareEffects(viewer, a, b));
        assertFalse(mgr.pausePreview(id));
    }

    @Test
    void wardrobeManagerSupportsGroupPoseThrottleArmorConflictContextAndTransfer(@TempDir Path tmp) {
        AtomicLong clock = new AtomicLong(1000L);
        EmoteDefinition grp = new EmoteDefinition(
            AssetId.parse("d:photo"), "Photo", null, 40, true, 0L, null, null, "h",
            List.of(), false, false, 4.0, "p", true, 2, "social"
        );
        EmoteDefinition solo = new EmoteDefinition(
            AssetId.parse("d:bow"), "Bow", null, 20, false, 0L, null, null, "h",
            List.of(), false, false, 3.0, "p", false, 1, "social"
        );
        CosmeticDefinition hat = new CosmeticDefinition(
            AssetId.parse("d:hat"), "Hat", CosmeticDefinition.CosmeticSlot.HEAD, AssetId.parse("d:item"),
            "h", false, List.of(), true, "p"
        );
        CosmeticDefinition wings = new CosmeticDefinition(
            AssetId.parse("d:wings"), "Wings", CosmeticDefinition.CosmeticSlot.BACK, AssetId.parse("d:item"),
            "h", false, List.of(), false, "p", "festival", CosmeticDefinition.GrantType.TIMED, 10L, true
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of("d:photo", grp, "d:bow", solo),
            Map.of("d:hat", hat, "d:wings", wings)
        );

        PlayerWardrobeStore store = new PlayerWardrobeStore(tmp.resolve("w.json"));
        WardrobeManager wm = new WardrobeManager(
            null, null, null, new BetterModelHook(), store, () -> snap, () -> new EmojiReplacer(Map.of()), clock::get
        );
        wm.setEmoteRateLimitPerMinute(2);

        World w = mock(World.class);
        Player host = mockPlayer(w, "Host", 0, 64, 0);
        Player guest = mockPlayer(w, "Guest", 2, 64, 0);
        Player third = mockPlayer(w, "Third", 1, 64, 0);
        PlayerInventory inv = mock(PlayerInventory.class);
        ItemStack helmet = mock(ItemStack.class);
        when(helmet.getType()).thenReturn(Material.IRON_HELMET);
        when(inv.getHelmet()).thenReturn(helmet);
        when(host.getInventory()).thenReturn(inv);

        // Emote rate limit
        wm.unlockEmote(host.getUniqueId(), "d:bow", "test");
        AtomicInteger reactionCount = new AtomicInteger();
        wm.setEmotePlayListener((p, e) -> reactionCount.incrementAndGet());
        assertTrue(wm.playEmote(host, solo.id(), false).ok());
        assertTrue(wm.playEmote(host, solo.id(), false).ok());
        assertFalse(wm.playEmote(host, solo.id(), false).ok()); // throttled at 2/min
        assertEquals(2, reactionCount.get());

        // Group pose consent, max participants, and host release
        wm.unlockEmote(host.getUniqueId(), "d:photo", "test");
        assertTrue(wm.createGroupPose(host, grp.id()).ok());
        assertEquals(1, wm.activeGroupPoseCount());
        assertTrue(wm.joinGroupPose(guest, host).ok());
        assertFalse(wm.joinGroupPose(third, host).ok()); // max 2
        assertTrue(wm.leaveGroupPose(host, "done"));
        assertEquals(0, wm.activeGroupPoseCount());

        // Armor conflict warning + soulbound vs transferable + context loadout
        wm.unlockCosmetic(host.getUniqueId(), "d:hat", "test");
        store.unlockCosmeticTimed(host.getUniqueId(), "d:wings", clock.get() + 5000L, "trial");
        assertTrue(wm.previewArmorConflict(host, hat.id()).isPresent());
        assertTrue(wm.saveLoadout(host, "fest", "festival").ok());
        assertTrue(wm.applyContextLoadout(host, "festival").ok());
        assertFalse(wm.applyContextLoadout(host, "missing").ok());
        assertFalse(wm.transferCosmetic(host, guest, wings.id()).ok()); // soulbound
        assertTrue(wm.transferCosmetic(host, guest, hat.id()).ok()); // transferable
        assertTrue(store.hasCosmetic(guest.getUniqueId(), "d:hat"));
    }

    @Test
    void petManagerSupportsSleepInteractMilestoneReactionCapAndWaypoint(@TempDir Path tmp) {
        PetDefinition fox = new PetDefinition(
            AssetId.parse("d:fox"), "Fox", null, "FOX", List.of("amber"), false, 3.0, 12.0,
            null, null, "h", List.of(), false, "p", Map.of(1, "sparkle"), true
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of("d:fox", fox), Map.of()
        );
        PetCollectionStore store = new PetCollectionStore(tmp.resolve("pets.json"));
        PlayerStatsStore stats = new PlayerStatsStore(tmp.resolve("stats.json"));
        PetManager pm = new PetManager(null, null, new BetterModelHook(), store, () -> snap, (l, d) -> {
            Entity e = mock(Entity.class);
            when(e.getUniqueId()).thenReturn(UUID.randomUUID());
            when(e.getLocation()).thenReturn(l);
            return Optional.of(e);
        });
        pm.setStatsStore(stats);
        pm.setMaxVisiblePetsPerLobby(1);

        World w = mock(World.class);
        Player alice = mockPlayer(w, "Alice", 0, 64, 0);
        Player bob = mockPlayer(w, "Bob", 2, 64, 0);

        pm.unlockPet(alice.getUniqueId(), "d:fox");
        pm.unlockPet(bob.getUniqueId(), "d:fox");
        assertTrue(pm.summon(alice, fox.id()).ok());
        assertFalse(pm.summon(bob, fox.id()).ok()); // lobby cap = 1

        assertTrue(pm.setMode(alice, PetCollectionStore.PetMode.SLEEP).ok());
        // Interact enough times to cross bond level 1 milestone
        for (int i = 0; i < 6; i++) {
            assertTrue(pm.interactPet(alice).ok());
        }
        assertFalse(store.getState(alice.getUniqueId()).unlockedMilestones().isEmpty());
        pm.onOwnerEmote(alice, AssetId.parse("d:wave"));
        assertTrue(pm.pingWaypoint(alice, new Location(w, 10, 64, 20), "Camp").ok());
        assertTrue(pm.setHideOtherPets(alice, true).ok());
        assertTrue(pm.formatCompanionJournal(alice).contains("Mốc đã mở="));
        pm.shutdown();
    }

    @Test
    void mountManagerSupportsMultiPassengerAndStrictFlyAllowlist(@TempDir Path tmp) {
        MountDefinition carriage = new MountDefinition(
            AssetId.parse("d:cart"), "Cart", null, "HORSE", 0.3, 0.5, 1.0, 2.0, 200,
            null, null, "h", List.of(), List.of(), true, "p", MountDefinition.MountType.CARRIAGE, 2, List.of()
        );
        MountDefinition griffin = new MountDefinition(
            AssetId.parse("d:grif"), "Griffin", null, "PARROT", 0.4, 0.8, 1.0, 2.0, 120,
            null, null, "h", List.of(), List.of(), true, "p", MountDefinition.MountType.FLY, 1, List.of("sky_world")
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of("d:cart", carriage, "d:grif", griffin)
        );
        MountOwnershipStore store = new MountOwnershipStore(tmp.resolve("mounts.json"));
        SafeDismountPlanner.BlockOccupancy openAir = new SafeDismountPlanner.BlockOccupancy() {
            @Override public boolean isSolid(int x, int y, int z) { return y <= 63; }
            @Override public boolean isHazardous(int x, int y, int z) { return false; }
        };
        MountManager mm = new MountManager(null, null, new BetterModelHook(), store, () -> snap, (l, d) -> {
            Entity e = mock(Entity.class);
            when(e.getUniqueId()).thenReturn(UUID.randomUUID());
            when(e.getLocation()).thenReturn(l);
            return Optional.of(e);
        }, w -> openAir);

        World ground = mock(World.class);
        when(ground.getName()).thenReturn("world");
        World sky = mock(World.class);
        when(sky.getName()).thenReturn("sky_world");

        Player driver = mockPlayer(ground, "Driver", 0, 64, 0);
        Player guest = mockPlayer(ground, "Guest", 1, 64, 0);
        Player extra = mockPlayer(ground, "Extra", 2, 64, 0);

        mm.unlockMount(driver.getUniqueId(), "d:cart");
        mm.unlockMount(driver.getUniqueId(), "d:grif");

        // Multi-passenger invite / accept / full / leave / driver dismount
        assertTrue(mm.summon(driver, carriage.id()).ok());
        assertTrue(mm.invitePassenger(driver, guest).ok());
        assertTrue(mm.acceptPassengerInvite(guest).ok());
        assertEquals(1, mm.passengerCount(driver.getUniqueId()));
        assertFalse(mm.invitePassenger(driver, extra).ok()); // full (driver + guest = 2)
        assertTrue(mm.dismountPassenger(guest, "leave"));
        assertEquals(0, mm.passengerCount(driver.getUniqueId()));
        assertTrue(mm.invitePassenger(driver, guest).ok());
        assertTrue(mm.declinePassengerInvite(guest).ok());
        assertTrue(mm.dismount(driver, "done"));
        assertEquals(0, mm.activeMountCount());

        // Strict FLY world allowlist + ceiling
        assertFalse(mm.summon(driver, griffin.id()).ok()); // blocked in "world"
        Player skyRider = mockPlayer(sky, "SkyRider", 0, 64, 0);
        mm.unlockMount(skyRider.getUniqueId(), "d:grif");
        assertTrue(mm.summon(skyRider, griffin.id()).ok());
        mm.shutdown();
    }

    private static Player mockPlayer(World world, String name, double x, double y, double z) {
        Player p = mock(Player.class);
        when(p.getUniqueId()).thenReturn(UUID.randomUUID());
        when(p.getName()).thenReturn(name);
        when(p.isOnline()).thenReturn(true);
        when(p.getWorld()).thenReturn(world);
        when(p.getLocation()).thenReturn(new Location(world, x, y, z));
        return p;
    }
}
