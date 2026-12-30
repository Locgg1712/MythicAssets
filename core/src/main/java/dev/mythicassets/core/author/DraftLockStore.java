package dev.mythicassets.core.author;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Thread-safe optimistic revision store for author pack drafts.
 * Prevents silent overwrite when two authors edit the same draft concurrently.
 */
public final class DraftLockStore {

    public record DraftRecord(
        String draftId,
        long revision,
        String author,
        String content,
        long updatedAtMs
    ) {
    }

    public record DraftSaveResult(
        boolean saved,
        boolean conflict,
        DraftRecord current,
        String message
    ) {
    }

    private final Map<String, DraftRecord> drafts = new ConcurrentHashMap<>();
    private final LongSupplier clockMs;

    public DraftLockStore() {
        this(System::currentTimeMillis);
    }

    public DraftLockStore(LongSupplier clockMs) {
        this.clockMs = clockMs == null ? System::currentTimeMillis : clockMs;
    }

    public synchronized DraftSaveResult saveDraft(String draftId, String author, long expectedRevision, String content) {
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
        DraftRecord next = new DraftRecord(draftId, currentRevision + 1L, author, safeContent, clockMs.getAsLong());
        drafts.put(draftId, next);
        return new DraftSaveResult(true, false, next, "Đã lưu nháp '" + draftId + "' rev " + next.revision() + ".");
    }

    public Optional<DraftRecord> getDraft(String draftId) {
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
}
