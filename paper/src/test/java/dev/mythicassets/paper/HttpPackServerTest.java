package dev.mythicassets.paper;

import dev.mythicassets.paper.delivery.HttpPackServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpPackServerTest {

    @Test
    void servesVersionedZipOverHttpWithHeadSelfCheckAnd404() throws IOException, InterruptedException {
        HttpPackServer server = new HttpPackServer("127.0.0.1", 0);
        server.start();
        try {
            assertTrue(server.isRunning());
            byte[] payload = new byte[] {80, 75, 3, 4, 1, 2, 3, 4};
            String path = server.registerPack("b-1", "deadbeef", payload);
            String url = "http://127.0.0.1:" + server.getPort() + path;

            assertTrue(server.selfCheckReachable(url, Duration.ofSeconds(3)));
            assertFalse(server.selfCheckReachable("http://127.0.0.1:" + server.getPort() + "/packs/missing.zip", Duration.ofSeconds(3)));

            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<byte[]> get = client.send(
                HttpRequest.newBuilder().uri(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(200, get.statusCode());
            assertEquals("application/zip", get.headers().firstValue("Content-Type").orElse(""));
            assertArrayEquals(payload, get.body());

            HttpResponse<Void> notFound = client.send(
                HttpRequest.newBuilder().uri(URI.create("http://127.0.0.1:" + server.getPort() + "/packs/nope.zip")).GET().build(),
                HttpResponse.BodyHandlers.discarding()
            );
            assertEquals(404, notFound.statusCode());
        } finally {
            server.stop();
            assertFalse(server.isRunning());
        }
    }

    @Test
    void evictsOldestNonActivePacksWhenCacheLimitExceeded() throws IOException, InterruptedException {
        HttpPackServer server = new HttpPackServer("127.0.0.1", 0);
        server.setMaxCacheBytes(200);
        server.start();
        try {
            byte[] p1 = new byte[100];
            byte[] p2 = new byte[100];
            byte[] p3 = new byte[100];
            p1[0] = 1; p2[0] = 2; p3[0] = 3;

            String path1 = server.registerPack("b1", "aa", p1);
            String path2 = server.registerPack("b2", "bb", p2);
            assertEquals(200, server.getCachedBytes());
            assertEquals(2, server.getCachedPackCount());

            // Registering b3 (100 bytes) must evict oldest (b1), keeping b2 and active b3
            String path3 = server.registerPack("b3", "cc", p3);
            assertEquals(200, server.getCachedBytes());
            assertEquals(2, server.getCachedPackCount());
            assertEquals(path3, server.getActivePath());

            HttpClient client = HttpClient.newHttpClient();
            assertEquals(404, client.send(
                HttpRequest.newBuilder().uri(URI.create("http://127.0.0.1:" + server.getPort() + path1)).GET().build(),
                HttpResponse.BodyHandlers.discarding()
            ).statusCode());
            assertEquals(200, client.send(
                HttpRequest.newBuilder().uri(URI.create("http://127.0.0.1:" + server.getPort() + path2)).GET().build(),
                HttpResponse.BodyHandlers.discarding()
            ).statusCode());
            assertEquals(200, client.send(
                HttpRequest.newBuilder().uri(URI.create("http://127.0.0.1:" + server.getPort() + path3)).GET().build(),
                HttpResponse.BodyHandlers.discarding()
            ).statusCode());

            // Active pack larger than maxCacheBytes must remain pinned and downloadable
            byte[] huge = new byte[350];
            String hugePath = server.registerPack("b4", "dd", huge);
            assertEquals(1, server.getCachedPackCount());
            assertEquals(350, server.getCachedBytes());
            assertEquals(200, client.send(
                HttpRequest.newBuilder().uri(URI.create("http://127.0.0.1:" + server.getPort() + hugePath)).GET().build(),
                HttpResponse.BodyHandlers.discarding()
            ).statusCode());
        } finally {
            server.stop();
        }
    }
}
