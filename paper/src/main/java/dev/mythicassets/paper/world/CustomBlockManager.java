package dev.mythicassets.paper.world;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Display-backed custom block manager persisting block records inside chunk PDC
 * so placed blocks survive restarts without external databases.
 */
public final class CustomBlockManager implements Listener {

    private final Plugin plugin;
    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;

    public CustomBlockManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.plugin = plugin;
        this.itemFactory = itemFactory;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Optional<AssetId> itemIdOpt = itemFactory.identify(event.getItemInHand());
        if (itemIdOpt.isEmpty()) {
            return;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        CustomBlockDefinition def = snapshot.findBlockByItem(itemIdOpt.get());
        if (def == null) {
            return;
        }
        Block block = event.getBlockPlaced();
        Material baseMat = Material.matchMaterial(def.baseBlock());
        if (baseMat == null || !baseMat.isBlock()) {
            baseMat = Material.BARRIER;
        }
        block.setType(baseMat, false);

        ItemStack displayItem = itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1).orElse(null);
        if (displayItem != null) {
            Location center = block.getLocation().add(0.5, 0.5, 0.5);
            ItemDisplay display = block.getWorld().spawn(center, ItemDisplay.class, entity -> {
                entity.setItemStack(displayItem);
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                entity.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(),
                    new Vector3f(1.001f, 1.001f, 1.001f),
                    new AxisAngle4f()
                ));
                entity.setPersistent(true);
            });
            saveRecord(block, def.id().asString() + "|" + display.getUniqueId());
            if (def.placeSound() != null && !def.placeSound().isBlank()) {
                block.getWorld().playSound(center, def.placeSound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        String record = getRecord(block);
        if (record == null) {
            return;
        }
        event.setDropItems(false);
        removeCustomBlock(block, record, true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        protectBlocks(event.blockList());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        protectBlocks(event.blockList());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block b : event.getBlocks()) {
            if (getRecord(b) != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block b : event.getBlocks()) {
            if (getRecord(b) != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    private void protectBlocks(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            if (getRecord(it.next()) != null) {
                it.remove();
            }
        }
    }

    private void removeCustomBlock(Block block, String record, boolean drop) {
        String[] parts = record.split("\\|", 2);
        String blockIdRaw = parts[0];
        if (parts.length == 2) {
            try {
                Entity display = Bukkit.getEntity(UUID.fromString(parts[1]));
                if (display != null) {
                    display.remove();
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        deleteRecord(block);

        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        CustomBlockDefinition def = snapshot.blocks().get(blockIdRaw);
        if (def == null) {
            return;
        }
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        if (def.breakSound() != null && !def.breakSound().isBlank()) {
            block.getWorld().playSound(center, def.breakSound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
        }
        if (drop) {
            AssetId dropId = def.customDrop() != null ? def.customDrop() : (def.dropSelf() ? def.itemId() : null);
            if (dropId != null) {
                itemFactory.createItem(snapshot, emojiSupplier.get(), dropId, 1)
                    .ifPresent(stack -> block.getWorld().dropItemNaturally(center, stack));
            }
        }
    }

    private NamespacedKey blockKey(Block block) {
        return new NamespacedKey(plugin, "blk_" + block.getX() + "_" + block.getY() + "_" + block.getZ());
    }

    private String getRecord(Block block) {
        Chunk chunk = block.getChunk();
        return chunk.getPersistentDataContainer().get(blockKey(block), PersistentDataType.STRING);
    }

    private void saveRecord(Block block, String value) {
        PersistentDataContainer pdc = block.getChunk().getPersistentDataContainer();
        pdc.set(blockKey(block), PersistentDataType.STRING, value);
    }

    private void deleteRecord(Block block) {
        block.getChunk().getPersistentDataContainer().remove(blockKey(block));
    }
}
