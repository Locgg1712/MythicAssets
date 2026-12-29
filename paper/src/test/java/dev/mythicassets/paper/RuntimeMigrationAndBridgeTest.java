package dev.mythicassets.paper;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.migration.ItemsAdderIdMapper;
import dev.mythicassets.core.migration.MigrationReport;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.paper.bridge.ItemsAdderBridge;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.migration.ItemsAdderRuntimeMigrator;
import dev.mythicassets.paper.world.CustomBlockManager;
import dev.mythicassets.paper.world.FurnitureManager;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

@Tag("contract")
class RuntimeMigrationAndBridgeTest {

    private static AssetRegistrySnapshot sampleSnapshot() {
        ItemDefinition sword = new ItemDefinition(
            AssetId.parse("demo:ruby_sword"), "DIAMOND_SWORD", "Ruby Sword", List.of(),
            "item/ruby_sword", null, 0, 200, false, false, false, null,
            Map.of(), List.of(), null, null, List.of(), null, "pack.yml"
        );
        return new AssetRegistrySnapshot(
            null,
            Map.of("demo:ruby_sword", sword),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of()
        );
    }

    @Test
    void inactiveBridgeReturnsEmptyAndFalseSafely() {
        ItemsAdderBridge bridge = new ItemsAdderBridge();
        assertFalse(bridge.isAvailable());
        assertTrue(bridge.identifyItem(mock(ItemStack.class)).isEmpty());
        assertTrue(bridge.identifyPlacedBlock(mock(Block.class)).isEmpty());
        assertFalse(bridge.removePlacedBlock(mock(Location.class)));
        assertTrue(bridge.identifySpawnedFurniture(mock(Entity.class)).isEmpty());
        assertFalse(bridge.removeSpawnedFurniture(mock(Entity.class)));
    }

    @Test
    void migrateInventorySupportsDryRunAndApplyWithMetaConservation() {
        AssetRegistrySnapshot snapshot = sampleSnapshot();
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(snapshot, Map.of("ia:old_sword", "demo:ruby_sword"));
        EmojiReplacer emojis = new EmojiReplacer(Map.of());

        PaperItemFactory factory = mock(PaperItemFactory.class);
        ItemsAdderBridge bridge = mock(ItemsAdderBridge.class);
        CustomBlockManager blockManager = mock(CustomBlockManager.class);
        FurnitureManager furnitureManager = mock(FurnitureManager.class);
        when(bridge.isAvailable()).thenReturn(true);

        // Old mapped IA item with durability damage + enchantment (null key avoids Enchantment.<clinit>)
        ItemStack oldMapped = mock(ItemStack.class);
        Damageable oldMeta = mock(Damageable.class, withSettings().extraInterfaces(ItemMeta.class));
        when(oldMapped.isEmpty()).thenReturn(false);
        when(oldMapped.getAmount()).thenReturn(2);
        when(oldMapped.getItemMeta()).thenReturn(oldMeta);
        when(oldMeta.hasDamage()).thenReturn(true);
        when(oldMeta.getDamage()).thenReturn(42);
        when(oldMeta.getEnchants()).thenReturn(Collections.singletonMap((Enchantment) null, 3));
        when(oldMeta.hasDisplayName()).thenReturn(false);

        // Unmapped IA item (must remain untouched)
        ItemStack oldUnmapped = mock(ItemStack.class);
        when(oldUnmapped.isEmpty()).thenReturn(false);
        when(oldUnmapped.getAmount()).thenReturn(5);

        // Existing MythicAssets item (must remain untouched)
        ItemStack alreadyMa = mock(ItemStack.class);
        when(alreadyMa.isEmpty()).thenReturn(false);
        when(alreadyMa.getAmount()).thenReturn(1);

        ItemStack replacement = mock(ItemStack.class);
        Damageable newMeta = mock(Damageable.class, withSettings().extraInterfaces(ItemMeta.class));
        when(replacement.getAmount()).thenReturn(2);
        when(replacement.getItemMeta()).thenReturn(newMeta);
        when(newMeta.hasMaxDamage()).thenReturn(true);
        when(newMeta.getMaxDamage()).thenReturn(200);
        when(newMeta.getEnchantLevel(null)).thenReturn(0);

        when(factory.identify(oldMapped)).thenReturn(Optional.empty());
        when(factory.identify(oldUnmapped)).thenReturn(Optional.empty());
        when(factory.identify(alreadyMa)).thenReturn(Optional.of(AssetId.parse("demo:ruby_sword")));
        when(factory.createItem(eq(snapshot), eq(emojis), eq(AssetId.parse("demo:ruby_sword")), eq(2)))
            .thenReturn(Optional.of(replacement));

        when(bridge.identifyItem(oldMapped)).thenReturn(Optional.of("ia:old_sword"));
        when(bridge.identifyItem(oldUnmapped)).thenReturn(Optional.of("ia:unknown_item"));

        Inventory inv = mock(Inventory.class);
        when(inv.getContents()).thenReturn(new ItemStack[] {oldMapped, oldUnmapped, alreadyMa});

        ItemsAdderRuntimeMigrator migrator = new ItemsAdderRuntimeMigrator(
            factory, bridge, blockManager, furnitureManager, () -> emojis
        );

        // 1. Dry-run must NOT mutate inventory or create replacement items
        MigrationReport.Builder dryBuilder = MigrationReport.builder(true);
        migrator.migrateInventory(inv, snapshot, mapper, true, dryBuilder);
        MigrationReport dryReport = dryBuilder.build();
        assertTrue(dryReport.isItemCountConserved());
        assertEquals(8, dryReport.totalItemUnitsBefore());
        assertEquals(8, dryReport.totalItemUnitsAfter());
        assertEquals(1, dryReport.itemsConverted());
        assertEquals(1, dryReport.itemsUnmapped());
        verify(inv, never()).setItem(anyInt(), any());
        verify(factory, never()).createItem(any(), any(), any(), anyInt());

        // 2. Apply mode converts mapped slot, preserves durability & enchants, leaves unmapped untouched
        MigrationReport.Builder applyBuilder = MigrationReport.builder(false);
        migrator.migrateInventory(inv, snapshot, mapper, false, applyBuilder);
        MigrationReport applyReport = applyBuilder.build();
        assertTrue(applyReport.isItemCountConserved());
        assertEquals(8, applyReport.totalItemUnitsBefore());
        assertEquals(8, applyReport.totalItemUnitsAfter());
        assertEquals(1, applyReport.itemsConverted());
        assertEquals(1, applyReport.itemsUnmapped());
        verify(inv).setItem(0, replacement);
        verify(inv, never()).setItem(eq(1), any());
        verify(inv, never()).setItem(eq(2), any());
        verify(newMeta).setDamage(42);
        verify(newMeta).addEnchant(null, 3, true);
        verify(replacement).setItemMeta(newMeta);
    }

    @Test
    void migrateChunkBlockAndFurnitureConvertMappedAndPreserveUnmapped() {
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null,
            Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("demo:ruby_ore", mock(dev.mythicassets.core.model.CustomBlockDefinition.class)),
            Map.of("demo:oak_chair", mock(dev.mythicassets.core.model.FurnitureDefinition.class)),
            Map.of(),
            Map.of()
        );
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(snapshot, Map.of());

        PaperItemFactory factory = mock(PaperItemFactory.class);
        ItemsAdderBridge bridge = mock(ItemsAdderBridge.class);
        CustomBlockManager blockManager = mock(CustomBlockManager.class);
        FurnitureManager furnitureManager = mock(FurnitureManager.class);
        ItemsAdderRuntimeMigrator migrator = new ItemsAdderRuntimeMigrator(
            factory, bridge, blockManager, furnitureManager, () -> new EmojiReplacer(Map.of())
        );

        // Block conversion
        org.bukkit.World world = mock(org.bukkit.World.class);
        when(world.getName()).thenReturn("world");
        Block mappedBlock = mock(Block.class);
        Location blockLoc = mock(Location.class);
        when(blockLoc.getWorld()).thenReturn(world);
        when(mappedBlock.getLocation()).thenReturn(blockLoc);
        when(bridge.identifyPlacedBlock(mappedBlock)).thenReturn(Optional.of("demo:ruby_ore"));
        when(blockManager.canPlaceCustomBlock(blockLoc, AssetId.parse("demo:ruby_ore"))).thenReturn(true);
        when(blockManager.placeCustomBlock(blockLoc, AssetId.parse("demo:ruby_ore"))).thenReturn(true);
        when(bridge.removePlacedBlock(blockLoc)).thenReturn(true);

        // Furniture conversion via chunk scan + container scan
        Entity mappedFurn = mock(Entity.class);
        Location furnLoc = mock(Location.class);
        when(furnLoc.getWorld()).thenReturn(world);
        when(furnLoc.getYaw()).thenReturn(90.0f);
        when(mappedFurn.getLocation()).thenReturn(furnLoc);
        when(bridge.identifySpawnedFurniture(mappedFurn)).thenReturn(Optional.of("demo:oak_chair"));
        when(furnitureManager.canPlaceFurniture(furnLoc, AssetId.parse("demo:oak_chair"))).thenReturn(true);
        when(furnitureManager.placeFurniture(furnLoc, AssetId.parse("demo:oak_chair"), 90.0f)).thenReturn(true);
        when(bridge.removeSpawnedFurniture(mappedFurn)).thenReturn(true);

        Entity unmappedFurn = mock(Entity.class);
        when(bridge.identifySpawnedFurniture(unmappedFurn)).thenReturn(Optional.of("demo:missing_lamp"));

        Container chest = mock(Container.class);
        Inventory chestInv = mock(Inventory.class);
        when(chest.getInventory()).thenReturn(chestInv);
        when(chestInv.getContents()).thenReturn(new ItemStack[0]);

        Chunk chunk = mock(Chunk.class);
        when(chunk.getTileEntities()).thenReturn(new BlockState[] {chest});
        when(chunk.getEntities()).thenReturn(new Entity[] {mappedFurn, unmappedFurn});

        MigrationReport.Builder rb = MigrationReport.builder(false);
        migrator.migrateBlock(mappedBlock, mapper, false, rb);
        migrator.migrateChunk(chunk, snapshot, mapper, false, rb);
        MigrationReport report = rb.build();

        assertEquals(1, report.containersScanned());
        assertEquals(1, report.blocksConverted());
        assertEquals(1, report.furnitureConverted());
        assertEquals(1, report.furnitureUnmapped());
        verify(blockManager).placeCustomBlock(blockLoc, AssetId.parse("demo:ruby_ore"));
        verify(furnitureManager).placeFurniture(furnLoc, AssetId.parse("demo:oak_chair"), 90.0f);
        verify(bridge, never()).removeSpawnedFurniture(unmappedFurn);
    }

    @Test
    void migrateWorldLoadedChunksDiscoversPlacedBlockWithoutCallingMigrateBlockDirectly() {
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("demo:ruby_ore", mock(dev.mythicassets.core.model.CustomBlockDefinition.class)),
            Map.of(), Map.of(), Map.of()
        );
        PaperItemFactory factory = mock(PaperItemFactory.class);
        ItemsAdderBridge bridge = mock(ItemsAdderBridge.class);
        CustomBlockManager blockManager = mock(CustomBlockManager.class);
        FurnitureManager furnitureManager = mock(FurnitureManager.class);
        when(bridge.isAvailable()).thenReturn(true);

        org.bukkit.World world = mock(org.bukkit.World.class);
        when(world.getName()).thenReturn("world_rpg");
        when(world.getMinHeight()).thenReturn(64);
        when(world.getMaxHeight()).thenReturn(65);

        org.bukkit.ChunkSnapshot chunkSnap = mock(org.bukkit.ChunkSnapshot.class);
        when(chunkSnap.getBlockType(anyInt(), anyInt(), anyInt())).thenReturn(org.bukkit.Material.STONE);
        when(chunkSnap.getBlockType(2, 64, 3)).thenReturn(org.bukkit.Material.NOTE_BLOCK);

        Block oreBlock = mock(Block.class);
        Location oreLoc = mock(Location.class);
        when(oreLoc.getWorld()).thenReturn(world);
        when(oreLoc.getBlockX()).thenReturn(2);
        when(oreLoc.getBlockY()).thenReturn(64);
        when(oreLoc.getBlockZ()).thenReturn(3);
        when(oreBlock.getX()).thenReturn(2);
        when(oreBlock.getY()).thenReturn(64);
        when(oreBlock.getZ()).thenReturn(3);
        when(oreBlock.getLocation()).thenReturn(oreLoc);

        Chunk chunk = mock(Chunk.class);
        when(chunk.getWorld()).thenReturn(world);
        when(chunk.getChunkSnapshot(false, false, false)).thenReturn(chunkSnap);
        when(chunk.getBlock(2, 64, 3)).thenReturn(oreBlock);
        when(chunk.getTileEntities()).thenReturn(new BlockState[0]);
        when(chunk.getEntities()).thenReturn(new Entity[0]);
        when(world.getLoadedChunks()).thenReturn(new Chunk[] {chunk});

        when(bridge.identifyPlacedBlock(oreBlock)).thenReturn(Optional.of("demo:ruby_ore"));
        when(blockManager.canPlaceCustomBlock(oreLoc, AssetId.parse("demo:ruby_ore"))).thenReturn(true);
        when(bridge.removePlacedBlock(oreLoc)).thenReturn(true);
        when(blockManager.placeCustomBlock(oreLoc, AssetId.parse("demo:ruby_ore"))).thenReturn(true);

        ItemsAdderRuntimeMigrator migrator = new ItemsAdderRuntimeMigrator(
            factory, bridge, blockManager, furnitureManager, () -> new EmojiReplacer(Map.of())
        );

        MigrationReport report = migrator.migrateWorldLoadedChunks(world, snapshot, Map.of(), false);
        assertEquals(1, report.chunksScanned());
        assertEquals(1, report.blocksConverted());
        assertEquals(0, report.blocksFailed());
        assertFalse(report.hasFailures());
        assertTrue(report.scope().contains("world_rpg"));
        assertTrue(report.formatSummary().contains("/ma rollback"));

        // Re-run after conversion (idempotency): already tagged with MA id -> 0 duplicate placements
        when(blockManager.getCustomBlockId(oreBlock)).thenReturn(Optional.of(AssetId.parse("demo:ruby_ore")));
        MigrationReport rerun = migrator.migrateWorldLoadedChunks(world, snapshot, Map.of(), false);
        assertEquals(0, rerun.blocksConverted());
        verify(blockManager, org.mockito.Mockito.times(1)).placeCustomBlock(oreLoc, AssetId.parse("demo:ruby_ore"));
    }

    @Test
    void preValidationFailureSkipsRemovalAndPlacementFailureTriggersRollback() {
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("demo:ruby_ore", mock(dev.mythicassets.core.model.CustomBlockDefinition.class)),
            Map.of("demo:oak_chair", mock(dev.mythicassets.core.model.FurnitureDefinition.class)),
            Map.of(), Map.of()
        );
        ItemsAdderIdMapper mapper = new ItemsAdderIdMapper(snapshot, Map.of());
        ItemsAdderBridge bridge = mock(ItemsAdderBridge.class);
        CustomBlockManager blockManager = mock(CustomBlockManager.class);
        FurnitureManager furnitureManager = mock(FurnitureManager.class);
        ItemsAdderRuntimeMigrator migrator = new ItemsAdderRuntimeMigrator(
            mock(PaperItemFactory.class), bridge, blockManager, furnitureManager, () -> new EmojiReplacer(Map.of())
        );

        org.bukkit.World world = mock(org.bukkit.World.class);
        when(world.getName()).thenReturn("world");

        // 1. Pre-validation fails for block -> original IA block MUST NOT be removed
        Block badBlock = mock(Block.class);
        Location badLoc = mock(Location.class);
        when(badLoc.getWorld()).thenReturn(world);
        when(badLoc.getBlockX()).thenReturn(10);
        when(badLoc.getBlockY()).thenReturn(64);
        when(badLoc.getBlockZ()).thenReturn(10);
        when(badBlock.getLocation()).thenReturn(badLoc);
        when(bridge.identifyPlacedBlock(badBlock)).thenReturn(Optional.of("demo:ruby_ore"));
        when(blockManager.canPlaceCustomBlock(badLoc, AssetId.parse("demo:ruby_ore"))).thenReturn(false);

        MigrationReport.Builder preFail = MigrationReport.builder(false);
        migrator.migrateBlock(badBlock, mapper, false, preFail);
        assertEquals(0, preFail.build().blocksConverted());
        assertEquals(1, preFail.build().blocksFailed());
        verify(bridge, never()).removePlacedBlock(badLoc);

        // 2. Placement returns false for block and furniture -> rollback restores IA objects, converted=0
        Block failBlock = mock(Block.class);
        Location failLoc = mock(Location.class);
        when(failLoc.getWorld()).thenReturn(world);
        when(failLoc.getBlockX()).thenReturn(12);
        when(failLoc.getBlockY()).thenReturn(64);
        when(failLoc.getBlockZ()).thenReturn(12);
        when(failBlock.getLocation()).thenReturn(failLoc);
        when(bridge.identifyPlacedBlock(failBlock)).thenReturn(Optional.of("demo:ruby_ore"));
        when(blockManager.canPlaceCustomBlock(failLoc, AssetId.parse("demo:ruby_ore"))).thenReturn(true);
        when(bridge.removePlacedBlock(failLoc)).thenReturn(true);
        when(blockManager.placeCustomBlock(failLoc, AssetId.parse("demo:ruby_ore"))).thenReturn(false);
        when(bridge.placeBlock("demo:ruby_ore", failLoc)).thenReturn(true);

        Entity failFurn = mock(Entity.class);
        Location furnLoc = mock(Location.class);
        when(furnLoc.getWorld()).thenReturn(world);
        when(furnLoc.getBlockX()).thenReturn(14);
        when(furnLoc.getBlockY()).thenReturn(64);
        when(furnLoc.getBlockZ()).thenReturn(14);
        when(failFurn.getLocation()).thenReturn(furnLoc);
        when(bridge.identifySpawnedFurniture(failFurn)).thenReturn(Optional.of("demo:oak_chair"));
        when(furnitureManager.canPlaceFurniture(furnLoc, AssetId.parse("demo:oak_chair"))).thenReturn(true);
        when(bridge.removeSpawnedFurniture(failFurn)).thenReturn(true);
        when(furnitureManager.placeFurniture(furnLoc, AssetId.parse("demo:oak_chair"), 0.0f)).thenReturn(false);
        when(bridge.spawnFurniture("demo:oak_chair", furnLoc)).thenReturn(true);

        MigrationReport.Builder rb = MigrationReport.builder(false);
        migrator.migrateBlock(failBlock, mapper, false, rb);
        migrator.migrateFurnitureEntity(failFurn, mapper, false, rb);
        MigrationReport report = rb.build();
        assertEquals(0, report.blocksConverted());
        assertEquals(1, report.blocksFailed());
        assertEquals(0, report.furnitureConverted());
        assertEquals(1, report.furnitureFailed());
        assertTrue(report.hasFailures());
        verify(bridge).placeBlock("demo:ruby_ore", failLoc);
        verify(bridge).spawnFurniture("demo:oak_chair", furnLoc);
    }

    @Test
    void batchWorldMigrationProcessesChunksIncrementallyAndEnforcesChunkDisplayCap() {
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of()
        );
        ItemsAdderBridge bridge = mock(ItemsAdderBridge.class);
        when(bridge.isAvailable()).thenReturn(true);
        org.bukkit.World world = mock(org.bukkit.World.class);
        when(world.getName()).thenReturn("world");
        Chunk c1 = mock(Chunk.class);
        Chunk c2 = mock(Chunk.class);
        when(c1.getTileEntities()).thenReturn(new BlockState[0]);
        when(c1.getEntities()).thenReturn(new Entity[0]);
        when(c2.getTileEntities()).thenReturn(new BlockState[0]);
        when(c2.getEntities()).thenReturn(new Entity[0]);
        when(world.getLoadedChunks()).thenReturn(new Chunk[] {c1, c2});

        ItemsAdderRuntimeMigrator migrator = new ItemsAdderRuntimeMigrator(
            mock(PaperItemFactory.class), bridge, mock(CustomBlockManager.class),
            mock(FurnitureManager.class), () -> new EmojiReplacer(Map.of()), c -> List.of()
        );
        var batch = migrator.startWorldBatch(world, snapshot, Map.of(), true);
        assertEquals(2, batch.totalChunks());
        assertFalse(batch.isComplete());
        assertTrue(batch.step(10_000_000_000L));
        assertTrue(batch.isComplete());
        assertEquals(2, batch.processedChunks());
        assertEquals(2, batch.buildReport().chunksScanned());

        // CustomBlockManager chunk display cap check
        org.bukkit.plugin.Plugin plugin = mock(org.bukkit.plugin.Plugin.class);
        when(plugin.getName()).thenReturn("MythicAssets");
        try {
            java.lang.reflect.Method nsMethod = org.bukkit.plugin.Plugin.class.getMethod("namespace");
            when(nsMethod.invoke(plugin)).thenReturn("mythicassets");
        } catch (NoSuchMethodException ignored) {
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
        var def = mock(dev.mythicassets.core.model.CustomBlockDefinition.class);
        when(def.itemId()).thenReturn(AssetId.parse("demo:ore"));
        AssetRegistrySnapshot oreSnap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("demo:ore", def), Map.of(), Map.of(), Map.of()
        );
        CustomBlockManager cbm = new CustomBlockManager(
            plugin, mock(PaperItemFactory.class), () -> oreSnap, () -> new EmojiReplacer(Map.of())
        );
        cbm.setMaxDisplaysPerChunk(1);
        assertEquals(1, cbm.getMaxDisplaysPerChunk());

        org.bukkit.persistence.PersistentDataContainer pdc = mock(org.bukkit.persistence.PersistentDataContainer.class);
        when(pdc.getKeys()).thenReturn(java.util.Set.of(new org.bukkit.NamespacedKey("mythicassets", "blk_0_64_0")));
        Chunk fullChunk = mock(Chunk.class);
        when(fullChunk.getPersistentDataContainer()).thenReturn(pdc);
        Block newBlock = mock(Block.class);
        when(newBlock.getChunk()).thenReturn(fullChunk);
        when(newBlock.getX()).thenReturn(1);
        when(newBlock.getY()).thenReturn(64);
        when(newBlock.getZ()).thenReturn(1);
        Location newLoc = mock(Location.class);
        when(newLoc.getWorld()).thenReturn(world);
        when(newLoc.getBlock()).thenReturn(newBlock);
        assertEquals(1, cbm.countCustomBlocksInChunk(fullChunk));
        assertFalse(cbm.canPlaceCustomBlock(newLoc, AssetId.parse("demo:ore")));
        assertFalse(cbm.placeCustomBlock(newLoc, AssetId.parse("demo:ore")));
    }
}
