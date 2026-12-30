package dev.mythicassets.core.author;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Stateful, Bukkit-free visual editing session with undo history, diff formatting,
 * YAML snippet export, and optimistic draft persistence via {@link DraftLockStore}.
 */
public final class VisualEditorSession {

    private static final int MAX_UNDO_DEPTH = 64;

    public record EditorState(
        String colorHex,
        int durationTicks,
        String particle,
        double soundVolume,
        double anchorOffsetY,
        double hitboxScale
    ) {
        public EditorState {
            colorHex = normalizeHex(colorHex);
            durationTicks = Math.max(1, Math.min(1200, durationTicks));
            particle = (particle == null || particle.isBlank()) ? "END_ROD" : particle.trim().toUpperCase(Locale.ROOT);
            soundVolume = clampFinite(soundVolume, 0.0, 2.0, 1.0);
            anchorOffsetY = clampFinite(anchorOffsetY, -4.0, 8.0, 0.0);
            hitboxScale = clampFinite(hitboxScale, 0.1, 8.0, 1.0);
        }

        public static EditorState defaults() {
            return new EditorState("#FFFFFF", 40, "END_ROD", 1.0, 0.0, 1.0);
        }

        private static String normalizeHex(String raw) {
            if (raw == null || raw.isBlank()) {
                return "#FFFFFF";
            }
            String trimmed = raw.trim().toUpperCase(Locale.ROOT);
            if (!trimmed.startsWith("#")) {
                trimmed = "#" + trimmed;
            }
            if (trimmed.length() == 7 && trimmed.substring(1).matches("[0-9A-F]{6}")) {
                return trimmed;
            }
            return "#FFFFFF";
        }

        private static double clampFinite(double value, double min, double max, double fallback) {
            if (!Double.isFinite(value)) {
                return fallback;
            }
            return Math.max(min, Math.min(max, value));
        }
    }

    private final String draftId;
    private final String author;
    private final EditorState initialState;
    private EditorState currentState;
    private final Deque<EditorState> undoStack = new ArrayDeque<>();

    public VisualEditorSession(String draftId, String author, EditorState initialState) {
        this.draftId = Objects.requireNonNull(draftId, "draftId").trim();
        if (this.draftId.isEmpty()) {
            throw new IllegalArgumentException("draftId must not be blank");
        }
        this.author = (author == null || author.isBlank()) ? "unknown" : author.trim();
        this.initialState = initialState == null ? EditorState.defaults() : initialState;
        this.currentState = this.initialState;
    }

    public String draftId() {
        return draftId;
    }

    public String author() {
        return author;
    }

    public EditorState initialState() {
        return initialState;
    }

    public synchronized EditorState currentState() {
        return currentState;
    }

    public synchronized void applyChange(EditorState next) {
        Objects.requireNonNull(next, "next");
        if (next.equals(currentState)) {
            return;
        }
        if (undoStack.size() >= MAX_UNDO_DEPTH) {
            undoStack.removeLast();
        }
        undoStack.push(currentState);
        currentState = next;
    }

    public synchronized boolean undo() {
        if (undoStack.isEmpty()) {
            return false;
        }
        currentState = undoStack.pop();
        return true;
    }

    public synchronized void reset() {
        if (!currentState.equals(initialState)) {
            if (undoStack.size() >= MAX_UNDO_DEPTH) {
                undoStack.removeLast();
            }
            undoStack.push(currentState);
            currentState = initialState;
        }
    }

    public synchronized boolean isDirty() {
        return !currentState.equals(initialState);
    }

    public synchronized int undoDepth() {
        return undoStack.size();
    }

    public synchronized String formatDiff() {
        if (!isDirty()) {
            return "Không có thay đổi so với bản gốc.";
        }
        List<String> changes = new ArrayList<>();
        if (!initialState.colorHex().equals(currentState.colorHex())) {
            changes.add("color: " + initialState.colorHex() + " -> " + currentState.colorHex());
        }
        if (initialState.durationTicks() != currentState.durationTicks()) {
            changes.add("durationTicks: " + initialState.durationTicks() + " -> " + currentState.durationTicks());
        }
        if (!initialState.particle().equals(currentState.particle())) {
            changes.add("particle: " + initialState.particle() + " -> " + currentState.particle());
        }
        if (Double.compare(initialState.soundVolume(), currentState.soundVolume()) != 0) {
            changes.add("soundVolume: " + fmt(initialState.soundVolume()) + " -> " + fmt(currentState.soundVolume()));
        }
        if (Double.compare(initialState.anchorOffsetY(), currentState.anchorOffsetY()) != 0) {
            changes.add("anchorOffsetY: " + fmt(initialState.anchorOffsetY()) + " -> " + fmt(currentState.anchorOffsetY()));
        }
        if (Double.compare(initialState.hitboxScale(), currentState.hitboxScale()) != 0) {
            changes.add("hitboxScale: " + fmt(initialState.hitboxScale()) + " -> " + fmt(currentState.hitboxScale()));
        }
        return String.join("; ", changes);
    }

    public synchronized String toYamlSnippet() {
        return "editor_draft:\n"
            + "  id: \"" + draftId + "\"\n"
            + "  author: \"" + author + "\"\n"
            + "  color_hex: \"" + currentState.colorHex() + "\"\n"
            + "  duration_ticks: " + currentState.durationTicks() + "\n"
            + "  particle: \"" + currentState.particle() + "\"\n"
            + "  sound_volume: " + fmt(currentState.soundVolume()) + "\n"
            + "  anchor_offset_y: " + fmt(currentState.anchorOffsetY()) + "\n"
            + "  hitbox_scale: " + fmt(currentState.hitboxScale()) + "\n";
    }

    public synchronized DraftLockStore.DraftSaveResult saveToDraft(DraftLockStore store, long expectedRevision) {
        Objects.requireNonNull(store, "store");
        return store.saveDraft(draftId, author, expectedRevision, toYamlSnippet());
    }

    private static String fmt(double val) {
        return String.format(Locale.ROOT, "%.2f", val);
    }
}
