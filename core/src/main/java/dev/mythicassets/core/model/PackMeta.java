package dev.mythicassets.core.model;

import java.util.List;
import java.util.Locale;

/**
 * Pure Java pack-level metadata and default renderer policy parsed from {@code meta:} in {@code pack.yml}.
 */
public record PackMeta(
    String author,
    String license,
    String version,
    List<String> dependencies,
    boolean standaloneReady,
    String uninstallNotes,
    BbModelDefinition.RendererMode defaultRenderer
) {
    public static final PackMeta EMPTY = new PackMeta(
        "", "", "", List.of(), false, "", BbModelDefinition.RendererMode.AUTO
    );

    public PackMeta {
        author = normalize(author);
        license = normalize(license);
        version = normalize(version);
        dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
        uninstallNotes = normalize(uninstallNotes);
        defaultRenderer = defaultRenderer == null ? BbModelDefinition.RendererMode.AUTO : defaultRenderer;
    }

    public boolean isEmpty() {
        return author.isEmpty() && license.isEmpty() && version.isEmpty()
            && dependencies.isEmpty() && !standaloneReady && uninstallNotes.isEmpty()
            && defaultRenderer == BbModelDefinition.RendererMode.AUTO;
    }

    public String formatDependencySummary() {
        if (standaloneReady && dependencies.isEmpty()) {
            return "standalone (" + defaultRenderer.name().toLowerCase(Locale.ROOT) + ")";
        }
        if (dependencies.isEmpty()) {
            return "none";
        }
        return String.join(", ", dependencies);
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim();
    }
}
