package dev.mythicassets.core.bbmodel;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Bounded LRU cache of evaluated Blockbench bone pose maps shared across rigs
 * playing the same model, animation, and quantized tick bucket.
 */
public final class PoseCache {

    public record CacheKey(String modelId, String animationName, int tickBucket) {
    }

    private final int maxEntries;
    private final LinkedHashMap<CacheKey, Map<String, BbAnimationEvaluator.BonePose>> lru;
    private long hits;
    private long misses;
    private long evictions;

    public PoseCache() {
        this(512);
    }

    public PoseCache(int maxEntries) {
        this.maxEntries = Math.max(1, maxEntries);
        this.lru = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<CacheKey, Map<String, BbAnimationEvaluator.BonePose>> eldest) {
                boolean evict = size() > PoseCache.this.maxEntries;
                if (evict) {
                    evictions++;
                }
                return evict;
            }
        };
    }

    public synchronized Map<String, BbAnimationEvaluator.BonePose> getOrEvaluate(
        String modelId,
        String animationName,
        int tickBucket,
        Supplier<Map<String, BbAnimationEvaluator.BonePose>> evaluator
    ) {
        CacheKey key = new CacheKey(
            modelId == null ? "" : modelId,
            animationName == null ? "" : animationName,
            tickBucket
        );
        Map<String, BbAnimationEvaluator.BonePose> cached = lru.get(key);
        if (cached != null) {
            hits++;
            return cached;
        }
        misses++;
        Map<String, BbAnimationEvaluator.BonePose> computed = evaluator == null ? Map.of() : evaluator.get();
        Map<String, BbAnimationEvaluator.BonePose> snapshot = computed == null ? Map.of() : Map.copyOf(computed);
        lru.put(key, snapshot);
        return snapshot;
    }

    public synchronized int size() {
        return lru.size();
    }

    public synchronized long hits() {
        return hits;
    }

    public synchronized long misses() {
        return misses;
    }

    public synchronized long evictions() {
        return evictions;
    }

    public synchronized void clear() {
        lru.clear();
    }
}
