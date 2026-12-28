package dev.mythicassets.paper.hud;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.HudDefinition;
import dev.mythicassets.paper.item.TextFormatter;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Renders ActionBar and BossBar custom HUDs with emoji glyphs and player placeholders.
 */
public final class HudManager {

    private final Plugin plugin;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final Map<UUID, Set<String>> hiddenHuds = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> shownHuds = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, BossBar>> bossBars = new ConcurrentHashMap<>();
    private BukkitTask task;
    private long tickCounter = 0L;

    public HudManager(
        Plugin plugin,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.plugin = plugin;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
    }

    public void start() {
        stop();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 10L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Map.Entry<UUID, Map<String, BossBar>> entry : bossBars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                for (BossBar bar : entry.getValue().values()) {
                    player.hideBossBar(bar);
                }
            }
        }
        bossBars.clear();
    }

    public void showHud(Player player, String hudId) {
        hiddenHuds.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet()).remove(hudId);
        shownHuds.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet()).add(hudId);
    }

    public void hideHud(Player player, String hudId) {
        shownHuds.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet()).remove(hudId);
        hiddenHuds.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet()).add(hudId);
        Map<String, BossBar> playerBars = bossBars.get(player.getUniqueId());
        if (playerBars != null) {
            BossBar bar = playerBars.remove(hudId);
            if (bar != null) {
                player.hideBossBar(bar);
            }
        }
    }

    private void tick() {
        tickCounter += 10L;
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.huds().isEmpty()) {
            return;
        }
        String buildId = snapshot.manifest() == null ? "none" : snapshot.manifest().buildId();
        EmojiReplacer emoji = emojiSupplier.get();

        for (Player player : Bukkit.getOnlinePlayers()) {
            for (HudDefinition hud : snapshot.huds().values()) {
                String id = hud.id().asString();
                if (!isEnabledFor(player.getUniqueId(), hud)) {
                    continue;
                }
                if (tickCounter % Math.max(10, hud.updateTicks()) != 0) {
                    continue;
                }
                String rendered = applyPlaceholders(hud.template(), player, buildId);
                Component comp = TextFormatter.format(rendered, emoji);
                if (hud.type() == HudDefinition.HudType.ACTIONBAR) {
                    player.sendActionBar(comp);
                } else {
                    BossBar bar = bossBars
                        .computeIfAbsent(player.getUniqueId(), k -> new HashMap<>())
                        .computeIfAbsent(id, k -> {
                            BossBar created = BossBar.bossBar(comp, 1.0f, parseColor(hud.bossBarColor()), parseOverlay(hud.bossBarOverlay()));
                            player.showBossBar(created);
                            return created;
                        });
                    bar.name(comp);
                }
            }
        }
    }

    private boolean isEnabledFor(UUID playerId, HudDefinition hud) {
        String id = hud.id().asString();
        Set<String> hidden = hiddenHuds.get(playerId);
        if (hidden != null && hidden.contains(id)) {
            return false;
        }
        Set<String> shown = shownHuds.get(playerId);
        if (shown != null && shown.contains(id)) {
            return true;
        }
        return hud.enabledByDefault();
    }

    private static String applyPlaceholders(String template, Player player, String buildId) {
        AttributeInstance maxHpAttr = player.getAttribute(Attribute.MAX_HEALTH);
        double maxHp = maxHpAttr == null ? 20.0 : maxHpAttr.getValue();
        return template
            .replace("{hp}", String.valueOf((int) Math.ceil(player.getHealth())))
            .replace("{max_hp}", String.valueOf((int) Math.ceil(maxHp)))
            .replace("{food}", String.valueOf(player.getFoodLevel()))
            .replace("{level}", String.valueOf(player.getLevel()))
            .replace("{build}", buildId);
    }

    private static BossBar.Color parseColor(String name) {
        try {
            return BossBar.Color.valueOf(name);
        } catch (IllegalArgumentException ex) {
            return BossBar.Color.WHITE;
        }
    }

    private static BossBar.Overlay parseOverlay(String name) {
        try {
            return BossBar.Overlay.valueOf(name);
        } catch (IllegalArgumentException ex) {
            return BossBar.Overlay.PROGRESS;
        }
    }
}
