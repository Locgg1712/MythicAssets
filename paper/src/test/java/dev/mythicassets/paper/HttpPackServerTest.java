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
}
