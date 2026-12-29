package dev.mythicassets.core.block;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.BlockToolSpec;
import dev.mythicassets.core.model.CustomBlockDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Pure Java (Bukkit-free) calculator for custom block tool matching, Fortune scaling,
 * Silk Touch override, and {@code drops[]} loot table evaluation.
 */
public final class BlockLootCalculator {

    public static final double DEFAULT_FORTUNE_BONUS_PER_LEVEL = 0.5;

    private static final Map<String, Integer> TIER_RANKS = Map.of(
        "WOOD", 1,
        "WOODEN", 1,
        "GOLD", 1,
        "GOLDEN", 1,
        "STONE", 2,
        "COPPER", 3,
        "IRON", 4,
        "DIAMOND", 5,
        "NETHERITE", 6
    );

    public record DropRoll(String itemRef, int amount) {
    }

    private BlockLootCalculator() {
    }

    public static boolean matchesTool(BlockToolSpec spec, String toolMaterialName) {
        if (spec == null) {
            return true;
        }
        String reqType = spec.type();
        String reqTier = spec.tier();
        if ("ANY".equals(reqType) && "ANY".equals(reqTier)) {
            return true;
        }
        if (toolMaterialName == null || toolMaterialName.isBlank() || "AIR".equalsIgnoreCase(toolMaterialName)) {
            return false;
        }
        String mat = toolMaterialName.trim().toUpperCase(Locale.ROOT);
        if (mat.startsWith("MINECRAFT:")) {
            mat = mat.substring("MINECRAFT:".length());
        }
        if ("AIR".equals(mat)) {
            return false;
        }

        String actualType = extractToolType(mat);
        if (!"ANY".equals(reqType) && !reqType.equals(actualType)) {
            return false;
        }

        if ("ANY".equals(reqTier)) {
            return true;
        }
        int reqRank = TIER_RANKS.getOrDefault(reqTier, 0);
        if (reqRank <= 0) {
            return false;
        }
        int underscore = mat.indexOf('_');
        String prefix = underscore > 0 ? mat.substring(0, underscore) : "";
        int actualRank = TIER_RANKS.getOrDefault(prefix, 0);
        return actualRank >= reqRank;
    }

    public static int applyFortune(int baseAmount, int fortuneLevel, double bonusPerLevel) {
        if (baseAmount <= 0 || fortuneLevel <= 0 || bonusPerLevel <= 0.0) {
            return baseAmount;
        }
        return Math.max(baseAmount, (int) Math.round(baseAmount * (1.0 + fortuneLevel * bonusPerLevel)));
    }

    public static List<DropRoll> computeDrops(
        CustomBlockDefinition def,
        int fortuneLevel,
        int silkTouchLevel,
        double fortuneBonusPerLevel,
        Random rng
    ) {
        if (def == null) {
            return List.of();
        }
        if (silkTouchLevel > 0) {
            return List.of(new DropRoll(def.itemId().asString(), 1));
        }
        Random random = rng == null ? new Random() : rng;
        if (!def.drops().isEmpty()) {
            List<DropRoll> out = new ArrayList<>();
            for (BlockDropSpec drop : def.drops()) {
                if (drop.silkTouch()) {
                    continue;
                }
                if (drop.chance() < 1.0 && random.nextDouble() > drop.chance()) {
                    continue;
                }
                int min = drop.minAmount();
                int max = drop.maxAmount();
                int base = max > min ? min + random.nextInt(max - min + 1) : min;
                int amount = drop.fortune() ? applyFortune(base, fortuneLevel, fortuneBonusPerLevel) : base;
                out.add(new DropRoll(drop.item(), amount));
            }
            return out;
        }

        AssetId dropId = def.customDrop() != null ? def.customDrop() : (def.dropSelf() ? def.itemId() : null);
        if (dropId == null) {
            return List.of();
        }
        int amount = (def.customDrop() != null && fortuneLevel > 0)
            ? applyFortune(1, fortuneLevel, fortuneBonusPerLevel)
            : 1;
        return List.of(new DropRoll(dropId.asString(), amount));
    }

    private static String extractToolType(String mat) {
        if ("SHEARS".equals(mat)) {
            return "SHEARS";
        }
        if (mat.endsWith("_PICKAXE")) {
            return "PICKAXE";
        }
        if (mat.endsWith("_AXE")) {
            return "AXE";
        }
        if (mat.endsWith("_SHOVEL")) {
            return "SHOVEL";
        }
        if (mat.endsWith("_HOE")) {
            return "HOE";
        }
        if (mat.endsWith("_SWORD")) {
            return "SWORD";
        }
        return mat;
    }
}
