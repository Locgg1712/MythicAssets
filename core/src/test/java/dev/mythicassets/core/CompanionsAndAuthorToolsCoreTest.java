package dev.mythicassets.core;

import dev.mythicassets.core.author.PackScaffolder;
import dev.mythicassets.core.author.UpgradeReadinessAnalyzer;
import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.companion.SafeDismountPlanner;
import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.core.storage.BuildDiffCalculator;
import dev.mythicassets.core.storage.BuildStore;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
import dev.mythicassets.core.zip.ZipSafetyLimits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class CompanionsAndAuthorToolsCoreTest {

    @Test
    void wardrobeLoadoutsAndIdRemappingPersistCorrectly(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("wardrobe.json");
        PlayerWardrobeStore store = new PlayerWardrobeStore(file);
        UUID player = UUID.randomUUID();

        store.unlockEmote(player, "shadow:bow", "boss");
        store.unlockCosmetic(player, "shadow:crown", "boss");
        store.unlockCosmetic(player, "shadow:cape", "event");
        store.equipCosmetic(player, CosmeticDefinition.CosmeticSlot.HEAD, "shadow:crown");
        store.equipCosmetic(player, CosmeticDefinition.CosmeticSlot.BACK, "shadow:cape");
        store.setFavoriteEmote(player, "shadow:bow");

        var saved = store.saveLoadout(player, "lobby_set", "lobby");
        assertEquals("lobby_set", saved.name());
        assertEquals("lobby", saved.context());
        assertEquals("shadow:crown", saved.equippedCosmetics().get(CosmeticDefinition.CosmeticSlot.HEAD));

        // Unequip and apply loadout back
        store.unequipSlot(player, CosmeticDefinition.CosmeticSlot.HEAD);
        assertTrue(store.applyLoadout(player, "lobby_set").isPresent());
        assertEquals("shadow:crown", store.getProfile(player).equippedCosmetics().get(CosmeticDefinition.CosmeticSlot.HEAD));

        // Remap cosmetic & emote IDs across unlocks, equipped, favorite, and loadouts
        assertEquals(1, store.remapCosmeticId("shadow:crown", "ice:crown"));
        assertEquals(1, store.remapEmoteId("shadow:bow", "ice:bow"));
        assertEquals(0, store.remapCosmeticId("ice:crown", "ice:crown"));
        store.save();

        PlayerWardrobeStore reloaded = new PlayerWardrobeStore(file);
        reloaded.load();
        var profile = reloaded.getProfile(player);
        assertTrue(profile.unlockedCosmetics().contains("ice:crown"));
        assertFalse(profile.unlockedCosmetics().contains("shadow:crown"));
        assertEquals("ice:crown", profile.equippedCosmetics().get(CosmeticDefinition.CosmeticSlot.HEAD));
        assertEquals("ice:bow", profile.favoriteEmote());
        assertEquals("ice:crown", reloaded.getLoadout(player, "lobby_set").orElseThrow().equippedCosmetics().get(CosmeticDefinition.CosmeticSlot.HEAD));
        assertEquals("ice:bow", reloaded.getLoadout(player, "lobby_set").orElseThrow().favoriteEmote());
        assertTrue(reloaded.deleteLoadout(player, "lobby_set"));
        assertFalse(reloaded.deleteLoadout(player, "lobby_set"));
    }

    @Test
    void petAndMountStoresPersistAndSafeDismountAvoidsHazards(@TempDir Path tempDir) throws IOException {
        Path petFile = tempDir.resolve("pets.json");
        PetCollectionStore petStore = new PetCollectionStore(petFile);
        UUID p = UUID.randomUUID();
        assertTrue(petStore.unlockPet(p, "shadow:void_raven", "obsidian"));
        assertFalse(petStore.unlockPet(p, "shadow:void_raven", "amethyst"));
        assertTrue(petStore.renamePet(p, "shadow:void_raven", "Corvus"));
        assertTrue(petStore.setVariant(p, "shadow:void_raven", "amethyst"));
        petStore.setActivePet(p, "shadow:void_raven");
        petStore.setMode(p, PetCollectionStore.PetMode.SHOULDER);
        petStore.save();

        PetCollectionStore petReloaded = new PetCollectionStore(petFile);
        petReloaded.load();
        var st = petReloaded.getState(p);
        assertEquals("shadow:void_raven", st.activePetId());
        assertEquals(PetCollectionStore.PetMode.SHOULDER, st.mode());
        assertEquals("Corvus", st.ownedPets().get("shadow:void_raven").customName());
        assertEquals("amethyst", st.ownedPets().get("shadow:void_raven").variant());
        assertTrue(petReloaded.findMissingAfterUpgrade(AssetRegistrySnapshot.empty()).hasMissing());

        Path mountFile = tempDir.resolve("mounts.json");
        MountOwnershipStore mountStore = new MountOwnershipStore(mountFile);
        assertTrue(mountStore.unlockMount(p, "shadow:duskfang"));
        assertTrue(mountStore.hasMount(p, "SHADOW:DUSKFANG"));
        mountStore.setLastActiveMount(p, "shadow:duskfang");
        mountStore.recordLastSafePosition(p, new MountOwnershipStore.SafePosition("world", 10.5, 64.0, -5.5, 90f, 0f));
        mountStore.save();

        MountOwnershipStore mountReloaded = new MountOwnershipStore(mountFile);
        mountReloaded.load();
        assertEquals("shadow:duskfang", mountReloaded.getState(p).lastActiveMountId());
        assertEquals(10.5, mountReloaded.getState(p).lastSafePosition().x());

        // SafeDismountPlanner: origin (0,64,0) is lava floor, (1,64,0) has solid safe floor and headroom
        SafeDismountPlanner.BlockOccupancy world = new SafeDismountPlanner.BlockOccupancy() {
            @Override public boolean isSolid(int x, int y, int z) { return y <= 63 || (x == -1 && y == 64 && z == 0); }
            @Override public boolean isHazardous(int x, int y, int z) { return x == 0 && z == 0 && y == 63; }
        };
        assertFalse(SafeDismountPlanner.hasSpawnClearance(0, 64, 0, 2.0, world));
        assertTrue(SafeDismountPlanner.hasSpawnClearance(1, 64, 0, 2.0, world));
        assertFalse(SafeDismountPlanner.hasSpawnClearance(-1, 64, 0, 2.0, world));
        var spot = SafeDismountPlanner.findSafeDismount(0, 64, 0, 2, world);
        assertTrue(spot.isPresent());
        assertFalse(spot.get().x() == 0 && spot.get().z() == 0);
        assertTrue(SafeDismountPlanner.exceedsHeightLimit(205.0, 200));
        assertFalse(SafeDismountPlanner.exceedsHeightLimit(180.0, 200));
        assertFalse(SafeDismountPlanner.exceedsHeightLimit(500.0, 0));
    }

    @Test
    void packScaffolderBuildsAllFourTemplatesCleanly(@TempDir Path tempDir) {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        for (PackScaffolder.TemplateType type : PackScaffolder.TemplateType.values()) {
            Path packsRoot = tempDir.resolve("packs-" + type.name().toLowerCase());
            String name = "demo_" + type.name().toLowerCase();
            var res = PackScaffolder.scaffold(packsRoot, name, type);
            assertTrue(res.created(), res.message());
            // Reject duplicate overwrite
            assertFalse(PackScaffolder.scaffold(packsRoot, name, type).created());
            // Every generated starter pack must build cleanly
            var buildRes = builder.build(packsRoot, tempDir.resolve("imports-" + type.name()), "b1");
            assertTrue(buildRes.success(), () -> type + " failed: " + buildRes.validation().formatReport());
        }
        assertFalse(PackScaffolder.scaffold(tempDir, "BAD NAME!", PackScaffolder.TemplateType.EFFECT).created());
    }

    @Test
    void builderValidatesPetsMountsAndUpgradeReadinessAnalyzerFlagsBlockers(@TempDir Path tempDir) throws IOException {
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        Path badPacks = tempDir.resolve("bad-packs");
        Path badDir = badPacks.resolve("bad");
        Files.createDirectories(badDir);
        Files.writeString(badDir.resolve("pack.yml"), """
            schema: 1
            namespace: bad
            pets:
              p1:
                summon_effect: missing_fx
            mounts:
              m1:
                summon_effect: missing_fx2
            """);
        var badRes = builder.build(badPacks, tempDir.resolve("imports"), "b-bad");
        assertFalse(badRes.success());
        assertTrue(badRes.validation().issues().stream().anyMatch(i -> ErrorCodes.E_PET_INVALID.equals(i.code())));
        assertTrue(badRes.validation().issues().stream().anyMatch(i -> ErrorCodes.E_MOUNT_INVALID.equals(i.code())));

        // UpgradeReadinessAnalyzer catches removed owned cosmetics/pets
        Path goodPacks = tempDir.resolve("good-packs");
        assertTrue(PackScaffolder.scaffold(goodPacks, "season1", PackScaffolder.TemplateType.COMPANION).created());
        BuildStore store = new BuildStore(tempDir.resolve("builds"));
        var b1 = store.saveStaged("b1", builder.build(goodPacks, tempDir.resolve("imports"), "b1"));

        Path season2Packs = tempDir.resolve("good-packs-2");
        assertTrue(PackScaffolder.scaffold(season2Packs, "season1", PackScaffolder.TemplateType.EFFECT).created());
        var b2 = store.saveStaged("b2", builder.build(season2Packs, tempDir.resolve("imports"), "b2"));

        var diff = BuildDiffCalculator.diff(b1, b2);
        assertEquals(List.of("season1:sample_pet"), diff.sectionDiffs().get("pets").removed());
        assertEquals(List.of("season1:sample_mount"), diff.sectionDiffs().get("mounts").removed());

        PlayerWardrobeStore wStore = new PlayerWardrobeStore(null);
        PetCollectionStore pStore = new PetCollectionStore(null);
        UUID u = UUID.randomUUID();
        wStore.unlockCosmetic(u, "old:missing_crown", "boss");
        pStore.unlockPet(u, "season1:sample_pet", "obsidian");

        var report = UpgradeReadinessAnalyzer.analyze(diff, b2.snapshot(), wStore, pStore);
        assertTrue(report.hasBlockers());
        assertFalse(report.ready().isEmpty());
        assertFalse(report.unverified().isEmpty());
        String text = report.formatSummary();
        assertTrue(text.contains("Có thể áp dụng"));
        assertTrue(text.contains("Đang chặn phát hành"));
        assertTrue(text.contains("Chưa xác nhận"));

        // JSON round-trip preserves pets & mounts
        PetDefinition pet = new PetDefinition(AssetId.parse("demo:raven"), "Raven", "raven", "PARROT", List.of("dark"), true, 3, 16, null, null, "hint", List.of(), true, "pack.yml");
        MountDefinition mount = new MountDefinition(AssetId.parse("demo:wolf"), "Wolf", "wolf", "WOLF", 0.34, 0.6, 1.0, 2.0, 200, null, null, "hint", List.of(), List.of(), false, "pack.yml");
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(),
            Map.of("demo:raven", pet), Map.of("demo:wolf", mount)
        );
        var rt = AssetRegistrySnapshot.fromJson(snap.toJson());
        assertEquals(1, rt.pets().size());
        assertEquals(1, rt.mounts().size());
        assertTrue(pet.supportsVariant("DARK"));
        assertFalse(pet.supportsVariant("white"));
    }

    @Test
    void edgeCasesForCompanionsAndUpgradeReadinessAreHandled(@TempDir Path tempDir) throws IOException {
        // PetCollectionStore edge cases: missing/blank files, null guards, invalid mode, unowned mutations
        Path missingPets = tempDir.resolve("missing-pets.json");
        PetCollectionStore petStore = new PetCollectionStore(missingPets);
        petStore.load();
        Files.writeString(missingPets, "   ");
        petStore.load();
        assertEquals(PetCollectionStore.PlayerPetState.EMPTY, petStore.getState(null));
        UUID unknown = UUID.randomUUID();
        assertEquals(PetCollectionStore.PlayerPetState.EMPTY, petStore.getState(unknown));
        assertFalse(petStore.hasPet(null, "p"));
        assertFalse(petStore.hasPet(unknown, null));
        assertFalse(petStore.renamePet(null, "p", "n"));
        assertFalse(petStore.renamePet(unknown, null, "n"));
        assertFalse(petStore.renamePet(unknown, "p", "n"));
        assertFalse(petStore.setVariant(null, "p", "v"));
        assertFalse(petStore.setVariant(unknown, null, "v"));
        assertFalse(petStore.setVariant(unknown, "p", "v"));
        petStore.setActivePet(unknown, "   ");
        petStore.setMode(unknown, null);
        assertEquals(PetCollectionStore.PetMode.FOLLOW, petStore.getState(unknown).mode());
        petStore.save(); // writes valid JSON
        Path badModePets = tempDir.resolve("bad-mode-pets.json");
        Files.writeString(badModePets, "{\"" + unknown + "\":{\"ownedPets\":{\"a:b\":{\"petId\":\"a:b\",\"customName\":\"  \",\"variant\":\"  \"}},\"activePetId\":\"  \",\"mode\":\"INVALID_MODE\"}}");
        PetCollectionStore badModeStore = new PetCollectionStore(badModePets);
        badModeStore.load();
        assertEquals(PetCollectionStore.PetMode.FOLLOW, badModeStore.getState(unknown).mode());
        assertFalse(badModeStore.findMissingAfterUpgrade(null).missingPets().isEmpty());
        assertEquals(null, badModeStore.getState(unknown).activePetId());
        assertEquals("default", badModeStore.getState(unknown).ownedPets().get("a:b").variant());
        assertEquals(null, badModeStore.getState(unknown).ownedPets().get("a:b").customName());

        // MountOwnershipStore edge cases
        Path missingMounts = tempDir.resolve("missing-mounts.json");
        MountOwnershipStore mountStore = new MountOwnershipStore(missingMounts);
        mountStore.load();
        Files.writeString(missingMounts, "  ");
        mountStore.load();
        assertEquals(MountOwnershipStore.PlayerMountState.EMPTY, mountStore.getState(null));
        assertEquals(MountOwnershipStore.PlayerMountState.EMPTY, mountStore.getState(unknown));
        assertFalse(mountStore.hasMount(null, "m"));
        assertFalse(mountStore.hasMount(unknown, null));
        mountStore.recordLastSafePosition(unknown, null);
        mountStore.setLastActiveMount(unknown, "  ");
        assertEquals(null, mountStore.getState(unknown).lastActiveMountId());
        assertEquals("world", new MountOwnershipStore.SafePosition("  ", 0, 64, 0, 0, 0).worldName());
        assertTrue(mountStore.unlockMount(unknown, "demo:wolf"));
        assertFalse(mountStore.unlockMount(unknown, "demo:wolf"));

        // SafeDismountPlanner edge cases
        assertFalse(SafeDismountPlanner.hasSpawnClearance(0, 64, 0, 2.0, null));
        assertTrue(SafeDismountPlanner.findSafeDismount(0, 64, 0, 2, null).isEmpty());
        SafeDismountPlanner.BlockOccupancy airOnly = new SafeDismountPlanner.BlockOccupancy() {
            @Override public boolean isSolid(int x, int y, int z) { return false; }
            @Override public boolean isHazardous(int x, int y, int z) { return false; }
        };
        assertFalse(SafeDismountPlanner.hasSpawnClearance(0, 64, 0, Double.NaN, airOnly));
        assertTrue(SafeDismountPlanner.findSafeDismount(0, 64, 0, 2, airOnly).isEmpty());
        SafeDismountPlanner.BlockOccupancy safeFlat = new SafeDismountPlanner.BlockOccupancy() {
            @Override public boolean isSolid(int x, int y, int z) { return y <= 63; }
            @Override public boolean isHazardous(int x, int y, int z) { return false; }
        };
        assertTrue(SafeDismountPlanner.hasSpawnClearance(0, 64, 0, Double.POSITIVE_INFINITY, safeFlat));
        assertEquals(new SafeDismountPlanner.BlockPos(0, 64, 0),
            SafeDismountPlanner.findSafeDismount(0, 64, 0, -1, safeFlat).orElseThrow());
        SafeDismountPlanner.BlockOccupancy headHazard = new SafeDismountPlanner.BlockOccupancy() {
            @Override public boolean isSolid(int x, int y, int z) { return y <= 63; }
            @Override public boolean isHazardous(int x, int y, int z) { return y == 65; }
        };
        assertFalse(SafeDismountPlanner.hasSpawnClearance(0, 64, 0, 2.0, headHazard));
        assertTrue(SafeDismountPlanner.findSafeDismount(0, 64, 0, 1, headHazard).isEmpty());

        // UpgradeReadinessAnalyzer edge cases: null args + modified model/effects/pets + clean empty sections
        var emptyReport = UpgradeReadinessAnalyzer.analyze(null, null, null, null);
        assertFalse(emptyReport.hasBlockers());
        assertTrue(emptyReport.formatSummary().contains("(none)"));
        assertTrue(emptyReport.formatSummary().contains("(không có)"));

        var diffWithChanges = new BuildDiffCalculator.BuildDiff(
            "b1", "b2",
            List.of("demo:new_item"),
            List.of(),
            List.of(new BuildDiffCalculator.ItemChange("demo:sword", List.of("model"), false)),
            Map.of(
                "effects", new BuildDiffCalculator.SectionDiff(List.of("demo:fx_a"), List.of(), List.of("demo:fx_b")),
                "pets", new BuildDiffCalculator.SectionDiff(List.of(), List.of(), List.of("demo:raven")),
                "mounts", new BuildDiffCalculator.SectionDiff(List.of(), List.of(), List.of())
            ),
            List.of(),
            List.of(),
            List.of(),
            0L,
            List.of()
        );
        var bossNoAttack = new dev.mythicassets.core.model.BossDefinition(
            AssetId.parse("demo:boss"), "Boss", "boss_model", null, "ZOMBIE",
            false, false, null, List.of(), List.of(), null, "pack.yml"
        );
        AssetRegistrySnapshot snapWithBoss = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of("demo:boss", bossNoAttack),
            Map.of(), Map.of(), Map.of(), Map.of()
        );
        var detailed = UpgradeReadinessAnalyzer.analyze(diffWithChanges, snapWithBoss, new PlayerWardrobeStore(null), new PetCollectionStore(null));
        assertTrue(detailed.hasBlockers());
        assertTrue(detailed.ready().stream().anyMatch(s -> s.contains("item mới")));
        assertTrue(detailed.ready().stream().anyMatch(s -> s.contains("giữ nguyên ID")));
        assertTrue(detailed.ready().stream().anyMatch(s -> s.contains("effect")));
        assertTrue(detailed.needsPreview().stream().anyMatch(s -> s.contains("model/texture")));
        assertTrue(detailed.needsPreview().stream().anyMatch(s -> s.contains("pet thay đổi")));
        assertTrue(detailed.blocking().stream().anyMatch(s -> s.contains("fallback mob")));

        // PackScaffolder null/blank checks
        assertFalse(PackScaffolder.scaffold(tempDir, "   ", PackScaffolder.TemplateType.EFFECT).created());
        assertFalse(PackScaffolder.scaffold(null, "demo", PackScaffolder.TemplateType.EFFECT).created());
    }
}
