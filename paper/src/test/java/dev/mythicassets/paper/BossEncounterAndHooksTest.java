package dev.mythicassets.paper;

import dev.mythicassets.core.boss.RewardLedger;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.paper.boss.BossEncounterManager;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hook.MythicMobsHook;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("contract")
class BossEncounterAndHooksTest {

    private static BossDefinition bossDef(String fallbackMob) {
        return new BossDefinition(
            AssetId.parse("shadow:shadow_knight"),
            "Shadow Knight",
            "shadow_knight",
            "ShadowKnight",
            fallbackMob,
            true,
            true,
            new BossDefinition.RitualSpec(
                AssetId.parse("shadow:shadow_altar"),
                AssetId.parse("shadow:orb"),
                true, 20, 10_000L, null, null, 16.0
            ),
            List.of(
                new BossDefinition.TelegraphAttackSpec("cleave", BossDefinition.TelegraphShape.ARC, 4.5, 110.0, 2.0, 20, 8.0, null, null, "cleave", null),
                new BossDefinition.TelegraphAttackSpec("nova", BossDefinition.TelegraphShape.CIRCLE, 5.0, 360.0, 2.0, 25, 10.0, null, null, "nova", null)
            ),
            List.of(
                new BossDefinition.PhaseSpec("phase_2", 0.5, "shift", null, null, "Phase 2!")
            ),
            new BossDefinition.RewardSpec(
                List.of(),
                List.of("shadow:shadow_bow"),
                List.of("shadow:shadow_crown"),
                true, false, 32.0, 0.0
            ),
            "pack.yml"
        );
    }

    private static BetterModelHook mockBm(boolean available, boolean hasModel) {
        return new BetterModelHook(new BetterModelHook.Backend() {
            @Override public boolean isAvailable() { return available; }
            @Override public boolean hasModel(String modelId) { return available && hasModel; }
            @Override public boolean attachModel(Entity entity, String modelId) { return available && hasModel; }
            @Override public boolean detachModel(Entity entity) { return available; }
            @Override public boolean playEntityAnimation(Entity entity, String animation) { return available; }
            @Override public boolean stopEntityAnimation(Entity entity) { return available; }
            @Override public boolean playPlayerEmote(Player player, String animation, boolean loop) { return available; }
            @Override public boolean stopPlayerEmote(Player player) { return available; }
        });
    }

    private static MythicMobsHook mockMm(boolean available, boolean hasMob, Entity spawned) {
        return new MythicMobsHook(new MythicMobsHook.Adapter() {
            @Override public boolean isAvailable() { return available; }
            @Override public Optional<String> getMythicMobId(Entity entity) { return available ? Optional.of("ShadowKnight") : Optional.empty(); }
            @Override public Optional<ItemStack> resolveMythicItem(String itemId) { return Optional.empty(); }
            @Override public boolean hasMobType(String mobType) { return available && hasMob; }
            @Override public Optional<Entity> spawnMythicMob(String mobType, Location location) { return available && hasMob ? Optional.ofNullable(spawned) : Optional.empty(); }
            @Override public boolean despawnMob(Entity entity) { return available; }
        });
    }

    private static Player mockPlayer(UUID id, World world, double x, double y, double z) {
        Player p = mock(Player.class);
        when(p.getUniqueId()).thenReturn(id);
        when(p.isOnline()).thenReturn(true);
        when(p.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(p.getLocation()).thenReturn(new Location(world, x, y, z, 0f, 0f));
        return p;
    }

    @Test
    void blockedWithoutFallbackPreservesOrbAndFallbackModeAllowsStart() {
        Plugin plugin = mock(Plugin.class);
        World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(world.getPlayers()).thenReturn(List.of());

        RewardLedger ledger = new RewardLedger(null);
        EffectManager fx = new EffectManager(plugin, () -> new EmojiReplacer(Map.of()));
        BossDefinition noFallback = bossDef(null);

        BossEncounterManager blockedMgr = new BossEncounterManager(
            plugin, null, null, fx, mockBm(false, false), mockMm(false, false, null),
            ledger, AssetRegistrySnapshot::empty, () -> new EmojiReplacer(Map.of()), null,
            (loc, type) -> Optional.empty(), () -> 1000L
        );

        var check = blockedMgr.checkReadiness(noFallback);
        assertEquals(BossEncounterManager.ReadinessStatus.BLOCKED, check.status());
        assertFalse(check.canStart());

        ItemStack orb = mock(ItemStack.class);
        when(orb.getAmount()).thenReturn(3);
        Player p = mockPlayer(UUID.randomUUID(), world, 0, 64, 0);
        var res = blockedMgr.tryStartRitual(p, new Location(world, 0, 64, 0), orb, noFallback);
        assertFalse(res.started());
        verify(orb, never()).setAmount(anyInt());

        // Fallback allowed when fallbackMobType is configured and telegraphs exist
        Entity fbEntity = mock(Entity.class);
        when(fbEntity.getUniqueId()).thenReturn(UUID.randomUUID());
        BossEncounterManager fbMgr = new BossEncounterManager(
            plugin, null, null, fx, mockBm(false, false), mockMm(false, false, null),
            ledger, AssetRegistrySnapshot::empty, () -> new EmojiReplacer(Map.of()), null,
            (loc, type) -> Optional.of(fbEntity), () -> 1000L
        );
        BossDefinition withFallback = bossDef("WITHER_SKELETON");
        assertEquals(BossEncounterManager.ReadinessStatus.READY_FALLBACK, fbMgr.checkReadiness(withFallback).status());
        var fbRes = fbMgr.tryStartRitual(p, new Location(world, 1, 64, 1), orb, withFallback);
        assertTrue(fbRes.started());
        assertEquals(BossEncounterManager.ReadinessStatus.READY_FALLBACK, fbRes.readiness());
        verify(orb, times(1)).setAmount(2);
    }

    @Test
    void singleEncounterLockTelegraphHitboxInterruptAndIdempotentRewards(@TempDir Path tempDir) throws IOException {
        Plugin plugin = mock(Plugin.class);
        World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        Entity bossEntity = mock(Entity.class);
        when(bossEntity.getUniqueId()).thenReturn(UUID.randomUUID());

        Player p1 = mockPlayer(UUID.randomUUID(), world, 0, 64, 3.0); // inside ARC facing +Z
        Player p2 = mockPlayer(UUID.randomUUID(), world, 0, 64, -3.0); // behind boss (outside ARC)
        when(world.getPlayers()).thenReturn(List.of(p1, p2));

        ItemStack orb1 = mock(ItemStack.class);
        when(orb1.getAmount()).thenReturn(1);
        ItemStack orb2 = mock(ItemStack.class);
        when(orb2.getAmount()).thenReturn(1);

        Path ledgerFile = tempDir.resolve("boss-rewards.json");
        RewardLedger ledger = new RewardLedger(ledgerFile);
        EffectManager fx = new EffectManager(plugin, () -> new EmojiReplacer(Map.of()));
        fx.setQuality(p2.getUniqueId(), EffectManager.QualityMode.REDUCED);

        AtomicInteger grants = new AtomicInteger();
        List<BossEncounterManager.RewardGrant> grantList = new ArrayList<>();
        long[] clock = {10_000L};

        BossEncounterManager mgr = new BossEncounterManager(
            plugin, null, null, fx, mockBm(true, true), mockMm(true, true, bossEntity),
            ledger, AssetRegistrySnapshot::empty, () -> new EmojiReplacer(Map.of()),
            grant -> { grants.incrementAndGet(); grantList.add(grant); },
            (loc, type) -> Optional.empty(), () -> clock[0]
        );

        BossDefinition boss = bossDef("WITHER_SKELETON");
        Location altar = new Location(world, 0, 64, 0);
        String altarKey = BossEncounterManager.altarKey(altar);

        var r1 = mgr.tryStartRitual(p1, altar, orb1, boss);
        assertTrue(r1.started());
        verify(orb1, times(1)).setAmount(0);

        // Second player clicking same altar while encounter is active is rejected & Orb preserved
        var r2 = mgr.tryStartRitual(p2, altar, orb2, boss);
        assertFalse(r2.started());
        verify(orb2, never()).setAmount(anyInt());

        // Telegraph rendered to both normal & reduced viewers, then interrupted -> 0 damage
        assertTrue(mgr.triggerTelegraph(altarKey, "cleave", altar, 0f, List.of(p1, p2), false));
        verify(p1, atLeast(10)).spawnParticle(any(Particle.class), any(Location.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), any());
        verify(p2, atLeast(6)).spawnParticle(any(Particle.class), any(Location.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), any());
        assertTrue(mgr.interruptTelegraph(altarKey));
        assertEquals(0, mgr.executeTelegraphStrike(altarKey, altar, List.of(p1, p2)));
        verify(p1, never()).damage(anyDouble(), any(Entity.class));

        // Active telegraph strike damages only p1 (inside ARC), NOT p2 (behind)
        assertTrue(mgr.triggerTelegraph(altarKey, "cleave", altar, 0f, List.of(p1, p2), false));
        assertEquals(1, mgr.executeTelegraphStrike(altarKey, altar, List.of(p1, p2)));
        verify(p1, times(1)).damage(8.0, bossEntity);
        verify(p2, never()).damage(anyDouble(), any(Entity.class));

        // Phase transition check fires cleanly
        assertTrue(mgr.handlePhaseCheck(altarKey, 0.45, altar).isPresent());
        assertTrue(mgr.handlePhaseCheck(altarKey, 0.40, altar).isEmpty());

        // Preview telegraph & status formatting
        mgr.previewTelegraph(p1, boss, "nova", true);
        assertTrue(mgr.formatStatusReport().contains("shadow:shadow_knight"));

        // Defeat grants rewards once to both nearby participants and persists to RewardLedger
        List<UUID> rewarded = mgr.completeEncounter(altarKey);
        assertEquals(2, rewarded.size());
        assertEquals(2, grants.get());
        assertTrue(grantList.get(0).unlockedEmotes().contains("shadow:shadow_bow"));
        assertTrue(grantList.get(0).unlockedCosmetics().contains("shadow:shadow_crown"));

        // Cooldown blocks immediate re-summon without consuming orb2
        var cdRes = mgr.tryStartRitual(p2, altar, orb2, boss);
        assertFalse(cdRes.started());
        verify(orb2, never()).setAmount(anyInt());

        // Reload ledger from disk -> claims persist
        RewardLedger reloaded = new RewardLedger(ledgerFile);
        reloaded.load();
        assertEquals(2, reloaded.totalClaims());
        assertTrue(mgr.formatRewardsReport("shadow:shadow_knight").contains("2"));

        // Cancelled encounter grants zero rewards
        clock[0] = 30_000L;
        var r3 = mgr.tryStartRitual(p1, altar, orb1, boss);
        assertTrue(r3.started());
        assertTrue(mgr.cancelEncounter(altarKey, "test cancel"));
        assertEquals(0, mgr.activeEncounterCount());
        assertEquals(2, grants.get());
    }

    @Test
    void reflectionHooksReturnFalseSafelyWhenPluginsMissing() {
        BetterModelHook bm = new BetterModelHook(() -> false);
        assertFalse(bm.isAvailable());
        assertFalse(bm.hasModel("shadow_knight"));
        assertFalse(bm.attachModel(mock(Entity.class), "shadow_knight"));
        assertFalse(bm.detachModel(mock(Entity.class)));
        assertFalse(bm.playEntityAnimation(mock(Entity.class), "idle"));
        assertFalse(bm.stopEntityAnimation(mock(Entity.class)));
        assertFalse(bm.playPlayerEmote(mock(Player.class), "bow", false));
        assertFalse(bm.stopPlayerEmote(mock(Player.class)));

        MythicMobsHook mm = new MythicMobsHook(() -> false);
        assertFalse(mm.isAvailable());
        assertFalse(mm.hasMobType("ShadowKnight"));
        assertTrue(mm.spawnMythicMob("ShadowKnight", mock(Location.class)).isEmpty());
        assertFalse(mm.despawnMob(mock(Entity.class)));
        assertTrue(mm.getMythicMobId(mock(Entity.class)).isEmpty());
        assertTrue(mm.resolveMythicItem("item").isEmpty());
    }
}
