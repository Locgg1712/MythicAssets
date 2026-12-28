package dev.mythicassets.paper.item;

import dev.mythicassets.core.emoji.EmojiReplacer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * Formats MiniMessage, legacy {@code &} color codes, and {@code :emoji:} shortcodes into
 * Adventure {@link Component}s.
 */
public final class TextFormatter {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private TextFormatter() {
    }

    public static Component format(String raw, EmojiReplacer emojiReplacer) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        String withEmoji = emojiReplacer == null ? raw : emojiReplacer.replace(raw);
        if (withEmoji.indexOf('&') >= 0 && withEmoji.indexOf('<') < 0) {
            return LEGACY.deserialize(withEmoji);
        }
        return MINI_MESSAGE.deserialize(withEmoji);
    }

    public static Component formatItemText(String raw, EmojiReplacer emojiReplacer) {
        return format(raw, emojiReplacer).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
