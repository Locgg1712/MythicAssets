package dev.mythicassets.paper.hud;

import dev.mythicassets.core.emoji.FontReplacer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.function.Supplier;

/**
 * Replaces {@code :emoji:} and {@code :space_N:} shortcodes across signs, anvils,
 * books, inventory titles, and scoreboard objective display names using a shared
 * {@link FontReplacer}.
 */
public final class ExtendedEmojiListener implements Listener {

    private static final LegacyComponentSerializer LEGACY_SECTION = LegacyComponentSerializer.legacySection();

    private final Supplier<? extends FontReplacer> replacerSupplier;
    private volatile boolean signEnabled = true;
    private volatile boolean anvilEnabled = true;
    private volatile boolean bookEnabled = true;
    private volatile boolean inventoryTitleEnabled = true;
    private volatile boolean scoreboardEnabled = true;

    public ExtendedEmojiListener(Supplier<? extends FontReplacer> replacerSupplier) {
        this.replacerSupplier = replacerSupplier;
    }

    public void reconfigure(
        boolean signEnabled,
        boolean anvilEnabled,
        boolean bookEnabled,
        boolean inventoryTitleEnabled,
        boolean scoreboardEnabled
    ) {
        this.signEnabled = signEnabled;
        this.anvilEnabled = anvilEnabled;
        this.bookEnabled = bookEnabled;
        this.inventoryTitleEnabled = inventoryTitleEnabled;
        this.scoreboardEnabled = scoreboardEnabled;
    }

    @EventHandler(ignoreCancelled = true)
    public void onSignChange(SignChangeEvent event) {
        if (!signEnabled || !event.getPlayer().hasPermission("mythicassets.emoji.sign")) {
            return;
        }
        FontReplacer replacer = replacerSupplier.get();
        if (replacer == null) {
            return;
        }
        int lineCount = event.lines().size();
        for (int i = 0; i < lineCount; i++) {
            Component original = event.line(i);
            Component replaced = EmojiComponentReplacer.replace(original, replacer);
            if (EmojiComponentReplacer.hasChanged(original, replaced)) {
                event.line(i, replaced);
            }
        }
    }

    @EventHandler
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (!anvilEnabled) {
            return;
        }
        InventoryView view = event.getView();
        if (view == null || view.getPlayer() == null || !view.getPlayer().hasPermission("mythicassets.emoji.anvil")) {
            return;
        }
        FontReplacer replacer = replacerSupplier.get();
        if (replacer == null) {
            return;
        }
        ItemStack result = event.getResult();
        if (result == null || result.isEmpty()) {
            return;
        }
        ItemMeta meta = result.getItemMeta();
        if (meta == null) {
            return;
        }
        Component name = meta.displayName();
        if (name == null) {
            return;
        }
        Component replaced = EmojiComponentReplacer.replace(name, replacer);
        if (EmojiComponentReplacer.hasChanged(name, replaced)) {
            meta.displayName(replaced);
            result.setItemMeta(meta);
            event.setResult(result);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEditBook(PlayerEditBookEvent event) {
        if (!bookEnabled || !event.getPlayer().hasPermission("mythicassets.emoji.book")) {
            return;
        }
        FontReplacer replacer = replacerSupplier.get();
        if (replacer == null) {
            return;
        }
        BookMeta meta = event.getNewBookMeta();
        if (meta == null) {
            return;
        }
        boolean modified = false;

        Component title = meta.title();
        if (title != null) {
            Component replacedTitle = EmojiComponentReplacer.replace(title, replacer);
            if (EmojiComponentReplacer.hasChanged(title, replacedTitle)) {
                BookMeta updated = meta.title(replacedTitle);
                if (updated != null) {
                    meta = updated;
                }
                modified = true;
            }
        }

        int pageCount = meta.getPageCount();
        for (int page = 1; page <= pageCount; page++) {
            Component originalPage = meta.page(page);
            if (originalPage == null) {
                continue;
            }
            Component replacedPage = EmojiComponentReplacer.replace(originalPage, replacer);
            if (EmojiComponentReplacer.hasChanged(originalPage, replacedPage)) {
                meta.page(page, replacedPage);
                modified = true;
            }
        }

        if (modified) {
            event.setNewBookMeta(meta);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!inventoryTitleEnabled) {
            return;
        }
        FontReplacer replacer = replacerSupplier.get();
        if (replacer == null) {
            return;
        }
        InventoryView view = event.getView();
        if (view == null) {
            return;
        }
        Component title = view.title();
        if (title == null) {
            return;
        }
        Component replaced = EmojiComponentReplacer.replace(title, replacer);
        if (EmojiComponentReplacer.hasChanged(title, replaced)) {
            try {
                view.setTitle(LEGACY_SECTION.serialize(replaced));
            } catch (IllegalArgumentException | UnsupportedOperationException ignored) {
            }
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!scoreboardEnabled || event.getPlayer() == null) {
            return;
        }
        replaceScoreboardObjectives(event.getPlayer().getScoreboard());
    }

    public boolean replaceObjectiveDisplayName(Objective objective) {
        if (!scoreboardEnabled || objective == null) {
            return false;
        }
        FontReplacer replacer = replacerSupplier.get();
        if (replacer == null) {
            return false;
        }
        Component current = objective.displayName();
        Component replaced = EmojiComponentReplacer.replace(current, replacer);
        if (EmojiComponentReplacer.hasChanged(current, replaced)) {
            objective.displayName(replaced);
            return true;
        }
        return false;
    }

    public int replaceScoreboardObjectives(Scoreboard scoreboard) {
        if (!scoreboardEnabled || scoreboard == null) {
            return 0;
        }
        int updated = 0;
        for (Objective objective : scoreboard.getObjectives()) {
            if (replaceObjectiveDisplayName(objective)) {
                updated++;
            }
        }
        return updated;
    }
}
