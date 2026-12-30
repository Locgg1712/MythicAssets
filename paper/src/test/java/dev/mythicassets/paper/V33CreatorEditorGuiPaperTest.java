package dev.mythicassets.paper;

import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.author.VisualEditorSession;
import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.paper.command.MaCommand;
import dev.mythicassets.paper.gui.CreatorEditorGui;
import dev.mythicassets.paper.model.StandaloneModelEngine;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("contract")
class V33CreatorEditorGuiPaperTest {

    @Test
    void creatorEditorGuiHandlesTuningUndoResetSaveAndCleanup(@TempDir Path tmp) throws IOException {
        DraftLockStore store = new DraftLockStore(tmp.resolve("draft-locks.json"), () -> 1_700_000_000_123L);
        CreatorEditorGui gui = new CreatorEditorGui(() -> store);

        UUID p1Id = UUID.randomUUID();
        Player p1 = mock(Player.class);
        when(p1.getUniqueId()).thenReturn(p1Id);
        when(p1.getName()).thenReturn("CreatorOne");

        // Action without open session gives helpful error
        assertTrue(gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.COLOR_NEXT).contains("chưa mở"));

        VisualEditorSession session = gui.openSession(p1, "boss_telegraph_v1", "effect", VisualEditorSession.EditorState.defaults());
        assertEquals(1, gui.activeSessionCount());
        assertEquals("#FFFFFF", session.currentState().colorHex());

        gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.COLOR_NEXT);
        assertEquals("#FF5555", session.currentState().colorHex());

        gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.DURATION_PLUS);
        assertEquals(50, session.currentState().durationTicks());

        gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.DURATION_MINUS);
        assertEquals(40, session.currentState().durationTicks());

        gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.HITBOX_PLUS);
        assertEquals(1.2, session.currentState().hitboxScale(), 1e-6);

        gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.ANCHOR_UP);
        assertEquals(0.25, session.currentState().anchorOffsetY(), 1e-6);

        gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.ANCHOR_DOWN);
        assertEquals(0.0, session.currentState().anchorOffsetY(), 1e-6);

        gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.HITBOX_MINUS);
        assertEquals(1.0, session.currentState().hitboxScale(), 1e-6);

        String saveMsg = gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.SAVE_DRAFT);
        assertTrue(saveMsg.contains("rev 1"));
        assertTrue(store.getDraft("boss_telegraph_v1").isPresent());
        assertTrue(Files.isRegularFile(tmp.resolve("draft-locks.json")));

        String undoMsg = gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.UNDO);
        assertTrue(undoMsg.contains("hoàn tác"));
        String resetMsg = gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.RESET);
        assertTrue(resetMsg.contains("đặt lại"));

        // Quit removes session
        gui.onQuit(new PlayerQuitEvent(p1, (net.kyori.adventure.text.Component) null));
        assertEquals(0, gui.activeSessionCount());

        // stopAll clears multiple sessions
        Player p2 = mock(Player.class);
        when(p2.getUniqueId()).thenReturn(UUID.randomUUID());
        when(p2.getName()).thenReturn("CreatorTwo");
        gui.openSession(p1, "d1", "effect", VisualEditorSession.EditorState.defaults());
        gui.openSession(p2, "d2", "model", VisualEditorSession.EditorState.defaults());
        assertEquals(2, gui.activeSessionCount());
        String stopMsg = gui.handleAction(p1Id, "CreatorOne", CreatorEditorGui.EditorAction.STOP_ALL);
        assertTrue(stopMsg.contains("2"));
        assertEquals(0, gui.activeSessionCount());
    }

    @Test
    void maCommandSupportsModelAuditAndEditorStopAll() throws IOException {
        Path fixture = Path.of("..", "fixtures", "showcase_packs", "standalone_automaton", "models", "bb", "guardian_golem.bbmodel");
        if (!Files.isRegularFile(fixture)) {
            fixture = Path.of("fixtures", "showcase_packs", "standalone_automaton", "models", "bb", "guardian_golem.bbmodel");
        }
        BbModelDocument doc = BbModelParser.parse(Files.readString(fixture), fixture.getParent(), "guardian_golem.bbmodel").document();
        BbModelDefinition def = new BbModelDefinition(
            AssetId.parse("standalone_automaton:guardian_golem"),
            "models/bb/guardian_golem.bbmodel",
            BbModelDefinition.RendererMode.STANDALONE,
            1.0,
            Map.of("head", "head"),
            "idle",
            doc.allBoneNames(),
            List.copyOf(doc.animations().keySet()),
            doc.unsupportedFeatures()
        );

        MythicAssetsPlugin plugin = mock(MythicAssetsPlugin.class);
        StandaloneModelEngine engine = new StandaloneModelEngine(plugin, (h, b, k, s) -> new StandaloneModelEngine.DisplayHandle() {
            @Override public void updateTransform(org.bukkit.Location loc, dev.mythicassets.core.bbmodel.BbAnimationEvaluator.BonePose pose, double scale) {}
            @Override public void remove() {}
        });
        engine.registerCompiledModel(def, doc, BbModelCompiler.compile(def.id(), doc));

        CreatorEditorGui gui = new CreatorEditorGui(() -> null);
        when(plugin.getStandaloneModelEngine()).thenReturn(engine);
        when(plugin.getCreatorEditorGui()).thenReturn(gui);

        List<String> sent = new ArrayList<>();
        CommandSender console = mock(CommandSender.class);
        when(console.hasPermission(anyString())).thenReturn(true);
        doAnswer(inv -> {
            sent.add(inv.getArgument(0, String.class));
            return null;
        }).when(console).sendMessage(anyString());

        MaCommand cmd = new MaCommand(plugin);
        Command bukkitCmd = mock(Command.class);

        cmd.onCommand(console, bukkitCmd, "ma", new String[]{"model", "audit", "standalone_automaton:guardian_golem"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("BBModel audit") && m.contains("0 lỗi")),
            "Expected audit summary in: " + sent);

        sent.clear();
        cmd.onCommand(console, bukkitCmd, "ma", new String[]{"editor", "stopall"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("Đã dừng toàn bộ 0 phiên editor")),
            "Expected stopall response in: " + sent);

        sent.clear();
        cmd.onCommand(console, bukkitCmd, "ma", new String[]{"editor"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("Active editor sessions: 0")),
            "Expected console editor status in: " + sent);
    }
}
