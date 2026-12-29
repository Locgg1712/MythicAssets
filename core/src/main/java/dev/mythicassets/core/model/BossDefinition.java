package dev.mythicassets.core.model;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Pure Java definition of a ritual-summoned boss encounter with telegraphed attacks,
 * phase transitions, optional BetterModel/MythicMobs integration, and idempotent rewards.
 */
public record BossDefinition(
    AssetId id,
    String displayName,
    String betterModelId,
    String mythicMobId,
    String fallbackMobType,
    boolean requireBetterModel,
    boolean requireMythicMobs,
    RitualSpec ritual,
    List<TelegraphAttackSpec> attacks,
    List<PhaseSpec> phases,
    RewardSpec rewards,
    String sourceFile
) {
    public enum TelegraphShape {
        ARC,
        CIRCLE,
        LINE
    }

    public record RitualSpec(
        AssetId altarBlockId,
        AssetId catalystItemId,
        boolean consumeCatalyst,
        int summonDurationTicks,
        long cooldownMs,
        String summonEffect,
        String sound,
        double activationRadius
    ) {
        public RitualSpec {
            summonDurationTicks = Math.max(0, summonDurationTicks);
            cooldownMs = Math.max(0L, cooldownMs);
            summonEffect = normalizeNullable(summonEffect);
            sound = normalizeNullable(sound);
            activationRadius = (Double.isFinite(activationRadius) && activationRadius > 0.0) ? activationRadius : 16.0;
        }
    }

    public record TelegraphAttackSpec(
        String id,
        TelegraphShape shape,
        double radius,
        double angleDegrees,
        double width,
        int telegraphTicks,
        double damage,
        String telegraphEffect,
        String strikeEffect,
        String animation,
        String sound
    ) {
        public TelegraphAttackSpec {
            Objects.requireNonNull(id, "id");
            id = id.trim();
            shape = shape == null ? TelegraphShape.CIRCLE : shape;
            radius = (Double.isFinite(radius) && radius > 0.0) ? radius : 3.5;
            angleDegrees = (Double.isFinite(angleDegrees) && angleDegrees > 0.0)
                ? Math.min(360.0, angleDegrees)
                : 90.0;
            width = (Double.isFinite(width) && width > 0.0) ? width : 2.0;
            telegraphTicks = Math.max(1, telegraphTicks);
            damage = (Double.isFinite(damage) && damage >= 0.0) ? damage : 4.0;
            telegraphEffect = normalizeNullable(telegraphEffect);
            strikeEffect = normalizeNullable(strikeEffect);
            animation = normalizeNullable(animation);
            sound = normalizeNullable(sound);
        }
    }

    public record PhaseSpec(
        String id,
        double hpThresholdRatio,
        String animation,
        String transitionEffect,
        String sound,
        String announcement
    ) {
        public PhaseSpec {
            Objects.requireNonNull(id, "id");
            id = id.trim();
            hpThresholdRatio = Double.isFinite(hpThresholdRatio)
                ? Math.max(0.0, Math.min(1.0, hpThresholdRatio))
                : 0.5;
            animation = normalizeNullable(animation);
            transitionEffect = normalizeNullable(transitionEffect);
            sound = normalizeNullable(sound);
            announcement = normalizeNullable(announcement);
        }
    }

    public record RewardItemSpec(String itemId, int amount) {
        public RewardItemSpec {
            Objects.requireNonNull(itemId, "itemId");
            itemId = itemId.trim();
            amount = Math.max(1, amount);
        }
    }

    public record RewardSpec(
        List<RewardItemSpec> items,
        List<String> unlockEmotes,
        List<String> unlockCosmetics,
        boolean oncePerEncounter,
        boolean oncePerPlayerForever,
        double participationRadius,
        double minDamage
    ) {
        public static final RewardSpec EMPTY = new RewardSpec(List.of(), List.of(), List.of(), true, false, 32.0, 0.0);

        public RewardSpec {
            items = items == null ? List.of() : List.copyOf(items);
            unlockEmotes = unlockEmotes == null ? List.of() : List.copyOf(unlockEmotes);
            unlockCosmetics = unlockCosmetics == null ? List.of() : List.copyOf(unlockCosmetics);
            participationRadius = (Double.isFinite(participationRadius) && participationRadius > 0.0)
                ? participationRadius : 32.0;
            minDamage = (Double.isFinite(minDamage) && minDamage >= 0.0) ? minDamage : 0.0;
        }
    }

    public BossDefinition {
        Objects.requireNonNull(id, "id");
        displayName = (displayName == null || displayName.isBlank()) ? id.path() : displayName.trim();
        betterModelId = normalizeNullable(betterModelId);
        mythicMobId = normalizeNullable(mythicMobId);
        fallbackMobType = normalizeNullable(fallbackMobType);
        attacks = attacks == null ? List.of() : List.copyOf(attacks);
        phases = phases == null ? List.of() : phases.stream()
            .sorted(Comparator.comparingDouble(PhaseSpec::hpThresholdRatio).reversed())
            .toList();
        rewards = rewards == null ? RewardSpec.EMPTY : rewards;
        sourceFile = sourceFile == null ? "" : sourceFile;
    }

    public TelegraphAttackSpec findAttack(String attackId) {
        if (attackId == null || attackId.isBlank()) {
            return null;
        }
        String norm = attackId.trim();
        for (TelegraphAttackSpec a : attacks) {
            if (a.id().equalsIgnoreCase(norm)) {
                return a;
            }
        }
        return null;
    }

    private static String normalizeNullable(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
