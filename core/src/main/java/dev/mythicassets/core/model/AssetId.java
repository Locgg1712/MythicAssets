package dev.mythicassets.core.model;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Validated namespaced resource identifier ({@code namespace:path}).
 * Rejects uppercase letters, empty segments, absolute paths, backslashes, {@code .}, and {@code ..}.
 */
public record AssetId(String namespace, String path) {

    private static final Pattern SEGMENT_PATTERN = Pattern.compile("[a-z0-9_.-]+");

    public AssetId {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(path, "path");
        validateSegment(namespace, "namespace");
        validatePath(path);
    }

    public static AssetId of(String namespace, String path) {
        return new AssetId(namespace, path);
    }

    public static AssetId parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Asset ID must not be null or blank");
        }
        int colon = raw.indexOf(':');
        if (colon <= 0 || colon == raw.length() - 1 || raw.indexOf(':', colon + 1) != -1) {
            throw new IllegalArgumentException("Asset ID must have exact format namespace:path: " + raw);
        }
        return new AssetId(raw.substring(0, colon), raw.substring(colon + 1));
    }

    public String asString() {
        return namespace + ":" + path;
    }

    @Override
    public String toString() {
        return asString();
    }

    private static void validateSegment(String segment, String label) {
        if (segment.isEmpty()) {
            throw new IllegalArgumentException("Invalid " + label + ": must not be empty");
        }
        if (".".equals(segment) || "..".equals(segment)) {
            throw new IllegalArgumentException("Invalid " + label + " segment: " + segment);
        }
        if (!SEGMENT_PATTERN.matcher(segment).matches()) {
            throw new IllegalArgumentException("Invalid " + label + " characters: " + segment);
        }
    }

    private static void validatePath(String path) {
        if (path.isEmpty()) {
            throw new IllegalArgumentException("Invalid path: must not be empty");
        }
        if (path.startsWith("/") || path.endsWith("/")) {
            throw new IllegalArgumentException("Invalid path: must not start or end with '/': " + path);
        }
        if (path.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("Invalid path: backslashes are not allowed: " + path);
        }
        String[] segments = path.split("/", -1);
        for (String segment : segments) {
            validateSegment(segment, "path");
        }
    }
}
