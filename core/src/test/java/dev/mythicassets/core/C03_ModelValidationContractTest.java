package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.validator.ModelValidator;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class C03_ModelValidationContractTest {

    @Test
    void detectsMalformedJsonAndParentCycleWithChain() {
        Map<String, byte[]> entries = Map.of(
            "assets/demo/models/item/broken.json", "{ not valid json".getBytes(StandardCharsets.UTF_8),
            "assets/demo/models/item/a.json", "{\"parent\":\"demo:item/b\"}".getBytes(StandardCharsets.UTF_8),
            "assets/demo/models/item/b.json", "{\"parent\":\"demo:item/a\"}".getBytes(StandardCharsets.UTF_8),
            "assets/demo/models/item/tex_miss.json", "{\"textures\":{\"layer0\":\"demo:item/ghost\"}}".getBytes(StandardCharsets.UTF_8)
        );
        Map<String, String> sources = Map.of(
            "assets/demo/models/item/broken.json", "packs/demo/models/item/broken.json",
            "assets/demo/models/item/a.json", "packs/demo/models/item/a.json",
            "assets/demo/models/item/b.json", "packs/demo/models/item/b.json",
            "assets/demo/models/item/tex_miss.json", "packs/demo/models/item/tex_miss.json"
        );

        List<ValidationIssue> issues = ModelValidator.validate(entries, sources, Set.of());
        assertTrue(issues.stream().anyMatch(i -> i.code().equals(ErrorCodes.E_MODEL_JSON_INVALID)));
        assertTrue(issues.stream().anyMatch(i -> i.code().equals(ErrorCodes.E_MODEL_CYCLE) && i.message().contains("->")));
        assertTrue(issues.stream().anyMatch(i -> i.code().equals(ErrorCodes.E_TEXTURE_MISSING) && i.message().contains("demo:item/ghost")));
    }

    @Test
    void builderAbortsOnModelCycle(@TempDir Path tempDir) throws IOException {
        Path pack = tempDir.resolve("packs/cyc");
        Files.createDirectories(pack.resolve("models/item"));
        Files.writeString(pack.resolve("pack.yml"), """
            schema: 1
            namespace: cyc
            items:
              loop:
                material: STICK
                model: cyc:item/a
            """);
        Files.writeString(pack.resolve("models/item/a.json"), "{\"parent\":\"cyc:item/b\"}");
        Files.writeString(pack.resolve("models/item/b.json"), "{\"parent\":\"cyc:item/a\"}");

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult res = builder.build(tempDir.resolve("packs"), tempDir.resolve("imports"), "b-c03");
        assertFalse(res.success());
        assertTrue(res.validation().errors().stream().anyMatch(i -> i.code().equals(ErrorCodes.E_MODEL_CYCLE)));
    }
}
