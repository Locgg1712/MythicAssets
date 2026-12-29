package dev.mythicassets.paper.item;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.ItemDefinition;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Automatically updates outdated MythicAssets items inside player inventories after
 * pack reloads while preserving durability and player enchantments ({@link EnchantmentMode#MERGE}).
 */
public final class ItemAutoUpdater implements Listener {

    public enum EnchantmentMode {
        MERGE,
        REPLACE
    }

    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;

    private volatile boolean enabled = true;
    private volatile EnchantmentMode enchantmentMode = EnchantmentMode.MERGE;

    public ItemAutoUpdater(
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.itemFactory = itemFactory;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
    }

    public void reloadConfig(boolean enabled, EnchantmentMode enchantmentMode) {
        this.enabled = enabled;
        this.enchantmentMode = enchantmentMode == null ? EnchantmentMode.MERGE : enchantmentMode;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public EnchantmentMode getEnchantmentMode() {
        return enchantmentMode;
    }

    public boolean updateIfOutdated(ItemStack stack) {
        if (!enabled || stack == null || stack.isEmpty()) {
            return false;
        }
        Optional<AssetId> idOpt = itemFactory.identify(stack);
        if (idOpt.isEmpty()) {
            return false;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return false;
        }
        ItemDefinition def = snapshot.findItem(idOpt.get());
        if (def == null) {
            return false;
        }
        // Per-stack override wins over per-item default
        Optional<Boolean> stackOverride = itemFactory.readItemAutoUpdateOverride(stack);
        if (stackOverride.isPresent() && !stackOverride.get()) {
            return false;
        }
        if (stackOverride.isEmpty() && def.components() != null && Boolean.FALSE.equals(def.components().autoUpdate())) {
            return false;
        }

        String currentHash = def.contentFingerprint();
        Optional<String> storedHash = itemFactory.readItemHash(stack);
        if (storedHash.isPresent() && currentHash.equals(storedHash.get())) {
            return false;
        }

        Optional<ItemStack> freshOpt = itemFactory.createItem(snapshot, emojiSupplier.get(), idOpt.get(), stack.getAmount());
        if (freshOpt.isEmpty()) {
            return false;
        }
        ItemMeta oldMeta = stack.getItemMeta();
        ItemMeta newMeta = freshOpt.get().getItemMeta();
        if (newMeta == null) {
            return false;
        }

        if (oldMeta != null) {
            // Preserve current durability damage
            if (oldMeta instanceof Damageable oldDmg && newMeta instanceof Damageable newDmg && oldDmg.hasDamage()) {
                int maxDmg = newDmg.hasMaxDamage() ? newDmg.getMaxDamage() : Integer.MAX_VALUE;
                newDmg.setDamage(Math.min(oldDmg.getDamage(), Math.max(0, maxDmg - 1)));
            }
            // Merge player-applied enchantments when configured
            if (enchantmentMode == EnchantmentMode.MERGE) {
                Map<Enchantment, Integer> oldEnch = oldMeta.getEnchants();
                if (oldEnch != null) {
                    for (Map.Entry<Enchantment, Integer> e : oldEnch.entrySet()) {
                        int existing = newMeta.getEnchantLevel(e.getKey());
                        if (e.getValue() != null && e.getValue() > existing) {
                            newMeta.addEnchant(e.getKey(), e.getValue(), true);
                        }
                    }
                }
            }
            // Preserve explicit per-stack auto_update flag
            stackOverride.ifPresent(flag -> newMeta.getPersistentDataContainer().set(
                itemFactory.getAutoUpdateOptKey(), PersistentDataType.BYTE, (byte) (flag ? 1 : 0)
            ));
        }

        stack.setItemMeta(newMeta);
        return true;
    }

    public int updateInventory(Inventory inventory) {
        if (!enabled || inventory == null) {
            return 0;
        }
        int updated = 0;
        ItemStack[] contents = inventory.getContents();
        if (contents == null) {
            return 0;
        }
        for (ItemStack slot : contents) {
            if (updateIfOutdated(slot)) {
                updated++;
            }
        }
        return updated;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (enabled && event.getPlayer() != null) {
            updateInventory(event.getPlayer().getInventory());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onOpenInventory(InventoryOpenEvent event) {
        if (enabled && event.getPlayer() != null) {
            updateInventory(event.getPlayer().getInventory());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemHeld(PlayerItemHeldEvent event) {
        if (!enabled || event.getPlayer() == null) {
            return;
        }
        ItemStack next = event.getPlayer().getInventory().getItem(event.getNewSlot());
        updateIfOutdated(next);
    }
}
