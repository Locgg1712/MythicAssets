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
    String sourceFile,
    MountType mountType,
    int maxPassengers,
    List<String> flyAllowedWorlds
) {
    public enum MountType {
        LAND,
        CARRIAGE,
        SWIM,
        FLY;

        public static MountType parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return LAND;
            }
            return MountType.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        }
    }

    public MountDefinition(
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
        this(id, displayName, betterModelId, fallbackEntityType, speed, jumpStrength,
            clearanceWidth, clearanceHeight, maxHeightY, summonEffect, sound, unlockHint,
            enabledWorlds, disabledWorlds, allowInArena, sourceFile, MountType.LAND, 1, List.of());
    }

    public MountDefinition {
        Objects.requireNonNull(id, "id");
        displayName = (displayName == null || displayName.isBlank()) ? id.path() : displayName.trim();
        betterModelId = normalizeNullable(betterModelId);
        fallbackEntityType = normalizeNullable(fallbackEntityType);
        speed = (Double.isFinite(speed) && speed > 0.0) ? Math.min(1.0, speed) : 0.30;
        jumpStrength = (Double.isFinite(jumpStrength) && jumpStrength >= 0.0) ? Math.min(2.0, jumpStrength) : 0.60;
        clearanceWidth = (Double.isFinite(clearanceWidth) && clearanceWidth > 0.0) ? clearanceWidth : 1.0;
        clearanceHeight = (Double.isFinite(clearanceHeight) && clearanceHeight > 0.0) ? clearanceHeight : 2.0;
        mountType = mountType == null ? MountType.LAND : mountType;
        maxHeightY = (mountType == MountType.FLY && maxHeightY <= 0) ? 256 : Math.max(0, maxHeightY);
        summonEffect = normalizeNullable(summonEffect);
        sound = normalizeNullable(sound);
        unlockHint = (unlockHint == null || unlockHint.isBlank()) ? "Chưa có hướng dẫn mở khóa." : unlockHint.trim();
        enabledWorlds = enabledWorlds == null ? List.of() : List.copyOf(enabledWorlds);
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        sourceFile = sourceFile == null ? "" : sourceFile;
        maxPassengers = Math.max(1, Math.min(4, maxPassengers <= 0 ? 1 : maxPassengers));
        flyAllowedWorlds = flyAllowedWorlds == null ? List.of() : List.copyOf(flyAllowedWorlds);
    }

    private static String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
