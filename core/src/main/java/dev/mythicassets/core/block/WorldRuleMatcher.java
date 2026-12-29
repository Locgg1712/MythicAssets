package dev.mythicassets.core.block;

import java.util.List;
import java.util.Locale;

/**
 * Matches world names against wildcard allow/deny rules (e.g. {@code "world_*"}, {@code "!private_*"}, {@code "*"}).
 */
public final class WorldRuleMatcher {

    private WorldRuleMatcher() {
    }

    public static boolean matches(String worldName, List<String> rules) {
        if (rules == null || rules.isEmpty()) {
            return true;
        }
        String normWorld = worldName == null ? "" : worldName.trim().toLowerCase(Locale.ROOT);
        boolean hasAllowRule = false;
        boolean allowed = false;
        for (String rawRule : rules) {
            if (rawRule == null || rawRule.isBlank()) {
                continue;
            }
            String rule = rawRule.trim().toLowerCase(Locale.ROOT);
            if (rule.startsWith("!")) {
                String pattern = rule.substring(1);
                if (matchesPattern(normWorld, pattern)) {
                    return false;
                }
            } else {
                hasAllowRule = true;
                if (matchesPattern(normWorld, rule)) {
                    allowed = true;
                }
            }
        }
        return !hasAllowRule || allowed;
    }

    public static boolean isAllowed(String worldName, List<String> enabledWorlds, List<String> disabledWorlds) {
        if (disabledWorlds != null && !disabledWorlds.isEmpty()) {
            String normWorld = worldName == null ? "" : worldName.trim().toLowerCase(Locale.ROOT);
            for (String rawRule : disabledWorlds) {
                if (rawRule == null || rawRule.isBlank()) {
                    continue;
                }
                String pattern = rawRule.trim().toLowerCase(Locale.ROOT);
                if (pattern.startsWith("!")) {
                    pattern = pattern.substring(1);
                }
                if (matchesPattern(normWorld, pattern)) {
                    return false;
                }
            }
        }
        if (enabledWorlds != null && !enabledWorlds.isEmpty()) {
            return matches(worldName, enabledWorlds);
        }
        return true;
    }

    private static boolean matchesPattern(String value, String pattern) {
        if ("*".equals(pattern)) {
            return true;
        }
        if (pattern.endsWith("*")) {
            return value.startsWith(pattern.substring(0, pattern.length() - 1));
        }
        if (pattern.startsWith("*")) {
            return value.endsWith(pattern.substring(1));
        }
        return value.equals(pattern);
    }
}
