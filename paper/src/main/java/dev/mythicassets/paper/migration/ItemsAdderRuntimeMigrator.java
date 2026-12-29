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
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Runtime migrator converting live ItemsAdder items (player inventories &amp; containers),
 * placed blocks (via chunk snapshot candidate scanning), and spawned furniture into
 * MythicAssets equivalents with pre-validation, verification, rollback on failure,
 * idempotency, resumable tick-budgeted batching, and scope-accurate reporting.
 */
public final class ItemsAdderRuntimeMigrator {

    private static final Set<Material> CANDIDATE_IA_BASE_MATERIALS = EnumSet.of(
        Material.NOTE_BLOCK,
        Material.MUSHROOM_STEM,
        Material.RED_MUSHROOM_BLOCK,
        Material.BROWN_MUSHROOM_BLOCK,
        Material.TRIPWIRE,
        Material.CHORUS_PLANT,
        Material.SPAWNER,
        Material.BARRIER,
        Material.LIGHT,
        Material.TNT,
        Material.JUKEBOX,
        Material.SHULKER_BOX
    );

    private final PaperItemFactory itemFactory;
    private final ItemsAdderBridge bridge;
    private final CustomBlockManager blockManager;
    private final FurnitureManager furnitureManager;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final Function<Chunk, List<Block>> chunkBlockLocator;

    public ItemsAdderRuntimeMigrator(
        PaperItemFactory itemFactory,
        ItemsAdderBridge bridge,
        CustomBlockManager blockManager,
        FurnitureManager furnitureManager,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this(itemFactory, bridge, blockManager, furnitureManager, emojiSupplier, ItemsAdderRuntimeMigrator::findCandidateBlocks);
    }

    public ItemsAdderRuntimeMigrator(
        PaperItemFactory itemFactory,
        ItemsAdderBridge bridge,
        CustomBlockManager blockManager,
        FurnitureManager furnitureManager,
        Supplier<EmojiReplacer> emojiSupplier,
        Function<Chunk, List<Block>> chunkBlockLocator
    ) {
        this.itemFactory = itemFactory;
        this.bridge = bridge;
        this.blockManager = blockManager;
        this.furnitureManager = furnitureManager;
        this.emojiSupplier = emojiSupplier;
        this.chunkBlockLocator = chunkBlockLocator;
    }

    public static boolean isCandidateIaBaseMaterial(Material material) {
        return material != null && CANDIDATE_IA_BASE_MATERIALS.contains(material);
    }

    public MigrationReport migrateOnlinePlayers(AssetRegistrySnapshot snapshot, Map<String, String> aliases, boolean dryRun) {
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(snapshot, aliases);
        MigrationReport.Builder report = MigrationReport.builder(dryRun)
            .scope("inventory (online players)")
            .blockScanEnabled(chunkBlockLocator != null);
        if (!bridge.isAvailable()) {
            report.addNote("ItemsAdder không khả dụng — không thể quét item/block/furniture ItemsAdder lúc runtime.");
            return report.build();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            report.recordPlayerScanned();
            migrateInventory(player.getInventory(), snapshot, mapper, dryRun, report);
        }
        return report.build();
    }

    public MigrationReport migrateWorldLoadedChunks(
        World world, AssetRegistrySnapshot snapshot, Map<String, String> aliases, boolean dryRun
    ) {
        String scope = world == null ? "world:(missing)" : "world:" + world.getName() + " (loaded chunks)";
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(snapshot, aliases);
        MigrationReport.Builder report = MigrationReport.builder(dryRun)
            .scope(scope)
            .blockScanEnabled(chunkBlockLocator != null);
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
        MigrationReport.Builder report = MigrationReport.builder(dryRun)
            .scope("all (online players + loaded chunks)")
            .blockScanEnabled(chunkBlockLocator != null);
        if (!bridge.isAvailable()) {
            report.addNote("ItemsAdder không khả dụng — không thể thực hiện migration runtime.");
            return report.build();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            report.recordPlayerScanned();
            migrateInventory(player.getInventory(), snapshot, mapper, dryRun, report);
        }
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                migrateChunk(chunk, snapshot, mapper, dryRun, report);
            }
        }
        return report.build();
    }

    public BatchWorldMigration startWorldBatch(
        World world, AssetRegistrySnapshot snapshot, Map<String, String> aliases, boolean dryRun
    ) {
        List<Chunk> chunks = world == null ? List.of() : List.of(world.getLoadedChunks());
        String scope = world == null ? "world:(missing)" : "world:" + world.getName() + " (loaded chunks)";
        return new BatchWorldMigration(this, scope, List.of(), chunks, snapshot, aliases, dryRun);
    }

    public BatchWorldMigration startAllBatch(
        AssetRegistrySnapshot snapshot, Map<String, String> aliases, boolean dryRun
    ) {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        List<Chunk> chunks = new ArrayList<>();
        for (World world : Bukkit.getWorlds()) {
            Chunk[] loaded = world.getLoadedChunks();
            if (loaded != null) {
                for (Chunk chunk : loaded) {
                    if (chunk != null) {
                        chunks.add(chunk);
                    }
                }
            }
        }
        return new BatchWorldMigration(this, "all (online players + loaded chunks)", players, chunks, snapshot, aliases, dryRun);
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
            report.recordChunkSkipped("chunk null");
            return;
        }
        report.recordChunkScanned();

        // 1. Containers (tile entities)
        BlockState[] tileEntities = chunk.getTileEntities();
        if (tileEntities != null) {
            for (BlockState state : tileEntities) {
                if (state instanceof Container container) {
                    migrateInventory(container.getInventory(), snapshot, mapper, dryRun, report);
                }
            }
        }

        // 2. Placed custom blocks discovered inside this chunk (deduplicated by coordinate)
        if (chunkBlockLocator != null) {
            List<Block> candidates = chunkBlockLocator.apply(chunk);
            if (candidates != null && !candidates.isEmpty()) {
                Set<String> seenCoords = new HashSet<>();
                for (Block block : candidates) {
                    if (block == null) {
                        continue;
                    }
                    String coordKey = block.getX() + "," + block.getY() + "," + block.getZ();
                    if (!seenCoords.add(coordKey)) {
                        continue;
                    }
                    migrateBlock(block, mapper, dryRun, report);
                }
            }
        }

        // 3. Spawned furniture entities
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

        // Idempotency: skip if already migrated to the same MythicAssets block ID
        if (blockManager != null) {
            Optional<AssetId> existingMa = blockManager.getCustomBlockId(block);
            if (existingMa.isPresent() && existingMa.get().equals(maId)) {
                return;
            }
        }

        Location loc = block.getLocation();
        String locLabel = formatLocation(loc);
        if (dryRun) {
            report.recordBlockConverted(iaId, maId.asString());
            return;
        }

        // Pre-validate BEFORE removing the original ItemsAdder block
        if (loc == null || loc.getWorld() == null || blockManager == null || !blockManager.canPlaceCustomBlock(loc, maId)) {
            report.recordBlockFailed(iaId, locLabel, "pre-validation failed (target block cannot be placed)");
            return;
        }

        if (!bridge.removePlacedBlock(loc)) {
            report.recordBlockFailed(iaId, locLabel, "failed to remove ItemsAdder block");
            return;
        }

        boolean placed = blockManager.placeCustomBlock(loc, maId);
        if (!placed) {
            boolean restored = bridge.placeBlock(iaId, loc);
            report.recordBlockFailed(iaId, locLabel,
                "failed to place MythicAssets block " + maId + " (restored=" + restored + ")");
            return;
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
        Location loc = entity.getLocation();
        String locLabel = formatLocation(loc);

        if (dryRun) {
            report.recordFurnitureConverted(iaId, maId.asString());
            return;
        }

        // Pre-validate BEFORE removing the original ItemsAdder furniture
        if (loc == null || loc.getWorld() == null || furnitureManager == null || !furnitureManager.canPlaceFurniture(loc, maId)) {
            report.recordFurnitureFailed(iaId, locLabel, "pre-validation failed (target furniture cannot be placed)");
            return;
        }

        float yaw = loc.getYaw();
        if (!bridge.removeSpawnedFurniture(entity)) {
            report.recordFurnitureFailed(iaId, locLabel, "failed to remove ItemsAdder furniture");
            return;
        }

        boolean placed = furnitureManager.placeFurniture(loc, maId, yaw);
        if (!placed) {
            boolean restored = bridge.spawnFurniture(iaId, loc);
            report.recordFurnitureFailed(iaId, locLabel,
                "failed to place MythicAssets furniture " + maId + " (restored=" + restored + ")");
            return;
        }
        report.recordFurnitureConverted(iaId, maId.asString());
    }

    private static List<Block> findCandidateBlocks(Chunk chunk) {
        World world = chunk.getWorld();
        if (world == null) {
            return List.of();
        }
        ChunkSnapshot snap = chunk.getChunkSnapshot(false, false, false);
        if (snap == null) {
            return List.of();
        }
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight();
        List<Block> result = new ArrayList<>();
        for (int y = minY; y < maxY; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    Material mat = snap.getBlockType(x, y, z);
                    if (isCandidateIaBaseMaterial(mat)) {
                        result.add(chunk.getBlock(x, y, z));
                    }
                }
            }
        }
        return result;
    }

    private static String formatLocation(Location loc) {
        if (loc == null) {
            return "unknown";
        }
        String worldName = loc.getWorld() != null ? loc.getWorld().getName() : "unknown";
        return worldName + "@" + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ();
    }

    private static void copyPreservedMeta(ItemStack source, ItemStack target) {
        ItemMeta oldMeta = source.getItemMeta();
        ItemMeta newMeta = target.getItemMeta();
        if (oldMeta == null || newMeta == null) {
            return;
        }
        if (oldMeta instanceof Damageable oldDmg && newMeta instanceof Damageable newDmg && oldDmg.hasDamage()) {
            int maxDmg = newDmg.hasMaxDamage() ? newDmg.getMaxDamage() : Integer.MAX_VALUE;
            newDmg.setDamage(Math.min(oldDmg.getDamage(), Math.max(0, maxDmg - 1)));
        }
        Map<Enchantment, Integer> oldEnch = oldMeta.getEnchants();
        if (oldEnch != null) {
            for (Map.Entry<Enchantment, Integer> e : oldEnch.entrySet()) {
                int existing = newMeta.getEnchantLevel(e.getKey());
                if (e.getValue() != null && e.getValue() > existing) {
                    newMeta.addEnchant(e.getKey(), e.getValue(), true);
                }
            }
        }
        if (oldMeta.hasDisplayName() && oldMeta.displayName() != null) {
            newMeta.displayName(oldMeta.displayName());
        }
        target.setItemMeta(newMeta);
    }

    /**
     * Resumable tick-budgeted migration session processing players and loaded chunks incrementally.
     */
    public static final class BatchWorldMigration {
        private final ItemsAdderRuntimeMigrator migrator;
        private final Deque<Player> pendingPlayers;
        private final Deque<Chunk> pendingChunks;
        private final int totalChunks;
        private int processedChunks;
        private final AssetRegistrySnapshot snapshot;
        private final ItemsAdderIdMapper mapper;
        private final boolean dryRun;
        private final MigrationReport.Builder report;
        private final boolean bridgeReady;

        private BatchWorldMigration(
            ItemsAdderRuntimeMigrator migrator,
            String scope,
            List<Player> players,
            List<Chunk> chunks,
            AssetRegistrySnapshot snapshot,
            Map<String, String> aliases,
            boolean dryRun
        ) {
            this.migrator = migrator;
            this.pendingPlayers = new ArrayDeque<>(players);
            this.pendingChunks = new ArrayDeque<>(chunks);
            this.totalChunks = chunks.size();
            this.snapshot = snapshot;
            this.mapper = new ItemsAdderIdMapper(snapshot, aliases);
            this.dryRun = dryRun;
            this.bridgeReady = migrator.bridge.isAvailable();
            this.report = MigrationReport.builder(dryRun)
                .scope(scope)
                .blockScanEnabled(migrator.chunkBlockLocator != null);
            if (!bridgeReady) {
                report.addNote("ItemsAdder không khả dụng — không thể thực hiện migration runtime.");
                pendingPlayers.clear();
                pendingChunks.clear();
            }
        }

        /**
         * Advances migration until {@code budgetNanos} elapses or all queued items are processed.
         *
         * @return {@code true} when finished, {@code false} if more work remains.
         */
        public boolean step(long budgetNanos) {
            long deadline = System.nanoTime() + Math.max(1L, budgetNanos);
            while (!pendingPlayers.isEmpty()) {
                Player p = pendingPlayers.pollFirst();
                report.recordPlayerScanned();
                migrator.migrateInventory(p.getInventory(), snapshot, mapper, dryRun, report);
                if (System.nanoTime() >= deadline) {
                    return isComplete();
                }
            }
            while (!pendingChunks.isEmpty()) {
                Chunk chunk = pendingChunks.pollFirst();
                migrator.migrateChunk(chunk, snapshot, mapper, dryRun, report);
                processedChunks++;
                if (System.nanoTime() >= deadline) {
                    return isComplete();
                }
            }
            return true;
        }

        public boolean isComplete() {
            return pendingPlayers.isEmpty() && pendingChunks.isEmpty();
        }

        public int processedChunks() {
            return processedChunks;
        }

        public int totalChunks() {
            return totalChunks;
        }

        public MigrationReport buildReport() {
            return report.build();
        }
    }
}
