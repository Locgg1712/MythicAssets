package dev.mythicassets.core.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Display-backed custom block definition persisted via chunk PDC metadata.
 */
public record CustomBlockDefinition(
    AssetId id,
    AssetId itemId,
    String baseBlock,
    String texture,
    AssetId model,
    double hardness,
    int lightLevel,
    boolean dropSelf,
    AssetId customDrop,
    String placeSound,
    String breakSound,
    String sourceFile,
    BlockToolSpec tool,
    List<BlockDropSpec> drops,
    boolean directional,
    AssetId toggleBlockId,
    List<String> enabledWorlds,
    List<String> disabledWorlds,
    Map<String, String> faceTextures,
    String modelParent
) {
    public CustomBlockDefinition(
        AssetId id,
        AssetId itemId,
        String baseBlock,
        String texture,
        AssetId model,
        double hardness,
        int lightLevel,
        boolean dropSelf,
        AssetId customDrop,
        String placeSound,
        String breakSound,
        String sourceFile
    ) {
        this(
            id, itemId, baseBlock, texture, model, hardness, lightLevel, dropSelf, customDrop,
            placeSound, breakSound, sourceFile, null, List.of(),
            false, null, List.of(), List.of(), Map.of(), null
        );
    }

    public CustomBlockDefinition(
        AssetId id,
        AssetId itemId,
        String baseBlock,
        String texture,
        AssetId model,
        double hardness,
        int lightLevel,
        boolean dropSelf,
        AssetId customDrop,
        String placeSound,
        String breakSound,
        String sourceFile,
        BlockToolSpec tool,
        List<BlockDropSpec> drops
    ) {
        this(
            id, itemId, baseBlock, texture, model, hardness, lightLevel, dropSelf, customDrop,
            placeSound, breakSound, sourceFile, tool, drops,
            false, null, List.of(), List.of(), Map.of(), null
        );
    }

    public CustomBlockDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(itemId, "itemId");
        baseBlock = (baseBlock == null || baseBlock.isBlank()) ? "BARRIER" : baseBlock.trim().toUpperCase();
        hardness = hardness <= 0.0 ? 1.5 : hardness;
        lightLevel = Math.max(0, Math.min(15, lightLevel));
        sourceFile = sourceFile == null ? "" : sourceFile;
        drops = drops == null ? List.of() : List.copyOf(drops);
        enabledWorlds = enabledWorlds == null ? List.of() : List.copyOf(enabledWorlds);
        disabledWorlds = disabledWorlds == null ? List.of() : List.copyOf(disabledWorlds);
        faceTextures = (faceTextures == null || faceTextures.isEmpty())
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(faceTextures));
        if (modelParent != null && modelParent.isBlank()) {
            modelParent = null;
        }
    }
}
