package dev.mythicassets.paper.item;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.AttributeSpec;
import dev.mythicassets.core.model.EquipmentRef;
import dev.mythicassets.core.model.ItemComponentsSpec;
import dev.mythicassets.core.model.ItemDefinition;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.inventory.meta.components.FoodComponent;
import org.bukkit.inventory.meta.components.JukeboxPlayableComponent;
import org.bukkit.inventory.meta.components.UseCooldownComponent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Builds, identifies, repairs, renames, and safely grants MythicAssets custom {@link ItemStack}s
 * using Paper 1.21.4+ / 26.x public APIs ({@code ItemMeta#setItemModel}, {@code EquippableComponent},
 * {@code FoodComponent}, {@code UseCooldownComponent}, {@code JukeboxPlayableComponent}, PDC identity).
 */
public final class PaperItemFactory {

    public record GiveResult(boolean success, String message) {
    }

    private final NamespacedKey itemIdKey;
    private final NamespacedKey itemHashKey;
    private final NamespacedKey autoUpdateOptKey;
    private final String pluginNamespace;

    public PaperItemFactory(NamespacedKey itemIdKey, String pluginNamespace) {
        this.itemIdKey = itemIdKey;
        this.pluginNamespace = pluginNamespace;
        String ns = itemIdKey != null
            ? itemIdKey.getNamespace()
            : (pluginNamespace != null && !pluginNamespace.isBlank() ? pluginNamespace : "mythicassets");
        this.itemHashKey = itemIdKey != null ? new NamespacedKey(ns, "item_hash") : null;
        this.autoUpdateOptKey = itemIdKey != null ? new NamespacedKey(ns, "auto_update") : null;
    }

    public Optional<ItemStack> createItem(AssetRegistrySnapshot snapshot, EmojiReplacer emojiReplacer, AssetId id, int amount) {
        if (snapshot == null || id == null || amount <= 0) {
            return Optional.empty();
        }
        ItemDefinition def = snapshot.findItem(id);
        if (def == null) {
            return Optional.empty();
        }
        Material mat = Material.matchMaterial(def.material());
        if (mat == null || !mat.isItem()) {
            return Optional.empty();
        }
        ItemStack stack = new ItemStack(mat, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return Optional.of(stack);
        }

        // Identity via PDC only (never display name)
        meta.getPersistentDataContainer().set(itemIdKey, PersistentDataType.STRING, def.id().asString());

        // Paper native item_model + optional legacy CMD
        AssetId modelKey = def.itemModelKey();
        meta.setItemModel(new NamespacedKey(modelKey.namespace(), modelKey.path()));
        if (def.customModelData() != null && def.customModelData() > 0) {
            org.bukkit.inventory.meta.components.CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
            cmd.setFloats(List.of(def.customModelData().floatValue()));
            meta.setCustomModelDataComponent(cmd);
        }

        if (def.displayName() != null && !def.displayName().isEmpty()) {
            meta.displayName(TextFormatter.formatItemText(def.displayName(), emojiReplacer));
        }
        if (!def.lore().isEmpty()) {
            List<Component> lore = new ArrayList<>(def.lore().size());
            for (String line : def.lore()) {
                lore.add(TextFormatter.formatItemText(line, emojiReplacer));
            }
            meta.lore(lore);
        }

        if (def.unbreakable()) {
            meta.setUnbreakable(true);
        }
        if (def.glow()) {
            meta.setEnchantmentGlintOverride(true);
        }
        if (def.hideFlags()) {
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_UNBREAKABLE);
        }

        if (def.maxDurability() != null && def.maxDurability() > 0 && meta instanceof Damageable dmg) {
            dmg.setMaxDamage(def.maxDurability());
        }

        if (def.dyeColor() != null && !def.dyeColor().isBlank()) {
            Color color = parseHexColor(def.dyeColor());
            if (color != null) {
                if (meta instanceof LeatherArmorMeta leather) {
                    leather.setColor(color);
                } else if (meta instanceof PotionMeta potion) {
                    potion.setColor(color);
                }
            }
        }

        applyEnchantments(meta, def.enchantments());
        applyAttributes(meta, def.id(), def.attributes());

        if (def.food() != null) {
            FoodComponent food = meta.getFood();
            food.setNutrition(def.food().nutrition());
            food.setSaturation(def.food().saturation());
            food.setCanAlwaysEat(def.food().canAlwaysEat());
            meta.setFood(food);
        }

        if (def.equipment() != null) {
            applyEquippable(meta, def.equipment());
        }

        // Stamp content hash for ItemAutoUpdater
        meta.getPersistentDataContainer().set(itemHashKey, PersistentDataType.STRING, def.contentFingerprint());

        if (def.components() != null) {
            applyComponents(meta, def.components());
        }

        stack.setItemMeta(meta);
        return Optional.of(stack);
    }

    private static void applyComponents(ItemMeta meta, ItemComponentsSpec c) {
        if (c.maxStackSize() != null) {
            meta.setMaxStackSize(c.maxStackSize());
        }
        if (c.tooltipStyle() != null) {
            NamespacedKey k = parseKey(c.tooltipStyle());
            if (k != null) {
                meta.setTooltipStyle(k);
            }
        }
        if (c.useCooldownSeconds() != null && c.useCooldownSeconds() > 0f) {
            UseCooldownComponent cd = meta.getUseCooldown();
            cd.setCooldownSeconds(c.useCooldownSeconds());
            if (c.useCooldownGroup() != null) {
                NamespacedKey gKey = parseKey(c.useCooldownGroup());
                if (gKey != null) {
                    cd.setCooldownGroup(gKey);
                }
            }
            meta.setUseCooldown(cd);
        }
        if (c.jukeboxSong() != null) {
            NamespacedKey songKey = parseKey(c.jukeboxSong());
            if (songKey != null) {
                JukeboxPlayableComponent jp = meta.getJukeboxPlayable();
                jp.setSongKey(songKey);
                meta.setJukeboxPlayable(jp);
            }
        }
    }

    public Optional<String> readItemHash(ItemStack stack) {
        if (itemHashKey == null || stack == null || !stack.hasItemMeta()) {
            return Optional.empty();
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return Optional.empty();
        }
        String hash = meta.getPersistentDataContainer().get(itemHashKey, PersistentDataType.STRING);
        return (hash == null || hash.isBlank()) ? Optional.empty() : Optional.of(hash);
    }

    public Optional<Boolean> readItemAutoUpdateOverride(ItemStack stack) {
        if (autoUpdateOptKey == null || stack == null || !stack.hasItemMeta()) {
            return Optional.empty();
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return Optional.empty();
        }
        Byte flag = meta.getPersistentDataContainer().get(autoUpdateOptKey, PersistentDataType.BYTE);
        return flag == null ? Optional.empty() : Optional.of(flag != 0);
    }

    public boolean setItemAutoUpdateOverride(ItemStack stack, boolean enabled) {
        if (autoUpdateOptKey == null || stack == null || stack.isEmpty() || !stack.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return false;
        }
        meta.getPersistentDataContainer().set(autoUpdateOptKey, PersistentDataType.BYTE, (byte) (enabled ? 1 : 0));
        stack.setItemMeta(meta);
        return true;
    }

    public boolean renameItem(ItemStack stack, String rawName, EmojiReplacer emojiReplacer) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return false;
        }
        meta.displayName(TextFormatter.formatItemText(rawName, emojiReplacer));
        stack.setItemMeta(meta);
        return true;
    }

    public NamespacedKey getItemHashKey() {
        return itemHashKey;
    }

    public NamespacedKey getAutoUpdateOptKey() {
        return autoUpdateOptKey;
    }

    public Optional<AssetId> identify(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return Optional.empty();
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return Optional.empty();
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        String raw = pdc.get(itemIdKey, PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(AssetId.parse(raw));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public boolean repair(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || identify(stack).isEmpty()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof Damageable dmg && dmg.hasDamage()) {
            dmg.setDamage(0);
            stack.setItemMeta(meta);
            return true;
        }
        return false;
    }

    /**
     * Checks full inventory fit BEFORE mutating inventory (P05: never grant partial items).
     */
    public GiveResult giveItemSafely(
        Player player, AssetRegistrySnapshot snapshot, EmojiReplacer emojiReplacer, AssetId id, int amount
    ) {
        if (player == null) {
            return new GiveResult(false, "Không tìm thấy người chơi.");
        }
        if (amount <= 0) {
            return new GiveResult(false, "Số lượng phải lớn hơn 0 (nhận: " + amount + ").");
        }
        Optional<ItemStack> sampleOpt = createItem(snapshot, emojiReplacer, id, 1);
        if (sampleOpt.isEmpty()) {
            return new GiveResult(false, "Không tìm thấy item ID: " + id.asString());
        }
        ItemStack sample = sampleOpt.get();
        int maxStack = Math.max(1, sample.getMaxStackSize());
        PlayerInventory inv = player.getInventory();

        int availableCapacity = computeAvailableCapacity(inv.getStorageContents(), sample, maxStack);
        if (availableCapacity < amount) {
            return new GiveResult(
                false,
                "Túi đồ của " + player.getName() + " không đủ chỗ trống (cần " + amount + ", còn chứa được " + availableCapacity + "). Không cấp vật phẩm."
            );
        }

        int remaining = amount;
        while (remaining > 0) {
            int batch = Math.min(remaining, maxStack);
            ItemStack toGive = sample.clone();
            toGive.setAmount(batch);
            Map<Integer, ItemStack> leftover = inv.addItem(toGive);
            if (!leftover.isEmpty()) {
                return new GiveResult(false, "Không thể cấp đủ số lượng vào túi đồ.");
            }
            remaining -= batch;
        }
        return new GiveResult(true, "Đã cấp " + amount + "x " + id.asString() + " cho " + player.getName() + ".");
    }

    public static int computeAvailableCapacity(ItemStack[] storageContents, ItemStack sample, int maxStack) {
        int capacity = 0;
        for (ItemStack slot : storageContents) {
            if (slot == null || slot.isEmpty()) {
                capacity += maxStack;
            } else if (slot.isSimilar(sample)) {
                capacity += Math.max(0, maxStack - slot.getAmount());
            }
        }
        return capacity;
    }

    private static void applyEnchantments(ItemMeta meta, Map<String, Integer> enchants) {
        if (enchants == null || enchants.isEmpty()) {
            return;
        }
        Registry<Enchantment> reg = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
        for (Map.Entry<String, Integer> entry : enchants.entrySet()) {
            NamespacedKey key = parseKey(entry.getKey());
            if (key == null) {
                continue;
            }
            Enchantment ench = reg.get(key);
            if (ench != null) {
                meta.addEnchant(ench, entry.getValue(), true);
            }
        }
    }

    private void applyAttributes(ItemMeta meta, AssetId itemId, List<AttributeSpec> attrs) {
        if (attrs == null || attrs.isEmpty()) {
            return;
        }
        Registry<Attribute> reg = RegistryAccess.registryAccess().getRegistry(RegistryKey.ATTRIBUTE);
        int idx = 0;
        for (AttributeSpec spec : attrs) {
            NamespacedKey attrKey = parseKey(spec.attribute());
            if (attrKey == null) {
                continue;
            }
            Attribute attr = reg.get(attrKey);
            if (attr == null) {
                continue;
            }
            AttributeModifier.Operation op;
            try {
                op = AttributeModifier.Operation.valueOf(spec.operation());
            } catch (IllegalArgumentException ex) {
                op = AttributeModifier.Operation.ADD_NUMBER;
            }
            EquipmentSlotGroup slotGroup = mapSlotGroup(spec.slot());
            String modPath = "attr_" + itemId.path().replace('/', '_') + "_" + (idx++);
            NamespacedKey modKey = new NamespacedKey(pluginNamespace, modPath.toLowerCase(Locale.ROOT));
            meta.addAttributeModifier(attr, new AttributeModifier(modKey, spec.amount(), op, slotGroup));
        }
    }

    private static void applyEquippable(ItemMeta meta, EquipmentRef ref) {
        EquippableComponent eq = meta.getEquippable();
        try {
            eq.setSlot(EquipmentSlot.valueOf(ref.slot()));
        } catch (IllegalArgumentException ignored) {
            eq.setSlot(EquipmentSlot.HEAD);
        }
        eq.setModel(new NamespacedKey(ref.equipmentId().namespace(), ref.equipmentId().path()));
        if (ref.equipSound() != null && !ref.equipSound().isBlank()) {
            NamespacedKey soundKey = parseKey(ref.equipSound());
            if (soundKey != null) {
                Sound sound = RegistryAccess.registryAccess().getRegistry(RegistryKey.SOUND_EVENT).get(soundKey);
                if (sound != null) {
                    eq.setEquipSound(sound);
                }
            }
        }
        meta.setEquippable(eq);
    }

    private static EquipmentSlotGroup mapSlotGroup(String slot) {
        return switch (slot.toUpperCase(Locale.ROOT)) {
            case "MAINHAND", "MAIN_HAND" -> EquipmentSlotGroup.MAINHAND;
            case "OFFHAND", "OFF_HAND" -> EquipmentSlotGroup.OFFHAND;
            case "HAND" -> EquipmentSlotGroup.HAND;
            case "HEAD" -> EquipmentSlotGroup.HEAD;
            case "CHEST" -> EquipmentSlotGroup.CHEST;
            case "LEGS" -> EquipmentSlotGroup.LEGS;
            case "FEET" -> EquipmentSlotGroup.FEET;
            case "ARMOR" -> EquipmentSlotGroup.ARMOR;
            default -> EquipmentSlotGroup.ANY;
        };
    }

    private static Color parseHexColor(String hex) {
        String clean = hex.trim();
        if (clean.startsWith("#")) {
            clean = clean.substring(1);
        }
        try {
            return Color.fromRGB(Integer.parseInt(clean, 16) & 0xFFFFFF);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static NamespacedKey parseKey(String raw) {
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        if (norm.contains(":")) {
            return NamespacedKey.fromString(norm);
        }
        return NamespacedKey.minecraft(norm);
    }
}
