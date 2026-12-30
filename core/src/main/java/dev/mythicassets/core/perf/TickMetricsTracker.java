package dev.mythicassets.core.perf;

import java.util.Arrays;
import java.util.Locale;

/**
 * Thread-safe sliding-window tick telemetry tracker with deterministic nearest-rank
 * percentiles (p50/p95/p99/max) and adaptive LOD recommendations to protect combat
 * readability when many effects are active.
 */
public final class TickMetricsTracker {

    public enum AdaptiveLod {
        FULL,
        REDUCED_FAR,
        COMBAT_ONLY
    }

    public record PerfSnapshot(
        int sampleCount,
        double avgMs,
        double p50Ms,
        double p95Ms,
        double p99Ms,
        double maxMs,
        AdaptiveLod recommendedLod,
        long particlesRendered,
        long decorativeFramesShed
    ) {
    }

    private final long[] samplesNanos;
    private final long[] serverMsptNanos;
    private int writeIndex = 0;
    private int sampleCount = 0;
    private int serverWriteIndex = 0;
    private int serverSampleCount = 0;
    private long particlesRendered = 0L;
    private long decorativeFramesShed = 0L;
    private final double softBudgetMs;
    private final double hardBudgetMs;
    private volatile String serverMsptSource = "unavailable";
    private volatile boolean serverMsptAvgOnly = false;
    private double lastServerAvgOnlyMs = -1.0;
    private final java.util.Map<java.util.UUID, java.util.Map<String, Integer>> ownerResources = new java.util.HashMap<>();

    public TickMetricsTracker() {
        this(600, 3.0, 8.0);
    }

    public TickMetricsTracker(int windowSize, double softBudgetMs, double hardBudgetMs) {
        int clampedWindow = Math.max(16, Math.min(4096, windowSize));
        this.samplesNanos = new long[clampedWindow];
        this.serverMsptNanos = new long[clampedWindow];
        this.softBudgetMs = (Double.isFinite(softBudgetMs) && softBudgetMs > 0.0) ? softBudgetMs : 3.0;
        this.hardBudgetMs = (Double.isFinite(hardBudgetMs) && hardBudgetMs >= this.softBudgetMs)
            ? hardBudgetMs
            : Math.max(this.softBudgetMs * 2.0, 8.0);
    }

    public void setServerMsptSource(String source) {
        this.serverMsptSource = (source == null || source.isBlank()) ? "unavailable" : source.trim();
    }

    public String serverMsptSource() {
        return serverMsptSource;
    }

    public synchronized int serverSampleCount() {
        return serverSampleCount;
    }

    public synchronized boolean isServerMsptAvgOnly() {
        return serverMsptAvgOnly && serverSampleCount == 0 && lastServerAvgOnlyMs >= 0.0;
    }

    public synchronized void recordServerAvgOnlyMs(double avgMs) {
        if (!Double.isFinite(avgMs) || avgMs < 0.0) {
            return;
        }
        this.serverMsptAvgOnly = true;
        this.lastServerAvgOnlyMs = avgMs;
    }

    public synchronized void recordNanos(long durationNanos) {
        long clamped = Math.max(0L, durationNanos);
        samplesNanos[writeIndex] = clamped;
        writeIndex = (writeIndex + 1) % samplesNanos.length;
        if (sampleCount < samplesNanos.length) {
            sampleCount++;
        }
    }

    public synchronized void recordServerMsptNanos(long durationNanos) {
        long clamped = Math.max(0L, durationNanos);
        this.serverMsptAvgOnly = false;
        serverMsptNanos[serverWriteIndex] = clamped;
        serverWriteIndex = (serverWriteIndex + 1) % serverMsptNanos.length;
        if (serverSampleCount < serverMsptNanos.length) {
            serverSampleCount++;
        }
    }

    public synchronized double serverAvgMs() {
        if (serverSampleCount > 0) {
            long sum = 0L;
            for (int i = 0; i < serverSampleCount; i++) {
                sum += serverMsptNanos[i];
            }
            return (sum / (double) serverSampleCount) / 1_000_000.0;
        }
        if (serverMsptAvgOnly && lastServerAvgOnlyMs >= 0.0) {
            return lastServerAvgOnlyMs;
        }
        return 0.0;
    }

    public synchronized double serverP95Ms() {
        if (serverSampleCount == 0) {
            return 0.0;
        }
        long[] copy = Arrays.copyOf(serverMsptNanos, serverSampleCount);
        Arrays.sort(copy);
        return percentileMs(copy, 95.0);
    }

    public synchronized double serverP99Ms() {
        if (serverSampleCount == 0) {
            return 0.0;
        }
        long[] copy = Arrays.copyOf(serverMsptNanos, serverSampleCount);
        Arrays.sort(copy);
        return percentileMs(copy, 99.0);
    }

    public synchronized void setOwnerResourceCount(java.util.UUID ownerId, String category, int count) {
        if (ownerId == null || category == null || category.isBlank()) {
            return;
        }
        if (count <= 0) {
            java.util.Map<String, Integer> map = ownerResources.get(ownerId);
            if (map != null) {
                map.remove(category);
                if (map.isEmpty()) {
                    ownerResources.remove(ownerId);
                }
            }
            return;
        }
        ownerResources.computeIfAbsent(ownerId, k -> new java.util.HashMap<>()).put(category, count);
    }

    public synchronized void clearOwner(java.util.UUID ownerId) {
        if (ownerId != null) {
            ownerResources.remove(ownerId);
        }
    }

    public synchronized int totalResources(String category) {
        int total = 0;
        for (java.util.Map<String, Integer> map : ownerResources.values()) {
            total += map.getOrDefault(category, 0);
        }
        return total;
    }

    public synchronized int activeOwnerCount() {
        return ownerResources.size();
    }

    public synchronized void recordParticles(int count) {
        if (count > 0) {
            particlesRendered += count;
        }
    }

    public synchronized void recordDecorativeFrameShed() {
        decorativeFramesShed++;
    }

    public synchronized void reset() {
        Arrays.fill(samplesNanos, 0L);
        Arrays.fill(serverMsptNanos, 0L);
        writeIndex = 0;
        sampleCount = 0;
        serverWriteIndex = 0;
        serverSampleCount = 0;
        serverMsptAvgOnly = false;
        lastServerAvgOnlyMs = -1.0;
        particlesRendered = 0L;
        decorativeFramesShed = 0L;
        ownerResources.clear();
    }

    public synchronized PerfSnapshot snapshot() {
        if (sampleCount == 0) {
            return new PerfSnapshot(0, 0.0, 0.0, 0.0, 0.0, 0.0, AdaptiveLod.FULL, particlesRendered, decorativeFramesShed);
        }
        long[] copy = new long[sampleCount];
        long sum = 0L;
        for (int i = 0; i < sampleCount; i++) {
            copy[i] = samplesNanos[i];
            sum += samplesNanos[i];
        }
        Arrays.sort(copy);
        double avgMs = (sum / (double) sampleCount) / 1_000_000.0;
        double p50Ms = percentileMs(copy, 50.0);
        double p95Ms = percentileMs(copy, 95.0);
        double p99Ms = percentileMs(copy, 99.0);
        double maxMs = copy[sampleCount - 1] / 1_000_000.0;
        AdaptiveLod lod = classifyLod(p95Ms);
        return new PerfSnapshot(sampleCount, avgMs, p50Ms, p95Ms, p99Ms, maxMs, lod, particlesRendered, decorativeFramesShed);
    }

    public AdaptiveLod recommendedLod() {
        return snapshot().recommendedLod();
    }

    public String formatSummary(int activeEffects, int activeBosses, int activePets, int activeMounts) {
        PerfSnapshot s = snapshot();
        String msptPart;
        if (serverSampleCount() > 0) {
            msptPart = String.format(Locale.ROOT, "serverMspt(avg=%.2fms p95=%.2fms p99=%.2fms n=%d src=%s)",
                serverAvgMs(), serverP95Ms(), serverP99Ms(), serverSampleCount(), serverMsptSource);
        } else if (isServerMsptAvgOnly()) {
            msptPart = String.format(Locale.ROOT, "serverMspt(avg=%.2fms avg-only src=%s)",
                serverAvgMs(), serverMsptSource);
        } else {
            msptPart = "serverMspt=chưa có dữ liệu (" + serverMsptSource + ")";
        }
        return String.format(
            Locale.ROOT,
            "[MythicAssets] Perf (%d mẫu) | avg=%.3fms p50=%.3fms p95=%.3fms p99=%.3fms max=%.3fms | LOD=%s | %s | particles=%d shed=%d | active(effects=%d bosses=%d pets=%d mounts=%d)",
            s.sampleCount(), s.avgMs(), s.p50Ms(), s.p95Ms(), s.p99Ms(), s.maxMs(),
            s.recommendedLod(), msptPart, s.particlesRendered(), s.decorativeFramesShed(),
            activeEffects, activeBosses, activePets, activeMounts
        );
    }

    private AdaptiveLod classifyLod(double p95Ms) {
        if (p95Ms >= hardBudgetMs) {
            return AdaptiveLod.COMBAT_ONLY;
        }
        if (p95Ms >= softBudgetMs) {
            return AdaptiveLod.REDUCED_FAR;
        }
        return AdaptiveLod.FULL;
    }

    private static double percentileMs(long[] sortedNanos, double pct) {
        int n = sortedNanos.length;
        int rank = (int) Math.ceil((pct / 100.0) * n);
        int idx = Math.max(0, Math.min(n - 1, rank - 1));
        return sortedNanos[idx] / 1_000_000.0;
    }
}
