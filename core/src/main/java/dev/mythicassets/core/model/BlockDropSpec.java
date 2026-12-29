package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Custom loot table drop entry for a custom block.
 */
public record BlockDropSpec(
    String item,
    int minAmount,
    int maxAmount,
    double chance,
    boolean fortune,
    boolean silkTouch
) {
    public BlockDropSpec {
        Objects.requireNonNull(item, "item");
        item = item.trim();
        minAmount = Math.max(1, minAmount);
        maxAmount = Math.max(minAmount, maxAmount);
        chance = Math.max(0.0, Math.min(1.0, chance));
    }
}
