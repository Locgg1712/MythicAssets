package dev.mythicassets.core.boss;

import dev.mythicassets.core.model.BossDefinition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Pure Java state machine for a single boss encounter enforcing:
 * <ul>
 *   <li>Interrupted telegraphs never deal strike damage</li>
 *   <li>Consecutive hit-reacts never trap the boss in a hit-react state or block phase transitions</li>
 *   <li>Cancelled encounters never grant rewards</li>
 *   <li>Defeated encounters grant rewards at most once per eligible player (backed by {@link RewardLedger})</li>
 * </ul>
 */
public final class BossEncounterStateMachine {

    public enum State {
        SUMMONING,
        ACTIVE,
        TELEGRAPHING,
        PHASE_TRANSITION,
        DEFEATED,
        CANCELLED
    }

    public record ActiveTelegraph(
        BossDefinition.TelegraphAttackSpec attack,
        double originX,
        double originY,
        double originZ,
        double facingYawDeg,
        long startTick,
        long strikeTick
    ) {
    }

    private final String encounterId;
    private final BossDefinition boss;
    private final String altarKey;
    private final UUID summonerId;

    private State state = State.SUMMONING;
    private int currentPhaseIndex = -1;
    private ActiveTelegraph activeTelegraph;
    private final Map<UUID, Double> damageByPlayer = new LinkedHashMap<>();
    private final Set<UUID> nearbyParticipants = new LinkedHashSet<>();
    private final Set<UUID> rewardedPlayers = new LinkedHashSet<>();
    private long hitReactUntilMs = 0L;

    public BossEncounterStateMachine(String encounterId, BossDefinition boss, String altarKey, UUID summonerId) {
        this.encounterId = Objects.requireNonNull(encounterId, "encounterId");
        this.boss = Objects.requireNonNull(boss, "boss");
        this.altarKey = Objects.requireNonNull(altarKey, "altarKey");
        this.summonerId = summonerId;
        if (summonerId != null) {
            this.nearbyParticipants.add(summonerId);
        }
    }

    public String encounterId() {
        return encounterId;
    }

    public BossDefinition boss() {
        return boss;
    }

    public String altarKey() {
        return altarKey;
    }

    public UUID summonerId() {
        return summonerId;
    }

    public synchronized State state() {
        return state;
    }

    public synchronized int currentPhaseIndex() {
        return currentPhaseIndex;
    }

    public synchronized Optional<ActiveTelegraph> activeTelegraph() {
        return Optional.ofNullable(activeTelegraph);
    }

    public synchronized boolean isInHitReact(long nowMs) {
        return nowMs < hitReactUntilMs;
    }

    public synchronized boolean isTerminal() {
        return state == State.DEFEATED || state == State.CANCELLED;
    }

    public synchronized void activate() {
        if (state == State.SUMMONING || state == State.PHASE_TRANSITION) {
            state = State.ACTIVE;
        }
    }

    public synchronized boolean beginTelegraph(
        BossDefinition.TelegraphAttackSpec attack,
        double originX, double originY, double originZ,
        double facingYawDeg,
        long currentTick
    ) {
        if (attack == null || state != State.ACTIVE) {
            return false;
        }
        this.activeTelegraph = new ActiveTelegraph(
            attack, originX, originY, originZ, facingYawDeg,
            currentTick, currentTick + attack.telegraphTicks()
        );
        this.state = State.TELEGRAPHING;
        return true;
    }

    public synchronized boolean interruptTelegraph() {
        if (state != State.TELEGRAPHING) {
            return false;
        }
        this.activeTelegraph = null;
        this.state = State.ACTIVE;
        return true;
    }

    public synchronized Optional<ActiveTelegraph> completeTelegraphStrike() {
        if (state != State.TELEGRAPHING || activeTelegraph == null) {
            return Optional.empty();
        }
        ActiveTelegraph struck = activeTelegraph;
        this.activeTelegraph = null;
        this.state = State.ACTIVE;
        return Optional.of(struck);
    }

    public synchronized void recordParticipant(UUID playerId) {
        if (playerId != null && !isTerminal()) {
            nearbyParticipants.add(playerId);
        }
    }

    public synchronized void recordDamage(UUID playerId, double damage) {
        if (playerId == null || isTerminal() || !Double.isFinite(damage) || damage <= 0.0) {
            return;
        }
        nearbyParticipants.add(playerId);
        damageByPlayer.merge(playerId, damage, Double::sum);
    }

    public synchronized double damageOf(UUID playerId) {
        return damageByPlayer.getOrDefault(playerId, 0.0);
    }

    /**
     * Records a brief hit-react window without overriding {@link #state} so rapid hits
     * never trap the boss in a permanent hit-react state.
     */
    public synchronized void recordHitReact(long nowMs, long durationMs) {
        if (isTerminal() || durationMs <= 0L) {
            return;
        }
        long clamped = Math.min(durationMs, 1000L);
        this.hitReactUntilMs = Math.max(this.hitReactUntilMs, nowMs + clamped);
    }

    /**
     * Checks sorted descending phase thresholds; advances {@code currentPhaseIndex} and
     * clears any pending telegraph if a phase transition triggers.
     */
    public synchronized Optional<BossDefinition.PhaseSpec> evaluatePhaseTransition(double hpRatio) {
        if (isTerminal() || boss.phases().isEmpty() || !Double.isFinite(hpRatio)) {
            return Optional.empty();
        }
        double clamped = Math.max(0.0, Math.min(1.0, hpRatio));
        int targetIdx = currentPhaseIndex;
        for (int i = currentPhaseIndex + 1; i < boss.phases().size(); i++) {
            if (clamped <= boss.phases().get(i).hpThresholdRatio()) {
                targetIdx = i;
            }
        }
        if (targetIdx <= currentPhaseIndex) {
            return Optional.empty();
        }
        currentPhaseIndex = targetIdx;
        activeTelegraph = null;
        state = State.PHASE_TRANSITION;
        return Optional.of(boss.phases().get(targetIdx));
    }

    public synchronized void finishPhaseTransition() {
        if (state == State.PHASE_TRANSITION) {
            state = State.ACTIVE;
        }
    }

    public synchronized boolean defeat() {
        if (isTerminal()) {
            return false;
        }
        activeTelegraph = null;
        state = State.DEFEATED;
        return true;
    }

    public synchronized boolean cancel() {
        if (isTerminal()) {
            return false;
        }
        activeTelegraph = null;
        state = State.CANCELLED;
        return true;
    }

    /**
     * Resolves and atomically claims rewards for all eligible participants.
     * Returns empty if the encounter was not cleanly {@link State#DEFEATED}.
     */
    public synchronized List<UUID> resolveEligibleRewardPlayers(RewardLedger ledger, long nowMillis) {
        if (state != State.DEFEATED) {
            return List.of();
        }
        BossDefinition.RewardSpec rewardSpec = boss.rewards();
        Set<UUID> candidates = rewardSpec.minDamage() > 0.0 ? damageByPlayer.keySet() : new LinkedHashSet<>(nearbyParticipants);
        if (rewardSpec.minDamage() <= 0.0) {
            candidates.addAll(damageByPlayer.keySet());
        }

        List<String> itemIds = rewardSpec.items().stream().map(i -> i.itemId() + "x" + i.amount()).toList();
        List<UUID> eligible = new ArrayList<>();
        for (UUID playerId : candidates) {
            if (damageOf(playerId) + 1e-9 < rewardSpec.minDamage()) {
                continue;
            }
            if (rewardSpec.oncePerEncounter() && rewardedPlayers.contains(playerId)) {
                continue;
            }
            if (ledger != null) {
                if (rewardSpec.oncePerEncounter() && ledger.hasClaimedEncounter(encounterId, playerId)) {
                    continue;
                }
                if (rewardSpec.oncePerPlayerForever() && ledger.hasClaimedBossForever(boss.id().asString(), playerId)) {
                    continue;
                }
                RewardLedger.RewardClaim claim = new RewardLedger.RewardClaim(
                    encounterId, boss.id().asString(), playerId, nowMillis,
                    itemIds, rewardSpec.unlockEmotes(), rewardSpec.unlockCosmetics()
                );
                if (!ledger.recordClaim(claim)) {
                    continue;
                }
            }
            rewardedPlayers.add(playerId);
            eligible.add(playerId);
        }
        return eligible;
    }
}
