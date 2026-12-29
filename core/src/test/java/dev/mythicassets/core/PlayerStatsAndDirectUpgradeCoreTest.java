package dev.mythicassets.core;

import dev.mythicassets.core.author.UpgradeReadinessAnalyzer;
import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.BuildManifest;
import dev.mythicassets.core.stats.PlayerStatsStore;
import dev.mythicassets.core.storage.BuildDiffCalculator;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class PlayerStatsAndDirectUpgradeCoreTest {

    @Test
    void playerStatsStorePersistsFormatsValidatesAndComputesPetBondLevels(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("data/player-stats.json");
        PlayerStatsStore store = new PlayerStatsStore(file);
        store.load();
        assertEquals(0, store.trackedPlayerCount());

        UUID alice = UUID.randomUUID();
        assertEquals(0.0, store.getStat(alice, "boss_kills"));
        store.setStat(alice, "Boss_Kills", 3.0);
        assertEquals(5.0, store.incrementStat(alice, "boss_kills", 2.0));
        store.incrementStat(alice, "pet_bond", 20.0);
        store.setStat(alice, "damage_ratio", 1.25);
        store.save();

        PlayerStatsStore reloaded = new PlayerStatsStore(file);
        reloaded.load();
        assertEquals(1, reloaded.trackedPlayerCount());
        assertEquals(5.0, reloaded.getStat(alice, "boss_kills"));
        assertEquals(20.0, reloaded.getStat(alice, "pet_bond"));
        assertEquals(1.25, reloaded.getStat(alice, "damage_ratio"));
        assertEquals(3, reloaded.getAllStats(alice).size());
        assertTrue(reloaded.getAllStats(UUID.randomUUID()).isEmpty());

        assertEquals(0, PlayerStatsStore.petBondLevel(0.0));
        assertEquals(1, PlayerStatsStore.petBondLevel(5.0));
        assertEquals(2, PlayerStatsStore.petBondLevel(20.0));
        assertEquals(3, PlayerStatsStore.petBondLevel(45.0));
        assertEquals("5", PlayerStatsStore.formatStatValue(5.0));
        assertEquals("1.3", PlayerStatsStore.formatStatValue(1.25));

        assertThrows(IllegalArgumentException.class, () -> store.setStat(alice, "BAD KEY!", 1.0));
        assertThrows(IllegalArgumentException.class, () -> store.setStat(alice, "x", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> store.incrementStat(alice, "x", Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> store.setStat(null, "x", 1.0));
        assertThrows(IllegalArgumentException.class, () -> store.incrementStat(null, "x", 1.0));
        assertThrows(IllegalArgumentException.class, () -> store.setStat(alice, " ", 1.0));
        assertEquals(0.0, store.getStat(null, "x"));
        assertEquals(0.0, store.getStat(alice, " "));
        assertTrue(store.getAllStats(null).isEmpty());
        assertFalse(store.resetPlayer(null));
        assertEquals(0, PlayerStatsStore.petBondLevel(Double.NaN));
        assertEquals("0", PlayerStatsStore.formatStatValue(Double.NaN));
        PlayerStatsStore nullFileStore = new PlayerStatsStore(null);
        nullFileStore.load();
        nullFileStore.save();
        assertTrue(reloaded.resetPlayer(alice));
        assertFalse(reloaded.resetPlayer(alice));
    }

    @Test
    void directUpgradeFromLegacySnapshotsAndStoresToV1PreservesData(@TempDir Path tmp) throws IOException {
        // 1. Legacy v0.4.1 registry.json (no loots, effects, bosses, emotes, cosmetics, pets, mounts, or models)
        String legacyRegistryJson = """
            {
              "manifest": {
                "toolVersion": "0.1.0",
                "buildId": "b-legacy-041",
                "targetClientVersion": "1.21.4",
                "packFormat": 46,
                "minFormat": 46,
                "maxFormat": 46,
                "zipSha256": "abc",
                "zipSha1": "def",
                "zipSizeBytes": 12,
                "entryCount": 1,
                "fontGlyphs": {},
                "fileSources": {}
              },
              "items": {},
              "fontImages": {},
              "huds": {},
              "sounds": {},
              "equipment": {},
              "blocks": {},
              "furniture": {},
              "recipes": {},
              "fontGlyphs": {}
            }
            """;
        AssetRegistrySnapshot legacySnap = AssetRegistrySnapshot.fromJson(legacyRegistryJson);
        assertEquals("b-legacy-041", legacySnap.manifest().buildId());
        assertTrue(legacySnap.effects().isEmpty());
        assertTrue(legacySnap.bosses().isEmpty());
        assertTrue(legacySnap.emotes().isEmpty());
        assertTrue(legacySnap.cosmetics().isEmpty());
        assertTrue(legacySnap.pets().isEmpty());
        assertTrue(legacySnap.mounts().isEmpty());
        assertTrue(legacySnap.models().isEmpty());

        // 2. Legacy v0.9.0 wardrobe.json (no loadouts field)
        UUID bob = UUID.randomUUID();
        Path wardrobeFile = tmp.resolve("data/wardrobe.json");
        Files.createDirectories(wardrobeFile.getParent());
        Files.writeString(wardrobeFile, """
            {
              "%s": {
                "unlockedEmotes": ["shadowmancer_full:shadow_bow"],
                "unlockedCosmetics": ["shadowmancer_full:shadow_crown"],
                "equippedCosmetics": { "HEAD": "shadowmancer_full:shadow_crown" },
                "favoriteEmote": "shadowmancer_full:shadow_bow",
                "hideOtherEmotes": false,
                "auditHistory": ["legacy-unlock"]
              }
            }
            """.formatted(bob), StandardCharsets.UTF_8);
        PlayerWardrobeStore wardrobe = new PlayerWardrobeStore(wardrobeFile);
        wardrobe.load();
        assertTrue(wardrobe.hasEmote(bob, "shadowmancer_full:shadow_bow"));
        assertTrue(wardrobe.hasCosmetic(bob, "shadowmancer_full:shadow_crown"));
        assertTrue(wardrobe.getProfile(bob).loadouts().isEmpty());

        // 3. Diff legacy v0.4.1 build straight to v1.0.0 build with standalone model + shadowmancer_full
        Path packsDir = tmp.resolve("packs");
        Files.createDirectories(packsDir);
        Path shadowSrc = Files.isDirectory(Path.of("../fixtures/packs/shadowmancer_full"))
            ? Path.of("../fixtures/packs/shadowmancer_full")
            : Path.of("fixtures/packs/shadowmancer_full");
        Path autoSrc = Files.isDirectory(Path.of("../fixtures/showcase_packs/standalone_automaton"))
            ? Path.of("../fixtures/showcase_packs/standalone_automaton")
            : Path.of("fixtures/showcase_packs/standalone_automaton");
        copyDir(shadowSrc, packsDir.resolve("shadowmancer_full"));
        copyDir(autoSrc, packsDir.resolve("standalone_automaton"));

        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.verifiedRange("1.21.4-26.4.1", MinecraftPackFormats.FORMAT_1_21_4, MinecraftPackFormats.FORMAT_26_4),
            DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult v1Result = builder.build(packsDir, tmp.resolve("imports"), "b-v100");
        assertTrue(v1Result.success(), () -> v1Result.validation().formatReport());

        BuildStore store = new BuildStore(tmp.resolve("builds"));
        BuildStore.StoredBuild v1Build = store.saveStaged("b-v100", v1Result);
        Path legacyZip = tmp.resolve("legacy.zip");
        Files.write(legacyZip, v1Result.zipBytes());
        BuildManifest legacyManifest = new BuildManifest(
            "0.1.0", "b-legacy-041", "1.21.4", 46, 46, 46,
            v1Result.manifest().zipSha256(), v1Result.manifest().zipSha1(),
            v1Result.manifest().zipSizeBytes(), v1Result.manifest().entryCount(),
            Map.of(), Map.of()
        );
        BuildStore.StoredBuild legacyStored = new BuildStore.StoredBuild(
            "b-legacy-041", tmp, legacyZip, legacyManifest, legacySnap
        );

        BuildDiffCalculator.BuildDiff upgradeDiff = BuildDiffCalculator.diff(legacyStored, v1Build);
        assertTrue(upgradeDiff.hasChanges());
        assertFalse(upgradeDiff.sectionDiffs().get("models").added().isEmpty());
        assertFalse(upgradeDiff.sectionDiffs().get("bosses").added().isEmpty());
        assertFalse(upgradeDiff.sectionDiffs().get("pets").added().isEmpty());
        assertFalse(upgradeDiff.sectionDiffs().get("mounts").added().isEmpty());

        PetCollectionStore petStore = new PetCollectionStore(tmp.resolve("data/pets.json"));
        petStore.load();
        MountOwnershipStore mountStore = new MountOwnershipStore(tmp.resolve("data/mounts.json"));
        mountStore.load();
        assertTrue(mountStore.getState(bob).unlockedMounts().isEmpty());

        UpgradeReadinessAnalyzer.UpgradeReadinessReport review = UpgradeReadinessAnalyzer.analyze(
            upgradeDiff, v1Build.snapshot(), wardrobe, petStore
        );
        assertFalse(review.hasBlockers(), () -> review.formatSummary());

        // Test UpgradeReadinessAnalyzer blocker for missing default animation
        BbModelDefinition badAnimModel = new BbModelDefinition(
            dev.mythicassets.core.model.AssetId.parse("test:bad"),
            "models/bb/bad.bbmodel",
            BbModelDefinition.RendererMode.STANDALONE,
            1.0,
            Map.of(),
            "missing_idle",
            List.of("root"),
            List.of("walk"),
            List.of("mesh unsupported")
        );
        AssetRegistrySnapshot badSnap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(badAnimModel.id().asString(), badAnimModel)
        );
        UpgradeReadinessAnalyzer.UpgradeReadinessReport badReview = UpgradeReadinessAnalyzer.analyze(
            upgradeDiff, badSnap, wardrobe, petStore
        );
        assertTrue(badReview.hasBlockers());
        assertTrue(badReview.needsPreview().stream().anyMatch(s -> s.contains("chưa hỗ trợ")));
    }

    private static void copyDir(Path src, Path dst) throws IOException {
        try (var stream = Files.walk(src)) {
            for (Path p : stream.toList()) {
                Path target = dst.resolve(src.relativize(p));
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target);
                }
            }
        }
    }
}
