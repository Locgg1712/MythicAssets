package dev.mythicassets.paper.migration;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.migration.ItemsAdderIdMapper;
import dev.mythicassets.core.migration.MigrationReport;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.paper.bridge.ItemsAdderBridge;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.world.CustomBlockManager;
import dev.mythicassets.paper.world.FurnitureManager;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Runtime migrator converting live ItemsAdder items (player inventories &amp; containers),
 * placed blocks, and spawned furniture into MythicAssets equivalents with full dry-run
 * preview and item-unit reconciliation reporting.
 */
public final class ItemsAdderRuntimeMigrator {

    private final PaperItemFactory itemFactory;
    private final ItemsAdderBridge bridge;
    private final CustomBlockManager blockManager;
    private final FurnitureManager furnitureManager;
    private final Supplier<EmojiReplacer> emojiSupplier;

    public ItemsAdderRuntimeMigrator(
        PaperItemFactory itemFactory,
        ItemsAdderBridge bridge,
        CustomBlockManager blockManager,
        FurnitureManager furnitureManager,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.itemFactory = itemFactory;
        this.bridge = bridge;
        this.blockManager = blockManager;
        this.furnitureManager = furnitureManager;
        this.emojiSupplier = emojiSupplier;
    }

    public MigrationReport migrateOnlinePlayers(AssetRegistrySnapshot snapshot, Map<String, String> aliases, boolean dryRun) {
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(snapshot, aliases);
        MigrationReport.Builder report = MigrationReport.builder(dryRun);
        if (!bridge.isAvailable()) {
            report.addNote("ItemsAdder không khả dụng — không thể quét item/block/furniture ItemsAdder lúc runtime.");
            return report.build();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            migrateInventory(player.getInventory(), snapshot, mapper, dryRun, report);
        }
        return report.build();
    }

    public MigrationReport migrateWorldLoadedChunks(
        World world, AssetRegistrySnapshot snapshot, Map<String, String> aliases, boolean dryRun
    ) {
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(snapshot, aliases);
        MigrationReport.Builder report = MigrationReport.builder(dryRun);
        if (!bridge.isAvailable()) {
            report.addNote("ItemsAdder không khả dụng — bỏ qua quét chunk.");
            return report.build();
        }
        if (world == null) {
            report.addNote("Không tìm thấy world đích.");
            return report.build();
        }
        for (Chunk chunk : world.getLoadedChunks()) {
            migrateChunk(chunk, snapshot, mapper, dryRun, report);
        }
        return report.build();
    }

    public MigrationReport migrateAll(AssetRegistrySnapshot snapshot, Map<String, String> aliases, boolean dryRun) {
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(snapshot, aliases);
        MigrationReport.Builder report = MigrationReport.builder(dryRun);
        if (!bridge.isAvailable()) {
            report.addNote("ItemsAdder không khả dụng — không thể thực hiện migration runtime.");
            return report.build();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            migrateInventory(player.getInventory(), snapshot, mapper, dryRun, report);
        }
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                migrateChunk(chunk, snapshot, mapper, dryRun, report);
            }
        }
        return report.build();
    }

    public void migrateInventory(
        Inventory inventory,
        AssetRegistrySnapshot snapshot,
        ItemsAdderIdMapper mapper,
        boolean dryRun,
        MigrationReport.Builder report
    ) {
        if (inventory == null || snapshot == null || mapper == null) {
            return;
        }
        report.recordContainerScanned();
        ItemStack[] contents = inventory.getContents();
        if (contents == null) {
            return;
        }
        int unitsBefore = 0;
        int unitsAfter = 0;
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack stack = contents[slot];
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            int amount = stack.getAmount();
            unitsBefore += amount;
            if (itemFactory.identify(stack).isPresent()) {
                unitsAfter += amount;
                continue;
            }
            Optional<String> iaIdOpt = bridge.identifyItem(stack);
            if (iaIdOpt.isEmpty()) {
                unitsAfter += amount;
                continue;
            }
            String iaId = iaIdOpt.get();
            Optional<AssetId> maIdOpt = mapper.resolveItem(iaId);
            if (maIdOpt.isEmpty()) {
                report.recordItemUnmapped(iaId, amount);
                unitsAfter += amount;
                continue;
            }
            AssetId maId = maIdOpt.get();
            if (!dryRun) {
                Optional<ItemStack> createdOpt = itemFactory.createItem(snapshot, emojiSupplier.get(), maId, amount);
                if (createdOpt.isEmpty()) {
                    report.recordItemUnmapped(iaId, amount);
                    report.addNote("Không tạo được ItemStack MythicAssets cho " + maId + " (slot " + slot + ").");
                    unitsAfter += amount;
                    continue;
                }
                ItemStack converted = createdOpt.get();
                copyPreservedMeta(stack, converted);
                inventory.setItem(slot, converted);
                unitsAfter += converted.getAmount();
            } else {
                unitsAfter += amount;
            }
            report.recordItemConverted(iaId, maId.asString(), amount);
        }
        report.recordUnits(unitsBefore, unitsAfter);
    }

    public void migrateChunk(
        Chunk chunk,
        AssetRegistrySnapshot snapshot,
        ItemsAdderIdMapper mapper,
        boolean dryRun,
        MigrationReport.Builder report
    ) {
        if (chunk == null) {
            return;
        }
        BlockState[] tileEntities = chunk.getTileEntities();
        if (tileEntities != null) {
            for (BlockState state : tileEntities) {
                if (state instanceof Container container) {
                    migrateInventory(container.getInventory(), snapshot, mapper, dryRun, report);
                }
            }
        }
        Entity[] entities = chunk.getEntities();
        if (entities != null) {
            for (Entity entity : entities) {
                migrateFurnitureEntity(entity, mapper, dryRun, report);
            }
        }
    }

    public void migrateBlock(
        Block block,
        ItemsAdderIdMapper mapper,
        boolean dryRun,
        MigrationReport.Builder report
    ) {
        if (block == null || mapper == null) {
            return;
        }
        Optional<String> iaIdOpt = bridge.identifyPlacedBlock(block);
        if (iaIdOpt.isEmpty()) {
            return;
        }
        String iaId = iaIdOpt.get();
        Optional<AssetId> maIdOpt = mapper.resolveBlock(iaId);
        if (maIdOpt.isEmpty()) {
            report.recordBlockUnmapped(iaId);
            return;
        }
        AssetId maId = maIdOpt.get();
        if (!dryRun) {
            Location loc = block.getLocation();
            if (bridge.removePlacedBlock(loc) && blockManager != null) {
                blockManager.placeCustomBlock(loc, maId);
            } else {
                report.recordBlockUnmapped(iaId);
                report.addNote("Không thể xóa/đặt block khi migrate " + iaId + " -> " + maId);
                return;
            }
        }
        report.recordBlockConverted(iaId, maId.asString());
    }

    public void migrateFurnitureEntity(
        Entity entity,
        ItemsAdderIdMapper mapper,
        boolean dryRun,
        MigrationReport.Builder report
    ) {
        if (entity == null || mapper == null) {
            return;
        }
        Optional<String> iaIdOpt = bridge.identifySpawnedFurniture(entity);
        if (iaIdOpt.isEmpty()) {
            return;
        }
        String iaId = iaIdOpt.get();
        Optional<AssetId> maIdOpt = mapper.resolveFurniture(iaId);
        if (maIdOpt.isEmpty()) {
            report.recordFurnitureUnmapped(iaId);
            return;
        }
        AssetId maId = maIdOpt.get();
        if (!dryRun) {
            Location loc = entity.getLocation();
            float yaw = loc != null ? loc.getYaw() : 0f;
            if (bridge.removeSpawnedFurniture(entity) && furnitureManager != null) {
                furnitureManager.placeFurniture(loc, maId, yaw);
            } else {
                report.recordFurnitureUnmapped(iaId);
                report.addNote("Không thể xóa/đặt furniture khi migrate " + iaId + " -> " + maId);
                return;
            }
        }
        report.recordFurnitureConverted(iaId, maId.asString());
    }

    private static void copyPreservedMeta(ItemStack source, ItemStack target) {
        ItemMeta oldMeta = source.getItemMeta();
        ItemMeta newMeta = target.getItemMeta();
        if (oldMeta == null || newMeta == null) {
            return;
        }
        // Preserve current durability damage
        if (oldMeta instanceof Damageable oldDmg && newMeta instanceof Damageable newDmg && oldDmg.hasDamage()) {
            int maxDmg = newDmg.hasMaxDamage() ? newDmg.getMaxDamage() : Integer.MAX_VALUE;
            newDmg.setDamage(Math.min(oldDmg.getDamage(), Math.max(0, maxDmg - 1)));
        }
        // Merge player-applied enchantments
        Map<Enchantment, Integer> oldEnch = oldMeta.getEnchants();
        if (oldEnch != null) {
            for (Map.Entry<Enchantment, Integer> e : oldEnch.entrySet()) {
                int existing = newMeta.getEnchantLevel(e.getKey());
                if (e.getValue() != null && e.getValue() > existing) {
                    newMeta.addEnchant(e.getKey(), e.getValue(), true);
                }
            }
        }
        // Preserve explicit player-renamed display name if present
        if (oldMeta.hasDisplayName() && oldMeta.displayName() != null) {
            newMeta.displayName(oldMeta.displayName());
        }
        target.setItemMeta(newMeta);
    }
}
