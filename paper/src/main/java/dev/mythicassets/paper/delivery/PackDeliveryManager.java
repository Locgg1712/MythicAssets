package dev.mythicassets.paper.delivery;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks per-player client resource pack status separately (accepted, declined, failed download,
 * loaded, etc.) and dispatches versioned pack URLs after HEAD self-check.
 */
public final class PackDeliveryManager implements Listener {

    public static final UUID PACK_UUID = UUID.nameUUIDFromBytes("mythicassets:pack".getBytes(StandardCharsets.UTF_8));

    private final HttpPackServer httpServer;
    private volatile String publicBaseUrl;
    private volatile boolean sendOnJoin;
    private volatile boolean required;
    private volatile String prompt;

    private final Map<UUID, PlayerResourcePackStatusEvent.Status> statuses = new ConcurrentHashMap<>();
    private volatile String activeUrl;
    private volatile byte[] activeSha1Bytes;
    private volatile String activeBuildId;

    public PackDeliveryManager(
        HttpPackServer httpServer,
        String publicBaseUrl,
        boolean sendOnJoin,
        boolean required,
        String prompt
    ) {
        this.httpServer = httpServer;
        updateConfig(publicBaseUrl, sendOnJoin, required, prompt);
    }

    public void updateConfig(String publicBaseUrl, boolean sendOnJoin, boolean required, String prompt) {
        this.publicBaseUrl = stripTrailingSlash(publicBaseUrl);
        this.sendOnJoin = sendOnJoin;
        this.required = required;
        this.prompt = prompt == null ? "MythicAssets resource pack" : prompt;
    }

    public String publishAndGetUrl(String buildId, String sha1Hex, byte[] zipBytes) {
        String path = httpServer.registerPack(buildId, sha1Hex, zipBytes);
        String base = publicBaseUrl != null && !publicBaseUrl.isBlank()
            ? publicBaseUrl
            : "http://127.0.0.1:" + httpServer.getPort();
        String url = base + path;
        this.activeUrl = url;
        this.activeSha1Bytes = HexFormat.of().parseHex(sha1Hex);
        this.activeBuildId = buildId;
        return url;
    }

    public boolean broadcastIfReachable() {
        String url = this.activeUrl;
        byte[] hash = this.activeSha1Bytes;
        if (url == null || hash == null || !httpServer.isRunning()) {
            return false;
        }
        String localCheckUrl = url;
        if (publicBaseUrl != null && !publicBaseUrl.isBlank() && url.startsWith(publicBaseUrl)) {
            localCheckUrl = "http://127.0.0.1:" + httpServer.getPort() + url.substring(publicBaseUrl.length());
        }
        if (!httpServer.selfCheckReachable(localCheckUrl, Duration.ofSeconds(3))) {
            return false;
        }
        statuses.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            pushTo(player, url, hash);
        }
        return true;
    }

    public void pushTo(Player player) {
        String url = this.activeUrl;
        byte[] hash = this.activeSha1Bytes;
        if (url != null && hash != null) {
            pushTo(player, url, hash);
        }
    }

    private void pushTo(Player player, String url, byte[] hash) {
        player.setResourcePack(PACK_UUID, url, hash, Component.text(prompt), required);
    }

    public void recordStatus(UUID playerId, PlayerResourcePackStatusEvent.Status status) {
        if (playerId != null && status != null) {
            statuses.put(playerId, status);
        }
    }

    public Map<PlayerResourcePackStatusEvent.Status, Integer> getStatusCounts() {
        Map<PlayerResourcePackStatusEvent.Status, Integer> counts = new EnumMap<>(PlayerResourcePackStatusEvent.Status.class);
        for (PlayerResourcePackStatusEvent.Status s : statuses.values()) {
            counts.merge(s, 1, Integer::sum);
        }
        return counts;
    }

    public void clearStatuses() {
        statuses.clear();
    }

    public String getActiveUrl() {
        return activeUrl;
    }

    public String getActiveBuildId() {
        return activeBuildId;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (sendOnJoin) {
            pushTo(event.getPlayer());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        statuses.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        if (PACK_UUID.equals(event.getID())) {
            recordStatus(event.getPlayer().getUniqueId(), event.getStatus());
        }
    }

    private static String stripTrailingSlash(String s) {
        if (s == null) {
            return null;
        }
        String r = s.trim();
        while (r.endsWith("/")) {
            r = r.substring(0, r.length() - 1);
        }
        return r;
    }
}
