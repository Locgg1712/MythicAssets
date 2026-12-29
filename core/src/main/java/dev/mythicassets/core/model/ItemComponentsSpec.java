package dev.mythicassets.core.model;

/**
 * Modern Minecraft 1.21.4+ / 26.x item data components and updater flags.
 */
public record ItemComponentsSpec(
    Integer maxStackSize,
    String tooltipStyle,
    Float useCooldownSeconds,
    String useCooldownGroup,
    Integer fuelBurnTicks,
    String jukeboxSong,
    Boolean autoUpdate
) {
    public ItemComponentsSpec {
        if (maxStackSize != null) {
            maxStackSize = Math.max(1, Math.min(99, maxStackSize));
        }
        if (useCooldownSeconds != null && useCooldownSeconds < 0f) {
            useCooldownSeconds = 0f;
        }
        if (fuelBurnTicks != null && fuelBurnTicks < 0) {
            fuelBurnTicks = 0;
        }
        if (tooltipStyle != null && tooltipStyle.isBlank()) {
            tooltipStyle = null;
        }
        if (useCooldownGroup != null && useCooldownGroup.isBlank()) {
            useCooldownGroup = null;
        }
        if (jukeboxSong != null && jukeboxSong.isBlank()) {
            jukeboxSong = null;
        }
    }
}
