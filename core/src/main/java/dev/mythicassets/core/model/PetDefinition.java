package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Pure Java definition of a decorative companion pet (e.g. Void Raven) with variants,
 * shoulder perch support, follow/teleport radii, and arena/world visibility rules.
 */
public record PetDefinition(
    AssetId id,
    String displayName,
    String betterModelId,
    String fallbackEntityType,
    List<String> variants,
    boolean shoulderPerch,
    double followDistance,
    double teleportDistance,
    String summonEffect,
    String sound,
    String unlockHint,
    List<String> disabledWorlds,
    boolean hideInArena,
    String sourceFile
) {
    public PetDefinition {
        Objects.requireNonNull(id, "id");
        displayName = (displayName == null || displayName.isBlank()) ? id.path() : displayName.trim();
        betterModelId = normalizeNullable(betterModelId);
        fallbackEntityType = normalizeNullable(fallbackEntityType);
        variants = variants == null ? List.of() : List.copyOf(variants);
        followDistance = (Double.isFinite(followDistance) && followDistance > 0.0) ? followDistance : 3.0;
        teleportDistance = (Double.isFinite(teleportDistance) && teleportDistance > followDistance)
            ? teleportDistance : Math.max(16.0, followDistance * 4.0);
        summonEffect = normalizeNullable(summonEffect);
        sound = normalizeNullable(sound);
        unlockHint = (unlockHint == null || unlockHint.isBlank()) ? "Chưa có hướng dẫn mở khóa." : unlockHint.trim();
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        sourceFile = sourceFile == null ? "" : sourceFile;
    }

    public String defaultVariant() {
        return variants.isEmpty() ? "default" : variants.getFirst();
    }

    public boolean supportsVariant(String variant) {
        if (variant == null || variant.isBlank()) {
            return false;
        }
        if (variants.isEmpty()) {
            return "default".equalsIgnoreCase(variant.trim());
        }
        for (String v : variants) {
            if (v.equalsIgnoreCase(variant.trim())) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
