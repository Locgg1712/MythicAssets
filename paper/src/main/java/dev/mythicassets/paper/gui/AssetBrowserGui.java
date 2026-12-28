package dev.mythicassets.paper.gui;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.RecipeDefinition;
import dev.mythicassets.paper.item.PaperItemFactory;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Paginated in-game asset browser and recipe viewer ({@code /ma gui [namespace]}).
 */
public final class AssetBrowserGui implements Listener {

    private static final int PAGE_SIZE = 45;
    private static final int SLOT_PREV = 45;
    private static final int SLOT_INFO = 49;
    private static final int SLOT_NEXT = 53;

    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;

    public AssetBrowserGui(
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.itemFactory = itemFactory;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
    }

    public void openBrowser(Player player, String namespaceFilter, int page) {
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        List<ItemDefinition> items = snapshot.items().values().stream()
            .filter(i -> namespaceFilter == null || namespaceFilter.isBlank() || i.id().namespace().equalsIgnoreCase(namespaceFilter))
            .toList();

        int maxPage = Math.max(0, (items.size() - 1) / PAGE_SIZE);
        int clamped = Math.max(0, Math.min(page, maxPage));
        BrowserHolder holder = new BrowserHolder(namespaceFilter, clamped, false);
        String title = "MythicAssets" + (namespaceFilter == null ? "" : " [" + namespaceFilter + "]") + " (" + (clamped + 1) + "/" + (maxPage + 1) + ")";
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text(title));
        holder.inventory = inv;

        int start = clamped * PAGE_SIZE;
        int end = Math.min(items.size(), start + PAGE_SIZE);
        EmojiReplacer emoji = emojiSupplier.get();
        for (int i = start; i < end; i++) {
            ItemDefinition def = items.get(i);
            itemFactory.createItem(snapshot, emoji, def.id(), 1).ifPresent(stack -> inv.setItem(inv.firstEmpty(), stack));
        }
        if (clamped > 0) {
            inv.setItem(SLOT_PREV, navItem(Material.ARROW, "← Trang trước"));
        }
        inv.setItem(SLOT_INFO, navItem(Material.BOOK, "Items: " + items.size() + " | Page " + (clamped + 1) + "/" + (maxPage + 1)));
        if (clamped < maxPage) {
            inv.setItem(SLOT_NEXT, navItem(Material.ARROW, "Trang sau →"));
        }
        player.openInventory(inv);
    }

    public void openRecipePreview(Player player, AssetId itemId) {
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        RecipeDefinition recipe = snapshot.recipes().values().stream()
            .filter(r -> r.result().equals(itemId.asString()))
            .findFirst()
            .orElse(null);
        if (recipe == null) {
            player.sendMessage("Không tìm thấy công thức chế tạo cho " + itemId.asString());
            return;
        }
        BrowserHolder holder = new BrowserHolder(null, 0, true);
        Inventory inv = Bukkit.createInventory(holder, 27, Component.text("Recipe: " + itemId.asString()));
        holder.inventory = inv;
        EmojiReplacer emoji = emojiSupplier.get();

        if (recipe.type() == RecipeDefinition.RecipeType.SHAPED) {
            for (int row = 0; row < Math.min(3, recipe.pattern().size()); row++) {
                String line = recipe.pattern().get(row);
                for (int col = 0; col < Math.min(3, line.length()); col++) {
                    String spec = recipe.key().get(line.charAt(col));
                    if (spec != null) {
                        ItemStack slotItem = resolveDisplayStack(snapshot, emoji, spec);
                        if (slotItem != null) {
                            inv.setItem(row * 9 + col + 1, slotItem);
                        }
                    }
                }
            }
        }
        ItemStack res = resolveDisplayStack(snapshot, emoji, recipe.result());
        if (res != null) {
            res.setAmount(recipe.resultAmount());
            inv.setItem(15, res);
        }
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof BrowserHolder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || event.getCurrentItem() == null) {
            return;
        }
        if (holder.recipeView) {
            return;
        }
        int slot = event.getRawSlot();
        if (slot == SLOT_PREV && holder.page > 0) {
            openBrowser(player, holder.namespaceFilter, holder.page - 1);
            return;
        }
        if (slot == SLOT_NEXT) {
            openBrowser(player, holder.namespaceFilter, holder.page + 1);
            return;
        }
        if (slot >= 0 && slot < PAGE_SIZE) {
            Optional<AssetId> idOpt = itemFactory.identify(event.getCurrentItem());
            if (idOpt.isEmpty()) {
                return;
            }
            if (player.hasPermission("mythicassets.give")) {
                PaperItemFactory.GiveResult res = itemFactory.giveItemSafely(
                    player, snapshotSupplier.get(), emojiSupplier.get(), idOpt.get(), 1
                );
                player.sendMessage(res.message());
            } else {
                openRecipePreview(player, idOpt.get());
            }
        }
    }

    private ItemStack resolveDisplayStack(AssetRegistrySnapshot snapshot, EmojiReplacer emoji, String spec) {
        if (spec.contains(":") && !spec.startsWith("minecraft:")) {
            try {
                return itemFactory.createItem(snapshot, emoji, AssetId.parse(spec), 1).orElse(null);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        Material mat = Material.matchMaterial(spec);
        return mat == null ? null : new ItemStack(mat);
    }

    private static ItemStack navItem(Material mat, String label) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(label));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private static final class BrowserHolder implements InventoryHolder {
        final String namespaceFilter;
        final int page;
        final boolean recipeView;
        Inventory inventory;

        BrowserHolder(String namespaceFilter, int page, boolean recipeView) {
            this.namespaceFilter = namespaceFilter;
            this.page = page;
            this.recipeView = recipeView;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
