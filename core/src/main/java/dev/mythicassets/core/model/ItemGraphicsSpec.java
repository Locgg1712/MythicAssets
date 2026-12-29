package dev.mythicassets.core.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Modern Minecraft 1.21.4+ / 26.x {@code graphics:} specification supporting stateful
 * item definitions (bow/crossbow/shield/fishing rod/trident), separate 2D GUI icons,
 * {@code oversized_in_gui}, and {@code hand_animation_on_swap}.
 */
public record ItemGraphicsSpec(
    String icon,
    String parent,
    Map<String, String> textures,
    Map<String, String> stateModels,
    Map<String, String> stateTextures,
    boolean oversizedInGui,
    Boolean handAnimationOnSwap
) {
    public ItemGraphicsSpec {
        textures = copyMap(textures);
        stateModels = copyMap(stateModels);
        stateTextures = copyMap(stateTextures);
    }

    public boolean hasVisualAsset() {
        return !textures.isEmpty() || !stateModels.isEmpty() || !stateTextures.isEmpty()
            || (icon != null && !icon.isBlank());
    }

    private static Map<String, String> copyMap(Map<String, String> src) {
        if (src == null || src.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(src));
    }
}
