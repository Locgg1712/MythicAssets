package dev.mythicassets.paper.world;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BehaviorSpec;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.core.model.FurnitureTransformSpec;
import dev.mythicassets.paper.api.event.FurnitureBreakEvent;
import dev.mythicassets.paper.api.event.FurniturePlaceEvent;
import dev.mythicassets.paper.hook.BukkitFakeEventHook;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.item.TextFormatter;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Light;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Display-backed custom furniture manager using {@link ItemDisplay} + {@link Interaction}
 * hitbox entities with 8-way rotation, {@code placeable_on} restrictions, permissions,
 * multi-block solid barrier footprints (up to 3x3x3), {@code display_transformation} with
 * {@code auto_update_in_world}, PDC-backed storage inventories, right-click actions,
 * optional seating with occupied guard, light block, orphan seat cleanup, region protection
 * checks, cancellable API events, and restart persistence.
 */
public final class FurnitureManager implements Listener {

    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final ProtectionService protectionService;

    private final NamespacedKey furnitureIdKey;
    private final NamespacedKey displayUuidKey;
    private final NamespacedKey seatMarkerKey;
    private final NamespacedKey barriersKey;
    private final NamespacedKey storageKey;
    @FunctionalInterface
    public interface InventoryCreator {
        Inventory create(InventoryHolder holder, int size, net.kyori.adventure.text.Component title);
    }

    private final Map<UUID, UUID> activeSeatsByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> activeSeatByFurniture = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> seatToFurniture = new ConcurrentHashMap<>();
    private final Map<UUID, StorageHolder> openStorages = new ConcurrentHashMap<>();

    private java.util.function.Function<UUID, Entity> entityLookup = Bukkit::getEntity;
    private InventoryCreator inventoryCreator = Bukkit::createInventory;
    private java.util.function.Function<ItemStack[], byte[]> itemSerializer = ItemStack::serializeItemsAsBytes;
    private java.util.function.Function<byte[], ItemStack[]> itemDeserializer = ItemStack::deserializeItemsFromBytes;

    public FurnitureManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this(plugin, itemFactory, snapshotSupplier, emojiSupplier, ProtectionService.allowAll());
    }

    public FurnitureManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier,
        ProtectionService protectionService
    ) {
        this.itemFactory = itemFactory;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
        this.protectionService = protectionService == null ? ProtectionService.allowAll() : protectionService;
        this.furnitureIdKey = new NamespacedKey(plugin, "furniture_id");
        this.displayUuidKey = new NamespacedKey(plugin, "furniture_display_uuid");
        this.seatMarkerKey = new NamespacedKey(plugin, "furniture_seat");
        this.barriersKey = new NamespacedKey(plugin, "furniture_barriers");
        this.storageKey = new NamespacedKey(plugin, "furniture_storage");
    }

    public void setStorageSeams(
        java.util.function.Function<UUID, Entity> entityLookup,
        InventoryCreator inventoryCreator,
        java.util.function.Function<ItemStack[], byte[]> itemSerializer,
        java.util.function.Function<byte[], ItemStack[]> itemDeserializer
    ) {
        this.entityLookup = entityLookup == null ? Bukkit::getEntity : entityLookup;
        this.inventoryCreator = inventoryCreator == null ? Bukkit::createInventory : inventoryCreator;
        this.itemSerializer = itemSerializer == null ? ItemStack::serializeItemsAsBytes : itemSerializer;
        this.itemDeserializer = itemDeserializer == null ? ItemStack::deserializeItemsFromBytes : itemDeserializer;
    }

    public NamespacedKey getStorageKey() {
        return storageKey;
    }

    public NamespacedKey getFurnitureIdKey() {
        return furnitureIdKey;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(PlayerInteractEvent event) {
        if (BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack hand = event.getItem();
        Optional<AssetId> itemIdOpt = itemFactory.identify(hand);
        if (itemIdOpt.isEmpty()) {
            return;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        FurnitureDefinition def = snapshot.findFurnitureByItem(itemIdOpt.get());
        if (def == null || event.getClickedBlock() == null) {
            return;
        }
        event.setCancelled(true);

        Player player = event.getPlayer();
        if (def.permission() != null && !player.hasPermission(def.permission())) {
            player.sendMessage(TextFormatter.format("&cBạn không có quyền đặt nội thất này.", emojiSupplier.get()));
            return;
        }
        org.bukkit.block.BlockFace face = event.getBlockFace() != null ? event.getBlockFace() : org.bukkit.block.BlockFace.UP;
        if (!def.placeableOn().allowsFace(face.name())) {
            player.sendMessage(TextFormatter.format("&cKhông thể đặt nội thất này lên bề mặt đó.", emojiSupplier.get()));
            return;
        }

        Block targetBlock = event.getClickedBlock().getRelative(face);
        if (!targetBlock.getType().isAir()) {
            return;
        }
        if (!protectionService.canPlaceOrNotify(player, targetBlock.getLocation())) {
            return;
        }

        List<Block> solidFootprint = def.solid() ? computeSolidFootprint(targetBlock, def) : List.of();
        for (Block b : solidFootprint) {
            if (!b.getType().isAir()) {
                return;
            }
        }

        float yaw = def.rotatable() ? Math.round((player.getLocation().getYaw() + 180f) / 45f) * 45f : 0f;
        Location baseLoc = targetBlock.getLocation().add(0.5, 0.0, 0.5);
        baseLoc.setYaw(yaw);
        baseLoc.setPitch(0f);

        FurniturePlaceEvent placeEvent = new FurniturePlaceEvent(player, baseLoc, def.id());
        Bukkit.getPluginManager().callEvent(placeEvent);
        if (placeEvent.isCancelled()) {
            return;
        }

        ItemStack displayItem = itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1).orElse(null);
        if (displayItem == null) {
            return;
        }

        Location displayLoc = baseLoc.clone().add(0.0, 0.5 + def.offsetY(), 0.0);
        ItemDisplay display = targetBlock.getWorld().spawn(displayLoc, ItemDisplay.class, entity -> {
            applyDisplayDefinition(entity, displayItem, def);
            entity.setPersistent(true);
        });

        StringBuilder barrierCoords = new StringBuilder();
        for (Block b : solidFootprint) {
            b.setType(Material.BARRIER, false);
            if (!barrierCoords.isEmpty()) {
                barrierCoords.append(';');
            }
            barrierCoords.append(b.getX()).append(',').append(b.getY()).append(',').append(b.getZ());
        }
        if (!def.solid() && def.lightLevel() > 0) {
            targetBlock.setType(Material.LIGHT, false);
            if (targetBlock.getBlockData() instanceof Light lightData) {
                lightData.setLevel(Math.clamp(def.lightLevel(), 0, 15));
                targetBlock.setBlockData(lightData, false);
            }
        }

        String barrierStr = barrierCoords.toString();
        targetBlock.getWorld().spawn(baseLoc, Interaction.class, hitbox -> {
            hitbox.setInteractionWidth((float) def.hitboxWidth());
            hitbox.setInteractionHeight((float) def.hitboxHeight());
            hitbox.setResponsive(true);
            hitbox.setPersistent(true);
            PersistentDataContainer pdc = hitbox.getPersistentDataContainer();
            pdc.set(furnitureIdKey, PersistentDataType.STRING, def.id().asString());
            pdc.set(displayUuidKey, PersistentDataType.STRING, display.getUniqueId().toString());
            if (!barrierStr.isEmpty()) {
                pdc.set(barriersKey, PersistentDataType.STRING, barrierStr);
            }
        });

        if (def.placeSound() != null && !def.placeSound().isBlank()) {
            targetBlock.getWorld().playSound(baseLoc, def.placeSound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
        }
        if (player.getGameMode() != GameMode.CREATIVE && hand != null) {
            hand.setAmount(hand.getAmount() - 1);
        }
    }

    public boolean canPlaceFurniture(Location baseLoc, AssetId furnitureId) {
        if (baseLoc == null || baseLoc.getWorld() == null || furnitureId == null) {
            return false;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return false;
        }
        FurnitureDefinition def = snapshot.furniture().get(furnitureId.asString());
        if (def == null) {
            return false;
        }
        return itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1).isPresent();
    }

    /**
     * Programmatically spawns a configured custom furniture piece at {@code baseLoc}.
     * Used by {@code ItemsAdderRuntimeMigrator} and API callers.
     */
    public boolean placeFurniture(Location baseLoc, AssetId furnitureId, float yaw) {
        if (baseLoc == null || baseLoc.getWorld() == null || furnitureId == null) {
            return false;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return false;
        }
        FurnitureDefinition def = snapshot.furniture().get(furnitureId.asString());
        if (def == null) {
            return false;
        }
        ItemStack displayItem = itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1).orElse(null);
        if (displayItem == null) {
            return false;
        }
        World world = baseLoc.getWorld();
        Block targetBlock = baseLoc.getBlock();
        Location spawnBase = targetBlock.getLocation().add(0.5, 0.0, 0.5);
        spawnBase.setYaw(yaw);
        spawnBase.setPitch(0f);

        Location displayLoc = spawnBase.clone().add(0.0, 0.5 + def.offsetY(), 0.0);
        ItemDisplay display = world.spawn(displayLoc, ItemDisplay.class, entity -> {
            applyDisplayDefinition(entity, displayItem, def);
            entity.setPersistent(true);
        });
        if (display == null) {
            return false;
        }

        StringBuilder barrierCoords = new StringBuilder();
        if (def.solid()) {
            for (Block b : computeSolidFootprint(targetBlock, def)) {
                b.setType(Material.BARRIER, false);
                if (!barrierCoords.isEmpty()) {
                    barrierCoords.append(';');
                }
                barrierCoords.append(b.getX()).append(',').append(b.getY()).append(',').append(b.getZ());
            }
        } else if (def.lightLevel() > 0) {
            targetBlock.setType(Material.LIGHT, false);
            if (targetBlock.getBlockData() instanceof Light lightData) {
                lightData.setLevel(Math.clamp(def.lightLevel(), 0, 15));
                targetBlock.setBlockData(lightData, false);
            }
        }

        String barrierStr = barrierCoords.toString();
        Interaction spawnedHitbox = world.spawn(spawnBase, Interaction.class, hitbox -> {
            hitbox.setInteractionWidth((float) def.hitboxWidth());
            hitbox.setInteractionHeight((float) def.hitboxHeight());
            hitbox.setResponsive(true);
            hitbox.setPersistent(true);
            PersistentDataContainer pdc = hitbox.getPersistentDataContainer();
            pdc.set(furnitureIdKey, PersistentDataType.STRING, def.id().asString());
            pdc.set(displayUuidKey, PersistentDataType.STRING, display.getUniqueId().toString());
            if (!barrierStr.isEmpty()) {
                pdc.set(barriersKey, PersistentDataType.STRING, barrierStr);
            }
        });
        if (spawnedHitbox == null) {
            display.remove();
            return false;
        }
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND || !(event.getRightClicked() instanceof Interaction hitbox)) {
            return;
        }
        String furnId = hitbox.getPersistentDataContainer().get(furnitureIdKey, PersistentDataType.STRING);
        if (furnId == null) {
            return;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return;
        }
        FurnitureDefinition def = snapshot.furniture().get(furnId);
        if (def == null) {
            return;
        }
        boolean hasInteraction = def.sittable() || def.storageRows() > 0 || !def.actions().isEmpty();
        if (!hasInteraction) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (def.permission() != null && !player.hasPermission(def.permission())) {
            player.sendMessage(TextFormatter.format("&cBạn không có quyền sử dụng nội thất này.", emojiSupplier.get()));
            return;
        }
        if (!protectionService.canInteractOrNotify(player, hitbox.getLocation())) {
            return;
        }

        if (!def.actions().isEmpty()) {
            executeFurnitureActions(player, hitbox.getLocation(), def.actions());
        }

        if (def.storageRows() > 0) {
            openFurnitureStorage(player, hitbox, def);
            return;
        }

        if (def.sittable()) {
            sitPlayer(player, hitbox);
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof StorageHolder holder)) {
            return;
        }
        if (holder.removed) {
            return;
        }
        Entity entity = entityLookup.apply(holder.hitboxUuid);
        if (entity instanceof Interaction hitbox) {
            saveStorageToPdc(hitbox, holder.inventory.getContents());
        }
        UUID closingId = event.getPlayer() != null ? event.getPlayer().getUniqueId() : null;
        boolean hasOtherViewer = false;
        if (holder.inventory.getViewers() != null) {
            for (org.bukkit.entity.HumanEntity viewer : holder.inventory.getViewers()) {
                if (viewer != null && !viewer.getUniqueId().equals(closingId)) {
                    hasOtherViewer = true;
                    break;
                }
            }
        }
        if (!hasOtherViewer) {
            openStorages.remove(holder.hitboxUuid, holder);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamageFurniture(EntityDamageByEntityEvent event) {
        if (BukkitFakeEventHook.isDispatchingFakeEvent()) {
            return;
        }
        if (!(event.getEntity() instanceof Interaction hitbox)) {
            return;
        }
        String furnId = hitbox.getPersistentDataContainer().get(furnitureIdKey, PersistentDataType.STRING);
        if (furnId == null) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getDamager() instanceof Player player)) {
            return;
        }
        if (!protectionService.canBreakOrNotify(player, hitbox.getLocation())) {
            return;
        }
        AssetId parsedId;
        try {
            parsedId = AssetId.parse(furnId);
        } catch (IllegalArgumentException ex) {
            return;
        }
        boolean defaultDrop = player.getGameMode() != GameMode.CREATIVE;
        FurnitureBreakEvent breakEvent = new FurnitureBreakEvent(player, hitbox.getLocation(), parsedId, defaultDrop);
        Bukkit.getPluginManager().callEvent(breakEvent);
        if (breakEvent.isCancelled()) {
            return;
        }
        removeFurniture(hitbox, breakEvent.isDropItems());
    }

    @EventHandler
    public void onDismount(EntityDismountEvent event) {
        if (event.getEntity() instanceof Player player) {
            removePlayerSeat(player.getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        removePlayerSeat(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        for (Entity entity : event.getChunk().getEntities()) {
            if (entity instanceof ArmorStand stand
                && stand.getPersistentDataContainer().has(seatMarkerKey, PersistentDataType.BYTE)
                && stand.getPassengers().isEmpty()) {
                UUID seatId = stand.getUniqueId();
                UUID furnId = seatToFurniture.remove(seatId);
                if (furnId != null) {
                    activeSeatByFurniture.remove(furnId, seatId);
                }
                stand.remove();
            }
        }
    }

    public int refreshLoadedFurniture() {
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.furniture().isEmpty()) {
            return 0;
        }
        int refreshed = 0;
        for (World world : Bukkit.getWorlds()) {
            for (Interaction hitbox : world.getEntitiesByClass(Interaction.class)) {
                PersistentDataContainer pdc = hitbox.getPersistentDataContainer();
                String furnId = pdc.get(furnitureIdKey, PersistentDataType.STRING);
                if (furnId == null) {
                    continue;
                }
                FurnitureDefinition def = snapshot.furniture().get(furnId);
                if (def == null || !def.displayTransform().autoUpdateInWorld()) {
                    continue;
                }
                String displayUuid = pdc.get(displayUuidKey, PersistentDataType.STRING);
                if (displayUuid == null) {
                    continue;
                }
                try {
                    Entity displayEntity = Bukkit.getEntity(UUID.fromString(displayUuid));
                    if (displayEntity instanceof ItemDisplay display) {
                        ItemStack item = itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1).orElse(null);
                        if (item != null) {
                            applyDisplayDefinition(display, item, def);
                            refreshed++;
                        }
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return refreshed;
    }

    public List<String> inspectNearbyHitboxes(Player player, double radius) {
        List<String> lines = new ArrayList<>();
        if (player == null) {
            return lines;
        }
        for (Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (entity instanceof Interaction hitbox) {
                String furnId = hitbox.getPersistentDataContainer().get(furnitureIdKey, PersistentDataType.STRING);
                if (furnId != null) {
                    Location l = hitbox.getLocation();
                    lines.add(String.format(Locale.ROOT,
                        "%s @ (%.1f, %.1f, %.1f) size=%.2fx%.2f",
                        furnId, l.getX(), l.getY(), l.getZ(),
                        hitbox.getInteractionWidth(), hitbox.getInteractionHeight()));
                }
            }
        }
        return lines;
    }

    public Optional<AssetId> getFurnitureId(Entity entity) {
        if (!(entity instanceof Interaction hitbox)) {
            return Optional.empty();
        }
        String furnId = hitbox.getPersistentDataContainer().get(furnitureIdKey, PersistentDataType.STRING);
        if (furnId == null || furnId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(AssetId.parse(furnId));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public boolean removeFurniture(Entity entity, boolean drop) {
        if (!(entity instanceof Interaction hitbox)) {
            return false;
        }
        PersistentDataContainer pdc = hitbox.getPersistentDataContainer();
        String furnId = pdc.get(furnitureIdKey, PersistentDataType.STRING);
        if (furnId == null) {
            return false;
        }

        UUID hitboxId = hitbox.getUniqueId();
        UUID seatId = activeSeatByFurniture.remove(hitboxId);
        if (seatId != null) {
            seatToFurniture.remove(seatId);
            activeSeatsByPlayer.values().removeIf(seatId::equals);
            Entity seat = Bukkit.getEntity(seatId);
            if (seat != null) {
                seat.remove();
            }
        }

        String displayUuid = pdc.get(displayUuidKey, PersistentDataType.STRING);
        if (displayUuid != null) {
            try {
                Entity display = Bukkit.getEntity(UUID.fromString(displayUuid));
                if (display != null) {
                    display.remove();
                }
            } catch (IllegalArgumentException ignored) {
            }
        }

        Location loc = hitbox.getLocation();
        // Drop stored items ONCE (prefer live shared inventory when viewers are open)
        StorageHolder activeHolder = openStorages.remove(hitboxId);
        if (activeHolder != null) {
            activeHolder.removed = true;
            ItemStack[] liveContents = activeHolder.inventory.getContents();
            activeHolder.inventory.clear();
            pdc.remove(storageKey);
            if (activeHolder.inventory.getViewers() != null) {
                for (org.bukkit.entity.HumanEntity viewer : new ArrayList<>(activeHolder.inventory.getViewers())) {
                    if (viewer != null) {
                        viewer.closeInventory();
                    }
                }
            }
            if (liveContents != null) {
                for (ItemStack stored : liveContents) {
                    if (stored != null && !stored.isEmpty()) {
                        loc.getWorld().dropItemNaturally(loc, stored);
                    }
                }
            }
        } else {
            String storageB64 = pdc.get(storageKey, PersistentDataType.STRING);
            pdc.remove(storageKey);
            if (storageB64 != null && !storageB64.isBlank()) {
                for (ItemStack stored : deserializeItems(storageB64)) {
                    if (stored != null && !stored.isEmpty()) {
                        loc.getWorld().dropItemNaturally(loc, stored);
                    }
                }
            }
        }

        // Remove all multi-block solid barriers recorded in PDC
        String barriers = pdc.get(barriersKey, PersistentDataType.STRING);
        if (barriers != null && !barriers.isBlank()) {
            for (String coord : barriers.split(";")) {
                String[] xyz = coord.split(",");
                if (xyz.length == 3) {
                    try {
                        Block b = loc.getWorld().getBlockAt(
                            Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2])
                        );
                        if (b.getType() == Material.BARRIER) {
                            b.setType(Material.AIR, false);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }

        Block block = loc.getBlock();
        if (block.getType() == Material.BARRIER || block.getType() == Material.LIGHT) {
            block.setType(Material.AIR, false);
        }
        hitbox.remove();

        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return true;
        }
        FurnitureDefinition def = snapshot.furniture().get(furnId);
        if (def != null) {
            if (def.breakSound() != null && !def.breakSound().isBlank()) {
                loc.getWorld().playSound(loc, def.breakSound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
            }
            if (drop) {
                itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1)
                    .ifPresent(stack -> loc.getWorld().dropItemNaturally(loc, stack));
            }
        }
        return true;
    }

    public void flushAndCloseAllStorages() {
        List<StorageHolder> holders = new ArrayList<>(openStorages.values());
        openStorages.clear();
        for (StorageHolder holder : holders) {
            if (holder.removed) {
                continue;
            }
            Entity entity = entityLookup.apply(holder.hitboxUuid);
            if (entity instanceof Interaction hitbox) {
                saveStorageToPdc(hitbox, holder.inventory.getContents());
            }
            if (holder.inventory.getViewers() != null) {
                for (org.bukkit.entity.HumanEntity viewer : new ArrayList<>(holder.inventory.getViewers())) {
                    if (viewer != null) {
                        viewer.closeInventory();
                    }
                }
            }
        }
    }

    public void cleanupAllSeats() {
        for (UUID seatId : activeSeatsByPlayer.values()) {
            Entity seat = Bukkit.getEntity(seatId);
            if (seat != null) {
                seat.remove();
            }
        }
        activeSeatsByPlayer.clear();
        activeSeatByFurniture.clear();
        seatToFurniture.clear();
    }

    private void sitPlayer(Player player, Interaction hitbox) {
        UUID hitboxId = hitbox.getUniqueId();
        UUID existingSeatId = activeSeatByFurniture.get(hitboxId);
        if (existingSeatId != null) {
            Entity existingSeat = Bukkit.getEntity(existingSeatId);
            if (existingSeat != null && !existingSeat.getPassengers().isEmpty()) {
                return;
            }
            if (existingSeat != null) {
                existingSeat.remove();
            }
            activeSeatByFurniture.remove(hitboxId);
            seatToFurniture.remove(existingSeatId);
        }

        removePlayerSeat(player.getUniqueId());

        Location seatLoc = hitbox.getLocation().clone().add(0.0, 0.35, 0.0);
        ArmorStand seat = hitbox.getWorld().spawn(seatLoc, ArmorStand.class, stand -> {
            stand.setInvisible(true);
            stand.setMarker(true);
            stand.setGravity(false);
            stand.setSilent(true);
            stand.setPersistent(false);
            stand.getPersistentDataContainer().set(seatMarkerKey, PersistentDataType.BYTE, (byte) 1);
        });
        seat.addPassenger(player);
        activeSeatsByPlayer.put(player.getUniqueId(), seat.getUniqueId());
        activeSeatByFurniture.put(hitboxId, seat.getUniqueId());
        seatToFurniture.put(seat.getUniqueId(), hitboxId);
    }

    private void openFurnitureStorage(Player player, Interaction hitbox, FurnitureDefinition def) {
        int size = def.storageRows() * 9;
        UUID hitboxId = hitbox.getUniqueId();
        StorageHolder holder = openStorages.compute(hitboxId, (id, existing) -> {
            if (existing != null && !existing.removed && existing.inventory.getSize() == size) {
                return existing;
            }
            StorageHolder created = new StorageHolder(id);
            Inventory inv = inventoryCreator.create(created, size,
                TextFormatter.format(def.id().path(), emojiSupplier.get()));
            created.inventory = inv;
            String storedB64 = hitbox.getPersistentDataContainer().get(storageKey, PersistentDataType.STRING);
            if (storedB64 != null && !storedB64.isBlank()) {
                ItemStack[] items = deserializeItems(storedB64);
                for (int i = 0; i < Math.min(size, items.length); i++) {
                    if (items[i] != null) {
                        inv.setItem(i, items[i]);
                    }
                }
            }
            return created;
        });
        player.openInventory(holder.inventory);
    }

    private void saveStorageToPdc(Interaction hitbox, ItemStack[] contents) {
        try {
            byte[] raw = itemSerializer.apply(contents);
            hitbox.getPersistentDataContainer().set(
                storageKey, PersistentDataType.STRING, Base64.getEncoder().encodeToString(raw)
            );
        } catch (Throwable ignored) {
        }
    }

    private ItemStack[] deserializeItems(String base64) {
        try {
            byte[] raw = Base64.getDecoder().decode(base64);
            return itemDeserializer.apply(raw);
        } catch (Throwable ignored) {
            return new ItemStack[0];
        }
    }

    private void executeFurnitureActions(Player player, Location loc, List<BehaviorSpec> actions) {
        EmojiReplacer emoji = emojiSupplier.get();
        for (BehaviorSpec spec : actions) {
            if (spec.sound() != null && !spec.sound().isBlank()) {
                loc.getWorld().playSound(loc, spec.sound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
            }
            if (spec.message() != null && !spec.message().isBlank()) {
                player.sendMessage(TextFormatter.format(spec.message().replace("{player}", player.getName()), emoji));
            }
            if (spec.command() != null && !spec.command().isBlank()) {
                String resolved = spec.command().replace("{player}", player.getName());
                if (resolved.startsWith("/")) {
                    resolved = resolved.substring(1);
                }
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), resolved);
            }
        }
    }

    private static void applyDisplayDefinition(ItemDisplay entity, ItemStack item, FurnitureDefinition def) {
        FurnitureTransformSpec t = def.displayTransform();
        entity.setItemStack(item);
        ItemDisplay.ItemDisplayTransform transform;
        try {
            transform = ItemDisplay.ItemDisplayTransform.valueOf(t.displayTransform());
        } catch (IllegalArgumentException ex) {
            transform = ItemDisplay.ItemDisplayTransform.FIXED;
        }
        entity.setItemDisplayTransform(transform);
        Quaternionf rot = new Quaternionf().rotateXYZ(
            (float) Math.toRadians(t.rotX()),
            (float) Math.toRadians(t.rotY()),
            (float) Math.toRadians(t.rotZ())
        );
        entity.setTransformation(new Transformation(
            new Vector3f((float) t.tx(), (float) t.ty(), (float) t.tz()),
            rot,
            new Vector3f((float) def.scaleX(), (float) def.scaleY(), (float) def.scaleZ()),
            new Quaternionf()
        ));
    }

    private static List<Block> computeSolidFootprint(Block origin, FurnitureDefinition def) {
        List<Block> out = new ArrayList<>();
        int w = def.solidWidth();
        int h = def.solidHeight();
        int d = def.solidDepth();
        int minX = -(w / 2);
        int minZ = -(d / 2);
        for (int dx = 0; dx < w; dx++) {
            for (int dy = 0; dy < h; dy++) {
                for (int dz = 0; dz < d; dz++) {
                    out.add(origin.getRelative(minX + dx, dy, minZ + dz));
                }
            }
        }
        return out;
    }

    private void removePlayerSeat(UUID playerId) {
        UUID seatId = activeSeatsByPlayer.remove(playerId);
        if (seatId != null) {
            UUID furnId = seatToFurniture.remove(seatId);
            if (furnId != null) {
                activeSeatByFurniture.remove(furnId, seatId);
            }
            Entity seat = Bukkit.getEntity(seatId);
            if (seat != null) {
                seat.remove();
            }
        }
    }

    private static final class StorageHolder implements InventoryHolder {
        final UUID hitboxUuid;
        Inventory inventory;
        volatile boolean removed;

        StorageHolder(UUID hitboxUuid) {
            this.hitboxUuid = hitboxUuid;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
