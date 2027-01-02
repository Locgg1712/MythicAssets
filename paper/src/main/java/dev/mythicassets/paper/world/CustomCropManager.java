package dev.mythicassets.paper.world;

import dev.mythicassets.core.block.BlockLootCalculator;
import dev.mythicassets.core.crop.CropGrowthEngine;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CropDefinition;
import dev.mythicassets.paper.hook.BukkitFakeEventHook;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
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

import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * Chunk-PDC-backed custom crop manager supporting multi-stage {@link ItemDisplay} visuals,
 * soil/light/world validation, region protection checks, bone meal, budgeted growth ticks,
 * harvest/replant cycles, and piston/explosion cleanup.
 */
public final class CustomCropManager implements Listener {

    public record CropState(AssetId cropId, int stage, UUID displayUuid) {
    }

    private final Plugin plugin;
    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final ProtectionService protectionService;
    private final NamespacedKey chunkDataKey;

    private volatile boolean enabled = true;
    private volatile int maxChecksPerTick = 64;
    private volatile double fortuneBonusPerLevel = BlockLootCalculator.DEFAULT_FORTUNE_BONUS_PER_LEVEL;

    public CustomCropManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier,
        ProtectionService protectionService
    ) {
        this.plugin = plugin;
        this.itemFactory = itemFactory;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
        this.protectionService = protectionService == null ? ProtectionService.allowAll() : protectionService;
        String rawName = plugin == null || plugin.getName() == null || plugin.getName().isBlank()
            ? "mythicassets"
            : plugin.getName().trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
        this.chunkDataKey = new NamespacedKey(rawName, "ma_crops");
    }

    public void reloadConfig(boolean enabled, int maxChecksPerTick, double fortuneBonusPerLevel) {
        this.enabled = enabled;
        this.maxChecksPerTick = Math.max(1, maxChecksPerTick);
        this.fortuneBonusPerLevel = Math.max(0.0, fortuneBonusPerLevel);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getMaxChecksPerTick() {
        return maxChecksPerTick;
    }

    public Optional<CropState> getCropState(Block block) {
        if (block == null || block.getChunk() == null) {
            return Optional.empty();
        }
        Map<String, CropState> entries = readChunkEntries(block.getChunk());
        return Optional.ofNullable(entries.get(posKey(block.getX(), block.getY(), block.getZ())));
    }

    public Optional<AssetId> getCropAt(Block block) {
        return getCropState(block).map(CropState::cropId);
    }

    public boolean plantCrop(Location location, AssetId cropId) {
        if (!enabled || location == null || location.getWorld() == null || cropId == null) {
            return false;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return false;
        }
        CropDefinition def = snapshot.crops().get(cropId.asString());
        if (def == null || def.stages().isEmpty()) {
            return false;
        }
        Block block = location.getBlock();
        if (getCropState(block).isPresent()) {
            return false;
        }
        block.setType(Material.BARRIER, false);
        UUID displayId = spawnOrUpdateStageDisplay(block, def, 0, null, snapshot);
        Map<String, CropState> entries = readChunkEntries(block.getChunk());
        entries.put(posKey(block.getX(), block.getY(), block.getZ()), new CropState(def.id(), 0, displayId));
        writeChunkEntries(block.getChunk(), entries);
        return true;
    }

    public boolean applyBoneMeal(Block block, Player player, ItemStack handItem) {
        if (!enabled || block == null) {
            return false;
        }
        Optional<CropState> stateOpt = getCropState(block);
        if (stateOpt.isEmpty()) {
            return false;
        }
        CropState state = stateOpt.get();
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return false;
        }
        CropDefinition def = snapshot.crops().get(state.cropId().asString());
        if (def == null) {
            return false;
        }
        if (player != null && !protectionService.canInteractOrNotify(player, block.getLocation())) {
            return false;
        }
        CropGrowthEngine.BoneMealOutcome outcome = CropGrowthEngine.evaluateBoneMeal(
            def, state.stage(), ThreadLocalRandom.current().nextDouble()
        );
        if (!outcome.applied()) {
            return false;
        }
        updateStage(block, def, state, outcome.newStage(), snapshot);
        if (player != null && player.getGameMode() != GameMode.CREATIVE && handItem != null && !handItem.isEmpty()) {
            handItem.setAmount(handItem.getAmount() - 1);
        }
        return true;
    }

    public boolean harvestCrop(Location location, Player player, ItemStack tool, boolean drop, boolean forceRemove) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        Block block = location.getBlock();
        Optional<CropState> stateOpt = getCropState(block);
        if (stateOpt.isEmpty()) {
            return false;
        }
        CropState state = stateOpt.get();
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        CropDefinition def = snapshot == null ? null : snapshot.crops().get(state.cropId().asString());
        if (def == null) {
            removeCropRecordAndDisplay(block, state);
            return true;
        }

        int fortune = tool == null ? 0 : readFortuneLevel(tool);
        CropGrowthEngine.HarvestOutcome outcome = CropGrowthEngine.evaluateHarvest(
            def, state.stage(), fortune, fortuneBonusPerLevel, ThreadLocalRandom.current()
        );
        if (drop) {
            Location center = block.getLocation().add(0.5, 0.5, 0.5);
            for (BlockLootCalculator.DropRoll roll : outcome.drops()) {
                resolveDropStack(snapshot, roll.itemRef(), roll.amount())
                    .ifPresent(stack -> block.getWorld().dropItemNaturally(center, stack));
            }
        }
        if (!forceRemove && outcome.nextStageAfterHarvest() >= 0) {
            updateStage(block, def, state, outcome.nextStageAfterHarvest(), snapshot);
        } else {
            removeCropRecordAndDisplay(block, state);
        }
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (!enabled || BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack hand = event.getItem();

        Optional<CropState> existingOpt = getCropState(clicked);
        if (existingOpt.isPresent()) {
            if (hand != null && hand.getType() == Material.BONE_MEAL) {
                if (applyBoneMeal(clicked, player, hand)) {
                    event.setCancelled(true);
                }
                return;
            }
            CropState state = existingOpt.get();
            AssetRegistrySnapshot snapshot = snapshotSupplier.get();
            CropDefinition def = snapshot == null ? null : snapshot.crops().get(state.cropId().asString());
            if (def != null && def.harvestReplants() && state.stage() >= def.matureStageIndex()) {
                if (!protectionService.canBreakOrNotify(player, clicked.getLocation())) {
                    event.setCancelled(true);
                    return;
                }
                event.setCancelled(true);
                harvestCrop(clicked.getLocation(), player, hand, true, false);
            }
            return;
        }

        if (hand == null || hand.isEmpty()) {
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
        CropDefinition def = snapshot.findCropBySeed(itemIdOpt.get());
        if (def == null) {
            return;
        }
        if (event.getBlockFace() != BlockFace.UP) {
            return;
        }
        Block target = clicked.getRelative(BlockFace.UP);
        Material targetType = target.getType();
        if (targetType != Material.AIR && targetType != Material.CAVE_AIR && targetType != Material.VOID_AIR
            && !target.isReplaceable()) {
            return;
        }
        String worldName = target.getWorld() == null ? "" : target.getWorld().getName();
        String soilMat = clicked.getType() == null ? "" : clicked.getType().name();
        int light = target.getLightLevel();
        if (!CropGrowthEngine.canPlant(def, worldName, soilMat, light)) {
            return;
        }
        if (!protectionService.canPlaceOrNotify(player, target.getLocation())) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(true);
        if (plantCrop(target.getLocation(), def.id()) && player.getGameMode() != GameMode.CREATIVE) {
            hand.setAmount(hand.getAmount() - 1);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
        Block block = event.getBlock();
        Player player = event.getPlayer();
        if (getCropState(block).isPresent()) {
            if (!protectionService.canBreakOrNotify(player, block.getLocation())) {
                event.setCancelled(true);
                return;
            }
            event.setDropItems(false);
            boolean drop = player.getGameMode() != GameMode.CREATIVE;
            harvestCrop(block.getLocation(), player, player.getInventory().getItemInMainHand(), drop, true);
            return;
        }
        Block above = block.getRelative(BlockFace.UP);
        if (getCropState(above).isPresent()) {
            if (!protectionService.canBreakOrNotify(player, above.getLocation())) {
                event.setCancelled(true);
                return;
            }
            boolean drop = player.getGameMode() != GameMode.CREATIVE;
            harvestCrop(above.getLocation(), player, null, drop, true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (hasAnyCrop(event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (hasAnyCrop(event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        stripExplodedCrops(event.blockList());
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        stripExplodedCrops(event.blockList());
    }

    public int tickLoadedChunks(Collection<World> worlds) {
        return tickLoadedChunks(worlds, () -> ThreadLocalRandom.current().nextDouble());
    }

    public int tickLoadedChunks(Collection<World> worlds, DoubleSupplier rollSupplier) {
        if (!enabled || worlds == null || worlds.isEmpty()) {
            return 0;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.crops().isEmpty()) {
            return 0;
        }
        int checked = 0;
        int grown = 0;
        int budget = maxChecksPerTick;
        for (World world : worlds) {
            if (world == null || checked >= budget) {
                break;
            }
            Chunk[] chunks = world.getLoadedChunks();
            if (chunks == null) {
                continue;
            }
            for (Chunk chunk : chunks) {
                if (chunk == null || checked >= budget) {
                    break;
                }
                Map<String, CropState> entries = readChunkEntries(chunk);
                if (entries.isEmpty()) {
                    continue;
                }
                boolean dirty = false;
                for (Map.Entry<String, CropState> e : entries.entrySet()) {
                    if (checked >= budget) {
                        break;
                    }
                    checked++;
                    CropState state = e.getValue();
                    CropDefinition def = snapshot.crops().get(state.cropId().asString());
                    if (def == null) {
                        continue;
                    }
                    int[] coords = parsePosKey(e.getKey());
                    if (coords == null) {
                        continue;
                    }
                    Block block = world.getBlockAt(coords[0], coords[1], coords[2]);
                    Block soil = block.getRelative(BlockFace.DOWN);
                    String soilMat = soil.getType() == null ? "" : soil.getType().name();
                    int nextStage = CropGrowthEngine.evaluateTickGrowth(
                        def, state.stage(), block.getLightLevel(), soilMat, rollSupplier.getAsDouble()
                    );
                    if (nextStage != state.stage()) {
                        UUID displayId = spawnOrUpdateStageDisplay(block, def, nextStage, state.displayUuid(), snapshot);
                        e.setValue(new CropState(state.cropId(), nextStage, displayId));
                        dirty = true;
                        grown++;
                    }
                }
                if (dirty) {
                    writeChunkEntries(chunk, entries);
                }
            }
        }
        return grown;
    }

    private boolean hasAnyCrop(List<Block> blocks) {
        if (blocks == null) {
            return false;
        }
        for (Block b : blocks) {
            if (getCropState(b).isPresent() || getCropState(b.getRelative(BlockFace.UP)).isPresent()) {
                return true;
            }
        }
        return false;
    }

    private void stripExplodedCrops(List<Block> blocks) {
        if (blocks == null) {
            return;
        }
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block b = it.next();
            if (getCropState(b).isPresent()) {
                harvestCrop(b.getLocation(), null, null, true, true);
                it.remove();
            } else {
                Block above = b.getRelative(BlockFace.UP);
                if (getCropState(above).isPresent()) {
                    harvestCrop(above.getLocation(), null, null, true, true);
                }
            }
        }
    }

    private void updateStage(Block block, CropDefinition def, CropState state, int newStage, AssetRegistrySnapshot snapshot) {
        UUID displayId = spawnOrUpdateStageDisplay(block, def, newStage, state.displayUuid(), snapshot);
        Map<String, CropState> entries = readChunkEntries(block.getChunk());
        entries.put(posKey(block.getX(), block.getY(), block.getZ()), new CropState(def.id(), newStage, displayId));
        writeChunkEntries(block.getChunk(), entries);
    }

    private void removeCropRecordAndDisplay(Block block, CropState state) {
        if (state.displayUuid() != null) {
            Entity existing = Bukkit.getEntity(state.displayUuid());
            if (existing != null) {
                existing.remove();
            }
        }
        Map<String, CropState> entries = readChunkEntries(block.getChunk());
        entries.remove(posKey(block.getX(), block.getY(), block.getZ()));
        writeChunkEntries(block.getChunk(), entries);
        block.setType(Material.AIR, false);
    }

    private UUID spawnOrUpdateStageDisplay(
        Block block,
        CropDefinition def,
        int stageIndex,
        UUID existingDisplayId,
        AssetRegistrySnapshot snapshot
    ) {
        int clamped = Math.max(0, Math.min(def.stages().size() - 1, stageIndex));
        CropDefinition.CropStageSpec spec = def.stages().get(clamped);
        ItemStack displayItem = itemFactory.createItem(snapshot, emojiSupplier.get(), spec.displayItemId(), 1)
            .orElseGet(() -> new ItemStack(Material.WHEAT));
        float scale = (float) spec.scale();
        Transformation transform = new Transformation(
            new Vector3f(0f, 0f, 0f),
            new AxisAngle4f(),
            new Vector3f(scale, scale, scale),
            new AxisAngle4f()
        );
        if (existingDisplayId != null) {
            Entity ent = Bukkit.getEntity(existingDisplayId);
            if (ent instanceof ItemDisplay existing) {
                existing.setItemStack(displayItem);
                existing.setTransformation(transform);
                return existing.getUniqueId();
            }
        }
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        ItemDisplay spawned = block.getWorld().spawn(center, ItemDisplay.class, entity -> {
            entity.setItemStack(displayItem);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setTransformation(transform);
            entity.setPersistent(true);
        });
        return spawned == null ? existingDisplayId : spawned.getUniqueId();
    }

    private Optional<ItemStack> resolveDropStack(AssetRegistrySnapshot snapshot, String itemRef, int amount) {
        if (itemRef == null || itemRef.isBlank() || amount <= 0) {
            return Optional.empty();
        }
        String trimmed = itemRef.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (trimmed.contains(":") && !lower.startsWith("minecraft:")) {
            try {
                AssetId id = AssetId.parse(lower);
                return snapshot == null
                    ? Optional.empty()
                    : itemFactory.createItem(snapshot, emojiSupplier.get(), id, amount);
            } catch (IllegalArgumentException ignored) {
                return Optional.empty();
            }
        }
        String vanilla = lower.startsWith("minecraft:") ? lower.substring("minecraft:".length()) : lower;
        Material mat = Material.matchMaterial(vanilla.toUpperCase(Locale.ROOT));
        if (mat != null && mat.isItem()) {
            return Optional.of(new ItemStack(mat, amount));
        }
        return Optional.empty();
    }

    private static int readFortuneLevel(ItemStack tool) {
        if (tool == null || tool.isEmpty()) {
            return 0;
        }
        try {
            var meta = tool.getItemMeta();
            if (meta != null && meta.hasEnchants()) {
                for (var entry : meta.getEnchants().entrySet()) {
                    if (entry.getKey() != null && entry.getKey().getKey() != null
                        && "fortune".equalsIgnoreCase(entry.getKey().getKey().getKey())) {
                        return entry.getValue() == null ? 0 : Math.max(0, entry.getValue());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private Map<String, CropState> readChunkEntries(Chunk chunk) {
        Map<String, CropState> out = new LinkedHashMap<>();
        PersistentDataContainer pdc = chunk.getPersistentDataContainer();
        String raw = pdc.get(chunkDataKey, PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String token : raw.split(";")) {
            int eq = token.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = token.substring(0, eq).trim();
            String[] parts = token.substring(eq + 1).split("\\|", 3);
            if (parts.length < 2) {
                continue;
            }
            try {
                AssetId id = AssetId.parse(parts[0]);
                int stage = Integer.parseInt(parts[1]);
                UUID uuid = (parts.length >= 3 && !parts[2].isBlank() && !"null".equals(parts[2]))
                    ? UUID.fromString(parts[2])
                    : null;
                out.put(key, new CropState(id, stage, uuid));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return out;
    }

    private void writeChunkEntries(Chunk chunk, Map<String, CropState> entries) {
        PersistentDataContainer pdc = chunk.getPersistentDataContainer();
        if (entries.isEmpty()) {
            pdc.remove(chunkDataKey);
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, CropState> e : entries.entrySet()) {
            if (!sb.isEmpty()) {
                sb.append(';');
            }
            CropState s = e.getValue();
            sb.append(e.getKey()).append('=')
                .append(s.cropId().asString()).append('|')
                .append(s.stage()).append('|')
                .append(s.displayUuid() == null ? "null" : s.displayUuid());
        }
        pdc.set(chunkDataKey, PersistentDataType.STRING, sb.toString());
    }

    private static String posKey(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    private static int[] parsePosKey(String key) {
        String[] p = key.split(",");
        if (p.length != 3) {
            return null;
        }
        try {
            return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
