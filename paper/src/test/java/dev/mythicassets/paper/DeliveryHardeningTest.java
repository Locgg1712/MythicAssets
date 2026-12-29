package dev.mythicassets.paper;

import dev.mythicassets.paper.delivery.ExternalHostResolver;
import dev.mythicassets.paper.delivery.HttpPackServer;
import dev.mythicassets.paper.delivery.PackDeliveryManager;
import dev.mythicassets.paper.delivery.PackLockService;
import dev.mythicassets.paper.delivery.RateLimiter;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeliveryHardeningTest {

    @Test
    void rateLimiterBlocksEleventhRequestAndRefillsAfterOneSecond() {
        AtomicLong nowNanos = new AtomicLong(1_000_000_000L);
        RateLimiter limiter = new RateLimiter(true, 10, nowNanos::get);

        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.tryAcquire("127.0.0.1"), "Request " + (i + 1) + " should pass");
        }
        assertFalse(limiter.tryAcquire("127.0.0.1"), "11th request within 1s must be blocked");
        assertEquals(1L, limiter.blockedCount());

        // Different IP has its own independent bucket
        assertTrue(limiter.tryAcquire("10.0.0.2"));

        // Advancing 1 second refills tokens
        nowNanos.addAndGet(1_000_000_000L);
        assertTrue(limiter.tryAcquire("127.0.0.1"));
    }

    @Test
    void httpPackServerReturns429WhenRateLimitExceeded() throws IOException, InterruptedException {
        AtomicLong nowNanos = new AtomicLong(1_000_000_000L);
        RateLimiter limiter = new RateLimiter(true, 10, nowNanos::get);
        HttpPackServer server = new HttpPackServer("127.0.0.1", 0, limiter);
        server.start();
        try {
            byte[] payload = new byte[] {80, 75, 3, 4};
            String path = server.registerPack("b-rl", "abcd", payload);
            URI uri = URI.create("http://127.0.0.1:" + server.getPort() + path);
            HttpClient client = HttpClient.newHttpClient();

            int okCount = 0;
            int tooManyCount = 0;
            String retryAfter = "";
            for (int i = 0; i < 11; i++) {
                HttpResponse<byte[]> resp = client.send(
                    HttpRequest.newBuilder().uri(uri).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()
                );
                if (resp.statusCode() == 200) {
                    okCount++;
                } else if (resp.statusCode() == 429) {
                    tooManyCount++;
                    retryAfter = resp.headers().firstValue("Retry-After").orElse("");
                }
            }
            assertEquals(10, okCount);
            assertEquals(1, tooManyCount);
            assertEquals("1", retryAfter);
            assertEquals(1L, limiter.blockedCount());
        } finally {
            server.stop();
        }
    }

    @Test
    void externalHostResolverOverridesEmbeddedUrl() {
        String path = "/packs/b-1/deadbeef.zip";
        String embedded = "http://127.0.0.1:8085";

        ExternalHostResolver disabled = new ExternalHostResolver(false, "https://cdn.example.com/pack.zip");
        assertFalse(disabled.isActive());
        assertEquals("http://127.0.0.1:8085/packs/b-1/deadbeef.zip", disabled.resolveUrl("b-1", "deadbeef", embedded, path));

        ExternalHostResolver directZip = new ExternalHostResolver(true, "https://cdn.example.com/my-pack.zip");
        assertTrue(directZip.isActive());
        assertEquals("https://cdn.example.com/my-pack.zip", directZip.resolveUrl("b-1", "deadbeef", embedded, path));

        ExternalHostResolver baseUrl = new ExternalHostResolver(true, "https://cdn.example.com/assets/");
        assertEquals("https://cdn.example.com/assets/packs/b-1/deadbeef.zip", baseUrl.resolveUrl("b-1", "deadbeef", embedded, path));

        ExternalHostResolver template = new ExternalHostResolver(true, "https://cdn.example.com/{build}/{sha1}.zip");
        assertEquals("https://cdn.example.com/b-1/deadbeef.zip", template.resolveUrl("b-1", "deadbeef", embedded, path));

        PackDeliveryManager mgr = new PackDeliveryManager(null, embedded, true, false, "prompt");
        mgr.updateHardeningConfig(template, false, "", false, "", new PackLockService(false, 30, true));
        assertEquals("external-host", mgr.getDeliveryModeLabel());
        assertEquals("https://cdn.example.com/b-42/cafebabe.zip", mgr.publishAndGetUrl("b-42", "cafebabe", null));
    }

    @Test
    void packStatusHandlesDeclinedFailedAndLoadedWithKickAndLock() {
        AtomicLong clock = new AtomicLong(10_000L);
        PackLockService lock = new PackLockService(true, 30L, true, clock::get);
        PackDeliveryManager mgr = new PackDeliveryManager(null, "", true, false, "test");
        mgr.updateHardeningConfig(new ExternalHostResolver(false, ""), true, "&cDeclined!", true, "&cFailed!", lock);

        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);

        // ACCEPTED locks player, hides HUD, cancels positional move, allows head rotation
        mgr.handlePackStatus(player, Status.ACCEPTED);
        assertTrue(lock.isLocked(id));
        assertTrue(lock.shouldHideHud(id));

        Location origin = new Location(null, 0.0, 64.0, 0.0, 0f, 0f);
        Location rotated = new Location(null, 0.0, 64.0, 0.0, 90f, 15f);
        Location moved = new Location(null, 1.0, 64.0, 0.0, 0f, 0f);

        PlayerMoveEvent rotateEvent = new PlayerMoveEvent(player, origin, rotated);
        mgr.onMove(rotateEvent);
        assertFalse(rotateEvent.isCancelled(), "Look-only rotation must remain allowed while pack-locked");

        PlayerMoveEvent moveEvent = new PlayerMoveEvent(player, origin, moved);
        mgr.onMove(moveEvent);
        assertTrue(moveEvent.isCancelled(), "Positional movement must be cancelled while pack-locked");

        // SUCCESSFULLY_LOADED unlocks without kicking
        mgr.handlePackStatus(player, Status.SUCCESSFULLY_LOADED);
        assertFalse(lock.isLocked(id));
        assertFalse(lock.shouldHideHud(id));
        verify(player, never()).kick(any(Component.class));

        // DECLINED unlocks and kicks when kickOnDecline=true
        mgr.handlePackStatus(player, Status.ACCEPTED);
        mgr.handlePackStatus(player, Status.DECLINED);
        assertFalse(lock.isLocked(id));
        verify(player, times(1)).kick(any(Component.class));

        // FAILED_DOWNLOAD unlocks and kicks when kickOnFail=true
        mgr.handlePackStatus(player, Status.DOWNLOADED);
        assertTrue(lock.isLocked(id));
        mgr.handlePackStatus(player, Status.FAILED_DOWNLOAD);
        assertFalse(lock.isLocked(id));
        verify(player, times(2)).kick(any(Component.class));

        // Disable kick flags -> no additional kicks
        mgr.updateHardeningConfig(new ExternalHostResolver(false, ""), false, "", false, "", lock);
        mgr.handlePackStatus(player, Status.DECLINED);
        mgr.handlePackStatus(player, Status.FAILED_DOWNLOAD);
        verify(player, times(2)).kick(any(Component.class));
    }

    @Test
    void packLockAutoExpiresOnTimeoutAndCleansUpOnQuit() {
        AtomicLong clock = new AtomicLong(1_000L);
        PackLockService lock = new PackLockService(true, 30L, true, clock::get);
        PackDeliveryManager mgr = new PackDeliveryManager(null, "", true, false, "test");
        mgr.updateHardeningConfig(new ExternalHostResolver(false, ""), false, "", false, "", lock);

        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();

        lock.lock(p1);
        assertTrue(lock.isLocked(p1));
        clock.addAndGet(29_999L);
        assertTrue(lock.isLocked(p1));
        clock.addAndGet(1L);
        assertFalse(lock.isLocked(p1), "Pack lock must expire after configured timeout");

        lock.lock(p2);
        assertTrue(lock.isLocked(p2));
        PlayerQuitEvent quit = mock(PlayerQuitEvent.class);
        Player quittingPlayer = mock(Player.class);
        when(quittingPlayer.getUniqueId()).thenReturn(p2);
        when(quit.getPlayer()).thenReturn(quittingPlayer);
        mgr.onQuit(quit);
        assertFalse(lock.isLocked(p2), "Player quit must release pack lock immediately");
    }

    @Test
    void asyncPublishRunsOffMainThreadAndDiscardsStaleBuild() throws Exception {
        HttpPackServer server = new HttpPackServer("127.0.0.1", 0);
        server.start();
        try {
            java.nio.file.Path tmpZip1 = java.nio.file.Files.createTempFile("ma-b1-", ".zip");
            java.nio.file.Path tmpZip2 = java.nio.file.Files.createTempFile("ma-b2-", ".zip");
            java.nio.file.Files.write(tmpZip1, new byte[] {80, 75, 3, 4, 1});
            java.nio.file.Files.write(tmpZip2, new byte[] {80, 75, 3, 4, 2});

            Player player = mock(Player.class);
            java.util.concurrent.atomic.AtomicBoolean mainThreadExecuted = new java.util.concurrent.atomic.AtomicBoolean(false);
            java.util.List<String> sentUrls = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
            org.mockito.Mockito.doAnswer(inv -> {
                sentUrls.add(inv.getArgument(1));
                return null;
            }).when(player).setResourcePack(any(UUID.class), any(String.class), any(byte[].class), any(Component.class), any(Boolean.class));

            java.util.concurrent.CountDownLatch b1InHead = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch releaseB1Head = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.atomic.AtomicReference<String> currentBuild = new java.util.concurrent.atomic.AtomicReference<>("b1");

            PackDeliveryManager mgr = new PackDeliveryManager(server, "", true, false, "Pack");
            mgr.setDeliverySeams(
                url -> {
                    if (url.contains("/b1/")) {
                        b1InHead.countDown();
                        try {
                            releaseB1Head.await(3, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (InterruptedException ignored) {
                        }
                    }
                    return true;
                },
                () -> java.util.List.of(player)
            );

            java.util.concurrent.ExecutorService asyncPool = java.util.concurrent.Executors.newCachedThreadPool();
            java.util.concurrent.Executor mainExec = task -> {
                mainThreadExecuted.set(true);
                task.run();
            };

            String sha1 = "0123456789abcdef0123456789abcdef01234567";
            String sha2 = "fedcba9876543210fedcba9876543210fedcba98";

            // Start slow b1 publish
            mgr.publishAndBroadcastAsync("b1", sha1, tmpZip1, asyncPool, mainExec, () -> "b1".equals(currentBuild.get()), msg -> {});
            assertTrue(b1InHead.await(3, java.util.concurrent.TimeUnit.SECONDS));

            // While b1 HEAD is still blocked, rollback/apply switches to b2
            currentBuild.set("b2");
            mgr.publishAndBroadcastAsync("b2", sha2, tmpZip2, asyncPool, mainExec, () -> "b2".equals(currentBuild.get()), msg -> {});
            // Wait briefly for b2 broadcast
            long deadline = System.currentTimeMillis() + 3000;
            while (sentUrls.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }

            // Now release slow b1 HEAD — stale b1 MUST be discarded and never broadcast
            releaseB1Head.countDown();
            asyncPool.shutdown();
            assertTrue(asyncPool.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS));

            assertTrue(mainThreadExecuted.get());
            assertEquals(1, sentUrls.size());
            assertTrue(sentUrls.getFirst().contains("/b2/"), "Expected only b2 URL, got: " + sentUrls);

            java.nio.file.Files.deleteIfExists(tmpZip1);
            java.nio.file.Files.deleteIfExists(tmpZip2);
        } finally {
            server.stop();
        }
    }
}
