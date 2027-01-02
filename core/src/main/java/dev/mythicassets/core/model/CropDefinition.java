package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Definition of a custom multi-stage crop backed by chunk PDC and ItemDisplay entities.
 */
public record CropDefinition(
    AssetId id,
    AssetId seedItemId,
    List<CropStageSpec> stages,
    List<String> soilMaterials,
    int minLightLevel,
    int growIntervalTicks,
    double growChance,
    boolean boneMealAllowed,
    int boneMealMinSteps,
    int boneMealMaxSteps,
    boolean harvestReplants,
    int replantStage,
    List<BlockDropSpec> matureDrops,
    List<BlockDropSpec> immatureDrops,
    List<String> enabledWorlds,
    List<String> disabledWorlds,
    String sourceFile
) {
    public record CropStageSpec(AssetId displayItemId, double scale) {
        public CropStageSpec {
            Objects.requireNonNull(displayItemId, "displayItemId");
            scale = (!Double.isFinite(scale) || scale <= 0.0) ? 1.0 : scale;
        }
    }

    public CropDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(seedItemId, "seedItemId");
        stages = stages == null ? List.of() : List.copyOf(stages);
        soilMaterials = (soilMaterials == null || soilMaterials.isEmpty())
            ? List.of("FARMLAND")
            : List.copyOf(soilMaterials);
        minLightLevel = Math.max(0, Math.min(15, minLightLevel));
        growIntervalTicks = Math.max(20, growIntervalTicks);
        growChance = (!Double.isFinite(growChance) || growChance <= 0.0) ? 0.35 : Math.min(1.0, growChance);
        boneMealMinSteps = Math.max(1, boneMealMinSteps);
        boneMealMaxSteps = Math.max(boneMealMinSteps, boneMealMaxSteps);
        replantStage = stages.isEmpty() ? 0 : Math.max(0, Math.min(stages.size() - 1, replantStage));
        matureDrops = matureDrops == null ? List.of() : List.copyOf(matureDrops);
        immatureDrops = immatureDrops == null ? List.of() : List.copyOf(immatureDrops);
        enabledWorlds = enabledWorlds == null ? List.of() : List.copyOf(enabledWorlds);
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        sourceFile = sourceFile == null ? "" : sourceFile;
    }

    public int matureStageIndex() {
        return Math.max(0, stages.size() - 1);
    }
}
