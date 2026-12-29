package dev.mythicassets.core;

import dev.mythicassets.core.loader.DefaultMaterialCatalog;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.ErrorCodes;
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
class WardrobeAndCosmeticsCoreTest {

    @Test
    void wardrobeStorePersistsUnlocksConflictsFavoritesAndUpgradeAudits(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("wardrobe.json");
        PlayerWardrobeStore store = new PlayerWardrobeStore(file);
        UUID player = UUID.randomUUID();

        assertTrue(store.unlockEmote(player, "shadow:bow", "boss_defeat"));
        assertFalse(store.unlockEmote(player, "shadow:bow", "duplicate"));
        assertTrue(store.hasEmote(player, "SHADOW:BOW"));

        assertTrue(store.unlockCosmetic(player, "shadow:crown", "boss_defeat"));
        assertTrue(store.unlockCosmetic(player, "shadow:halo", "event"));
        assertFalse(store.unlockCosmetic(player, "shadow:crown", "dup"));
        assertTrue(store.hasCosmetic(player, "shadow:crown"));

        assertTrue(store.equipCosmetic(player, CosmeticDefinition.CosmeticSlot.HEAD, "shadow:crown").isEmpty());
        var replaced = store.equipCosmetic(player, CosmeticDefinition.CosmeticSlot.HEAD, "shadow:halo");
        assertTrue(replaced.isPresent());
        assertEquals("shadow:crown", replaced.get());

        store.setFavoriteEmote(player, "shadow:bow");
        store.setHideOtherEmotes(player, true);
        store.save();

        PlayerWardrobeStore reloaded = new PlayerWardrobeStore(file);
        reloaded.load();
        var profile = reloaded.getProfile(player);
        assertEquals("shadow:bow", profile.favoriteEmote());
        assertTrue(profile.hideOtherEmotes());
        assertEquals("shadow:halo", profile.equippedCosmetics().get(CosmeticDefinition.CosmeticSlot.HEAD));
        assertTrue(profile.auditHistory().size() >= 4);

        // Upgrade audit flags missing IDs without deleting unlocks
        AssetRegistrySnapshot emptySnap = AssetRegistrySnapshot.empty();
        var audit = reloaded.findMissingAfterUpgrade(emptySnap);
        assertTrue(audit.hasMissing());
        assertEquals(1, audit.affectedProfiles());
        assertTrue(audit.missingEmotes().contains("shadow:bow"));
        assertTrue(audit.missingCosmetics().contains("shadow:crown"));
        assertTrue(audit.missingCosmetics().contains("shadow:halo"));
        assertTrue(reloaded.hasEmote(player, "shadow:bow"));

        assertEquals("shadow:halo", reloaded.unequipSlot(player, CosmeticDefinition.CosmeticSlot.HEAD).orElse(null));
        assertTrue(reloaded.unequipSlot(player, CosmeticDefinition.CosmeticSlot.HEAD).isEmpty());
    }

    @Test
    void builderValidatesEmoteAndCosmeticRefsAndDiffsNewSections(@TempDir Path tempDir) throws IOException {
        Path badPacks = tempDir.resolve("bad-packs");
        Path badDir = badPacks.resolve("bad");
        Files.createDirectories(badDir);
        Files.writeString(badDir.resolve("pack.yml"), """
            schema: 1
            namespace: bad
            emotes:
              e1:
                preview_effect: missing_fx
            cosmetics:
              c1:
                slot: HEAD
                item: missing_item
              c2:
                slot: INVALID_SLOT
                item: missing_item
            """);
        DeterministicPackBuilder builder = new DeterministicPackBuilder(
            PackFormatConfig.UNVERIFIED, DefaultMaterialCatalog.INSTANCE, ZipSafetyLimits.DEFAULT
        );
        var badRes = builder.build(badPacks, tempDir.resolve("imports"), "b-bad");
        assertFalse(badRes.success());
        assertTrue(badRes.validation().issues().stream().anyMatch(i -> ErrorCodes.E_EMOTE_INVALID.equals(i.code())));
        assertTrue(badRes.validation().issues().stream().anyMatch(i -> ErrorCodes.E_COSMETIC_INVALID.equals(i.code())));

        // Diff detects added/removed emotes, cosmetics, and bosses
        Path goodPacks = tempDir.resolve("good-packs");
        Path gDir = goodPacks.resolve("demo");
        Files.createDirectories(gDir.resolve("textures/item"));
        Files.write(gDir.resolve("textures/item/helm.png"), new byte[] {1, 2, 3, 4});
        Files.writeString(gDir.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              helm:
                material: PAPER
                name: Helm
                texture: item/helm
            emotes:
              wave:
                display_name: Wave
            cosmetics:
              crown:
                slot: HEAD
                item: helm
            """);
        BuildStore store = new BuildStore(tempDir.resolve("builds"));
        var b1Res = builder.build(goodPacks, tempDir.resolve("imports"), "b1");
        assertTrue(b1Res.success(), () -> b1Res.validation().formatReport());
        var b1 = store.saveStaged("b1", b1Res);

        Files.writeString(gDir.resolve("pack.yml"), """
            schema: 1
            namespace: demo
            items:
              helm:
                material: PAPER
                name: Helm
                texture: item/helm
            """);
        var b2Res = builder.build(goodPacks, tempDir.resolve("imports"), "b2");
        assertTrue(b2Res.success());
        var b2 = store.saveStaged("b2", b2Res);

        var diff = BuildDiffCalculator.diff(b1, b2);
        assertEquals(List.of("demo:wave"), diff.sectionDiffs().get("emotes").removed());
        assertEquals(List.of("demo:crown"), diff.sectionDiffs().get("cosmetics").removed());
        assertTrue(diff.breakingWarnings().stream().anyMatch(w -> w.contains("emote")));
        assertTrue(diff.breakingWarnings().stream().anyMatch(w -> w.contains("cosmetic")));

        // JSON round-trip preserves emotes & cosmetics
        EmoteDefinition em = new EmoteDefinition(AssetId.parse("demo:wave"), "Wave", "wave_anim", 30, false, 1000L, null, null, "hint", List.of(), false, "pack.yml");
        CosmeticDefinition cs = new CosmeticDefinition(AssetId.parse("demo:crown"), "Crown", CosmeticDefinition.CosmeticSlot.HEAD, AssetId.parse("demo:helm"), "hint", true, List.of(), false, "pack.yml");
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of("demo:wave", em), Map.of("demo:crown", cs)
        );
        var rt = AssetRegistrySnapshot.fromJson(snap.toJson());
        assertEquals(1, rt.emotes().size());
        assertEquals(1, rt.cosmetics().size());
    }
}
