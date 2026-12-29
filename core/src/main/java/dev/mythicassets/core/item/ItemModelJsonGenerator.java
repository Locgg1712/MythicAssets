package dev.mythicassets.core.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.mythicassets.core.model.ItemDefinition;
import dev.mythicassets.core.model.ItemGraphicsSpec;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Generates Minecraft 1.21.4+ / 26.x {@code assets/<ns>/items/<path>.json} definitions
 * and auto-generated child model JSONs for stateful items (bow, crossbow, shield,
 * fishing rod, trident), separate 2D GUI icons, {@code oversized_in_gui}, and
 * {@code hand_animation_on_swap}.
 */
public final class ItemModelJsonGenerator {

    public record GeneratedItemAssets(
        JsonObject itemDefinitionJson,
        Map<String, JsonObject> generatedModels,
        Map<String, String> textureCopies
    ) {
    }

    private ItemModelJsonGenerator() {
    }

    public static GeneratedItemAssets generate(ItemDefinition item) {
        String ns = item.id().namespace();
        String path = item.id().path();
        ItemGraphicsSpec g = item.graphics();

        Map<String, JsonObject> generatedModels = new LinkedHashMap<>();
        Map<String, String> textureCopies = new LinkedHashMap<>();
        Map<String, String> resolvedStates = new LinkedHashMap<>();

        String parent = (g != null && g.parent() != null && !g.parent().isBlank())
            ? normalizeModelParent(g.parent())
            : defaultParentForMaterial(item.material());

        String baseModelKey = item.modelAssetKey().asString();

        if (g != null) {
            // Copy explicit model references for states
            for (Map.Entry<String, String> e : g.stateModels().entrySet()) {
                resolvedStates.put(e.getKey().toLowerCase(Locale.ROOT), qualifyKey(ns, stripExt(e.getValue(), ".json")));
            }
            // Generate models for stateTextures
            for (Map.Entry<String, String> e : g.stateTextures().entrySet()) {
                String state = e.getKey().toLowerCase(Locale.ROOT);
                String texRel = normalizeTexRel(e.getValue());
                String texKey = qualifyKey(ns, texRel);
                String stateModelRel = "item/" + path + ("normal".equals(state) ? "" : "_" + state);
                String stateModelKey = ns + ":" + stateModelRel;
                if (!resolvedStates.containsKey(state)) {
                    JsonObject modelObj = createSingleTextureModel(parent, texKey);
                    generatedModels.put("assets/" + ns + "/models/" + stateModelRel + ".json", modelObj);
                    resolvedStates.put(state, stateModelKey);
                }
                queueLocalTexture(ns, texKey, textureCopies);
            }
            // Generate base model from graphics.textures if no explicit normal state
            if (!resolvedStates.containsKey("normal") && !g.textures().isEmpty()) {
                String modelRel = "item/" + path;
                JsonObject modelObj = new JsonObject();
                modelObj.addProperty("parent", parent);
                JsonObject texObj = new JsonObject();
                for (Map.Entry<String, String> e : new TreeMap<>(g.textures()).entrySet()) {
                    String qualified = qualifyKey(ns, normalizeTexRel(e.getValue()));
                    texObj.addProperty(e.getKey(), qualified);
                    queueLocalTexture(ns, qualified, textureCopies);
                }
                modelObj.add("textures", texObj);
                generatedModels.put("assets/" + ns + "/models/" + modelRel + ".json", modelObj);
                baseModelKey = ns + ":" + modelRel;
                resolvedStates.put("normal", baseModelKey);
            }
        }

        if (!resolvedStates.containsKey("normal")) {
            if (item.texture() != null && !item.texture().isBlank()) {
                String texKey = ns + ":" + item.texture();
                queueLocalTexture(ns, texKey, textureCopies);
                baseModelKey = texKey;
            }
            resolvedStates.put("normal", baseModelKey);
        } else {
            baseModelKey = resolvedStates.get("normal");
        }

        JsonObject innerModel = buildInnerModel(item.material(), baseModelKey, resolvedStates);
        JsonObject rootModel = innerModel;

        if (g != null && g.icon() != null && !g.icon().isBlank()) {
            String iconRaw = normalizeTexRel(g.icon());
            String iconTexKey = qualifyKey(ns, iconRaw);
            String iconModelRel = "item/" + path + "_icon";
            String iconModelKey = ns + ":" + iconModelRel;
            generatedModels.put(
                "assets/" + ns + "/models/" + iconModelRel + ".json",
                createSingleTextureModel("minecraft:item/generated", iconTexKey)
            );
            queueLocalTexture(ns, iconTexKey, textureCopies);

            JsonObject select = new JsonObject();
            select.addProperty("type", "minecraft:select");
            select.addProperty("property", "minecraft:display_context");
            JsonArray cases = new JsonArray();
            JsonObject guiCase = new JsonObject();
            JsonArray when = new JsonArray();
            when.add("gui");
            when.add("ground");
            when.add("fixed");
            guiCase.add("when", when);
            guiCase.add("model", simpleModelRef(iconModelKey));
            cases.add(guiCase);
            select.add("cases", cases);
            select.add("fallback", innerModel);
            rootModel = select;
        }

        JsonObject itemJson = new JsonObject();
        itemJson.add("model", rootModel);
        if (g != null && g.oversizedInGui()) {
            itemJson.addProperty("oversized_in_gui", true);
        }
        if (g != null && Boolean.FALSE.equals(g.handAnimationOnSwap())) {
            itemJson.addProperty("hand_animation_on_swap", false);
        }

        return new GeneratedItemAssets(itemJson, generatedModels, textureCopies);
    }

    private static JsonObject buildInnerModel(String material, String normalModel, Map<String, String> states) {
        String mat = material == null ? "" : material.toUpperCase(Locale.ROOT);
        if ("BOW".equals(mat) && hasAny(states, "pulling_0", "pulling_1", "pulling_2")) {
            JsonObject cond = new JsonObject();
            cond.addProperty("type", "minecraft:condition");
            cond.addProperty("property", "minecraft:using_item");
            cond.add("on_true", buildPullRangeDispatch(normalModel, states));
            cond.add("on_false", simpleModelRef(normalModel));
            return cond;
        }
        if ("CROSSBOW".equals(mat) && hasAny(states, "pulling_0", "pulling_1", "pulling_2", "arrow", "rocket")) {
            JsonObject select = new JsonObject();
            select.addProperty("type", "minecraft:select");
            select.addProperty("property", "minecraft:charge_type");
            JsonArray cases = new JsonArray();
            if (states.containsKey("arrow")) {
                cases.add(selectCase("arrow", states.get("arrow")));
            }
            if (states.containsKey("rocket")) {
                cases.add(selectCase("rocket", states.get("rocket")));
            }
            select.add("cases", cases);
            if (hasAny(states, "pulling_0", "pulling_1", "pulling_2")) {
                JsonObject pulling = new JsonObject();
                pulling.addProperty("type", "minecraft:condition");
                pulling.addProperty("property", "minecraft:using_item");
                pulling.add("on_true", buildPullRangeDispatch(normalModel, states));
                pulling.add("on_false", simpleModelRef(normalModel));
                select.add("fallback", pulling);
            } else {
                select.add("fallback", simpleModelRef(normalModel));
            }
            return select;
        }
        if ("SHIELD".equals(mat) && states.containsKey("blocking")) {
            return conditionModel("minecraft:using_item", states.get("blocking"), normalModel);
        }
        if ("FISHING_ROD".equals(mat) && states.containsKey("cast")) {
            return conditionModel("minecraft:fishing_rod/cast", states.get("cast"), normalModel);
        }
        if ("TRIDENT".equals(mat) && states.containsKey("throwing")) {
            return conditionModel("minecraft:using_item", states.get("throwing"), normalModel);
        }
        return simpleModelRef(normalModel);
    }

    private static JsonObject buildPullRangeDispatch(String normalModel, Map<String, String> states) {
        JsonObject dispatch = new JsonObject();
        dispatch.addProperty("type", "minecraft:range_dispatch");
        dispatch.addProperty("property", "minecraft:use_duration");
        dispatch.addProperty("scale", 0.05);
        JsonArray entries = new JsonArray();
        if (states.containsKey("pulling_1")) {
            entries.add(rangeEntry(0.65, states.get("pulling_1")));
        }
        if (states.containsKey("pulling_2")) {
            entries.add(rangeEntry(0.9, states.get("pulling_2")));
        }
        dispatch.add("entries", entries);
        dispatch.add("fallback", simpleModelRef(states.getOrDefault("pulling_0", normalModel)));
        return dispatch;
    }

    private static JsonObject rangeEntry(double threshold, String modelKey) {
        JsonObject obj = new JsonObject();
        obj.addProperty("threshold", threshold);
        obj.add("model", simpleModelRef(modelKey));
        return obj;
    }

    private static JsonObject selectCase(String whenValue, String modelKey) {
        JsonObject obj = new JsonObject();
        obj.addProperty("when", whenValue);
        obj.add("model", simpleModelRef(modelKey));
        return obj;
    }

    private static JsonObject conditionModel(String property, String onTrueModel, String onFalseModel) {
        JsonObject cond = new JsonObject();
        cond.addProperty("type", "minecraft:condition");
        cond.addProperty("property", property);
        cond.add("on_true", simpleModelRef(onTrueModel));
        cond.add("on_false", simpleModelRef(onFalseModel));
        return cond;
    }

    private static JsonObject simpleModelRef(String modelKey) {
        JsonObject model = new JsonObject();
        model.addProperty("type", "minecraft:model");
        model.addProperty("model", modelKey);
        return model;
    }

    private static JsonObject createSingleTextureModel(String parent, String textureKey) {
        JsonObject model = new JsonObject();
        model.addProperty("parent", parent);
        JsonObject textures = new JsonObject();
        textures.addProperty("layer0", textureKey);
        model.add("textures", textures);
        return model;
    }

    private static boolean hasAny(Map<String, String> map, String... keys) {
        for (String k : keys) {
            if (map.containsKey(k)) {
                return true;
            }
        }
        return false;
    }

    private static String defaultParentForMaterial(String material) {
        if (material == null) {
            return "minecraft:item/generated";
        }
        return switch (material.toUpperCase(Locale.ROOT)) {
            case "BOW", "CROSSBOW", "FISHING_ROD" -> "minecraft:item/handheld";
            default -> "minecraft:item/generated";
        };
    }

    private static String normalizeModelParent(String raw) {
        String s = raw.trim().replace('\\', '/');
        return s.contains(":") ? s : "minecraft:" + s;
    }

    private static String normalizeTexRel(String raw) {
        String s = stripExt(raw.trim().replace('\\', '/'), ".png");
        while (s.startsWith("/")) {
            s = s.substring(1);
        }
        if (s.toLowerCase(Locale.ROOT).startsWith("textures/")) {
            s = s.substring("textures/".length());
        }
        return s;
    }

    private static String qualifyKey(String defaultNs, String raw) {
        String trimmed = raw.trim();
        return trimmed.contains(":") ? trimmed : defaultNs + ":" + trimmed;
    }

    private static void queueLocalTexture(String defaultNs, String qualifiedTexKey, Map<String, String> textureCopies) {
        if (qualifiedTexKey.startsWith(defaultNs + ":")) {
            String rel = qualifiedTexKey.substring(defaultNs.length() + 1);
            textureCopies.put("assets/" + defaultNs + "/textures/" + rel + ".png", "textures/" + rel + ".png");
        }
    }

    private static String stripExt(String path, String ext) {
        return path.toLowerCase(Locale.ROOT).endsWith(ext)
            ? path.substring(0, path.length() - ext.length())
            : path;
    }
}
