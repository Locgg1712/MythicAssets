package dev.mythicassets.paper.world;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.paper.item.PaperItemFactory;
import org.bukkit.Bukkit;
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
 * hitbox entities with 8-way rotation, optional seating, solid barrier, light block, and restart persistence.
 */
public final class FurnitureManager implements Listener {

    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;

    private final NamespacedKey furnitureIdKey;
    private final NamespacedKey displayUuidKey;
    private final NamespacedKey seatMarkerKey;
    private final Map<UUID, UUID> activeSeatsByPlayer = new ConcurrentHashMap<>();

    public FurnitureManager(
        Plugin plugin,
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.itemFactory = itemFactory;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
        this.furnitureIdKey = new NamespacedKey(plugin, "furniture_id");
        this.displayUuidKey = new NamespacedKey(plugin, "furniture_display_uuid");
        this.seatMarkerKey = new NamespacedKey(plugin, "furniture_seat");
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(PlayerInteractEvent event) {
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
        float yaw = def.rotatable() ? Math.round((player.getLocation().getYaw() + 180f) / 45f) * 45f : 0f;
        Location baseLoc = targetBlock.getLocation().add(0.5, 0.0, 0.5);
        baseLoc.setYaw(yaw);
        baseLoc.setPitch(0f);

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
                lightData.setLevel(def.lightLevel());
                targetBlock.setBlockData(lightData, false);
            }
        }

        if (def.placeSound() != null && !def.placeSound().isBlank()) {
            targetBlock.getWorld().playSound(baseLoc, def.placeSound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
        }
        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE && hand != null) {
            hand.setAmount(hand.getAmount() - 1);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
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
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamageFurniture(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Interaction hitbox)) {
            return;
        }
        PersistentDataContainer pdc = hitbox.getPersistentDataContainer();
        String furnId = pdc.get(furnitureIdKey, PersistentDataType.STRING);
        if (furnId == null) {
            return;
        }
        event.setCancelled(true);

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
            return;
        }
        FurnitureDefinition def = snapshot.furniture().get(furnId);
        if (def != null) {
            if (def.breakSound() != null && !def.breakSound().isBlank()) {
                loc.getWorld().playSound(loc, def.breakSound(), SoundCategory.BLOCKS, 1.0f, 1.0f);
            }
            itemFactory.createItem(snapshot, emojiSupplier.get(), def.itemId(), 1)
                .ifPresent(drop -> loc.getWorld().dropItemNaturally(loc, drop));
        }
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

    public void cleanupAllSeats() {
        for (UUID seatId : activeSeatsByPlayer.values()) {
            Entity seat = Bukkit.getEntity(seatId);
            if (seat != null) {
                seat.remove();
            }
        }
        activeSeatsByPlayer.clear();
    }

    private void removePlayerSeat(UUID playerId) {
        UUID seatId = activeSeatsByPlayer.remove(playerId);
        if (seatId != null) {
            Entity seat = Bukkit.getEntity(seatId);
            if (seat != null) {
                seat.remove();
            }
        }
    }
}
