package dev.mythicassets.core;

import dev.mythicassets.core.boss.BossEncounterStateMachine;
import dev.mythicassets.core.boss.RewardLedger;
import dev.mythicassets.core.boss.TelegraphGeometry;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class BossAndRitualCoreTest {

    private static BossDefinition sampleBoss(boolean onceForever, double minDamage) {
        return new BossDefinition(
            AssetId.parse("test:shadow_knight"),
            "Shadow Knight",
            "shadow_knight",
            "ShadowKnight",
            "WITHER_SKELETON",
            true,
            true,
            new BossDefinition.RitualSpec(
                AssetId.parse("test:altar"),
                AssetId.parse("test:orb"),
                true, 40, 10_000L, "test:ring", "test:cast", 16.0
            ),
            List.of(
                new BossDefinition.TelegraphAttackSpec("cleave", BossDefinition.TelegraphShape.ARC, 4.5, 110.0, 2.0, 20, 8.0, "test:trail", "test:impact", "cleave", null),
                new BossDefinition.TelegraphAttackSpec("nova", BossDefinition.TelegraphShape.CIRCLE, 5.0, 360.0, 2.0, 30, 10.0, "test:ring", "test:impact", "nova", null),
                new BossDefinition.TelegraphAttackSpec("lance", BossDefinition.TelegraphShape.LINE, 6.0, 0.0, 2.0, 15, 6.0, "test:trail", "test:impact", "lance", null)
            ),
            List.of(
                new BossDefinition.PhaseSpec("phase_3", 0.25, "enrage", "test:impact", null, "Phase 3!"),
                new BossDefinition.PhaseSpec("phase_2", 0.6, "shift", "test:impact", null, "Phase 2!")
            ),
            new BossDefinition.RewardSpec(
                List.of(new BossDefinition.RewardItemSpec("test:helm", 1)),
                List.of("test:bow"),
                List.of("test:crown"),
                true, onceForever, 32.0, minDamage
            ),
            "pack.yml"
        );
    }

    @Test
    void telegraphGeometryMatchesHitboxAcrossShapesAndPreservesReducedReadability() {
        BossDefinition boss = sampleBoss(false, 0.0);
        var cleave = boss.findAttack("cleave");
        var nova = boss.findAttack("nova");
        var lance = boss.findAttack("lance");
        assertNotNull(cleave);
        assertNotNull(nova);
        assertNotNull(lance);

        // yaw=0 -> forward is +Z
        assertTrue(TelegraphGeometry.isPointInside(cleave, 0, 0, 0, 0, 4.0));
        assertTrue(TelegraphGeometry.isPointInside(cleave, 0, 0, 0, 0, 0));
        assertFalse(TelegraphGeometry.isPointInside(cleave, 0, 0, 0, 0, -2.0));
        assertFalse(TelegraphGeometry.isPointInside(cleave, 0, 0, 0, 0, 5.0));
        assertFalse(TelegraphGeometry.isPointInside(cleave, 0, 0, 0, 4.0, 0.5));

        assertTrue(TelegraphGeometry.isPointInside(nova, 10, 10, 90, 15.0, 10.0));
        assertFalse(TelegraphGeometry.isPointInside(nova, 10, 10, 90, 15.1, 10.0));

        // yaw=90 -> forward is -X
        assertTrue(TelegraphGeometry.isPointInside(lance, 0, 0, 90, -5.5, 0.9));
        assertFalse(TelegraphGeometry.isPointInside(lance, 0, 0, 90, -5.5, 1.2));
        assertFalse(TelegraphGeometry.isPointInside(lance, 0, 0, 90, 1.0, 0.0));

        for (var atk : boss.attacks()) {
            var normal = TelegraphGeometry.samplePoints(atk, 0, 0.5, false);
            var reduced = TelegraphGeometry.samplePoints(atk, 0, 0.5, true);
            assertTrue(normal.size() > reduced.size(), "Normal mode should render more particles than reduced");
            assertTrue(reduced.size() >= 10, "Reduced mode must remain legible for " + atk.shape());
            // Every sampled point lies inside its own hitbox (boundary parity)
            for (var pt : reduced) {
                assertTrue(TelegraphGeometry.isPointInside(atk, 0, 0, 0, pt.x(), pt.z()),
                    "Sampled point outside hitbox for " + atk.id() + ": " + pt);
            }
        }
    }

    @Test
    void stateMachineInterruptsTelegraphPreventsHitReactLockAndRewardsOnce(@TempDir Path tempDir) throws IOException {
        BossDefinition boss = sampleBoss(false, 5.0);
        // Phases are sorted descending by threshold
        assertEquals("phase_2", boss.phases().get(0).id());
        assertEquals("phase_3", boss.phases().get(1).id());

        BossEncounterStateMachine sm = new BossEncounterStateMachine("enc-1", boss, "world:1,2,3", UUID.randomUUID());
        assertEquals(BossEncounterStateMachine.State.SUMMONING, sm.state());
        sm.activate();
        assertEquals(BossEncounterStateMachine.State.ACTIVE, sm.state());

        // Interrupting telegraph clears it and prevents strike
        assertTrue(sm.beginTelegraph(boss.findAttack("cleave"), 0, 64, 0, 0, 10));
        assertEquals(BossEncounterStateMachine.State.TELEGRAPHING, sm.state());
        assertTrue(sm.interruptTelegraph());
        assertTrue(sm.completeTelegraphStrike().isEmpty());
        assertEquals(BossEncounterStateMachine.State.ACTIVE, sm.state());

        // Normal strike succeeds once
        assertTrue(sm.beginTelegraph(boss.findAttack("nova"), 0, 64, 0, 0, 40));
        assertTrue(sm.completeTelegraphStrike().isPresent());
        assertTrue(sm.completeTelegraphStrike().isEmpty());

        // Rapid hit-react does not lock state or block phase transition
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID pLowDmg = UUID.randomUUID();
        sm.recordDamage(p1, 10.0);
        sm.recordDamage(p2, 6.0);
        sm.recordDamage(pLowDmg, 2.0);
        sm.recordHitReact(1000L, 5000L); // clamped to 1000ms
        assertTrue(sm.isInHitReact(1500L));
        assertFalse(sm.isInHitReact(2500L));
        var phase = sm.evaluatePhaseTransition(0.55);
        assertTrue(phase.isPresent());
        assertEquals("phase_2", phase.get().id());
        assertEquals(BossEncounterStateMachine.State.PHASE_TRANSITION, sm.state());
        assertTrue(sm.evaluatePhaseTransition(0.55).isEmpty());
        sm.finishPhaseTransition();
        assertEquals(BossEncounterStateMachine.State.ACTIVE, sm.state());

        // Cancel grants zero rewards
        BossEncounterStateMachine cancelled = new BossEncounterStateMachine("enc-cancel", boss, "world:9,9,9", p1);
        cancelled.recordDamage(p1, 50.0);
        assertTrue(cancelled.cancel());
        Path ledgerFile = tempDir.resolve("rewards.json");
        RewardLedger ledger = new RewardLedger(ledgerFile);
        assertTrue(cancelled.resolveEligibleRewardPlayers(ledger, 2000L).isEmpty());

        // Defeat grants rewards once per eligible player and persists across reload
        assertTrue(sm.defeat());
        List<UUID> first = sm.resolveEligibleRewardPlayers(ledger, 3000L);
        assertEquals(List.of(p1, p2), first);
        assertTrue(sm.resolveEligibleRewardPlayers(ledger, 3001L).isEmpty());
        ledger.save();

        RewardLedger reloaded = new RewardLedger(ledgerFile);
        reloaded.load();
        assertEquals(2, reloaded.totalClaims());
        assertTrue(reloaded.hasClaimedEncounter("enc-1", p1));
        assertTrue(reloaded.hasClaimedBossForever("test:shadow_knight", p2));
        assertEquals(2, reloaded.listClaimsForBoss("test:shadow_knight").size());
        assertEquals(1, reloaded.listClaimsForPlayer(p1).size());

        // oncePerPlayerForever blocks subsequent encounters for players who already claimed
        BossDefinition onceBoss = sampleBoss(true, 0.0);
        BossEncounterStateMachine sm2 = new BossEncounterStateMachine("enc-2", onceBoss, "world:1,2,3", p1);
        UUID p3 = UUID.randomUUID();
        sm2.recordParticipant(p3);
        sm2.defeat();
        assertEquals(List.of(p3), sm2.resolveEligibleRewardPlayers(reloaded, 4000L));
    }

    @Test
    void packLoaderAndBuilderReportInvalidBossReferencesAndRoundTripJson(@TempDir Path tempDir) throws IOException {
        Path packsRoot = tempDir.resolve("packs");
        Path pDir = packsRoot.resolve("badboss");
        Files.createDirectories(pDir);
        Files.writeString(pDir.resolve("pack.yml"), """
            schema: 1
            namespace: badboss
            bosses:
              broken:
                ritual:
                  altar_block: missing_altar
                  catalyst_item: missing_orb
                  summon_effect: missing_fx
                attacks:
                  - id: bad_atk
                    shape: CIRCLE
                    telegraph_effect: missing_fx2
                    strike_effect: missing_fx3
                phases:
                  - id: p2
                    hp_threshold_ratio: 0.5
                    transition_effect: missing_fx4
                rewards:
                  items:
                    - item: missing_reward
                      amount: 1
                  unlock_emotes:
                    - missing_emote
                  unlock_cosmetics:
                    - missing_cosmetic
            """);

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        var res = builder.build(packsRoot, tempDir.resolve("imports"), "b-bad");
        assertFalse(res.success());
        long bossErrors = res.validation().issues().stream()
            .filter(i -> ErrorCodes.E_BOSS_INVALID.equals(i.code()))
            .count();
        assertTrue(bossErrors >= 8, "Expected >=8 E_BOSS_INVALID issues, got " + bossErrors + ": " + res.validation().formatReport());

        // Snapshot JSON round-trip includes bosses
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(),
            java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), java.util.Map.of(),
            java.util.Map.of(), java.util.Map.of(), java.util.Map.of(),
            java.util.Map.of("test:shadow_knight", sampleBoss(false, 0.0)),
            java.util.Map.of(), java.util.Map.of()
        );
        AssetRegistrySnapshot roundTrip = AssetRegistrySnapshot.fromJson(snap.toJson());
        assertEquals(1, roundTrip.bosses().size());
        assertEquals("Shadow Knight", roundTrip.bosses().get("test:shadow_knight").displayName());
    }
}
