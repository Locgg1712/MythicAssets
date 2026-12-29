package dev.mythicassets.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiVersionPackFormatTest {

    @Test
    void mapsAllKnownMinecraftVersionsAndNormalizesPaperStrings() {
        assertEquals(46, MinecraftPackFormats.formatForVersion("1.21.4").orElseThrow());
        assertEquals(55, MinecraftPackFormats.formatForVersion("1.21.5").orElseThrow());
        assertEquals(63, MinecraftPackFormats.formatForVersion("1.21.6").orElseThrow());
        assertEquals(64, MinecraftPackFormats.formatForVersion("1.21.7").orElseThrow());
        assertEquals(64, MinecraftPackFormats.formatForVersion("1.21.8").orElseThrow());
        assertEquals(69, MinecraftPackFormats.formatForVersion("1.21.9").orElseThrow());
        assertEquals(69, MinecraftPackFormats.formatForVersion("1.21.10").orElseThrow());
        assertEquals(75, MinecraftPackFormats.formatForVersion("1.21.11").orElseThrow());

        assertEquals(84, MinecraftPackFormats.formatForVersion("26.1").orElseThrow());
        assertEquals(84, MinecraftPackFormats.formatForVersion("26.1.1").orElseThrow());
        assertEquals(84, MinecraftPackFormats.formatForVersion("26.1.2").orElseThrow());
        assertEquals(88, MinecraftPackFormats.formatForVersion("26.2").orElseThrow());
        assertEquals(97, MinecraftPackFormats.formatForVersion("26.3").orElseThrow());
        assertEquals(104, MinecraftPackFormats.formatForVersion("26.4").orElseThrow());
        assertEquals(104, MinecraftPackFormats.formatForVersion("26.4.1").orElseThrow());

        assertEquals(97, MinecraftPackFormats.formatForVersion("26.3.build.278-stable").orElseThrow());
        assertEquals(84, MinecraftPackFormats.formatForVersion("git-Paper-55 (MC: 26.1.2)").orElseThrow());
        assertEquals(46, MinecraftPackFormats.formatForVersion("1.21.4-R0.1-SNAPSHOT").orElseThrow());
        assertEquals(84, MinecraftPackFormats.formatForVersion("26.1.3").orElseThrow());
        assertTrue(MinecraftPackFormats.formatForVersion("unknown").isEmpty());
    }

    @Test
    void createsSpecCompliantPackMcmetaAcrossAllThreeEras() {
        // Modern-only (26.1-26.4.1): MUST NOT emit pack_format or supported_formats
        JsonObject modern = DeterministicPackBuilder.createPackMcmeta(84, 104, "Modern 26x");
        JsonObject modernPack = modern.getAsJsonObject("pack");
        assertEquals(84, modernPack.get("min_format").getAsInt());
        assertEquals(104, modernPack.get("max_format").getAsInt());
        assertEquals("Modern 26x", modernPack.get("description").getAsString());
        assertFalse(modernPack.has("pack_format"), "Modern-only pack must not emit pack_format");
        assertFalse(modernPack.has("supported_formats"), "Modern-only pack must not emit supported_formats");

        // Dual-era (1.21.4-26.4.1): MUST emit all four fields
        JsonObject dual = DeterministicPackBuilder.createPackMcmeta(46, 104, "Dual Era");
        JsonObject dualPack = dual.getAsJsonObject("pack");
        assertEquals(46, dualPack.get("pack_format").getAsInt());
        assertEquals(46, dualPack.get("min_format").getAsInt());
        assertEquals(104, dualPack.get("max_format").getAsInt());
        JsonArray dualSupported = dualPack.getAsJsonArray("supported_formats");
        assertEquals(46, dualSupported.get(0).getAsInt());
        assertEquals(104, dualSupported.get(1).getAsInt());
        assertEquals("Dual Era", dualPack.get("description").getAsString());

        // Legacy-only (1.21.4-1.21.8): MUST NOT emit min_format or max_format
        JsonObject legacy = DeterministicPackBuilder.createPackMcmeta(46, 64, "Legacy");
        JsonObject legacyPack = legacy.getAsJsonObject("pack");
        assertEquals(64, legacyPack.get("pack_format").getAsInt());
        JsonArray legacySupported = legacyPack.getAsJsonArray("supported_formats");
        assertEquals(46, legacySupported.get(0).getAsInt());
        assertEquals(64, legacySupported.get(1).getAsInt());
        assertFalse(legacyPack.has("min_format"), "Legacy-only pack must not emit min_format");
        assertFalse(legacyPack.has("max_format"), "Legacy-only pack must not emit max_format");
    }

    @Test
    void parsesLegacyAndModernPackMcmetaFormats() {
        Optional<MinecraftPackFormats.FormatRange> legacyInt = MinecraftPackFormats.parsePackMcmetaFormats(
            JsonParser.parseString("{\"pack\":{\"pack_format\":46,\"description\":\"x\"}}").getAsJsonObject()
        );
        assertEquals(new MinecraftPackFormats.FormatRange(46, 46), legacyInt.orElseThrow());

        Optional<MinecraftPackFormats.FormatRange> legacyArr = MinecraftPackFormats.parsePackMcmetaFormats(
            JsonParser.parseString("{\"pack\":{\"pack_format\":46,\"supported_formats\":[46,64]}}").getAsJsonObject()
        );
        assertEquals(new MinecraftPackFormats.FormatRange(46, 64), legacyArr.orElseThrow());

        Optional<MinecraftPackFormats.FormatRange> legacyObj = MinecraftPackFormats.parsePackMcmetaFormats(
            JsonParser.parseString("{\"pack\":{\"pack_format\":46,\"supported_formats\":{\"min_inclusive\":34,\"max_inclusive\":64}}}").getAsJsonObject()
        );
        assertEquals(new MinecraftPackFormats.FormatRange(34, 64), legacyObj.orElseThrow());

        Optional<MinecraftPackFormats.FormatRange> modernInt = MinecraftPackFormats.parsePackMcmetaFormats(
            JsonParser.parseString("{\"pack\":{\"min_format\":84,\"max_format\":104}}").getAsJsonObject()
        );
        assertEquals(new MinecraftPackFormats.FormatRange(84, 104), modernInt.orElseThrow());

        Optional<MinecraftPackFormats.FormatRange> modernTuple = MinecraftPackFormats.parsePackMcmetaFormats(
            JsonParser.parseString("{\"pack\":{\"min_format\":[84,0],\"max_format\":[97,1]}}").getAsJsonObject()
        );
        assertEquals(new MinecraftPackFormats.FormatRange(84, 97), modernTuple.orElseThrow());

        Optional<MinecraftPackFormats.FormatRange> legacySupportedSingle = MinecraftPackFormats.parsePackMcmetaFormats(
            JsonParser.parseString("{\"pack\":{\"pack_format\":46,\"supported_formats\":55}}").getAsJsonObject()
        );
        assertEquals(new MinecraftPackFormats.FormatRange(55, 55), legacySupportedSingle.orElseThrow());
    }

    @Test
    void warnsOnImportedPackFormatDriftWithoutFailingBuild(@TempDir Path tempDir) throws IOException {
        Path packsDir = tempDir.resolve("packs");
        copyShadowmancerFixture(packsDir.resolve("shadowmancer"));

        Path importsDir = tempDir.resolve("imports");
        Files.createDirectories(importsDir);
        writeImportZip(importsDir.resolve("stale.zip"), "{\"pack\":{\"pack_format\":15,\"description\":\"old\"}}");

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            MinecraftPackFormats.range26x(), DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );

        DeterministicPackBuilder.BuildResult staleRes = builder.build(packsDir, importsDir, "b-drift");
        assertTrue(staleRes.success(), () -> staleRes.validation().formatReport());
        assertTrue(
            staleRes.validation().warnings().stream().anyMatch(w -> ErrorCodes.W_PACK_FORMAT_DRIFT.equals(w.code())),
            "Expected W_PACK_FORMAT_DRIFT warning for stale format 15 pack in 26.x build"
        );
        assertEquals(84, staleRes.manifest().minPackFormat());
        assertEquals(104, staleRes.manifest().maxPackFormat());

        // Replace with compatible 26.x import ZIP -> zero drift warnings
        Files.delete(importsDir.resolve("stale.zip"));
        writeImportZip(importsDir.resolve("modern.zip"), "{\"pack\":{\"min_format\":84,\"max_format\":97,\"description\":\"ok\"}}");

        DeterministicPackBuilder.BuildResult okRes = builder.build(packsDir, importsDir, "b-ok");
        assertTrue(okRes.success(), () -> okRes.validation().formatReport());
        assertTrue(
            okRes.validation().warnings().stream().noneMatch(w -> ErrorCodes.W_PACK_FORMAT_DRIFT.equals(w.code())),
            () -> "Unexpected drift warning: " + okRes.validation().formatReport()
        );
        assertFalse(
            okRes.validation().issues().stream().anyMatch(i -> i.severity() == ValidationIssue.Severity.ERROR)
        );
    }

    private static void copyShadowmancerFixture(Path dst) throws IOException {
        Path src = Path.of("..", "fixtures", "packs", "shadowmancer");
        try (var walk = Files.walk(src)) {
            for (Path p : walk.toList()) {
                Path target = dst.resolve(src.relativize(p));
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(p, target);
                }
            }
        }
    }

    private static void writeImportZip(Path zipPath, String packMcmetaJson) throws IOException {
        try (OutputStream os = Files.newOutputStream(zipPath); ZipOutputStream zos = new ZipOutputStream(os)) {
            zos.putNextEntry(new ZipEntry("pack.mcmeta"));
            zos.write(packMcmetaJson.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
    }
}
