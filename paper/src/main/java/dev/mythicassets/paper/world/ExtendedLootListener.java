package dev.mythicassets.paper.world;

import dev.mythicassets.core.block.BlockLootCalculator;
import dev.mythicassets.core.block.ExtendedLootEvaluator;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.LootTableDefinition;
import dev.mythicassets.paper.hook.MythicMobsHook;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * Evaluates extended loot tables for vanilla blocks, mobs (vanilla & MythicMobs), and fishing.
 */
public final class ExtendedLootListener implements Listener {

    private final PaperItemFactory itemFactory;
    private final CustomBlockManager customBlockManager;
    private final MythicMobsHook mythicMobsHook;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final NamespacedKey fromSpawnerKey;
    private volatile double fortuneBonusPerLevel = BlockLootCalculator.DEFAULT_FORTUNE_BONUS_PER_LEVEL;

    public ExtendedLootListener(
        Plugin plugin,
        PaperItemFactory itemFactory,
        CustomBlockManager customBlockManager,
        MythicMobsHook mythicMobsHook,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.itemFactory = itemFactory;
        this.customBlockManager = customBlockManager;
        this.mythicMobsHook = mythicMobsHook == null ? new MythicMobsHook(() -> false) : mythicMobsHook;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
        this.fromSpawnerKey = new NamespacedKey(plugin, "from_spawner");
    }

    public void setFortuneBonusPerLevel(double fortuneBonusPerLevel) {
        this.fortuneBonusPerLevel = Math.max(0.0, fortuneBonusPerLevel);
    }

    public NamespacedKey getFromSpawnerKey() {
        return fromSpawnerKey;
    }

    @EventHandler(ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (event.getSpawnReason() == CreatureSpawnEvent.SpawnReason.SPAWNER) {
            event.getEntity().getPersistentDataContainer().set(fromSpawnerKey, PersistentDataType.BYTE, (byte) 1);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player == null || player.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.loots().isEmpty()) {
            return;
        }
        Block block = event.getBlock();
        if (customBlockManager != null && customBlockManager.getCustomBlockId(block).isPresent()) {
            return;
        }
        String worldName = block.getWorld() != null ? block.getWorld().getName() : "";
        String biomeName = safeBiomeName(block.getLocation());
        List<BlockLootCalculator.DropRoll> rolls = ExtendedLootEvaluator.evaluate(
            snapshot.loots().values(),
            LootTableDefinition.TargetType.BLOCK,
            block.getType().name(),
            null,
            worldName,
            biomeName,
            false,
            0,
            fortuneBonusPerLevel,
            ThreadLocalRandom.current()
        );
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        for (BlockLootCalculator.DropRoll roll : rolls) {
            resolveStack(snapshot, roll.itemRef(), roll.amount())
                .ifPresent(stack -> block.getWorld().dropItemNaturally(center, stack));
        }
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.loots().isEmpty()) {
            return;
        }
        Entity entity = event.getEntity();
        boolean fromSpawner = entity.getPersistentDataContainer().has(fromSpawnerKey, PersistentDataType.BYTE);
        String mythicId = mythicMobsHook.getMythicMobId(entity).orElse(null);
        String worldName = entity.getWorld() != null ? entity.getWorld().getName() : "";
        String biomeName = safeBiomeName(entity.getLocation());
        String typeName = entity.getType() != null ? entity.getType().name() : "";

        List<BlockLootCalculator.DropRoll> rolls = ExtendedLootEvaluator.evaluate(
            snapshot.loots().values(),
            LootTableDefinition.TargetType.MOB,
            typeName,
            mythicId,
            worldName,
            biomeName,
            fromSpawner,
            0,
            fortuneBonusPerLevel,
            ThreadLocalRandom.current()
        );
        for (BlockLootCalculator.DropRoll roll : rolls) {
            resolveStack(snapshot, roll.itemRef(), roll.amount())
                .ifPresent(stack -> event.getDrops().add(stack));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) {
            return;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.loots().isEmpty()) {
            return;
        }
        Location loc = event.getHook() != null ? event.getHook().getLocation() : event.getPlayer().getLocation();
        String worldName = loc.getWorld() != null ? loc.getWorld().getName() : "";
        String biomeName = safeBiomeName(loc);
        List<BlockLootCalculator.DropRoll> rolls = ExtendedLootEvaluator.evaluate(
            snapshot.loots().values(),
            LootTableDefinition.TargetType.FISHING,
            "ANY",
            null,
            worldName,
            biomeName,
            false,
            0,
            fortuneBonusPerLevel,
            ThreadLocalRandom.current()
        );
        for (BlockLootCalculator.DropRoll roll : rolls) {
            resolveStack(snapshot, roll.itemRef(), roll.amount())
                .ifPresent(stack -> loc.getWorld().dropItemNaturally(event.getPlayer().getLocation(), stack));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLootGenerate(LootGenerateEvent event) {
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.loots().isEmpty() || event.getLootTable() == null) {
            return;
        }
        String tableKey = event.getLootTable().getKey().toString();
        Location loc = event.getLootContext() != null ? event.getLootContext().getLocation() : null;
        String worldName = (loc != null && loc.getWorld() != null)
            ? loc.getWorld().getName()
            : (event.getWorld() != null ? event.getWorld().getName() : "");
        String biomeName = safeBiomeName(loc);
        List<BlockLootCalculator.DropRoll> rolls = ExtendedLootEvaluator.evaluate(
            snapshot.loots().values(),
            LootTableDefinition.TargetType.CHEST,
            tableKey,
            null,
            worldName,
            biomeName,
            false,
            0,
            fortuneBonusPerLevel,
            ThreadLocalRandom.current()
        );
        if (rolls.isEmpty()) {
            return;
        }
        List<ItemStack> loot = event.getLoot();
        for (BlockLootCalculator.DropRoll roll : rolls) {
            resolveStack(snapshot, roll.itemRef(), roll.amount()).ifPresent(loot::add);
        }
    }

    private Optional<ItemStack> resolveStack(AssetRegistrySnapshot snapshot, String itemRef, int amount) {
        if (itemRef == null || itemRef.isBlank() || amount <= 0) {
            return Optional.empty();
        }
        String trimmed = itemRef.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("mythicmobs:")) {
            return mythicMobsHook.resolveMythicItem(trimmed.substring("mythicmobs:".length()))
                .map(s -> {
                    s.setAmount(amount);
                    return s;
                });
        }
        if (trimmed.contains(":") && !lower.startsWith("minecraft:")) {
            try {
                return itemFactory.createItem(snapshot, emojiSupplier.get(), AssetId.parse(lower), amount);
            } catch (IllegalArgumentException ignored) {
                return Optional.empty();
            }
        }
        String vanilla = lower.startsWith("minecraft:") ? lower.substring("minecraft:".length()) : lower;
        Material mat = Material.matchMaterial(vanilla.toUpperCase(Locale.ROOT));
        return (mat != null && mat.isItem()) ? Optional.of(new ItemStack(mat, amount)) : Optional.empty();
    }

    private static String safeBiomeName(Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return "";
        }
        try {
            return loc.getBlock().getBiome().getKey().getKey();
        } catch (Throwable ignored) {
            return "";
        }
    }
}
