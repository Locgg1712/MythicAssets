package dev.mythicassets.paper.world;

import dev.mythicassets.core.block.BlockLootCalculator;
import dev.mythicassets.core.block.WorldRuleMatcher;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BlockToolSpec;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.paper.api.event.CustomBlockBreakEvent;
import dev.mythicassets.paper.api.event.CustomBlockPlaceEvent;
import dev.mythicassets.paper.hook.BukkitFakeEventHook;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.item.TextFormatter;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Light;
import org.bukkit.enchantments.Enchantment;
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
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import java.util.function.ToIntBiFunction;

/**
 * Display-backed custom block manager persisting block records inside chunk PDC
 * so placed blocks survive restarts without external databases. Supports non-block
 * item placement, Survival {@code BARRIER} breaking by hardness, light levels,
 * Creative no-drop breaks, region protection checks, and cancellable API events.
 */
public final class CustomBlockManager implements Listener {

    public static final String DEFAULT_WRONG_TOOL_MESSAGE = "&cBạn cần dùng đúng công cụ để phá khối này.";
    private static final long BARRIER_HIT_WINDOW_MS = 3_000L;

    private record HitState(int hits, long lastHitMs) {
    }

    private final Plugin plugin;
    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final ProtectionService protectionService;
    private final Map<String, HitState> barrierHits = new ConcurrentHashMap<>();
    private volatile boolean cancelBreakWrongToolDefault = true;
    private volatile String wrongToolMessage = DEFAULT_WRONG_TOOL_MESSAGE;
    private volatile double fortuneBonusPerLevel = BlockLootCalculator.DEFAULT_FORTUNE_BONUS_PER_LEVEL;
    private volatile int maxDisplaysPerChunk = 0;
    private volatile ToIntBiFunction<ItemStack, String> enchantLevelReader = CustomBlockManager::readEnchantLevel;

    public CustomBlockManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this(plugin, itemFactory, snapshotSupplier, emojiSupplier, ProtectionService.allowAll());
    }

    public CustomBlockManager(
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
    }

    public void reloadConfig(boolean cancelBreakWrongToolDefault, String wrongToolMessage, double fortuneBonusPerLevel) {
        this.cancelBreakWrongToolDefault = cancelBreakWrongToolDefault;
        this.wrongToolMessage = (wrongToolMessage == null || wrongToolMessage.isBlank())
            ? DEFAULT_WRONG_TOOL_MESSAGE
            : wrongToolMessage;
        this.fortuneBonusPerLevel = Math.max(0.0, fortuneBonusPerLevel);
    }

    public void setMaxDisplaysPerChunk(int maxDisplaysPerChunk) {
        this.maxDisplaysPerChunk = Math.max(0, maxDisplaysPerChunk);
    }

    public int getMaxDisplaysPerChunk() {
        return maxDisplaysPerChunk;
    }

    public void setEnchantLevelReader(ToIntBiFunction<ItemStack, String> enchantLevelReader) {
        this.enchantLevelReader = enchantLevelReader == null ? CustomBlockManager::readEnchantLevel : enchantLevelReader;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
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
        if (isChunkDisplayCapReached(block)) {
            event.setCancelled(true);
            return;
        }
        String worldName = block.getWorld() != null ? block.getWorld().getName()
            : (block.getLocation() != null && block.getLocation().getWorld() != null ? block.getLocation().getWorld().getName() : "");
        if (!WorldRuleMatcher.isAllowed(worldName, def.enabledWorlds(), def.disabledWorlds())) {
            event.setCancelled(true);
            return;
        }
        if (!protectionService.canPlaceOrNotify(event.getPlayer(), block.getLocation(), def)) {
            event.setCancelled(true);
            return;
        }
        CustomBlockPlaceEvent customEvent = new CustomBlockPlaceEvent(event.getPlayer(), block, def.id());
        Bukkit.getPluginManager().callEvent(customEvent);
        if (customEvent.isCancelled()) {
            event.setCancelled(true);
            return;
        }
        float yaw = def.directional() ? cardinalYaw(event.getPlayer()) : 0f;
        placeDefinition(block, def, snapshot, yaw);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractPlace(PlayerInteractEvent event) {
        if (BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked != null && tryToggleBlock(event.getPlayer(), clicked)) {
            event.setCancelled(true);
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
        if (def == null || clicked == null) {
            return;
        }
        Block targetBlock = clicked.getRelative(event.getBlockFace());
        if (!targetBlock.isReplaceable() && !targetBlock.getType().isAir()) {
            return;
        }
        event.setCancelled(true);

        Player player = event.getPlayer();
        if (isChunkDisplayCapReached(targetBlock)) {
            return;
        }
        if (!WorldRuleMatcher.isAllowed(targetBlock.getWorld().getName(), def.enabledWorlds(), def.disabledWorlds())) {
            return;
        }
        if (!protectionService.canPlaceOrNotify(player, targetBlock.getLocation(), def)) {
            return;
        }
        CustomBlockPlaceEvent customEvent = new CustomBlockPlaceEvent(player, targetBlock, def.id());
        Bukkit.getPluginManager().callEvent(customEvent);
        if (customEvent.isCancelled()) {
            return;
        }
        float yaw = def.directional() ? cardinalYaw(player) : 0f;
        if (placeDefinition(targetBlock, def, snapshot, yaw) && player.getGameMode() != GameMode.CREATIVE) {
            hand.setAmount(hand.getAmount() - 1);
        }
    }

    private boolean tryToggleBlock(Player player, Block block) {
        String record = getRecord(block);
        if (record == null) {
            return false;
        }
        AssetId blockId = parseBlockIdFromRecord(record);
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || blockId == null) {
            return false;
        }
        CustomBlockDefinition current = snapshot.blocks().get(blockId.asString());
        if (current == null || current.toggleBlockId() == null) {
            return false;
        }
        CustomBlockDefinition target = snapshot.blocks().get(current.toggleBlockId().asString());
        if (target == null) {
            return false;
        }
        if (!protectionService.canInteractOrNotify(player, block.getLocation(), current)) {
            return true;
        }
        float yaw = 0f;
        String[] parts = record.split("\\|", 2);
        if (parts.length == 2) {
            try {
                Entity display = Bukkit.getEntity(UUID.fromString(parts[1]));
                if (display != null) {
                    yaw = display.getLocation().getYaw();
                    display.remove();
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        deleteRecord(block);
        placeDefinition(block, target, snapshot, yaw);
        return true;
    }

    private static float cardinalYaw(Player player) {
        if (player == null || player.getLocation() == null) {
            return 0f;
        }
        return Math.round((player.getLocation().getYaw() + 180f) / 90f) * 90f;
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
        Block block = event.getBlock();
        String record = getRecord(block);
        if (record == null) {
            return;
        }
        AssetId blockId = parseBlockIdFromRecord(record);
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        CustomBlockDefinition def = (snapshot != null && blockId != null) ? snapshot.blocks().get(blockId.asString()) : null;
        if (!protectionService.canBreakOrNotify(event.getPlayer(), block.getLocation(), def)) {
            event.setCancelled(true);
            return;
        }
        boolean isCreative = event.getPlayer().getGameMode() == GameMode.CREATIVE;
        boolean defaultDrop = !isCreative;
        ItemStack tool = event.getPlayer().getInventory() != null
            ? event.getPlayer().getInventory().getItemInMainHand()
            : null;
        if (!isCreative && def != null && def.tool() != null
            && !BlockLootCalculator.matchesTool(def.tool(), toolMaterialName(tool))) {
            boolean shouldCancel = def.tool().cancelBreakWrongTool() != null
                ? def.tool().cancelBreakWrongTool()
                : cancelBreakWrongToolDefault;
            if (shouldCancel) {
                event.setCancelled(true);
                event.getPlayer().sendMessage(TextFormatter.format(wrongToolMessage, emojiSupplier.get()));
                return;
            }
            defaultDrop = false;
        }
        int fortuneLevel = isCreative ? 0 : enchantLevelReader.applyAsInt(tool, "fortune");
        int silkTouchLevel = isCreative ? 0 : enchantLevelReader.applyAsInt(tool, "silk_touch");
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
        removeCustomBlock(block, record, defaultDrop, fortuneLevel, silkTouchLevel);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeftClickBarrierBlock(PlayerInteractEvent event) {
        if (BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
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
        if (!protectionService.canBreakOrNotify(player, block.getLocation(), def)) {
            return;
        }
        ItemStack tool = player.getInventory() != null ? player.getInventory().getItemInMainHand() : null;
        boolean toolMatches = def == null || def.tool() == null
            || BlockLootCalculator.matchesTool(def.tool(), toolMaterialName(tool));
        if (!toolMatches) {
            boolean shouldCancel = def.tool().cancelBreakWrongTool() != null
                ? def.tool().cancelBreakWrongTool()
                : cancelBreakWrongToolDefault;
            if (shouldCancel) {
                player.sendMessage(TextFormatter.format(wrongToolMessage, emojiSupplier.get()));
                return;
            }
        }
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
        boolean dropItems = toolMatches;
        int fortuneLevel = toolMatches ? enchantLevelReader.applyAsInt(tool, "fortune") : 0;
        int silkTouchLevel = toolMatches ? enchantLevelReader.applyAsInt(tool, "silk_touch") : 0;
        if (blockId != null) {
            CustomBlockBreakEvent customEvent = new CustomBlockBreakEvent(player, block, blockId, dropItems);
            Bukkit.getPluginManager().callEvent(customEvent);
            if (customEvent.isCancelled()) {
                return;
            }
            dropItems = customEvent.isDropItems();
        }
        block.setType(Material.AIR, false);
        removeCustomBlock(block, record, dropItems, fortuneLevel, silkTouchLevel);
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

    public int countCustomBlocksInChunk(Chunk chunk) {
        if (chunk == null || chunk.getPersistentDataContainer() == null) {
            return 0;
        }
        int count = 0;
        for (NamespacedKey key : chunk.getPersistentDataContainer().getKeys()) {
            if (key != null && key.getKey() != null && key.getKey().startsWith("blk_")) {
                count++;
            }
        }
        return count;
    }

    private boolean isChunkDisplayCapReached(Block block) {
        if (maxDisplaysPerChunk <= 0 || block == null) {
            return false;
        }
        if (getRecord(block) != null) {
            return false;
        }
        return countCustomBlocksInChunk(block.getChunk()) >= maxDisplaysPerChunk;
    }

    public boolean canPlaceCustomBlock(Location loc, AssetId blockId) {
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
        if (isChunkDisplayCapReached(loc.getBlock())) {
            return false;
        }
        return itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1).isPresent();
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
        if (isChunkDisplayCapReached(loc.getBlock())) {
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
        return placeDefinition(block, def, snapshot, 0f);
    }

    private boolean placeDefinition(Block block, CustomBlockDefinition def, AssetRegistrySnapshot snapshot, float yaw) {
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
        center.setYaw(yaw);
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
        removeCustomBlock(block, record, drop, 0, 0);
    }

    private void removeCustomBlock(Block block, String record, boolean drop, int fortuneLevel, int silkTouchLevel) {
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
            List<BlockLootCalculator.DropRoll> rolls = BlockLootCalculator.computeDrops(
                def, fortuneLevel, silkTouchLevel, fortuneBonusPerLevel, ThreadLocalRandom.current()
            );
            for (BlockLootCalculator.DropRoll roll : rolls) {
                resolveDropStack(snapshot, roll.itemRef(), roll.amount())
                    .ifPresent(stack -> block.getWorld().dropItemNaturally(center, stack));
            }
        }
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
                return itemFactory.createItem(snapshot, emojiSupplier.get(), id, amount);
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

    private static String toolMaterialName(ItemStack tool) {
        if (tool == null || tool.getType() == null) {
            return "AIR";
        }
        return tool.getType().name();
    }

    /**
     * Reads an enchantment level by vanilla key without touching static {@link Enchantment}
     * constants (which trigger Paper 1.21.4 Registry bootstrap during headless tests).
     */
    private static int readEnchantLevel(ItemStack tool, String vanillaKey) {
        if (tool == null) {
            return 0;
        }
        try {
            Map<Enchantment, Integer> enchants = tool.getEnchantments();
            if (enchants != null && !enchants.isEmpty()) {
                int level = findEnchantLevel(enchants, vanillaKey);
                if (level > 0) {
                    return level;
                }
            }
            ItemMeta meta = tool.getItemMeta();
            if (meta != null && meta.getEnchants() != null) {
                return findEnchantLevel(meta.getEnchants(), vanillaKey);
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static int findEnchantLevel(Map<Enchantment, Integer> enchants, String vanillaKey) {
        for (Map.Entry<Enchantment, Integer> entry : enchants.entrySet()) {
            Enchantment ench = entry.getKey();
            Integer level = entry.getValue();
            if (ench == null || level == null || level <= 0) {
                continue;
            }
            NamespacedKey key = ench.getKey();
            if (key != null && vanillaKey.equalsIgnoreCase(key.getKey())) {
                return level;
            }
        }
        return 0;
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
