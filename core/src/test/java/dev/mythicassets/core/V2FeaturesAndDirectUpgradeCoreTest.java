package dev.mythicassets.core;

import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.effect.EffectSamplePlanner;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.core.zip.DeterministicPackBuilder;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class V2FeaturesAndDirectUpgradeCoreTest {

    @Test
    void effectSamplePlannerSupportsUpgradeFloatingTextAndCinematicCue() {
        EffectDefinition upgrade = new EffectDefinition(
            AssetId.parse("d:u"), EffectDefinition.EffectType.UPGRADE, "END_ROD", "#FBBF24",
            1.5, 4.0, 0.1, 1.0, 20, 16, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 28.0, EffectDefinition.ReducedEffectSpec.DEFAULT, "p", null, false
        );
        EffectDefinition floating = new EffectDefinition(
            AssetId.parse("d:f"), EffectDefinition.EffectType.FLOATING_TEXT, "END_ROD", "#FFFFFF",
            2.0, 4.0, 0.1, 1.0, 20, 10, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 24.0, EffectDefinition.ReducedEffectSpec.DEFAULT, "p", "Hello", false
        );
        EffectDefinition cinematic = new EffectDefinition(
            AssetId.parse("d:c"), EffectDefinition.EffectType.CINEMATIC_CUE, "DUST", "#38BDF8",
            3.0, 4.0, 0.1, 1.0, 24, 20, null, 1f, 1f, null,
            EffectDefinition.EffectAudience.ALL, 40.0, EffectDefinition.ReducedEffectSpec.DEFAULT, "p", null, true
        );

        assertEquals(16, EffectSamplePlanner.sample(upgrade, 0, 0, 1, 0.5, false).size());
        assertTrue(EffectSamplePlanner.sample(upgrade, 0, 0, 1, 0.5, true).size() < 16);
        assertEquals(10, EffectSamplePlanner.sample(floating, 0, 0, 1, 0.5, false).size());
        assertEquals(4, EffectSamplePlanner.sample(floating, 0, 0, 1, 0.5, true).size());
        assertTrue(EffectSamplePlanner.sample(cinematic, 0, 0, 1, 0.5, false).size() > 12);
        assertTrue(EffectSamplePlanner.sample(cinematic, 0, 0, 1, 0.5, true).size() >= 6);
        assertEquals("Hello", floating.text());
        assertTrue(cinematic.allowScreenShake());
    }

    @Test
    void emoteCosmeticPetMountV2RecordsEnforceBoundsAndInvariants() {
        EmoteDefinition group = new EmoteDefinition(
            AssetId.parse("d:grp"), "Group", "anim", 40, true, 1000L, null, null, "h",
            List.of(), false, false, 4.0, "p", true, 50, " Social "
        );
        assertEquals(16, group.maxParticipants());
        assertEquals("social", group.category());

        CosmeticDefinition wings = new CosmeticDefinition(
            AssetId.parse("d:wings"), "Wings", CosmeticDefinition.CosmeticSlot.BACK, AssetId.parse("d:item"),
            "h", true, List.of(), false, "p", "Festival", CosmeticDefinition.GrantType.TIMED, 3600L, true
        );
        assertFalse(wings.grantsFlight());
        assertTrue(wings.animatedWings());
        assertEquals("festival", wings.category());
        assertEquals(CosmeticDefinition.GrantType.TIMED, wings.grantType());

        PetDefinition pet = new PetDefinition(
            AssetId.parse("d:fox"), "Fox", null, "FOX", List.of("amber"), false, 3.0, 12.0,
            null, null, "h", List.of(), true, "p", Map.of(3, "glow"), true
        );
        assertEquals("glow", pet.bondMilestones().get(3));
        assertTrue(pet.utilityWaypointPing());

        MountDefinition fly = new MountDefinition(
            AssetId.parse("d:grif"), "Griffin", null, "PARROT", 0.4, 0.8, 1.0, 2.0,
            0, null, null, "h", List.of(), List.of(), false, "p",
            MountDefinition.MountType.FLY, 99, List.of("sky")
        );
        assertEquals(256, fly.maxHeightY());
        assertEquals(4, fly.maxPassengers());
        assertEquals(MountDefinition.MountType.FLY, fly.mountType());
        assertEquals(MountDefinition.MountType.LAND, MountDefinition.MountType.parse(null));
    }

    @Test
    void wardrobeStoreSupportsMultiFavoritesTimedExpiryTransferAndFiltering(@TempDir Path tmp) throws IOException {
        PlayerWardrobeStore store = new PlayerWardrobeStore(tmp.resolve("wardrobe.json"));
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        // Multi-slot favorite emotes (max 6)
        for (int i = 1; i <= 7; i++) {
            boolean ok = store.addFavoriteEmote(alice, "demo:em" + i);
            assertEquals(i <= 6, ok);
        }
        assertFalse(store.addFavoriteEmote(alice, "demo:em1"));
        assertTrue(store.removeFavoriteEmote(alice, "demo:em1"));
        assertEquals("demo:em2", store.getProfile(alice).favoriteEmote());
        store.setFavoriteEmote(alice, "demo:em2");
        store.setFavoriteEmote(alice, null);
        assertFalse(store.removeFavoriteEmote(UUID.randomUUID(), "demo:em2"));

        // Timed expiry & prune
        store.unlockCosmeticTimed(alice, "demo:temp_wings", 1000L, "trial");
        store.equipCosmetic(alice, CosmeticDefinition.CosmeticSlot.BACK, "demo:temp_wings");
        assertTrue(store.isCosmeticActive(alice, "demo:temp_wings", 500L));
        assertFalse(store.isCosmeticActive(alice, "demo:temp_wings", 1500L));
        List<String> expired = store.pruneExpiredCosmetics(alice, 1500L);
        assertEquals(List.of("demo:temp_wings"), expired);
        assertFalse(store.hasCosmetic(alice, "demo:temp_wings"));
        assertTrue(store.getProfile(alice).equippedCosmetics().isEmpty());

        // Transferable vs soulbound
        store.unlockCosmeticTimed(alice, "demo:trade_hat", 5000L, "drop");
        assertFalse(store.transferCosmetic(alice, bob, "demo:trade_hat", false));
        assertTrue(store.transferCosmetic(alice, bob, "demo:trade_hat", true));
        assertFalse(store.hasCosmetic(alice, "demo:trade_hat"));
        assertTrue(store.isCosmeticActive(bob, "demo:trade_hat", 2000L));

        // Filter API
        CosmeticDefinition c1 = new CosmeticDefinition(
            AssetId.parse("demo:trade_hat"), "Hat", CosmeticDefinition.CosmeticSlot.HEAD, AssetId.parse("demo:i"),
            "h", true, List.of(), true, "p", "festival", CosmeticDefinition.GrantType.TIMED, 100L, false
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of("demo:trade_hat", c1)
        );
        assertEquals(1, store.filterCosmetics(snap, bob, "festival", CosmeticDefinition.CosmeticSlot.HEAD, true, 2000L).size());
        assertEquals(0, store.filterCosmetics(snap, alice, "festival", null, true, 2000L).size());
        assertEquals(0, store.filterCosmetics(snap, bob, "winter", null, null, 2000L).size());
    }

    @Test
    void petCollectionStoreSupportsSleepHideOthersAndMilestones(@TempDir Path tmp) throws IOException {
        Path file = tmp.resolve("pets.json");
        PetCollectionStore store = new PetCollectionStore(file);
        UUID p = UUID.randomUUID();
        store.unlockPet(p, "demo:fox", "amber");
        store.setMode(p, PetCollectionStore.PetMode.SLEEP);
        store.setHideOtherPets(p, true);
        assertTrue(store.unlockMilestone(p, "demo:fox:lv3:glow"));
        assertFalse(store.unlockMilestone(p, "demo:fox:lv3:glow"));
        assertFalse(store.unlockMilestone(p, " "));
        store.save();

        PetCollectionStore reloaded = new PetCollectionStore(file);
        reloaded.load();
        var st = reloaded.getState(p);
        assertEquals(PetCollectionStore.PetMode.SLEEP, st.mode());
        assertTrue(st.hideOtherPets());
        assertTrue(st.unlockedMilestones().contains("demo:fox:lv3:glow"));
    }

    @Test
    void legacyV041V090V100JsonSnapshotsUpgradeDirectlyToV200(@TempDir Path tmp) throws IOException {
        // v0.4.1 legacy registry.json (items only)
        String v041 = """
            {"manifest":{"toolVersion":"0.4.1","buildId":"b-041","targetClientVersion":"1.21.4","packFormat":46,"zipSha256":"00","zipSha1":"00","zipSizeBytes":128,"entryCount":1},"items":{}}
            """;
        AssetRegistrySnapshot s041 = AssetRegistrySnapshot.fromJson(v041);
        assertTrue(s041.entities().isEmpty());
        assertTrue(s041.packMeta().isEmpty());

        // v0.9.0 legacy wardrobe.json (no favoriteEmotes, no cosmeticExpiryEpochMs)
        Path wardrobeFile = tmp.resolve("wardrobe-v090.json");
        UUID u = UUID.randomUUID();
        Files.writeString(wardrobeFile, "{\"" + u + "\":{\"unlockedEmotes\":[\"d:bow\"],\"favoriteEmote\":\"d:bow\",\"unlockedCosmetics\":[\"d:crown\"]}}");
        PlayerWardrobeStore ws = new PlayerWardrobeStore(wardrobeFile);
        ws.load();
        assertEquals(List.of("d:bow"), ws.getProfile(u).favoriteEmotes());
        assertTrue(ws.isCosmeticActive(u, "d:crown", System.currentTimeMillis()));

        // v1.0.0 legacy pets.json (no hideOtherPets, no unlockedMilestones)
        Path petsFile = tmp.resolve("pets-v100.json");
        Files.writeString(petsFile, "{\"" + u + "\":{\"ownedPets\":{\"d:fox\":{\"petId\":\"d:fox\",\"variant\":\"amber\"}},\"mode\":\"FOLLOW\"}}");
        PetCollectionStore ps = new PetCollectionStore(petsFile);
        ps.load();
        assertFalse(ps.getState(u).hideOtherPets());
        assertTrue(ps.getState(u).unlockedMilestones().isEmpty());

        // Legacy mounts.json loads cleanly
        Path mountsFile = tmp.resolve("mounts-v100.json");
        Files.writeString(mountsFile, "{\"" + u + "\":{\"unlockedMounts\":[\"d:wolf\"]}}");
        MountOwnershipStore ms = new MountOwnershipStore(mountsFile);
        ms.load();
        assertTrue(ms.hasMount(u, "d:wolf"));
    }

    @Test
    void allThreeShowcasePacksBuildCleanlyForV200() {
        Path packsRoot = Path.of("..", "fixtures", "showcase_packs").toAbsolutePath().normalize();
        if (!Files.isDirectory(packsRoot)) {
            packsRoot = Path.of("fixtures", "showcase_packs").toAbsolutePath().normalize();
        }
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.verifiedRange("26.4.1", 46, 104, "v2 showcase"),
            m -> m != null && !m.isBlank(),
            dev.mythicassets.core.zip.ZipSafetyLimits.DEFAULT
        );
        DeterministicPackBuilder.BuildResult res = builder.build(packsRoot, null, "b-v2-showcase");
        assertTrue(res.success(), () -> res.validation().formatReport());
        AssetRegistrySnapshot snap = res.snapshot();
        assertTrue(snap.packMeta().size() >= 3);
        assertTrue(snap.entities().containsKey("lantern_festival:lantern_greeter"));
        assertTrue(snap.entities().containsKey("standalone_automaton:automaton_gate"));
        assertTrue(snap.entities().containsKey("standalone_automaton:automaton_morph"));
        assertTrue(snap.emotes().get("lantern_festival:guild_photo").groupPose());
        assertTrue(snap.cosmetics().get("lantern_festival:festival_wings").animatedWings());
        assertFalse(snap.cosmetics().get("lantern_festival:festival_wings").grantsFlight());
        assertEquals(3, snap.mounts().get("sunset_raceway:sunset_carriage").maxPassengers());
        assertEquals(MountDefinition.MountType.FLY, snap.mounts().get("sunset_raceway:sky_griffin").mountType());
        assertNotNull(snap.effects().get("lantern_festival:festival_banner"));
        assertNotNull(snap.effects().get("sunset_raceway:trophy_upgrade"));
        assertNotNull(snap.effects().get("standalone_automaton:phase_cinematic"));
    }
}
