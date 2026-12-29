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
        Block mappedBlock = mock(Block.class);
        Location blockLoc = mock(Location.class);
        when(mappedBlock.getLocation()).thenReturn(blockLoc);
        when(bridge.identifyPlacedBlock(mappedBlock)).thenReturn(Optional.of("demo:ruby_ore"));
        when(bridge.removePlacedBlock(blockLoc)).thenReturn(true);

        // Furniture conversion via chunk scan + container scan
        Entity mappedFurn = mock(Entity.class);
        Location furnLoc = mock(Location.class);
        when(furnLoc.getYaw()).thenReturn(90.0f);
        when(mappedFurn.getLocation()).thenReturn(furnLoc);
        when(bridge.identifySpawnedFurniture(mappedFurn)).thenReturn(Optional.of("demo:oak_chair"));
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
}
