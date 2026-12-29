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
    String sourceFile
) {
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
        sourceFile = sourceFile == null ? "" : sourceFile;
    }

    private static String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
