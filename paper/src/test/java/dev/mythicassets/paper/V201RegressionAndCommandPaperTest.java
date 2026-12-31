package dev.mythicassets.paper;

import dev.mythicassets.core.bbmodel.BbAnimationEvaluator;
import dev.mythicassets.core.bbmodel.PropStateMachine;
import dev.mythicassets.core.boss.RewardLedger;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.EntityDefinition;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.paper.boss.BossEncounterManager;
import dev.mythicassets.paper.entity.EntityManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hook.MythicMobsHook;
import dev.mythicassets.paper.model.StandaloneModelEngine;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.world.ChunkUnloadEvent;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Regression tests for v2.0.1 Paper fixes: R02 (MA-02), R03 (MA-03), R04 (MA-04),
 * R05 (MA-05), R06 (MA-06), R07 (MA-07), and R08 (MA-08 1:2:4 display scale).
 */
@Tag("contract")
class V201RegressionAndCommandPaperTest {

    private static Player mockPlayer(World world, String name, double x, double y, double z) {
        Player p = mock(Player.class);
        when(p.getUniqueId()).thenReturn(UUID.randomUUID());
        when(p.getName()).thenReturn(name);
        when(p.isOnline()).thenReturn(true);
        when(p.getWorld()).thenReturn(world);
        when(p.getLocation()).thenReturn(new Location(world, x, y, z));
        return p;
    }

    @Test
    void r02ToR05PartnerEmoteAndGroupPoseRulesEnforced() {
        World w = mock(World.class);
        when(w.getName()).thenReturn("lobby");
        Player a = mockPlayer(w, "Alice", 0, 64, 0);
        Player b = mockPlayer(w, "Bob", 2, 64, 0);
        Player c = mockPlayer(w, "Carol", 1, 64, 0);

        AssetId duoId = AssetId.parse("d:duo");
        AssetId grpId = AssetId.parse("d:grp");
        EmoteDefinition duo = new EmoteDefinition(
            duoId, "Duo", "duo_anim", 40, false, 1000L, null, null, "h", List.of(), false, true, 4.0, "p"
        );
        EmoteDefinition grp = new EmoteDefinition(
            grpId, "Group", "grp_anim", 40, true, 0L, null, null, "h", List.of(), false, false, 4.0, "p", true, 2, "social"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(duoId.asString(), duo, grpId.asString(), grp), Map.of()
        );
        PlayerWardrobeStore store = new PlayerWardrobeStore(null);
        AtomicLong clock = new AtomicLong(1_000L);
        WardrobeManager wm = new WardrobeManager(
            null, null, null, new BetterModelHook(() -> false), store, () -> snap, () -> new EmojiReplacer(Map.of()), clock::get
        );
        wm.unlockEmote(a.getUniqueId(), duoId.asString(), "t");
        wm.unlockEmote(a.getUniqueId(), grpId.asString(), "t");
        wm.unlockEmote(c.getUniqueId(), grpId.asString(), "t");

        // R02 (MA-02): solo play of partner-required emote rejected; preview allowed
        assertFalse(wm.playEmote(a, duoId, false).ok());
        assertTrue(wm.playEmote(a, duoId, true).ok());
        wm.stopEmote(a, null);

        // R03 (MA-03): if B enables hideOtherEmotes after invite, accept is rejected
        assertTrue(wm.invitePartnerEmote(a, b, duoId).ok());
        wm.setHideOtherEmotes(b.getUniqueId(), true);
        assertFalse(wm.acceptPartnerEmote(b, a).ok());
        assertTrue(wm.getActiveEmote(a.getUniqueId()).isEmpty());
        assertTrue(wm.getActiveEmote(b.getUniqueId()).isEmpty());
        wm.setHideOtherEmotes(b.getUniqueId(), false);

        // R04 (MA-04): cooldown enforced at 1999ms, allowed at 2000ms
        assertTrue(wm.invitePartnerEmote(a, b, duoId).ok());
        assertTrue(wm.acceptPartnerEmote(b, a).ok());
        wm.stopEmote(a, "done");
        clock.set(1_999L);
        assertFalse(wm.invitePartnerEmote(a, b, duoId).ok());
        clock.set(2_000L);
        assertTrue(wm.invitePartnerEmote(a, b, duoId).ok());
        assertTrue(wm.acceptPartnerEmote(b, a).ok());
        wm.stopEmote(a, "done");

        // R05 (MA-05): B cannot join C while still in A; leaving A lets B join C cleanly
        assertTrue(wm.createGroupPose(a, grpId).ok());
        assertTrue(wm.createGroupPose(c, grpId).ok());
        assertTrue(wm.joinGroupPose(b, a).ok());
        assertFalse(wm.joinGroupPose(b, c).ok());
        assertTrue(wm.leaveGroupPose(b, "switch"));
        assertEquals(1, wm.getGroupPose(a.getUniqueId()).orElseThrow().participants().size());
        assertTrue(wm.joinGroupPose(b, c).ok());
        assertTrue(wm.leaveGroupPose(a, "close A"));
        assertTrue(wm.getGroupPose(b.getUniqueId()).isPresent());
        assertEquals(c.getUniqueId(), wm.getGroupPose(b.getUniqueId()).orElseThrow().hostId());
        wm.shutdown();
        assertEquals(0, wm.activeGroupPoseCount());
    }

    @Test
    void r06PropAutoTicksWithoutManualCallsAndCleansOnChunkUnload() {
        AtomicLong clock = new AtomicLong(0L);
        AtomicReference<Runnable> scheduledTask = new AtomicReference<>();
        AtomicInteger cancels = new AtomicInteger();

        EntityDefinition gateDef = new EntityDefinition(
            AssetId.parse("d:gate"), EntityDefinition.EntityRole.DECORATIVE, "Gate", null,
            "ARMOR_STAND", 1.4, 2.2, 4.0, "idle", "open", null, null, Map.of(), List.of(), false, true, 32.0, "p"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("d:gate", gateDef), Map.of()
        );
        World w = mock(World.class);
        Location loc = new Location(w, 0, 64, 0);
        EntityManager mgr = new EntityManager(null, null, new BetterModelHook(() -> false), () -> snap, (l, d) -> {
            LivingEntity e = mock(LivingEntity.class);
            when(e.getUniqueId()).thenReturn(UUID.randomUUID());
            when(e.getLocation()).thenReturn(l);
            return Optional.of(e);
        }, clock::get, (task, delay, period) -> {
            scheduledTask.set(task);
            return () -> {
                cancels.incrementAndGet();
                scheduledTask.set(null);
            };
        });

        Player p = mockPlayer(w, "P", 0, 64, 0);
        var res = mgr.spawnEntity(loc, gateDef.id());
        assertTrue(res.ok());
        assertFalse(mgr.isPropTickTaskRunning());

        assertTrue(mgr.interactEntity(p, res.entity()).ok());
        assertTrue(mgr.isPropTickTaskRunning());
        clock.set(700L);
        scheduledTask.get().run();
        assertEquals(PropStateMachine.PropState.OPEN, mgr.getPropState(res.entity().getUniqueId()).orElseThrow());
        assertFalse(mgr.isPropTickTaskRunning());
        assertTrue(cancels.get() >= 1);

        // ChunkUnloadEvent removes spawned prop
        Chunk chunk = mock(Chunk.class);
        when(chunk.getEntities()).thenReturn(new Entity[] {res.entity()});
        ChunkUnloadEvent unload = mock(ChunkUnloadEvent.class);
        when(unload.getChunk()).thenReturn(chunk);
        mgr.onChunkUnload(unload);
        assertEquals(0, mgr.spawnedCount());
    }

    @Test
    void r07StandaloneBossAiAutoSchedulesAndCancelsOnComplete(@TempDir Path tmp) {
        AtomicLong clock = new AtomicLong(1_000L);
        AtomicReference<Runnable> aiTask = new AtomicReference<>();
        AtomicInteger cancels = new AtomicInteger();

        BossDefinition boss = new BossDefinition(
            AssetId.parse("d:golem"), "Golem", null, null, "IRON_GOLEM", false, false,
            new BossDefinition.RitualSpec(null, null, false, 0, 0L, null, null, 20.0),
            List.of(
                new BossDefinition.TelegraphAttackSpec("slam", BossDefinition.TelegraphShape.CIRCLE, 3.0, 90.0, 2.0, 20, 6.0, null, null, null, null),
                new BossDefinition.TelegraphAttackSpec("cleave", BossDefinition.TelegraphShape.ARC, 4.0, 120.0, 2.0, 20, 6.0, null, null, null, null)
            ),
            List.of(), BossDefinition.RewardSpec.EMPTY, "p"
        );
        World w = mock(World.class);
        when(w.getName()).thenReturn("world");
        Player p = mockPlayer(w, "Hero", 3, 64, 0);
        when(w.getPlayers()).thenReturn(List.of(p));
        Location altar = new Location(w, 0, 64, 0);

        BossEncounterManager mgr = new BossEncounterManager(
            null, null, null, null, new BetterModelHook(() -> false), new MythicMobsHook(() -> false),
            new RewardLedger(tmp.resolve("r.json")), AssetRegistrySnapshot::empty,
            () -> new EmojiReplacer(Map.of()), g -> {},
            (l, t) -> {
                Entity e = mock(Entity.class);
                when(e.getUniqueId()).thenReturn(UUID.randomUUID());
                when(e.getLocation()).thenReturn(l);
                when(e.getWorld()).thenReturn(w);
                return Optional.of(e);
            }, clock::get, (task, d, per) -> {
                aiTask.set(task);
                return () -> {
                    cancels.incrementAndGet();
                    aiTask.set(null);
                };
            }
        );

        assertTrue(mgr.tryStartRitual(p, altar, null, boss).started());
        assertEquals(1, mgr.activeStandaloneAiTaskCount());
        // Trigger attack via scheduled task
        aiTask.get().run();
        // Immediately re-running does not double-fire during active telegraph/cooldown
        aiTask.get().run();

        String key = BossEncounterManager.altarKey(altar);
        mgr.completeEncounter(key);
        assertEquals(0, mgr.activeStandaloneAiTaskCount());
        assertEquals(1, cancels.get());
    }

    @Test
    void r08DisplayTransformationScalesExactly1To2To4() {
        World w = mock(World.class);
        Location loc = new Location(w, 0, 64, 0, 0f, 0f);
        BbAnimationEvaluator.BonePose rest = new BbAnimationEvaluator.BonePose(
            "head", new double[] {0, 1, 0}, new double[] {0, 0, 0}, new double[] {1, 1, 1}, true, false
        );
        var half = StandaloneModelEngine.computeDisplayTransformation(loc, rest, 0.5);
        var one = StandaloneModelEngine.computeDisplayTransformation(loc, rest, 1.0);
        var two = StandaloneModelEngine.computeDisplayTransformation(loc, rest, 2.0);
        assertEquals(0.5f, half.getScale().x(), 1e-5f);
        assertEquals(1.0f, one.getScale().x(), 1e-5f);
        assertEquals(2.0f, two.getScale().x(), 1e-5f);
        assertEquals(one.getScale().x() / half.getScale().x(), two.getScale().x() / one.getScale().x(), 1e-5f);
    }

    @Test
    void maCommandRoutesPermissionsAuthorRecolorAndTabCompletions(@TempDir Path tmp) throws java.io.IOException {
        dev.mythicassets.paper.MythicAssetsPlugin plugin = mock(dev.mythicassets.paper.MythicAssetsPlugin.class);
        io.papermc.paper.plugin.configuration.PluginMeta meta = mock(io.papermc.paper.plugin.configuration.PluginMeta.class);
        when(meta.getVersion()).thenReturn("2.0.1");
        when(plugin.getPluginMeta()).thenReturn(meta);
        when(plugin.getActiveSnapshot()).thenReturn(AssetRegistrySnapshot.empty());
        Path packs = tmp.resolve("packs");
        Path drafts = tmp.resolve("drafts");
        Path backups = tmp.resolve("backups");
        java.nio.file.Files.createDirectories(packs.resolve("demo"));
        java.nio.file.Files.writeString(packs.resolve("demo/pack.yml"),
            "schema: 1\nnamespace: demo\neffects:\n  glow:\n    type: AURA\n    color: \"#8A2BE2\"\n");
        when(plugin.getPacksDir()).thenReturn(packs);
        when(plugin.getDraftsDir()).thenReturn(drafts);
        when(plugin.getBackupsDir()).thenReturn(backups);
        when(plugin.getBuildStore()).thenReturn(new dev.mythicassets.core.storage.BuildStore(tmp.resolve("builds")));
        when(plugin.getMetricsTracker()).thenReturn(new dev.mythicassets.core.perf.TickMetricsTracker());
        when(plugin.getStandaloneModelEngine()).thenReturn(new StandaloneModelEngine(null, (h, b, k, s) -> null));
        when(plugin.getEntityManager()).thenReturn(new EntityManager(null, null, new BetterModelHook(() -> false), AssetRegistrySnapshot::empty));

        dev.mythicassets.paper.command.MaCommand cmd = new dev.mythicassets.paper.command.MaCommand(plugin);
        org.bukkit.command.Command bukkitCmd = mock(org.bukkit.command.Command.class);

        org.bukkit.command.CommandSender op = mock(org.bukkit.command.CommandSender.class);
        when(op.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        org.bukkit.command.CommandSender guest = mock(org.bukkit.command.CommandSender.class);
        when(guest.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(false);

        // No-arg usage & unknown subcommand
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {}));
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"unknown_sub"}));

        // Non-OP permission denied on admin commands
        assertTrue(cmd.onCommand(guest, bukkitCmd, "ma", new String[] {"author", "recolor", "demo", "ice", "ice"}));
        assertFalse(java.nio.file.Files.exists(drafts.resolve("ice")));

        // A failed draft store load must not silently disable conflict checking.
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"author", "recolor", "demo", "ice", "ice"}));
        assertFalse(java.nio.file.Files.exists(drafts.resolve("ice")));
        when(plugin.getDraftLockStore()).thenReturn(new dev.mythicassets.core.author.DraftLockStore(
            tmp.resolve("draft-locks.json"), System::currentTimeMillis));
        when(op.getName()).thenReturn("Admin");

        // OP recolor -> drafts/ice (keeps active pack clean), activate -> packs/demo, restore -> original
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"author", "recolor", "demo", "ice", "ice"}));
        assertTrue(java.nio.file.Files.isRegularFile(drafts.resolve("ice/pack.yml")));
        assertTrue(java.nio.file.Files.readString(packs.resolve("demo/pack.yml")).contains("#8A2BE2"));

        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"author", "activate", "ice", "demo"}));
        assertTrue(java.nio.file.Files.readString(packs.resolve("demo/pack.yml")).contains("#38BDF8"));

        String backupName = java.nio.file.Files.list(backups).findFirst().orElseThrow().getFileName().toString();
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"author", "restore", backupName, "demo"}));
        assertTrue(java.nio.file.Files.readString(packs.resolve("demo/pack.yml")).contains("#8A2BE2"));

        // Missing args & read-only commands
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"author"}));
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"entity", "list"}));
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"model", "list"}));
        assertTrue(cmd.onCommand(op, bukkitCmd, "ma", new String[] {"perf"}));

        // Tab completions
        assertTrue(cmd.onTabComplete(op, bukkitCmd, "ma", new String[] {"author", ""}).contains("activate"));
        assertTrue(cmd.onTabComplete(op, bukkitCmd, "ma", new String[] {"author", ""}).contains("restore"));
        assertTrue(cmd.onTabComplete(op, bukkitCmd, "ma", new String[] {"list", ""}).contains("entities"));
    }
}
