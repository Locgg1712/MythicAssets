package dev.mythicassets.core.model;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable, JSON-serializable snapshot of all active MythicAssets definitions.
 */
public final class AssetRegistrySnapshot {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final BuildManifest manifest;
    private final Map<String, ItemDefinition> items;
    private final Map<String, FontImageDefinition> fontImages;
    private final Map<String, HudDefinition> huds;
    private final Map<String, SoundDefinition> sounds;
    private final Map<String, EquipmentDefinition> equipment;
    private final Map<String, CustomBlockDefinition> blocks;
    private final Map<String, FurnitureDefinition> furniture;
    private final Map<String, RecipeDefinition> recipes;
    private final Map<String, String> fontGlyphs;
    private final Map<String, LootTableDefinition> loots;
    private final Map<String, EffectDefinition> effects;
    private final Map<String, BossDefinition> bosses;
    private final Map<String, EmoteDefinition> emotes;
    private final Map<String, CosmeticDefinition> cosmetics;
    private final Map<String, PetDefinition> pets;
    private final Map<String, MountDefinition> mounts;
    private final Map<String, BbModelDefinition> models;
    private final Map<String, EntityDefinition> entities;
    private final Map<String, PackMeta> packMeta;
    private final Map<String, TtfFontDefinition> ttfFonts;
    private final Map<String, CropDefinition> crops;
    private final Map<String, WorldGenPopulatorDefinition> worldgen;

    public AssetRegistrySnapshot(
        BuildManifest manifest,
        Map<String, ItemDefinition> items,
        Map<String, FontImageDefinition> fontImages,
        Map<String, HudDefinition> huds,
        Map<String, SoundDefinition> sounds,
        Map<String, EquipmentDefinition> equipment,
        Map<String, CustomBlockDefinition> blocks,
        Map<String, FurnitureDefinition> furniture,
        Map<String, RecipeDefinition> recipes,
        Map<String, String> fontGlyphs
    ) {
        this(manifest, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes, fontGlyphs,
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of());
    }

    public AssetRegistrySnapshot(
        BuildManifest manifest,
        Map<String, ItemDefinition> items,
        Map<String, FontImageDefinition> fontImages,
        Map<String, HudDefinition> huds,
        Map<String, SoundDefinition> sounds,
        Map<String, EquipmentDefinition> equipment,
        Map<String, CustomBlockDefinition> blocks,
        Map<String, FurnitureDefinition> furniture,
        Map<String, RecipeDefinition> recipes,
        Map<String, String> fontGlyphs,
        Map<String, LootTableDefinition> loots
    ) {
        this(manifest, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes, fontGlyphs,
            loots, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of());
    }

    public AssetRegistrySnapshot(
        BuildManifest manifest,
        Map<String, ItemDefinition> items,
        Map<String, FontImageDefinition> fontImages,
        Map<String, HudDefinition> huds,
        Map<String, SoundDefinition> sounds,
        Map<String, EquipmentDefinition> equipment,
        Map<String, CustomBlockDefinition> blocks,
        Map<String, FurnitureDefinition> furniture,
        Map<String, RecipeDefinition> recipes,
        Map<String, String> fontGlyphs,
        Map<String, LootTableDefinition> loots,
        Map<String, EffectDefinition> effects
    ) {
        this(manifest, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes, fontGlyphs,
            loots, effects, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of());
    }

    public AssetRegistrySnapshot(
        BuildManifest manifest,
        Map<String, ItemDefinition> items,
        Map<String, FontImageDefinition> fontImages,
        Map<String, HudDefinition> huds,
        Map<String, SoundDefinition> sounds,
        Map<String, EquipmentDefinition> equipment,
        Map<String, CustomBlockDefinition> blocks,
        Map<String, FurnitureDefinition> furniture,
        Map<String, RecipeDefinition> recipes,
        Map<String, String> fontGlyphs,
        Map<String, LootTableDefinition> loots,
        Map<String, EffectDefinition> effects,
        Map<String, BossDefinition> bosses,
        Map<String, EmoteDefinition> emotes,
        Map<String, CosmeticDefinition> cosmetics
    ) {
        this(manifest, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes, fontGlyphs,
            loots, effects, bosses, emotes, cosmetics, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of());
    }

    public AssetRegistrySnapshot(
        BuildManifest manifest,
        Map<String, ItemDefinition> items,
        Map<String, FontImageDefinition> fontImages,
        Map<String, HudDefinition> huds,
        Map<String, SoundDefinition> sounds,
        Map<String, EquipmentDefinition> equipment,
        Map<String, CustomBlockDefinition> blocks,
        Map<String, FurnitureDefinition> furniture,
        Map<String, RecipeDefinition> recipes,
        Map<String, String> fontGlyphs,
        Map<String, LootTableDefinition> loots,
        Map<String, EffectDefinition> effects,
        Map<String, BossDefinition> bosses,
        Map<String, EmoteDefinition> emotes,
        Map<String, CosmeticDefinition> cosmetics,
        Map<String, PetDefinition> pets,
        Map<String, MountDefinition> mounts
    ) {
        this(manifest, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes, fontGlyphs,
            loots, effects, bosses, emotes, cosmetics, pets, mounts, Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of());
    }

    public AssetRegistrySnapshot(
        BuildManifest manifest,
        Map<String, ItemDefinition> items,
        Map<String, FontImageDefinition> fontImages,
        Map<String, HudDefinition> huds,
        Map<String, SoundDefinition> sounds,
        Map<String, EquipmentDefinition> equipment,
        Map<String, CustomBlockDefinition> blocks,
        Map<String, FurnitureDefinition> furniture,
        Map<String, RecipeDefinition> recipes,
        Map<String, String> fontGlyphs,
        Map<String, LootTableDefinition> loots,
        Map<String, EffectDefinition> effects,
        Map<String, BossDefinition> bosses,
        Map<String, EmoteDefinition> emotes,
        Map<String, CosmeticDefinition> cosmetics,
        Map<String, PetDefinition> pets,
        Map<String, MountDefinition> mounts,
        Map<String, BbModelDefinition> models
    ) {
        this(manifest, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes, fontGlyphs,
            loots, effects, bosses, emotes, cosmetics, pets, mounts, models, Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of());
    }

    public AssetRegistrySnapshot(
        BuildManifest manifest,
        Map<String, ItemDefinition> items,
        Map<String, FontImageDefinition> fontImages,
        Map<String, HudDefinition> huds,
        Map<String, SoundDefinition> sounds,
        Map<String, EquipmentDefinition> equipment,
        Map<String, CustomBlockDefinition> blocks,
        Map<String, FurnitureDefinition> furniture,
        Map<String, RecipeDefinition> recipes,
        Map<String, String> fontGlyphs,
        Map<String, LootTableDefinition> loots,
        Map<String, EffectDefinition> effects,
        Map<String, BossDefinition> bosses,
        Map<String, EmoteDefinition> emotes,
        Map<String, CosmeticDefinition> cosmetics,
        Map<String, PetDefinition> pets,
        Map<String, MountDefinition> mounts,
        Map<String, BbModelDefinition> models,
        Map<String, EntityDefinition> entities,
        Map<String, PackMeta> packMeta
    ) {
        this(manifest, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes, fontGlyphs,
            loots, effects, bosses, emotes, cosmetics, pets, mounts, models, entities, packMeta,
            Map.of(), Map.of(), Map.of());
    }

    public AssetRegistrySnapshot(
        BuildManifest manifest,
        Map<String, ItemDefinition> items,
        Map<String, FontImageDefinition> fontImages,
        Map<String, HudDefinition> huds,
        Map<String, SoundDefinition> sounds,
        Map<String, EquipmentDefinition> equipment,
        Map<String, CustomBlockDefinition> blocks,
        Map<String, FurnitureDefinition> furniture,
        Map<String, RecipeDefinition> recipes,
        Map<String, String> fontGlyphs,
        Map<String, LootTableDefinition> loots,
        Map<String, EffectDefinition> effects,
        Map<String, BossDefinition> bosses,
        Map<String, EmoteDefinition> emotes,
        Map<String, CosmeticDefinition> cosmetics,
        Map<String, PetDefinition> pets,
        Map<String, MountDefinition> mounts,
        Map<String, BbModelDefinition> models,
        Map<String, EntityDefinition> entities,
        Map<String, PackMeta> packMeta,
        Map<String, TtfFontDefinition> ttfFonts,
        Map<String, CropDefinition> crops,
        Map<String, WorldGenPopulatorDefinition> worldgen
    ) {
        this.manifest = manifest;
        this.items = copyMap(items);
        this.fontImages = copyMap(fontImages);
        this.huds = copyMap(huds);
        this.sounds = copyMap(sounds);
        this.equipment = copyMap(equipment);
        this.blocks = copyMap(blocks);
        this.furniture = copyMap(furniture);
        this.recipes = copyMap(recipes);
        this.fontGlyphs = copyMap(fontGlyphs);
        this.loots = copyMap(loots);
        this.effects = copyMap(effects);
        this.bosses = copyMap(bosses);
        this.emotes = copyMap(emotes);
        this.cosmetics = copyMap(cosmetics);
        this.pets = copyMap(pets);
        this.mounts = copyMap(mounts);
        this.models = copyMap(models);
        this.entities = copyMap(entities);
        this.packMeta = copyMap(packMeta);
        this.ttfFonts = copyMap(ttfFonts);
        this.crops = copyMap(crops);
        this.worldgen = copyMap(worldgen);
    }

    public static AssetRegistrySnapshot empty() {
        return new AssetRegistrySnapshot(
            null,
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of(),
            Map.of(), Map.of(),
            Map.of(), Map.of(), Map.of()
        );
    }

    public BuildManifest manifest() {
        return manifest;
    }

    public Map<String, ItemDefinition> items() {
        return items;
    }

    public Map<String, FontImageDefinition> fontImages() {
        return fontImages;
    }

    public Map<String, HudDefinition> huds() {
        return huds;
    }

    public Map<String, SoundDefinition> sounds() {
        return sounds;
    }

    public Map<String, EquipmentDefinition> equipment() {
        return equipment;
    }

    public Map<String, CustomBlockDefinition> blocks() {
        return blocks;
    }

    public Map<String, FurnitureDefinition> furniture() {
        return furniture;
    }

    public Map<String, RecipeDefinition> recipes() {
        return recipes;
    }

    public Map<String, String> fontGlyphs() {
        return fontGlyphs;
    }

    public Map<String, LootTableDefinition> loots() {
        return loots;
    }

    public Map<String, EffectDefinition> effects() {
        return effects;
    }

    public Map<String, BossDefinition> bosses() {
        return bosses;
    }

    public Map<String, EmoteDefinition> emotes() {
        return emotes;
    }

    public Map<String, CosmeticDefinition> cosmetics() {
        return cosmetics;
    }

    public Map<String, PetDefinition> pets() {
        return pets;
    }

    public Map<String, MountDefinition> mounts() {
        return mounts;
    }

    public Map<String, BbModelDefinition> models() {
        return models;
    }

    public Map<String, EntityDefinition> entities() {
        return entities;
    }

    public Map<String, PackMeta> packMeta() {
        return packMeta;
    }

    public Map<String, TtfFontDefinition> ttfFonts() {
        return ttfFonts;
    }

    public Map<String, CropDefinition> crops() {
        return crops;
    }

    public Map<String, WorldGenPopulatorDefinition> worldgen() {
        return worldgen;
    }

    public AssetRegistrySnapshot withManifest(BuildManifest newManifest) {
        return new AssetRegistrySnapshot(
            newManifest, items, fontImages, huds, sounds, equipment, blocks, furniture, recipes,
            fontGlyphs, loots, effects, bosses, emotes, cosmetics, pets, mounts, models, entities, packMeta,
            ttfFonts, crops, worldgen
        );
    }

    public ItemDefinition findItem(AssetId id) {
        return items.get(id.asString());
    }

    public CustomBlockDefinition findBlockByItem(AssetId itemId) {
        for (CustomBlockDefinition def : blocks.values()) {
            if (def.itemId().equals(itemId)) {
                return def;
            }
        }
        return null;
    }

    public FurnitureDefinition findFurnitureByItem(AssetId itemId) {
        for (FurnitureDefinition def : furniture.values()) {
            if (def.itemId().equals(itemId)) {
                return def;
            }
        }
        return null;
    }

    public CropDefinition findCropBySeed(AssetId seedItemId) {
        if (seedItemId == null) {
            return null;
        }
        for (CropDefinition def : crops.values()) {
            if (def.seedItemId().equals(seedItemId)) {
                return def;
            }
        }
        return null;
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static AssetRegistrySnapshot fromJson(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Registry JSON is empty");
        }
        com.google.gson.JsonElement parsed = com.google.gson.JsonParser.parseString(json);
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("Registry JSON must be a JSON object");
        }
        com.google.gson.JsonObject obj = parsed.getAsJsonObject();
        if (obj.size() == 0) {
            throw new IllegalArgumentException("Registry JSON object is empty");
        }
        String[] mapFields = {
            "items", "fontImages", "huds", "sounds", "equipment",
            "blocks", "furniture", "recipes", "fontGlyphs", "loots", "effects",
            "bosses", "emotes", "cosmetics", "pets", "mounts", "models",
            "entities", "packMeta", "ttfFonts", "crops", "worldgen"
        };
        boolean hasKnownField = obj.has("manifest");
        if (obj.has("manifest") && !obj.get("manifest").isJsonNull() && !obj.get("manifest").isJsonObject()) {
            throw new IllegalArgumentException("Registry JSON field 'manifest' must be an object");
        }
        for (String field : mapFields) {
            if (obj.has(field)) {
                hasKnownField = true;
                com.google.gson.JsonElement el = obj.get(field);
                if (!el.isJsonNull() && !el.isJsonObject()) {
                    throw new IllegalArgumentException("Registry JSON field '" + field + "' must be an object");
                }
            }
        }
        if (!hasKnownField) {
            throw new IllegalArgumentException("Registry JSON contains no recognized AssetRegistrySnapshot fields");
        }
        AssetRegistrySnapshot raw = GSON.fromJson(obj, AssetRegistrySnapshot.class);
        if (raw == null) {
            throw new IllegalArgumentException("Registry JSON deserialized to null");
        }
        return new AssetRegistrySnapshot(
            raw.manifest,
            raw.items,
            raw.fontImages,
            raw.huds,
            raw.sounds,
            raw.equipment,
            raw.blocks,
            raw.furniture,
            raw.recipes,
            raw.fontGlyphs,
            raw.loots,
            raw.effects,
            raw.bosses,
            raw.emotes,
            raw.cosmetics,
            raw.pets,
            raw.mounts,
            raw.models,
            raw.entities,
            raw.packMeta,
            raw.ttfFonts,
            raw.crops,
            raw.worldgen
        );
    }

    private static <V> Map<String, V> copyMap(Map<String, V> src) {
        if (src == null || src.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(src));
    }
}
