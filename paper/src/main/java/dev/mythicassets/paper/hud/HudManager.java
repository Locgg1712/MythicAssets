package dev.mythicassets.paper.hud;

import dev.mythicassets.core.emoji.EmojiReplacer;
import dev.mythicassets.core.emoji.HudBarRenderer;
import dev.mythicassets.core.model.AssetRegistrySnapshot;
import dev.mythicassets.core.model.HudDefinition;
import dev.mythicassets.paper.item.TextFormatter;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Renders ActionBar and BossBar custom HUDs with emoji glyphs, SpaceFont shifts,
 * segmented icon bars, rich player placeholders, and optional reflection-only
 * PlaceholderAPI integration. Cleans up per-player state on quit and stale bars on reload.
 */
public final class HudManager implements Listener {

    public enum HudChannelPriority {
        BOSS_BAR(3),
        ACTIONBAR_COOLDOWN(2),
        PET_NOTIFICATION(1);

        private final int weight;

        HudChannelPriority(int weight) {
            this.weight = weight;
        }

        public int weight() {
            return weight;
        }

        public boolean preempts(HudChannelPriority other) {
            return other == null || this.weight >= other.weight;
        }
    }

    private static final long TICK_STEP = 5L;
    private static final java.util.regex.Pattern UNRESOLVED_PLACEHOLDER = java.util.regex.Pattern.compile("\\{[a-zA-Z0-9_.:-]+\\}");

    private final Plugin plugin;
    private final Supplier<AssetRegistrySnapshot> snapshotSupplier;
    private final Supplier<EmojiReplacer> emojiSupplier;
    private final Map<UUID, Set<String>> hiddenHuds = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> shownHuds = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, BossBar>> bossBars = new ConcurrentHashMap<>();
    private final Map<String, Long> lastSentTick = new ConcurrentHashMap<>();
    private final Map<String, String> lastRenderedText = new ConcurrentHashMap<>();
    private volatile Predicate<UUID> hudSuppressedCheck = id -> false;
    private volatile Predicate<UUID> packDeclinedCheck = id -> false;
    private volatile dev.mythicassets.core.stats.PlayerStatsStore statsStore;
    private BukkitTask task;
    private long tickCounter = 0L;

    private volatile boolean papiChecked = false;
    private volatile Method papiSetPlaceholdersMethod = null;

    public HudManager(
        Plugin plugin,
        Supplier<AssetRegistrySnapshot> snapshotSupplier,
        Supplier<EmojiReplacer> emojiSupplier
    ) {
        this.plugin = plugin;
        this.snapshotSupplier = snapshotSupplier;
        this.emojiSupplier = emojiSupplier;
    }

    public void setStatsStore(dev.mythicassets.core.stats.PlayerStatsStore statsStore) {
        this.statsStore = statsStore;
    }

    public void setHudSuppressedCheck(Predicate<UUID> check) {
        this.hudSuppressedCheck = check == null ? id -> false : check;
    }

    public void setPackDeclinedCheck(Predicate<UUID> check) {
        this.packDeclinedCheck = check == null ? id -> false : check;
    }

    public boolean shouldRenderUpdate(UUID playerId, String hudId, String renderedText) {
        if (playerId == null || hudId == null) {
            return false;
        }
        String key = playerId + "|" + hudId;
        String safe = renderedText == null ? "" : renderedText;
        String prev = lastRenderedText.put(key, safe);
        return !safe.equals(prev);
    }

    public String formatWithPackFallback(UUID playerId, String richText, String plainFallback) {
        if (playerId != null && packDeclinedCheck.test(playerId)) {
            return plainFallback != null ? plainFallback : stripEmojiShortcodes(richText);
        }
        return richText == null ? "" : richText;
    }

    public static java.util.List<String> findUnresolvedPlaceholders(String text) {
        if (text == null || text.isBlank()) {
            return java.util.List.of();
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        java.util.regex.Matcher m = UNRESOLVED_PLACEHOLDER.matcher(text);
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    private static String stripEmojiShortcodes(String input) {
        return input == null ? "" : input.replaceAll(":[a-zA-Z0-9_.-]+:", "").replaceAll("\\s{2,}", " ").trim();
    }

    public void hideAllBossBars(Player player) {
        if (player == null) {
            return;
        }
        Map<String, BossBar> playerBars = bossBars.remove(player.getUniqueId());
        if (playerBars != null) {
            for (BossBar bar : playerBars.values()) {
                player.hideBossBar(bar);
            }
        }
    }

    public void start() {
        stop();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, TICK_STEP);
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
        lastSentTick.clear();
        lastRenderedText.clear();
    }

    public void showHud(Player player, String hudId) {
        hiddenHuds.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet()).remove(hudId);
        shownHuds.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet()).add(hudId);
    }

    public void hideHud(Player player, String hudId) {
        shownHuds.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet()).remove(hudId);
        hiddenHuds.computeIfAbsent(player.getUniqueId(), k -> ConcurrentHashMap.newKeySet()).add(hudId);
        String tk = tickKey(player.getUniqueId(), hudId);
        lastSentTick.remove(tk);
        lastRenderedText.remove(tk);
        Map<String, BossBar> playerBars = bossBars.get(player.getUniqueId());
        if (playerBars != null) {
            BossBar bar = playerBars.remove(hudId);
            if (bar != null) {
                player.hideBossBar(bar);
            }
        }
    }

    public void onRegistryReload(AssetRegistrySnapshot snapshot) {
        Map<String, HudDefinition> active = snapshot == null ? Map.of() : snapshot.huds();
        for (Map.Entry<UUID, Map<String, BossBar>> entry : bossBars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Iterator<Map.Entry<String, BossBar>> it = entry.getValue().entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, BossBar> barEntry = it.next();
                HudDefinition def = active.get(barEntry.getKey());
                if (def == null || def.type() != HudDefinition.HudType.BOSSBAR) {
                    if (player != null) {
                        player.hideBossBar(barEntry.getValue());
                    }
                    it.remove();
                    String tk = tickKey(entry.getKey(), barEntry.getKey());
                    lastSentTick.remove(tk);
                    lastRenderedText.remove(tk);
                }
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        hiddenHuds.remove(playerId);
        shownHuds.remove(playerId);
        hideAllBossBars(event.getPlayer());
        String prefix = playerId + "|";
        lastSentTick.keySet().removeIf(k -> k.startsWith(prefix));
        lastRenderedText.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public static boolean shouldRenderTick(long currentTick, Long lastTick, int updateTicks) {
        return lastTick == null || (currentTick - lastTick) >= Math.max(1, updateTicks);
    }

    private void tick() {
        tickCounter += TICK_STEP;
        AssetRegistrySnapshot snapshot = snapshotSupplier.get();
        if (snapshot == null || snapshot.huds().isEmpty()) {
            return;
        }
        String buildId = snapshot.manifest() == null ? "none" : snapshot.manifest().buildId();
        EmojiReplacer emoji = emojiSupplier.get();

        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID playerId = player.getUniqueId();
            if (hudSuppressedCheck.test(playerId)) {
                hideAllBossBars(player);
                continue;
            }
            for (HudDefinition hud : snapshot.huds().values()) {
                String id = hud.id().asString();
                if (!isEnabledFor(playerId, hud)) {
                    continue;
                }
                String tk = tickKey(playerId, id);
                if (!shouldRenderTick(tickCounter, lastSentTick.get(tk), hud.updateTicks())) {
                    continue;
                }
                lastSentTick.put(tk, tickCounter);
                String rendered = applyPlaceholders(hud.template(), player, buildId);
                Component comp = TextFormatter.format(rendered, emoji);
                if (hud.type() == HudDefinition.HudType.ACTIONBAR) {
                    player.sendActionBar(comp);
                } else {
                    BossBar bar = bossBars
                        .computeIfAbsent(playerId, k -> new HashMap<>())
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

    private String applyPlaceholders(String template, Player player, String buildId) {
        AttributeInstance maxHpAttr = player.getAttribute(Attribute.MAX_HEALTH);
        double maxHp = maxHpAttr == null ? 20.0 : maxHpAttr.getValue();
        double hp = player.getHealth();
        int food = player.getFoodLevel();
        int level = player.getLevel();
        float exp = player.getExp();
        Location loc = player.getLocation();

        String result = HudBarRenderer.renderBars(template, hp, maxHp, food, level, exp);
        result = result
            .replace("{player}", player.getName())
            .replace("{world}", loc.getWorld() == null ? "unknown" : loc.getWorld().getName())
            .replace("{x}", String.valueOf(loc.getBlockX()))
            .replace("{y}", String.valueOf(loc.getBlockY()))
            .replace("{z}", String.valueOf(loc.getBlockZ()))
            .replace("{ping}", String.valueOf(player.getPing()))
            .replace("{exp}", String.valueOf(Math.round(exp * 100f)))
            .replace("{hp}", String.valueOf((int) Math.ceil(hp)))
            .replace("{max_hp}", String.valueOf((int) Math.ceil(maxHp)))
            .replace("{food}", String.valueOf(food))
            .replace("{level}", String.valueOf(level))
            .replace("{build}", buildId);

        result = resolveStatPlaceholders(player, result);
        return applyPlaceholderApiIfAvailable(player, result);
    }

    public String resolveStatPlaceholders(Player player, String input) {
        if (input == null || statsStore == null || !input.contains("{stat:")) {
            return input;
        }
        StringBuilder out = new StringBuilder(input.length());
        int pos = 0;
        while (pos < input.length()) {
            int start = input.indexOf("{stat:", pos);
            if (start < 0) {
                out.append(input, pos, input.length());
                break;
            }
            int end = input.indexOf('}', start + 6);
            if (end < 0) {
                out.append(input, pos, input.length());
                break;
            }
            out.append(input, pos, start);
            String key = input.substring(start + 6, end).trim();
            try {
                double value = statsStore.getStat(player.getUniqueId(), key);
                out.append(dev.mythicassets.core.stats.PlayerStatsStore.formatStatValue(value));
            } catch (IllegalArgumentException ignored) {
                out.append("0");
            }
            pos = end + 1;
        }
        return out.toString();
    }

    private String applyPlaceholderApiIfAvailable(Player player, String input) {
        if (input == null || input.indexOf('%') < 0) {
            return input;
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return input;
        }
        if (!papiChecked) {
            papiChecked = true;
            try {
                Class<?> papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
                papiSetPlaceholdersMethod = papi.getMethod("setPlaceholders", Player.class, String.class);
            } catch (Throwable ignored) {
                papiSetPlaceholdersMethod = null;
            }
        }
        Method method = papiSetPlaceholdersMethod;
        if (method == null) {
            return input;
        }
        try {
            Object out = method.invoke(null, player, input);
            return out instanceof String s ? s : input;
        } catch (Throwable ignored) {
            return input;
        }
    }

    private static String tickKey(UUID playerId, String hudId) {
        return playerId + "|" + hudId;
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
