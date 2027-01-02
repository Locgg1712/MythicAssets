package dev.mythicassets.core.diag;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Generates redacted plain-text support diagnostic bundles safe to share publicly.
 * Strips tokens, signatures, Bearer credentials, private IPv4 addresses, user home
 * paths, and player names.
 */
public final class SupportBundleGenerator {

    public record DiagSnapshot(
        String pluginVersion,
        String apiVersion,
        int schemaVersion,
        int dataFormatVersion,
        String activeBuildId,
        String deliveryMode,
        String deliveryUrl,
        boolean betterModelAvailable,
        boolean mythicMobsAvailable,
        boolean standaloneModelsAvailable,
        int itemCount,
        int modelCount,
        int entityCount,
        List<String> recentWarnings,
        Collection<String> playerNames,
        boolean dataWriteLocked,
        String dataWriteLockReason,
        String language,
        String buildCacheSummary,
        String msptSource
    ) {
        public DiagSnapshot(
            String pluginVersion,
            String apiVersion,
            int schemaVersion,
            int dataFormatVersion,
            String activeBuildId,
            String deliveryMode,
            String deliveryUrl,
            boolean betterModelAvailable,
            boolean mythicMobsAvailable,
            boolean standaloneModelsAvailable,
            int itemCount,
            int modelCount,
            int entityCount,
            List<String> recentWarnings,
            Collection<String> playerNames
        ) {
            this(pluginVersion, apiVersion, schemaVersion, dataFormatVersion, activeBuildId, deliveryMode, deliveryUrl,
                betterModelAvailable, mythicMobsAvailable, standaloneModelsAvailable, itemCount, modelCount, entityCount,
                recentWarnings, playerNames, false, "", "vi", "disabled", "unavailable");
        }
    }

    private static final Pattern SECRET_PARAM = Pattern.compile(
        "(?i)([?&](?:token|sig|signature|key|secret|password|x-amz-signature|x-amz-credential)=)[^&\\s#]+"
    );
    private static final Pattern BEARER_HEADER = Pattern.compile("(?i)(Bearer\\s+)[A-Za-z0-9._\\-]+");
    private static final Pattern SIGNING_KEY_SECRET = Pattern.compile(
        "(?i)((?:studio[-_]?signing[-_]?key|signing[-_]?key|hmac[-_]?secret|secret[-_]?key)\\s*[:=]\\s*)[A-Fa-f0-9A-Za-z._/+=-]{12,}"
    );
    private static final Pattern PRIVATE_IPV4 = Pattern.compile(
        "\\b(?:10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|192\\.168\\.\\d{1,3}\\.\\d{1,3}|172\\.(?:1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3})\\b"
    );
    private static final Pattern UNIX_HOME = Pattern.compile("(?:/home/|/Users/)[^/\\s:\"']+");
    private static final Pattern WIN_HOME = Pattern.compile("(?i)[A-Z]:\\\\Users\\\\[^\\\\\\s:\"']+");

    private SupportBundleGenerator() {
    }

    public static String redactSensitive(String raw, Collection<String> playerNames) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String out = SECRET_PARAM.matcher(raw).replaceAll("$1<redacted>");
        out = BEARER_HEADER.matcher(out).replaceAll("$1<redacted>");
        out = SIGNING_KEY_SECRET.matcher(out).replaceAll("$1<redacted>");
        out = PRIVATE_IPV4.matcher(out).replaceAll("<private-ip>");
        out = UNIX_HOME.matcher(out).replaceAll("<home>");
        out = WIN_HOME.matcher(out).replaceAll("<home>");
        if (playerNames != null) {
            for (String name : playerNames) {
                if (name != null && !name.isBlank()) {
                    out = out.replaceAll("(?i)\\b" + Pattern.quote(name.trim()) + "\\b", "<player>");
                }
            }
        }
        return out;
    }

    public static String generateReport(DiagSnapshot snap) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== MythicAssets Support Bundle (redacted) ===\n");
        sb.append("plugin=").append(snap.pluginVersion())
            .append(" api=").append(snap.apiVersion())
            .append(" schema=").append(snap.schemaVersion())
            .append(" dataFormat=").append(snap.dataFormatVersion())
            .append(" lang=").append(snap.language() == null ? "vi" : snap.language()).append('\n');
        sb.append("dataWriteLocked=").append(snap.dataWriteLocked());
        if (snap.dataWriteLocked() && snap.dataWriteLockReason() != null && !snap.dataWriteLockReason().isBlank()) {
            sb.append(" reason=").append(redactSensitive(snap.dataWriteLockReason(), snap.playerNames()));
        }
        sb.append('\n');
        sb.append("activeBuild=").append(snap.activeBuildId() == null ? "none" : snap.activeBuildId())
            .append(" buildCache=").append(snap.buildCacheSummary() == null ? "disabled" : snap.buildCacheSummary())
            .append(" msptSource=").append(snap.msptSource() == null ? "unavailable" : snap.msptSource()).append('\n');
        sb.append("delivery=").append(snap.deliveryMode())
            .append(" url=").append(redactSensitive(snap.deliveryUrl(), snap.playerNames())).append('\n');
        sb.append("renderers: betterModel=").append(snap.betterModelAvailable())
            .append(" mythicMobs=").append(snap.mythicMobsAvailable())
            .append(" standaloneModels=").append(snap.standaloneModelsAvailable()).append('\n');
        sb.append("counts: items=").append(snap.itemCount())
            .append(" models=").append(snap.modelCount())
            .append(" entities=").append(snap.entityCount()).append('\n');
        List<String> warnings = snap.recentWarnings() == null ? List.of() : snap.recentWarnings();
        sb.append("warnings=").append(warnings.size()).append('\n');
        for (String w : warnings) {
            sb.append("  - ").append(redactSensitive(w, snap.playerNames())).append('\n');
        }
        return sb.toString();
    }
}
