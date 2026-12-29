package dev.mythicassets.paper.delivery;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Embedded JDK {@link HttpServer} serving versioned resource pack ZIPs at
 * {@code /packs/<buildId>/<sha1>.zip} with immutable caching and HEAD self-check support.
 */
public final class HttpPackServer {

    private final Map<String, byte[]> servedPacks = new ConcurrentHashMap<>();
    private final String bindHost;
    private final int configuredPort;
    private volatile RateLimiter rateLimiter;
    private HttpServer server;
    private int actualPort = -1;

    public HttpPackServer(String bindHost, int configuredPort) {
        this(bindHost, configuredPort, new RateLimiter(true, 10));
    }

    public HttpPackServer(String bindHost, int configuredPort, RateLimiter rateLimiter) {
        this.bindHost = (bindHost == null || bindHost.isBlank()) ? "0.0.0.0" : bindHost;
        this.configuredPort = configuredPort;
        this.rateLimiter = rateLimiter == null ? new RateLimiter(false, 0) : rateLimiter;
    }

    public RateLimiter getRateLimiter() {
        return rateLimiter;
    }

    public void setRateLimiter(RateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter == null ? new RateLimiter(false, 0) : rateLimiter;
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }
        server = HttpServer.create(new InetSocketAddress(bindHost, configuredPort), 0);
        server.createContext("/packs/", this::handlePackRequest);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        actualPort = server.getAddress().getPort();
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            actualPort = -1;
        }
    }

    public boolean isRunning() {
        return server != null;
    }

    public int getPort() {
        return actualPort;
    }

    public String registerPack(String buildId, String sha1, byte[] zipBytes) {
        String path = "/packs/" + buildId + "/" + sha1 + ".zip";
        servedPacks.put(path, zipBytes);
        return path;
    }

    public void removePack(String path) {
        servedPacks.remove(path);
    }

    public boolean selfCheckReachable(String url, Duration timeout) {
        return checkUrlReachable(url, timeout);
    }

    public static boolean checkUrlReachable(String url, Duration timeout) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(timeout).build();
            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .timeout(timeout)
                .build();
            HttpResponse<Void> resp = client.send(req, HttpResponse.BodyHandlers.discarding());
            return resp.statusCode() == 200;
        } catch (Exception ex) {
            return false;
        }
    }

    private void handlePackRequest(HttpExchange exchange) throws IOException {
        RateLimiter rl = this.rateLimiter;
        if (rl != null) {
            String clientIp = extractClientIp(exchange);
            if (!rl.tryAcquire(clientIp)) {
                exchange.getResponseHeaders().set("Retry-After", "1");
                exchange.sendResponseHeaders(429, -1);
                exchange.close();
                return;
            }
        }
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        byte[] data = servedPacks.get(path);
        if (data == null || (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method))) {
            exchange.sendResponseHeaders(data == null ? 404 : 405, -1);
            exchange.close();
            return;
        }
        exchange.getResponseHeaders().set("Content-Type", "application/zip");
        exchange.getResponseHeaders().set("Cache-Control", "public, max-age=31536000, immutable");
        exchange.getResponseHeaders().set("ETag", "\"" + path.hashCode() + "\"");
        if ("HEAD".equalsIgnoreCase(method)) {
            exchange.getResponseHeaders().set("Content-Length", String.valueOf(data.length));
            exchange.sendResponseHeaders(200, -1);
        } else {
            exchange.sendResponseHeaders(200, data.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(data);
            }
        }
        exchange.close();
    }

    private static String extractClientIp(HttpExchange exchange) {
        InetSocketAddress remote = exchange.getRemoteAddress();
        if (remote == null) {
            return "unknown";
        }
        if (remote.getAddress() != null) {
            return remote.getAddress().getHostAddress();
        }
        return remote.getHostString();
    }
}
