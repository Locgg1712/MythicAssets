package dev.mythicassets.core.model;

import java.util.Objects;

/**
 * Custom item attribute modifier specification.
 */
public record AttributeSpec(String attribute, double amount, String operation, String slot) {
    public AttributeSpec {
        Objects.requireNonNull(attribute, "attribute");
        operation = (operation == null || operation.isBlank()) ? "ADD_NUMBER" : operation.trim().toUpperCase();
        slot = (slot == null || slot.isBlank()) ? "ANY" : slot.trim().toUpperCase();
    }
}
