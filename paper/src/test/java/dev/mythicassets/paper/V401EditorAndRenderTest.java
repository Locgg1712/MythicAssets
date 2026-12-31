package dev.mythicassets.paper;

import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.author.VisualEditorSession.EditorState;
import dev.mythicassets.core.bbmodel.BbAnimationEvaluator.BonePose;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.perf.TickMetricsTracker;
import dev.mythicassets.paper.command.MaCommand;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.gui.CreatorEditorGui;
import dev.mythicassets.paper.model.StandaloneModelEngine;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static dev.mythicassets.paper.gui.CreatorEditorGui.EditorAction.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("contract")
class V401EditorAndRenderTest {
    private Player player(String name) {
        Player player = mock(Player.class);
        when(player.getName()).thenReturn(name);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.hasPermission("mythicassets.admin")).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        return player;
    }

    @Test
    void editorRejectsStaleWriterAndReopensLatestState(@TempDir Path root) throws IOException {
        var store = new DraftLockStore(root.resolve("draft-locks.json"), System::currentTimeMillis);
        var gui = new CreatorEditorGui(() -> store);
        var plugin = mock(MythicAssetsPlugin.class);
        when(plugin.getCreatorEditorGui()).thenReturn(gui);
        var command = new MaCommand(plugin);
        var args = new String[]{"editor", "effect", "shared"};
        Player alice = player("Alice");
        Player bob = player("Bob");
        command.onCommand(alice, mock(Command.class), "ma", args);
        command.onCommand(bob, mock(Command.class), "ma", args);
        gui.handleAction(alice.getUniqueId(), "Alice", COLOR_NEXT);
        assertTrue(gui.handleAction(alice.getUniqueId(), "Alice", SAVE_DRAFT).contains("rev 1"));
        gui.handleAction(bob.getUniqueId(), "Bob", DURATION_PLUS);
        assertTrue(gui.handleAction(bob.getUniqueId(), "Bob", SAVE_DRAFT).contains("Xung đột"));
        assertEquals(50, gui.getSession(bob.getUniqueId()).orElseThrow().currentState().durationTicks());
        assertTrue(gui.handleAction(alice.getUniqueId(), "Alice", SAVE_DRAFT).contains("rev 2"));
        store.load();
        assertEquals("Alice", store.getDraft("shared").orElseThrow().author());
        command.onCommand(bob, mock(Command.class), "ma", args);
        assertEquals("#FF5555", gui.getSession(bob.getUniqueId()).orElseThrow().currentState().colorHex());
    }

    @Test
    void editorReportsWriteFailureAndRetainsChanges(@TempDir Path root) throws IOException {
        Path blocked = Files.writeString(root.resolve("blocked"), "file");
        var store = new DraftLockStore(blocked.resolve("draft-locks.json"), System::currentTimeMillis);
        var gui = new CreatorEditorGui(() -> store);
        Player alice = player("Alice");
        var session = gui.openSession(alice, "shared", "effect", EditorState.defaults());
        gui.handleAction(alice.getUniqueId(), "Alice", COLOR_NEXT);
        assertTrue(gui.handleAction(alice.getUniqueId(), "Alice", SAVE_DRAFT).contains("Chưa lưu"));
        assertTrue(store.getDraft("shared").isEmpty());
        assertEquals("#FF5555", session.currentState().colorHex());
        Files.delete(blocked);
        assertTrue(gui.handleAction(alice.getUniqueId(), "Alice", SAVE_DRAFT).contains("rev 1"));
    }

    @Test
    void reloadRebindsLiveRigAndDropsRemovedModels(@TempDir Path root) throws IOException {
        String path = "models/bb/guardian_golem.bbmodel";
        String original = Files.readString(Path.of("../fixtures/showcase_packs/standalone_automaton", path));
        int firstFrame = original.indexOf("\"animators\"");
        String changed = original.substring(0, firstFrame)
            + original.substring(firstFrame).replaceFirst("\"y\": 0", "\"y\": 16");
        assertNotEquals(original, changed);
        Path file = root.resolve("demo").resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(root.resolve("demo/pack.yml"), "schema: 1\nnamespace: demo\n");
        Files.writeString(file, original);
        var doc = BbModelParser.parse(original, file.getParent(), path).document();
        var def = new BbModelDefinition(AssetId.parse("demo:golem"), path,
            BbModelDefinition.RendererMode.STANDALONE, 1, Map.of(), "idle", doc.allBoneNames(),
            List.copyOf(doc.animations().keySet()), doc.unsupportedFeatures());
        var snapshot = mock(AssetRegistrySnapshot.class);
        when(snapshot.models()).thenReturn(Map.of("demo:golem", def));
        Map<String, Double> displayed = new HashMap<>();
        var engine = new StandaloneModelEngine(null, (entity, bone, key, scale) -> new StandaloneModelEngine.DisplayHandle() {
            @Override public void updateTransform(Location loc, BonePose pose, double s) {
                displayed.put(bone, pose.translationBlocks()[1]);
            }
            @Override public void remove() { displayed.remove(bone); }
        });
        Entity host = mock(Entity.class);
        when(host.isValid()).thenReturn(true);
        when(host.getUniqueId()).thenReturn(UUID.randomUUID());
        when(host.getLocation()).thenReturn(new Location(null, 0, 0, 0));
        engine.reloadFromPacks(root, snapshot);
        assertTrue(engine.attachModel(host, "demo:golem"));
        double before = displayed.get("body");
        Files.writeString(file, changed);
        engine.reloadFromPacks(root, snapshot);
        assertEquals(before + 1, displayed.get("body"), 1e-8);
        Files.writeString(file, original);
        engine.reloadFromPacks(root, snapshot);
        assertEquals(before, displayed.get("body"), 1e-8);
        engine.reloadFromPacks(root, null);
        assertEquals(0, engine.activeRigCount());
        assertTrue(displayed.isEmpty());
        assertEquals(0, engine.getPoseCache().size());
    }

    @Test
    void frameEmissionMatchesGuardForNearAndFarViewers() {
        World world = mock(World.class);
        Player viewer = player("Viewer");
        var origin = new Location(world, 0, 64, 0);
        var manager = new EffectManager(null, () -> null);
        var aura = new EffectDefinition(AssetId.parse("demo:aura"), EffectDefinition.EffectType.AURA,
            "END_ROD", null, 1.2, 6, 0.15, 1, 20, 20, null, 1, 1, null, EffectDefinition.EffectAudience.ALL,
            80, EffectDefinition.ReducedEffectSpec.DEFAULT, "pack.yml");
        for (int millis : new int[]{1, 5, 12}) {
            for (int distance : new int[]{5, 16, 40, 41, 60}) {
                var tracker = new TickMetricsTracker(16, 3, 8);
                for (int i = 0; i < 16; i++) {
                    tracker.recordNanos(millis * 1_000_000L);
                }
                manager.setMetricsTracker(tracker);
                when(viewer.getLocation()).thenReturn(new Location(world, distance, 64, 0));
                boolean expected = manager.shouldRenderForViewer(false, distance);
                int sent = manager.renderFrame(viewer, origin, null, aura, 0.5, false, List.of(viewer));
                assertEquals(expected, sent > 0, "ms=" + millis + " distance=" + distance);
            }
        }
    }
}
