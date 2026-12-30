package dev.mythicassets.paper.delivery;

import dev.mythicassets.paper.item.TextFormatter;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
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
 * loaded, etc.), enforces optional kick-on-decline/fail and pack-lock policies, and dispatches
 * versioned pack URLs from either the embedded HTTP server or an external host.
 */
public final class PackDeliveryManager implements Listener {

    public static final UUID PACK_UUID = UUID.nameUUIDFromBytes("mythicassets:pack".getBytes(StandardCharsets.UTF_8));
    public static final String DEFAULT_KICK_DECLINE_MSG = "&cBạn cần chấp nhận resource pack để tham gia server.";
    public static final String DEFAULT_KICK_FAIL_MSG = "&cKhông thể tải resource pack. Vui lòng thử kết nối lại.";

    private final HttpPackServer httpServer;
    private volatile String publicBaseUrl;
    private volatile boolean sendOnJoin;
    private volatile boolean required;
    private volatile String prompt;

    private volatile ExternalHostResolver externalHostResolver = new ExternalHostResolver(false, "");
    private volatile boolean kickOnDecline = false;
    private volatile String kickDeclineMessage = DEFAULT_KICK_DECLINE_MSG;
    private volatile boolean kickOnFail = false;
    private volatile String kickFailMessage = DEFAULT_KICK_FAIL_MSG;
    private volatile PackLockService packLockService = new PackLockService(false, 30L, true);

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
        this.publicBaseUrl = ExternalHostResolver.stripTrailingSlash(publicBaseUrl);
        this.sendOnJoin = sendOnJoin;
        this.required = required;
        this.prompt = prompt == null ? "MythicAssets resource pack" : prompt;
    }

    public void updateHardeningConfig(
        ExternalHostResolver externalHostResolver,
        boolean kickOnDecline,
        String kickDeclineMessage,
        boolean kickOnFail,
        String kickFailMessage,
        PackLockService packLockService
    ) {
        this.externalHostResolver = externalHostResolver == null
            ? new ExternalHostResolver(false, "") : externalHostResolver;
        this.kickOnDecline = kickOnDecline;
        this.kickDeclineMessage = (kickDeclineMessage == null || kickDeclineMessage.isBlank())
            ? DEFAULT_KICK_DECLINE_MSG : kickDeclineMessage;
        this.kickOnFail = kickOnFail;
        this.kickFailMessage = (kickFailMessage == null || kickFailMessage.isBlank())
            ? DEFAULT_KICK_FAIL_MSG : kickFailMessage;
        this.packLockService = packLockService == null
            ? new PackLockService(false, 30L, true) : packLockService;
    }

    public boolean isExternalHostActive() {
        return externalHostResolver.isActive();
    }

    public PackLockService getPackLockService() {
        return packLockService;
    }

    public String getDeliveryModeLabel() {
        if (externalHostResolver.isActive()) {
            return "external-host";
        }
        if (httpServer != null && httpServer.isRunning()) {
            return "embedded-http:" + httpServer.getPort();
        }
        return "off";
    }

    private final java.util.concurrent.atomic.AtomicLong publishGeneration = new java.util.concurrent.atomic.AtomicLong(0L);
    private volatile java.util.function.Predicate<String> reachabilityChecker =
        url -> HttpPackServer.checkUrlReachable(url, Duration.ofSeconds(3));
    private volatile java.util.function.Supplier<java.util.Collection<? extends Player>> onlinePlayersSupplier =
        Bukkit::getOnlinePlayers;

    public void setDeliverySeams(
        java.util.function.Predicate<String> reachabilityChecker,
        java.util.function.Supplier<java.util.Collection<? extends Player>> onlinePlayersSupplier
    ) {
        this.reachabilityChecker = reachabilityChecker == null
            ? url -> HttpPackServer.checkUrlReachable(url, Duration.ofSeconds(3))
            : reachabilityChecker;
        this.onlinePlayersSupplier = onlinePlayersSupplier == null ? Bukkit::getOnlinePlayers : onlinePlayersSupplier;
    }

    public String publishAndGetUrl(String buildId, String sha1Hex, byte[] zipBytes) {
        publishGeneration.incrementAndGet();
        return registerAndComputeUrl(buildId, sha1Hex, zipBytes);
    }

    private String registerAndComputeUrl(String buildId, String sha1Hex, byte[] zipBytes) {
        String path = "/packs/" + buildId + "/" + sha1Hex + ".zip";
        if (httpServer != null && zipBytes != null) {
            path = httpServer.registerPack(buildId, sha1Hex, zipBytes);
        }
        String embeddedBase = (publicBaseUrl != null && !publicBaseUrl.isBlank())
            ? publicBaseUrl
            : (httpServer != null ? "http://127.0.0.1:" + httpServer.getPort() : "");
        String url = externalHostResolver.resolveUrl(buildId, sha1Hex, embeddedBase, path);
        this.activeUrl = url;
        this.activeSha1Bytes = sha1Hex == null ? null : HexFormat.of().parseHex(sha1Hex);
        this.activeBuildId = buildId;
        return url;
    }

    /**
     * Reads ZIP bytes, registers in {@link HttpPackServer}, and runs the HEAD self-check off
     * the main thread. Broadcasts to players ONLY on {@code mainThreadExecutor} and discards
     * stale results if a newer build/rollback was triggered while I/O was in flight.
     */
    public void publishAndBroadcastAsync(
        String buildId,
        String sha1Hex,
        java.nio.file.Path zipPath,
        java.util.concurrent.Executor asyncExecutor,
        java.util.concurrent.Executor mainThreadExecutor,
        java.util.function.BooleanSupplier stillCurrent,
        java.util.function.Consumer<String> warningLogger
    ) {
        long gen = publishGeneration.incrementAndGet();
        boolean external = externalHostResolver.isActive();
        String baseSnapshot = this.publicBaseUrl;
        java.util.function.Consumer<String> warn = warningLogger == null ? msg -> {} : warningLogger;
        java.util.function.BooleanSupplier guard = () ->
            publishGeneration.get() == gen && (stillCurrent == null || stillCurrent.getAsBoolean());

        asyncExecutor.execute(() -> {
            if (!guard.getAsBoolean()) {
                return;
            }
            byte[] zipBytes = null;
            if (!external && httpServer != null && httpServer.isRunning() && zipPath != null) {
                try {
                    zipBytes = java.nio.file.Files.readAllBytes(zipPath);
                } catch (java.io.IOException ex) {
                    if (guard.getAsBoolean()) {
                        warn.accept("Failed to read pack ZIP for HTTP delivery (" + buildId + "): " + ex.getMessage());
                    }
                    return;
                }
            }
            if (!guard.getAsBoolean()) {
                return;
            }
            String path = "/packs/" + buildId + "/" + sha1Hex + ".zip";
            if (httpServer != null && zipBytes != null) {
                path = httpServer.registerPack(buildId, sha1Hex, zipBytes);
            }
            String embeddedBase = (baseSnapshot != null && !baseSnapshot.isBlank())
                ? baseSnapshot
                : (httpServer != null ? "http://127.0.0.1:" + httpServer.getPort() : "");
            String url = externalHostResolver.resolveUrl(buildId, sha1Hex, embeddedBase, path);
            byte[] sha1Bytes = sha1Hex == null ? null : HexFormat.of().parseHex(sha1Hex);
            this.activeUrl = url;
            this.activeSha1Bytes = sha1Bytes;
            this.activeBuildId = buildId;

            if (proxyManaged) {
                return;
            }
            if (!guard.getAsBoolean()) {
                return;
            }
            boolean reachable;
            if (external) {
                reachable = reachabilityChecker.test(url);
            } else if (httpServer != null && httpServer.isRunning()) {
                String localCheckUrl = url;
                if (baseSnapshot != null && !baseSnapshot.isBlank() && url.startsWith(baseSnapshot)) {
                    localCheckUrl = "http://127.0.0.1:" + httpServer.getPort() + url.substring(baseSnapshot.length());
                }
                reachable = reachabilityChecker.test(localCheckUrl);
            } else {
                reachable = false;
            }
            if (!guard.getAsBoolean()) {
                return;
            }
            if (!reachable) {
                warn.accept("Pack URL HEAD self-check failed for build " + buildId + "; skipping automatic player broadcast.");
                return;
            }
            mainThreadExecutor.execute(() -> {
                if (!guard.getAsBoolean() || proxyManaged) {
                    return;
                }
                statuses.clear();
                for (Player player : onlinePlayersSupplier.get()) {
                    pushTo(player, url, sha1Bytes);
                }
            });
        });
    }

    public boolean broadcastIfReachable() {
        if (proxyManaged) {
            return true;
        }
        String url = this.activeUrl;
        byte[] hash = this.activeSha1Bytes;
        boolean external = externalHostResolver.isActive();
        if (url == null || hash == null || (!external && (httpServer == null || !httpServer.isRunning()))) {
            return false;
        }
        boolean reachable;
        if (external) {
            reachable = reachabilityChecker.test(url);
        } else {
            String localCheckUrl = url;
            if (publicBaseUrl != null && !publicBaseUrl.isBlank() && url.startsWith(publicBaseUrl)) {
                localCheckUrl = "http://127.0.0.1:" + httpServer.getPort() + url.substring(publicBaseUrl.length());
            }
            reachable = reachabilityChecker.test(localCheckUrl);
        }
        if (!reachable) {
            return false;
        }
        statuses.clear();
        for (Player player : onlinePlayersSupplier.get()) {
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

    public void handlePackStatus(Player player, PlayerResourcePackStatusEvent.Status status) {
        if (player == null || status == null) {
            return;
        }
        UUID playerId = player.getUniqueId();
        recordStatus(playerId, status);
        switch (status) {
            case ACCEPTED, DOWNLOADED -> packLockService.lock(playerId);
            case SUCCESSFULLY_LOADED -> packLockService.unlock(playerId);
            case DECLINED -> {
                packLockService.unlock(playerId);
                if (kickOnDecline) {
                    player.kick(TextFormatter.format(kickDeclineMessage, null));
                }
            }
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> {
                packLockService.unlock(playerId);
                if (kickOnFail) {
                    player.kick(TextFormatter.format(kickFailMessage, null));
                }
            }
        }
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

    public java.util.Optional<PlayerResourcePackStatusEvent.Status> getPlayerStatus(UUID playerId) {
        return playerId == null ? java.util.Optional.empty() : java.util.Optional.ofNullable(statuses.get(playerId));
    }

    public boolean isPackUnavailableFor(UUID playerId) {
        return classifyStatus(playerId == null ? null : statuses.get(playerId)) != PackFailureCategory.NONE;
    }

    public enum PackFailureCategory {
        NONE,
        DECLINED,
        DOWNLOAD_FAILED,
        APPLY_FAILED
    }

    public static PackFailureCategory classifyStatus(PlayerResourcePackStatusEvent.Status status) {
        if (status == null) {
            return PackFailureCategory.NONE;
        }
        return switch (status) {
            case DECLINED -> PackFailureCategory.DECLINED;
            case FAILED_DOWNLOAD, INVALID_URL -> PackFailureCategory.DOWNLOAD_FAILED;
            case FAILED_RELOAD, DISCARDED -> PackFailureCategory.APPLY_FAILED;
            default -> PackFailureCategory.NONE;
        };
    }

    public static String sanitizeUrlForLog(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String sanitized = url;
        int schemeEnd = sanitized.indexOf("://");
        if (schemeEnd >= 0) {
            int authStart = schemeEnd + 3;
            int pathStart = sanitized.indexOf('/', authStart);
            int atIdx = sanitized.indexOf('@', authStart);
            if (atIdx >= authStart && (pathStart < 0 || atIdx < pathStart)) {
                sanitized = sanitized.substring(0, authStart) + "<redacted>@" + sanitized.substring(atIdx + 1);
            }
        }
        int fragIdx = sanitized.indexOf('#');
        if (fragIdx >= 0) {
            sanitized = sanitized.substring(0, fragIdx);
        }
        int queryIdx = sanitized.indexOf('?');
        if (queryIdx >= 0) {
            sanitized = sanitized.substring(0, queryIdx) + "?<redacted>";
        }
        return sanitized;
    }

    private volatile boolean proxyManaged = false;
    private volatile long proxyDedupSeconds = 0L;
    private record SentEntry(String buildId, long sentAtMs) {}
    private final Map<UUID, SentEntry> lastSent = new ConcurrentHashMap<>();

    public void updateProxyConfig(boolean proxyManaged, long proxyDedupSeconds) {
        this.proxyManaged = proxyManaged;
        this.proxyDedupSeconds = Math.max(0L, proxyDedupSeconds);
    }

    public boolean isProxyManaged() {
        return proxyManaged;
    }

    public long getProxyDedupSeconds() {
        return proxyDedupSeconds;
    }

    public void clearStatuses() {
        statuses.clear();
    }

    public void shutdown() {
        packLockService.clearAll();
        statuses.clear();
        lastSent.clear();
    }

    public String getActiveUrl() {
        return activeUrl;
    }

    public String getActiveBuildId() {
        return activeBuildId;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!sendOnJoin || proxyManaged) {
            return;
        }
        Player player = event.getPlayer();
        if (proxyDedupSeconds > 0L && activeBuildId != null) {
            SentEntry prev = lastSent.get(player.getUniqueId());
            long now = System.currentTimeMillis();
            if (prev != null && activeBuildId.equals(prev.buildId())
                && (now - prev.sentAtMs()) < proxyDedupSeconds * 1000L) {
                return;
            }
            lastSent.put(player.getUniqueId(), new SentEntry(activeBuildId, now));
        }
        pushTo(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (packLockService.shouldCancelMove(event.getPlayer().getUniqueId(), event.getFrom(), event.getTo())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        statuses.remove(playerId);
        packLockService.unlock(playerId);
        if (proxyDedupSeconds <= 0L) {
            lastSent.remove(playerId);
        }
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        if (PACK_UUID.equals(event.getID())) {
            handlePackStatus(event.getPlayer(), event.getStatus());
        }
    }
}
