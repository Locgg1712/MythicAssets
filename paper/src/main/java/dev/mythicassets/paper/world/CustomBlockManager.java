package dev.mythicassets.paper.world;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.paper.api.event.CustomBlockBreakEvent;
import dev.mythicassets.paper.api.event.CustomBlockPlaceEvent;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Light;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Display-backed custom block manager persisting block records inside chunk PDC
 * so placed blocks survive restarts without external databases. Supports non-block
 * item placement, Survival {@code BARRIER} breaking by hardness, light levels,
 * Creative no-drop breaks, and cancellable API events.
 */
public final class CustomBlockManager implements Listener {

    private static final long BARRIER_HIT_WINDOW_MS = 3_000L;

    private record HitState(int hits, long lastHitMs) {
    }

    private final Plugin plugin;
    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final Map<String, HitState> barrierHits = new ConcurrentHashMap<>();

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
        CustomBlockPlaceEvent customEvent = new CustomBlockPlaceEvent(event.getPlayer(), block, def.id());
        Bukkit.getPluginManager().callEvent(customEvent);
        if (customEvent.isCancelled()) {
            event.setCancelled(true);
            return;
        }
        placeDefinition(block, def, snapshot);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractPlace(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack hand = event.getItem();
        if (hand == null || hand.isEmpty() || hand.getType().isBlock()) {
            return;
        }
        Optional<AssetId> itemIdOpt = itemFactory.identify(hand);
        if (itemIdOpt.isEmpty()) {
            return;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        CustomBlockDefinition def = snapshot.findBlockByItem(itemIdOpt.get());
        if (def == null || event.getClickedBlock() == null) {
            return;
        }
        Block targetBlock = event.getClickedBlock().getRelative(event.getBlockFace());
        if (!targetBlock.isReplaceable() && !targetBlock.getType().isAir()) {
            return;
        }
        event.setCancelled(true);

        Player player = event.getPlayer();
        CustomBlockPlaceEvent customEvent = new CustomBlockPlaceEvent(player, targetBlock, def.id());
        Bukkit.getPluginManager().callEvent(customEvent);
        if (customEvent.isCancelled()) {
            return;
        }
        if (placeDefinition(targetBlock, def, snapshot) && player.getGameMode() != GameMode.CREATIVE) {
            hand.setAmount(hand.getAmount() - 1);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        String record = getRecord(block);
        if (record == null) {
            return;
        }
        AssetId blockId = parseBlockIdFromRecord(record);
        boolean defaultDrop = event.getPlayer().getGameMode() != GameMode.CREATIVE;
        if (blockId != null) {
            CustomBlockBreakEvent customEvent = new CustomBlockBreakEvent(event.getPlayer(), block, blockId, defaultDrop);
            Bukkit.getPluginManager().callEvent(customEvent);
            if (customEvent.isCancelled()) {
                event.setCancelled(true);
                return;
            }
            defaultDrop = customEvent.isDropItems();
        }
        event.setDropItems(false);
        clearBarrierHitState(block);
        removeCustomBlock(block, record, defaultDrop);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeftClickBarrierBlock(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.BARRIER) {
            return;
        }
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        String record = getRecord(block);
        if (record == null) {
            return;
        }
        AssetId blockId = parseBlockIdFromRecord(record);
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        CustomBlockDefinition def = (snapshot != null && blockId != null) ? snapshot.blocks().get(blockId.asString()) : null;
        double hardness = def == null ? 1.0 : def.hardness();
        int requiredHits = hardness <= 0.5 ? 1 : Math.max(1, (int) Math.ceil(hardness));

        String hitKey = blockHitKey(player.getUniqueId(), block);
        long now = System.currentTimeMillis();
        HitState prev = barrierHits.get(hitKey);
        int hits = (prev == null || (now - prev.lastHitMs()) > BARRIER_HIT_WINDOW_MS) ? 1 : prev.hits() + 1;

        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        if (hits < requiredHits) {
            barrierHits.put(hitKey, new HitState(hits, now));
            if (def != null && def.breakSound() != null && !def.breakSound().isBlank()) {
                block.getWorld().playSound(center, def.breakSound(), SoundCategory.BLOCKS, 0.4f, 1.2f);
            }
            return;
        }

        barrierHits.remove(hitKey);
        boolean dropItems = true;
        if (blockId != null) {
            CustomBlockBreakEvent customEvent = new CustomBlockBreakEvent(player, block, blockId, true);
            Bukkit.getPluginManager().callEvent(customEvent);
            if (customEvent.isCancelled()) {
                return;
            }
            dropItems = customEvent.isDropItems();
        }
        block.setType(Material.AIR, false);
        removeCustomBlock(block, record, dropItems);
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

    public Optional<AssetId> getCustomBlockId(Block block) {
        if (block == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(parseBlockIdFromRecord(getRecord(block)));
    }

    public boolean placeCustomBlock(Location loc, AssetId blockId) {
        if (loc == null || loc.getWorld() == null || blockId == null) {
            return false;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return false;
        }
        CustomBlockDefinition def = snapshot.blocks().get(blockId.asString());
        if (def == null) {
            return false;
        }
        return placeDefinition(loc.getBlock(), def, snapshot);
    }

    public boolean breakCustomBlock(Location loc, boolean drop) {
        if (loc == null || loc.getWorld() == null) {
            return false;
        }
        Block block = loc.getBlock();
        String record = getRecord(block);
        if (record == null) {
            return false;
        }
        AssetId blockId = parseBlockIdFromRecord(record);
        boolean shouldDrop = drop;
        if (blockId != null) {
            CustomBlockBreakEvent customEvent = new CustomBlockBreakEvent(null, block, blockId, drop);
            Bukkit.getPluginManager().callEvent(customEvent);
            if (customEvent.isCancelled()) {
                return false;
            }
            shouldDrop = customEvent.isDropItems();
        }
        block.setType(Material.AIR, false);
        clearBarrierHitState(block);
        removeCustomBlock(block, record, shouldDrop);
        return true;
    }

    private boolean placeDefinition(Block block, CustomBlockDefinition def, AssetRegistrySnapshot snapshot) {
        Material baseMat = Material.matchMaterial(def.baseBlock());
        if (baseMat == null || (!baseMat.isBlock() && baseMat != Material.AIR)) {
            baseMat = Material.BARRIER;
        }
        if (baseMat == Material.LIGHT || (def.lightLevel() > 0 && baseMat == Material.AIR)) {
            block.setType(Material.LIGHT, false);
            if (block.getBlockData() instanceof Light lightData) {
                lightData.setLevel(Math.clamp(def.lightLevel(), 0, 15));
                block.setBlockData(lightData, false);
            }
        } else {
            block.setType(baseMat, false);
        }

        ItemStack displayItem = itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1).orElse(null);
        if (displayItem == null) {
            return false;
        }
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
        return true;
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

    private static AssetId parseBlockIdFromRecord(String record) {
        if (record == null || record.isBlank()) {
            return null;
        }
        String raw = record.split("\\|", 2)[0];
        try {
            return AssetId.parse(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String blockHitKey(UUID playerId, Block block) {
        return playerId + "|" + block.getWorld().getUID() + "|" + block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private void clearBarrierHitState(Block block) {
        String suffix = "|" + block.getWorld().getUID() + "|" + block.getX() + "," + block.getY() + "," + block.getZ();
        barrierHits.keySet().removeIf(k -> k.endsWith(suffix));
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
