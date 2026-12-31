package dev.mythicassets.core;

import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.author.VisualEditorSession;
import dev.mythicassets.core.author.VisualEditorSession.EditorState;
import dev.mythicassets.core.studio.CreatorStudioPipeline;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

@Tag("contract")
class V401DraftAndStudioTest {
    @TempDir Path root;

    @Test
    void legacyDraftRestoresAllFieldsAndResetUsesOpeningState() throws IOException {
        var store = new DraftLockStore(root.resolve("draft-locks.json"), () -> 1L);
        var custom = new EditorState("#55FF55", 70, "FLAME", 1.25, -0.25, 1.4);
        String legacy = """
            editor_draft:
              id: "shared"
              author: "Alice"
              color_hex: "#55FF55"
              duration_ticks: 70
              particle: "FLAME"
              sound_volume: 1.25
              anchor_offset_y: -0.25
              hitbox_scale: 1.40
            """;
        store.saveAndPersist("shared", "Alice", 0, legacy);
        var session = VisualEditorSession.open("shared", "Bob", "effect", EditorState.defaults(), store);
        assertEquals(custom, session.currentState());
        session.applyChange(EditorState.defaults());
        session.reset();
        assertEquals(custom, session.currentState());
        assertTrue(session.persist(store).saved());
        store.load();
        assertThrows(IllegalArgumentException.class,
            () -> VisualEditorSession.open("shared", "Bob", "model", null, store));
        assertEquals(custom, VisualEditorSession.open("shared", "Alice", "effect", null, store).currentState());
    }

    @Test
    void invalidDraftCannotBeReplacedWithDefaults() throws IOException {
        Path file = root.resolve("draft-locks.json");
        var store = new DraftLockStore(file, () -> 1L);
        store.saveAndPersist("demo", "Alice", 0, "schema: 1\nnamespace: demo");
        assertThrows(IllegalArgumentException.class,
            () -> VisualEditorSession.open("demo", "Bob", "model", null, store));
        Files.writeString(file, "{broken");
        assertThrows(IOException.class, store::load);
        assertEquals(1L, store.getDraft("demo").orElseThrow().revision());
        assertEquals("{broken", Files.readString(file));
    }

    @Test
    void failedWritePreservesRevisionAndCanBeRetried() throws IOException {
        Path file = root.resolve("draft-locks.json");
        var store = new DraftLockStore(file, () -> 1L);
        var session = VisualEditorSession.open("retry", "Alice", "model", null, store);
        assertTrue(session.persist(store).saved());
        var first = store.getDraft("retry").orElseThrow();
        session.applyChange(new EditorState("#FF5555", 50, "FLAME", 0.625, 0.125, 1.75));
        Path backup = Files.move(file, root.resolve("backup"));
        Files.createDirectory(file);
        assertThrows(IOException.class, () -> session.persist(store));
        assertEquals(first, store.getDraft("retry").orElseThrow());
        Files.delete(file);
        Files.move(backup, file);
        assertEquals(2L, session.persist(store).current().revision());
        store.load();
        assertEquals(session.currentState(), VisualEditorSession.open("retry", "Bob", "model", null, store).currentState());
    }

    @Test
    void missingManifestOrSkippedPackCannotCreateArtifacts() throws IOException {
        Path packs = root.resolve("packs");
        Path dist = root.resolve("dist");
        Files.createDirectories(packs.resolve("empty"));
        Files.writeString(Files.createDirectories(packs.resolve("readme")).resolve("README.md"), "demo");
        Files.writeString(Files.createDirectories(packs.resolve(".hidden")).resolve("pack.yml"), "schema: 1\nnamespace: test\n");
        CreatorStudioPipeline.scaffoldDraft(packs, "valid", "valid", "Alice");
        for (String id : new String[]{"empty", "readme", ".hidden"}) {
            var audit = CreatorStudioPipeline.auditPack(packs, id);
            assertFalse(audit.valid(), id);
            assertFalse(CreatorStudioPipeline.packageAndSign(packs, dist, id, "1.0", "test", new byte[32], 0L).ok());
            assertFalse(Files.exists(dist));
        }
        assertTrue(CreatorStudioPipeline.auditPack(packs, "valid").valid());
    }

    @Test
    void scaffoldNeverTruncatesAnExistingManifest() throws IOException {
        Path pack = CreatorStudioPipeline.scaffoldDraft(root, "demo", "demo", "Alice");
        Path manifest = pack.resolve("pack.yml");
        String edited = Files.readString(manifest) + "effects:\n  ring: {}\n";
        Files.writeString(manifest, edited);
        assertThrows(FileAlreadyExistsException.class,
            () -> CreatorStudioPipeline.scaffoldDraft(root, "demo", "demo", "Bob"));
        assertEquals(edited, Files.readString(manifest));
    }
}
