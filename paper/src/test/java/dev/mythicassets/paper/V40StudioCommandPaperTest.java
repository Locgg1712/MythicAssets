package dev.mythicassets.paper;

import dev.mythicassets.core.studio.CreatorStudioPipeline;
import dev.mythicassets.paper.command.MaCommand;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("contract")
class V40StudioCommandPaperTest {

    @Test
    void maStudioSupportsStatusAuditPackagePermissionsAndTabComplete(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        CreatorStudioPipeline.scaffoldDraft(packs, "demo_studio", "demo_studio", "Tester");

        MythicAssetsPlugin plugin = mock(MythicAssetsPlugin.class);
        when(plugin.getPacksDir()).thenReturn(packs);
        when(plugin.getDataFolder()).thenReturn(tmp.toFile());

        MaCommand cmd = new MaCommand(plugin);
        Command bukkitCmd = mock(Command.class);

        // Permission check
        List<String> deniedMsgs = new ArrayList<>();
        CommandSender noPerm = mock(CommandSender.class);
        when(noPerm.hasPermission(anyString())).thenReturn(false);
        doAnswer(inv -> { deniedMsgs.add(inv.getArgument(0, String.class)); return null; })
            .when(noPerm).sendMessage(anyString());
        cmd.onCommand(noPerm, bukkitCmd, "ma", new String[]{"studio", "status"});
        assertTrue(deniedMsgs.stream().anyMatch(m -> m.toLowerCase().contains("quyền")));

        List<String> sent = new ArrayList<>();
        CommandSender admin = mock(CommandSender.class);
        when(admin.hasPermission(anyString())).thenReturn(true);
        doAnswer(inv -> { sent.add(inv.getArgument(0, String.class)); return null; })
            .when(admin).sendMessage(anyString());

        // status
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"studio", "status"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("Creator Studio ready") && m.contains("packs=1") && m.contains("HmacSHA256")),
            "Unexpected status output: " + sent);

        // audit valid pack
        sent.clear();
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"studio", "audit", "demo_studio"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("Studio audit demo_studio: PASS")),
            "Unexpected audit output: " + sent);

        // audit missing pack
        sent.clear();
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"studio", "audit", "missing_pack"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("FAIL")),
            "Expected FAIL for missing pack: " + sent);

        // package valid pack
        sent.clear();
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"studio", "package", "demo_studio", "2.0.0"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("signed=HmacSHA256") && m.contains("verified=true")),
            "Unexpected package output: " + sent);
        assertTrue(Files.isRegularFile(tmp.resolve("studio-dist/demo_studio-2.0.0.zip")));
        assertTrue(Files.isRegularFile(tmp.resolve("studio-dist/demo_studio-2.0.0.manifest.json")));

        // tab completions
        assertEquals(List.of("status", "audit", "package"), cmd.onTabComplete(admin, bukkitCmd, "ma", new String[]{"studio", ""}));
        assertEquals(List.of("demo_studio"), cmd.onTabComplete(admin, bukkitCmd, "ma", new String[]{"studio", "audit", "d"}));
    }
}
