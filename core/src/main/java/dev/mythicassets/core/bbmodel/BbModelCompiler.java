package dev.mythicassets.core.bbmodel;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.mythicassets.core.model.AssetId;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Deterministically compiles a parsed {@link BbModelDocument} into Minecraft resource pack
 * texture PNGs, per-bone item model JSONs, and 1.21.4+/26.x {@code items/*.json} definitions.
 */
public final class BbModelCompiler {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record CompileOutput(
        Map<String, byte[]> files,
        Map<String, String> boneItemModels,
        java.util.List<String> warnings
    ) {
        public CompileOutput(Map<String, byte[]> files, Map<String, String> boneItemModels) {
            this(files, boneItemModels, java.util.List.of());
        }

        public CompileOutput {
            files = files == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(files));
            boneItemModels = boneItemModels == null
                ? Map.of()
                : Collections.unmodifiableMap(new TreeMap<>(boneItemModels));
            warnings = warnings == null ? java.util.List.of() : java.util.List.copyOf(warnings);
        }
    }

    private BbModelCompiler() {
    }

    public static CompileOutput compile(AssetId modelId, BbModelDocument doc) {
        return compile(modelId, doc, 1.0);
    }

    public static CompileOutput compile(AssetId modelId, BbModelDocument doc, double scale) {
        Objects.requireNonNull(modelId, "modelId");
        Objects.requireNonNull(doc, "doc");
        double effectiveScale = (Double.isFinite(scale) && scale > 0.0) ? scale : 1.0;

        Map<String, byte[]> files = new TreeMap<>();
        Map<String, String> boneItemModels = new TreeMap<>();
        Map<String, Integer> slugCounts = new HashMap<>();
        java.util.List<String> warnings = new java.util.ArrayList<>();

        String ns = modelId.namespace();
        String basePath = modelId.path();

        Map<Integer, String> textureKeys = new TreeMap<>();
        for (BbModelDocument.BbTexture tex : doc.textures()) {
            if (tex.pngBytes().length == 0) {
                continue;
            }
            String texKey = ns + ":bb/" + basePath + "/tex_" + tex.index();
            String texPath = "assets/" + ns + "/textures/bb/" + basePath + "/tex_" + tex.index() + ".png";
            files.put(texPath, tex.pngBytes());
            textureKeys.put(tex.index(), texKey);
        }

        for (BbModelDocument.BbBone bone : doc.rootBones()) {
            compileBoneRecursive(bone, ns, basePath, doc, effectiveScale, textureKeys, slugCounts, files, boneItemModels, warnings);
        }
        return new CompileOutput(files, boneItemModels, warnings);
    }

    private static void compileBoneRecursive(
        BbModelDocument.BbBone bone,
        String ns,
        String basePath,
        BbModelDocument doc,
        double scale,
        Map<Integer, String> textureKeys,
        Map<String, Integer> slugCounts,
        Map<String, byte[]> files,
        Map<String, String> boneItemModels,
        java.util.List<String> warnings
    ) {
        if (!bone.cubeUuids().isEmpty()) {
            String boneKey = uniqueSlug(bone.name(), slugCounts);
            String modelKey = ns + ":bb/" + basePath + "/" + boneKey;
            String modelJsonPath = "assets/" + ns + "/models/bb/" + basePath + "/" + boneKey + ".json";
            String itemJsonPath = "assets/" + ns + "/items/bb/" + basePath + "/" + boneKey + ".json";

            JsonObject modelJson = buildBoneModelJson(bone, doc, scale, textureKeys, warnings);
            files.put(modelJsonPath, GSON.toJson(modelJson).getBytes(StandardCharsets.UTF_8));

            JsonObject itemJson = new JsonObject();
            JsonObject modelRef = new JsonObject();
            modelRef.addProperty("type", "minecraft:model");
            modelRef.addProperty("model", modelKey);
            itemJson.add("model", modelRef);
            files.put(itemJsonPath, GSON.toJson(itemJson).getBytes(StandardCharsets.UTF_8));

            boneItemModels.put(bone.name(), modelKey);
        }
        for (BbModelDocument.BbBone child : bone.children()) {
            compileBoneRecursive(child, ns, basePath, doc, scale, textureKeys, slugCounts, files, boneItemModels, warnings);
        }
    }

    private static JsonObject buildBoneModelJson(
        BbModelDocument.BbBone bone,
        BbModelDocument doc,
        double scale,
        Map<Integer, String> textureKeys,
        java.util.List<String> warnings
    ) {
        JsonObject root = new JsonObject();
        JsonArray texSize = new JsonArray();
        texSize.add(doc.resolution().width());
        texSize.add(doc.resolution().height());
        root.add("texture_size", texSize);

        JsonObject texturesObj = new JsonObject();
        for (Map.Entry<Integer, String> e : textureKeys.entrySet()) {
            texturesObj.addProperty(String.valueOf(e.getKey()), e.getValue());
        }
        if (!textureKeys.isEmpty()) {
            String firstKey = textureKeys.values().iterator().next();
            texturesObj.addProperty("particle", firstKey);
        }
        root.add("textures", texturesObj);

        double[] pivot = bone.origin();
        JsonArray elements = new JsonArray();
        for (String cubeUuid : bone.cubeUuids()) {
            BbModelDocument.BbCube cube = doc.cubes().get(cubeUuid);
            if (cube == null) {
                continue;
            }
            elements.add(buildElementJson(bone.name(), cube, pivot, scale, doc.resolution(), textureKeys, warnings));
        }
        root.add("elements", elements);
        return root;
    }

    private static JsonObject buildElementJson(
        String boneName,
        BbModelDocument.BbCube cube,
        double[] pivot,
        double scale,
        BbModelDocument.BbResolution resolution,
        Map<Integer, String> textureKeys,
        java.util.List<String> warnings
    ) {
        JsonObject el = new JsonObject();
        double[] rawFrom = cube.from();
        double[] rawTo = cube.to();
        double[] from = new double[3];
        double[] to = new double[3];
        for (int i = 0; i < 3; i++) {
            double a = (rawFrom[i] - pivot[i]) * scale + 8.0;
            double b = (rawTo[i] - pivot[i]) * scale + 8.0;
            from[i] = clampModelCoord(Math.min(a, b), boneName, "from[" + i + "]", warnings);
            to[i] = clampModelCoord(Math.max(a, b), boneName, "to[" + i + "]", warnings);
        }
        el.add("from", vec3Json(from));
        el.add("to", vec3Json(to));
        JsonObject rotationObj = buildCubeRotationJson(boneName, cube, pivot, scale, warnings);
        if (rotationObj != null) {
            el.add("rotation", rotationObj);
        }

        JsonObject facesObj = new JsonObject();
        for (Map.Entry<String, BbModelDocument.BbFace> fe : cube.faces().entrySet()) {
            JsonObject f = new JsonObject();
            double[] rawUv = fe.getValue().uv();
            JsonArray uvArr = new JsonArray();
            uvArr.add(round(rawUv[0] * 16.0 / resolution.width()));
            uvArr.add(round(rawUv[1] * 16.0 / resolution.height()));
            uvArr.add(round(rawUv[2] * 16.0 / resolution.width()));
            uvArr.add(round(rawUv[3] * 16.0 / resolution.height()));
            f.add("uv", uvArr);
            int texIdx = fe.getValue().textureIndex();
            String texRef = textureKeys.containsKey(texIdx)
                ? "#" + texIdx
                : (textureKeys.isEmpty() ? "#0" : "#" + textureKeys.keySet().iterator().next());
            f.addProperty("texture", texRef);
            facesObj.add(fe.getKey(), f);
        }
        el.add("faces", facesObj);
        return el;
    }

    static String uniqueSlug(String rawName, Map<String, Integer> slugCounts) {
        String base = rawName == null ? "bone" : rawName.trim().toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9_-]+", "_")
            .replaceAll("^_+|_+$", "");
        if (base.isEmpty()) {
            base = "bone";
        }
        int seen = slugCounts.merge(base, 1, Integer::sum);
        return seen == 1 ? base : base + "_" + seen;
    }

    private static JsonObject buildCubeRotationJson(
        String boneName,
        BbModelDocument.BbCube cube,
        double[] bonePivot,
        double scale,
        java.util.List<String> warnings
    ) {
        double[] rot = cube.rotation();
        double ax = Math.abs(rot[0]);
        double ay = Math.abs(rot[1]);
        double az = Math.abs(rot[2]);
        double maxAbs = Math.max(ax, Math.max(ay, az));
        if (maxAbs < 1e-4) {
            return null;
        }
        int nonZeroAxes = (ax > 1e-4 ? 1 : 0) + (ay > 1e-4 ? 1 : 0) + (az > 1e-4 ? 1 : 0);
        if (nonZeroAxes > 1 && warnings != null) {
            warnings.add("Bone '" + boneName + "' cube rotation has multiple axes; keeping dominant axis only.");
        }
        String axis;
        double angle;
        if (ax >= ay && ax >= az) {
            axis = "x";
            angle = rot[0];
        } else if (ay >= az) {
            axis = "y";
            angle = rot[1];
        } else {
            axis = "z";
            angle = rot[2];
        }
        double clampedAngle = round(Math.max(-45.0, Math.min(45.0, angle)));
        if (Math.abs(angle) > 45.0 && warnings != null) {
            warnings.add("Bone '" + boneName + "' cube rotation " + round(angle) + "° clamped to " + clampedAngle + "° (limit [-45, 45]).");
        }
        double[] rawOrigin = cube.origin();
        double[] origin = new double[3];
        for (int i = 0; i < 3; i++) {
            origin[i] = clampModelCoord((rawOrigin[i] - bonePivot[i]) * scale + 8.0, boneName, "origin[" + i + "]", warnings);
        }
        JsonObject obj = new JsonObject();
        obj.add("origin", vec3Json(origin));
        obj.addProperty("axis", axis);
        obj.addProperty("angle", clampedAngle);
        return obj;
    }

    private static double clampModelCoord(double v, String boneName, String field, java.util.List<String> warnings) {
        double clamped = round(Math.max(-16.0, Math.min(32.0, v)));
        if ((v < -16.0 || v > 32.0) && warnings != null) {
            warnings.add("Bone '" + boneName + "' " + field + "=" + round(v) + " clamped to " + clamped + " (limit [-16, 32]).");
        }
        return clamped;
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static JsonArray vec3Json(double[] v) {
        JsonArray arr = new JsonArray();
        arr.add(v[0]);
        arr.add(v[1]);
        arr.add(v[2]);
        return arr;
    }
}
