package dev.mythicassets.paper.hud;

import dev.mythicassets.core.emoji.EmojiReplacer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.TextReplacementConfig;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Replaces {@code :emoji:} shortcodes in player chat when permitted.
 */
public final class EmojiChatListener implements Listener {

    private static final Pattern SHORTCODE = Pattern.compile(":([a-z0-9_.-]+(?::[a-z0-9_./-]+)?):");
    private final Supplier<EmojiReplacer> emojiSupplier;

    public EmojiChatListener(Supplier<EmojiReplacer> emojiSupplier) {
        this.emojiSupplier = emojiSupplier;
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!event.getPlayer().hasPermission("mythicassets.emoji.chat")) {
            return;
        }
        EmojiReplacer replacer = emojiSupplier.get();
        if (replacer == null) {
            return;
        }
        TextReplacementConfig cfg = TextReplacementConfig.builder()
            .match(SHORTCODE)
            .replacement((result, builder) -> {
                String original = result.group(0);
                String replaced = replacer.replace(original);
                return net.kyori.adventure.text.Component.text(replaced);
            })
            .build();
        event.message(event.message().replaceText(cfg));
    }
}
