package dev.mythicassets.core.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Pure Java definition of a custom entity covering all four roles in §8:
 * {@code DECORATIVE} props, interactive {@code NPC}, combat {@code MOB}, and player {@code DISGUISE}.
 */
public record EntityDefinition(
    AssetId id,
    EntityRole role,
    String displayName,
    String modelId,
    String fallbackEntityType,
    double hitboxWidth,
    double hitboxHeight,
    double interactionRadius,
    String defaultAnimation,
    String interactAnimation,
    String greetingMessage,
    String questHookId,
    Map<String, String> equipment,
    List<String> variants,
    boolean disguiseAllowPvp,
    boolean disguiseShowTeammateLabel,
    double lodDistance,
    String sourceFile
) {
    public enum EntityRole {
        DECORATIVE,
        NPC,
        MOB,
        DISGUISE;

        public static EntityRole parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return DECORATIVE;
            }
            return EntityRole.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        }
    }

    public EntityDefinition {
        Objects.requireNonNull(id, "id");
        role = role == null ? EntityRole.DECORATIVE : role;
        displayName = (displayName == null || displayName.isBlank()) ? id.path() : displayName.trim();
        modelId = normalizeNullable(modelId);
        fallbackEntityType = normalizeNullable(fallbackEntityType);
        hitboxWidth = (Double.isFinite(hitboxWidth) && hitboxWidth > 0.0) ? Math.min(16.0, hitboxWidth) : 0.8;
        hitboxHeight = (Double.isFinite(hitboxHeight) && hitboxHeight > 0.0) ? Math.min(16.0, hitboxHeight) : 1.8;
        interactionRadius = (Double.isFinite(interactionRadius) && interactionRadius > 0.0)
            ? Math.min(16.0, interactionRadius)
            : 4.0;
        defaultAnimation = (defaultAnimation == null || defaultAnimation.isBlank()) ? "idle" : defaultAnimation.trim();
        interactAnimation = normalizeNullable(interactAnimation);
        greetingMessage = normalizeNullable(greetingMessage);
        questHookId = normalizeNullable(questHookId);
        equipment = (equipment == null || equipment.isEmpty())
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(equipment));
        variants = variants == null ? List.of() : List.copyOf(variants);
        lodDistance = (Double.isFinite(lodDistance) && lodDistance > 0.0) ? lodDistance : 32.0;
        sourceFile = sourceFile == null ? "" : sourceFile;
    }

    private static String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
