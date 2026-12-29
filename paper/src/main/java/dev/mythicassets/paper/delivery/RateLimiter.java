package dev.mythicassets.paper.delivery;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Thread-safe per-IP token-bucket rate limiter protecting the embedded HTTP pack server.
 */
public final class RateLimiter {

    private static final long STALE_ENTRY_NANOS = 60_000_000_000L;
    private static final int PRUNE_THRESHOLD = 4096;

    private static final class Bucket {
        double tokens;
        long lastRefillNanos;

        Bucket(double initialTokens, long nowNanos) {
            this.tokens = initialTokens;
            this.lastRefillNanos = nowNanos;
        }
    }

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final LongSupplier nanoTimeSource;
    private final AtomicLong blockedCount = new AtomicLong(0L);
    private volatile boolean enabled;
    private volatile int requestsPerSecond;

    public RateLimiter(boolean enabled, int requestsPerSecond) {
        this(enabled, requestsPerSecond, System::nanoTime);
    }

    public RateLimiter(boolean enabled, int requestsPerSecond, LongSupplier nanoTimeSource) {
        this.enabled = enabled;
        this.requestsPerSecond = requestsPerSecond;
        this.nanoTimeSource = nanoTimeSource == null ? System::nanoTime : nanoTimeSource;
    }

    public boolean tryAcquire(String clientIp) {
        boolean isEnabled = this.enabled;
        int rps = this.requestsPerSecond;
        if (!isEnabled || rps <= 0) {
            return true;
        }
        String key = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp;
        long now = nanoTimeSource.getAsLong();

        if (buckets.size() > PRUNE_THRESHOLD) {
            buckets.entrySet().removeIf(e -> {
                synchronized (e.getValue()) {
                    return (now - e.getValue().lastRefillNanos) > STALE_ENTRY_NANOS;
                }
            });
        }

        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(rps, now));
        synchronized (bucket) {
            long elapsedNanos = Math.max(0L, now - bucket.lastRefillNanos);
            if (elapsedNanos > 0L) {
                double refill = (elapsedNanos / 1_000_000_000.0) * rps;
                bucket.tokens = Math.min(rps, bucket.tokens + refill);
                bucket.lastRefillNanos = now;
            }
            if (bucket.tokens >= 1.0) {
                bucket.tokens -= 1.0;
                return true;
            }
            blockedCount.incrementAndGet();
            return false;
        }
    }

    public void reconfigure(boolean enabled, int requestsPerSecond) {
        this.enabled = enabled;
        this.requestsPerSecond = requestsPerSecond;
        buckets.clear();
    }

    public long blockedCount() {
        return blockedCount.get();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int requestsPerSecond() {
        return requestsPerSecond;
    }
}
