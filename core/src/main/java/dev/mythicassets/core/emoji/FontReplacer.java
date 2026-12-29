package dev.mythicassets.core.emoji;

/**
 * Replaces font/emoji shortcodes (e.g. {@code :emoji:}, {@code :ns:name:}, {@code :space_N:})
 * with their corresponding glyph or spacing characters.
 */
public interface FontReplacer {
    String replace(String input);
}
