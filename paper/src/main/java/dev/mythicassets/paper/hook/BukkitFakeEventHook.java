package dev.mythicassets.paper.hook;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Fallback protection hook that dispatches synthetic Bukkit events so third-party
 * claim plugins without a dedicated hook (e.g. Lands, PlotSquared, Residence) can
 * cancel custom block and furniture actions. Guarded by a thread-local flag to
 * prevent infinite recursion inside MythicAssets' own listeners.
 */
public final class BukkitFakeEventHook implements ProtectionHook {

    private static final ThreadLocal<Boolean> DISPATCHING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final Consumer<Event> eventDispatcher;

    public BukkitFakeEventHook() {
        this(event -> {
            if (Bukkit.getServer() != null) {
                Bukkit.getPluginManager().callEvent(event);
            }
        });
    }

    public BukkitFakeEventHook(Consumer<Event> eventDispatcher) {
        this.eventDispatcher = Objects.requireNonNull(eventDispatcher, "eventDispatcher");
    }

    public static boolean isDispatchingFakeEvent() {
        return Boolean.TRUE.equals(DISPATCHING.get());
    }

    @Override
    public String name() {
        return "BukkitFakeEvent";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public boolean canPlace(Player player, Location location) {
        if (player == null || location == null) {
            return true;
        }
        Block target = location.getBlock();
        if (target == null) {
            return true;
        }
        BlockState replacedState = target.getState();
        ItemStack hand = player.getInventory() == null ? null : player.getInventory().getItemInMainHand();
        ItemStack safeHand = hand != null ? hand : new ItemStack(Material.AIR);
        BlockPlaceEvent event = new BlockPlaceEvent(
            target, replacedState, target, safeHand, player, true, EquipmentSlot.HAND
        );
        dispatch(event);
        return !event.isCancelled() && event.canBuild();
    }

    @Override
    public boolean canBreak(Player player, Location location) {
        if (player == null || location == null) {
            return true;
        }
        Block target = location.getBlock();
        if (target == null) {
            return true;
        }
        BlockBreakEvent event = new BlockBreakEvent(target, player);
        dispatch(event);
        return !event.isCancelled();
    }

    @Override
    public boolean canInteract(Player player, Location location) {
        if (player == null || location == null) {
            return true;
        }
        Block target = location.getBlock();
        if (target == null) {
            return true;
        }
        ItemStack hand = player.getInventory() == null ? null : player.getInventory().getItemInMainHand();
        PlayerInteractEvent event = new PlayerInteractEvent(
            player, Action.RIGHT_CLICK_BLOCK, hand, target, BlockFace.UP, EquipmentSlot.HAND
        );
        dispatch(event);
        return event.useInteractedBlock() != Event.Result.DENY;
    }

    private void dispatch(Event event) {
        Boolean previous = DISPATCHING.get();
        DISPATCHING.set(Boolean.TRUE);
        try {
            eventDispatcher.accept(event);
        } finally {
            DISPATCHING.set(Boolean.TRUE.equals(previous) ? Boolean.TRUE : Boolean.FALSE);
        }
    }
}
