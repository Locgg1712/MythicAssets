package dev.mythicassets.core.model;

import java.util.List;
import java.util.Objects;

/**
 * Custom sound event definition preserving exact namespaced underscore IDs.
 */
public record SoundDefinition(
    AssetId id,
    List<String> files,
    String subtitle,
    boolean stream,
    double volume,
    double pitch,
    String sourceFile
) {
    public SoundDefinition {
        Objects.requireNonNull(id, "id");
        files = files == null ? List.of() : List.copyOf(files);
        volume = volume <= 0.0 ? 1.0 : volume;
        pitch = pitch <= 0.0 ? 1.0 : pitch;
        sourceFile = sourceFile == null ? "" : sourceFile;
    }
}
