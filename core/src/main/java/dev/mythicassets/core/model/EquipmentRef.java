package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Reference from a custom armor/wearable item to an equipment definition.
 */
public record EquipmentRef(AssetId equipmentId, String slot, String equipSound) {
    public EquipmentRef {
        Objects.requireNonNull(equipmentId, "equipmentId");
        Objects.requireNonNull(slot, "slot");
        slot = slot.trim().toUpperCase();
    }
}
