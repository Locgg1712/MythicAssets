package dev.mythicassets.core;

import dev.mythicassets.core.importer.ItemsAdderImporter;
import dev.mythicassets.core.importer.ItemsAdderImporterRollbackAccess;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@Tag("contract")
class ItemsAdderDictionaryLangTest {

    private static final byte[] PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    );

    @TempDir
    Path tmp;

    private void config(String name, String content) throws IOException {
        var dir = Files.createDirectories(tmp.resolve("ia/contents/source/configs/dictionaries"));
        Files.writeString(dir.resolve(name + ".yml"), content, StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> snapshotTree(Path root) throws IOException {
        Map<String, byte[]> snap = new TreeMap<>();
        if (!Files.exists(root)) {
            return snap;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                snap.put(root.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
            }
        }
        return snap;
    }

    private static void assertSameTree(Map<String, byte[]> expected, Map<String, byte[]> actual) {
        assertEquals(expected.keySet(), actual.keySet(), "Directory file sets differ");
        for (String key : expected.keySet()) {
            assertArrayEquals(expected.get(key), actual.get(key), "File content differs: " + key);
        }
    }

    @Test
    void d01ExplicitLanguageUsesDeclaredNamespaceAndPreservesValuesWithoutCreatingAPack() throws IOException {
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
        assertEquals(3, preview.convertedCounts().get("dictionary_planned"));
        assertEquals(0, preview.convertedCounts().get("dictionary_written"));
        assertEquals(0, preview.convertedCounts().get("dictionary_duplicates"));
        assertTrue(preview.unsupportedFields().isEmpty());
        assertTrue(preview.formatSummary().contains("Dictionary: read=3, planned=3, written=0, duplicates=0, skipped=0"));
        assertFalse(Files.exists(target));

        var applied = ItemsAdderImporter.apply(tmp.resolve("ia"), packs);
        assertTrue(applied.applied());
        assertEquals(3, applied.convertedCounts().get("dictionary_planned"));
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
    void d02D03MissingOrInvalidLocaleAndAmbiguousMixedValuesStaySkipped() throws IOException {
        config("en", "info: {namespace: demo}\ndictionary: {msg: hello}\n");
        config("bad", "info: {namespace: demo, dictionary-lang: 'bad locale'}\ndictionary: {msg: hello}\n");
        config("mixed", "info: {namespace: demo, dictionary-lang: de}\ndictionary: {msg: hello, other: [1, 2]}\n");
        config("nested_bad", "info: {namespace: demo}\ndictionary: {'bad locale': {msg: hello}}\n");
        config("nested_mixed", "info: {namespace: demo}\ndictionary: {fr: {msg: hello, num: 42}}\n");

        var result = ItemsAdderImporter.apply(tmp.resolve("ia"), tmp.resolve("packs"));
        assertFalse(result.applied());
        assertEquals(7, result.convertedCounts().get("dictionary_skipped"));
        assertEquals(0, result.convertedCounts().get("dictionary_planned"));
        assertEquals(0, result.convertedCounts().get("dictionary_written"));
        assertTrue(result.warnings().stream().anyMatch(s -> s.contains("en.yml") && s.contains("dictionary-lang")));
        assertTrue(result.warnings().stream().anyMatch(s -> s.contains("bad.yml") && s.contains("dictionary-lang")));
        assertTrue(result.warnings().stream().anyMatch(s -> s.contains("mixed.yml") && s.contains("chuỗi")));
        assertTrue(result.warnings().stream().anyMatch(s -> s.contains("nested_bad.yml") && s.contains("ngôn ngữ")));
        assertTrue(result.warnings().stream().anyMatch(s -> s.contains("nested_mixed.yml") && s.contains("chuỗi")));
        assertEquals(5, result.unsupportedFields().size());
        assertFalse(Files.exists(tmp.resolve("translations-import/demo")));
    }

    @Test
    void d04FlatAndNestedEntriesShareConflictDiagnosticsWithoutLeakingValues() throws IOException {
        config("a", "info: {namespace: demo, dictionary-lang: en}\ndictionary: {msg: SECRET_ALPHA_VAL}\n");
        config("b", "info: {namespace: demo}\ndictionary: {en: {msg: SECRET_BETA_VAL}}\n");
        var report = ItemsAdderImporter.apply(tmp.resolve("ia"), tmp.resolve("packs"));
        assertTrue(report.applied());
        assertEquals(2, report.convertedCounts().get("dictionary_read"));
        assertEquals(1, report.convertedCounts().get("dictionary_planned"));
        assertEquals(1, report.convertedCounts().get("dictionary_written"));
        assertEquals(1, report.convertedCounts().get("dictionary_duplicates"));
        assertTrue(report.warnings().stream().anyMatch(w ->
            w.contains("a.yml") && w.contains("b.yml") && w.contains("demo") && w.contains("en.msg")
        ));
        String summary = report.formatSummary();
        String checklist = ItemsAdderImporter.formatMigrationChecklist(report);
        assertFalse(summary.contains("SECRET_ALPHA_VAL"));
        assertFalse(summary.contains("SECRET_BETA_VAL"));
        assertFalse(checklist.contains("SECRET_ALPHA_VAL"));
        assertFalse(checklist.contains("SECRET_BETA_VAL"));
        assertTrue(checklist.contains("read=2, planned=1, written=1, duplicates=1, skipped=0"));
        assertEquals(Map.of("msg", "SECRET_BETA_VAL"),
            new Yaml().load(Files.readString(tmp.resolve("translations-import/demo/en.yml"))));
    }

    @Test
    void d05AndDashUnderscoreLocalesStaySeparateWithWarning() throws IOException {
        config("pt_dash", "info: {namespace: demo, dictionary-lang: pt-BR}\ndictionary: {hi: 'Olá dash'}\n");
        config("pt_under", "info: {namespace: demo}\ndictionary: {pt_br: {hi: 'Olá under'}}\n");
        var report = ItemsAdderImporter.apply(tmp.resolve("ia"), tmp.resolve("packs"));
        assertTrue(report.applied());
        assertEquals(2, report.convertedCounts().get("dictionary_written"));
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("pt-br") && w.contains("pt_br")));
        assertEquals(Map.of("hi", "Olá dash"),
            new Yaml().load(Files.readString(tmp.resolve("translations-import/demo/pt-br.yml"))));
        assertEquals(Map.of("hi", "Olá under"),
            new Yaml().load(Files.readString(tmp.resolve("translations-import/demo/pt_br.yml"))));
    }

    @Test
    void d06OverwritePreviewListsExactFilesRejectsStaleTokenPreservesSiblingsAndRestoresBackup() throws IOException {
        config("vi", "info: {namespace: demo, dictionary-lang: vi_vn}\ndictionary: {greeting: 'Xin chào mới'}\n");
        Path packs = tmp.resolve("packs");
        Path transDir = Files.createDirectories(tmp.resolve("translations-import/demo"));
        Path viFile = transDir.resolve("vi_vn.yml");
        Path customFile = transDir.resolve("custom.yml");
        Files.writeString(viFile, "greeting: 'Sửa tay'\nmanual_key: 'Giữ lại'\n", StandardCharsets.UTF_8);
        Files.writeString(customFile, "author_note: 'custom sibling'\n", StandardCharsets.UTF_8);

        var preview = ItemsAdderImporter.preview(tmp.resolve("ia"), packs);
        assertEquals(0, preview.convertedCounts().get("dictionary_written"));
        assertTrue(preview.warnings().stream().anyMatch(w ->
            w.contains("translations-import/demo/vi_vn.yml") && w.contains("translations-import/demo/custom.yml")
        ), "Expected exact replace & preserve file list in: " + preview.warnings());

        // Without --overwrite destination stays intact
        var blocked = ItemsAdderImporter.apply(tmp.resolve("ia"), packs);
        assertFalse(blocked.applied());
        assertTrue(Files.readString(viFile).contains("manual_key"));

        // Modifying target translation after preview MUST invalidate confirm token
        String staleToken = preview.planFingerprint();
        Files.writeString(viFile, "greeting: 'Sửa tay lần 2'\nmanual_key: 'Giữ lại'\n", StandardCharsets.UTF_8);
        var stale = ItemsAdderImporter.apply(
            tmp.resolve("ia"), packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), false, staleToken)
        );
        assertFalse(stale.applied());
        assertEquals(0, stale.convertedCounts().get("dictionary_written"));
        assertTrue(Files.readString(viFile).contains("Sửa tay lần 2"));

        // Fresh preview + apply with --overwrite + fresh token succeeds, preserves custom.yml, creates backup
        var freshPreview = ItemsAdderImporter.preview(tmp.resolve("ia"), packs);
        var applied = ItemsAdderImporter.apply(
            tmp.resolve("ia"), packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), false, freshPreview.planFingerprint())
        );
        assertTrue(applied.applied());
        assertEquals(1, applied.convertedCounts().get("dictionary_written"));
        assertEquals(Map.of("greeting", "Xin chào mới"), new Yaml().load(Files.readString(viFile)));
        assertEquals("author_note: 'custom sibling'\n", Files.readString(customFile));

        Path backupDir = applied.backupDirs().get("translations:demo");
        assertNotNull(backupDir);
        assertTrue(Files.isDirectory(backupDir));

        // Restore backup and verify both manual key and sibling file survive
        Files.copy(backupDir.resolve("vi_vn.yml"), viFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.copy(backupDir.resolve("custom.yml"), customFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        assertTrue(Files.readString(viFile).contains("Sửa tay lần 2"));
        assertTrue(Files.readString(viFile).contains("manual_key"));
        assertEquals("author_note: 'custom sibling'\n", Files.readString(customFile));
    }

    @Test
    void d07MidCommitTranslationFailureWithExistingBackupsRestoresFullDirectoryTrees() throws IOException {
        Path ia = tmp.resolve("ia");
        Path packs = tmp.resolve("packs");
        Path transRoot = tmp.resolve("translations-import");

        // Pre-existing pack 'alpha' and pre-existing translation 'langonly'
        Files.createDirectories(packs.resolve("alpha/textures/item"));
        Files.writeString(packs.resolve("alpha/pack.yml"), """
            schema: 1
            namespace: alpha
            items:
              gem:
                material: DIAMOND
                texture: item/gem
            """, StandardCharsets.UTF_8);
        Files.write(packs.resolve("alpha/textures/item/gem.png"), PNG);

        Files.createDirectories(transRoot.resolve("langonly"));
        Files.writeString(transRoot.resolve("langonly/vi_vn.yml"), "old: 'bản cũ'\n", StandardCharsets.UTF_8);
        Files.writeString(transRoot.resolve("langonly/custom.yml"), "keep: 'tác giả'\n", StandardCharsets.UTF_8);

        // Incoming update touching both 'alpha' and 'langonly'
        Files.createDirectories(ia.resolve("contents/alpha/configs"));
        Files.createDirectories(ia.resolve("contents/alpha/textures/item"));
        Files.writeString(ia.resolve("contents/alpha/configs/gem.yml"), """
            info: {namespace: alpha}
            items:
              gem:
                name: New Gem
                graphics:
                  texture: item/gem
            """, StandardCharsets.UTF_8);
        Files.write(ia.resolve("contents/alpha/textures/item/gem.png"), PNG);

        Files.createDirectories(ia.resolve("contents/langonly/configs"));
        Files.writeString(ia.resolve("contents/langonly/configs/vi.yml"), """
            info: {namespace: langonly, dictionary-lang: vi_vn}
            dictionary:
              old: 'bản mới'
            """, StandardCharsets.UTF_8);

        Map<String, byte[]> beforePacks = snapshotTree(packs);
        Map<String, byte[]> beforeTrans = snapshotTree(transRoot);

        // Move #1: alpha -> backup; #2: staged alpha -> packs/alpha; #3: langonly -> backup; #4: staged langonly -> translations-import/langonly (FAIL)
        var res = ItemsAdderImporterRollbackAccess.runWithFailOnNthMove(
            ia, packs, new ItemsAdderImporter.ImportOptions(true, false, Map.of(), false, ""), 4
        );
        assertFalse(res.applied());
        assertEquals(0, res.convertedCounts().get("dictionary_written"));
        assertSameTree(beforePacks, snapshotTree(packs));
        assertSameTree(beforeTrans, snapshotTree(transRoot));
    }

    @Test
    void d08NineLanguage999ValueParityWithItemsFontsStrictModeAndBuild() throws IOException {
        Path ia = tmp.resolve("ia_999");
        Path packs = tmp.resolve("packs_999");
        List<String> locales = List.of("de", "en", "es", "fr", "it", "pt", "ru", "tr", "zh_cn");

        // 9 flat language files × 111 keys = 999 values inside folder '_iainternal' declaring namespace '_common'
        Path dictDir = Files.createDirectories(ia.resolve("contents/_iainternal/configs/dictionaries"));
        Map<String, Map<String, String>> expected = new LinkedHashMap<>();
        for (String loc : locales) {
            Map<String, String> kvs = new LinkedHashMap<>();
            StringBuilder yml = new StringBuilder("info:\n  namespace: _common\n  dictionary-lang: " + loc + "\ndictionary:\n");
            for (int i = 1; i <= 111; i++) {
                String k = String.format("key_%03d", i);
                String v = loc + "_val_" + String.format("%03d", i) + " {0}";
                kvs.put(k, v);
                yml.append("  ").append(k).append(": \"").append(v).append("\"\n");
            }
            expected.put(loc, kvs);
            Files.writeString(dictDir.resolve(loc + ".yml"), yml.toString(), StandardCharsets.UTF_8);
        }

        // 1 dynamic HUD + 2 minecraft_lang_overwrite entries (3 unsupported total)
        Files.writeString(ia.resolve("contents/_iainternal/configs/extra.yml"), """
            info:
              namespace: _common
            huds:
              dyn_bar:
                template: "HP"
                images: [frame_0]
            minecraft_lang_overwrite:
              en_us:
                "item.minecraft.apple": "Apple"
            """, StandardCharsets.UTF_8);
        Files.writeString(ia.resolve("contents/_iainternal/configs/extra2.yml"), """
            info:
              namespace: _common
            minecraft_lang_overwrite:
              vi_vn:
                "item.minecraft.apple": "Táo"
            """, StandardCharsets.UTF_8);

        // 7 items + 27 font images inside namespace 'ui_pack'
        Path uiCfgDir = Files.createDirectories(ia.resolve("contents/ui_pack/configs"));
        Path uiItemTexDir = Files.createDirectories(ia.resolve("contents/ui_pack/textures/item"));
        Path uiFontTexDir = Files.createDirectories(ia.resolve("contents/ui_pack/textures/font"));
        StringBuilder uiYml = new StringBuilder("info:\n  namespace: ui_pack\nitems:\n");
        for (int i = 1; i <= 7; i++) {
            uiYml.append("  item_").append(i).append(":\n    name: Item ").append(i)
                .append("\n    graphics:\n      texture: item/item_").append(i).append("\n");
            Files.write(uiItemTexDir.resolve("item_" + i + ".png"), PNG);
        }
        uiYml.append("font_images:\n");
        for (int i = 1; i <= 27; i++) {
            uiYml.append("  icon_").append(i).append(":\n    path: font/icon_").append(i)
                .append(".png\n    y_position: 8\n    scale_ratio: 9\n");
            Files.write(uiFontTexDir.resolve("icon_" + i + ".png"), PNG);
        }
        Files.writeString(uiCfgDir.resolve("ui.yml"), uiYml.toString(), StandardCharsets.UTF_8);

        // Preview: 999 read, 999 planned, 0 written, 0 skipped, 3 unsupported with explicit reasons
        var preview = ItemsAdderImporter.preview(ia, packs);
        assertEquals(999, preview.convertedCounts().get("dictionary_read"));
        assertEquals(999, preview.convertedCounts().get("dictionary_planned"));
        assertEquals(0, preview.convertedCounts().get("dictionary_written"));
        assertEquals(0, preview.convertedCounts().get("dictionary_skipped"));
        assertEquals(7, preview.convertedCounts().get("items"));
        assertEquals(27, preview.convertedCounts().get("font_images"));
        assertEquals(3, preview.unsupportedFields().size());
        assertTrue(preview.unsupportedFields().stream().anyMatch(u -> u.fieldPath().equals("huds.dyn_bar") && u.reason().contains("động")));
        assertEquals(2, preview.unsupportedFields().stream().filter(u -> u.fieldPath().equals("minecraft_lang_overwrite") && u.reason().contains("vanilla")).count());

        // Strict mode aborts before writing and leaves destination untouched
        var strictRes = ItemsAdderImporter.apply(
            ia, packs, new ItemsAdderImporter.ImportOptions(true, true, Map.of(), false, "")
        );
        assertFalse(strictRes.applied());
        assertEquals(0, strictRes.convertedCounts().get("dictionary_written"));
        assertFalse(Files.exists(packs));
        assertFalse(Files.exists(tmp.resolve("translations-import")));

        // Apply (non-strict): writes all 999 values across 9 files, no empty packs/_common, pack builds cleanly
        var applied = ItemsAdderImporter.apply(ia, packs);
        assertTrue(applied.applied(), () -> applied.formatSummary());
        assertEquals(999, applied.convertedCounts().get("dictionary_written"));
        assertEquals(0, applied.convertedCounts().get("dictionary_skipped"));
        assertFalse(Files.exists(packs.resolve("_common")));

        Yaml yaml = new Yaml();
        int verifiedCount = 0;
        for (String loc : locales) {
            Path outFile = tmp.resolve("translations-import/_common/" + loc + ".yml");
            assertTrue(Files.isRegularFile(outFile), "Missing output locale file: " + loc);
            Map<String, Object> parsed = yaml.load(Files.readString(outFile, StandardCharsets.UTF_8));
            assertEquals(expected.get(loc), parsed, "Mismatch in locale " + loc);
            verifiedCount += parsed.size();
        }
        assertEquals(999, verifiedCount);

        var builder = new DeterministicPackBuilder(PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT);
        var build = builder.build(packs, tmp.resolve("imports_999"), "b-999");
        assertTrue(build.success(), () -> build.validation().formatReport());
    }
}
