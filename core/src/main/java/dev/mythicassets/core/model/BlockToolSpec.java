package dev.mythicassets.core.model;

import java.util.Locale;

/**
 * Tool requirement for breaking a custom block and receiving drops.
 * A {@code null} {@code cancelBreakWrongTool} defers to the global plugin config default.
 */
public record BlockToolSpec(
    String type,
    String tier,
    Boolean cancelBreakWrongTool
) {
    public BlockToolSpec {
        type = (type == null || type.isBlank()) ? "ANY" : type.trim().toUpperCase(Locale.ROOT);
        tier = (tier == null || tier.isBlank()) ? "ANY" : tier.trim().toUpperCase(Locale.ROOT);
    }
}
