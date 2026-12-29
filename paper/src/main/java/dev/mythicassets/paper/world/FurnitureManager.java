package dev.mythicassets.paper.world;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.paper.api.event.FurnitureBreakEvent;
import dev.mythicassets.paper.api.event.FurniturePlaceEvent;
import dev.mythicassets.paper.hook.BukkitFakeEventHook;
import dev.mythicassets.paper.hook.ProtectionService;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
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
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Display-backed custom furniture manager using {@link ItemDisplay} + {@link Interaction}
 * hitbox entities with 8-way rotation, optional seating with occupied guard, solid barrier,
 * light block, orphan seat cleanup, region protection checks, cancellable API events,
 * and restart persistence.
 */
public final class FurnitureManager implements Listener {

    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final ProtectionService protectionService;

    private final NamespacedKey furnitureIdKey;
    private final NamespacedKey displayUuidKey;
    private final NamespacedKey seatMarkerKey;
    private final Map<UUID, UUID> activeSeatsByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> activeSeatByFurniture = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> seatToFurniture = new ConcurrentHashMap<>();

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

        Block targetBlock = event.getClickedBlock().getRelative(event.getBlockFace());
        if (!targetBlock.getType().isAir()) {
            return;
        }
        Player player = event.getPlayer();
        if (!protectionService.canPlaceOrNotify(player, targetBlock.getLocation())) {
            return;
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
            entity.setItemStack(displayItem);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setTransformation(new Transformation(
                new Vector3f(0f, 0f, 0f),
                new AxisAngle4f(),
                new Vector3f((float) def.scaleX(), (float) def.scaleY(), (float) def.scaleZ()),
                new AxisAngle4f()
            ));
            entity.setPersistent(true);
        });

        targetBlock.getWorld().spawn(baseLoc, Interaction.class, hitbox -> {
            hitbox.setInteractionWidth((float) def.hitboxWidth());
            hitbox.setInteractionHeight((float) def.hitboxHeight());
            hitbox.setResponsive(true);
            hitbox.setPersistent(true);
            PersistentDataContainer pdc = hitbox.getPersistentDataContainer();
            pdc.set(furnitureIdKey, PersistentDataType.STRING, def.id().asString());
            pdc.set(displayUuidKey, PersistentDataType.STRING, display.getUniqueId().toString());
        });

        if (def.solid()) {
            targetBlock.setType(Material.BARRIER, false);
        } else if (def.lightLevel() > 0) {
            targetBlock.setType(Material.LIGHT, false);
            if (targetBlock.getBlockData() instanceof Light lightData) {
                lightData.setLevel(Math.clamp(def.lightLevel(), 0, 15));
                targetBlock.setBlockData(lightData, false);
            }
        }

        if (def.placeSound() != null && !def.placeSound().isBlank()) {
            targetBlock.getWorld().playSound(baseLoc, def.placeSound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
        }
        if (player.getGameMode() != GameMode.CREATIVE && hand != null) {
            hand.setAmount(hand.getAmount() - 1);
        }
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
        if (def == null || !def.sittable()) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!protectionService.canInteractOrNotify(player, hitbox.getLocation())) {
            return;
        }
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
}
