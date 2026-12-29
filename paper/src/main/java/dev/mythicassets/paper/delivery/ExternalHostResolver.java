package dev.mythicassets.paper.delivery;

import java.util.Locale;

/**
 * Resolves the resource pack URL sent to clients, supporting external hosts
 * (direct {@code .zip} URL, base URL, or {@code {build}}/{@code {sha1}} template)
 * with fallback to the embedded HTTP server URL.
 */
public record ExternalHostResolver(boolean enabled, String configuredUrl) {

    public boolean isActive() {
        return enabled && configuredUrl != null && !configuredUrl.isBlank();
    }

    public String resolveUrl(String buildId, String sha1Hex, String embeddedBaseUrl, String embeddedPath) {
        String safePath = embeddedPath == null ? "" : embeddedPath;
        if (isActive()) {
            String trimmed = configuredUrl.trim();
            if (trimmed.contains("{build}") || trimmed.contains("{sha1}")) {
                return trimmed
                    .replace("{build}", buildId == null ? "" : buildId)
                    .replace("{sha1}", sha1Hex == null ? "" : sha1Hex);
            }
            if (pathEndsWithZip(trimmed)) {
                return trimmed;
            }
            return stripTrailingSlash(trimmed) + safePath;
        }
        return stripTrailingSlash(embeddedBaseUrl) + safePath;
    }

    public static boolean hasHttpScheme(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.trim().toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    private static boolean pathEndsWithZip(String url) {
        String clean = url;
        int fragIdx = clean.indexOf('#');
        if (fragIdx >= 0) {
            clean = clean.substring(0, fragIdx);
        }
        int queryIdx = clean.indexOf('?');
        if (queryIdx >= 0) {
            clean = clean.substring(0, queryIdx);
        }
        return clean.toLowerCase(Locale.ROOT).endsWith(".zip");
    }

    static String stripTrailingSlash(String s) {
        if (s == null) {
            return "";
        }
        String r = s.trim();
        while (r.endsWith("/")) {
            r = r.substring(0, r.length() - 1);
        }
        return r;
    }
}
