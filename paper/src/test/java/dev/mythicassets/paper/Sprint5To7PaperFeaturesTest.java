package dev.mythicassets.paper;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.core.model.FurniturePlacementSpec;
import dev.mythicassets.core.model.FurnitureTransformSpec;
import dev.mythicassets.core.model.ItemComponentsSpec;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.LootTableDefinition;
import dev.mythicassets.core.model.RecipeDefinition;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import dev.mythicassets.paper.hook.MythicMobsHook;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.item.ItemAutoUpdater;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.recipe.RecipeManager;
import dev.mythicassets.paper.world.CustomBlockManager;
import dev.mythicassets.paper.world.ExtendedLootListener;
import dev.mythicassets.paper.world.FurnitureManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class Sprint5To7PaperFeaturesTest {

    private static Plugin mockPlugin() {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("MythicAssets");
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getLogger("MythicAssetsTest"));
        try {
            Method ns = Plugin.class.getMethod("namespace");
            when(ns.invoke(plugin)).thenReturn("mythicassets");
        } catch (NoSuchMethodException ignored) {
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
        return plugin;
    }

    private static ItemDefinition swordDef(String name, Boolean autoUpdate, Integer fuelBurnTicks) {
        return new ItemDefinition(
            AssetId.parse("demo:blade"), "DIAMOND_SWORD", name, List.of(),
            "item/blade", null, 0, 100, false, false, false, null,
            Map.of(), List.of(), null, null, List.of(), null, "pack.yml",
            null,
            new ItemComponentsSpec(null, null, null, null, fuelBurnTicks, null, autoUpdate)
        );
    }

    @Test
    void itemAutoUpdaterMergesOrReplacesEnchantsPreservesDurabilityAndRespectsOptOut() {
        AssetId id = AssetId.parse("demo:blade");
        ItemDefinition def = swordDef("Blade v2", true, null);
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(id.asString(), def), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of()
        );

        PaperItemFactory factory = mock(PaperItemFactory.class);
        NamespacedKey optKey = new NamespacedKey("mythicassets", "auto_update");
        when(factory.getAutoUpdateOptKey()).thenReturn(optKey);

        ItemStack stack = mock(ItemStack.class);
        when(stack.isEmpty()).thenReturn(false);
        when(stack.getAmount()).thenReturn(1);
        when(factory.identify(stack)).thenReturn(Optional.of(id));
        when(factory.readItemHash(stack)).thenReturn(Optional.of("old_hash"));
        when(factory.readItemAutoUpdateOverride(stack)).thenReturn(Optional.empty());

        ItemMeta oldMeta = mock(ItemMeta.class, withSettings().extraInterfaces(Damageable.class));
        Damageable oldDmg = (Damageable) oldMeta;
        when(oldDmg.hasDamage()).thenReturn(true);
        when(oldDmg.getDamage()).thenReturn(25);
        // Use null key so Mockito never triggers static Enchantment.<clinit> on Paper 1.21.4
        when(oldMeta.getEnchants()).thenReturn(Collections.singletonMap((Enchantment) null, 5));
        when(stack.getItemMeta()).thenReturn(oldMeta);

        ItemStack fresh = mock(ItemStack.class);
        ItemMeta newMeta = mock(ItemMeta.class, withSettings().extraInterfaces(Damageable.class));
        Damageable newDmg = (Damageable) newMeta;
        when(newDmg.hasMaxDamage()).thenReturn(true);
        when(newDmg.getMaxDamage()).thenReturn(100);
        when(newMeta.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(fresh.getItemMeta()).thenReturn(newMeta);
        when(factory.createItem(eq(snapshot), any(), eq(id), eq(1))).thenReturn(Optional.of(fresh));

        ItemAutoUpdater updater = new ItemAutoUpdater(factory, () -> snapshot, () -> null);

        // MERGE mode preserves durability and enchantments
        assertTrue(updater.updateIfOutdated(stack));
        verify(newDmg).setDamage(25);
        verify(newMeta).addEnchant(eq(null), eq(5), eq(true));
        verify(stack).setItemMeta(newMeta);

        // REPLACE mode updates meta without copying old enchantments
        ItemMeta replaceMeta = mock(ItemMeta.class, withSettings().extraInterfaces(Damageable.class));
        when(replaceMeta.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(fresh.getItemMeta()).thenReturn(replaceMeta);
        updater.reloadConfig(true, ItemAutoUpdater.EnchantmentMode.REPLACE);
        assertTrue(updater.updateIfOutdated(stack));
        verify(replaceMeta, never()).addEnchant(any(), anyInt(), anyBoolean());

        // Per-stack opt-out prevents update
        when(factory.readItemAutoUpdateOverride(stack)).thenReturn(Optional.of(false));
        assertFalse(updater.updateIfOutdated(stack));

        // Up-to-date hash is a no-op
        when(factory.readItemAutoUpdateOverride(stack)).thenReturn(Optional.empty());
        when(factory.readItemHash(stack)).thenReturn(Optional.of(def.contentFingerprint()));
        assertFalse(updater.updateIfOutdated(stack));

        // Per-item autoUpdate=false skips update when no per-stack override exists
        ItemDefinition disabledDef = swordDef("Blade Frozen", false, null);
        AssetRegistrySnapshot frozenSnap = new AssetRegistrySnapshot(
            null, Map.of(id.asString(), disabledDef), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of()
        );
        when(factory.readItemHash(stack)).thenReturn(Optional.of("stale"));
        ItemAutoUpdater frozenUpdater = new ItemAutoUpdater(factory, () -> frozenSnap, () -> null);
        assertFalse(frozenUpdater.updateIfOutdated(stack));
    }

    @Test
    void recipeManagerHandlesAnvilRepairBrewingAndCustomFuel() {
        Plugin plugin = mockPlugin();
        PaperItemFactory factory = mock(PaperItemFactory.class);
        AssetId bladeId = AssetId.parse("demo:blade");
        ItemDefinition fuelItem = swordDef("Fuel Blade", true, 1600);
        RecipeDefinition anvil = new RecipeDefinition(
            AssetId.parse("demo:anvil_fix"), RecipeDefinition.RecipeType.ANVIL_REPAIR,
            "demo:blade", 1, List.of(), Map.of(), List.of(), null, "demo:blade", "IRON_INGOT", 0f, 0, "pack.yml"
        );
        RecipeDefinition brew = new RecipeDefinition(
            AssetId.parse("demo:brew_tonic"), RecipeDefinition.RecipeType.BREWING,
            "demo:blade", 1, List.of(), Map.of(), List.of(), null, "POTION", "demo:blade", 0f, 0, "pack.yml"
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(bladeId.asString(), fuelItem), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(anvil.id().asString(), anvil, brew.id().asString(), brew), Map.of()
        );
        RecipeManager manager = new RecipeManager(plugin, factory, () -> snapshot, () -> null);
        manager.reloadRecipes();

        // Furnace fuel burn event
        ItemStack fuel = mock(ItemStack.class);
        when(factory.identify(fuel)).thenReturn(Optional.of(bladeId));
        FurnaceBurnEvent burnEvent = mock(FurnaceBurnEvent.class);
        when(burnEvent.getFuel()).thenReturn(fuel);
        manager.onFurnaceBurn(burnEvent);
        verify(burnEvent).setBurnTime(1600);
        verify(burnEvent).setBurning(true);

        // Anvil repair event
        ItemStack tool = mock(ItemStack.class);
        ItemStack cloned = mock(ItemStack.class);
        ItemMeta toolMeta = mock(ItemMeta.class, withSettings().extraInterfaces(Damageable.class));
        Damageable dmg = (Damageable) toolMeta;
        when(dmg.hasDamage()).thenReturn(true);
        when(dmg.hasMaxDamage()).thenReturn(true);
        when(dmg.getMaxDamage()).thenReturn(100);
        when(dmg.getDamage()).thenReturn(50);
        when(cloned.getItemMeta()).thenReturn(toolMeta);
        when(tool.isEmpty()).thenReturn(false);
        when(tool.clone()).thenReturn(cloned);
        when(factory.identify(tool)).thenReturn(Optional.of(bladeId));

        ItemStack ingot = mock(ItemStack.class);
        when(ingot.isEmpty()).thenReturn(false);
        when(ingot.getType()).thenReturn(Material.IRON_INGOT);
        when(ingot.getAmount()).thenReturn(1);

        AnvilInventory anvilInv = mock(AnvilInventory.class);
        when(anvilInv.getItem(0)).thenReturn(tool);
        when(anvilInv.getItem(1)).thenReturn(ingot);
        PrepareAnvilEvent anvilEvent = mock(PrepareAnvilEvent.class);
        when(anvilEvent.getInventory()).thenReturn(anvilInv);
        manager.onPrepareAnvil(anvilEvent);
        verify(dmg).setDamage(15); // 50 - round(100 * 0.35)
        verify(anvilEvent).setResult(cloned);

        // Brewing event
        ItemStack brewed = mock(ItemStack.class);
        when(brewed.clone()).thenReturn(brewed);
        when(factory.createItem(eq(snapshot), any(), eq(bladeId), eq(1))).thenReturn(Optional.of(brewed));
        ItemStack bottle = mock(ItemStack.class);
        when(bottle.isEmpty()).thenReturn(false);
        when(bottle.getType()).thenReturn(Material.POTION);
        BrewerInventory brewerInv = mock(BrewerInventory.class);
        when(brewerInv.getIngredient()).thenReturn(fuel);
        when(brewerInv.getItem(0)).thenReturn(bottle);
        List<ItemStack> results = new ArrayList<>(List.of(bottle, mock(ItemStack.class), mock(ItemStack.class)));
        BrewEvent brewEvent = mock(BrewEvent.class);
        when(brewEvent.getContents()).thenReturn(brewerInv);
        when(brewEvent.getResults()).thenReturn(results);
        manager.onBrew(brewEvent);
        assertEquals(brewed, results.get(0));
    }

    @Test
    void furnitureManagerEnforcesPlaceableOnPermissionAndInspectsHitboxes() {
        Plugin plugin = mockPlugin();
        PaperItemFactory factory = mock(PaperItemFactory.class);
        AssetId itemId = AssetId.parse("demo:sconce_item");
        AssetId furnId = AssetId.parse("demo:sconce");
        FurnitureDefinition def = new FurnitureDefinition(
            furnId, itemId, 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, false, false, 0, false, null, null, "pack.yml",
            new FurniturePlacementSpec(false, true, false),
            FurnitureTransformSpec.DEFAULT, 0, "demo.place.sconce", List.of(), 1, 1, 1
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(furnId.asString(), def), Map.of(), Map.of()
        );
        FurnitureManager manager = new FurnitureManager(plugin, factory, () -> snapshot, () -> null, ProtectionService.allowAll());

        Player player = mock(Player.class);
        ItemStack hand = mock(ItemStack.class);
        Block clicked = mock(Block.class);
        when(hand.isEmpty()).thenReturn(false);
        when(factory.identify(hand)).thenReturn(Optional.of(itemId));

        // Denied by permission
        when(player.hasPermission("demo.place.sconce")).thenReturn(false);
        PlayerInteractEvent permEvent = mock(PlayerInteractEvent.class);
        when(permEvent.getHand()).thenReturn(EquipmentSlot.HAND);
        when(permEvent.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(permEvent.getItem()).thenReturn(hand);
        when(permEvent.getClickedBlock()).thenReturn(clicked);
        when(permEvent.getBlockFace()).thenReturn(BlockFace.NORTH);
        when(permEvent.getPlayer()).thenReturn(player);
        manager.onPlace(permEvent);
        verify(permEvent).setCancelled(true);
        verify(player).sendMessage(any(Component.class));

        // Denied by placeable_on (floor=false, UP face)
        when(player.hasPermission("demo.place.sconce")).thenReturn(true);
        PlayerInteractEvent faceEvent = mock(PlayerInteractEvent.class);
        when(faceEvent.getHand()).thenReturn(EquipmentSlot.HAND);
        when(faceEvent.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(faceEvent.getItem()).thenReturn(hand);
        when(faceEvent.getClickedBlock()).thenReturn(clicked);
        when(faceEvent.getBlockFace()).thenReturn(BlockFace.UP);
        when(faceEvent.getPlayer()).thenReturn(player);
        manager.onPlace(faceEvent);
        verify(faceEvent).setCancelled(true);
        verify(clicked, never()).getRelative(BlockFace.UP);

        // Inspect nearby hitboxes
        Interaction hitbox = mock(Interaction.class);
        PersistentDataContainer pdc = mock(PersistentDataContainer.class);
        when(hitbox.getPersistentDataContainer()).thenReturn(pdc);
        when(pdc.get(any(NamespacedKey.class), eq(PersistentDataType.STRING))).thenReturn("demo:sconce");
        when(hitbox.getLocation()).thenReturn(new Location(null, 1.0, 64.0, 2.0));
        when(hitbox.getInteractionWidth()).thenReturn(1.5f);
        when(hitbox.getInteractionHeight()).thenReturn(2.0f);
        when(player.getNearbyEntities(10.0, 10.0, 10.0)).thenReturn(List.of(hitbox));
        List<String> lines = manager.inspectNearbyHitboxes(player, 10.0);
        assertEquals(1, lines.size());
        assertTrue(lines.getFirst().contains("demo:sconce"));
        assertTrue(lines.getFirst().contains("1.50x2.00"));
    }

    @Test
    void customBlockManagerBlocksDisallowedWorlds() {
        Plugin plugin = mockPlugin();
        PaperItemFactory factory = mock(PaperItemFactory.class);
        AssetId itemId = AssetId.parse("demo:ore_item");
        AssetId blockId = AssetId.parse("demo:ore");
        CustomBlockDefinition def = new CustomBlockDefinition(
            blockId, itemId, "STONE", null, null, 2.0, 0, true, null, null, null, "pack.yml",
            null, List.of(), false, null, List.of("world_mining*"), List.of("world_mining_event"), Map.of(), null
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(blockId.asString(), def), Map.of(), Map.of(), Map.of()
        );
        CustomBlockManager manager = new CustomBlockManager(plugin, factory, () -> snapshot, () -> null, ProtectionService.allowAll());

        ItemStack hand = mock(ItemStack.class);
        when(factory.identify(hand)).thenReturn(Optional.of(itemId));
        World blockedWorld = mock(World.class);
        when(blockedWorld.getName()).thenReturn("world_mining_event");
        Block block = mock(Block.class);
        when(block.getWorld()).thenReturn(blockedWorld);
        BlockPlaceEvent event = mock(BlockPlaceEvent.class);
        when(event.getItemInHand()).thenReturn(hand);
        when(event.getBlockPlaced()).thenReturn(block);
        when(event.getPlayer()).thenReturn(mock(Player.class));

        manager.onPlace(event);
        verify(event).setCancelled(true);
    }

    @Test
    void mythicMobsHookIsGracefullyInactiveAndExtendedLootListenerRespectsSpawnerFlag() {
        MythicMobsHook hook = new MythicMobsHook(() -> false);
        assertFalse(hook.isAvailable());
        assertTrue(hook.getMythicMobId(mock(Entity.class)).isEmpty());
        assertTrue(hook.resolveMythicItem("SkeletonKing").isEmpty());

        Plugin plugin = mockPlugin();
        PaperItemFactory factory = mock(PaperItemFactory.class);
        AssetId coinId = AssetId.parse("demo:coin");
        LootTableDefinition table = new LootTableDefinition(
            AssetId.parse("demo:zombie_coin"),
            LootTableDefinition.TargetType.MOB, "ZOMBIE",
            false, true, List.of(), List.of(),
            List.of(new BlockDropSpec("demo:coin", 1, 1, 1.0, false, false)), "pack.yml"
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(table.id().asString(), table)
        );
        ExtendedLootListener listener = new ExtendedLootListener(plugin, factory, null, hook, () -> snapshot, () -> null);

        // Tag spawner spawn
        LivingEntity spawned = mock(LivingEntity.class);
        PersistentDataContainer spawnPdc = mock(PersistentDataContainer.class);
        when(spawned.getPersistentDataContainer()).thenReturn(spawnPdc);
        CreatureSpawnEvent spawnEvent = mock(CreatureSpawnEvent.class);
        when(spawnEvent.getSpawnReason()).thenReturn(CreatureSpawnEvent.SpawnReason.SPAWNER);
        when(spawnEvent.getEntity()).thenReturn(spawned);
        listener.onCreatureSpawn(spawnEvent);
        verify(spawnPdc).set(eq(listener.getFromSpawnerKey()), eq(PersistentDataType.BYTE), eq((byte) 1));

        // Spawner zombie drops nothing
        when(spawned.getType()).thenReturn(EntityType.ZOMBIE);
        when(spawnPdc.has(listener.getFromSpawnerKey(), PersistentDataType.BYTE)).thenReturn(true);
        List<ItemStack> spawnerDrops = new ArrayList<>();
        EntityDeathEvent spawnerDeath = mock(EntityDeathEvent.class);
        when(spawnerDeath.getEntity()).thenReturn(spawned);
        when(spawnerDeath.getDrops()).thenReturn(spawnerDrops);
        listener.onEntityDeath(spawnerDeath);
        assertTrue(spawnerDrops.isEmpty());

        // Natural zombie drops custom coin
        LivingEntity natural = mock(LivingEntity.class);
        PersistentDataContainer naturalPdc = mock(PersistentDataContainer.class);
        when(natural.getPersistentDataContainer()).thenReturn(naturalPdc);
        when(naturalPdc.has(listener.getFromSpawnerKey(), PersistentDataType.BYTE)).thenReturn(false);
        when(natural.getType()).thenReturn(EntityType.ZOMBIE);
        ItemStack coinStack = mock(ItemStack.class);
        when(factory.createItem(eq(snapshot), any(), eq(coinId), eq(1))).thenReturn(Optional.of(coinStack));
        List<ItemStack> naturalDrops = new ArrayList<>();
        EntityDeathEvent naturalDeath = mock(EntityDeathEvent.class);
        when(naturalDeath.getEntity()).thenReturn(natural);
        when(naturalDeath.getDrops()).thenReturn(naturalDrops);
        listener.onEntityDeath(naturalDeath);
        assertEquals(1, naturalDrops.size());
        assertEquals(coinStack, naturalDrops.getFirst());
    }

    @Test
    void packDeliveryManagerRespectsProxyManagedAndDedupWindow() {
        PackDeliveryManager mgr = new PackDeliveryManager(null, "https://cdn.example.com", true, false, "Pack");
        mgr.publishAndGetUrl("b001", "0123456789abcdef0123456789abcdef01234567", null);

        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        PlayerJoinEvent join = new PlayerJoinEvent(player, (Component) null);

        // proxyManaged skips both onJoin and broadcastIfReachable
        mgr.updateProxyConfig(true, 0L);
        mgr.onJoin(join);
        assertTrue(mgr.broadcastIfReachable());
        verify(player, never()).setResourcePack(any(UUID.class), anyString(), any(byte[].class), any(Component.class), anyBoolean());

        // dedup window allows first send and suppresses duplicate send of same buildId
        mgr.updateProxyConfig(false, 60L);
        mgr.onJoin(join);
        mgr.onJoin(join);
        verify(player, times(1)).setResourcePack(any(UUID.class), anyString(), any(byte[].class), any(Component.class), anyBoolean());

        // new buildId bypasses dedup for old build
        mgr.publishAndGetUrl("b002", "fedcba9876543210fedcba9876543210fedcba98", null);
        mgr.onJoin(join);
        verify(player, times(2)).setResourcePack(any(UUID.class), anyString(), any(byte[].class), any(Component.class), anyBoolean());
    }

    @Test
    void furnitureStorageIsSharedAcrossPlayersAndDropsOnceWhenBroken() {
        Plugin plugin = mockPlugin();
        PaperItemFactory factory = mock(PaperItemFactory.class);
        AssetId itemId = AssetId.parse("demo:cabinet_item");
        AssetId furnId = AssetId.parse("demo:cabinet");
        FurnitureDefinition def = new FurnitureDefinition(
            furnId, itemId, 1.0, 1.0, 1.0, 1.0, 1.0, 0.0, false, false, 0, false, null, null, "pack.yml",
            FurniturePlacementSpec.DEFAULT,
            FurnitureTransformSpec.DEFAULT, 1, null, List.of(), 1, 1, 1
        );
        AssetRegistrySnapshot snapshot = new AssetRegistrySnapshot(
            null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(furnId.asString(), def), Map.of(), Map.of()
        );
        FurnitureManager manager = new FurnitureManager(plugin, factory, () -> snapshot, () -> null, ProtectionService.allowAll());

        // Backing PDC map and fake serializer
        java.util.Map<NamespacedKey, String> pdcMap = new java.util.HashMap<>();
        PersistentDataContainer pdc = mock(PersistentDataContainer.class);
        when(pdc.get(any(NamespacedKey.class), eq(PersistentDataType.STRING)))
            .thenAnswer(inv -> pdcMap.get(inv.getArgument(0)));
        org.mockito.Mockito.doAnswer(inv -> {
            pdcMap.put(inv.getArgument(0), inv.getArgument(2));
            return null;
        }).when(pdc).set(any(NamespacedKey.class), eq(PersistentDataType.STRING), anyString());
        org.mockito.Mockito.doAnswer(inv -> {
            pdcMap.remove(inv.getArgument(0));
            return null;
        }).when(pdc).remove(any(NamespacedKey.class));

        UUID hitboxId = UUID.randomUUID();
        World world = mock(World.class);
        Block block = mock(Block.class);
        when(block.getType()).thenReturn(Material.AIR);
        Location loc = new Location(world, 5, 64, 5) {
            @Override
            public Block getBlock() {
                return block;
            }
        };
        Interaction hitbox = mock(Interaction.class);
        when(hitbox.getUniqueId()).thenReturn(hitboxId);
        when(hitbox.getPersistentDataContainer()).thenReturn(pdc);
        when(hitbox.getLocation()).thenReturn(loc);
        pdcMap.put(manager.getFurnitureIdKey(), furnId.asString());

        List<ItemStack> droppedItems = new ArrayList<>();
        org.mockito.Mockito.doAnswer(inv -> {
            droppedItems.add(inv.getArgument(1));
            return null;
        }).when(world).dropItemNaturally(any(Location.class), any(ItemStack.class));

        // Shared fake inventory backed by ItemStack[9]
        java.util.concurrent.atomic.AtomicReference<org.bukkit.inventory.InventoryHolder> holderRef = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<ItemStack[]> savedSnapshot = new java.util.concurrent.atomic.AtomicReference<>(new ItemStack[9]);
        ItemStack[] liveSlots = new ItemStack[9];
        List<org.bukkit.entity.HumanEntity> viewers = new ArrayList<>();
        org.bukkit.inventory.Inventory sharedInv = mock(org.bukkit.inventory.Inventory.class);
        when(sharedInv.getSize()).thenReturn(9);
        when(sharedInv.getHolder()).thenAnswer(inv -> holderRef.get());
        when(sharedInv.getContents()).thenAnswer(inv -> liveSlots.clone());
        when(sharedInv.getViewers()).thenReturn(viewers);
        org.mockito.Mockito.doAnswer(inv -> {
            java.util.Arrays.fill(liveSlots, null);
            return null;
        }).when(sharedInv).clear();

        manager.setStorageSeams(
            uuid -> hitboxId.equals(uuid) ? hitbox : null,
            (holder, size, title) -> {
                holderRef.set(holder);
                return sharedInv;
            },
            contents -> {
                savedSnapshot.set(contents.clone());
                return new byte[] {1, 2, 3};
            },
            bytes -> savedSnapshot.get().clone()
        );

        Player p1 = mock(Player.class);
        Player p2 = mock(Player.class);
        when(p1.getUniqueId()).thenReturn(UUID.randomUUID());
        when(p2.getUniqueId()).thenReturn(UUID.randomUUID());
        List<org.bukkit.inventory.Inventory> p1Opened = new ArrayList<>();
        List<org.bukkit.inventory.Inventory> p2Opened = new ArrayList<>();
        org.mockito.Mockito.doAnswer(inv -> {
            p1Opened.add(inv.getArgument(0));
            viewers.add(p1);
            return null;
        }).when(p1).openInventory(any(org.bukkit.inventory.Inventory.class));
        org.mockito.Mockito.doAnswer(inv -> {
            p2Opened.add(inv.getArgument(0));
            viewers.add(p2);
            return null;
        }).when(p2).openInventory(any(org.bukkit.inventory.Inventory.class));

        // 1. Both players open the cabinet -> MUST receive the exact same Inventory instance
        org.bukkit.event.player.PlayerInteractEntityEvent e1 = mock(org.bukkit.event.player.PlayerInteractEntityEvent.class);
        when(e1.getHand()).thenReturn(EquipmentSlot.HAND);
        when(e1.getRightClicked()).thenReturn(hitbox);
        when(e1.getPlayer()).thenReturn(p1);
        manager.onInteractEntity(e1);

        org.bukkit.event.player.PlayerInteractEntityEvent e2 = mock(org.bukkit.event.player.PlayerInteractEntityEvent.class);
        when(e2.getHand()).thenReturn(EquipmentSlot.HAND);
        when(e2.getRightClicked()).thenReturn(hitbox);
        when(e2.getPlayer()).thenReturn(p2);
        manager.onInteractEntity(e2);

        assertEquals(1, p1Opened.size());
        assertEquals(1, p2Opened.size());
        assertTrue(p1Opened.getFirst() == p2Opened.getFirst(), "Both players must share the exact same live Inventory");

        // 2. Player 1 places item A, Player 2 places item B; close P1 then P2 -> both items preserved
        ItemStack itemA = mock(ItemStack.class);
        ItemStack itemB = mock(ItemStack.class);
        when(itemA.isEmpty()).thenReturn(false);
        when(itemB.isEmpty()).thenReturn(false);
        liveSlots[0] = itemA;
        liveSlots[1] = itemB;

        org.bukkit.event.inventory.InventoryCloseEvent close1 = mock(org.bukkit.event.inventory.InventoryCloseEvent.class);
        when(close1.getInventory()).thenReturn(sharedInv);
        when(close1.getPlayer()).thenReturn(p1);
        manager.onInventoryClose(close1);
        viewers.remove(p1);
        assertEquals(itemA, savedSnapshot.get()[0]);
        assertEquals(itemB, savedSnapshot.get()[1]);

        // Re-open P1 and break while both players still view it -> drop ONCE, clear & close both, late close ignored
        viewers.add(p1);
        assertTrue(manager.removeFurniture(hitbox, false));
        assertEquals(2, droppedItems.size(), "Live items must drop exact once when broken while open");
        assertTrue(droppedItems.contains(itemA) && droppedItems.contains(itemB));
        verify(p1).closeInventory();
        verify(p2).closeInventory();
        verify(sharedInv).clear();
        assertFalse(pdcMap.containsKey(manager.getStorageKey()));

        // Late close events after break must be complete no-ops
        manager.onInventoryClose(close1);
        assertFalse(pdcMap.containsKey(manager.getStorageKey()));
    }
}
