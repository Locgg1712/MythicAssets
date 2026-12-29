package dev.mythicassets.paper;

import dev.mythicassets.core.bbmodel.BbAnimationEvaluator;
import dev.mythicassets.core.bbmodel.BbModelCompiler;
import dev.mythicassets.core.bbmodel.BbModelDocument;
import dev.mythicassets.core.bbmodel.BbModelParser;
import dev.mythicassets.core.companion.PetCollectionStore;
import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BbModelDefinition;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.core.stats.PlayerStatsStore;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.companion.PetManager;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hud.HudManager;
import dev.mythicassets.paper.model.StandaloneModelEngine;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("contract")
class StandaloneModelAndStatsPaperTest {

    @Test
    void standaloneModelEngineLifecycleAndBetterModelPriorityWorkWithZeroOrphans() throws IOException {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("MythicAssets");

        Path fixture = Files.isDirectory(Path.of("../fixtures/showcase_packs/standalone_automaton"))
            ? Path.of("../fixtures/showcase_packs/standalone_automaton")
            : Path.of("fixtures/showcase_packs/standalone_automaton");
        String bbJson = Files.readString(fixture.resolve("models/bb/guardian_golem.bbmodel"), StandardCharsets.UTF_8);
        BbModelDocument doc = BbModelParser.parse(bbJson, fixture, "models/bb/guardian_golem.bbmodel").document();
        AssetId id = AssetId.parse("standalone_automaton:guardian_golem");
        BbModelCompiler.CompileOutput compiled = BbModelCompiler.compile(id, doc, 1.0);
        BbModelDefinition def = new BbModelDefinition(
            id, "models/bb/guardian_golem.bbmodel", BbModelDefinition.RendererMode.STANDALONE, 1.0,
            Map.of("hand", "arm_right", "eyes", "head"), "idle",
            doc.allBoneNames(), new ArrayList<>(doc.animations().keySet()), List.of()
        );

        AtomicInteger liveDisplays = new AtomicInteger(0);
        AtomicInteger updates = new AtomicInteger(0);
        StandaloneModelEngine engine = new StandaloneModelEngine(plugin, (host, bone, modelKey, scale) -> {
            liveDisplays.incrementAndGet();
            return new StandaloneModelEngine.DisplayHandle() {
                @Override
                public void updateTransform(Location hostLocation, BbAnimationEvaluator.BonePose pose, double s) {
                    updates.incrementAndGet();
                }

                @Override
                public void remove() {
                    liveDisplays.decrementAndGet();
                }
            };
        });
        engine.registerCompiledModel(def, doc, compiled);

        assertEquals(List.of("standalone_automaton:guardian_golem"), engine.listLoadedModelIds());
        assertTrue(engine.hasModel("guardian_golem"));
        assertTrue(engine.hasModel("standalone_automaton:guardian_golem"));
        assertFalse(engine.hasModel("unknown:model"));

        World world = mock(World.class);
        org.bukkit.entity.LivingEntity entity = mock(org.bukkit.entity.LivingEntity.class);
        UUID entityId = UUID.randomUUID();
        when(entity.getUniqueId()).thenReturn(entityId);
        when(entity.isValid()).thenReturn(true);
        when(entity.getLocation()).thenReturn(new Location(world, 10, 64, 10, 0f, 0f));

        assertTrue(engine.attachModel(entity, "standalone_automaton:guardian_golem"));
        assertEquals(1, engine.activeRigCount());
        assertEquals(3, liveDisplays.get());
        assertTrue(updates.get() >= 3);

        assertTrue(engine.playAnimation(entity, "attack"));
        assertFalse(engine.playAnimation(entity, "does_not_exist"));
        engine.tickAll(0.3);
        assertTrue(engine.getAnchorLocation(entity, "hand").isPresent());
        assertTrue(engine.getAnchorLocation(entity, "unknown").isEmpty());

        assertTrue(engine.stopAnimation(entity));
        engine.onEntityDeath(new EntityDeathEvent(entity, mock(org.bukkit.damage.DamageSource.class), List.of()));
        assertEquals(0, engine.activeRigCount());
        assertEquals(0, liveDisplays.get());

        // Player quit and world change clean up cleanly
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isValid()).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        when(player.getLocation()).thenReturn(new Location(world, 0, 64, 0, 0f, 0f));
        assertTrue(engine.attachModel(player, "guardian_golem"));
        engine.onWorldChange(new PlayerChangedWorldEvent(player, world));
        assertEquals(0, liveDisplays.get());

        assertTrue(engine.attachModel(player, "guardian_golem"));
        engine.onQuit(mock(PlayerQuitEvent.class, invocation -> {
            if (invocation.getMethod().getName().equals("getPlayer")) {
                return player;
            }
            return null;
        }));
        assertEquals(0, liveDisplays.get());

        // Fallback backend integration with BetterModelHook
        BetterModelHook noBm = new BetterModelHook(() -> false);
        noBm.setFallbackBackend(engine.asFallbackBackend());
        assertFalse(noBm.isAvailable());
        assertTrue(noBm.hasAnyBackendAvailable());
        assertTrue(noBm.hasModel("standalone_automaton:guardian_golem"));
        assertTrue(noBm.attachModel(entity, "standalone_automaton:guardian_golem"));
        assertTrue(noBm.playEntityAnimation(entity, "idle"));
        assertTrue(noBm.detachModel(entity));
        assertEquals(0, liveDisplays.get());

        // BetterModel keeps priority when installed
        BetterModelHook.Backend primary = mock(BetterModelHook.Backend.class);
        when(primary.isAvailable()).thenReturn(true);
        when(primary.hasModel(anyString())).thenReturn(true);
        when(primary.attachModel(entity, "standalone_automaton:guardian_golem")).thenReturn(true);
        BetterModelHook withBm = new BetterModelHook(primary);
        withBm.setFallbackBackend(engine.asFallbackBackend());
        assertTrue(withBm.attachModel(entity, "standalone_automaton:guardian_golem"));
        verify(primary).attachModel(entity, "standalone_automaton:guardian_golem");
        assertEquals(0, engine.activeRigCount());

        engine.shutdown();
        verify(plugin, never()).saveDefaultConfig();
    }

    @Test
    void statsStoreIntegratesWithHudPlaceholdersPetBondAndApiDefaults(@TempDir Path tmp) throws IOException {
        PlayerStatsStore stats = new PlayerStatsStore(tmp.resolve("data/player-stats.json"));
        UUID ownerId = UUID.randomUUID();
        stats.setStat(ownerId, "boss_kills", 4.0);
        stats.setStat(ownerId, "pet_bond", 4.0);

        Player owner = mock(Player.class);
        World world = mock(World.class);
        when(world.getName()).thenReturn("lobby");
        when(owner.getUniqueId()).thenReturn(ownerId);
        when(owner.getWorld()).thenReturn(world);
        when(owner.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(owner.isInvisible()).thenReturn(false);

        HudManager hud = new HudManager(mock(Plugin.class), AssetRegistrySnapshot::empty, () -> new EmojiReplacer(Map.of()));
        hud.setStatsStore(stats);
        assertEquals("Kills: 4 | Bond: 4 | Bad: 0",
            hud.resolveStatPlaceholders(owner, "Kills: {stat:boss_kills} | Bond: {stat:pet_bond} | Bad: {stat:bad key}"));
        assertEquals("No closing {stat:oops", hud.resolveStatPlaceholders(owner, "No closing {stat:oops"));

        // Pet summon triggers bond level up from 0 -> 1 at 5 points
        AssetId petId = AssetId.parse("test:mini_golem");
        PetDefinition petDef = new PetDefinition(
            petId, "Mini Golem", null, "ALLAY", List.of("cobalt"), false,
            3.0, 16.0, null, null, "hint", List.of(), true, "pack.yml"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(petId.asString(), petDef), Map.of(), Map.of()
        );
        PetCollectionStore petStore = new PetCollectionStore(tmp.resolve("data/pets.json"));
        Entity petEntity = mock(Entity.class);
        when(petEntity.getUniqueId()).thenReturn(UUID.randomUUID());
        when(petEntity.isValid()).thenReturn(true);
        when(petEntity.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        BetterModelHook fallbackHook = new BetterModelHook(() -> false);
        BetterModelHook.Backend fbBackend = mock(BetterModelHook.Backend.class);
        when(fbBackend.isAvailable()).thenReturn(true);
        when(fbBackend.hasModel("standalone_automaton:guardian_golem")).thenReturn(true);
        when(fbBackend.attachModel(petEntity, "standalone_automaton:guardian_golem")).thenReturn(true);
        fallbackHook.setFallbackBackend(fbBackend);
        PetDefinition standalonePet = new PetDefinition(
            petId, "Mini Golem", "standalone_automaton:guardian_golem", null, List.of("cobalt"), false,
            3.0, 16.0, null, null, "hint", List.of(), true, "pack.yml"
        );
        AssetRegistrySnapshot standaloneSnap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(petId.asString(), standalonePet), Map.of(), Map.of()
        );
        PetManager petManager = new PetManager(
            mock(Plugin.class), null, fallbackHook, petStore, () -> standaloneSnap,
            (loc, def) -> Optional.of(petEntity)
        );
        petManager.setStatsStore(stats);
        petManager.unlockPet(ownerId, petId.asString());
        assertTrue(petManager.summon(owner, petId).ok());
        verify(fbBackend).attachModel(petEntity, "standalone_automaton:guardian_golem");
        assertEquals(5.0, stats.getStat(ownerId, "pet_bond"));
        verify(owner).sendMessage("[MythicAssets] Độ thân thiết với pet đã đạt cấp 1!");
        assertTrue(petManager.renamePet(owner, petId.asString(), "Bolt").ok());
        assertEquals(6.0, stats.getStat(ownerId, "pet_bond"));

        // API default methods stay backwards-compatible
        MythicAssetsApi minimalApi = new MythicAssetsApi() {
            @Override public Optional<ItemDefinitionView> find(AssetId id) { return Optional.empty(); }
            @Override public Optional<ItemStack> createItem(AssetId id, int amount) { return Optional.empty(); }
            @Override public Optional<AssetId> identify(ItemStack stack) { return Optional.empty(); }
            @Override public Optional<String> findFontGlyph(AssetId id) { return Optional.empty(); }
            @Override public String replaceEmojis(String text) { return text; }
            @Override public String registryVersion() { return "empty"; }
            @Override public Optional<String> activeBuildId() { return Optional.empty(); }
            @Override public java.util.Collection<AssetId> listItemIds() { return List.of(); }
            @Override public Optional<AssetId> getCustomBlockAt(org.bukkit.block.Block block) { return Optional.empty(); }
            @Override public boolean placeCustomBlock(Location location, AssetId blockId) { return false; }
            @Override public boolean breakCustomBlock(Location location, boolean drop) { return false; }
            @Override public Optional<AssetId> getFurnitureId(Entity entity) { return Optional.empty(); }
            @Override public String pixelSpace(int pixels) { return ""; }
        };
        assertTrue(minimalApi.listModelIds().isEmpty());
        assertFalse(minimalApi.isStandaloneModelEngineAvailable());
        assertEquals(0.0, minimalApi.getPlayerStat(ownerId, "boss_kills"));
        assertEquals(0.0, minimalApi.incrementPlayerStat(ownerId, "boss_kills", 1.0));
        minimalApi.setPlayerStat(ownerId, "boss_kills", 10.0);
    }
}
