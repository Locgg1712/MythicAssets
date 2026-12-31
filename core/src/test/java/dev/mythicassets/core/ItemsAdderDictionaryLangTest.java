package dev.mythicassets.core;

import dev.mythicassets.core.importer.ItemsAdderImporter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Tag("contract")
class ItemsAdderDictionaryLangTest {
    @TempDir Path tmp;

    private void config(String name, String content) throws IOException {
        var dir = Files.createDirectories(tmp.resolve("ia/contents/source/configs/dictionaries"));
        Files.writeString(dir.resolve(name + ".yml"), content);
    }

    @Test
    void explicitLanguageUsesDeclaredNamespaceAndPreservesValuesWithoutCreatingAPack() throws IOException {
        config("first", """
            info: {namespace: demo, dictionary-lang: VI_VN}
            dictionary:
              welcome: "Chào {0} &a#1"
              counter: "001"
            """);
        config("second", """
            info: {namespace: demo, dictionary-lang: en}
            dictionary:
              welcome: "Hello {0}"
            """);
        Path target = tmp.resolve("translations-import/demo/vi_vn.yml");
        Path packs = tmp.resolve("packs");
        var preview = ItemsAdderImporter.preview(tmp.resolve("ia"), packs);
        assertEquals(3, preview.convertedCounts().get("dictionary_read"));
        assertEquals(0, preview.convertedCounts().get("dictionary_written"));
        assertTrue(preview.unsupportedFields().isEmpty());
        assertFalse(Files.exists(target));
        var applied = ItemsAdderImporter.apply(tmp.resolve("ia"), packs);
        assertTrue(applied.applied());
        assertEquals(3, applied.convertedCounts().get("dictionary_written"));
        assertEquals(0, applied.convertedCounts().get("dictionary_skipped"));
        assertFalse(Files.exists(packs.resolve("demo")));
        assertEquals(Map.of("welcome", "Chào {0} &a#1", "counter", "001"), new Yaml().load(Files.readString(target)));
        assertEquals(Map.of("welcome", "Hello {0}"), new Yaml().load(Files.readString(target.resolveSibling("en.yml"))));
        Files.writeString(target, "manual: edit\n");
        assertFalse(ItemsAdderImporter.apply(tmp.resolve("ia"), packs).applied());
        assertEquals("manual: edit\n", Files.readString(target));
    }

    @Test
    void missingOrInvalidLocaleAndAmbiguousMixedValuesStaySkipped() throws IOException {
        config("en", "info: {namespace: demo}\ndictionary: {msg: hello}\n");
        config("bad", "info: {namespace: demo, dictionary-lang: 'bad locale'}\ndictionary: {msg: hello}\n");
        config("mixed", "info: {namespace: demo, dictionary-lang: de}\ndictionary: {msg: hello, other: [1, 2]}\n");
        var result = ItemsAdderImporter.apply(tmp.resolve("ia"), tmp.resolve("packs"));
        assertFalse(result.applied());
        assertEquals(4, result.convertedCounts().get("dictionary_skipped"));
        assertEquals(0, result.convertedCounts().get("dictionary_written"));
        assertTrue(result.warnings().stream().anyMatch(s -> s.contains("bad.yml") && s.contains("dictionary-lang")));
        assertFalse(Files.exists(tmp.resolve("translations-import/demo")));
    }

    @Test
    void flatAndNestedEntriesShareConflictDiagnosticsAndCountUniqueKeys() throws IOException {
        config("a", "info: {namespace: demo, dictionary-lang: en}\ndictionary: {msg: first}\n");
        config("b", "info: {namespace: demo}\ndictionary: {en: {msg: second}}\n");
        var report = ItemsAdderImporter.apply(tmp.resolve("ia"), tmp.resolve("packs"));
        assertTrue(report.applied());
        assertEquals(2, report.convertedCounts().get("dictionary_read"));
        assertEquals(1, report.convertedCounts().get("dictionary_written"));
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("a.yml") && w.contains("b.yml")));
        assertEquals(Map.of("msg", "second"),
            new Yaml().load(Files.readString(tmp.resolve("translations-import/demo/en.yml"))));
    }
}
