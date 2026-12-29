package dev.mythicassets.paper.hud;

import dev.mythicassets.core.emoji.FontReplacer;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.function.Supplier;

/**
 * Replaces {@code :emoji:} shortcodes in player chat when permitted.
 */
public final class EmojiChatListener implements Listener {

    private final Supplier<? extends FontReplacer> emojiSupplier;

    public EmojiChatListener(Supplier<? extends FontReplacer> emojiSupplier) {
        this.emojiSupplier = emojiSupplier;
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!event.getPlayer().hasPermission("mythicassets.emoji.chat")) {
            return;
        }
        FontReplacer replacer = emojiSupplier.get();
        if (replacer == null) {
            return;
        }
        event.message(EmojiComponentReplacer.replace(event.message(), replacer));
    }
}
