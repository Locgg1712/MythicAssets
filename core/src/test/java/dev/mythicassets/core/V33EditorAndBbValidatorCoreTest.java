package dev.mythicassets.core;

import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.author.VisualEditorSession;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelExportValidator;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.ValidationIssue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class V33EditorAndBbValidatorCoreTest {

    @Test
    void visualEditorSessionSupportsUndoResetDiffAndOptimisticDraftSave(@TempDir Path tmp) throws IOException {
        Path storeFile = tmp.resolve("draft-locks.json");
        DraftLockStore store = new DraftLockStore(storeFile, () -> 1_700_000_000_000L);
        VisualEditorSession session = new VisualEditorSession("fx_solar_nova", "builder_a", VisualEditorSession.EditorState.defaults());

        assertFalse(session.isDirty());
        assertEquals(0, session.undoDepth());
        assertTrue(session.formatDiff().contains("Không có thay đổi"));
        assertFalse(session.undo());

        VisualEditorSession.EditorState step1 = new VisualEditorSession.EditorState("#FF5555", 60, "FLAME", 1.2, 0.5, 1.4);
        session.applyChange(step1);
        // Repeating identical state should not push onto undo stack
        session.applyChange(step1);
        assertEquals(1, session.undoDepth());
        assertTrue(session.isDirty());

        VisualEditorSession.EditorState step2 = new VisualEditorSession.EditorState("00ffaa", 9000, "soul_fire_flame", 5.0, 20.0, 0.01);
        session.applyChange(step2);
        // Verify clamping and normalization
        assertEquals("#00FFAA", session.currentState().colorHex());
        assertEquals(1200, session.currentState().durationTicks());
        assertEquals("SOUL_FIRE_FLAME", session.currentState().particle());
        assertEquals(2.0, session.currentState().soundVolume());
        assertEquals(8.0, session.currentState().anchorOffsetY());
        assertEquals(0.1, session.currentState().hitboxScale());
        assertEquals(2, session.undoDepth());

        String diff = session.formatDiff();
        assertTrue(diff.contains("color:"));
        assertTrue(diff.contains("durationTicks:"));
        assertTrue(diff.contains("particle:"));
        assertTrue(diff.contains("soundVolume:"));
        assertTrue(diff.contains("anchorOffsetY:"));
        assertTrue(diff.contains("hitboxScale:"));

        String yaml = session.toYamlSnippet();
        assertTrue(yaml.contains("fx_solar_nova"));
        assertTrue(yaml.contains("builder_a"));
        assertTrue(yaml.contains("#00FFAA"));

        // Save rev 0 -> rev 1
        var save1 = session.saveToDraft(store, 0L);
        assertTrue(save1.saved());
        assertEquals(1L, save1.current().revision());
        store.save();

        // Stale rev 0 should conflict
        var conflict = session.saveToDraft(store, 0L);
        assertFalse(conflict.saved());
        assertTrue(conflict.conflict());

        // Undo returns to step1
        assertTrue(session.undo());
        assertEquals("#FF5555", session.currentState().colorHex());
        assertEquals(1, session.undoDepth());

        // Reset returns to initial state and keeps undo entry
        session.reset();
        assertFalse(session.isDirty());
        assertEquals("#FFFFFF", session.currentState().colorHex());
        assertTrue(session.undo());
        assertTrue(session.isDirty());
    }

    @Test
    void bbModelExportValidatorFlagsCompatibilityIssuesAndNullDoc() {
        List<ValidationIssue> nullIssues = BbModelExportValidator.audit(null, null, "missing.bbmodel");
        assertEquals(1, nullIssues.size());
        assertEquals("BB_MISSING_DOCUMENT", nullIssues.get(0).code());
        assertEquals(ValidationIssue.Severity.ERROR, nullIssues.get(0).severity());

        BbModelDocument.BbCube badCube = new BbModelDocument.BbCube(
            "u1", "spike",
            new double[]{-20, 0, 0},
            new double[]{40, 10, 10},
            new double[]{0, 0, 0},
            new double[]{15, 30, 0},
            Map.of()
        );
        BbModelDocument doc = new BbModelDocument(
            "bad_model",
            new BbModelDocument.BbResolution(300, 100),
            Map.of("u1", badCube),
            List.of(),
            List.of(),
            Map.of(),
            List.of("mesh_object")
        );
        BbModelDefinition def = new BbModelDefinition(
            AssetId.parse("demo:bad_model"),
            "models/bad_model.bbmodel",
            BbModelDefinition.RendererMode.STANDALONE,
            12.0,
            Map.of(),
            "idle",
            List.of(),
            List.of(),
            List.of()
        );
        // Note: BbModelDefinition normalizes <=0 scale to 1.0, while >8.0 stays >8.0
        List<ValidationIssue> issues = BbModelExportValidator.audit(doc, def, "models/bad_model.bbmodel");
        Set<String> codes = issues.stream().map(ValidationIssue::code).collect(Collectors.toSet());
        assertTrue(codes.contains("BB_NON_POT_RESOLUTION"));
        assertTrue(codes.contains("BB_HIGH_RESOLUTION"));
        assertTrue(codes.contains("BB_CUBE_OUT_OF_BOUNDS"));
        assertTrue(codes.contains("BB_MULTI_AXIS_ROTATION"));
        assertTrue(codes.contains("BB_UNSUPPORTED_FEATURE"));
        assertTrue(codes.contains("BB_INVALID_SCALE"));
        assertTrue(codes.contains("BB_NO_ANCHORS"));

        String summary = BbModelExportValidator.formatAuditSummary("demo:bad_model", issues);
        assertTrue(summary.contains("1 lỗi"));
        assertTrue(summary.contains("BB_INVALID_SCALE"));
    }

    @Test
    void bbModelExportValidatorAuditsRealGuardianGolemFixture() throws IOException {
        Path fixture = Path.of("..", "fixtures", "showcase_packs", "standalone_automaton", "models", "bb", "guardian_golem.bbmodel");
        if (!Files.isRegularFile(fixture)) {
            fixture = Path.of("fixtures", "showcase_packs", "standalone_automaton", "models", "bb", "guardian_golem.bbmodel");
        }
        assertTrue(Files.isRegularFile(fixture), "Missing guardian_golem.bbmodel fixture");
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
        List<ValidationIssue> issues = BbModelExportValidator.audit(doc, def, def.sourcePath());
        long errors = issues.stream().filter(i -> i.severity() == ValidationIssue.Severity.ERROR).count();
        assertEquals(0, errors, "Fixture should have 0 audit errors: " + issues);
    }
}
