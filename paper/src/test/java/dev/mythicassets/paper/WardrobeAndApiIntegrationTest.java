package dev.mythicassets.paper;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.api.MythicAssetsRegistryReloadEvent;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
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

import java.io.IOException;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("contract")
class WardrobeAndApiIntegrationTest {

    private static AssetRegistrySnapshot sampleSnapshot() {
        EmoteDefinition bow = new EmoteDefinition(
            AssetId.parse("shadow:shadow_bow"), "Shadow Bow", "shadow_bow",
            40, false, 2000L, null, null, "Hạ gục Shadow Knight", List.of("blocked_world"), false, "pack.yml"
        );
        CosmeticDefinition crown = new CosmeticDefinition(
            AssetId.parse("shadow:shadow_crown"), "Shadow Crown",
            CosmeticDefinition.CosmeticSlot.HEAD, AssetId.parse("shadow:shadow_helm"),
            "Hạ gục Shadow Knight", true, List.of(), false, "pack.yml"
        );
        CosmeticDefinition halo = new CosmeticDefinition(
            AssetId.parse("shadow:shadow_halo"), "Shadow Halo",
            CosmeticDefinition.CosmeticSlot.HEAD, AssetId.parse("shadow:shadow_helm"),
            "Sự kiện", false, List.of(), false, "pack.yml"
        );
        CosmeticDefinition staffSkin = new CosmeticDefinition(
            AssetId.parse("shadow:ice_staff"), "Ice Staff Skin",
            CosmeticDefinition.CosmeticSlot.WEAPON_SKIN, AssetId.parse("shadow:shadow_staff"),
            "Sự kiện mùa đông", true, List.of(), false, "pack.yml"
        );
        return new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("shadow:shadow_bow", bow),
            Map.of(
                "shadow:shadow_crown", crown,
                "shadow:shadow_halo", halo,
                "shadow:ice_staff", staffSkin
            )
        );
    }

    @Test
    void emotePreviewPlayCooldownAndAutoInterruptLifecycle(@TempDir Path tempDir) {
        Plugin plugin = mock(Plugin.class);
        World lobby = mock(World.class);
        when(lobby.getName()).thenReturn("lobby");
        World arena = mock(World.class);
        when(arena.getName()).thenReturn("arena_pvp");
        World blocked = mock(World.class);
        when(blocked.getName()).thenReturn("blocked_world");

        Player p = mock(Player.class);
        UUID uid = UUID.randomUUID();
        when(p.getUniqueId()).thenReturn(uid);
        when(p.getName()).thenReturn("Tester");
        when(p.getWorld()).thenReturn(lobby);
        when(p.getLocation()).thenReturn(new Location(lobby, 0, 64, 0));

        AtomicInteger stopCalls = new AtomicInteger();
        AtomicBoolean bmAvailable = new AtomicBoolean(true);
        BetterModelHook bm = new BetterModelHook(new BetterModelHook.Backend() {
            @Override public boolean isAvailable() { return bmAvailable.get(); }
            @Override public boolean hasModel(String modelId) { return true; }
            @Override public boolean attachModel(Entity entity, String modelId) { return true; }
            @Override public boolean detachModel(Entity entity) { return true; }
            @Override public boolean playEntityAnimation(Entity entity, String animation) { return true; }
            @Override public boolean stopEntityAnimation(Entity entity) { return true; }
            @Override public boolean playPlayerEmote(Player player, String animation, boolean loop) { return bmAvailable.get(); }
            @Override public boolean stopPlayerEmote(Player player) { stopCalls.incrementAndGet(); return true; }
        });

        PlayerWardrobeStore store = new PlayerWardrobeStore(tempDir.resolve("wardrobe.json"));
        EffectManager fx = new EffectManager(plugin, () -> new EmojiReplacer(Map.of()));
        long[] clock = {1_000L};
        AssetRegistrySnapshot snap = sampleSnapshot();
        WardrobeManager mgr = new WardrobeManager(plugin, null, fx, bm, store, () -> snap, () -> new EmojiReplacer(Map.of()), () -> clock[0]);
        mgr.setArenaWorlds(List.of("arena_*"));

        AssetId bowId = AssetId.parse("shadow:shadow_bow");

        // Preview works while locked without unlocking
        var previewRes = mgr.playEmote(p, bowId, true);
        assertTrue(previewRes.ok());
        assertFalse(store.hasEmote(uid, bowId.asString()));
        assertTrue(mgr.getActiveEmote(uid).isPresent());
        assertTrue(mgr.stopEmote(p, "done"));
        assertTrue(mgr.getActiveEmote(uid).isEmpty());

        // Locked play fails with unlock hint
        var lockedRes = mgr.playEmote(p, bowId, false);
        assertFalse(lockedRes.ok());
        assertTrue(lockedRes.message().contains("Shadow Knight"));

        // Unlock & play -> interrupted on movement > 0.15 blocks
        assertTrue(mgr.unlockEmote(uid, bowId.asString(), "boss_defeat"));
        assertTrue(mgr.playEmote(p, bowId, false).ok());
        // Cooldown blocks immediate replay
        assertFalse(mgr.playEmote(p, bowId, false).ok());
        PlayerMoveEvent move = mock(PlayerMoveEvent.class);
        when(move.getPlayer()).thenReturn(p);
        when(move.getTo()).thenReturn(new Location(lobby, 1.0, 64, 0));
        mgr.onMove(move);
        assertTrue(mgr.getActiveEmote(uid).isEmpty());

        // Interrupt on damage
        clock[0] = 5_000L;
        assertTrue(mgr.playEmote(p, bowId, false).ok());
        EntityDamageEvent dmg = mock(EntityDamageEvent.class);
        when(dmg.getEntity()).thenReturn(p);
        mgr.onDamage(dmg);
        assertTrue(mgr.getActiveEmote(uid).isEmpty());

        // Interrupt on world change & blocked in arena/disabled worlds
        clock[0] = 10_000L;
        assertTrue(mgr.playEmote(p, bowId, false).ok());
        when(p.getWorld()).thenReturn(arena);
        PlayerChangedWorldEvent wc = mock(PlayerChangedWorldEvent.class);
        when(wc.getPlayer()).thenReturn(p);
        mgr.onWorldChange(wc);
        assertTrue(mgr.getActiveEmote(uid).isEmpty());
        assertFalse(mgr.playEmote(p, bowId, false).ok());

        when(p.getWorld()).thenReturn(blocked);
        assertFalse(mgr.playEmote(p, bowId, false).ok());

        // Interrupt on death & quit, and graceful fallback when BetterModel missing (keeps unlock)
        when(p.getWorld()).thenReturn(lobby);
        bmAvailable.set(false);
        clock[0] = 15_000L;
        var fbEmote = mgr.playEmote(p, bowId, false);
        assertTrue(fbEmote.ok());
        assertTrue(fbEmote.message().contains("BetterModel"));
        assertTrue(store.hasEmote(uid, bowId.asString()));
        PlayerDeathEvent death = mock(PlayerDeathEvent.class);
        when(death.getEntity()).thenReturn(p);
        mgr.onDeath(death);
        assertTrue(mgr.getActiveEmote(uid).isEmpty());

        clock[0] = 20_000L;
        assertTrue(mgr.playEmote(p, bowId, false).ok());
        PlayerQuitEvent quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(p);
        mgr.onQuit(quit);
        assertTrue(mgr.getActiveEmote(uid).isEmpty());
        assertEquals(4, stopCalls.get());
    }

    @Test
    void cosmeticsPreserveRealItemsHideInArenaReportConflictsAndPersist(@TempDir Path tempDir) throws IOException {
        Plugin plugin = mock(Plugin.class);
        World lobby = mock(World.class);
        when(lobby.getName()).thenReturn("lobby");
        World arena = mock(World.class);
        when(arena.getName()).thenReturn("arena_1");

        ItemStack realHelm = mock(ItemStack.class);
        when(realHelm.clone()).thenReturn(realHelm);
        ItemStack cosmeticHelm = mock(ItemStack.class);
        ItemStack realWeapon = mock(ItemStack.class);
        when(realWeapon.clone()).thenReturn(realWeapon);
        ItemStack cosmeticWeapon = mock(ItemStack.class);

        AtomicReference<ItemStack> helmSlot = new AtomicReference<>(realHelm);
        AtomicReference<ItemStack> handSlot = new AtomicReference<>(realWeapon);

        PlayerInventory inv = mock(PlayerInventory.class);
        when(inv.getHelmet()).thenAnswer(a -> helmSlot.get());
        when(inv.getItemInMainHand()).thenAnswer(a -> handSlot.get());
        org.mockito.Mockito.doAnswer(a -> { helmSlot.set(a.getArgument(0)); return null; }).when(inv).setHelmet(any());
        org.mockito.Mockito.doAnswer(a -> { handSlot.set(a.getArgument(0)); return null; }).when(inv).setItemInMainHand(any());

        Player p = mock(Player.class);
        UUID uid = UUID.randomUUID();
        when(p.getUniqueId()).thenReturn(uid);
        when(p.getName()).thenReturn("Hero");
        when(p.getWorld()).thenReturn(lobby);
        when(p.getInventory()).thenReturn(inv);

        PaperItemFactory itemFactory = mock(PaperItemFactory.class);
        when(itemFactory.createItem(any(), any(), eq(AssetId.parse("shadow:shadow_helm")), anyInt()))
            .thenReturn(Optional.of(cosmeticHelm));
        when(itemFactory.createItem(any(), any(), eq(AssetId.parse("shadow:shadow_staff")), anyInt()))
            .thenReturn(Optional.of(cosmeticWeapon));

        Path file = tempDir.resolve("wardrobe.json");
        PlayerWardrobeStore store = new PlayerWardrobeStore(file);
        AssetRegistrySnapshot snap = sampleSnapshot();
        WardrobeManager mgr = new WardrobeManager(plugin, itemFactory, null, new BetterModelHook(() -> false),
            store, () -> snap, () -> new EmojiReplacer(Map.of()));
        mgr.setArenaWorlds(List.of("arena_*"));

        AssetId crownId = AssetId.parse("shadow:shadow_crown");
        AssetId haloId = AssetId.parse("shadow:shadow_halo");
        AssetId staffSkinId = AssetId.parse("shadow:ice_staff");

        assertFalse(mgr.equipCosmetic(p, crownId).ok());
        assertTrue(mgr.unlockCosmetic(uid, crownId.asString(), "boss"));
        assertTrue(mgr.unlockCosmetic(uid, haloId.asString(), "event"));
        assertTrue(mgr.unlockCosmetic(uid, staffSkinId.asString(), "event"));

        // Equip HEAD cosmetic -> backs up real helmet & displays cosmetic
        assertTrue(mgr.equipCosmetic(p, crownId).ok());
        assertSame(cosmeticHelm, helmSlot.get());

        // Slot conflict message when replacing HEAD cosmetic
        var replaceRes = mgr.equipCosmetic(p, haloId);
        assertTrue(replaceRes.ok());
        assertTrue(replaceRes.message().contains("shadow:shadow_crown"));

        // Equip crown back (hide_in_arena=true) + weapon skin
        assertTrue(mgr.equipCosmetic(p, crownId).ok());
        assertTrue(mgr.equipCosmetic(p, staffSkinId).ok());
        assertSame(cosmeticWeapon, handSlot.get());

        // Enter arena -> hides both cosmetics and restores EXACT real items
        when(p.getWorld()).thenReturn(arena);
        mgr.applyWorldCosmeticVisibility(p);
        assertTrue(mgr.isCosmeticHiddenInArena(uid, CosmeticDefinition.CosmeticSlot.HEAD));
        assertSame(realHelm, helmSlot.get());
        assertSame(realWeapon, handSlot.get());

        // Leave arena -> re-applies cosmetics
        when(p.getWorld()).thenReturn(lobby);
        mgr.applyWorldCosmeticVisibility(p);
        assertFalse(mgr.isCosmeticHiddenInArena(uid, CosmeticDefinition.CosmeticSlot.HEAD));
        assertSame(cosmeticHelm, helmSlot.get());
        assertSame(cosmeticWeapon, handSlot.get());

        // Unequip restores original real helmet
        assertTrue(mgr.unequipSlot(p, CosmeticDefinition.CosmeticSlot.HEAD).ok());
        assertSame(realHelm, helmSlot.get());
        assertFalse(mgr.unequipSlot(p, CosmeticDefinition.CosmeticSlot.HEAD).ok());

        // Summary, hide-others, audit, and persistence
        mgr.setHideOtherEmotes(uid, true);
        assertTrue(mgr.formatWardrobeSummary(p).contains("Hero"));
        assertTrue(mgr.formatUpgradeAudit().contains("khớp registry"));
        mgr.shutdown();
        assertSame(realWeapon, handSlot.get()); // shutdown restores overlay safely

        PlayerWardrobeStore reloaded = new PlayerWardrobeStore(file);
        reloaded.load();
        assertTrue(reloaded.hasCosmetic(uid, crownId.asString()));
        assertTrue(reloaded.getProfile(uid).hideOtherEmotes());
    }

    @Test
    void mythicAssetsApiDefaultMethodsAndReloadEventContractWorkForExternalAddons() {
        MythicAssetsApi minimalImpl = new MythicAssetsApi() {
            @Override public Optional<ItemDefinitionView> find(AssetId id) { return Optional.empty(); }
            @Override public Optional<ItemStack> createItem(AssetId id, int amount) { return Optional.empty(); }
            @Override public Optional<AssetId> identify(ItemStack stack) { return Optional.empty(); }
            @Override public Optional<String> findFontGlyph(AssetId id) { return Optional.empty(); }
            @Override public String replaceEmojis(String text) { return text; }
            @Override public String registryVersion() { return "b1"; }
            @Override public Optional<String> activeBuildId() { return Optional.of("b1"); }
            @Override public Collection<AssetId> listItemIds() { return List.of(); }
            @Override public Optional<AssetId> getCustomBlockAt(Block block) { return Optional.empty(); }
            @Override public boolean placeCustomBlock(Location location, AssetId blockId) { return false; }
            @Override public boolean breakCustomBlock(Location location, boolean drop) { return false; }
            @Override public Optional<AssetId> getFurnitureId(Entity entity) { return Optional.empty(); }
            @Override public String pixelSpace(int pixels) { return ""; }
        };

        // Backward-compatible defaults never break existing MythicAssetsApi implementations
        assertTrue(minimalImpl.listEffectIds().isEmpty());
        assertTrue(minimalImpl.listBossIds().isEmpty());
        assertTrue(minimalImpl.listEmoteIds().isEmpty());
        assertTrue(minimalImpl.listCosmeticIds().isEmpty());
        assertFalse(minimalImpl.hasUnlockedEmote(UUID.randomUUID(), AssetId.parse("shadow:shadow_bow")));
        assertFalse(minimalImpl.hasUnlockedCosmetic(UUID.randomUUID(), AssetId.parse("shadow:shadow_crown")));
        assertFalse(minimalImpl.isBetterModelAvailable());
        assertFalse(minimalImpl.isMythicMobsAvailable());

        MythicAssetsRegistryReloadEvent ev = new MythicAssetsRegistryReloadEvent("b1", "b2", "b2");
        assertEquals("b1", ev.getPreviousBuildId());
        assertEquals("b2", ev.getActiveBuildId());
        assertEquals("b2", ev.getRegistryVersion());
        assertNotNull(ev.getHandlers());
        verify(mock(Player.class), never()).setAllowFlight(true);
    }
}
