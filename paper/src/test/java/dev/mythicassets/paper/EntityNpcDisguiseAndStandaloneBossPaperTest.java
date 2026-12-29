package dev.mythicassets.paper;

import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.bbmodel.PropStateMachine;
import dev.mythicassets.core.boss.RewardLedger;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.core.model.EntityDefinition;
import dev.mythicassets.paper.boss.BossEncounterManager;
import dev.mythicassets.paper.entity.EntityManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hook.MythicMobsHook;
import dev.mythicassets.paper.model.StandaloneModelEngine;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("contract")
class EntityNpcDisguiseAndStandaloneBossPaperTest {

    private static BetterModelHook.Backend stubBackend(String targetModel, AtomicInteger attaches, AtomicInteger detaches, AtomicInteger anims) {
        return new BetterModelHook.Backend() {
            @Override public boolean isAvailable() { return true; }
            @Override public boolean hasModel(String modelId) { return targetModel.equals(modelId); }
            @Override public boolean attachModel(Entity entity, String modelId) { attaches.incrementAndGet(); return true; }
            @Override public boolean detachModel(Entity entity) { detaches.incrementAndGet(); return true; }
            @Override public boolean playEntityAnimation(Entity entity, String animation) { anims.incrementAndGet(); return true; }
            @Override public boolean stopEntityAnimation(Entity entity) { return true; }
            @Override public boolean playPlayerEmote(Player player, String animation, boolean loop) { anims.incrementAndGet(); return true; }
            @Override public boolean stopPlayerEmote(Player player) { detaches.incrementAndGet(); return true; }
        };
    }

    @Test
    void betterModelHookEnforcesSingleRendererOwnershipAndSwitchRevert() {
        AtomicInteger bmAttach = new AtomicInteger(), bmDetach = new AtomicInteger(), bmAnim = new AtomicInteger();
        AtomicInteger saAttach = new AtomicInteger(), saDetach = new AtomicInteger(), saAnim = new AtomicInteger();

        BetterModelHook hook = new BetterModelHook(stubBackend("demo:m", bmAttach, bmDetach, bmAnim));
        hook.setFallbackBackend(stubBackend("demo:m", saAttach, saDetach, saAnim));

        Entity ent = mock(Entity.class);
        UUID id = UUID.randomUUID();
        when(ent.getUniqueId()).thenReturn(id);

        assertTrue(hook.attachModel(ent, "demo:m", BbModelDefinition.RendererMode.AUTO));
        assertEquals(Optional.of(BetterModelHook.RendererOwner.BETTERMODEL), hook.getRendererOwner(id));
        assertEquals(1, bmAttach.get());
        assertEquals(0, saAttach.get());

        // Switch to STANDALONE -> must detach BETTERMODEL first!
        assertTrue(hook.switchRenderer(ent, "demo:m", BbModelDefinition.RendererMode.STANDALONE));
        assertEquals(Optional.of(BetterModelHook.RendererOwner.STANDALONE), hook.getRendererOwner(id));
        assertEquals(1, bmDetach.get());
        assertEquals(1, saAttach.get());

        // Animation routes strictly to active owner (STANDALONE)
        assertTrue(hook.playEntityAnimation(ent, "walk"));
        assertEquals(1, saAnim.get());
        assertEquals(0, bmAnim.get());
        assertTrue(hook.stopEntityAnimation(ent));

        // Revert restores BETTERMODEL atomically
        assertTrue(hook.revertRenderer(ent));
        assertEquals(Optional.of(BetterModelHook.RendererOwner.BETTERMODEL), hook.getRendererOwner(id));
        assertEquals(1, saDetach.get());
        assertEquals(2, bmAttach.get());

        assertTrue(hook.detachModel(ent));
        assertTrue(hook.getRendererOwner(id).isEmpty());
    }

    @Test
    void standaloneModelEngineSupportsEmoteRigAndSeatShoulderAnchors() {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("MythicAssets");
        StandaloneModelEngine engine = new StandaloneModelEngine(plugin, (host, bone, key, s) -> new StandaloneModelEngine.DisplayHandle() {
            @Override public void updateTransform(Location hostLocation, dev.mythicassets.core.bbmodel.BbAnimationEvaluator.BonePose pose, double scale) {}
            @Override public void remove() {}
        });

        String bbJson = """
            {
              "name": "rig",
              "resolution": {"width": 16, "height": 16},
              "elements": [{"uuid": "c1", "name": "c", "from": [0,0,0], "to": [4,4,4], "faces": {}}],
              "outliner": [{"uuid": "b1", "name": "body", "origin": [0,16,0], "rotation": [0,0,0], "children": ["c1"]}],
              "animations": [{"name": "wave", "loop": "once", "length": 1.0, "animators": {}}]
            }
            """;
        BbModelDocument doc = BbModelParser.parse(bbJson, null, "rig.bbmodel").document();
        BbModelDefinition def = new BbModelDefinition(
            AssetId.parse("demo:rig"), "models/bb/rig.bbmodel", BbModelDefinition.RendererMode.STANDALONE,
            1.0, Map.of("seat", "body", "shoulder", "body"), "wave", doc.allBoneNames(), List.of("wave"), List.of()
        );
        engine.registerCompiledModel(def, doc, BbModelCompiler.compile(def.id(), doc, 1.0));

        World w = mock(World.class);
        Player p = mock(Player.class);
        when(p.getUniqueId()).thenReturn(UUID.randomUUID());
        when(p.isValid()).thenReturn(true);
        when(p.isOnline()).thenReturn(true);
        when(p.getLocation()).thenReturn(new Location(w, 0, 64, 0));

        assertTrue(engine.playStandaloneEmote(p, "wave"));
        assertTrue(engine.getSeatAnchorLocation(p).isPresent());
        assertTrue(engine.getShoulderAnchorLocation(p).isPresent());
        assertEquals(1, engine.activeRigCount());
        assertTrue(engine.asFallbackBackend().stopPlayerEmote(p));
        assertEquals(0, engine.activeRigCount());
    }

    @Test
    void entityManagerHandlesDecorativePropNpcAndSafeDisguise() {
        AtomicInteger bmAttach = new AtomicInteger(), bmDetach = new AtomicInteger(), bmAnim = new AtomicInteger();
        BetterModelHook hook = new BetterModelHook(stubBackend("demo:m", bmAttach, bmDetach, bmAnim));
        AtomicLong clock = new AtomicLong(0L);

        EntityDefinition gateDef = new EntityDefinition(
            AssetId.parse("demo:gate"), EntityDefinition.EntityRole.DECORATIVE, "Gate", "demo:m",
            "ARMOR_STAND", 1.4, 2.2, 4.0, "idle", "open", null, null, Map.of(), List.of(), false, true, 32.0, "p"
        );
        EntityDefinition npcDef = new EntityDefinition(
            AssetId.parse("demo:npc"), EntityDefinition.EntityRole.NPC, "Greeter", "demo:m",
            "VILLAGER", 0.8, 1.8, 4.0, "idle", "wave", "Welcome!", "quest_1", Map.of(), List.of(), false, true, 24.0, "p"
        );
        EntityDefinition disguiseDef = new EntityDefinition(
            AssetId.parse("demo:morph"), EntityDefinition.EntityRole.DISGUISE, "Morph", "demo:m",
            null, 1.0, 2.0, 4.0, "idle", null, null, null, Map.of(), List.of(), false, true, 32.0, "p"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("demo:gate", gateDef, "demo:npc", npcDef, "demo:morph", disguiseDef), Map.of()
        );

        World w = mock(World.class);
        Location loc = new Location(w, 0, 64, 0);
        EntityManager mgr = new EntityManager(null, null, hook, () -> snap, (l, d) -> {
            LivingEntity e = mock(LivingEntity.class);
            when(e.getUniqueId()).thenReturn(UUID.randomUUID());
            when(e.getLocation()).thenReturn(l);
            return Optional.of(e);
        }, clock::get);

        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getLocation()).thenReturn(loc);
        when(player.isInvisible()).thenReturn(false);

        // Decorative prop state machine cycle
        var gateRes = mgr.spawnEntity(loc, gateDef.id());
        assertTrue(gateRes.ok());
        assertEquals(Optional.of(PropStateMachine.PropState.CLOSED), mgr.getPropState(gateRes.entity().getUniqueId()));
        assertTrue(mgr.interactEntity(player, gateRes.entity()).ok());
        assertEquals(Optional.of(PropStateMachine.PropState.OPENING), mgr.getPropState(gateRes.entity().getUniqueId()));
        clock.set(700L);
        mgr.tickProps();
        assertEquals(Optional.of(PropStateMachine.PropState.OPEN), mgr.getPropState(gateRes.entity().getUniqueId()));

        // NPC greet interaction
        var npcRes = mgr.spawnEntity(loc, npcDef.id());
        assertTrue(npcRes.ok());
        assertTrue(mgr.interactEntity(player, npcRes.entity()).ok());
        verify(player).sendMessage("[Greeter] Welcome!");

        // Disguise apply + PvP auto-restore + damage/quit restore
        assertTrue(mgr.applyDisguise(player, disguiseDef.id()).ok());
        assertTrue(mgr.isDisguised(player.getUniqueId()));
        assertEquals(Optional.of(disguiseDef.id()), mgr.getDisguiseId(player.getUniqueId()));
        verify(player).setInvisible(true);

        Player attacker = mock(Player.class);
        when(attacker.getUniqueId()).thenReturn(UUID.randomUUID());
        EntityDamageByEntityEvent pvpEv = mock(EntityDamageByEntityEvent.class);
        when(pvpEv.getEntity()).thenReturn(player);
        when(pvpEv.getDamager()).thenReturn(attacker);
        mgr.onDamageByEntity(pvpEv);
        assertFalse(mgr.isDisguised(player.getUniqueId()));

        // Damage & world change & quit cleanup
        assertTrue(mgr.applyDisguise(player, disguiseDef.id()).ok());
        EntityDamageEvent dmgEv = mock(EntityDamageEvent.class);
        when(dmgEv.getEntity()).thenReturn(player);
        mgr.onDamage(dmgEv);
        assertFalse(mgr.isDisguised(player.getUniqueId()));

        assertTrue(mgr.applyDisguise(player, disguiseDef.id()).ok());
        PlayerChangedWorldEvent worldEv = mock(PlayerChangedWorldEvent.class);
        when(worldEv.getPlayer()).thenReturn(player);
        mgr.onWorldChange(worldEv);
        assertFalse(mgr.isDisguised(player.getUniqueId()));

        assertTrue(mgr.applyDisguise(player, disguiseDef.id()).ok());
        PlayerQuitEvent quitEv = mock(PlayerQuitEvent.class);
        when(quitEv.getPlayer()).thenReturn(player);
        mgr.onQuit(quitEv);
        assertFalse(mgr.isDisguised(player.getUniqueId()));

        // Author inspector helpers
        assertEquals(8, EntityManager.computeHitboxWireframe(gateDef, loc).size());
        assertEquals(EntityManager.LodTier.FULL, EntityManager.evaluateLodTier(10.0, 32.0));
        assertEquals(EntityManager.LodTier.REDUCED, EntityManager.evaluateLodTier(24.0, 32.0));
        assertEquals(EntityManager.LodTier.CULLED, EntityManager.evaluateLodTier(40.0, 32.0));
        assertTrue(mgr.inspectEntity(npcRes.entity(), npcDef).contains("role=NPC"));

        mgr.shutdown();
        assertEquals(0, mgr.spawnedCount());
    }

    @Test
    void standaloneBossAiTriggersTelegraphWithoutMythicMobs(@TempDir Path tmp) {
        BossDefinition boss = new BossDefinition(
            AssetId.parse("demo:golem_boss"), "Golem Boss", null, null, "IRON_GOLEM", false, false,
            new BossDefinition.RitualSpec(null, null, false, 0, 0L, null, null, 20.0),
            List.of(new BossDefinition.TelegraphAttackSpec(
                "slam", BossDefinition.TelegraphShape.CIRCLE, 3.0, 90.0, 2.0, 20, 6.0, null, null, null, null
            )),
            List.of(), BossDefinition.RewardSpec.EMPTY, "p"
        );
        World w = mock(World.class);
        when(w.getName()).thenReturn("world");
        when(w.getPlayers()).thenReturn(List.of());
        Location altar = new Location(w, 0, 64, 0);

        BossEncounterManager mgr = new BossEncounterManager(
            null, null, null, null, new BetterModelHook(), new MythicMobsHook(() -> false),
            new RewardLedger(tmp.resolve("r.json")), AssetRegistrySnapshot::empty,
            () -> new EmojiReplacer(Map.of()), g -> {},
            (l, t) -> {
                Entity e = mock(Entity.class);
                when(e.getUniqueId()).thenReturn(UUID.randomUUID());
                when(e.getLocation()).thenReturn(l);
                return Optional.of(e);
            }, System::currentTimeMillis
        );

        Player p = mock(Player.class);
        when(p.getUniqueId()).thenReturn(UUID.randomUUID());
        when(p.isOnline()).thenReturn(true);
        when(p.getLocation()).thenReturn(new Location(w, 3, 64, 0));

        var res = mgr.tryStartRitual(p, altar, null, boss);
        assertTrue(res.started());
        String key = BossEncounterManager.altarKey(altar);
        assertTrue(mgr.tickStandaloneBossAi(key, List.of(p)));
        assertFalse(mgr.tickStandaloneBossAi(key, List.of(p))); // already telegraphing
        mgr.cancelAll();
    }
}
