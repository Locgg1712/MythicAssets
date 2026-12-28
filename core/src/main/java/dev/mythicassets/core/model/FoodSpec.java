package dev.mythicassets.core.model;

/**
 * Custom food/consumable nutrition specification.
 */
public record FoodSpec(int nutrition, float saturation, boolean canAlwaysEat) {
}
