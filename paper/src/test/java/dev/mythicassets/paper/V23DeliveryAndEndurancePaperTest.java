package dev.mythicassets.paper;

import dev.mythicassets.core.companion.MountOwnershipStore;
import dev.mythicassets.core.companion.SafeDismountPlanner;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.wardrobe.PlayerWardrobeStore;
import dev.mythicassets.paper.companion.MountManager;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import dev.mythicassets.paper.effect.EffectManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hud.HudManager;
import dev.mythicassets.paper.wardrobe.WardrobeManager;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests for v2.3: M34 (URL log redaction & failure classification) and L35 (100-cycle leak check).
 */
@Tag("contract")
class V23DeliveryAndEndurancePaperTest {

    @Test
    void m34UrlRedactionAndFailureClassification() {
        assertEquals("", PackDeliveryManager.sanitizeUrlForLog(null));
        assertEquals("", PackDeliveryManager.sanitizeUrlForLog("  "));
        assertEquals(
            "https://cdn.example.com/packs/b-1/abc.zip?<redacted>",
            PackDeliveryManager.sanitizeUrlForLog("https://cdn.example.com/packs/b-1/abc.zip?X-Amz-Signature=secret123&token=xyz#frag")
        );
        assertEquals(
            "https://<redacted>@cdn.example.com/pack.zip",
            PackDeliveryManager.sanitizeUrlForLog("https://user:pass@cdn.example.com/pack.zip")
        );
        assertEquals(
            "http://127.0.0.1:8085/packs/b-1/sha.zip",
            PackDeliveryManager.sanitizeUrlForLog("http://127.0.0.1:8085/packs/b-1/sha.zip")
        );

        assertEquals(PackDeliveryManager.PackFailureCategory.NONE, PackDeliveryManager.classifyStatus(null));
        assertEquals(PackDeliveryManager.PackFailureCategory.NONE, PackDeliveryManager.classifyStatus(PlayerResourcePackStatusEvent.Status.ACCEPTED));
        assertEquals(PackDeliveryManager.PackFailureCategory.NONE, PackDeliveryManager.classifyStatus(PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED));
        assertEquals(PackDeliveryManager.PackFailureCategory.DECLINED, PackDeliveryManager.classifyStatus(PlayerResourcePackStatusEvent.Status.DECLINED));
        assertEquals(PackDeliveryManager.PackFailureCategory.DOWNLOAD_FAILED, PackDeliveryManager.classifyStatus(PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD));
        assertEquals(PackDeliveryManager.PackFailureCategory.DOWNLOAD_FAILED, PackDeliveryManager.classifyStatus(PlayerResourcePackStatusEvent.Status.INVALID_URL));
        assertEquals(PackDeliveryManager.PackFailureCategory.APPLY_FAILED, PackDeliveryManager.classifyStatus(PlayerResourcePackStatusEvent.Status.FAILED_RELOAD));
        assertEquals(PackDeliveryManager.PackFailureCategory.APPLY_FAILED, PackDeliveryManager.classifyStatus(PlayerResourcePackStatusEvent.Status.DISCARDED));
    }

    @Test
    void l35HundredCycleEnduranceLeavesZeroOrphanSessionsOrTasks() {
        World world = mock(World.class);
        when(world.getName()).thenReturn("lobby");

        AssetId emoteId = AssetId.parse("d:cheer");
        AssetId mountId = AssetId.parse("d:steed");
        EmoteDefinition emote = new EmoteDefinition(
            emoteId, "Cheer", "cheer", 20, true, 0L, null, null, "h", List.of(), true, "e.yml"
        );
        MountDefinition mount = new MountDefinition(
            mountId, "Steed", null, "HORSE", 0.3, 0.7, 1.0, 2.0, 200, null, null, "h",
            List.of("lobby"), List.of(), true, "m.yml", MountDefinition.MountType.LAND, 2, List.of()
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(emoteId.asString(), emote), Map.of(), Map.of(),
            Map.of(mountId.asString(), mount), Map.of(), Map.of(), Map.of()
        );

        EffectManager effects = new EffectManager(null, () -> new EmojiReplacer(Map.of()));
        HudManager hud = new HudManager(null, () -> snap, () -> new EmojiReplacer(Map.of()));
        WardrobeManager wardrobe = new WardrobeManager(
            null, null, null, new BetterModelHook(() -> false), new PlayerWardrobeStore(null),
            () -> snap, () -> new EmojiReplacer(Map.of())
        );
        MountManager mounts = new MountManager(
            null, null, new BetterModelHook(() -> false), new MountOwnershipStore(null), () -> snap,
            (loc, def) -> Optional.of(mock(Entity.class)),
            w -> new SafeDismountPlanner.BlockOccupancy() {
                @Override
                public boolean isSolid(int x, int y, int z) {
                    return y < 64;
                }

                @Override
                public boolean isHazardous(int x, int y, int z) {
                    return false;
                }
            }
        );

        for (int i = 0; i < 100; i++) {
            Player p = mock(Player.class);
            UUID uid = UUID.randomUUID();
            when(p.getUniqueId()).thenReturn(uid);
            when(p.getName()).thenReturn("Bot" + i);
            when(p.isOnline()).thenReturn(true);
            when(p.getWorld()).thenReturn(world);
            when(p.getLocation()).thenReturn(new Location(world, i % 10, 64, 0));

            wardrobe.unlockEmote(uid, emoteId.asString(), "t");
            mounts.unlockMount(uid, mountId.asString());

            effects.setActivePhase(uid, EffectManager.EffectPhase.ACTIVE);
            hud.shouldRenderUpdate(uid, "main", "HP " + i);
            wardrobe.playEmote(p, emoteId, false);
            mounts.summon(p, mountId);

            PlayerQuitEvent quit = mock(PlayerQuitEvent.class);
            when(quit.getPlayer()).thenReturn(p);
            effects.onQuit(quit);
            hud.onQuit(quit);
            wardrobe.onQuit(quit);
            mounts.onQuit(quit);
        }

        assertEquals(0, effects.totalActiveTaskCount());
        assertEquals(0, effects.readyTimerCount());
        assertEquals(0, mounts.activeMountCount());
        assertEquals(0, wardrobe.activeGroupPoseCount());
        assertTrue(effects.getActivePhase(UUID.randomUUID()).isEmpty());
    }
}
