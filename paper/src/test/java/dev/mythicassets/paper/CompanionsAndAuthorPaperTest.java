package dev.mythicassets.paper;

import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.companion.SafeDismountPlanner;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.companion.MountManager;
import dev.mythicassets.paper.companion.PetManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("contract")
class CompanionsAndAuthorPaperTest {

    private static AssetRegistrySnapshot companionSnapshot() {
        PetDefinition raven = new PetDefinition(
            AssetId.parse("shadow:void_raven"), "Void Raven", "void_raven", "PARROT",
            List.of("obsidian", "amethyst"), true, 3.0, 16.0, null, null, "Hạ Shadow Knight",
            List.of("banned_world"), true, "pack.yml"
        );
        PetDefinition groundPet = new PetDefinition(
            AssetId.parse("shadow:no_perch"), "Shadow Pup", "shadow_pup", null,
            List.of("default"), false, 3.0, 12.0, null, null, "Event", List.of(), false, "pack.yml"
        );
        MountDefinition duskfang = new MountDefinition(
            AssetId.parse("shadow:duskfang"), "Duskfang", "duskfang", "WOLF",
            0.34, 0.65, 1.0, 2.0, 200, null, null, "Đường đua hoàng hôn",
            List.of(), List.of("dungeon_no_mount"), false, "pack.yml"
        );
        CosmeticDefinition crown = new CosmeticDefinition(
            AssetId.parse("shadow:crown"), "Crown", CosmeticDefinition.CosmeticSlot.HEAD,
            AssetId.parse("shadow:helm"), "hint", true, List.of(), false, "pack.yml"
        );
        return new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of("shadow:crown", crown),
            Map.of("shadow:void_raven", raven, "shadow:no_perch", groundPet),
            Map.of("shadow:duskfang", duskfang)
        );
    }

    @Test
    void petManagerEnforcesSingleOwnerIndependenceModesStealthAndWorldRecall(@TempDir Path tempDir) {
        Plugin plugin = mock(Plugin.class);
        World lobby = mock(World.class);
        when(lobby.getName()).thenReturn("lobby");
        World arena = mock(World.class);
        when(arena.getName()).thenReturn("arena_1");

        Player p1 = mock(Player.class);
        UUID u1 = UUID.randomUUID();
        when(p1.getUniqueId()).thenReturn(u1);
        when(p1.getName()).thenReturn("P1");
        when(p1.getWorld()).thenReturn(lobby);
        when(p1.getLocation()).thenReturn(new Location(lobby, 0, 64, 0));

        Player p2 = mock(Player.class);
        UUID u2 = UUID.randomUUID();
        when(p2.getUniqueId()).thenReturn(u2);
        when(p2.getName()).thenReturn("P2");
        when(p2.getWorld()).thenReturn(lobby);
        when(p2.getLocation()).thenReturn(new Location(lobby, 0, 64, 0));

        LivingEntity e1 = mock(LivingEntity.class);
        when(e1.getLocation()).thenReturn(new Location(lobby, 50, 64, 0));
        LivingEntity e2 = mock(LivingEntity.class);
        when(e2.getLocation()).thenReturn(new Location(lobby, 0, 64, 0));
        AtomicInteger spawnIdx = new AtomicInteger();

        AssetRegistrySnapshot snap = companionSnapshot();
        PetCollectionStore store = new PetCollectionStore(tempDir.resolve("pets.json"));
        PetManager mgr = new PetManager(plugin, null, new BetterModelHook(() -> false), store, () -> snap,
            (loc, def) -> Optional.of(spawnIdx.getAndIncrement() == 0 ? e1 : e2));
        mgr.setArenaWorlds(List.of("arena_*"));

        AssetId ravenId = AssetId.parse("shadow:void_raven");
        assertFalse(mgr.summon(p1, ravenId).ok()); // locked
        assertTrue(mgr.unlockPet(u1, ravenId.asString()));
        assertTrue(mgr.unlockPet(u2, ravenId.asString()));

        // Missing model without fallback blocked cleanly
        assertTrue(mgr.unlockPet(u1, "shadow:no_perch"));
        assertFalse(mgr.summon(p1, AssetId.parse("shadow:no_perch")).ok());

        // Two players summon same pet variant independently
        assertTrue(mgr.summon(p1, ravenId).ok());
        assertTrue(mgr.summon(p2, ravenId).ok());
        assertEquals(2, mgr.activePetCount());
        assertTrue(mgr.renamePet(p1, ravenId.asString(), "Corvus").ok());
        verify(e1).setCustomName("Corvus");
        assertTrue(mgr.changeVariant(p1, ravenId.asString(), "amethyst").ok());
        assertFalse(mgr.changeVariant(p1, ravenId.asString(), "neon").ok());

        // Follow teleport triggers when owner moves far away
        mgr.tickFollow(p1);
        verify(e1).teleport(any(Location.class));

        // Mode changes & shoulder perch
        assertTrue(mgr.setMode(p1, PetCollectionStore.PetMode.SHOULDER).ok());
        assertTrue(mgr.setMode(p1, PetCollectionStore.PetMode.WAIT).ok());
        assertTrue(mgr.formatPetStatus(p1).contains("void_raven"));

        // Stealth hides pet when owner becomes invisible
        when(p1.isInvisible()).thenReturn(true);
        mgr.tickFollow(p1);
        assertTrue(mgr.getActivePetEntity(u1).isEmpty());
        when(p1.isInvisible()).thenReturn(false);

        // Arena auto-recall and restore
        when(p2.getWorld()).thenReturn(arena);
        PlayerChangedWorldEvent toArena = mock(PlayerChangedWorldEvent.class);
        when(toArena.getPlayer()).thenReturn(p2);
        mgr.onWorldChange(toArena);
        assertTrue(mgr.getActivePetEntity(u2).isEmpty());

        when(p2.getWorld()).thenReturn(lobby);
        mgr.onWorldChange(toArena);
        assertTrue(mgr.getActivePetEntity(u2).isPresent());

        // Quit & shutdown leave zero active entities while preserving ownership
        PlayerQuitEvent quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(p2);
        mgr.onQuit(quit);
        assertEquals(0, mgr.activePetCount());
        mgr.shutdown();
        assertTrue(store.hasPet(u1, ravenId.asString()));
        assertTrue(store.hasPet(u2, ravenId.asString()));
    }

    @Test
    void mountManagerChecksClearanceCeilingZonesAndSafeDismount(@TempDir Path tempDir) {
        Plugin plugin = mock(Plugin.class);
        World lobby = mock(World.class);
        when(lobby.getName()).thenReturn("lobby");
        World dungeon = mock(World.class);
        when(dungeon.getName()).thenReturn("dungeon_no_mount");

        Player rider = mock(Player.class);
        UUID uid = UUID.randomUUID();
        when(rider.getUniqueId()).thenReturn(uid);
        when(rider.getWorld()).thenReturn(lobby);
        when(rider.getLocation()).thenReturn(new Location(lobby, 0, 64, 0));

        Entity mountEnt = mock(Entity.class);
        AtomicBoolean hazardAtOrigin = new AtomicBoolean(false);
        SafeDismountPlanner.BlockOccupancy occ = new SafeDismountPlanner.BlockOccupancy() {
            @Override public boolean isSolid(int x, int y, int z) { return y <= 63; }
            @Override public boolean isHazardous(int x, int y, int z) { return hazardAtOrigin.get() && x == 0 && z == 0 && y == 63; }
        };

        AssetRegistrySnapshot snap = companionSnapshot();
        MountOwnershipStore store = new MountOwnershipStore(tempDir.resolve("mounts.json"));
        MountManager mgr = new MountManager(plugin, null, new BetterModelHook(() -> false), store, () -> snap,
            (loc, def) -> Optional.of(mountEnt), w -> occ);
        mgr.setArenaWorlds(List.of("arena_*"));

        AssetId duskId = AssetId.parse("shadow:duskfang");
        assertFalse(mgr.summon(rider, duskId).ok()); // locked
        assertTrue(mgr.unlockMount(uid, duskId.asString()));

        // Spawn blocked when standing over hazard
        hazardAtOrigin.set(true);
        assertFalse(mgr.summon(rider, duskId).ok());
        hazardAtOrigin.set(false);

        // Exceeds height ceiling blocked
        when(rider.getLocation()).thenReturn(new Location(lobby, 0, 210, 0));
        assertFalse(mgr.summon(rider, duskId).ok());

        // Safe summon mounts rider
        when(rider.getLocation()).thenReturn(new Location(lobby, 0, 64, 0));
        assertTrue(mgr.summon(rider, duskId).ok());
        assertEquals(1, mgr.activeMountCount());
        verify(mountEnt).addPassenger(rider);

        // Moving into forbidden zone dismounts safely and removes mount entity
        hazardAtOrigin.set(true);
        PlayerMoveEvent move = mock(PlayerMoveEvent.class);
        when(move.getPlayer()).thenReturn(rider);
        when(move.getTo()).thenReturn(new Location(dungeon, 0, 64, 0));
        mgr.onMove(move);
        assertEquals(0, mgr.activeMountCount());
        verify(mountEnt, times(1)).remove();
        verify(rider).teleport(any(Location.class)); // moved off hazard floor onto safe ground

        // Re-summon & quit leaves zero orphan seats while preserving ownership
        hazardAtOrigin.set(false);
        assertTrue(mgr.summon(rider, duskId).ok());
        PlayerDeathEvent death = mock(PlayerDeathEvent.class);
        when(death.getEntity()).thenReturn(rider);
        mgr.onDeath(death);
        assertEquals(0, mgr.activeMountCount());
        assertTrue(store.hasMount(uid, duskId.asString()));

        mgr.shutdown();
    }

    @Test
    void wardrobeLoadoutsRemapAndExtendedApiDefaultsWork(@TempDir Path tempDir) {
        Plugin plugin = mock(Plugin.class);
        World lobby = mock(World.class);
        when(lobby.getName()).thenReturn("lobby");

        ItemStack realHelm = mock(ItemStack.class);
        when(realHelm.clone()).thenReturn(realHelm);
        ItemStack cosHelm = mock(ItemStack.class);
        AtomicReference<ItemStack> helmSlot = new AtomicReference<>(realHelm);
        PlayerInventory inv = mock(PlayerInventory.class);
        when(inv.getHelmet()).thenAnswer(a -> helmSlot.get());
        org.mockito.Mockito.doAnswer(a -> { helmSlot.set(a.getArgument(0)); return null; }).when(inv).setHelmet(any());

        Player p = mock(Player.class);
        UUID uid = UUID.randomUUID();
        when(p.getUniqueId()).thenReturn(uid);
        when(p.getName()).thenReturn("Hero");
        when(p.getWorld()).thenReturn(lobby);
        when(p.getInventory()).thenReturn(inv);

        PaperItemFactory factory = mock(PaperItemFactory.class);
        when(factory.createItem(any(), any(), eq(AssetId.parse("shadow:helm")), anyInt()))
            .thenReturn(Optional.of(cosHelm));

        AssetRegistrySnapshot snap = companionSnapshot();
        PlayerWardrobeStore wStore = new PlayerWardrobeStore(tempDir.resolve("wardrobe.json"));
        WardrobeManager wm = new WardrobeManager(plugin, factory, null, new BetterModelHook(() -> false),
            wStore, () -> snap, () -> new EmojiReplacer(Map.of()));

        assertTrue(wm.unlockCosmetic(uid, "shadow:crown", "boss"));
        assertTrue(wm.equipCosmetic(p, AssetId.parse("shadow:crown")).ok());
        assertSame(cosHelm, helmSlot.get());
        assertTrue(wm.saveLoadout(p, "lobby", "lobby").ok());
        assertTrue(wm.unequipSlot(p, CosmeticDefinition.CosmeticSlot.HEAD).ok());
        assertSame(realHelm, helmSlot.get());
        assertTrue(wm.applyLoadout(p, "lobby").ok());
        assertSame(cosHelm, helmSlot.get());
        assertTrue(wm.deleteLoadout(p, "lobby").ok());
        assertFalse(wm.deleteLoadout(p, "lobby").ok());
        assertTrue(wm.remapWardrobeId(false, "shadow:crown", "ice:crown").contains("1"));
        wm.shutdown();
        assertSame(realHelm, helmSlot.get());

        MythicAssetsApi minimal = new MythicAssetsApi() {
            @Override public Optional<ItemDefinitionView> find(AssetId id) { return Optional.empty(); }
            @Override public Optional<ItemStack> createItem(AssetId id, int amount) { return Optional.empty(); }
            @Override public Optional<AssetId> identify(ItemStack stack) { return Optional.empty(); }
            @Override public Optional<String> findFontGlyph(AssetId id) { return Optional.empty(); }
            @Override public String replaceEmojis(String text) { return text; }
            @Override public String registryVersion() { return "v1"; }
            @Override public Optional<String> activeBuildId() { return Optional.empty(); }
            @Override public Collection<AssetId> listItemIds() { return List.of(); }
            @Override public Optional<AssetId> getCustomBlockAt(Block block) { return Optional.empty(); }
            @Override public boolean placeCustomBlock(Location location, AssetId blockId) { return false; }
            @Override public boolean breakCustomBlock(Location location, boolean drop) { return false; }
            @Override public Optional<AssetId> getFurnitureId(Entity entity) { return Optional.empty(); }
            @Override public String pixelSpace(int pixels) { return ""; }
        };
        assertTrue(minimal.listPetIds().isEmpty());
        assertTrue(minimal.listMountIds().isEmpty());
        assertFalse(minimal.hasUnlockedPet(uid, AssetId.parse("shadow:void_raven")));
        assertFalse(minimal.hasUnlockedMount(uid, AssetId.parse("shadow:duskfang")));
        verify(p, never()).setAllowFlight(true);
    }
}
