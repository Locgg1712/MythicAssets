package dev.mythicassets.core.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Pure Java definition of a Blockbench {@code .bbmodel} asset wired into the
 * standalone bone-rig engine or delegated to BetterModel.
 */
public record BbModelDefinition(
    AssetId id,
    String sourcePath,
    RendererMode renderer,
    double scale,
    Map<String, String> anchors,
    String defaultAnimation,
    List<String> boneNames,
    List<String> animationNames,
    List<String> unsupportedWarnings,
    String sourceFile
) {
    public enum RendererMode {
        AUTO,
        BETTERMODEL,
        STANDALONE;

        public static RendererMode parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return AUTO;
            }
            return RendererMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        }
    }

    public BbModelDefinition(
        AssetId id,
        String sourcePath,
        RendererMode renderer,
        double scale,
        Map<String, String> anchors,
        String defaultAnimation,
        List<String> boneNames,
        List<String> animationNames,
        List<String> unsupportedWarnings
    ) {
        this(id, sourcePath, renderer, scale, anchors, defaultAnimation,
            boneNames, animationNames, unsupportedWarnings, "");
    }

    public BbModelDefinition {
        Objects.requireNonNull(id, "id");
        if (sourcePath == null || sourcePath.isBlank()) {
            throw new IllegalArgumentException("sourcePath must not be blank for model " + id);
        }
        sourcePath = sourcePath.trim();
        renderer = renderer == null ? RendererMode.AUTO : renderer;
        if (!Double.isFinite(scale) || scale <= 0.0) {
            scale = 1.0;
        }
        anchors = (anchors == null || anchors.isEmpty())
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(anchors));
        defaultAnimation = (defaultAnimation == null || defaultAnimation.isBlank())
            ? "idle"
            : defaultAnimation.trim();
        boneNames = boneNames == null ? List.of() : List.copyOf(boneNames);
        animationNames = animationNames == null ? List.of() : List.copyOf(animationNames);
        unsupportedWarnings = unsupportedWarnings == null ? List.of() : List.copyOf(unsupportedWarnings);
        sourceFile = sourceFile == null ? "" : sourceFile;
    }

    public boolean hasAnimation(String animationName) {
        if (animationName == null || animationName.isBlank()) {
            return false;
        }
        for (String name : animationNames) {
            if (name.equalsIgnoreCase(animationName.trim())) {
                return true;
            }
        }
        return false;
    }
}
