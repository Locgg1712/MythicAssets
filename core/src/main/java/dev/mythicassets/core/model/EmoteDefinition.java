package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Pure Java definition of a player emote backed by an optional BetterModel animation
 * and optional preview effect/sound.
 */
public record EmoteDefinition(
    AssetId id,
    String displayName,
    String betterModelAnimation,
    int durationTicks,
    boolean loop,
    long cooldownMs,
    String previewEffect,
    String sound,
    String unlockHint,
    List<String> disabledWorlds,
    boolean allowInCombat,
    boolean partnerRequired,
    double maxPartnerDistance,
    String sourceFile,
    boolean groupPose,
    int maxParticipants,
    String category
) {
    public EmoteDefinition(
        AssetId id,
        String displayName,
        String betterModelAnimation,
        int durationTicks,
        boolean loop,
        long cooldownMs,
        String previewEffect,
        String sound,
        String unlockHint,
        List<String> disabledWorlds,
        boolean allowInCombat,
        String sourceFile
    ) {
        this(id, displayName, betterModelAnimation, durationTicks, loop, cooldownMs,
            previewEffect, sound, unlockHint, disabledWorlds, allowInCombat, false, 3.5, sourceFile,
            false, 1, "general");
    }

    public EmoteDefinition(
        AssetId id,
        String displayName,
        String betterModelAnimation,
        int durationTicks,
        boolean loop,
        long cooldownMs,
        String previewEffect,
        String sound,
        String unlockHint,
        List<String> disabledWorlds,
        boolean allowInCombat,
        boolean partnerRequired,
        double maxPartnerDistance,
        String sourceFile
    ) {
        this(id, displayName, betterModelAnimation, durationTicks, loop, cooldownMs,
            previewEffect, sound, unlockHint, disabledWorlds, allowInCombat, partnerRequired, maxPartnerDistance, sourceFile,
            false, partnerRequired ? 2 : 1, "general");
    }

    public EmoteDefinition {
        Objects.requireNonNull(id, "id");
        displayName = (displayName == null || displayName.isBlank()) ? id.path() : displayName.trim();
        betterModelAnimation = normalizeNullable(betterModelAnimation);
        durationTicks = durationTicks > 0 ? durationTicks : 40;
        cooldownMs = Math.max(0L, cooldownMs);
        previewEffect = normalizeNullable(previewEffect);
        sound = normalizeNullable(sound);
        unlockHint = (unlockHint == null || unlockHint.isBlank()) ? "Chưa có hướng dẫn mở khóa." : unlockHint.trim();
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        maxPartnerDistance = (Double.isFinite(maxPartnerDistance) && maxPartnerDistance > 0.0)
            ? Math.max(1.0, Math.min(16.0, maxPartnerDistance))
            : 3.5;
        sourceFile = sourceFile == null ? "" : sourceFile;
        maxParticipants = groupPose
            ? Math.max(2, Math.min(16, maxParticipants <= 0 ? 6 : maxParticipants))
            : (partnerRequired ? 2 : 1);
        category = (category == null || category.isBlank()) ? "general" : category.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
