package dev.mythicassets.core.migration;

import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AssetRegistrySnapshot;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Resolves legacy ItemsAdder namespaced IDs to active MythicAssets {@link AssetId}s
 * using explicit aliases, exact lowercase matching, or importer-style segment sanitization.
 */
public final class ItemsAdderIdMapper {

    private final AssetRegistrySnapshot snapshot;
    private final Map<String, String> aliases;

    public ItemsAdderIdMapper(AssetRegistrySnapshot snapshot, Map<String, String> explicitAliases) {
        this.snapshot = snapshot == null ? AssetRegistrySnapshot.empty() : snapshot;
        Map<String, String> normalized = new LinkedHashMap<>();
        if (explicitAliases != null) {
            for (Map.Entry<String, String> e : explicitAliases.entrySet()) {
                if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null && !e.getValue().isBlank()) {
                    normalized.put(e.getKey().trim().toLowerCase(Locale.ROOT), e.getValue().trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        this.aliases = Collections.unmodifiableMap(normalized);
    }

    public java.util.List<String> validateAliases() {
        return validateAliases(this.aliases);
    }

    public static java.util.List<String> validateAliases(Map<String, String> explicitAliases) {
        java.util.List<String> issues = new java.util.ArrayList<>();
        if (explicitAliases == null || explicitAliases.isEmpty()) {
            return issues;
        }
        Map<String, String> norm = new LinkedHashMap<>();
        Map<String, java.util.List<String>> byTarget = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : explicitAliases.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null || e.getValue().isBlank()) {
                continue;
            }
            String src = e.getKey().trim().toLowerCase(Locale.ROOT);
            String dst = e.getValue().trim().toLowerCase(Locale.ROOT);
            norm.put(src, dst);
            byTarget.computeIfAbsent(dst, k -> new java.util.ArrayList<>()).add(src);
        }
        for (Map.Entry<String, java.util.List<String>> e : byTarget.entrySet()) {
            if (e.getValue().size() > 1) {
                issues.add("Duplicate alias target '" + e.getKey() + "' from " + e.getValue());
            }
        }
        java.util.Set<String> reportedCycles = new java.util.LinkedHashSet<>();
        for (String start : norm.keySet()) {
            String cur = start;
            java.util.Set<String> seen = new java.util.LinkedHashSet<>();
            while (cur != null && norm.containsKey(cur)) {
                if (!seen.add(cur)) {
                    String next = norm.get(cur);
                    String msg = cur.equals(next)
                        ? "Self-alias detected: " + cur + " -> " + next
                        : "Cyclic alias detected involving: " + cur + " -> " + next;
                    if (reportedCycles.add(msg)) {
                        issues.add(msg);
                    }
                    break;
                }
                cur = norm.get(cur);
            }
        }
        return issues;
    }

    public Optional<AssetId> resolveItem(String rawIaId) {
        return resolve(rawIaId, snapshot.items().keySet());
    }

    public Optional<AssetId> resolveBlock(String rawIaId) {
        return resolve(rawIaId, snapshot.blocks().keySet());
    }

    public Optional<AssetId> resolveFurniture(String rawIaId) {
        return resolve(rawIaId, snapshot.furniture().keySet());
    }

    private Optional<AssetId> resolve(String rawIaId, java.util.Set<String> registryKeys) {
        if (rawIaId == null || rawIaId.isBlank() || registryKeys.isEmpty()) {
            return Optional.empty();
        }
        String norm = rawIaId.trim().toLowerCase(Locale.ROOT);

        // 1. Explicit alias map
        String aliased = aliases.get(norm);
        if (aliased != null && registryKeys.contains(aliased)) {
            return parseSafe(aliased);
        }

        // 2. Exact lowercase match
        if (registryKeys.contains(norm)) {
            return parseSafe(norm);
        }

        // 3. Sanitized namespace:path match (matches ItemsAdderImporter segment normalization)
        String sanitized = sanitizeNamespacedId(norm);
        if (sanitized != null && registryKeys.contains(sanitized)) {
            return parseSafe(sanitized);
        }

        return Optional.empty();
    }

    private static String sanitizeNamespacedId(String raw) {
        int colon = raw.indexOf(':');
        if (colon <= 0 || colon >= raw.length() - 1) {
            return null;
        }
        String ns = sanitizeSegment(raw.substring(0, colon));
        String path = sanitizeSegment(raw.substring(colon + 1));
        if (ns.isEmpty() || path.isEmpty()) {
            return null;
        }
        return ns + ":" + path;
    }

    private static String sanitizeSegment(String s) {
        String lower = s.trim().toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.' || c == '/') {
                out.append(c);
            } else {
                out.append('_');
            }
        }
        return out.toString();
    }

    private static Optional<AssetId> parseSafe(String id) {
        try {
            return Optional.of(AssetId.parse(id));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
