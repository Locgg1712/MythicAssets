package dev.mythicassets.paper;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.api.event.MythicNpcInteractEvent;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("contract")
class V34SdkAndCompatPaperTest {

    private static MythicAssetsApi sampleApi(boolean standalone, boolean betterModel, boolean locked, Optional<String> buildId) {
        AssetId fx = AssetId.parse("demo:slash");
        AssetId model = AssetId.parse("demo:golem");
        return new MythicAssetsApi() {
            @Override public Optional<ItemDefinitionView> find(AssetId id) { return Optional.empty(); }
            @Override public Optional<ItemStack> createItem(AssetId id, int amount) { return Optional.empty(); }
            @Override public Optional<AssetId> identify(ItemStack stack) { return Optional.empty(); }
            @Override public Optional<String> findFontGlyph(AssetId id) { return Optional.empty(); }
            @Override public String replaceEmojis(String text) { return text; }
            @Override public String registryVersion() { return buildId.orElse("empty"); }
            @Override public Optional<String> activeBuildId() { return buildId; }
            @Override public Collection<AssetId> listItemIds() { return List.of(); }
            @Override public Optional<AssetId> getCustomBlockAt(Block block) { return Optional.empty(); }
            @Override public boolean placeCustomBlock(Location location, AssetId blockId) { return false; }
            @Override public boolean breakCustomBlock(Location location, boolean drop) { return false; }
            @Override public Optional<AssetId> getFurnitureId(Entity entity) { return Optional.empty(); }
            @Override public String pixelSpace(int pixels) { return ""; }
            @Override public Collection<AssetId> listEffectIds() { return List.of(fx); }
            @Override public Collection<AssetId> listModelIds() { return List.of(model); }
            @Override public boolean isStandaloneModelEngineAvailable() { return standalone; }
            @Override public boolean isBetterModelAvailable() { return betterModel; }
            @Override public boolean isDataWriteLocked() { return locked; }
        };
    }

    @Test
    void sdkV4DiscoveryDefaultsWorkForExternalAddons() {
        MythicAssetsApi ready = sampleApi(true, false, false, Optional.of("b-100"));
        Set<String> caps = ready.supportedCapabilities();
        assertTrue(caps.contains("standalone_models"));
        assertTrue(caps.contains("data_write"));
        assertTrue(caps.contains("effects"));
        assertTrue(caps.contains("pack_catalog"));
        assertTrue(caps.contains("i18n"));
        assertFalse(caps.contains("bettermodel"));
        assertFalse(caps.contains("mythicmobs"));

        assertTrue(ready.canTriggerEffect(AssetId.parse("demo:slash")));
        assertFalse(ready.canTriggerEffect(AssetId.parse("demo:missing")));
        assertFalse(ready.canTriggerEffect(null));

        assertTrue(ready.isModelReady(AssetId.parse("demo:golem")));
        assertFalse(ready.isModelReady(AssetId.parse("demo:missing")));
        assertFalse(ready.isModelReady(null));

        assertEquals("vi", ready.getLanguage());
        assertTrue(ready.hasActiveBuild());

        MythicAssetsApi lockedNoRenderer = sampleApi(false, false, true, Optional.empty());
        assertFalse(lockedNoRenderer.supportedCapabilities().contains("data_write"));
        assertFalse(lockedNoRenderer.supportedCapabilities().contains("standalone_models"));
        assertFalse(lockedNoRenderer.isModelReady(AssetId.parse("demo:golem")));
        assertFalse(lockedNoRenderer.hasActiveBuild());
    }

    @Test
    void npcInteractEventExposesFieldsAndSupportsCancellation() {
        Player p = mock(Player.class);
        Entity e = mock(Entity.class);
        AssetId id = AssetId.parse("demo:merchant");
        MythicNpcInteractEvent ev = new MythicNpcInteractEvent(p, id, e, "quest_intro", "Chào bạn!");
        assertSame(p, ev.getPlayer());
        assertEquals(id, ev.getEntityId());
        assertSame(e, ev.getEntity());
        assertEquals("quest_intro", ev.getQuestHookId());
        assertEquals("Chào bạn!", ev.getGreetingMessage());
        assertFalse(ev.isCancelled());
        ev.setCancelled(true);
        assertTrue(ev.isCancelled());
    }
}
