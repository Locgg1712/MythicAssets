package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Pure Java definition of a ground mount (e.g. Duskfang) with clearance checks,
 * speed/jump stats, height ceiling, and world/arena access rules.
 */
public record MountDefinition(
    AssetId id,
    String displayName,
    String betterModelId,
    String fallbackEntityType,
    double speed,
    double jumpStrength,
    double clearanceWidth,
    double clearanceHeight,
    int maxHeightY,
    String summonEffect,
    String sound,
    String unlockHint,
    List<String> enabledWorlds,
    List<String> disabledWorlds,
    boolean allowInArena,
    String sourceFile
) {
    public MountDefinition {
        Objects.requireNonNull(id, "id");
        displayName = (displayName == null || displayName.isBlank()) ? id.path() : displayName.trim();
        betterModelId = normalizeNullable(betterModelId);
        fallbackEntityType = normalizeNullable(fallbackEntityType);
        speed = (Double.isFinite(speed) && speed > 0.0) ? Math.min(1.0, speed) : 0.30;
        jumpStrength = (Double.isFinite(jumpStrength) && jumpStrength >= 0.0) ? Math.min(2.0, jumpStrength) : 0.60;
        clearanceWidth = (Double.isFinite(clearanceWidth) && clearanceWidth > 0.0) ? clearanceWidth : 1.0;
        clearanceHeight = (Double.isFinite(clearanceHeight) && clearanceHeight > 0.0) ? clearanceHeight : 2.0;
        maxHeightY = Math.max(0, maxHeightY);
        summonEffect = normalizeNullable(summonEffect);
        sound = normalizeNullable(sound);
        unlockHint = (unlockHint == null || unlockHint.isBlank()) ? "Chưa có hướng dẫn mở khóa." : unlockHint.trim();
        enabledWorlds = enabledWorlds == null ? List.of() : List.copyOf(enabledWorlds);
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        sourceFile = sourceFile == null ? "" : sourceFile;
    }

    private static String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
