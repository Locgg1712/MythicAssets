package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.model.ValidationResult;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class C02_ValidationErrorsContractTest {

    private static final byte[] TINY_PNG = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    @Test
    void reportsMissingTextureInvalidMaterialAndDuplicateId(@TempDir Path tempDir) throws IOException {
        Path p1 = tempDir.resolve("packs/a");
        Path p2 = tempDir.resolve("packs/b");
        Files.createDirectories(p1.resolve("textures/item"));
        Files.createDirectories(p2);
        Files.write(p1.resolve("textures/item/ok.png"), TINY_PNG);

        Files.writeString(p1.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              orb:
                material: BLAZE_ROD
                texture: item/missing
              bad_mat:
                material: NOT_A_REAL_ITEM
                texture: item/ok
              both_refs:
                material: STICK
                texture: item/ok
                model: demo:item/ok
            """);

        Files.writeString(p2.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              orb:
                material: STICK
                texture: item/missing
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult res = builder.build(tempDir.resolve("packs"), tempDir.resolve("imports"), "b-c02");
        assertFalse(res.success());

        Set<String> codes = res.validation().errors().stream().map(ValidationIssue::code).collect(Collectors.toSet());
        assertTrue(codes.contains(ErrorCodes.E_TEXTURE_MISSING), () -> res.validation().formatReport());
        assertTrue(codes.contains(ErrorCodes.E_MATERIAL_INVALID), () -> res.validation().formatReport());
        assertTrue(codes.contains(ErrorCodes.E_ID_DUPLICATE), () -> res.validation().formatReport());
        assertTrue(codes.contains(ErrorCodes.E_SCHEMA_INVALID), () -> res.validation().formatReport());
    }

    @Test
    void rejectsDuplicateYamlKeysAndUnknownFields(@TempDir Path tempDir) throws IOException {
        Path dupPack = tempDir.resolve("packs/dup");
        Path unkPack = tempDir.resolve("packs/unk");
        Files.createDirectories(dupPack);
        Files.createDirectories(unkPack);

        Files.writeString(dupPack.resolve("pack.yml"), """
            schema: 1
            namespace: dupns
            items:
              orb:
                material: STICK
                texture: item/a
              orb:
                material: BLAZE_ROD
                texture: item/b
            """);

        Files.writeString(unkPack.resolve("pack.yml"), """
            schema: 1
            namespace: unkns
            mystery_field: true
            items: {}
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        ValidationResult res = builder.validate(tempDir.resolve("packs"), tempDir.resolve("imports"));
        assertFalse(res.isValid());
        Set<String> codes = res.errors().stream().map(ValidationIssue::code).collect(Collectors.toSet());
        assertTrue(codes.contains(ErrorCodes.E_DUPLICATE_KEY), () -> res.formatReport());
        assertTrue(codes.contains(ErrorCodes.E_UNKNOWN_FIELD), () -> res.formatReport());
    }
}
