package dev.mythicassets.paper;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.CropDefinition;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.TtfFontDefinition;
import dev.mythicassets.core.model.WorldGenPopulatorDefinition;
import dev.mythicassets.core.studio.CreatorStudioPipeline;
import dev.mythicassets.core.worldgen.WorldGenPlanner;
import dev.mythicassets.paper.api.MythicAssetsApi;
import dev.mythicassets.paper.command.MaCommand;
import dev.mythicassets.paper.delivery.HttpPackServer;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import dev.mythicassets.paper.delivery.RateLimiter;
import dev.mythicassets.paper.hook.BetterModelHook;
import dev.mythicassets.paper.hook.MythicMobsHook;
import dev.mythicassets.paper.hook.ProtectionHook;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.item.ItemAutoUpdater;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.world.CustomBlockManager;
import dev.mythicassets.paper.world.CustomCropManager;
import dev.mythicassets.paper.world.MythicWorldGenPopulator;
import dev.mythicassets.paper.world.WorldGenManager;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldInitEvent;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("contract")
class V41CropsWorldGenAndStudioPaperTest {

    private static PersistentDataContainer mapBackedPdc(Map<NamespacedKey, String> store) {
        PersistentDataContainer pdc = mock(PersistentDataContainer.class);
        when(pdc.get(any(NamespacedKey.class), eq(PersistentDataType.STRING)))
            .thenAnswer(inv -> store.get(inv.getArgument(0)));
        doAnswer(inv -> {
            store.put(inv.getArgument(0), inv.getArgument(2));
            return null;
        }).when(pdc).set(any(NamespacedKey.class), eq(PersistentDataType.STRING), anyString());
        doAnswer(inv -> {
            store.remove(inv.getArgument(0));
            return null;
        }).when(pdc).remove(any(NamespacedKey.class));
        return pdc;
    }

    @Test
    @SuppressWarnings("unchecked")
    void customCropLifecyclePlantBoneMealGrowHarvestReplantAndProtection() {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("mythicassets");

        AssetId seedId = AssetId.of("farm", "star_seed");
        AssetId s0Id = AssetId.of("farm", "star_s0");
        AssetId s1Id = AssetId.of("farm", "star_s1");
        AssetId cropId = AssetId.of("farm", "star_crop");

        CropDefinition crop = new CropDefinition(
            cropId,
            seedId,
            List.of(new CropDefinition.CropStageSpec(s0Id, 0.5), new CropDefinition.CropStageSpec(s1Id, 1.0)),
            List.of("FARMLAND"),
            8,
            100,
            0.5,
            true,
            1,
            1,
            true,
            0,
            List.of(new BlockDropSpec("farm:star_berry", 2, 2, 1.0, false, false)),
            List.of(new BlockDropSpec("farm:star_seed", 1, 1, 1.0, false, false)),
            List.of("world"),
            List.of(),
            "pack.yml"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(cropId.asString(), crop), Map.of()
        );

        PaperItemFactory itemFactory = mock(PaperItemFactory.class);
        ItemStack seedStack = mock(ItemStack.class);
        when(seedStack.isEmpty()).thenReturn(false);
        when(seedStack.getAmount()).thenReturn(4);
        when(seedStack.getType()).thenReturn(Material.WHEAT_SEEDS);
        when(itemFactory.identify(seedStack)).thenReturn(Optional.of(seedId));
        // Avoid Registry.<clinit> when ItemStack(Material) is called inside spawnOrUpdateStageDisplay fallback
        ItemStack dummyStageItem = mock(ItemStack.class);
        when(itemFactory.createItem(any(), any(), any(), anyInt())).thenReturn(Optional.of(dummyStageItem));

        AtomicBoolean allowProtection = new AtomicBoolean(true);
        ProtectionHook hook = new ProtectionHook() {
            @Override public String name() { return "TestGuard"; }
            @Override public boolean isAvailable() { return true; }
            @Override public boolean canPlace(Player p, Location l) { return allowProtection.get(); }
            @Override public boolean canBreak(Player p, Location l) { return allowProtection.get(); }
            @Override public boolean canInteract(Player p, Location l) { return allowProtection.get(); }
        };
        ProtectionService protection = new ProtectionService(true, List.of(hook), "&cDenied");
        CustomCropManager mgr = new CustomCropManager(plugin, itemFactory, () -> snap, () -> null, protection);

        Map<NamespacedKey, String> pdcMap = new HashMap<>();
        PersistentDataContainer pdc = mapBackedPdc(pdcMap);
        Chunk chunk = mock(Chunk.class);
        when(chunk.getPersistentDataContainer()).thenReturn(pdc);
        World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(world.getLoadedChunks()).thenReturn(new Chunk[]{chunk});

        Block soil = mock(Block.class);
        when(soil.getType()).thenReturn(Material.FARMLAND);
        when(soil.getWorld()).thenReturn(world);
        when(soil.getChunk()).thenReturn(chunk);
        when(soil.getX()).thenReturn(5);
        when(soil.getY()).thenReturn(63);
        when(soil.getZ()).thenReturn(5);
        when(soil.getLocation()).thenReturn(new Location(world, 5, 63, 5));

        Block cropBlock = mock(Block.class);
        when(cropBlock.getType()).thenReturn(Material.AIR);
        when(cropBlock.getWorld()).thenReturn(world);
        when(cropBlock.getChunk()).thenReturn(chunk);
        when(cropBlock.getX()).thenReturn(5);
        when(cropBlock.getY()).thenReturn(64);
        when(cropBlock.getZ()).thenReturn(5);
        when(cropBlock.getLightLevel()).thenReturn((byte) 12);
        when(cropBlock.getLocation()).thenReturn(new Location(world, 5, 64, 5));
        when(cropBlock.getRelative(BlockFace.DOWN)).thenReturn(soil);
        when(cropBlock.getRelative(BlockFace.UP)).thenReturn(mock(Block.class));
        when(soil.getRelative(BlockFace.UP)).thenReturn(cropBlock);
        when(world.getBlockAt(5, 64, 5)).thenReturn(cropBlock);
        when(world.getBlockAt(any(Location.class))).thenReturn(cropBlock);

        UUID displayUuid = UUID.randomUUID();
        ItemDisplay display = mock(ItemDisplay.class);
        when(display.getUniqueId()).thenReturn(displayUuid);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(Consumer.class))).thenAnswer(inv -> {
            Consumer<ItemDisplay> consumer = inv.getArgument(2);
            consumer.accept(display);
            return display;
        });

        Player player = mock(Player.class);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        PlayerInventory inv = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inv);
        when(inv.getItemInMainHand()).thenReturn(mock(ItemStack.class));

        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getEntity(displayUuid)).thenReturn(display);

            // Denied by protection
            allowProtection.set(false);
            PlayerInteractEvent deniedPlant = new PlayerInteractEvent(
                player, Action.RIGHT_CLICK_BLOCK, seedStack, soil, BlockFace.UP, EquipmentSlot.HAND
            );
            mgr.onInteract(deniedPlant);
            assertTrue(deniedPlant.isCancelled());
            assertTrue(mgr.getCropAt(cropBlock).isEmpty());

            // Plant succeeds when allowed
            allowProtection.set(true);
            PlayerInteractEvent plantEvent = new PlayerInteractEvent(
                player, Action.RIGHT_CLICK_BLOCK, seedStack, soil, BlockFace.UP, EquipmentSlot.HAND
            );
            mgr.onInteract(plantEvent);
            assertTrue(plantEvent.isCancelled());
            assertEquals(Optional.of(cropId), mgr.getCropAt(cropBlock));
            assertEquals(0, mgr.getCropState(cropBlock).orElseThrow().stage());

            // Growth tick advances stage 0 -> 1
            int grown = mgr.tickLoadedChunks(List.of(world), () -> 0.1);
            assertEquals(1, grown);
            assertEquals(1, mgr.getCropState(cropBlock).orElseThrow().stage());

            // Right-click mature replants to stage 0
            PlayerInteractEvent harvestReplant = new PlayerInteractEvent(
                player, Action.RIGHT_CLICK_BLOCK, mock(ItemStack.class), cropBlock, BlockFace.UP, EquipmentSlot.HAND
            );
            mgr.onInteract(harvestReplant);
            assertTrue(harvestReplant.isCancelled());
            assertEquals(0, mgr.getCropState(cropBlock).orElseThrow().stage());
            verify(world, atLeastOnce()).dropItemNaturally(any(Location.class), any(ItemStack.class));

            // Bone meal advances stage 0 -> 1
            ItemStack boneMeal = mock(ItemStack.class);
            when(boneMeal.getType()).thenReturn(Material.BONE_MEAL);
            when(boneMeal.isEmpty()).thenReturn(false);
            when(boneMeal.getAmount()).thenReturn(2);
            PlayerInteractEvent bmEvent = new PlayerInteractEvent(
                player, Action.RIGHT_CLICK_BLOCK, boneMeal, cropBlock, BlockFace.UP, EquipmentSlot.HAND
            );
            mgr.onInteract(bmEvent);
            assertTrue(bmEvent.isCancelled());
            assertEquals(1, mgr.getCropState(cropBlock).orElseThrow().stage());

            // Piston extend blocked when touching crop
            BlockPistonExtendEvent pistonExt = new BlockPistonExtendEvent(soil, List.of(cropBlock), BlockFace.UP);
            mgr.onPistonExtend(pistonExt);
            assertTrue(pistonExt.isCancelled());

            BlockPistonRetractEvent pistonRet = new BlockPistonRetractEvent(soil, List.of(cropBlock), BlockFace.DOWN);
            mgr.onPistonRetract(pistonRet);
            assertTrue(pistonRet.isCancelled());

            // BlockBreak uproots crop cleanly even though harvestReplants=true
            BlockBreakEvent breakEvent = new BlockBreakEvent(cropBlock, player);
            mgr.onBlockBreak(breakEvent);
            assertFalse(breakEvent.isDropItems());
            assertTrue(mgr.getCropAt(cropBlock).isEmpty());
            verify(display, atLeastOnce()).remove();

            // Re-plant and break soil underneath
            assertTrue(mgr.plantCrop(cropBlock.getLocation(), cropId));
            BlockBreakEvent soilBreak = new BlockBreakEvent(soil, player);
            mgr.onBlockBreak(soilBreak);
            assertTrue(mgr.getCropAt(cropBlock).isEmpty());

            // Re-plant and explode
            assertTrue(mgr.plantCrop(cropBlock.getLocation(), cropId));
            List<Block> expList = new ArrayList<>(List.of(cropBlock));
            mgr.onBlockExplode(new BlockExplodeEvent(cropBlock, mock(org.bukkit.block.BlockState.class), expList, 1f, org.bukkit.ExplosionResult.DESTROY));
            assertTrue(expList.isEmpty());
            assertTrue(mgr.getCropAt(cropBlock).isEmpty());

            // Disabled toggle
            mgr.reloadConfig(false, 10, 0.5);
            assertFalse(mgr.isEnabled());
            assertEquals(10, mgr.getMaxChecksPerTick());
            assertFalse(mgr.plantCrop(cropBlock.getLocation(), cropId));
        }
    }

    @Test
    void worldGenManagerAttachesPopulatesAndFlushesPendingPlacements() {
        AssetId oreId = AssetId.of("wg", "ruby_ore");
        WorldGenPopulatorDefinition ore = new WorldGenPopulatorDefinition(
            oreId, WorldGenPopulatorDefinition.PopulatorKind.ORE, oreId, null,
            10, 40, 4, 2, 1.0, List.of("STONE"), List.of(), List.of(), List.of("world"), List.of(), 7L, "pack.yml"
        );
        AssetId surfId = AssetId.of("wg", "magic_flower");
        WorldGenPopulatorDefinition surf = new WorldGenPopulatorDefinition(
            surfId, WorldGenPopulatorDefinition.PopulatorKind.SURFACE, surfId, null,
            60, 80, 1, 2, 1.0, List.of(), List.of("GRASS_BLOCK"), List.of(), List.of("world"), List.of(), 9L, "pack.yml"
        );
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(oreId.asString(), ore, surfId.asString(), surf)
        );

        CustomBlockManager blockMgr = mock(CustomBlockManager.class);
        when(blockMgr.placeCustomBlock(any(Location.class), any(AssetId.class))).thenReturn(true);

        WorldGenManager wg = new WorldGenManager(() -> snap, blockMgr);
        List<BlockPopulator> populators = new ArrayList<>();
        World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(world.getPopulators()).thenReturn(populators);

        wg.onWorldInit(new WorldInitEvent(world));
        wg.attachToWorld(world); // idempotent
        assertEquals(1, populators.size());
        assertTrue(populators.get(0) instanceof MythicWorldGenPopulator);

        WorldInfo info = mock(WorldInfo.class);
        when(info.getName()).thenReturn("world");
        when(info.getSeed()).thenReturn(1234L);
        when(info.getMinHeight()).thenReturn(-64);
        when(info.getMaxHeight()).thenReturn(320);

        LimitedRegion region = mock(LimitedRegion.class);
        when(region.isInRegion(anyInt(), anyInt(), anyInt())).thenReturn(true);
        when(region.getType(anyInt(), anyInt(), anyInt())).thenAnswer(inv -> {
            int y = inv.getArgument(1);
            if (y > 64) {
                return Material.AIR;
            }
            if (y == 64) {
                return Material.GRASS_BLOCK;
            }
            return Material.STONE;
        });

        populators.get(0).populate(info, new Random(1L), 0, 0, region);
        assertEquals(1, wg.pendingChunkCount());

        Chunk chunk = mock(Chunk.class);
        when(chunk.getWorld()).thenReturn(world);
        when(chunk.getX()).thenReturn(0);
        when(chunk.getZ()).thenReturn(0);
        int flushed = wg.flushChunk(chunk);
        assertTrue(flushed > 0);
        assertEquals(0, wg.pendingChunkCount());
        verify(blockMgr, atLeastOnce()).placeCustomBlock(any(Location.class), any(AssetId.class));

        // Direct applyPlannedPlacements test
        Block stoneBlock = mock(Block.class);
        when(stoneBlock.getType()).thenReturn(Material.STONE);
        when(stoneBlock.getLocation()).thenReturn(new Location(world, 2, 20, 2));
        when(world.getBlockAt(2, 20, 2)).thenReturn(stoneBlock);
        int direct = wg.applyPlannedPlacements(world, chunk,
            List.of(new WorldGenPlanner.BlockPlacement(2, 20, 2, oreId, false)), ore);
        assertEquals(1, direct);

        // ChunkLoadEvent when queue empty is safe no-op
        wg.onChunkLoad(new ChunkLoadEvent(chunk, false));

        // Disabled toggle stops populating
        wg.reloadConfig(false, 10);
        assertFalse(wg.isEnabled());
        assertEquals(10, wg.getMaxPlacementsPerChunk());
        assertEquals(0, wg.populateChunk(info, 1, 1, region));
    }

    @Test
    void maStudioRejectsVersionTraversalListStatusAndApiV41Defaults(@TempDir Path tmp) throws IOException {
        Path packs = tmp.resolve("packs");
        CreatorStudioPipeline.scaffoldDraft(packs, "demo_s", "demo_s", "Tester");

        AssetId cropId = AssetId.of("demo_s", "berry");
        AssetId wgId = AssetId.of("demo_s", "ore");
        AssetId ttfId = AssetId.of("demo_s", "ui_font");
        CropDefinition crop = new CropDefinition(
            cropId, AssetId.of("demo_s", "seed"),
            List.of(new CropDefinition.CropStageSpec(AssetId.of("demo_s", "s0"), 1.0),
                new CropDefinition.CropStageSpec(AssetId.of("demo_s", "s1"), 1.0)),
            List.of("FARMLAND"), 8, 100, 0.5, true, 1, 1, false, 0,
            List.of(), List.of(), List.of(), List.of(), "pack.yml"
        );
        WorldGenPopulatorDefinition wgDef = new WorldGenPopulatorDefinition(
            wgId, WorldGenPopulatorDefinition.PopulatorKind.ORE, AssetId.of("demo_s", "b"), null,
            0, 40, 3, 2, 1.0, List.of(), List.of(), List.of(), List.of(), List.of(), 0L, "pack.yml"
        );
        TtfFontDefinition ttfDef = new TtfFontDefinition(ttfId, "fonts/ui.ttf", 11, 2, 0, 0, "", true, "pack.yml");
        AssetRegistrySnapshot snap = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(ttfId.asString(), ttfDef), Map.of(cropId.asString(), crop), Map.of(wgId.asString(), wgDef)
        );

        MythicAssetsPlugin plugin = mock(MythicAssetsPlugin.class);
        when(plugin.getPacksDir()).thenReturn(packs);
        when(plugin.getDataFolder()).thenReturn(tmp.toFile());
        when(plugin.getActiveSnapshot()).thenReturn(snap);
        when(plugin.getItemAutoUpdater()).thenReturn(mock(ItemAutoUpdater.class));
        HttpPackServer http = new HttpPackServer("127.0.0.1", 0, new RateLimiter(false, 10));
        when(plugin.getHttpServer()).thenReturn(http);
        when(plugin.getDeliveryManager()).thenReturn(new PackDeliveryManager(http, "", false, false, ""));
        when(plugin.getProtectionService()).thenReturn(ProtectionService.allowAll());
        when(plugin.getMythicMobsHook()).thenReturn(mock(MythicMobsHook.class));
        when(plugin.getBetterModelHook()).thenReturn(mock(BetterModelHook.class));
        when(plugin.getItemsAdderBridge()).thenReturn(mock(dev.mythicassets.paper.bridge.ItemsAdderBridge.class));
        when(plugin.resolvePackFormatConfig()).thenReturn(dev.mythicassets.core.MinecraftPackFormats.rangeUniversal());
        when(plugin.activeBuildId()).thenReturn(Optional.empty());
        when(plugin.getDataWriteLockReason()).thenReturn("");
        when(plugin.getBuildStore()).thenReturn(new dev.mythicassets.core.storage.BuildStore(tmp));

        MaCommand cmd = new MaCommand(plugin);
        Command bukkitCmd = mock(Command.class);
        List<String> sent = new ArrayList<>();
        CommandSender admin = mock(CommandSender.class);
        when(admin.hasPermission(anyString())).thenReturn(true);
        doAnswer(inv -> { sent.add(inv.getArgument(0, String.class)); return null; }).when(admin).sendMessage(anyString());

        // Reject version traversal in /ma studio package
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"studio", "package", "demo_s", "../../evil"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("không an toàn")));
        assertFalse(Files.exists(tmp.resolve("evil.zip")));

        // /ma list crops | worldgen | ttf_fonts
        sent.clear();
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"list", "crops"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("demo_s:berry")));

        sent.clear();
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"list", "worldgen"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("demo_s:ore")));

        sent.clear();
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"list", "ttf_fonts"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("demo_s:ui_font")));

        // /ma status includes new counts
        sent.clear();
        cmd.onCommand(admin, bukkitCmd, "ma", new String[]{"status"});
        assertTrue(sent.stream().anyMatch(m -> m.contains("Crops=1") && m.contains("WorldGen=1") && m.contains("TtfFonts=1")));

        // MythicAssetsApi v4.1 default methods
        MythicAssetsApi api = new MythicAssetsApi() {
            @Override public Optional<ItemDefinitionView> find(AssetId id) { return Optional.empty(); }
            @Override public Optional<ItemStack> createItem(AssetId id, int amount) { return Optional.empty(); }
            @Override public Optional<AssetId> identify(ItemStack stack) { return Optional.empty(); }
            @Override public Optional<String> findFontGlyph(AssetId id) { return Optional.empty(); }
            @Override public String replaceEmojis(String text) { return text; }
            @Override public String registryVersion() { return ""; }
            @Override public Optional<String> activeBuildId() { return Optional.empty(); }
            @Override public java.util.Collection<AssetId> listItemIds() { return List.of(); }
            @Override public Optional<AssetId> getCustomBlockAt(Block block) { return Optional.empty(); }
            @Override public boolean placeCustomBlock(Location location, AssetId blockId) { return false; }
            @Override public boolean breakCustomBlock(Location location, boolean drop) { return false; }
            @Override public Optional<AssetId> getFurnitureId(org.bukkit.entity.Entity entity) { return Optional.empty(); }
            @Override public String pixelSpace(int pixels) { return ""; }
        };
        assertEquals("4.1", api.apiVersion());
        assertTrue(api.hasCapability("crops"));
        assertTrue(api.hasCapability("worldgen"));
        assertTrue(api.hasCapability("ttf_fonts"));
        assertTrue(api.supportedCapabilities().containsAll(List.of("crops", "worldgen", "ttf_fonts")));
        assertFalse(api.isMainThreadRequired("listCropIds"));
        assertFalse(api.isMainThreadRequired("listWorldGenIds"));
        assertFalse(api.isMainThreadRequired("listTtfFontIds"));
        assertTrue(api.listCropIds().isEmpty());
        assertTrue(api.listWorldGenIds().isEmpty());
        assertTrue(api.listTtfFontIds().isEmpty());
        assertTrue(api.getCropAt(mock(Block.class)).isEmpty());
        assertFalse(api.plantCustomCrop(new Location(null, 0, 64, 0), cropId));
    }
}
