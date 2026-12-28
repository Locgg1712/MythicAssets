package dev.mythicassets.paper.behavior;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.BehaviorSpec;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.PotionSpec;
import dev.mythicassets.paper.item.PaperItemFactory;
import dev.mythicassets.paper.item.TextFormatter;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Executes declarative item behaviors ({@code RIGHT_CLICK}, {@code LEFT_CLICK}, {@code EAT}, {@code HIT})
 * with per-player per-item cooldown tracking.
 */
public final class ItemBehaviorListener implements Listener {

    private final PaperItemFactory itemFactory;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final Map<String, Long> cooldowns = new ConcurrentHashMap<>();

    public ItemBehaviorListener(
        PaperItemFactory itemFactory,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.itemFactory = itemFactory;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        BehaviorSpec.Trigger trigger = switch (event.getAction()) {
            case RIGHT_CLICK_AIR, RIGHT_CLICK_BLOCK -> BehaviorSpec.Trigger.RIGHT_CLICK;
            case LEFT_CLICK_AIR, LEFT_CLICK_BLOCK -> BehaviorSpec.Trigger.LEFT_CLICK;
            default -> null;
        };
        if (trigger == null) {
            return;
        }
        ItemStack item = event.getItem();
        if (dispatch(event.getPlayer(), item, trigger)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onConsume(PlayerItemConsumeEvent event) {
        if (dispatch(event.getPlayer(), event.getItem(), BehaviorSpec.Trigger.EAT)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) {
            return;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        if (dispatch(player, item, BehaviorSpec.Trigger.HIT)) {
            event.setCancelled(true);
        }
    }

    public boolean tryAcquireCooldown(UUID playerId, AssetId itemId, BehaviorSpec.Trigger trigger, long cooldownMs, long nowMs) {
        if (cooldownMs <= 0L) {
            return true;
        }
        String key = playerId + "|" + itemId.asString() + "|" + trigger.name();
        Long expires = cooldowns.get(key);
        if (expires != null && expires > nowMs) {
            return false;
        }
        cooldowns.put(key, nowMs + cooldownMs);
        return true;
    }

    private boolean dispatch(Player player, ItemStack stack, BehaviorSpec.Trigger trigger) {
        Optional<AssetId> idOpt = itemFactory.identify(stack);
        if (idOpt.isEmpty()) {
            return false;
        }
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null) {
            return false;
        }
        ItemDefinition def = snapshot.findItem(idOpt.get());
        if (def == null || def.behaviors().isEmpty()) {
            return false;
        }
        boolean cancel = false;
        long now = System.currentTimeMillis();
        for (BehaviorSpec behavior : def.behaviors()) {
            if (behavior.trigger() != trigger) {
                continue;
            }
            if (!tryAcquireCooldown(player.getUniqueId(), def.id(), trigger, behavior.cooldownMs(), now)) {
                continue;
            }
            if (behavior.sound() != null && !behavior.sound().isBlank()) {
                player.playSound(player.getLocation(), behavior.sound(), SoundCategory.PLAYERS, 1.0f, 1.0f);
            }
            if (behavior.message() != null && !behavior.message().isBlank()) {
                player.sendMessage(TextFormatter.format(behavior.message(), emojiSupplier.get()));
            }
            if (behavior.command() != null && !behavior.command().isBlank()) {
                String cmd = behavior.command().replace("%player%", player.getName());
                if (cmd.startsWith("/")) {
                    cmd = cmd.substring(1);
                }
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            }
            for (PotionSpec pot : behavior.effects()) {
                NamespacedKey effKey = pot.effect().contains(":")
                    ? NamespacedKey.fromString(pot.effect().toLowerCase(Locale.ROOT))
                    : NamespacedKey.minecraft(pot.effect().toLowerCase(Locale.ROOT));
                if (effKey != null) {
                    PotionEffectType type = RegistryAccess.registryAccess().getRegistry(RegistryKey.MOB_EFFECT).get(effKey);
                    if (type != null) {
                        player.addPotionEffect(new PotionEffect(type, pot.durationTicks(), pot.amplifier(), pot.ambient(), pot.particles()));
                    }
                }
            }
            if (behavior.consumeItem() && stack != null && stack.getAmount() > 0) {
                stack.setAmount(stack.getAmount() - 1);
            }
            if (behavior.cancelEvent()) {
                cancel = true;
            }
        }
        return cancel;
    }
}
