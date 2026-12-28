package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Potion effect applied by an item behavior trigger.
 */
public record PotionSpec(String effect, int durationTicks, int amplifier, boolean ambient, boolean particles) {
    public PotionSpec {
        Objects.requireNonNull(effect, "effect");
        if (durationTicks < 0) {
            throw new IllegalArgumentException("durationTicks must be >= 0");
        }
        if (amplifier < 0) {
            throw new IllegalArgumentException("amplifier must be >= 0");
        }
    }
}
