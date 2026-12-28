package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Declarative item interaction behavior triggered on gameplay events.
 */
public record BehaviorSpec(
    Trigger trigger,
    long cooldownMs,
    String sound,
    String message,
    String command,
    List<PotionSpec> effects,
    boolean cancelEvent,
    boolean consumeItem
) {
    public enum Trigger {
        RIGHT_CLICK,
        LEFT_CLICK,
        EAT,
        HIT,
        EQUIP
    }

    public BehaviorSpec {
        Objects.requireNonNull(trigger, "trigger");
        if (cooldownMs < 0) {
            throw new IllegalArgumentException("cooldownMs must be >= 0");
        }
        effects = effects == null ? List.of() : List.copyOf(effects);
    }
}
