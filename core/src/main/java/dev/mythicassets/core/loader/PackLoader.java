package dev.mythicassets.core.loader;

import dev.mythicassets.core.MythicAssetsCore;
import dev.mythicassets.core.model.AssetId;
import dev.mythicassets.core.model.AttributeSpec;
import dev.mythicassets.core.model.BehaviorSpec;
import dev.mythicassets.core.model.BlockDropSpec;
import dev.mythicassets.core.model.BlockToolSpec;
import dev.mythicassets.core.model.BossDefinition;
import dev.mythicassets.core.model.CosmeticDefinition;
import dev.mythicassets.core.model.CustomBlockDefinition;
import dev.mythicassets.core.model.EffectDefinition;
import dev.mythicassets.core.model.EmoteDefinition;
import dev.mythicassets.core.model.EquipmentDefinition;
import dev.mythicassets.core.model.EquipmentRef;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.FontImageDefinition;
import dev.mythicassets.core.model.FoodSpec;
import dev.mythicassets.core.model.FurnitureDefinition;
import dev.mythicassets.core.model.FurniturePlacementSpec;
import dev.mythicassets.core.model.FurnitureTransformSpec;
import dev.mythicassets.core.model.HudDefinition;
import dev.mythicassets.core.model.ItemComponentsSpec;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.ItemGraphicsSpec;
import dev.mythicassets.core.model.LootTableDefinition;
import dev.mythicassets.core.model.MountDefinition;
import dev.mythicassets.core.model.PackDefinition;
import dev.mythicassets.core.model.PackOverlaySpec;
import dev.mythicassets.core.model.PetDefinition;
import dev.mythicassets.core.model.PotionSpec;
import dev.mythicassets.core.model.RecipeDefinition;
import dev.mythicassets.core.model.CropDefinition;
import dev.mythicassets.core.model.SoundDefinition;
import dev.mythicassets.core.model.TtfFontDefinition;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.model.WorldGenPopulatorDefinition;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.DuplicateKeyException;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Safe YAML loader for {@code packs/<dir>/pack.yml}.
 * Rejects duplicate keys, unknown fields, invalid IDs, invalid materials, traversal paths,
 * and collects all issues in a single pass.
 */
public final class PackLoader {

    private static final Set<String> TOP_LEVEL_KEYS = Set.of(
        "schema", "namespace", "meta", "items", "font_images", "huds",
        "sounds", "equipment", "blocks", "furniture", "recipes",
        "loots", "overlays", "effects", "bosses", "emotes", "cosmetics",
        "pets", "mounts", "models", "entities", "ttf_fonts", "crops", "worldgen"
    );
    private static final Set<String> META_KEYS = Set.of(
        "author", "license", "version", "dependencies", "standalone_ready", "uninstall_notes", "renderer"
    );
    private static final Set<String> ENTITY_KEYS = Set.of(
        "role", "display_name", "name", "model", "better_model", "fallback_entity_type",
        "hitbox_width", "hitbox_height", "interaction_radius", "default_animation",
        "interact_animation", "greeting_message", "quest_hook_id", "equipment",
        "variants", "disguise_allow_pvp", "disguise_show_teammate_label", "lod_distance"
    );
    private static final Set<String> MODEL_KEYS = Set.of(
        "file", "source", "renderer", "scale", "anchors", "default_animation"
    );
    private static final Set<String> PET_KEYS = Set.of(
        "display_name", "name", "better_model", "fallback_entity_type", "variants",
        "shoulder_perch", "follow_distance", "teleport_distance", "summon_effect",
        "sound", "unlock_hint", "disabled_worlds", "hide_in_arena",
        "bond_milestones", "utility_waypoint_ping"
    );
    private static final Set<String> MOUNT_KEYS = Set.of(
        "display_name", "name", "better_model", "fallback_entity_type", "speed",
        "jump_strength", "clearance_width", "clearance_height", "max_height_y",
        "summon_effect", "sound", "unlock_hint", "enabled_worlds", "disabled_worlds",
        "allow_in_arena", "mount_type", "type", "max_passengers", "fly_allowed_worlds"
    );
    private static final Set<String> EFFECT_KEYS = Set.of(
        "type", "particle", "color", "radius", "length", "thickness", "speed",
        "duration_ticks", "points", "sound", "sound_volume", "sound_pitch",
        "hud_hint", "audience", "view_distance", "reduced", "text", "allow_screen_shake"
    );
    private static final Set<String> EFFECT_REDUCED_KEYS = Set.of(
        "particle_multiplier", "max_points", "particle_override", "disable_flash"
    );
    private static final Set<String> BOSS_KEYS = Set.of(
        "display_name", "name", "better_model", "mythic_mob", "fallback_mob_type",
        "require_better_model", "require_mythic_mobs", "ritual", "attacks", "phases", "rewards"
    );
    private static final Set<String> BOSS_RITUAL_KEYS = Set.of(
        "altar_block", "catalyst_item", "consume_catalyst", "summon_duration_ticks",
        "cooldown_ms", "summon_effect", "sound", "activation_radius"
    );
    private static final Set<String> BOSS_ATTACK_KEYS = Set.of(
        "id", "shape", "radius", "angle_degrees", "width", "telegraph_ticks",
        "damage", "telegraph_effect", "strike_effect", "animation", "sound"
    );
    private static final Set<String> BOSS_PHASE_KEYS = Set.of(
        "id", "hp_threshold_ratio", "animation", "transition_effect", "sound", "announcement"
    );
    private static final Set<String> BOSS_REWARD_KEYS = Set.of(
        "items", "unlock_emotes", "unlock_cosmetics", "once_per_encounter",
        "once_per_player_forever", "participation_radius", "min_damage"
    );
    private static final Set<String> BOSS_REWARD_ITEM_KEYS = Set.of("item", "amount");
    private static final Set<String> EMOTE_KEYS = Set.of(
        "display_name", "name", "better_model_animation", "duration_ticks", "loop",
        "cooldown_ms", "preview_effect", "sound", "unlock_hint", "disabled_worlds", "allow_in_combat",
        "partner_required", "partner", "max_partner_distance", "group_pose", "max_participants", "category"
    );
    private static final Set<String> COSMETIC_KEYS = Set.of(
        "display_name", "name", "slot", "item", "unlock_hint",
        "hide_in_arena", "disabled_worlds", "transferable",
        "category", "grant_type", "duration_seconds", "animated_wings"
    );
    private static final Set<String> ITEM_KEYS = Set.of(
        "material", "name", "display_name", "lore", "texture", "model",
        "custom_model_data", "max_durability", "unbreakable", "glow", "hide_flags",
        "dye_color", "enchantments", "attributes", "food", "equipment", "behaviors", "category",
        "template", "variant_of", "graphics", "max_stack_size", "tooltip_style",
        "use_cooldown", "use_cooldown_group", "fuel_burn_ticks", "jukebox_song", "auto_update"
    );
    private static final Set<String> GRAPHICS_KEYS = Set.of(
        "texture", "model", "icon", "parent", "textures", "models",
        "oversized_in_gui", "hand_animation_on_swap"
    );
    private static final Set<String> FONT_KEYS = Set.of("texture", "ascent", "height", "symbol");
    private static final Set<String> HUD_KEYS = Set.of("type", "template", "color", "overlay", "update_ticks", "enabled");
    private static final Set<String> SOUND_KEYS = Set.of("files", "subtitle", "stream", "volume", "pitch");
    private static final Set<String> EQUIPMENT_KEYS = Set.of("humanoid", "humanoid_leggings", "wings");
    private static final Set<String> BLOCK_KEYS = Set.of(
        "item", "base_block", "texture", "model", "hardness", "light_level",
        "drop_self", "custom_drop", "place_sound", "break_sound", "tool", "drops",
        "directional", "toggle_block", "enabled_worlds", "disabled_worlds",
        "face_textures", "model_parent"
    );
    private static final Set<String> BLOCK_TOOL_KEYS = Set.of(
        "type", "tier", "cancel_break_wrong_tool", "cancel-break-wrong-tool"
    );
    private static final Set<String> BLOCK_DROP_KEYS = Set.of(
        "item", "amount", "min", "max", "chance", "fortune", "silk_touch", "silk-touch"
    );
    private static final Set<String> FURNITURE_KEYS = Set.of(
        "item", "hitbox_width", "hitbox_height", "scale_x", "scale_y", "scale_z",
        "offset_y", "rotatable", "sittable", "light_level", "solid", "place_sound", "break_sound",
        "placeable_on", "display_transformation", "storage_rows", "permission", "actions", "solid_size"
    );
    private static final Set<String> RECIPE_KEYS = Set.of(
        "type", "result", "amount", "pattern", "key", "ingredients",
        "template", "base", "addition", "experience", "cooking_time"
    );
    private static final Set<String> LOOT_KEYS = Set.of(
        "type", "target", "drop_only_first", "ignore_spawner", "worlds", "biomes", "drops"
    );
    private static final Set<String> OVERLAY_KEYS = Set.of("directory", "min_format", "max_format");
    private static final Set<String> TTF_FONT_KEYS = Set.of(
        "file", "size", "oversample", "shift_x", "shift_y", "skip", "default_fallback"
    );
    private static final Set<String> CROP_KEYS = Set.of(
        "seed_item", "stages", "soil", "min_light", "grow_interval_ticks", "grow_chance",
        "bone_meal", "bone_meal_min_steps", "bone_meal_max_steps",
        "harvest_replants", "replant_stage", "mature_drops", "immature_drops",
        "enabled_worlds", "disabled_worlds"
    );
    private static final Set<String> CROP_STAGE_KEYS = Set.of("item", "scale");
    private static final Set<String> WORLDGEN_KEYS = Set.of(
        "kind", "block", "secondary_block", "min_y", "max_y", "vein_size",
        "attempts_per_chunk", "chance", "replace_materials", "surface_materials",
        "biomes", "enabled_worlds", "disabled_worlds", "salt"
    );

    public record LoadOutcome(List<PackDefinition> packs, List<ValidationIssue> issues) {
    }

    private final MaterialCatalog materialCatalog;

    public PackLoader(MaterialCatalog materialCatalog) {
        this.materialCatalog = materialCatalog == null ? DefaultMaterialCatalog.INSTANCE : materialCatalog;
    }

    public LoadOutcome loadAll(Path packsDir) {
        List<PackDefinition> packs = new ArrayList<>();
        List<ValidationIssue> issues = new ArrayList<>();

        if (packsDir == null || !Files.isDirectory(packsDir)) {
            return new LoadOutcome(packs, issues);
        }

        List<Path> packDirs;
        try (Stream<Path> stream = Files.list(packsDir)) {
            packDirs = stream
                .filter(Files::isDirectory)
                .filter(p -> !p.getFileName().toString().startsWith("."))
                .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                .toList();
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, packsDir.toString(), "", "Không thể đọc thư mục packs: " + ex.getMessage()));
            return new LoadOutcome(packs, issues);
        }

        Map<String, String> seenItemIds = new LinkedHashMap<>();
        Map<String, String> seenFontIds = new LinkedHashMap<>();
        Map<String, String> seenSoundIds = new LinkedHashMap<>();
        Map<String, String> seenEquipmentIds = new LinkedHashMap<>();
        Map<String, String> seenBlockIds = new LinkedHashMap<>();
        Map<String, String> seenFurnitureIds = new LinkedHashMap<>();
        Map<String, String> seenRecipeIds = new LinkedHashMap<>();
        Map<String, String> seenEffectIds = new LinkedHashMap<>();
        Map<String, String> seenBossIds = new LinkedHashMap<>();
        Map<String, String> seenEmoteIds = new LinkedHashMap<>();
        Map<String, String> seenCosmeticIds = new LinkedHashMap<>();
        Map<String, String> seenPetIds = new LinkedHashMap<>();
        Map<String, String> seenMountIds = new LinkedHashMap<>();
        Map<String, String> seenModelIds = new LinkedHashMap<>();
        Map<String, String> seenEntityIds = new LinkedHashMap<>();
        Map<String, String> seenTtfFontIds = new LinkedHashMap<>();
        Map<String, String> seenCropIds = new LinkedHashMap<>();
        Map<String, String> seenWorldGenIds = new LinkedHashMap<>();

        for (Path dir : packDirs) {
            Path packYml = dir.resolve("pack.yml");
            if (!Files.isRegularFile(packYml)) {
                continue;
            }
            String sourceLabel = "packs/" + dir.getFileName() + "/pack.yml";
            PackDefinition def = loadSinglePack(
                dir, packYml, sourceLabel, issues,
                seenItemIds, seenFontIds, seenSoundIds, seenEquipmentIds,
                seenBlockIds, seenFurnitureIds, seenRecipeIds, seenEffectIds,
                seenBossIds, seenEmoteIds, seenCosmeticIds, seenPetIds, seenMountIds, seenModelIds, seenEntityIds,
                seenTtfFontIds, seenCropIds, seenWorldGenIds
            );
            if (def != null) {
                packs.add(def);
            }
        }

        return new LoadOutcome(packs, issues);
    }

    @SuppressWarnings("unchecked")
    private PackDefinition loadSinglePack(
        Path packDir,
        Path packYml,
        String source,
        List<ValidationIssue> issues,
        Map<String, String> seenItemIds,
        Map<String, String> seenFontIds,
        Map<String, String> seenSoundIds,
        Map<String, String> seenEquipmentIds,
        Map<String, String> seenBlockIds,
        Map<String, String> seenFurnitureIds,
        Map<String, String> seenRecipeIds,
        Map<String, String> seenEffectIds,
        Map<String, String> seenBossIds,
        Map<String, String> seenEmoteIds,
        Map<String, String> seenCosmeticIds,
        Map<String, String> seenPetIds,
        Map<String, String> seenMountIds,
        Map<String, String> seenModelIds,
        Map<String, String> seenEntityIds,
        Map<String, String> seenTtfFontIds,
        Map<String, String> seenCropIds,
        Map<String, String> seenWorldGenIds
    ) {
        Map<String, Object> root;
        try (InputStream in = Files.newInputStream(packYml)) {
            LoaderOptions opts = new LoaderOptions();
            opts.setAllowDuplicateKeys(false);
            opts.setAllowRecursiveKeys(false);
            opts.setMaxAliasesForCollections(50);
            Yaml yaml = new Yaml(new SafeConstructor(opts));
            Object loaded = yaml.load(in);
            if (loaded == null) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "", "File pack.yml rỗng."));
                return null;
            }
            if (!(loaded instanceof Map<?, ?> map)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "", "Gốc pack.yml phải là YAML mapping."));
                return null;
            }
            root = (Map<String, Object>) map;
        } catch (DuplicateKeyException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_DUPLICATE_KEY, source, "", "Khóa YAML bị trùng: " + ex.getMessage()));
            return null;
        } catch (YAMLException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "", "Lỗi cú pháp YAML: " + ex.getMessage()));
            return null;
        } catch (IOException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, source, "", "Không thể đọc file: " + ex.getMessage()));
            return null;
        }

        checkUnknownKeys(root, TOP_LEVEL_KEYS, source, "", issues);

        int schema = asInt(root.get("schema"), -1);
        if (schema != MythicAssetsCore.SCHEMA_VERSION) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_SCHEMA_INVALID, source, "schema",
                "Chỉ hỗ trợ schema: " + MythicAssetsCore.SCHEMA_VERSION
                    + " (nhận: " + root.get("schema")
                    + "). Đặt 'schema: " + MythicAssetsCore.SCHEMA_VERSION + "' ở đầu pack.yml rồi chạy lại /ma validate."
            ));
        }

        String namespace = asString(root.get("namespace"));
        if (namespace == null || !isValidNamespace(namespace)) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_ID_INVALID, source, "namespace",
                "Namespace không hợp lệ: " + namespace + " (chỉ cho phép [a-z0-9_.-]+)"
            ));
            return null;
        }

        dev.mythicassets.core.model.PackMeta meta = parseMeta(source, root.get("meta"), issues);
        Map<AssetId, ItemDefinition> items = parseItems(packDir, namespace, source, root.get("items"), issues, seenItemIds);
        Map<AssetId, FontImageDefinition> fonts = parseFonts(packDir, namespace, source, root.get("font_images"), issues, seenFontIds);
        Map<AssetId, HudDefinition> huds = parseHuds(namespace, source, root.get("huds"), issues);
        Map<AssetId, SoundDefinition> sounds = parseSounds(packDir, namespace, source, root.get("sounds"), issues, seenSoundIds);
        Map<AssetId, EquipmentDefinition> equipment = parseEquipment(packDir, namespace, source, root.get("equipment"), issues, seenEquipmentIds);
        Map<AssetId, CustomBlockDefinition> blocks = parseBlocks(packDir, namespace, source, root.get("blocks"), issues, seenBlockIds);
        Map<AssetId, FurnitureDefinition> furniture = parseFurniture(namespace, source, root.get("furniture"), issues, seenFurnitureIds);
        Map<AssetId, RecipeDefinition> recipes = parseRecipes(namespace, source, root.get("recipes"), issues, seenRecipeIds);
        Map<AssetId, LootTableDefinition> loots = parseLoots(namespace, source, root.get("loots"), issues);
        List<PackOverlaySpec> overlays = parseOverlays(source, root.get("overlays"), issues);
        Map<AssetId, EffectDefinition> effects = parseEffects(namespace, source, root.get("effects"), issues, seenEffectIds);
        Map<AssetId, BossDefinition> bosses = parseBosses(namespace, source, root.get("bosses"), issues, seenBossIds);
        Map<AssetId, EmoteDefinition> emotes = parseEmotes(namespace, source, root.get("emotes"), issues, seenEmoteIds);
        Map<AssetId, CosmeticDefinition> cosmetics = parseCosmetics(namespace, source, root.get("cosmetics"), issues, seenCosmeticIds);
        Map<AssetId, PetDefinition> pets = parsePets(namespace, source, root.get("pets"), issues, seenPetIds);
        Map<AssetId, MountDefinition> mounts = parseMounts(namespace, source, root.get("mounts"), issues, seenMountIds);
        Map<AssetId, dev.mythicassets.core.model.BbModelDefinition> models =
            parseModels(packDir, namespace, source, root.get("models"), meta.defaultRenderer(), issues, seenModelIds);
        Map<AssetId, dev.mythicassets.core.model.EntityDefinition> entities =
            parseEntities(namespace, source, root.get("entities"), issues, seenEntityIds);
        Map<AssetId, TtfFontDefinition> ttfFonts =
            parseTtfFonts(namespace, source, root.get("ttf_fonts"), issues, seenTtfFontIds);
        Map<AssetId, CropDefinition> crops =
            parseCrops(namespace, source, root.get("crops"), issues, seenCropIds);
        Map<AssetId, WorldGenPopulatorDefinition> worldgen =
            parseWorldGen(namespace, source, root.get("worldgen"), issues, seenWorldGenIds);

        return new PackDefinition(
            schema, namespace, packDir, items, fonts, huds, sounds, equipment,
            blocks, furniture, recipes, loots, overlays, effects, bosses, emotes, cosmetics, pets, mounts, models,
            meta, entities, ttfFonts, crops, worldgen
        );
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, ItemDefinition> parseItems(
        Path packDir, String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, ItemDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "items", "Mục items phải là mapping."));
            return out;
        }

        List<String> keys = sortedKeys(section);
        Map<String, Map<String, Object>> templates = new LinkedHashMap<>();
        for (String key : keys) {
            if (section.get(key) instanceof Map<?, ?> entryRaw && asBoolean(entryRaw.get("template"), false)) {
                templates.put(key, (Map<String, Object>) entryRaw);
            }
        }

        for (String key : keys) {
            Object entryObj = section.get(key);
            String field = "items." + key;
            if (!(entryObj instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Định nghĩa item phải là mapping."));
                continue;
            }
            if (asBoolean(entryRaw.get("template"), false)) {
                checkUnknownKeys((Map<String, Object>) entryRaw, ITEM_KEYS, source, field, issues);
                continue;
            }
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null) {
                continue;
            }
            if (!checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            Map<String, Object> entry = resolveVariantChain(
                key, (Map<String, Object>) entryRaw, templates, section, source, field, issues
            );
            if (entry == null) {
                continue;
            }
            checkUnknownKeys(entry, ITEM_KEYS, source, field, issues);

            String material = asString(entry.get("material"));
            if (material == null && entry.containsKey("graphics")) {
                material = "PAPER";
            }
            if (material == null || !materialCatalog.isValidMaterial(material)) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_MATERIAL_INVALID, source, field + ".material",
                    "Material không hợp lệ: " + material + " cho " + id.asString()
                ));
            }

            String texture = asString(entry.get("texture"));
            String modelRaw = asString(entry.get("model"));
            boolean hasTexture = texture != null && !texture.isBlank();
            boolean hasModel = modelRaw != null && !modelRaw.isBlank();
            ItemGraphicsSpec graphics = parseGraphics(packDir, namespace, source, field + ".graphics", entry.get("graphics"), issues);
            boolean hasGraphics = graphics != null && graphics.hasVisualAsset();

            AssetId modelId = null;
            if (!hasGraphics && hasTexture == hasModel) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_SCHEMA_INVALID, source, field,
                    "Item " + id.asString() + " phải khai báo đúng một trong hai trường: texture hoặc model."
                ));
            } else if (hasTexture && hasModel) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_SCHEMA_INVALID, source, field,
                    "Item " + id.asString() + " không được khai báo đồng thời texture và model."
                ));
            } else if (hasTexture) {
                if (!validateAssetPath(texture, source, field + ".texture", issues)) {
                    texture = null;
                } else {
                    Path png = resolveSafe(packDir, "textures/" + texture + ".png");
                    if (png == null || !Files.isRegularFile(png)) {
                        issues.add(ValidationIssue.error(
                            ErrorCodes.E_TEXTURE_MISSING, source, field + ".texture",
                            "Không tìm thấy textures/" + texture + ".png cho " + id.asString()
                        ));
                    }
                }
            } else if (hasModel) {
                try {
                    modelId = modelRaw.contains(":") ? AssetId.parse(modelRaw) : AssetId.of(namespace, modelRaw);
                    if (modelId.namespace().equals(namespace)) {
                        Path modelJson = resolveSafe(packDir, "models/" + modelId.path() + ".json");
                        if (modelJson == null || !Files.isRegularFile(modelJson)) {
                            issues.add(ValidationIssue.error(
                                ErrorCodes.E_MODEL_MISSING, source, field + ".model",
                                "Không tìm thấy models/" + modelId.path() + ".json cho " + id.asString()
                            ));
                        }
                    }
                } catch (IllegalArgumentException ex) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_ID_INVALID, source, field + ".model",
                        "Model ID không hợp lệ: " + modelRaw + " (" + ex.getMessage() + ")"
                    ));
                }
            }

            String displayName = asString(entry.get("name"));
            if (displayName == null) {
                displayName = asString(entry.get("display_name"));
            }
            List<String> lore = asStringList(entry.get("lore"));
            Integer customModelData = entry.containsKey("custom_model_data") ? asInt(entry.get("custom_model_data"), 0) : null;
            Integer maxDurability = entry.containsKey("max_durability") ? asInt(entry.get("max_durability"), 0) : null;
            boolean unbreakable = asBoolean(entry.get("unbreakable"), false);
            boolean glow = asBoolean(entry.get("glow"), false);
            boolean hideFlags = asBoolean(entry.get("hide_flags"), false);
            String dyeColor = asString(entry.get("dye_color"));
            String category = asString(entry.get("category"));

            Map<String, Integer> enchants = new LinkedHashMap<>();
            if (entry.get("enchantments") instanceof Map<?, ?> enchMap) {
                for (Map.Entry<?, ?> e : enchMap.entrySet()) {
                    String enchKey = asString(e.getKey());
                    int lvl = asInt(e.getValue(), 1);
                    if (enchKey != null && lvl > 0) {
                        enchants.put(enchKey, lvl);
                    }
                }
            }

            List<AttributeSpec> attributes = parseAttributes(entry.get("attributes"));
            FoodSpec food = parseFood(entry.get("food"));
            EquipmentRef equipRef = parseEquipmentRef(namespace, entry.get("equipment"), source, field + ".equipment", issues);
            List<BehaviorSpec> behaviors = parseBehaviors(entry.get("behaviors"), source, field + ".behaviors", issues);
            ItemComponentsSpec components = parseComponents(entry);

            out.put(id, new ItemDefinition(
                id,
                material == null ? "STONE" : material,
                displayName,
                lore,
                texture,
                modelId,
                customModelData,
                maxDurability,
                unbreakable,
                glow,
                hideFlags,
                dyeColor,
                enchants,
                attributes,
                food,
                equipRef,
                behaviors,
                category,
                source,
                graphics,
                components
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> resolveVariantChain(
        String key, Map<String, Object> entry,
        Map<String, Map<String, Object>> templates,
        Map<?, ?> section, String source, String field, List<ValidationIssue> issues
    ) {
        String parentKey = asString(entry.get("variant_of"));
        if (parentKey == null || parentKey.isBlank()) {
            return entry;
        }
        List<Map<String, Object>> chain = new ArrayList<>();
        chain.add(entry);
        java.util.Set<String> visited = new java.util.HashSet<>();
        visited.add(key);
        String curr = parentKey.trim();
        for (int depth = 0; depth < 8 && curr != null && !curr.isBlank(); depth++) {
            String lookup = curr;
            int colon = lookup.indexOf(':');
            String localLookup = colon >= 0 ? lookup.substring(colon + 1) : lookup;
            if (!visited.add(localLookup)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field + ".variant_of",
                    "Vòng lặp kế thừa variant_of tại '" + curr + "' cho item " + key));
                return null;
            }
            Map<String, Object> parentMap = templates.get(lookup);
            if (parentMap == null) {
                parentMap = templates.get(localLookup);
            }
            if (parentMap == null && section.get(lookup) instanceof Map<?, ?> m) {
                parentMap = (Map<String, Object>) m;
            }
            if (parentMap == null && section.get(localLookup) instanceof Map<?, ?> m) {
                parentMap = (Map<String, Object>) m;
            }
            if (parentMap == null) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field + ".variant_of",
                    "Không tìm thấy template '" + curr + "' cho item " + key));
                return null;
            }
            chain.add(parentMap);
            curr = asString(parentMap.get("variant_of"));
        }
        Map<String, Object> merged = new LinkedHashMap<>();
        for (int i = chain.size() - 1; i >= 0; i--) {
            deepMergeMap(merged, chain.get(i));
        }
        merged.remove("template");
        return merged;
    }

    @SuppressWarnings("unchecked")
    private static void deepMergeMap(Map<String, Object> target, Map<String, Object> overlay) {
        for (Map.Entry<String, Object> e : overlay.entrySet()) {
            String k = e.getKey();
            Object v = e.getValue();
            if (v instanceof Map<?, ?> ovMap && target.get(k) instanceof Map<?, ?> baseMap) {
                Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) baseMap);
                deepMergeMap(copy, (Map<String, Object>) ovMap);
                target.put(k, copy);
            } else {
                target.put(k, v);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private ItemGraphicsSpec parseGraphics(
        Path packDir, String namespace, String source, String field, Object raw, List<ValidationIssue> issues
    ) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> rawMap)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "graphics phải là mapping."));
            return null;
        }
        Map<String, Object> g = (Map<String, Object>) rawMap;
        checkUnknownKeys(g, GRAPHICS_KEYS, source, field, issues);

        String icon = asString(g.get("icon"));
        String parent = asString(g.get("parent"));
        boolean oversized = asBoolean(g.get("oversized_in_gui"), false);
        Boolean handAnim = g.containsKey("hand_animation_on_swap") ? asBoolean(g.get("hand_animation_on_swap"), true) : null;

        Map<String, String> textures = new LinkedHashMap<>();
        Map<String, String> stateModels = new LinkedHashMap<>();
        Map<String, String> stateTextures = new LinkedHashMap<>();

        String singleTex = asString(g.get("texture"));
        if (singleTex != null && !singleTex.isBlank()) {
            stateTextures.put("normal", singleTex);
            verifyLocalGraphicsTexture(packDir, namespace, singleTex, source, field + ".texture", issues);
        }
        String singleModel = asString(g.get("model"));
        if (singleModel != null && !singleModel.isBlank()) {
            stateModels.put("normal", singleModel);
        }
        if (icon != null && !icon.isBlank()) {
            verifyLocalGraphicsTexture(packDir, namespace, icon, source, field + ".icon", issues);
        }
        if (g.get("textures") instanceof Map<?, ?> texMap) {
            for (Map.Entry<?, ?> e : texMap.entrySet()) {
                String k = String.valueOf(e.getKey());
                String v = asString(e.getValue());
                if (v == null || v.isBlank()) {
                    continue;
                }
                if (isStatefulKey(k)) {
                    stateTextures.put(k.toLowerCase(java.util.Locale.ROOT), v);
                } else {
                    textures.put(k, v);
                }
                verifyLocalGraphicsTexture(packDir, namespace, v, source, field + ".textures." + k, issues);
            }
        }
        if (g.get("models") instanceof Map<?, ?> modMap) {
            for (Map.Entry<?, ?> e : modMap.entrySet()) {
                String k = String.valueOf(e.getKey()).toLowerCase(java.util.Locale.ROOT);
                String v = asString(e.getValue());
                if (v != null && !v.isBlank()) {
                    stateModels.put(k, v);
                }
            }
        }
        return new ItemGraphicsSpec(icon, parent, textures, stateModels, stateTextures, oversized, handAnim);
    }

    private static boolean isStatefulKey(String key) {
        String k = key.toLowerCase(java.util.Locale.ROOT);
        return k.equals("normal") || k.startsWith("pulling_") || k.equals("arrow")
            || k.equals("rocket") || k.equals("blocking") || k.equals("cast") || k.equals("throwing");
    }

    private void verifyLocalGraphicsTexture(
        Path packDir, String namespace, String rawRef, String source, String field, List<ValidationIssue> issues
    ) {
        String trimmed = rawRef.trim();
        if (trimmed.contains(":")) {
            if (!trimmed.startsWith(namespace + ":")) {
                return;
            }
            trimmed = trimmed.substring(namespace.length() + 1);
        }
        if (trimmed.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
            trimmed = trimmed.substring(0, trimmed.length() - 4);
        }
        if (trimmed.toLowerCase(java.util.Locale.ROOT).startsWith("textures/")) {
            trimmed = trimmed.substring("textures/".length());
        }
        if (!validateAssetPath(trimmed, source, field, issues)) {
            return;
        }
        Path png = resolveSafe(packDir, "textures/" + trimmed + ".png");
        if (png == null || !Files.isRegularFile(png)) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_TEXTURE_MISSING, source, field,
                "Không tìm thấy textures/" + trimmed + ".png"
            ));
        }
    }

    private ItemComponentsSpec parseComponents(Map<String, Object> entry) {
        Integer maxStack = entry.containsKey("max_stack_size") ? asInt(entry.get("max_stack_size"), 64) : null;
        String tooltipStyle = asString(entry.get("tooltip_style"));
        Float useCooldown = entry.containsKey("use_cooldown") ? (float) asDouble(entry.get("use_cooldown"), 0.0) : null;
        String cooldownGroup = asString(entry.get("use_cooldown_group"));
        Integer fuelTicks = entry.containsKey("fuel_burn_ticks") ? asInt(entry.get("fuel_burn_ticks"), 0) : null;
        String jukeboxSong = asString(entry.get("jukebox_song"));
        Boolean autoUpdate = entry.containsKey("auto_update") ? asBoolean(entry.get("auto_update"), true) : null;
        if (maxStack == null && tooltipStyle == null && useCooldown == null && cooldownGroup == null
            && fuelTicks == null && jukeboxSong == null && autoUpdate == null) {
            return null;
        }
        return new ItemComponentsSpec(maxStack, tooltipStyle, useCooldown, cooldownGroup, fuelTicks, jukeboxSong, autoUpdate);
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, FontImageDefinition> parseFonts(
        Path packDir, String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, FontImageDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "font_images", "Mục font_images phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "font_images." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Font image phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, FONT_KEYS, source, field, issues);
            String texture = asString(entry.get("texture"));
            if (texture == null || !validateAssetPath(texture, source, field + ".texture", issues)) {
                continue;
            }
            Path png = resolveSafe(packDir, "textures/" + texture + ".png");
            if (png == null || !Files.isRegularFile(png)) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_TEXTURE_MISSING, source, field + ".texture",
                    "Không tìm thấy textures/" + texture + ".png cho font " + id.asString()
                ));
            }
            int ascent = asInt(entry.get("ascent"), 7);
            int height = asInt(entry.get("height"), 8);
            String symbol = asString(entry.get("symbol"));
            out.put(id, new FontImageDefinition(id, texture, ascent, height, symbol, source));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, HudDefinition> parseHuds(
        String namespace, String source, Object raw, List<ValidationIssue> issues
    ) {
        Map<AssetId, HudDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "huds", "Mục huds phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "huds." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "HUD phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, HUD_KEYS, source, field, issues);
            HudDefinition.HudType type = HudDefinition.HudType.ACTIONBAR;
            String typeRaw = asString(entry.get("type"));
            if (typeRaw != null) {
                try {
                    type = HudDefinition.HudType.valueOf(typeRaw.trim().toUpperCase());
                } catch (IllegalArgumentException ex) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field + ".type", "Loại HUD không hợp lệ: " + typeRaw));
                }
            }
            out.put(id, new HudDefinition(
                id,
                type,
                asString(entry.get("template")),
                asString(entry.get("color")),
                asString(entry.get("overlay")),
                asInt(entry.get("update_ticks"), 20),
                asBoolean(entry.get("enabled"), true),
                source
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, SoundDefinition> parseSounds(
        Path packDir, String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, SoundDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "sounds", "Mục sounds phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "sounds." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Sound phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, SOUND_KEYS, source, field, issues);
            List<String> files = asStringList(entry.get("files"));
            if (files.isEmpty()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SOUND_MISSING, source, field + ".files", "Sound " + id.asString() + " cần ít nhất một file .ogg."));
            } else {
                for (String soundFile : files) {
                    String normalized = soundFile.endsWith(".ogg") ? soundFile.substring(0, soundFile.length() - 4) : soundFile;
                    if (!validateAssetPath(normalized, source, field + ".files", issues)) {
                        continue;
                    }
                    Path ogg = resolveSafe(packDir, "sounds/" + normalized + ".ogg");
                    if (ogg == null || !Files.isRegularFile(ogg)) {
                        issues.add(ValidationIssue.error(
                            ErrorCodes.E_SOUND_MISSING, source, field + ".files",
                            "Không tìm thấy sounds/" + normalized + ".ogg cho " + id.asString()
                        ));
                    }
                }
            }
            out.put(id, new SoundDefinition(
                id,
                files.stream().map(f -> f.endsWith(".ogg") ? f.substring(0, f.length() - 4) : f).toList(),
                asString(entry.get("subtitle")),
                asBoolean(entry.get("stream"), false),
                asDouble(entry.get("volume"), 1.0),
                asDouble(entry.get("pitch"), 1.0),
                source
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, EquipmentDefinition> parseEquipment(
        Path packDir, String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, EquipmentDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "equipment", "Mục equipment phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "equipment." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Equipment phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, EQUIPMENT_KEYS, source, field, issues);

            String humanoid = asString(entry.get("humanoid"));
            String leggings = asString(entry.get("humanoid_leggings"));
            String wings = asString(entry.get("wings"));
            if (humanoid == null && leggings == null && wings == null) {
                issues.add(ValidationIssue.error(ErrorCodes.E_EQUIPMENT_MISSING, source, field, "Equipment " + id.asString() + " cần ít nhất một texture layer."));
            }
            verifyOptionalTexture(packDir, humanoid, source, field + ".humanoid", id, issues);
            verifyOptionalTexture(packDir, leggings, source, field + ".humanoid_leggings", id, issues);
            verifyOptionalTexture(packDir, wings, source, field + ".wings", id, issues);
            out.put(id, new EquipmentDefinition(id, humanoid, leggings, wings, source));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, CustomBlockDefinition> parseBlocks(
        Path packDir, String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, CustomBlockDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "blocks", "Mục blocks phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "blocks." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Block phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, BLOCK_KEYS, source, field, issues);
            String itemRaw = asString(entry.get("item"));
            AssetId itemId = itemRaw != null ? parseRefId(namespace, itemRaw, source, field + ".item", issues) : id;
            if (itemId == null) {
                continue;
            }
            String baseBlock = asString(entry.get("base_block"));
            if (baseBlock != null && !materialCatalog.isValidMaterial(baseBlock)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BLOCK_INVALID, source, field + ".base_block", "base_block không hợp lệ: " + baseBlock));
            }
            String texture = asString(entry.get("texture"));
            if (texture != null) {
                verifyOptionalTexture(packDir, texture, source, field + ".texture", id, issues);
            }
            String modelRaw = asString(entry.get("model"));
            AssetId modelId = modelRaw != null ? parseRefId(namespace, modelRaw, source, field + ".model", issues) : null;
            String customDropRaw = asString(entry.get("custom_drop"));
            AssetId customDrop = customDropRaw != null ? parseRefId(namespace, customDropRaw, source, field + ".custom_drop", issues) : null;
            BlockToolSpec toolSpec = parseBlockTool(entry.get("tool"), source, field + ".tool", issues);
            List<BlockDropSpec> drops = parseBlockDrops(entry.get("drops"), source, field + ".drops", issues);
            boolean directional = asBoolean(entry.get("directional"), false);
            String toggleRaw = asString(entry.get("toggle_block"));
            AssetId toggleBlockId = toggleRaw != null ? parseRefId(namespace, toggleRaw, source, field + ".toggle_block", issues) : null;
            List<String> enabledWorlds = asStringList(entry.get("enabled_worlds"));
            List<String> disabledWorlds = asStringList(entry.get("disabled_worlds"));
            Map<String, String> faceTextures = new LinkedHashMap<>();
            if (entry.get("face_textures") instanceof Map<?, ?> ftMap) {
                for (Map.Entry<?, ?> e : ftMap.entrySet()) {
                    String texVal = asString(e.getValue());
                    if (texVal != null && !texVal.isBlank()) {
                        faceTextures.put(String.valueOf(e.getKey()), texVal);
                        verifyLocalGraphicsTexture(packDir, namespace, texVal, source, field + ".face_textures." + e.getKey(), issues);
                    }
                }
            }
            String modelParent = asString(entry.get("model_parent"));
            out.put(id, new CustomBlockDefinition(
                id, itemId, baseBlock, texture, modelId,
                asDouble(entry.get("hardness"), 1.5),
                asInt(entry.get("light_level"), 0),
                asBoolean(entry.get("drop_self"), true),
                customDrop,
                asString(entry.get("place_sound")),
                asString(entry.get("break_sound")),
                source,
                toolSpec,
                drops,
                directional,
                toggleBlockId,
                enabledWorlds,
                disabledWorlds,
                faceTextures,
                modelParent
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private BlockToolSpec parseBlockTool(Object raw, String source, String field, List<ValidationIssue> issues) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> toolRaw)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_BLOCK_INVALID, source, field, "block.tool phải là mapping."));
            return null;
        }
        Map<String, Object> toolMap = (Map<String, Object>) toolRaw;
        checkUnknownKeys(toolMap, BLOCK_TOOL_KEYS, source, field, issues);
        String type = asString(toolMap.get("type"));
        String tier = asString(toolMap.get("tier"));
        Boolean cancelWrong = null;
        if (toolMap.containsKey("cancel_break_wrong_tool") && toolMap.get("cancel_break_wrong_tool") != null) {
            cancelWrong = asBoolean(toolMap.get("cancel_break_wrong_tool"), true);
        } else if (toolMap.containsKey("cancel-break-wrong-tool") && toolMap.get("cancel-break-wrong-tool") != null) {
            cancelWrong = asBoolean(toolMap.get("cancel-break-wrong-tool"), true);
        }
        return new BlockToolSpec(type, tier, cancelWrong);
    }

    @SuppressWarnings("unchecked")
    private List<BlockDropSpec> parseBlockDrops(Object raw, String source, String field, List<ValidationIssue> issues) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_BLOCK_INVALID, source, field, "block.drops phải là danh sách."));
            return List.of();
        }
        List<BlockDropSpec> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            String itemField = field + "[" + i + "]";
            Object elem = list.get(i);
            if (!(elem instanceof Map<?, ?> dropRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BLOCK_INVALID, source, itemField, "Phần tử drop phải là mapping."));
                continue;
            }
            Map<String, Object> dropMap = (Map<String, Object>) dropRaw;
            checkUnknownKeys(dropMap, BLOCK_DROP_KEYS, source, itemField, issues);
            String item = asString(dropMap.get("item"));
            if (item == null || item.isBlank()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BLOCK_INVALID, source, itemField + ".item", "Thiếu trường item trong drop."));
                continue;
            }
            int defaultAmount = dropMap.containsKey("amount") ? asInt(dropMap.get("amount"), 1) : 1;
            int min = dropMap.containsKey("min") ? asInt(dropMap.get("min"), defaultAmount) : defaultAmount;
            int max = dropMap.containsKey("max") ? asInt(dropMap.get("max"), min) : Math.max(min, defaultAmount);
            double chance = dropMap.containsKey("chance") ? asDouble(dropMap.get("chance"), 1.0) : 1.0;
            if (chance < 0.0 || chance > 1.0) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BLOCK_INVALID, source, itemField + ".chance", "chance phải nằm trong [0.0, 1.0]: " + chance));
                chance = Math.max(0.0, Math.min(1.0, chance));
            }
            boolean fortune = asBoolean(dropMap.get("fortune"), true);
            boolean silkTouch = dropMap.containsKey("silk_touch")
                ? asBoolean(dropMap.get("silk_touch"), false)
                : asBoolean(dropMap.get("silk-touch"), false);
            out.add(new BlockDropSpec(item, min, max, chance, fortune, silkTouch));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, FurnitureDefinition> parseFurniture(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, FurnitureDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "furniture", "Mục furniture phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "furniture." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Furniture phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, FURNITURE_KEYS, source, field, issues);
            String itemRaw = asString(entry.get("item"));
            AssetId itemId = itemRaw != null ? parseRefId(namespace, itemRaw, source, field + ".item", issues) : id;
            if (itemId == null) {
                continue;
            }
            double w = asDouble(entry.get("hitbox_width"), 1.0);
            double h = asDouble(entry.get("hitbox_height"), 1.0);
            if (w <= 0 || h <= 0) {
                issues.add(ValidationIssue.error(ErrorCodes.E_FURNITURE_INVALID, source, field, "hitbox_width và hitbox_height phải > 0."));
            }
            FurniturePlacementSpec placeableOn = FurniturePlacementSpec.DEFAULT;
            if (entry.get("placeable_on") instanceof Map<?, ?> po) {
                placeableOn = new FurniturePlacementSpec(
                    asBoolean(po.get("floor"), true),
                    asBoolean(po.get("walls"), false),
                    asBoolean(po.get("ceiling"), false)
                );
            }
            FurnitureTransformSpec displayTransform = FurnitureTransformSpec.DEFAULT;
            if (entry.get("display_transformation") instanceof Map<?, ?> dt) {
                double tx = 0, ty = 0, tz = 0, rx = 0, ry = 0, rz = 0;
                if (dt.get("translation") instanceof Map<?, ?> tr) {
                    tx = asDouble(tr.get("x"), 0.0);
                    ty = asDouble(tr.get("y"), 0.0);
                    tz = asDouble(tr.get("z"), 0.0);
                }
                if (dt.get("rotation") instanceof Map<?, ?> ro) {
                    rx = asDouble(ro.get("x"), 0.0);
                    ry = asDouble(ro.get("y"), 0.0);
                    rz = asDouble(ro.get("z"), 0.0);
                }
                displayTransform = new FurnitureTransformSpec(
                    asString(dt.get("transform")),
                    tx, ty, tz, rx, ry, rz,
                    asBoolean(dt.get("auto_update_in_world"), false)
                );
            }
            int storageRows = asInt(entry.get("storage_rows"), 0);
            String permission = asString(entry.get("permission"));
            List<BehaviorSpec> actions = parseBehaviors(entry.get("actions"), source, field + ".actions", issues);
            int solidW = 1, solidH = 1, solidD = 1;
            if (entry.get("solid_size") instanceof Map<?, ?> ss) {
                solidW = asInt(ss.get("width"), 1);
                solidH = asInt(ss.get("height"), 1);
                solidD = asInt(ss.get("depth"), 1);
            }
            out.put(id, new FurnitureDefinition(
                id, itemId, w, h,
                asDouble(entry.get("scale_x"), 1.0),
                asDouble(entry.get("scale_y"), 1.0),
                asDouble(entry.get("scale_z"), 1.0),
                asDouble(entry.get("offset_y"), 0.0),
                asBoolean(entry.get("rotatable"), true),
                asBoolean(entry.get("sittable"), false),
                asInt(entry.get("light_level"), 0),
                asBoolean(entry.get("solid"), false),
                asString(entry.get("place_sound")),
                asString(entry.get("break_sound")),
                source,
                placeableOn,
                displayTransform,
                storageRows,
                permission,
                actions,
                solidW, solidH, solidD
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, RecipeDefinition> parseRecipes(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, RecipeDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "recipes", "Mục recipes phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "recipes." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Recipe phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, RECIPE_KEYS, source, field, issues);
            String typeRaw = asString(entry.get("type"));
            RecipeDefinition.RecipeType type;
            try {
                type = RecipeDefinition.RecipeType.valueOf((typeRaw == null ? "SHAPED" : typeRaw).trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_RECIPE_INVALID, source, field + ".type", "Loại recipe không hợp lệ: " + typeRaw));
                continue;
            }
            String base = asString(entry.get("base"));
            String addition = asString(entry.get("addition"));
            String result = asString(entry.get("result"));
            if ((result == null || result.isBlank()) && type == RecipeDefinition.RecipeType.ANVIL_REPAIR) {
                result = base;
            }
            if (result == null || result.isBlank()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_RECIPE_INVALID, source, field + ".result", "Recipe thiếu result."));
                continue;
            }
            List<String> pattern = asStringList(entry.get("pattern"));
            Map<Character, String> keyMap = new LinkedHashMap<>();
            if (entry.get("key") instanceof Map<?, ?> rawKey) {
                for (Map.Entry<?, ?> e : rawKey.entrySet()) {
                    String k = asString(e.getKey());
                    String v = asString(e.getValue());
                    if (k != null && k.length() == 1 && v != null) {
                        keyMap.put(k.charAt(0), v);
                    }
                }
            }
            List<String> ingredients = asStringList(entry.get("ingredients"));
            if (type == RecipeDefinition.RecipeType.SHAPED && (pattern.isEmpty() || keyMap.isEmpty())) {
                issues.add(ValidationIssue.error(ErrorCodes.E_RECIPE_INVALID, source, field, "SHAPED recipe cần cả pattern và key."));
                continue;
            }
            if (type == RecipeDefinition.RecipeType.SHAPELESS && ingredients.isEmpty()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_RECIPE_INVALID, source, field, "SHAPELESS recipe cần danh sách ingredients."));
                continue;
            }
            if (type == RecipeDefinition.RecipeType.CAMPFIRE && ingredients.isEmpty()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_RECIPE_INVALID, source, field, "CAMPFIRE recipe cần ít nhất một ingredient."));
                continue;
            }
            if ((type == RecipeDefinition.RecipeType.ANVIL_REPAIR || type == RecipeDefinition.RecipeType.BREWING)
                && (base == null || base.isBlank() || addition == null || addition.isBlank())) {
                issues.add(ValidationIssue.error(ErrorCodes.E_RECIPE_INVALID, source, field, type + " recipe cần cả base và addition."));
                continue;
            }
            int defaultCook = type == RecipeDefinition.RecipeType.CAMPFIRE ? 600 : 200;
            out.put(id, new RecipeDefinition(
                id, type, result, asInt(entry.get("amount"), 1),
                pattern, keyMap, ingredients,
                asString(entry.get("template")),
                base,
                addition,
                (float) asDouble(entry.get("experience"), 0.0),
                asInt(entry.get("cooking_time"), defaultCook),
                source
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, LootTableDefinition> parseLoots(
        String namespace, String source, Object raw, List<ValidationIssue> issues
    ) {
        Map<AssetId, LootTableDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "loots", "Mục loots phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "loots." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Loot entry phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, LOOT_KEYS, source, field, issues);
            String typeRaw = asString(entry.get("type"));
            LootTableDefinition.TargetType targetType;
            try {
                targetType = LootTableDefinition.TargetType.valueOf((typeRaw == null ? "BLOCK" : typeRaw).trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field + ".type", "Loại loot không hợp lệ: " + typeRaw));
                continue;
            }
            List<BlockDropSpec> drops = parseBlockDrops(entry.get("drops"), source, field + ".drops", issues);
            out.put(id, new LootTableDefinition(
                id,
                targetType,
                asString(entry.get("target")),
                asBoolean(entry.get("drop_only_first"), false),
                asBoolean(entry.get("ignore_spawner"), false),
                asStringList(entry.get("worlds")),
                asStringList(entry.get("biomes")),
                drops,
                source
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private List<PackOverlaySpec> parseOverlays(String source, Object raw, List<ValidationIssue> issues) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "overlays", "overlays phải là danh sách."));
            return List.of();
        }
        List<PackOverlaySpec> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            String field = "overlays[" + i + "]";
            if (!(list.get(i) instanceof Map<?, ?> rawMap)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field, "Overlay entry phải là mapping."));
                continue;
            }
            Map<String, Object> m = (Map<String, Object>) rawMap;
            checkUnknownKeys(m, OVERLAY_KEYS, source, field, issues);
            String dir = asString(m.get("directory"));
            if (dir == null || dir.isBlank() || dir.contains("..") || dir.startsWith("/") || dir.contains("\\")) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field + ".directory", "directory overlay không hợp lệ: " + dir));
                continue;
            }
            int minF = asInt(m.get("min_format"), 1);
            int maxF = asInt(m.get("max_format"), minF);
            out.add(new PackOverlaySpec(dir, minF, maxF));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, EffectDefinition> parseEffects(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, EffectDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_EFFECT_INVALID, source, "effects", "Mục effects phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "effects." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_EFFECT_INVALID, source, field, "Effect phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, EFFECT_KEYS, source, field, issues);

            String typeRaw = asString(entry.get("type"));
            EffectDefinition.EffectType type;
            try {
                type = EffectDefinition.EffectType.valueOf((typeRaw == null ? "RING" : typeRaw).trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_EFFECT_INVALID, source, field + ".type",
                    "Loại effect không hợp lệ: " + typeRaw + " (dùng RING, TRAIL, IMPACT, BEAM, AURA, FOOTPRINT, hoặc PORTAL)."
                ));
                continue;
            }

            String colorHex = asString(entry.get("color"));
            if (colorHex != null && !colorHex.isBlank() && !colorHex.matches("^#[0-9A-Fa-f]{6}$")) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_EFFECT_INVALID, source, field + ".color",
                    "Màu effect phải ở định dạng #RRGGBB: " + colorHex
                ));
                continue;
            }

            String audienceRaw = asString(entry.get("audience"));
            EffectDefinition.EffectAudience audience = EffectDefinition.EffectAudience.ALL;
            if (audienceRaw != null && !audienceRaw.isBlank()) {
                try {
                    audience = EffectDefinition.EffectAudience.valueOf(audienceRaw.trim().toUpperCase());
                } catch (IllegalArgumentException ex) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_EFFECT_INVALID, source, field + ".audience",
                        "audience không hợp lệ: " + audienceRaw + " (ALL, CASTER, ALLIES, ENEMIES, NEARBY)."
                    ));
                    continue;
                }
            }

            EffectDefinition.ReducedEffectSpec reduced = EffectDefinition.ReducedEffectSpec.DEFAULT;
            if (entry.get("reduced") instanceof Map<?, ?> redRaw) {
                Map<String, Object> red = (Map<String, Object>) redRaw;
                checkUnknownKeys(red, EFFECT_REDUCED_KEYS, source, field + ".reduced", issues);
                reduced = new EffectDefinition.ReducedEffectSpec(
                    asDouble(red.get("particle_multiplier"), 0.35),
                    asInt(red.get("max_points"), 12),
                    asString(red.get("particle_override")),
                    asBoolean(red.get("disable_flash"), true)
                );
            }

            out.put(id, new EffectDefinition(
                id,
                type,
                asString(entry.get("particle")),
                colorHex,
                asDouble(entry.get("radius"), 2.5),
                asDouble(entry.get("length"), 6.0),
                asDouble(entry.get("thickness"), 0.15),
                asDouble(entry.get("speed"), 1.0),
                asInt(entry.get("duration_ticks"), 20),
                asInt(entry.get("points"), 24),
                asString(entry.get("sound")),
                (float) asDouble(entry.get("sound_volume"), 1.0),
                (float) asDouble(entry.get("sound_pitch"), 1.0),
                asString(entry.get("hud_hint")),
                audience,
                asDouble(entry.get("view_distance"), 32.0),
                reduced,
                source,
                asString(entry.get("text")),
                asBoolean(entry.get("allow_screen_shake"), false)
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, BossDefinition> parseBosses(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, BossDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, source, "bosses", "Mục bosses phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "bosses." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, source, field, "Boss phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, BOSS_KEYS, source, field, issues);

            String betterModel = asString(entry.get("better_model"));
            String mythicMob = asString(entry.get("mythic_mob"));
            String fallbackMob = asString(entry.get("fallback_mob_type"));
            boolean requireBm = entry.containsKey("require_better_model")
                ? asBoolean(entry.get("require_better_model"), betterModel != null)
                : (betterModel != null && !betterModel.isBlank());
            boolean requireMm = entry.containsKey("require_mythic_mobs")
                ? asBoolean(entry.get("require_mythic_mobs"), mythicMob != null)
                : (mythicMob != null && !mythicMob.isBlank());

            BossDefinition.RitualSpec ritual = null;
            if (entry.get("ritual") instanceof Map<?, ?> ritRaw) {
                Map<String, Object> rit = (Map<String, Object>) ritRaw;
                checkUnknownKeys(rit, BOSS_RITUAL_KEYS, source, field + ".ritual", issues);
                String altarRaw = asString(rit.get("altar_block"));
                String catRaw = asString(rit.get("catalyst_item"));
                AssetId altarId = (altarRaw == null || altarRaw.isBlank()) ? null
                    : safeRefId(namespace, altarRaw, source, field + ".ritual.altar_block", issues);
                AssetId catId = (catRaw == null || catRaw.isBlank()) ? null
                    : safeRefId(namespace, catRaw, source, field + ".ritual.catalyst_item", issues);
                ritual = new BossDefinition.RitualSpec(
                    altarId, catId,
                    asBoolean(rit.get("consume_catalyst"), true),
                    asInt(rit.get("summon_duration_ticks"), 40),
                    asLong(rit.get("cooldown_ms"), 10_000L),
                    asString(rit.get("summon_effect")),
                    asString(rit.get("sound")),
                    asDouble(rit.get("activation_radius"), 16.0)
                );
            } else if (entry.get("ritual") != null) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, source, field + ".ritual", "ritual phải là mapping."));
            }

            List<BossDefinition.TelegraphAttackSpec> attacks = new ArrayList<>();
            if (entry.get("attacks") instanceof List<?> atkList) {
                for (int i = 0; i < atkList.size(); i++) {
                    if (!(atkList.get(i) instanceof Map<?, ?> aRaw)) {
                        issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, source, field + ".attacks[" + i + "]", "Attack phải là mapping."));
                        continue;
                    }
                    Map<String, Object> a = (Map<String, Object>) aRaw;
                    String aField = field + ".attacks[" + i + "]";
                    checkUnknownKeys(a, BOSS_ATTACK_KEYS, source, aField, issues);
                    String atkId = asString(a.get("id"));
                    if (atkId == null || atkId.isBlank()) {
                        issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, source, aField + ".id", "Thiếu id cho attack."));
                        continue;
                    }
                    String shapeRaw = asString(a.get("shape"));
                    BossDefinition.TelegraphShape shape;
                    try {
                        shape = BossDefinition.TelegraphShape.valueOf((shapeRaw == null ? "CIRCLE" : shapeRaw).trim().toUpperCase());
                    } catch (IllegalArgumentException ex) {
                        issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, source, aField + ".shape",
                            "Hình dạng telegraph không hợp lệ: " + shapeRaw + " (ARC, CIRCLE, LINE)."));
                        continue;
                    }
                    attacks.add(new BossDefinition.TelegraphAttackSpec(
                        atkId, shape,
                        asDouble(a.get("radius"), 3.5),
                        asDouble(a.get("angle_degrees"), 90.0),
                        asDouble(a.get("width"), 2.0),
                        asInt(a.get("telegraph_ticks"), 25),
                        asDouble(a.get("damage"), 4.0),
                        asString(a.get("telegraph_effect")),
                        asString(a.get("strike_effect")),
                        asString(a.get("animation")),
                        asString(a.get("sound"))
                    ));
                }
            }

            List<BossDefinition.PhaseSpec> phases = new ArrayList<>();
            if (entry.get("phases") instanceof List<?> phList) {
                for (int i = 0; i < phList.size(); i++) {
                    if (!(phList.get(i) instanceof Map<?, ?> pRaw)) {
                        continue;
                    }
                    Map<String, Object> p = (Map<String, Object>) pRaw;
                    String pField = field + ".phases[" + i + "]";
                    checkUnknownKeys(p, BOSS_PHASE_KEYS, source, pField, issues);
                    String phId = asString(p.get("id"));
                    if (phId == null || phId.isBlank()) {
                        issues.add(ValidationIssue.error(ErrorCodes.E_BOSS_INVALID, source, pField + ".id", "Thiếu id cho phase."));
                        continue;
                    }
                    phases.add(new BossDefinition.PhaseSpec(
                        phId,
                        asDouble(p.get("hp_threshold_ratio"), 0.5),
                        asString(p.get("animation")),
                        asString(p.get("transition_effect")),
                        asString(p.get("sound")),
                        asString(p.get("announcement"))
                    ));
                }
            }

            BossDefinition.RewardSpec rewards = BossDefinition.RewardSpec.EMPTY;
            if (entry.get("rewards") instanceof Map<?, ?> rwRaw) {
                Map<String, Object> rw = (Map<String, Object>) rwRaw;
                checkUnknownKeys(rw, BOSS_REWARD_KEYS, source, field + ".rewards", issues);
                List<BossDefinition.RewardItemSpec> rItems = new ArrayList<>();
                if (rw.get("items") instanceof List<?> riList) {
                    for (int i = 0; i < riList.size(); i++) {
                        if (riList.get(i) instanceof Map<?, ?> rimRaw) {
                            Map<String, Object> rim = (Map<String, Object>) rimRaw;
                            checkUnknownKeys(rim, BOSS_REWARD_ITEM_KEYS, source, field + ".rewards.items[" + i + "]", issues);
                            String itemRef = asString(rim.get("item"));
                            if (itemRef != null && !itemRef.isBlank()) {
                                String normalized = itemRef.contains(":") ? itemRef.trim().toLowerCase()
                                    : namespace + ":" + itemRef.trim().toLowerCase();
                                rItems.add(new BossDefinition.RewardItemSpec(normalized, asInt(rim.get("amount"), 1)));
                            }
                        }
                    }
                }
                List<String> unlockEmotes = normalizeRefList(namespace, asStringList(rw.get("unlock_emotes")));
                List<String> unlockCosmetics = normalizeRefList(namespace, asStringList(rw.get("unlock_cosmetics")));
                rewards = new BossDefinition.RewardSpec(
                    rItems, unlockEmotes, unlockCosmetics,
                    asBoolean(rw.get("once_per_encounter"), true),
                    asBoolean(rw.get("once_per_player_forever"), false),
                    asDouble(rw.get("participation_radius"), 32.0),
                    asDouble(rw.get("min_damage"), 0.0)
                );
            }

            String displayName = asString(entry.get("display_name"));
            if (displayName == null || displayName.isBlank()) {
                displayName = asString(entry.get("name"));
            }
            out.put(id, new BossDefinition(
                id, displayName, betterModel, mythicMob, fallbackMob,
                requireBm, requireMm, ritual, attacks, phases, rewards, source
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, EmoteDefinition> parseEmotes(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, EmoteDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_EMOTE_INVALID, source, "emotes", "Mục emotes phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "emotes." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_EMOTE_INVALID, source, field, "Emote phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, EMOTE_KEYS, source, field, issues);
            String displayName = asString(entry.get("display_name"));
            if (displayName == null || displayName.isBlank()) {
                displayName = asString(entry.get("name"));
            }
            boolean partnerRequired = asBoolean(entry.get("partner_required"), asBoolean(entry.get("partner"), false));
            double maxPartnerDistance = asDouble(entry.get("max_partner_distance"), 3.5);
            boolean groupPose = asBoolean(entry.get("group_pose"), false);
            int maxParticipants = asInt(entry.get("max_participants"), groupPose ? 6 : (partnerRequired ? 2 : 1));
            out.put(id, new EmoteDefinition(
                id, displayName,
                asString(entry.get("better_model_animation")),
                asInt(entry.get("duration_ticks"), 40),
                asBoolean(entry.get("loop"), false),
                asLong(entry.get("cooldown_ms"), 2000L),
                asString(entry.get("preview_effect")),
                asString(entry.get("sound")),
                asString(entry.get("unlock_hint")),
                asStringList(entry.get("disabled_worlds")),
                asBoolean(entry.get("allow_in_combat"), false),
                partnerRequired,
                maxPartnerDistance,
                source,
                groupPose,
                maxParticipants,
                asString(entry.get("category"))
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, CosmeticDefinition> parseCosmetics(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, CosmeticDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_COSMETIC_INVALID, source, "cosmetics", "Mục cosmetics phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "cosmetics." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_COSMETIC_INVALID, source, field, "Cosmetic phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, COSMETIC_KEYS, source, field, issues);

            String slotRaw = asString(entry.get("slot"));
            CosmeticDefinition.CosmeticSlot slot;
            try {
                slot = CosmeticDefinition.CosmeticSlot.valueOf((slotRaw == null ? "HEAD" : slotRaw).trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_COSMETIC_INVALID, source, field + ".slot",
                    "Slot cosmetic không hợp lệ: " + slotRaw));
                continue;
            }
            String grantRaw = asString(entry.get("grant_type"));
            CosmeticDefinition.GrantType grantType;
            try {
                grantType = CosmeticDefinition.GrantType.valueOf((grantRaw == null ? "PERMANENT" : grantRaw).trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_COSMETIC_INVALID, source, field + ".grant_type",
                    "grant_type không hợp lệ: " + grantRaw + " (PERMANENT, TRIAL, TIMED)."));
                continue;
            }
            String itemRaw = asString(entry.get("item"));
            if (itemRaw == null || itemRaw.isBlank()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_COSMETIC_INVALID, source, field + ".item", "Thiếu item cho cosmetic."));
                continue;
            }
            AssetId itemId = safeRefId(namespace, itemRaw, source, field + ".item", issues);
            if (itemId == null) {
                continue;
            }
            String displayName = asString(entry.get("display_name"));
            if (displayName == null || displayName.isBlank()) {
                displayName = asString(entry.get("name"));
            }
            out.put(id, new CosmeticDefinition(
                id, displayName, slot, itemId,
                asString(entry.get("unlock_hint")),
                asBoolean(entry.get("hide_in_arena"), true),
                asStringList(entry.get("disabled_worlds")),
                asBoolean(entry.get("transferable"), false),
                source,
                asString(entry.get("category")),
                grantType,
                asLong(entry.get("duration_seconds"), 0L),
                asBoolean(entry.get("animated_wings"), false)
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, PetDefinition> parsePets(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, PetDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_PET_INVALID, source, "pets", "Mục pets phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "pets." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_PET_INVALID, source, field, "Pet phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, PET_KEYS, source, field, issues);
            String displayName = asString(entry.get("display_name"));
            if (displayName == null || displayName.isBlank()) {
                displayName = asString(entry.get("name"));
            }
            Map<Integer, String> milestones = new LinkedHashMap<>();
            if (entry.get("bond_milestones") instanceof Map<?, ?> bm) {
                for (Map.Entry<?, ?> me : bm.entrySet()) {
                    if (me.getKey() != null && me.getValue() != null) {
                        int lvl = asInt(me.getKey(), -1);
                        if (lvl > 0) {
                            milestones.put(lvl, String.valueOf(me.getValue()).trim());
                        }
                    }
                }
            }
            out.put(id, new PetDefinition(
                id, displayName,
                asString(entry.get("better_model")),
                asString(entry.get("fallback_entity_type")),
                asStringList(entry.get("variants")),
                asBoolean(entry.get("shoulder_perch"), false),
                asDouble(entry.get("follow_distance"), 3.0),
                asDouble(entry.get("teleport_distance"), 16.0),
                asString(entry.get("summon_effect")),
                asString(entry.get("sound")),
                asString(entry.get("unlock_hint")),
                asStringList(entry.get("disabled_worlds")),
                asBoolean(entry.get("hide_in_arena"), true),
                source,
                milestones,
                asBoolean(entry.get("utility_waypoint_ping"), false)
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, MountDefinition> parseMounts(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, MountDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_MOUNT_INVALID, source, "mounts", "Mục mounts phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "mounts." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_MOUNT_INVALID, source, field, "Mount phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, MOUNT_KEYS, source, field, issues);
            String displayName = asString(entry.get("display_name"));
            if (displayName == null || displayName.isBlank()) {
                displayName = asString(entry.get("name"));
            }
            String typeRaw = asString(entry.get("mount_type"));
            if (typeRaw == null || typeRaw.isBlank()) {
                typeRaw = asString(entry.get("type"));
            }
            MountDefinition.MountType mountType;
            try {
                mountType = MountDefinition.MountType.parse(typeRaw);
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_MOUNT_INVALID, source, field + ".mount_type",
                    "Loại mount không hợp lệ: " + typeRaw + " (LAND, CARRIAGE, SWIM, FLY)."));
                continue;
            }
            out.put(id, new MountDefinition(
                id, displayName,
                asString(entry.get("better_model")),
                asString(entry.get("fallback_entity_type")),
                asDouble(entry.get("speed"), 0.30),
                asDouble(entry.get("jump_strength"), 0.60),
                asDouble(entry.get("clearance_width"), 1.0),
                asDouble(entry.get("clearance_height"), 2.0),
                asInt(entry.get("max_height_y"), 0),
                asString(entry.get("summon_effect")),
                asString(entry.get("sound")),
                asString(entry.get("unlock_hint")),
                asStringList(entry.get("enabled_worlds")),
                asStringList(entry.get("disabled_worlds")),
                asBoolean(entry.get("allow_in_arena"), false),
                source,
                mountType,
                asInt(entry.get("max_passengers"), 1),
                asStringList(entry.get("fly_allowed_worlds"))
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private dev.mythicassets.core.model.PackMeta parseMeta(
        String source, Object raw, List<ValidationIssue> issues
    ) {
        if (raw == null) {
            return dev.mythicassets.core.model.PackMeta.EMPTY;
        }
        if (!(raw instanceof Map<?, ?> entryRaw)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "meta", "Mục meta phải là mapping."));
            return dev.mythicassets.core.model.PackMeta.EMPTY;
        }
        Map<String, Object> entry = (Map<String, Object>) entryRaw;
        checkUnknownKeys(entry, META_KEYS, source, "meta", issues);
        dev.mythicassets.core.model.BbModelDefinition.RendererMode defaultRenderer =
            dev.mythicassets.core.model.BbModelDefinition.RendererMode.AUTO;
        String rendererRaw = asString(entry.get("renderer"));
        if (rendererRaw != null && !rendererRaw.isBlank()) {
            try {
                defaultRenderer = dev.mythicassets.core.model.BbModelDefinition.RendererMode.parse(rendererRaw);
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BBMODEL_INVALID, source, "meta.renderer",
                    "Renderer mặc định không hợp lệ (AUTO|BETTERMODEL|STANDALONE): " + rendererRaw));
            }
        }
        return new dev.mythicassets.core.model.PackMeta(
            asString(entry.get("author")),
            asString(entry.get("license")),
            asString(entry.get("version")),
            asStringList(entry.get("dependencies")),
            asBoolean(entry.get("standalone_ready"), false),
            asString(entry.get("uninstall_notes")),
            defaultRenderer
        );
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, dev.mythicassets.core.model.EntityDefinition> parseEntities(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, dev.mythicassets.core.model.EntityDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_ENTITY_INVALID, source, "entities", "Mục entities phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "entities." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_ENTITY_INVALID, source, field, "Entity phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, ENTITY_KEYS, source, field, issues);
            dev.mythicassets.core.model.EntityDefinition.EntityRole role;
            try {
                role = dev.mythicassets.core.model.EntityDefinition.EntityRole.parse(asString(entry.get("role")));
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_ENTITY_INVALID, source, field + ".role",
                    "role không hợp lệ (DECORATIVE, NPC, MOB, DISGUISE): " + entry.get("role")));
                continue;
            }
            String displayName = asString(entry.get("display_name"));
            if (displayName == null || displayName.isBlank()) {
                displayName = asString(entry.get("name"));
            }
            String modelId = asString(entry.get("model"));
            if (modelId == null || modelId.isBlank()) {
                modelId = asString(entry.get("better_model"));
            }
            Map<String, String> equip = new LinkedHashMap<>();
            if (entry.get("equipment") instanceof Map<?, ?> eqMap) {
                for (Map.Entry<?, ?> e : eqMap.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        equip.put(String.valueOf(e.getKey()).trim().toLowerCase(java.util.Locale.ROOT),
                            String.valueOf(e.getValue()).trim());
                    }
                }
            }
            out.put(id, new dev.mythicassets.core.model.EntityDefinition(
                id, role, displayName, modelId,
                asString(entry.get("fallback_entity_type")),
                asDouble(entry.get("hitbox_width"), 0.8),
                asDouble(entry.get("hitbox_height"), 1.8),
                asDouble(entry.get("interaction_radius"), 4.0),
                asString(entry.get("default_animation")),
                asString(entry.get("interact_animation")),
                asString(entry.get("greeting_message")),
                asString(entry.get("quest_hook_id")),
                equip,
                asStringList(entry.get("variants")),
                asBoolean(entry.get("disguise_allow_pvp"), false),
                asBoolean(entry.get("disguise_show_teammate_label"), true),
                asDouble(entry.get("lod_distance"), 32.0),
                source
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, dev.mythicassets.core.model.BbModelDefinition> parseModels(
        Path packDir, String namespace, String source, Object raw,
        dev.mythicassets.core.model.BbModelDefinition.RendererMode defaultRenderer,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, dev.mythicassets.core.model.BbModelDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_BBMODEL_INVALID, source, "models", "Mục models phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "models." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BBMODEL_INVALID, source, field, "Model phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, MODEL_KEYS, source, field, issues);
            String filePath = asString(entry.get("file"));
            if (filePath == null || filePath.isBlank()) {
                filePath = asString(entry.get("source"));
            }
            if (filePath == null || filePath.isBlank()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BBMODEL_INVALID, source, field + ".file", "Model thiếu đường dẫn file .bbmodel."));
                continue;
            }
            Path resolved = resolveSafe(packDir, filePath.trim());
            if (resolved == null || !Files.isRegularFile(resolved)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BBMODEL_INVALID, source, field + ".file", "Không tìm thấy file .bbmodel: " + filePath));
                continue;
            }
            dev.mythicassets.core.model.BbModelDefinition.RendererMode renderer;
            String rawRenderer = asString(entry.get("renderer"));
            if (rawRenderer == null || rawRenderer.isBlank()) {
                renderer = defaultRenderer == null
                    ? dev.mythicassets.core.model.BbModelDefinition.RendererMode.AUTO
                    : defaultRenderer;
            } else {
                try {
                    renderer = dev.mythicassets.core.model.BbModelDefinition.RendererMode.parse(rawRenderer);
                } catch (IllegalArgumentException ex) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_BBMODEL_INVALID, source, field + ".renderer",
                        "Renderer không hợp lệ (hỗ trợ AUTO|BETTERMODEL|STANDALONE): " + rawRenderer));
                    continue;
                }
            }
            double scale = asDouble(entry.get("scale"), 1.0);
            if (!Double.isFinite(scale) || scale <= 0.0) {
                issues.add(ValidationIssue.error(ErrorCodes.E_BBMODEL_INVALID, source, field + ".scale", "Scale của model phải > 0."));
                continue;
            }
            Map<String, String> anchors = new LinkedHashMap<>();
            if (entry.get("anchors") instanceof Map<?, ?> anchorMap) {
                for (Map.Entry<?, ?> ae : anchorMap.entrySet()) {
                    if (ae.getKey() != null && ae.getValue() != null) {
                        anchors.put(String.valueOf(ae.getKey()).trim(), String.valueOf(ae.getValue()).trim());
                    }
                }
            }
            String defaultAnim = asString(entry.get("default_animation"));
            String bbJson;
            try {
                bbJson = Files.readString(resolved, java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_IO_ERROR, source, field + ".file", "Không thể đọc file .bbmodel: " + ex.getMessage()));
                continue;
            }
            dev.mythicassets.core.bbmodel.BbModelParser.ParseResult parsed =
                dev.mythicassets.core.bbmodel.BbModelParser.parse(bbJson, packDir, filePath.trim());
            if (!parsed.isOk()) {
                for (String err : parsed.errors()) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_BBMODEL_INVALID, source, field, err));
                }
                continue;
            }
            dev.mythicassets.core.bbmodel.BbModelDocument doc = parsed.document();
            for (String warn : doc.unsupportedFeatures()) {
                issues.add(ValidationIssue.warning(ErrorCodes.E_BBMODEL_INVALID, source, field, warn));
            }
            List<String> animNames = new ArrayList<>(doc.animations().keySet());
            out.put(id, new dev.mythicassets.core.model.BbModelDefinition(
                id, filePath.trim(), renderer, scale, anchors, defaultAnim,
                doc.allBoneNames(), animNames, doc.unsupportedFeatures(), source
            ));
        }
        return out;
    }

    private AssetId safeRefId(String defaultNamespace, String raw, String source, String field, List<ValidationIssue> issues) {
        try {
            String trimmed = raw.trim().toLowerCase();
            return trimmed.contains(":") ? AssetId.parse(trimmed) : AssetId.of(defaultNamespace, trimmed);
        } catch (IllegalArgumentException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_ID_INVALID, source, field, "ID không hợp lệ: " + raw));
            return null;
        }
    }

    private static List<String> normalizeRefList(String defaultNamespace, List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>(raw.size());
        for (String s : raw) {
            if (s == null || s.isBlank()) {
                continue;
            }
            String trimmed = s.trim().toLowerCase();
            out.add(trimmed.contains(":") ? trimmed : defaultNamespace + ":" + trimmed);
        }
        return out;
    }

    private List<AttributeSpec> parseAttributes(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<AttributeSpec> out = new ArrayList<>();
        for (Object elem : list) {
            if (elem instanceof Map<?, ?> m) {
                String attr = asString(m.get("attribute"));
                if (attr != null && !attr.isBlank()) {
                    out.add(new AttributeSpec(
                        attr,
                        asDouble(m.get("amount"), 0.0),
                        asString(m.get("operation")),
                        asString(m.get("slot"))
                    ));
                }
            }
        }
        return out;
    }

    private FoodSpec parseFood(Object raw) {
        if (!(raw instanceof Map<?, ?> m)) {
            return null;
        }
        return new FoodSpec(
            asInt(m.get("nutrition"), 1),
            (float) asDouble(m.get("saturation"), 0.5),
            asBoolean(m.get("can_always_eat"), false)
        );
    }

    private EquipmentRef parseEquipmentRef(
        String namespace, Object raw, String source, String field, List<ValidationIssue> issues
    ) {
        if (!(raw instanceof Map<?, ?> m)) {
            return null;
        }
        String idRaw = asString(m.get("id"));
        String slot = asString(m.get("slot"));
        if (idRaw == null || slot == null) {
            issues.add(ValidationIssue.error(ErrorCodes.E_EQUIPMENT_MISSING, source, field, "equipment cần cả id và slot."));
            return null;
        }
        AssetId equipId = parseRefId(namespace, idRaw, source, field + ".id", issues);
        if (equipId == null) {
            return null;
        }
        return new EquipmentRef(equipId, slot, asString(m.get("equip_sound")));
    }

    private List<BehaviorSpec> parseBehaviors(Object raw, String source, String field, List<ValidationIssue> issues) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<BehaviorSpec> out = new ArrayList<>();
        int idx = 0;
        for (Object elem : list) {
            if (!(elem instanceof Map<?, ?> m)) {
                idx++;
                continue;
            }
            String triggerRaw = asString(m.get("trigger"));
            BehaviorSpec.Trigger trigger;
            try {
                trigger = BehaviorSpec.Trigger.valueOf((triggerRaw == null ? "RIGHT_CLICK" : triggerRaw).trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, field + "[" + idx + "].trigger", "Trigger không hợp lệ: " + triggerRaw));
                idx++;
                continue;
            }
            List<PotionSpec> effects = new ArrayList<>();
            if (m.get("effects") instanceof List<?> effList) {
                for (Object effObj : effList) {
                    if (effObj instanceof Map<?, ?> em) {
                        String eff = asString(em.get("effect"));
                        if (eff != null && !eff.isBlank()) {
                            effects.add(new PotionSpec(
                                eff,
                                asInt(em.get("duration_ticks"), 60),
                                asInt(em.get("amplifier"), 0),
                                asBoolean(em.get("ambient"), false),
                                asBoolean(em.get("particles"), true)
                            ));
                        }
                    }
                }
            }
            out.add(new BehaviorSpec(
                trigger,
                asLong(m.get("cooldown_ms"), 0L),
                asString(m.get("sound")),
                asString(m.get("message")),
                asString(m.get("command")),
                effects,
                asBoolean(m.get("cancel_event"), false),
                asBoolean(m.get("consume_item"), false),
                asString(m.get("effect")),
                asString(m.get("impact_effect")),
                asString(m.get("miss_effect")),
                asString(m.get("cooldown_message")),
                asString(m.get("ready_message"))
            ));
            idx++;
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, TtfFontDefinition> parseTtfFonts(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, TtfFontDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "ttf_fonts", "Mục ttf_fonts phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "ttf_fonts." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_TTF_FONT_INVALID, source, field, "Định nghĩa ttf_font phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, TTF_FONT_KEYS, source, field, issues);
            String file = asString(entry.get("file"));
            if (file == null || file.isBlank()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_TTF_FONT_INVALID, source, field + ".file", "Thiếu trường file cho ttf_font."));
                continue;
            }
            double size = entry.containsKey("size") ? asDouble(entry.get("size"), -1.0) : 11.0;
            if (!Double.isFinite(size) || size <= 0.0 || size > 128.0) {
                issues.add(ValidationIssue.error(ErrorCodes.E_TTF_FONT_INVALID, source, field + ".size", "size phải nằm trong (0, 128]: " + size));
                size = 11.0;
            }
            double oversample = entry.containsKey("oversample") ? asDouble(entry.get("oversample"), -1.0) : 2.0;
            if (!Double.isFinite(oversample) || oversample < 1.0 || oversample > 16.0) {
                issues.add(ValidationIssue.error(ErrorCodes.E_TTF_FONT_INVALID, source, field + ".oversample", "oversample phải nằm trong [1, 16]: " + oversample));
                oversample = 2.0;
            }
            double shiftX = entry.containsKey("shift_x") ? asDouble(entry.get("shift_x"), Double.NaN) : 0.0;
            double shiftY = entry.containsKey("shift_y") ? asDouble(entry.get("shift_y"), Double.NaN) : 0.0;
            if (!Double.isFinite(shiftX) || !Double.isFinite(shiftY)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_TTF_FONT_INVALID, source, field, "shift_x/shift_y phải là số hữu hạn."));
                shiftX = Double.isFinite(shiftX) ? shiftX : 0.0;
                shiftY = Double.isFinite(shiftY) ? shiftY : 0.0;
            }
            String skip = asString(entry.get("skip"));
            boolean defaultFallback = asBoolean(entry.get("default_fallback"), true);
            out.put(id, new TtfFontDefinition(id, file.trim(), size, oversample, shiftX, shiftY, skip, defaultFallback, source));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, CropDefinition> parseCrops(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, CropDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "crops", "Mục crops phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "crops." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field, "Định nghĩa crop phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, CROP_KEYS, source, field, issues);
            String seedRaw = asString(entry.get("seed_item"));
            if (seedRaw == null || seedRaw.isBlank()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field + ".seed_item", "Thiếu trường seed_item cho crop."));
                continue;
            }
            AssetId seedId = parseRefId(namespace, seedRaw, source, field + ".seed_item", issues);
            if (seedId == null) {
                continue;
            }
            Object stagesRaw = entry.get("stages");
            List<CropDefinition.CropStageSpec> stages = new ArrayList<>();
            if (!(stagesRaw instanceof List<?> stageList) || stageList.size() < 2) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field + ".stages", "Crop phải có ít nhất 2 stage."));
                continue;
            }
            for (int i = 0; i < stageList.size(); i++) {
                String sf = field + ".stages[" + i + "]";
                if (!(stageList.get(i) instanceof Map<?, ?> smRaw)) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, sf, "Mỗi stage phải là mapping."));
                    continue;
                }
                Map<String, Object> sm = (Map<String, Object>) smRaw;
                checkUnknownKeys(sm, CROP_STAGE_KEYS, source, sf, issues);
                String itemRaw = asString(sm.get("item"));
                if (itemRaw == null || itemRaw.isBlank()) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, sf + ".item", "Thiếu item hiển thị cho stage."));
                    continue;
                }
                AssetId stageItem = parseRefId(namespace, itemRaw, source, sf + ".item", issues);
                if (stageItem == null) {
                    continue;
                }
                double scale = sm.containsKey("scale") ? asDouble(sm.get("scale"), -1.0) : 1.0;
                if (!Double.isFinite(scale) || scale <= 0.0 || scale > 8.0) {
                    issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, sf + ".scale", "scale phải nằm trong (0, 8]: " + scale));
                    scale = 1.0;
                }
                stages.add(new CropDefinition.CropStageSpec(stageItem, scale));
            }
            if (stages.size() < 2) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field + ".stages", "Crop không đủ 2 stage hợp lệ."));
                continue;
            }
            List<String> soil = asStringList(entry.get("soil"));
            int minLight = entry.containsKey("min_light") ? asInt(entry.get("min_light"), -1) : 9;
            if (minLight < 0 || minLight > 15) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field + ".min_light", "min_light phải nằm trong [0, 15]: " + minLight));
                minLight = Math.max(0, Math.min(15, minLight));
            }
            int intervalTicks = entry.containsKey("grow_interval_ticks") ? asInt(entry.get("grow_interval_ticks"), 600) : 600;
            if (intervalTicks < 20) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field + ".grow_interval_ticks", "grow_interval_ticks phải >= 20."));
                intervalTicks = 20;
            }
            double growChance = entry.containsKey("grow_chance") ? asDouble(entry.get("grow_chance"), -1.0) : 0.35;
            if (!Double.isFinite(growChance) || growChance <= 0.0 || growChance > 1.0) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field + ".grow_chance", "grow_chance phải nằm trong (0, 1]: " + growChance));
                growChance = 0.35;
            }
            boolean boneMeal = asBoolean(entry.get("bone_meal"), true);
            int bmMin = entry.containsKey("bone_meal_min_steps") ? asInt(entry.get("bone_meal_min_steps"), 1) : 1;
            int bmMax = entry.containsKey("bone_meal_max_steps") ? asInt(entry.get("bone_meal_max_steps"), Math.max(1, bmMin)) : Math.max(2, bmMin);
            if (bmMin < 1 || bmMax < bmMin) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field, "bone_meal_min_steps/max_steps không hợp lệ (1 <= min <= max)."));
                bmMin = Math.max(1, bmMin);
                bmMax = Math.max(bmMin, bmMax);
            }
            boolean replants = asBoolean(entry.get("harvest_replants"), false);
            int replantStage = entry.containsKey("replant_stage") ? asInt(entry.get("replant_stage"), 0) : 0;
            if (replantStage < 0 || replantStage >= stages.size()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_CROP_INVALID, source, field + ".replant_stage", "replant_stage vượt số stage."));
                replantStage = 0;
            }
            List<BlockDropSpec> matureDrops = parseBlockDrops(entry.get("mature_drops"), source, field + ".mature_drops", issues);
            List<BlockDropSpec> immatureDrops = parseBlockDrops(entry.get("immature_drops"), source, field + ".immature_drops", issues);
            List<String> enabledWorlds = asStringList(entry.get("enabled_worlds"));
            List<String> disabledWorlds = asStringList(entry.get("disabled_worlds"));
            out.put(id, new CropDefinition(
                id, seedId, stages, soil, minLight, intervalTicks, growChance,
                boneMeal, bmMin, bmMax, replants, replantStage,
                matureDrops, immatureDrops, enabledWorlds, disabledWorlds, source
            ));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<AssetId, WorldGenPopulatorDefinition> parseWorldGen(
        String namespace, String source, Object raw,
        List<ValidationIssue> issues, Map<String, String> seenIds
    ) {
        Map<AssetId, WorldGenPopulatorDefinition> out = new LinkedHashMap<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof Map<?, ?> section)) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SCHEMA_INVALID, source, "worldgen", "Mục worldgen phải là mapping."));
            return out;
        }
        for (String key : sortedKeys(section)) {
            String field = "worldgen." + key;
            AssetId id = safeId(namespace, key, source, field, issues);
            if (id == null || !checkUniqueId(seenIds, id, source, field, issues)) {
                continue;
            }
            if (!(section.get(key) instanceof Map<?, ?> entryRaw)) {
                issues.add(ValidationIssue.error(ErrorCodes.E_WORLDGEN_INVALID, source, field, "Định nghĩa worldgen phải là mapping."));
                continue;
            }
            Map<String, Object> entry = (Map<String, Object>) entryRaw;
            checkUnknownKeys(entry, WORLDGEN_KEYS, source, field, issues);
            String kindRaw = asString(entry.get("kind"));
            WorldGenPopulatorDefinition.PopulatorKind kind;
            try {
                kind = kindRaw == null
                    ? WorldGenPopulatorDefinition.PopulatorKind.ORE
                    : WorldGenPopulatorDefinition.PopulatorKind.valueOf(kindRaw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                issues.add(ValidationIssue.error(ErrorCodes.E_WORLDGEN_INVALID, source, field + ".kind",
                    "Loại worldgen không hợp lệ: " + kindRaw + " (ORE|SURFACE|CAVE|TREE)"));
                continue;
            }
            String blockRaw = asString(entry.get("block"));
            if (blockRaw == null || blockRaw.isBlank()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_WORLDGEN_INVALID, source, field + ".block", "Thiếu trường block cho worldgen."));
                continue;
            }
            AssetId blockId = parseRefId(namespace, blockRaw, source, field + ".block", issues);
            if (blockId == null) {
                continue;
            }
            AssetId secondaryBlockId = null;
            String secRaw = asString(entry.get("secondary_block"));
            if (secRaw != null && !secRaw.isBlank()) {
                secondaryBlockId = parseRefId(namespace, secRaw, source, field + ".secondary_block", issues);
                if (secondaryBlockId == null) {
                    continue;
                }
            }
            int minY = entry.containsKey("min_y") ? asInt(entry.get("min_y"), -32) : -32;
            int maxY = entry.containsKey("max_y") ? asInt(entry.get("max_y"), 64) : 64;
            if (minY < -64 || maxY > 320 || minY > maxY) {
                issues.add(ValidationIssue.error(ErrorCodes.E_WORLDGEN_INVALID, source, field,
                    "Khoảng min_y..max_y không hợp lệ ([-64, 320] và min_y <= max_y): " + minY + ".." + maxY));
                minY = Math.max(-64, Math.min(minY, maxY));
                maxY = Math.min(320, Math.max(minY, maxY));
            }
            int veinSize = entry.containsKey("vein_size") ? asInt(entry.get("vein_size"), 4) : 4;
            if (veinSize < 1 || veinSize > 32) {
                issues.add(ValidationIssue.error(ErrorCodes.E_WORLDGEN_INVALID, source, field + ".vein_size", "vein_size phải nằm trong [1, 32]: " + veinSize));
                veinSize = Math.max(1, Math.min(32, veinSize));
            }
            int attempts = entry.containsKey("attempts_per_chunk") ? asInt(entry.get("attempts_per_chunk"), 2) : 2;
            if (attempts < 1 || attempts > 32) {
                issues.add(ValidationIssue.error(ErrorCodes.E_WORLDGEN_INVALID, source, field + ".attempts_per_chunk", "attempts_per_chunk phải nằm trong [1, 32]: " + attempts));
                attempts = Math.max(1, Math.min(32, attempts));
            }
            double chance = entry.containsKey("chance") ? asDouble(entry.get("chance"), -1.0) : 1.0;
            if (!Double.isFinite(chance) || chance <= 0.0 || chance > 1.0) {
                issues.add(ValidationIssue.error(ErrorCodes.E_WORLDGEN_INVALID, source, field + ".chance", "chance phải nằm trong (0, 1]: " + chance));
                chance = 1.0;
            }
            List<String> replaceMats = asStringList(entry.get("replace_materials"));
            List<String> surfaceMats = asStringList(entry.get("surface_materials"));
            List<String> biomes = asStringList(entry.get("biomes"));
            List<String> enabledWorlds = asStringList(entry.get("enabled_worlds"));
            List<String> disabledWorlds = asStringList(entry.get("disabled_worlds"));
            long salt = asLong(entry.get("salt"), 0L);
            out.put(id, new WorldGenPopulatorDefinition(
                id, kind, blockId, secondaryBlockId, minY, maxY, veinSize, attempts, chance,
                replaceMats, surfaceMats, biomes, enabledWorlds, disabledWorlds, salt, source
            ));
        }
        return out;
    }

    private void verifyOptionalTexture(
        Path packDir, String texture, String source, String field, AssetId id, List<ValidationIssue> issues
    ) {
        if (texture == null || texture.isBlank()) {
            return;
        }
        if (!validateAssetPath(texture, source, field, issues)) {
            return;
        }
        Path png = resolveSafe(packDir, "textures/" + texture + ".png");
        if (png == null || !Files.isRegularFile(png)) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_TEXTURE_MISSING, source, field,
                "Không tìm thấy textures/" + texture + ".png cho " + id.asString()
            ));
        }
    }

    private boolean checkUniqueId(
        Map<String, String> seen, AssetId id, String source, String field, List<ValidationIssue> issues
    ) {
        String existing = seen.putIfAbsent(id.asString(), source);
        if (existing != null) {
            issues.add(ValidationIssue.error(
                ErrorCodes.E_ID_DUPLICATE, source, field,
                "Trùng ID " + id.asString() + " (đã khai báo tại " + existing + ")"
            ));
            return false;
        }
        return true;
    }

    private static void checkUnknownKeys(
        Map<String, Object> map, Set<String> allowed, String source, String prefix, List<ValidationIssue> issues
    ) {
        for (String key : map.keySet()) {
            if (!allowed.contains(key)) {
                String field = prefix.isEmpty() ? key : prefix + "." + key;
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_UNKNOWN_FIELD, source, field,
                    "Trường không được hỗ trợ: " + field
                ));
            }
        }
    }

    private static AssetId safeId(String namespace, String path, String source, String field, List<ValidationIssue> issues) {
        try {
            return AssetId.of(namespace, path);
        } catch (IllegalArgumentException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_ID_INVALID, source, field, "ID không hợp lệ: " + ex.getMessage()));
            return null;
        }
    }

    private static AssetId parseRefId(String defaultNs, String raw, String source, String field, List<ValidationIssue> issues) {
        try {
            return raw.contains(":") ? AssetId.parse(raw) : AssetId.of(defaultNs, raw);
        } catch (IllegalArgumentException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_ID_INVALID, source, field, "Tham chiếu ID không hợp lệ: " + raw));
            return null;
        }
    }

    private static boolean validateAssetPath(String relPath, String source, String field, List<ValidationIssue> issues) {
        try {
            AssetId.of("minecraft", relPath);
            return true;
        } catch (IllegalArgumentException ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_ID_INVALID, source, field, "Đường dẫn tài nguyên không hợp lệ: " + relPath));
            return false;
        }
    }

    private static boolean isValidNamespace(String ns) {
        try {
            AssetId.of(ns, "check");
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public static Path resolveSafe(Path root, String relativePath) {
        if (root == null || relativePath == null || relativePath.isBlank()) {
            return null;
        }
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path resolved = normalizedRoot.resolve(relativePath).normalize();
        if (!resolved.startsWith(normalizedRoot)) {
            return null;
        }
        return resolved;
    }

    private static List<String> sortedKeys(Map<?, ?> map) {
        List<String> keys = new ArrayList<>();
        for (Object k : map.keySet()) {
            if (k != null) {
                keys.add(String.valueOf(k));
            }
        }
        keys.sort(String::compareTo);
        return keys;
    }

    private static String asString(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static List<String> asStringList(Object o) {
        if (!(o instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item != null) {
                out.add(String.valueOf(item));
            }
        }
        return out;
    }

    private static int asInt(Object o, int fallback) {
        if (o instanceof Number n) {
            return n.intValue();
        }
        if (o instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static long asLong(Object o, long fallback) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        if (o instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static double asDouble(Object o, double fallback) {
        if (o instanceof Number n) {
            return n.doubleValue();
        }
        if (o instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static boolean asBoolean(Object o, boolean fallback) {
        if (o instanceof Boolean b) {
            return b;
        }
        if (o instanceof String s) {
            return Boolean.parseBoolean(s.trim());
        }
        return fallback;
    }
}
