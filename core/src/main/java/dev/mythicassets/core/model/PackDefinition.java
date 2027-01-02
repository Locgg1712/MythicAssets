package dev.mythicassets.core.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Parsed representation of a single pack directory containing {@code pack.yml}.
 */
public record PackDefinition(
    int schema,
    String namespace,
    Path packDir,
    Map<AssetId, ItemDefinition> items,
    Map<AssetId, FontImageDefinition> fontImages,
    Map<AssetId, HudDefinition> huds,
    Map<AssetId, SoundDefinition> sounds,
    Map<AssetId, EquipmentDefinition> equipment,
    Map<AssetId, CustomBlockDefinition> blocks,
    Map<AssetId, FurnitureDefinition> furniture,
    Map<AssetId, RecipeDefinition> recipes,
    Map<AssetId, LootTableDefinition> loots,
    List<PackOverlaySpec> overlays,
    Map<AssetId, EffectDefinition> effects,
    Map<AssetId, BossDefinition> bosses,
    Map<AssetId, EmoteDefinition> emotes,
    Map<AssetId, CosmeticDefinition> cosmetics,
    Map<AssetId, PetDefinition> pets,
    Map<AssetId, MountDefinition> mounts,
    Map<AssetId, BbModelDefinition> models,
    PackMeta meta,
    Map<AssetId, EntityDefinition> entities,
    Map<AssetId, TtfFontDefinition> ttfFonts,
    Map<AssetId, CropDefinition> crops,
    Map<AssetId, WorldGenPopulatorDefinition> worldgen
) {
    public PackDefinition(
        int schema,
        String namespace,
        Path packDir,
        Map<AssetId, ItemDefinition> items,
        Map<AssetId, FontImageDefinition> fontImages,
        Map<AssetId, HudDefinition> huds,
        Map<AssetId, SoundDefinition> sounds,
        Map<AssetId, EquipmentDefinition> equipment,
        Map<AssetId, CustomBlockDefinition> blocks,
        Map<AssetId, FurnitureDefinition> furniture,
        Map<AssetId, RecipeDefinition> recipes
    ) {
        this(schema, namespace, packDir, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes,
            Map.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            PackMeta.EMPTY, Map.of(), Map.of(), Map.of(), Map.of());
    }

    public PackDefinition(
        int schema,
        String namespace,
        Path packDir,
        Map<AssetId, ItemDefinition> items,
        Map<AssetId, FontImageDefinition> fontImages,
        Map<AssetId, HudDefinition> huds,
        Map<AssetId, SoundDefinition> sounds,
        Map<AssetId, EquipmentDefinition> equipment,
        Map<AssetId, CustomBlockDefinition> blocks,
        Map<AssetId, FurnitureDefinition> furniture,
        Map<AssetId, RecipeDefinition> recipes,
        Map<AssetId, LootTableDefinition> loots,
        List<PackOverlaySpec> overlays
    ) {
        this(schema, namespace, packDir, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes,
            loots, overlays, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            PackMeta.EMPTY, Map.of(), Map.of(), Map.of(), Map.of());
    }

    public PackDefinition(
        int schema,
        String namespace,
        Path packDir,
        Map<AssetId, ItemDefinition> items,
        Map<AssetId, FontImageDefinition> fontImages,
        Map<AssetId, HudDefinition> huds,
        Map<AssetId, SoundDefinition> sounds,
        Map<AssetId, EquipmentDefinition> equipment,
        Map<AssetId, CustomBlockDefinition> blocks,
        Map<AssetId, FurnitureDefinition> furniture,
        Map<AssetId, RecipeDefinition> recipes,
        Map<AssetId, LootTableDefinition> loots,
        List<PackOverlaySpec> overlays,
        Map<AssetId, EffectDefinition> effects
    ) {
        this(schema, namespace, packDir, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes,
            loots, overlays, effects, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            PackMeta.EMPTY, Map.of(), Map.of(), Map.of(), Map.of());
    }

    public PackDefinition(
        int schema,
        String namespace,
        Path packDir,
        Map<AssetId, ItemDefinition> items,
        Map<AssetId, FontImageDefinition> fontImages,
        Map<AssetId, HudDefinition> huds,
        Map<AssetId, SoundDefinition> sounds,
        Map<AssetId, EquipmentDefinition> equipment,
        Map<AssetId, CustomBlockDefinition> blocks,
        Map<AssetId, FurnitureDefinition> furniture,
        Map<AssetId, RecipeDefinition> recipes,
        Map<AssetId, LootTableDefinition> loots,
        List<PackOverlaySpec> overlays,
        Map<AssetId, EffectDefinition> effects,
        Map<AssetId, BossDefinition> bosses,
        Map<AssetId, EmoteDefinition> emotes,
        Map<AssetId, CosmeticDefinition> cosmetics
    ) {
        this(schema, namespace, packDir, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes,
            loots, overlays, effects, bosses, emotes, cosmetics, Map.of(), Map.of(), Map.of(),
            PackMeta.EMPTY, Map.of(), Map.of(), Map.of(), Map.of());
    }

    public PackDefinition(
        int schema,
        String namespace,
        Path packDir,
        Map<AssetId, ItemDefinition> items,
        Map<AssetId, FontImageDefinition> fontImages,
        Map<AssetId, HudDefinition> huds,
        Map<AssetId, SoundDefinition> sounds,
        Map<AssetId, EquipmentDefinition> equipment,
        Map<AssetId, CustomBlockDefinition> blocks,
        Map<AssetId, FurnitureDefinition> furniture,
        Map<AssetId, RecipeDefinition> recipes,
        Map<AssetId, LootTableDefinition> loots,
        List<PackOverlaySpec> overlays,
        Map<AssetId, EffectDefinition> effects,
        Map<AssetId, BossDefinition> bosses,
        Map<AssetId, EmoteDefinition> emotes,
        Map<AssetId, CosmeticDefinition> cosmetics,
        Map<AssetId, PetDefinition> pets,
        Map<AssetId, MountDefinition> mounts
    ) {
        this(schema, namespace, packDir, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes,
            loots, overlays, effects, bosses, emotes, cosmetics, pets, mounts, Map.of(),
            PackMeta.EMPTY, Map.of(), Map.of(), Map.of(), Map.of());
    }

    public PackDefinition(
        int schema,
        String namespace,
        Path packDir,
        Map<AssetId, ItemDefinition> items,
        Map<AssetId, FontImageDefinition> fontImages,
        Map<AssetId, HudDefinition> huds,
        Map<AssetId, SoundDefinition> sounds,
        Map<AssetId, EquipmentDefinition> equipment,
        Map<AssetId, CustomBlockDefinition> blocks,
        Map<AssetId, FurnitureDefinition> furniture,
        Map<AssetId, RecipeDefinition> recipes,
        Map<AssetId, LootTableDefinition> loots,
        List<PackOverlaySpec> overlays,
        Map<AssetId, EffectDefinition> effects,
        Map<AssetId, BossDefinition> bosses,
        Map<AssetId, EmoteDefinition> emotes,
        Map<AssetId, CosmeticDefinition> cosmetics,
        Map<AssetId, PetDefinition> pets,
        Map<AssetId, MountDefinition> mounts,
        Map<AssetId, BbModelDefinition> models
    ) {
        this(schema, namespace, packDir, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes,
            loots, overlays, effects, bosses, emotes, cosmetics, pets, mounts, models,
            PackMeta.EMPTY, Map.of(), Map.of(), Map.of(), Map.of());
    }

    public PackDefinition(
        int schema,
        String namespace,
        Path packDir,
        Map<AssetId, ItemDefinition> items,
        Map<AssetId, FontImageDefinition> fontImages,
        Map<AssetId, HudDefinition> huds,
        Map<AssetId, SoundDefinition> sounds,
        Map<AssetId, EquipmentDefinition> equipment,
        Map<AssetId, CustomBlockDefinition> blocks,
        Map<AssetId, FurnitureDefinition> furniture,
        Map<AssetId, RecipeDefinition> recipes,
        Map<AssetId, LootTableDefinition> loots,
        List<PackOverlaySpec> overlays,
        Map<AssetId, EffectDefinition> effects,
        Map<AssetId, BossDefinition> bosses,
        Map<AssetId, EmoteDefinition> emotes,
        Map<AssetId, CosmeticDefinition> cosmetics,
        Map<AssetId, PetDefinition> pets,
        Map<AssetId, MountDefinition> mounts,
        Map<AssetId, BbModelDefinition> models,
        PackMeta meta,
        Map<AssetId, EntityDefinition> entities
    ) {
        this(schema, namespace, packDir, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes,
            loots, overlays, effects, bosses, emotes, cosmetics, pets, mounts, models,
            meta, entities, Map.of(), Map.of(), Map.of());
    }

    public PackDefinition {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(packDir, "packDir");
        items = items == null ? Map.of() : Map.copyOf(items);
        fontImages = fontImages == null ? Map.of() : Map.copyOf(fontImages);
        huds = huds == null ? Map.of() : Map.copyOf(huds);
        sounds = sounds == null ? Map.of() : Map.copyOf(sounds);
        equipment = equipment == null ? Map.of() : Map.copyOf(equipment);
        blocks = blocks == null ? Map.of() : Map.copyOf(blocks);
        furniture = furniture == null ? Map.of() : Map.copyOf(furniture);
        recipes = recipes == null ? Map.of() : Map.copyOf(recipes);
        loots = loots == null ? Map.of() : Map.copyOf(loots);
        overlays = overlays == null ? List.of() : List.copyOf(overlays);
        effects = effects == null ? Map.of() : Map.copyOf(effects);
        bosses = bosses == null ? Map.of() : Map.copyOf(bosses);
        emotes = emotes == null ? Map.of() : Map.copyOf(emotes);
        cosmetics = cosmetics == null ? Map.of() : Map.copyOf(cosmetics);
        pets = pets == null ? Map.of() : Map.copyOf(pets);
        mounts = mounts == null ? Map.of() : Map.copyOf(mounts);
        models = models == null ? Map.of() : Map.copyOf(models);
        meta = meta == null ? PackMeta.EMPTY : meta;
        entities = entities == null ? Map.of() : Map.copyOf(entities);
        ttfFonts = ttfFonts == null ? Map.of() : Map.copyOf(ttfFonts);
        crops = crops == null ? Map.of() : Map.copyOf(crops);
        worldgen = worldgen == null ? Map.of() : Map.copyOf(worldgen);
    }
}
