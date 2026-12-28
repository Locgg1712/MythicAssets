package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * ActionBar or BossBar custom HUD overlay definition.
 */
public record HudDefinition(
    AssetId id,
    HudType type,
    String template,
    String bossBarColor,
    String bossBarOverlay,
    int updateTicks,
    boolean enabledByDefault,
    String sourceFile
) {
    public enum HudType {
        ACTIONBAR,
        BOSSBAR
    }

    public HudDefinition {
        Objects.requireNonNull(id, "id");
        type = type == null ? HudType.ACTIONBAR : type;
        template = template == null ? "" : template;
        bossBarColor = (bossBarColor == null || bossBarColor.isBlank()) ? "WHITE" : bossBarColor.trim().toUpperCase();
        bossBarOverlay = (bossBarOverlay == null || bossBarOverlay.isBlank()) ? "PROGRESS" : bossBarOverlay.trim().toUpperCase();
        updateTicks = updateTicks <= 0 ? 20 : updateTicks;
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
