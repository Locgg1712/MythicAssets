package dev.mythicassets.core;

import dev.mythicassets.core.author.DraftLockStore;
import dev.mythicassets.core.diag.SupportBundleGenerator;
import dev.mythicassets.core.i18n.MessageCatalog;
import dev.mythicassets.core.model.ValidationIssue;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for v2.4 core components: C41-C42 (DraftLockStore & remediation issues)
 * and C46 (VI/EN MessageCatalog & redacted SupportBundleGenerator).
 */
@Tag("contract")
class V24AuthorSdkAndDiagCoreTest {

    @Test
    void c41C42DraftLockConflictDisconnectCleanupAndRemediationIssue() {
        AtomicLong clock = new AtomicLong(1000L);
        DraftLockStore store = new DraftLockStore(clock::get);

        assertTrue(store.getDraft("ice").isEmpty());
        var first = store.saveDraft("ice", "Alice", 0L, "v1");
        assertTrue(first.saved());
        assertFalse(first.conflict());
        assertEquals(1L, first.current().revision());

        // Stale write from Bob (expected 0 instead of 1) must conflict without overwriting Alice's work
        var conflict = store.saveDraft("ice", "Bob", 0L, "bob-overwrite");
        assertFalse(conflict.saved());
        assertTrue(conflict.conflict());
        assertEquals("v1", store.getDraft("ice").orElseThrow().content());
        assertTrue(conflict.message().contains("Alice"));

        // Matching revision succeeds
        clock.set(2000L);
        var updated = store.saveDraft("ice", "Bob", 1L, "v2-merged");
        assertTrue(updated.saved());
        assertEquals(2L, updated.current().revision());

        // Disconnect cleanup removes only disconnected author's drafts
        assertEquals(0, store.releaseAuthor(null));
        assertEquals(0, store.releaseAuthor("Alice"));
        assertEquals(1, store.releaseAuthor("Bob"));
        assertTrue(store.getDraft("ice").isEmpty());

        ValidationIssue issue = ValidationIssue.withRemediation(
            "E_MISSING_TEX",
            ValidationIssue.Severity.ERROR,
            "packs/demo/pack.yml",
            "items.blade.texture",
            "Missing PNG texture",
            "item/missing",
            "item/blade",
            "Add textures/item/blade.png and re-run /ma validate"
        );
        String formatted = issue.format();
        assertTrue(formatted.contains("E_MISSING_TEX"));
        assertTrue(formatted.contains("received=item/missing"));
        assertTrue(formatted.contains("example=item/blade"));
        assertTrue(formatted.contains("retry="));
    }

    @Test
    void c46MessageCatalogFallbackAndSupportBundleRedaction() {
        MessageCatalog vi = new MessageCatalog("vi");
        assertEquals("vi", vi.language());
        assertTrue(vi.format("status.ready", "3.0.0", "b-1", "off").contains("sẵn sàng"));
        assertEquals("[missing:no.such.key]", vi.format("no.such.key"));
        assertEquals("[missing:null]", vi.format(null));

        MessageCatalog en = new MessageCatalog("en_US");
        assertEquals("en", en.language());
        assertTrue(en.format("status.ready", "3.0.0", "b-1", "off").contains("ready"));
        assertEquals("vi", MessageCatalog.normalizeLanguage(null));
        assertTrue(en.format("catalog.empty").contains("empty"));

        String raw = "url=https://cdn.example.com/p.zip?X-Amz-Signature=abc123&token=sekret "
            + "auth=Bearer eyJ123.abc ip=192.168.1.42 other=10.0.0.5 corp=172.16.4.9 "
            + "unix=/home/alice/server win=C:\\Users\\Bob\\mc player=StevePlayer";
        String redacted = SupportBundleGenerator.redactSensitive(raw, List.of("StevePlayer", " "));
        assertFalse(redacted.contains("abc123"));
        assertFalse(redacted.contains("sekret"));
        assertFalse(redacted.contains("eyJ123"));
        assertFalse(redacted.contains("192.168.1.42"));
        assertFalse(redacted.contains("10.0.0.5"));
        assertFalse(redacted.contains("172.16.4.9"));
        assertFalse(redacted.contains("alice"));
        assertFalse(redacted.contains("Bob"));
        assertFalse(redacted.contains("StevePlayer"));
        assertTrue(redacted.contains("<redacted>"));
        assertTrue(redacted.contains("<private-ip>"));
        assertTrue(redacted.contains("<home>"));
        assertTrue(redacted.contains("<player>"));
        assertEquals("", SupportBundleGenerator.redactSensitive("", List.of()));

        String report = SupportBundleGenerator.generateReport(new SupportBundleGenerator.DiagSnapshot(
            "3.0.0", "3.0", 3, 3, "b-1", "embedded-http:8085",
            "https://host/pack.zip?token=topsecret",
            false, false, true, 12, 2, 1,
            List.of("Failed for StevePlayer at 192.168.0.10"),
            List.of("StevePlayer")
        ));
        assertTrue(report.contains("plugin=3.0.0 api=3.0"));
        assertTrue(report.contains("standaloneModels=true"));
        assertFalse(report.contains("topsecret"));
        assertFalse(report.contains("StevePlayer"));
        assertFalse(report.contains("192.168.0.10"));
    }
}
