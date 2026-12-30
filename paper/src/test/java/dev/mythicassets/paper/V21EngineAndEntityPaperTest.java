package dev.mythicassets.paper;

import dev.mythicassets.core.bbmodel.BbAnimationEvaluator;
import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.EntityDefinition;
import dev.mythicassets.paper.api.event.MythicNpcInteractEvent;
import dev.mythicassets.paper.entity.EntityManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.model.StandaloneModelEngine;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * v2.1 Paper verification tests covering E12 (priority/blend/ONCE restore),
 * E13 (atomic renderer switch keeping old renderer on missing model),
 * E14 (prop debounce & persistPropStateOnUnload), E15 (cancellable NPC event & cooldown),
 * E16 (mob leash cap & unloaded chunk safety), and E17 (pre-existing invisibility preserved).
 */
@Tag("contract")
class V21EngineAndEntityPaperTest {

    private static BetterModelHook.Backend backend(String validModel, AtomicInteger attaches, AtomicInteger detaches) {
        return new BetterModelHook.Backend() {
            @Override public boolean isAvailable() { return true; }
            @Override public boolean hasModel(String modelId) { return validModel.equals(modelId); }
            @Override public boolean attachModel(Entity entity, String modelId) { attaches.incrementAndGet(); return true; }
            @Override public boolean detachModel(Entity entity) { detaches.incrementAndGet(); return true; }
            @Override public boolean playEntityAnimation(Entity entity, String animation) { return true; }
            @Override public boolean stopEntityAnimation(Entity entity) { return true; }
            @Override public boolean playPlayerEmote(Player player, String animation, boolean loop) { return true; }
            @Override public boolean stopPlayerEmote(Player player) { return true; }
        };
    }

    @Test
    void e12StandalonePriorityBlendAndOnceRestoreWork() {
        StandaloneModelEngine engine = new StandaloneModelEngine(null, (h, b, k, s) -> new StandaloneModelEngine.DisplayHandle() {
            @Override public void updateTransform(Location loc, BbAnimationEvaluator.BonePose pose, double scale) {}
            @Override public void remove() {}
        });
        String json = """
            {
              "name": "pri",
              "resolution": {"width": 16, "height": 16},
              "elements": [{"uuid": "c1", "name": "c", "from": [0,0,0], "to": [4,4,4], "faces": {}}],
              "outliner": [{"uuid": "b1", "name": "body", "origin": [0,0,0], "rotation": [0,0,0], "children": ["c1"]}],
              "animations": [
                {"name": "idle", "loop": "loop", "length": 1.0, "animators": {}},
                {"name": "walk", "loop": "loop", "length": 1.0, "animators": {}},
                {"name": "attack", "loop": "once", "length": 0.5, "animators": {}},
                {"name": "hit", "loop": "once", "length": 0.3, "animators": {}}
              ]
            }
            """;
        BbModelDocument doc = BbModelParser.parse(json, null, "pri.bbmodel").document();
        BbModelDefinition def = new BbModelDefinition(
            AssetId.parse("d:pri"), "models/bb/pri.bbmodel", BbModelDefinition.RendererMode.STANDALONE,
            1.0, Map.of(), "idle", doc.allBoneNames(), List.of("idle", "walk", "attack", "hit"), List.of()
        );
        engine.registerCompiledModel(def, doc, BbModelCompiler.compile(def.id(), doc));

        World w = mock(World.class);
        Entity e = mock(Entity.class);
        UUID id = UUID.randomUUID();
        when(e.getUniqueId()).thenReturn(id);
        when(e.isValid()).thenReturn(true);
        when(e.getLocation()).thenReturn(new Location(w, 0, 64, 0));

        assertTrue(engine.attachModel(e, "d:pri"));
        assertTrue(engine.playAnimation(e, "hit", BbAnimationEvaluator.AnimationPriority.HIT, 0.1));
        assertFalse(engine.playAnimation(e, "walk", BbAnimationEvaluator.AnimationPriority.WALK, 0.1));
        assertEquals(Optional.of("hit"), engine.getActiveAnimation(id));

        // After ONCE finishes (0.4s > 0.3s), engine automatically restores base animation 'idle'
        engine.tickAll(0.4);
        assertEquals(Optional.of("idle"), engine.getActiveAnimation(id));
        engine.shutdown();
        assertEquals(0, engine.activeRigCount());
    }

    @Test
    void e13SwitchRendererKeepsOldOwnerOnMissingModelAndHandles20Switches() {
        AtomicInteger bmA = new AtomicInteger(), bmD = new AtomicInteger();
        AtomicInteger saA = new AtomicInteger(), saD = new AtomicInteger();
        BetterModelHook hook = new BetterModelHook(backend("d:m", bmA, bmD));
        hook.setFallbackBackend(backend("d:m", saA, saD));

        Entity e = mock(Entity.class);
        UUID id = UUID.randomUUID();
        when(e.getUniqueId()).thenReturn(id);

        assertTrue(hook.attachModel(e, "d:m", BbModelDefinition.RendererMode.BETTERMODEL));
        // Failing switch to missing model must NOT detach current renderer!
        assertFalse(hook.switchRenderer(e, "d:missing", BbModelDefinition.RendererMode.STANDALONE));
        assertEquals(Optional.of(BetterModelHook.RendererOwner.BETTERMODEL), hook.getRendererOwner(id));
        assertEquals(0, bmD.get());

        // 20 alternating switches end cleanly with a single active owner
        for (int i = 0; i < 20; i++) {
            var mode = (i % 2 == 0) ? BbModelDefinition.RendererMode.STANDALONE : BbModelDefinition.RendererMode.BETTERMODEL;
            assertTrue(hook.switchRenderer(e, "d:m", mode));
        }
        assertEquals(Optional.of(BetterModelHook.RendererOwner.BETTERMODEL), hook.getRendererOwner(id));
        assertTrue(hook.detachModel(e));
        assertTrue(hook.getRendererOwner(id).isEmpty());
    }

    @Test
    void e14ToE17PropDebounceNpcCancelMobLeashCapAndPreExistingInvisibility() {
        AtomicLong clock = new AtomicLong(1_000L);
        EntityDefinition gate = new EntityDefinition(
            AssetId.parse("d:gate"), EntityDefinition.EntityRole.DECORATIVE, "Gate", "d:m",
            "ARMOR_STAND", 1.0, 2.0, 4.0, "idle", "open", null, null, Map.of(), List.of(), false, true, 32.0, "p"
        );
        EntityDefinition npc = new EntityDefinition(
            AssetId.parse("d:npc"), EntityDefinition.EntityRole.NPC, "NPC", "d:m",
            "VILLAGER", 0.8, 1.8, 4.0, "idle", "wave", "Hi!", "q1", Map.of(), List.of(), false, true, 32.0, "p"
        );
        EntityDefinition mob = new EntityDefinition(
            AssetId.parse("d:mob"), EntityDefinition.EntityRole.MOB, "Mob", "d:m",
            "ZOMBIE", 0.8, 1.8, 4.0, "idle", null, null, null, Map.of(), List.of(), false, true, 32.0, "p"
        );
        EntityDefinition disguise = new EntityDefinition(
            AssetId.parse("d:dis"), EntityDefinition.EntityRole.DISGUISE, "Dis", "d:m",
            null, 1.0, 2.0, 4.0, "idle", null, null, null, Map.of(), List.of(), false, true, 32.0, "p"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("d:gate", gate, "d:npc", npc, "d:mob", mob, "d:dis", disguise), Map.of()
        );
        AtomicInteger a = new AtomicInteger(), d = new AtomicInteger();
        BetterModelHook hook = new BetterModelHook(backend("d:m", a, d));
        World w = mock(World.class);
        when(w.isChunkLoaded(0, 0)).thenReturn(true);
        Location home = new Location(w, 0, 64, 0);

        EntityManager mgr = new EntityManager(null, null, hook, () -> snap, (l, def) -> {
            LivingEntity e = mock(LivingEntity.class);
            when(e.getUniqueId()).thenReturn(UUID.randomUUID());
            when(e.getLocation()).thenReturn(new Location(w, 50, 64, 0)); // far from home
            return Optional.of(e);
        }, clock::get);
        mgr.setActiveMobCap(1);
        mgr.setDefaultMobLeashDistance(10.0);

        Player p = mock(Player.class);
        when(p.getUniqueId()).thenReturn(UUID.randomUUID());
        when(p.isInvisible()).thenReturn(true); // already invisible before disguise!

        // E14: prop debounce rejects double click on same tick
        var gateEnt = mgr.spawnEntity(home, gate.id()).entity();
        assertTrue(mgr.interactEntity(p, gateEnt).ok());
        assertFalse(mgr.interactEntity(p, gateEnt).ok());
        clock.addAndGet(100L);
        assertTrue(mgr.interactEntity(p, gateEnt).ok());

        // E15: NPC cooldown & Cancellable event flag
        var npcEnt = mgr.spawnEntity(home, npc.id()).entity();
        assertTrue(mgr.interactEntity(p, npcEnt).ok());
        assertFalse(mgr.interactEntity(p, npcEnt).ok());
        MythicNpcInteractEvent ev = new MythicNpcInteractEvent(p, npc.id(), npcEnt, "q1", "Hi!");
        assertFalse(ev.isCancelled());
        ev.setCancelled(true);
        assertTrue(ev.isCancelled());

        // E16: mob cap + leash return (only when chunk loaded)
        assertTrue(mgr.spawnEntity(home, mob.id()).ok());
        assertFalse(mgr.spawnEntity(home, mob.id()).ok());
        assertEquals(1, mgr.tickMobLeashes());
        when(w.isChunkLoaded(0, 0)).thenReturn(false);
        assertEquals(0, mgr.tickMobLeashes());

        // E17: pre-existing invisibility preserved after disguise ends
        assertTrue(mgr.applyDisguise(p, disguise.id()).ok());
        assertTrue(mgr.removeDisguise(p, "done"));
        verify(p, times(2)).setInvisible(true); // once on apply, restored to true on remove
        mgr.shutdown();
    }
}
