package dev.mythicassets.paper.hud;

import dev.mythicassets.core.emoji.FontReplacer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;

import java.util.regex.Pattern;

/**
 * Shared Adventure {@link Component} shortcode replacer backed by {@link FontReplacer}.
 */
public final class EmojiComponentReplacer {

    public static final Pattern SHORTCODE_PATTERN = Pattern.compile(":([a-z0-9_.-]+(?::[a-z0-9_./-]+)?):");

    private EmojiComponentReplacer() {
    }

    public static Component replace(Component input, FontReplacer replacer) {
        if (input == null || replacer == null) {
            return input;
        }
        TextReplacementConfig cfg = TextReplacementConfig.builder()
            .match(SHORTCODE_PATTERN)
            .replacement((result, builder) -> {
                String original = result.group(0);
                String replaced = replacer.replace(original);
                return Component.text(replaced);
            })
            .build();
        return input.replaceText(cfg);
    }

    public static boolean hasChanged(Component before, Component after) {
        return before != null && after != null && !before.equals(after);
    }
}
