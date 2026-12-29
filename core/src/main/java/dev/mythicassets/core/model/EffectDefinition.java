package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Pure Java definition of a reusable visual/audio effect template ({@code RING}, {@code TRAIL},
 * or {@code IMPACT}) supporting audience filtering and reduced-particle combat readability.
 */
public record EffectDefinition(
    AssetId id,
    EffectType type,
    String particle,
    String colorHex,
    double radius,
    double length,
    double thickness,
    double speed,
    int durationTicks,
    int points,
    String sound,
    float soundVolume,
    float soundPitch,
    String hudHint,
    EffectAudience audience,
    double viewDistance,
    ReducedEffectSpec reduced,
    String sourceFile,
    String text,
    boolean allowScreenShake
) {
    public enum EffectType {
        RING,
        TRAIL,
        IMPACT,
        BEAM,
        AURA,
        FOOTPRINT,
        PORTAL,
        UPGRADE,
        FLOATING_TEXT,
        CINEMATIC_CUE
    }

    public enum EffectAudience {
        ALL,
        CASTER,
        ALLIES,
        ENEMIES,
        NEARBY
    }

    public record ReducedEffectSpec(
        double particleMultiplier,
        int maxPoints,
        String particleOverride,
        boolean disableFlash
    ) {
        public static final ReducedEffectSpec DEFAULT = new ReducedEffectSpec(0.35, 12, null, true);

        public ReducedEffectSpec {
            particleMultiplier = Double.isFinite(particleMultiplier)
                ? Math.max(0.1, Math.min(1.0, particleMultiplier))
                : 0.35;
            maxPoints = Math.max(4, Math.min(256, maxPoints));
            if (particleOverride != null && particleOverride.isBlank()) {
                particleOverride = null;
            }
        }
    }

    public EffectDefinition(
        AssetId id,
        EffectType type,
        String particle,
        String colorHex,
        double radius,
        double length,
        double thickness,
        double speed,
        int durationTicks,
        int points,
        String sound,
        float soundVolume,
        float soundPitch,
        String hudHint,
        EffectAudience audience,
        double viewDistance,
        ReducedEffectSpec reduced,
        String sourceFile
    ) {
        this(id, type, particle, colorHex, radius, length, thickness, speed, durationTicks, points,
            sound, soundVolume, soundPitch, hudHint, audience, viewDistance, reduced, sourceFile, null, false);
    }

    public EffectDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        particle = (particle == null || particle.isBlank()) ? "WITCH" : particle.trim().toUpperCase();
        if (colorHex != null && colorHex.isBlank()) {
            colorHex = null;
        }
        radius = (Double.isFinite(radius) && radius > 0.0) ? radius : 2.5;
        length = (Double.isFinite(length) && length > 0.0) ? length : 6.0;
        thickness = (Double.isFinite(thickness) && thickness >= 0.0) ? thickness : 0.15;
        speed = Double.isFinite(speed) ? speed : 1.0;
        durationTicks = durationTicks > 0 ? durationTicks : 20;
        points = Math.max(4, Math.min(256, points));
        if (sound != null && sound.isBlank()) {
            sound = null;
        }
        soundVolume = (Float.isFinite(soundVolume) && soundVolume >= 0.0f) ? soundVolume : 1.0f;
        soundPitch = (Float.isFinite(soundPitch) && soundPitch > 0.0f) ? soundPitch : 1.0f;
        if (hudHint != null && hudHint.isBlank()) {
            hudHint = null;
        }
        audience = audience == null ? EffectAudience.ALL : audience;
        viewDistance = (Double.isFinite(viewDistance) && viewDistance > 0.0) ? viewDistance : 32.0;
        reduced = reduced == null ? ReducedEffectSpec.DEFAULT : reduced;
        sourceFile = sourceFile == null ? "" : sourceFile;
        if (text != null && text.isBlank()) {
            text = null;
        }
    }

    public String effectiveParticle(boolean reducedMode) {
        if (reducedMode && reduced.particleOverride() != null) {
            return reduced.particleOverride().trim().toUpperCase();
        }
        return particle;
    }
}
