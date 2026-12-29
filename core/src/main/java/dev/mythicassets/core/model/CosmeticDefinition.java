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
    String sourceFile
) {
    public enum CosmeticSlot {
        HEAD,
        BACK,
        WEAPON_SKIN,
        AURA
    }

    public CosmeticDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(itemId, "itemId");
        displayName = (displayName == null || displayName.isBlank()) ? id.path() : displayName.trim();
        unlockHint = (unlockHint == null || unlockHint.isBlank()) ? "Chưa có hướng dẫn mở khóa." : unlockHint.trim();
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
