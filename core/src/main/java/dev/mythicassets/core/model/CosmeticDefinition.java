package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Pure Java definition of a wardrobe cosmetic (head crown, back accessory, weapon skin, or aura)
 * that never mutates the player's underlying real item stats or ownership.
 */
public record CosmeticDefinition(
    AssetId id,
    String displayName,
    CosmeticSlot slot,
    AssetId itemId,
    String unlockHint,
    boolean hideInArena,
    List<String> disabledWorlds,
    boolean transferable,
    String sourceFile,
    String category,
    GrantType grantType,
    long durationSeconds,
    boolean animatedWings
) {
    public enum CosmeticSlot {
        HEAD,
        BACK,
        WEAPON_SKIN,
        AURA,
        SHOULDER,
        FOOTPRINT,
        SPAWN_EFFECT,
        TELEPORT_EFFECT,
        VICTORY_EFFECT
    }

    public enum GrantType {
        PERMANENT,
        TRIAL,
        TIMED
    }

    public CosmeticDefinition(
        AssetId id,
        String displayName,
        CosmeticSlot slot,
        AssetId itemId,
        String unlockHint,
        boolean hideInArena,
        List<String> disabledWorlds,
        boolean transferable,
        String sourceFile
    ) {
        this(id, displayName, slot, itemId, unlockHint, hideInArena, disabledWorlds, transferable, sourceFile,
            "general", GrantType.PERMANENT, 0L, false);
    }

    public CosmeticDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(itemId, "itemId");
        displayName = (displayName == null || displayName.isBlank()) ? id.path() : displayName.trim();
        unlockHint = (unlockHint == null || unlockHint.isBlank()) ? "Chưa có hướng dẫn mở khóa." : unlockHint.trim();
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        sourceFile = sourceFile == null ? "" : sourceFile;
        category = (category == null || category.isBlank()) ? "general" : category.trim().toLowerCase(java.util.Locale.ROOT);
        grantType = grantType == null ? GrantType.PERMANENT : grantType;
        durationSeconds = Math.max(0L, durationSeconds);
    }

    /**
     * Invariant (§10, §12): decorative cosmetics (including animated wings) NEVER grant flight.
     */
    public boolean grantsFlight() {
        return false;
    }
}
