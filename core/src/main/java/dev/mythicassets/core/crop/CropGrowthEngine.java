package dev.mythicassets.core.crop;

import dev.mythicassets.core.block.BlockLootCalculator;
import dev.mythicassets.core.block.WorldRuleMatcher;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.CropDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Pure Java (Bukkit-free) growth, bone-meal, planting, and harvest evaluator for custom crops.
 */
public final class CropGrowthEngine {

    public record BoneMealOutcome(boolean applied, int newStage, boolean reachedMature) {
    }

    public record HarvestOutcome(boolean mature, int nextStageAfterHarvest, List<BlockLootCalculator.DropRoll> drops) {
    }

    private CropGrowthEngine() {
    }

    public static boolean matchesSoil(CropDefinition def, String soilMaterial) {
        if (def == null || soilMaterial == null || soilMaterial.isBlank()) {
            return false;
        }
        String norm = normalizeMaterial(soilMaterial);
        for (String allowed : def.soilMaterials()) {
            if (norm.equals(normalizeMaterial(allowed))) {
                return true;
            }
        }
        return false;
    }

    public static boolean canPlant(CropDefinition def, String worldName, String soilMaterial, int lightLevel) {
        if (def == null || def.stages().isEmpty()) {
            return false;
        }
        if (!WorldRuleMatcher.isAllowed(worldName, def.enabledWorlds(), def.disabledWorlds())) {
            return false;
        }
        if (!matchesSoil(def, soilMaterial)) {
            return false;
        }
        return lightLevel >= def.minLightLevel();
    }

    public static boolean canGrow(CropDefinition def, int currentStage, int lightLevel, String soilMaterial) {
        if (def == null || def.stages().size() < 2) {
            return false;
        }
        if (currentStage < 0 || currentStage >= def.matureStageIndex()) {
            return false;
        }
        if (!matchesSoil(def, soilMaterial)) {
            return false;
        }
        return lightLevel >= def.minLightLevel();
    }

    public static int evaluateTickGrowth(
        CropDefinition def,
        int currentStage,
        int lightLevel,
        String soilMaterial,
        double randomRoll
    ) {
        if (!canGrow(def, currentStage, lightLevel, soilMaterial)) {
            return currentStage;
        }
        if (Double.isFinite(randomRoll) && randomRoll >= 0.0 && randomRoll < def.growChance()) {
            return Math.min(def.matureStageIndex(), currentStage + 1);
        }
        return currentStage;
    }

    public static BoneMealOutcome evaluateBoneMeal(CropDefinition def, int currentStage, double randomRoll) {
        if (def == null || !def.boneMealAllowed() || def.stages().size() < 2) {
            return new BoneMealOutcome(false, currentStage, false);
        }
        int matureIdx = def.matureStageIndex();
        if (currentStage < 0 || currentStage >= matureIdx) {
            return new BoneMealOutcome(false, currentStage, false);
        }
        int min = def.boneMealMinSteps();
        int max = def.boneMealMaxSteps();
        double clampedRoll = (!Double.isFinite(randomRoll) || randomRoll < 0.0) ? 0.0 : Math.min(0.999999, randomRoll);
        int span = max - min + 1;
        int steps = min + (int) Math.floor(clampedRoll * span);
        int next = Math.min(matureIdx, currentStage + steps);
        return new BoneMealOutcome(next > currentStage, next, next == matureIdx);
    }

    public static HarvestOutcome evaluateHarvest(
        CropDefinition def,
        int currentStage,
        int fortuneLevel,
        double fortuneBonusPerLevel,
        Random rng
    ) {
        if (def == null || def.stages().isEmpty()) {
            return new HarvestOutcome(false, -1, List.of());
        }
        int matureIdx = def.matureStageIndex();
        boolean mature = currentStage >= matureIdx;
        List<BlockDropSpec> table = mature ? def.matureDrops() : def.immatureDrops();
        List<BlockLootCalculator.DropRoll> rolls = new ArrayList<>();
        Random random = rng == null ? new Random() : rng;
        if (table.isEmpty()) {
            rolls.add(new BlockLootCalculator.DropRoll(def.seedItemId().asString(), 1));
        } else {
            for (BlockDropSpec spec : table) {
                if (spec.chance() < 1.0 && random.nextDouble() > spec.chance()) {
                    continue;
                }
                int min = Math.max(1, spec.minAmount());
                int max = Math.max(min, spec.maxAmount());
                int base = max > min ? min + random.nextInt(max - min + 1) : min;
                int amount = spec.fortune()
                    ? BlockLootCalculator.applyFortune(base, fortuneLevel, fortuneBonusPerLevel)
                    : base;
                rolls.add(new BlockLootCalculator.DropRoll(spec.item(), amount));
            }
        }
        int nextStage = (mature && def.harvestReplants()) ? Math.min(def.replantStage(), matureIdx) : -1;
        return new HarvestOutcome(mature, nextStage, List.copyOf(rolls));
    }

    private static String normalizeMaterial(String raw) {
        String s = raw.trim().toUpperCase(Locale.ROOT);
        return s.startsWith("MINECRAFT:") ? s.substring("MINECRAFT:".length()) : s;
    }
}
