package dev.mythicassets.core.author;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Thread-safe optimistic revision store for author pack drafts with optional JSON persistence
 * and SHA-256 content drift detection across restarts and external YAML edits (I02).
 */
public final class DraftLockStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, DraftRecord>>() {}.getType();

    public record DraftRecord(
        String draftId,
        long revision,
        String author,
        String content,
        long updatedAtMs,
        String contentSha256
    ) {
        public DraftRecord(String draftId, long revision, String author, String content, long updatedAtMs) {
            this(draftId, revision, author, content, updatedAtMs, sha256(content == null ? "" : content));
        }
    }

    public record DraftSaveResult(
        boolean saved,
        boolean conflict,
        DraftRecord current,
        String message
    ) {
    }

    private final Path persistenceFile;
    private final Map<String, DraftRecord> drafts = new ConcurrentHashMap<>();
    private final LongSupplier clockMs;

    public DraftLockStore() {
        this(null, System::currentTimeMillis);
    }

    public DraftLockStore(LongSupplier clockMs) {
        this(null, clockMs);
    }

    public DraftLockStore(Path persistenceFile, LongSupplier clockMs) {
        this.persistenceFile = persistenceFile;
        this.clockMs = clockMs == null ? System::currentTimeMillis : clockMs;
    }

    public synchronized void load() throws IOException {
        if (persistenceFile == null || Files.notExists(persistenceFile)) {
            drafts.clear();
            return;
        }
        Map<String, DraftRecord> parsed;
        try {
            parsed = GSON.fromJson(Files.readString(persistenceFile, StandardCharsets.UTF_8), MAP_TYPE);
        } catch (JsonParseException ex) {
            throw new IOException("JSON không hợp lệ trong " + persistenceFile, ex);
        }
        if (parsed == null || parsed.entrySet().stream().anyMatch(e -> e.getValue() == null
            || !e.getKey().equals(e.getValue().draftId()) || e.getValue().revision() < 1
            || e.getValue().content() == null)) {
            throw new IOException("Dữ liệu nháp không hợp lệ trong " + persistenceFile);
        }
        drafts.clear();
        drafts.putAll(parsed);
    }

    public synchronized void save() throws IOException {
        persist(drafts);
    }

    private void persist(Map<String, DraftRecord> snapshot) throws IOException {
        if (persistenceFile == null) {
            return;
        }
        Path parent = persistenceFile.toAbsolutePath().getParent();
        if (parent == null) {
            throw new IOException("Đường dẫn tệp nháp không hợp lệ: " + persistenceFile);
        }
        Files.createDirectories(parent);
        Path tmp = Files.createTempFile(parent, "draft-locks-", ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(snapshot), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, persistenceFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, persistenceFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public synchronized DraftSaveResult saveDraft(String draftId, String author, long expectedRevision, String content) {
        DraftSaveResult result = prepare(draftId, author, expectedRevision, content);
        if (result.saved()) {
            drafts.put(draftId, result.current());
        }
        return result;
    }

    /** Hold the revision lock until the new snapshot is on disk. A failed write is safe to retry. */
    public synchronized DraftSaveResult saveAndPersist(String draftId, String author, long expectedRevision,
                                                       String content) throws IOException {
        DraftSaveResult result = prepare(draftId, author, expectedRevision, content);
        if (result.saved()) {
            Map<String, DraftRecord> snapshot = new LinkedHashMap<>(drafts);
            snapshot.put(draftId, result.current());
            persist(snapshot);
            drafts.put(draftId, result.current());
        }
        return result;
    }

    private DraftSaveResult prepare(String draftId, String author, long expectedRevision, String content) {
        Objects.requireNonNull(draftId, "draftId");
        Objects.requireNonNull(author, "author");
        String safeContent = content == null ? "" : content;
        DraftRecord existing = drafts.get(draftId);
        long currentRevision = existing == null ? 0L : existing.revision();
        if (expectedRevision != currentRevision) {
            return new DraftSaveResult(
                false,
                true,
                existing,
                "Xung đột phiên bản nháp '" + draftId + "': hiện tại là rev " + currentRevision
                    + " bởi " + existing.author() + " (bạn gửi rev " + expectedRevision + "). Hãy xem diff trước khi lưu lại."
            );
        }
        DraftRecord next = new DraftRecord(draftId, currentRevision + 1L, author, safeContent, clockMs.getAsLong(), sha256(safeContent));
        return new DraftSaveResult(true, false, next, "Đã lưu nháp '" + draftId + "' rev " + next.revision() + ".");
    }

    public synchronized boolean verifyContentSha(String draftId, String currentDiskContent) {
        DraftRecord rec = drafts.get(draftId);
        if (rec == null) {
            return true;
        }
        String expected = rec.contentSha256() != null ? rec.contentSha256() : sha256(rec.content() == null ? "" : rec.content());
        return expected.equalsIgnoreCase(sha256(currentDiskContent == null ? "" : currentDiskContent));
    }

    public synchronized Optional<DraftRecord> getDraft(String draftId) {
        return draftId == null ? Optional.empty() : Optional.ofNullable(drafts.get(draftId));
    }

    public synchronized int releaseAuthor(String author) {
        if (author == null) {
            return 0;
        }
        int before = drafts.size();
        drafts.entrySet().removeIf(e -> author.equals(e.getValue().author()));
        return before - drafts.size();
    }

    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
