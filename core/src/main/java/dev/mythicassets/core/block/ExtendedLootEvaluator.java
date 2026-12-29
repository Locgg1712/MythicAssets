package dev.mythicassets.core.block;

import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.LootTableDefinition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Pure Java evaluator for extended vanilla block, mob, and fishing loot tables.
 */
public final class ExtendedLootEvaluator {

    private ExtendedLootEvaluator() {
    }

    public static List<BlockLootCalculator.DropRoll> evaluate(
        Collection<LootTableDefinition> tables,
        LootTableDefinition.TargetType targetType,
        String targetName,
        String mythicMobId,
        String worldName,
        String biomeName,
        boolean fromSpawner,
        int fortuneLevel,
        double fortuneBonusPerLevel,
        Random rng
    ) {
        if (tables == null || tables.isEmpty() || targetType == null) {
            return List.of();
        }
        Random random = rng == null ? new Random() : rng;
        List<BlockLootCalculator.DropRoll> out = new ArrayList<>();

        for (LootTableDefinition table : tables) {
            if (table.targetType() != targetType) {
                continue;
            }
            if (fromSpawner && table.ignoreSpawner()) {
                continue;
            }
            if (!matchesTarget(table.target(), targetName, mythicMobId)) {
                continue;
            }
            if (!WorldRuleMatcher.matches(worldName, table.worlds())) {
                continue;
            }
            if (!matchesBiome(biomeName, table.biomes())) {
                continue;
            }
            for (BlockDropSpec drop : table.drops()) {
                if (drop.chance() < 1.0 && random.nextDouble() > drop.chance()) {
                    continue;
                }
                int min = drop.minAmount();
                int max = drop.maxAmount();
                int base = max > min ? min + random.nextInt(max - min + 1) : min;
                int amount = drop.fortune()
                    ? BlockLootCalculator.applyFortune(base, fortuneLevel, fortuneBonusPerLevel)
                    : base;
                out.add(new BlockLootCalculator.DropRoll(drop.item(), amount));
                if (table.dropOnlyFirst()) {
                    break;
                }
            }
        }
        return out;
    }

    private static boolean matchesTarget(String ruleTarget, String targetName, String mythicMobId) {
        if (ruleTarget == null || ruleTarget.isBlank() || "ANY".equalsIgnoreCase(ruleTarget) || "*".equals(ruleTarget)) {
            return true;
        }
        String normRule = ruleTarget.trim().toLowerCase(Locale.ROOT);
        if (mythicMobId != null && !mythicMobId.isBlank()) {
            String normMythic = mythicMobId.trim().toLowerCase(Locale.ROOT);
            if (normRule.equals(normMythic) || normRule.equals("mythicmobs:" + normMythic) || normRule.equals("custom:" + normMythic)) {
                return true;
            }
        }
        if (targetName == null || targetName.isBlank()) {
            return false;
        }
        String normTarget = targetName.trim().toLowerCase(Locale.ROOT);
        String strippedRule = normRule.startsWith("minecraft:") ? normRule.substring("minecraft:".length()) : normRule;
        String strippedTarget = normTarget.startsWith("minecraft:") ? normTarget.substring("minecraft:".length()) : normTarget;
        return normRule.equals(normTarget) || strippedRule.equals(strippedTarget);
    }

    private static boolean matchesBiome(String biomeName, List<String> allowedBiomes) {
        if (allowedBiomes == null || allowedBiomes.isEmpty()) {
            return true;
        }
        if (biomeName == null || biomeName.isBlank()) {
            return false;
        }
        String normBiome = biomeName.trim().toLowerCase(Locale.ROOT);
        String stripped = normBiome.startsWith("minecraft:") ? normBiome.substring("minecraft:".length()) : normBiome;
        for (String b : allowedBiomes) {
            if (b == null || b.isBlank()) {
                continue;
            }
            String norm = b.trim().toLowerCase(Locale.ROOT);
            String strippedRule = norm.startsWith("minecraft:") ? norm.substring("minecraft:".length()) : norm;
            if (norm.equals(normBiome) || strippedRule.equals(stripped)) {
                return true;
            }
        }
        return false;
    }
}
