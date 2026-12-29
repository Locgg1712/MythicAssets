package dev.mythicassets.core.bbmodel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import dev.mythicassets.core.loader.PackLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Parses the published Blockbench {@code .bbmodel} JSON subset into a {@link BbModelDocument}.
 * Unsupported constructs (meshes, locators, Molang expressions) are collected as warnings
 * rather than crashing or silently vanishing.
 */
public final class BbModelParser {

    private static final String BASE64_PNG_PREFIX = "data:image/png;base64,";
    private static final List<String> FACE_ORDER = List.of("north", "east", "south", "west", "up", "down");

    public record ParseResult(BbModelDocument document, List<String> errors) {
        public ParseResult {
            errors = errors == null ? List.of() : List.copyOf(errors);
        }

        public boolean isOk() {
            return document != null && errors.isEmpty();
        }
    }

    private BbModelParser() {
    }

    public static ParseResult parse(String json, Path packDir, String sourceLabel) {
        String label = (sourceLabel == null || sourceLabel.isBlank()) ? "model.bbmodel" : sourceLabel;
        if (json == null || json.isBlank()) {
            return new ParseResult(null, List.of(label + ": File .bbmodel trống."));
        }
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                return new ParseResult(null, List.of(label + ": Gốc .bbmodel phải là JSON object."));
            }
            root = parsed.getAsJsonObject();
        } catch (JsonSyntaxException | IllegalStateException ex) {
            return new ParseResult(null, List.of(label + ": JSON .bbmodel không hợp lệ: " + ex.getMessage()));
        }

        List<String> errors = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();

        String modelName = getString(root, "name", "model");
        BbModelDocument.BbResolution resolution = parseResolution(root, label, errors);
        Map<String, BbModelDocument.BbCube> cubes = parseElements(root, resolution, unsupported);
        if (cubes.isEmpty()) {
            errors.add(label + ": Không tìm thấy khối cube hợp lệ nào trong .bbmodel.");
        }

        Map<String, BbModelDocument.BbBone> bonesByUuid = new LinkedHashMap<>();
        List<BbModelDocument.BbBone> rootBones = parseOutliner(root, cubes, bonesByUuid);
        List<BbModelDocument.BbTexture> textures = parseTextures(root, packDir, label, errors, unsupported);
        Map<String, BbModelDocument.BbAnimation> animations = parseAnimations(root, bonesByUuid, unsupported);

        if (!errors.isEmpty()) {
            return new ParseResult(null, errors);
        }
        BbModelDocument doc = new BbModelDocument(
            modelName, resolution, cubes, rootBones, textures, animations, unsupported
        );
        return new ParseResult(doc, List.of());
    }

    private static BbModelDocument.BbResolution parseResolution(JsonObject root, String label, List<String> errors) {
        if (!root.has("resolution") || !root.get("resolution").isJsonObject()) {
            return new BbModelDocument.BbResolution(16, 16);
        }
        JsonObject res = root.getAsJsonObject("resolution");
        int w = getInt(res, "width", 16);
        int h = getInt(res, "height", 16);
        if (w <= 0 || h <= 0) {
            errors.add(label + ": Độ phân giải texture phải > 0 (nhận " + w + "x" + h + ").");
            return new BbModelDocument.BbResolution(16, 16);
        }
        return new BbModelDocument.BbResolution(w, h);
    }

    private static Map<String, BbModelDocument.BbCube> parseElements(
        JsonObject root,
        BbModelDocument.BbResolution resolution,
        List<String> unsupported
    ) {
        Map<String, BbModelDocument.BbCube> cubes = new LinkedHashMap<>();
        if (!root.has("elements") || !root.get("elements").isJsonArray()) {
            return cubes;
        }
        for (JsonElement el : root.getAsJsonArray("elements")) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject obj = el.getAsJsonObject();
            String type = getString(obj, "type", "cube").toLowerCase(Locale.ROOT);
            if (!"cube".equals(type)) {
                String elemName = getString(obj, "name", type);
                unsupported.add("Bỏ qua phần tử chưa hỗ trợ type='" + type + "' ('" + elemName + "').");
                continue;
            }
            String uuid = getString(obj, "uuid", UUID.nameUUIDFromBytes(
                getString(obj, "name", "cube_" + cubes.size()).getBytes(java.nio.charset.StandardCharsets.UTF_8)
            ).toString());
            String name = getString(obj, "name", "cube");
            double[] from = readVec3(obj.get("from"), 0.0, null, null);
            double[] to = readVec3(obj.get("to"), 1.0, null, null);
            double[] origin = readVec3(obj.get("origin"), 0.0, null, null);
            double[] rotation = readVec3(obj.get("rotation"), 0.0, null, null);

            Map<String, BbModelDocument.BbFace> faces = new LinkedHashMap<>();
            if (obj.has("faces") && obj.get("faces").isJsonObject()) {
                JsonObject fObj = obj.getAsJsonObject("faces");
                for (String faceName : FACE_ORDER) {
                    if (!fObj.has(faceName) || !fObj.get(faceName).isJsonObject()) {
                        continue;
                    }
                    JsonObject face = fObj.getAsJsonObject(faceName);
                    int texIndex = getInt(face, "texture", 0);
                    double[] uv = new double[] {0, 0, resolution.width(), resolution.height()};
                    if (face.has("uv") && face.get("uv").isJsonArray()) {
                        JsonArray uvArr = face.getAsJsonArray("uv");
                        for (int i = 0; i < Math.min(4, uvArr.size()); i++) {
                            uv[i] = readNumber(uvArr.get(i), uv[i], null, null);
                        }
                    }
                    faces.put(faceName, new BbModelDocument.BbFace(uv, Math.max(0, texIndex)));
                }
            }
            cubes.put(uuid, new BbModelDocument.BbCube(uuid, name, from, to, origin, rotation, faces));
        }
        return cubes;
    }

    private static List<BbModelDocument.BbBone> parseOutliner(
        JsonObject root,
        Map<String, BbModelDocument.BbCube> cubes,
        Map<String, BbModelDocument.BbBone> bonesByUuid
    ) {
        List<BbModelDocument.BbBone> roots = new ArrayList<>();
        List<String> looseCubeUuids = new ArrayList<>();
        if (root.has("outliner") && root.get("outliner").isJsonArray()) {
            for (JsonElement entry : root.getAsJsonArray("outliner")) {
                if (entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isString()) {
                    String cubeId = entry.getAsString();
                    if (cubes.containsKey(cubeId)) {
                        looseCubeUuids.add(cubeId);
                    }
                } else if (entry.isJsonObject()) {
                    BbModelDocument.BbBone bone = parseBone(entry.getAsJsonObject(), cubes, bonesByUuid);
                    roots.add(bone);
                }
            }
        }
        if (!looseCubeUuids.isEmpty() || roots.isEmpty()) {
            List<String> ids = looseCubeUuids.isEmpty() ? new ArrayList<>(cubes.keySet()) : looseCubeUuids;
            BbModelDocument.BbBone synthetic = new BbModelDocument.BbBone(
                "__root__", "root", new double[] {0, 0, 0}, new double[] {0, 0, 0}, ids, List.of()
            );
            bonesByUuid.putIfAbsent(synthetic.uuid(), synthetic);
            roots.add(0, synthetic);
        }
        return roots;
    }

    private static BbModelDocument.BbBone parseBone(
        JsonObject obj,
        Map<String, BbModelDocument.BbCube> cubes,
        Map<String, BbModelDocument.BbBone> bonesByUuid
    ) {
        String uuid = getString(obj, "uuid", "bone_" + bonesByUuid.size());
        String name = getString(obj, "name", "bone_" + bonesByUuid.size());
        double[] origin = readVec3(obj.get("origin"), 0.0, null, null);
        double[] rotation = readVec3(obj.get("rotation"), 0.0, null, null);
        List<String> cubeUuids = new ArrayList<>();
        List<BbModelDocument.BbBone> children = new ArrayList<>();
        if (obj.has("children") && obj.get("children").isJsonArray()) {
            for (JsonElement child : obj.getAsJsonArray("children")) {
                if (child.isJsonPrimitive() && child.getAsJsonPrimitive().isString()) {
                    String cubeId = child.getAsString();
                    if (cubes.containsKey(cubeId)) {
                        cubeUuids.add(cubeId);
                    }
                } else if (child.isJsonObject()) {
                    children.add(parseBone(child.getAsJsonObject(), cubes, bonesByUuid));
                }
            }
        }
        BbModelDocument.BbBone bone = new BbModelDocument.BbBone(uuid, name, origin, rotation, cubeUuids, children);
        bonesByUuid.put(bone.uuid(), bone);
        return bone;
    }

    private static List<BbModelDocument.BbTexture> parseTextures(
        JsonObject root,
        Path packDir,
        String label,
        List<String> errors,
        List<String> unsupported
    ) {
        List<BbModelDocument.BbTexture> textures = new ArrayList<>();
        if (!root.has("textures") || !root.get("textures").isJsonArray()) {
            return textures;
        }
        int idx = 0;
        for (JsonElement el : root.getAsJsonArray("textures")) {
            if (!el.isJsonObject()) {
                idx++;
                continue;
            }
            JsonObject obj = el.getAsJsonObject();
            String name = getString(obj, "name", "tex_" + idx);
            String source = getString(obj, "source", "");
            String relPath = getString(obj, "relative_path", "");
            if (relPath.isBlank()) {
                relPath = getString(obj, "path", "");
            }

            if (source.startsWith(BASE64_PNG_PREFIX)) {
                String b64 = source.substring(BASE64_PNG_PREFIX.length()).trim();
                try {
                    byte[] decoded = Base64.getDecoder().decode(b64);
                    textures.add(new BbModelDocument.BbTexture(idx, name, decoded, "embedded:" + name));
                } catch (IllegalArgumentException ex) {
                    errors.add(label + ": Texture base64 không hợp lệ cho '" + name + "'.");
                }
            } else if (!relPath.isBlank()) {
                if (packDir == null) {
                    unsupported.add("Texture ngoài '" + relPath + "' chưa được đọc (thiếu thư mục pack).");
                } else {
                    Path safe = PackLoader.resolveSafe(packDir, relPath);
                    if (safe == null) {
                        errors.add(label + ": Đường dẫn texture không an toàn: " + relPath);
                    } else if (!Files.isRegularFile(safe)) {
                        errors.add(label + ": Không tìm thấy texture ngoài: " + relPath);
                    } else {
                        try {
                            textures.add(new BbModelDocument.BbTexture(idx, name, Files.readAllBytes(safe), relPath));
                        } catch (IOException ex) {
                            errors.add(label + ": Không thể đọc texture '" + relPath + "': " + ex.getMessage());
                        }
                    }
                }
            } else if (!source.isBlank()) {
                unsupported.add("Định dạng texture source chưa hỗ trợ cho '" + name + "'.");
            }
            idx++;
        }
        return textures;
    }

    private static Map<String, BbModelDocument.BbAnimation> parseAnimations(
        JsonObject root,
        Map<String, BbModelDocument.BbBone> bonesByUuid,
        List<String> unsupported
    ) {
        Map<String, BbModelDocument.BbAnimation> anims = new LinkedHashMap<>();
        if (!root.has("animations") || !root.get("animations").isJsonArray()) {
            return anims;
        }
        for (JsonElement el : root.getAsJsonArray("animations")) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject obj = el.getAsJsonObject();
            String animName = getString(obj, "name", "anim_" + anims.size());
            String loopRaw = getString(obj, "loop", "once").toLowerCase(Locale.ROOT);
            BbModelDocument.LoopMode loopMode = switch (loopRaw) {
                case "loop" -> BbModelDocument.LoopMode.LOOP;
                case "hold" -> BbModelDocument.LoopMode.HOLD;
                default -> BbModelDocument.LoopMode.ONCE;
            };
            double length = readNumber(obj.get("length"), 0.0, null, null);
            Map<String, List<BbModelDocument.BbKeyframe>> boneKeyframes = new LinkedHashMap<>();

            if (obj.has("animators") && obj.get("animators").isJsonObject()) {
                JsonObject animators = obj.getAsJsonObject("animators");
                for (Map.Entry<String, JsonElement> entry : animators.entrySet()) {
                    if (!entry.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonObject animatorObj = entry.getValue().getAsJsonObject();
                    String boneKey = entry.getKey();
                    BbModelDocument.BbBone resolvedBone = bonesByUuid.get(boneKey);
                    String boneName = resolvedBone != null ? resolvedBone.name() : getString(animatorObj, "name", boneKey);
                    if (!animatorObj.has("keyframes") || !animatorObj.get("keyframes").isJsonArray()) {
                        continue;
                    }
                    List<BbModelDocument.BbKeyframe> kfs = new ArrayList<>();
                    for (JsonElement kfEl : animatorObj.getAsJsonArray("keyframes")) {
                        if (!kfEl.isJsonObject()) {
                            continue;
                        }
                        JsonObject kfObj = kfEl.getAsJsonObject();
                        String channel = getString(kfObj, "channel", "rotation").toLowerCase(Locale.ROOT);
                        double time = readNumber(kfObj.get("time"), 0.0, null, null);
                        String interp = getString(kfObj, "interpolation", "linear").toLowerCase(Locale.ROOT);
                        double defaultFill = ("scale".equals(channel) || "visibility".equals(channel)) ? 1.0 : 0.0;
                        double[] val = new double[] {defaultFill, defaultFill, defaultFill};
                        if (kfObj.has("data_points") && kfObj.get("data_points").isJsonArray()) {
                            JsonArray dps = kfObj.getAsJsonArray("data_points");
                            if (!dps.isEmpty() && dps.get(0).isJsonObject()) {
                                JsonObject dp = dps.get(0).getAsJsonObject();
                                String ctx = animName + "." + boneName + "." + channel + "@" + time;
                                val[0] = readNumber(dp.get("x"), defaultFill, unsupported, ctx + ".x");
                                val[1] = readNumber(dp.get("y"), defaultFill, unsupported, ctx + ".y");
                                val[2] = readNumber(dp.get("z"), defaultFill, unsupported, ctx + ".z");
                            }
                        }
                        kfs.add(new BbModelDocument.BbKeyframe(time, channel, val, interp));
                        if (time > length) {
                            length = time;
                        }
                    }
                    kfs.sort(Comparator.comparingDouble(BbModelDocument.BbKeyframe::timeSeconds)
                        .thenComparing(BbModelDocument.BbKeyframe::channel));
                    boneKeyframes.put(boneName, kfs);
                }
            }
            anims.put(animName, new BbModelDocument.BbAnimation(animName, loopMode, length, boneKeyframes));
        }
        return anims;
    }

    private static double[] readVec3(JsonElement el, double fill, List<String> unsupported, String ctx) {
        double[] out = new double[] {fill, fill, fill};
        if (el == null || !el.isJsonArray()) {
            return out;
        }
        JsonArray arr = el.getAsJsonArray();
        for (int i = 0; i < Math.min(3, arr.size()); i++) {
            out[i] = readNumber(arr.get(i), fill, unsupported, ctx == null ? null : ctx + "[" + i + "]");
        }
        return out;
    }

    private static double readNumber(JsonElement el, double fallback, List<String> unsupported, String ctx) {
        if (el == null || el.isJsonNull()) {
            return fallback;
        }
        if (el.isJsonPrimitive()) {
            if (el.getAsJsonPrimitive().isNumber()) {
                double v = el.getAsDouble();
                return Double.isFinite(v) ? v : fallback;
            }
            String s = el.getAsString().trim();
            if (s.isEmpty()) {
                return fallback;
            }
            try {
                double v = Double.parseDouble(s);
                return Double.isFinite(v) ? v : fallback;
            } catch (NumberFormatException ignored) {
                if (unsupported != null && ctx != null) {
                    unsupported.add("Biểu thức Molang chưa hỗ trợ '" + s + "' tại " + ctx + " (tạm dùng " + fallback + ").");
                }
                return fallback;
            }
        }
        return fallback;
    }

    private static String getString(JsonObject obj, String key, String fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return fallback;
        }
        JsonElement el = obj.get(key);
        return el.isJsonPrimitive() ? el.getAsString() : fallback;
    }

    private static int getInt(JsonObject obj, String key, int fallback) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return fallback;
        }
        JsonElement el = obj.get(key);
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
            return el.getAsInt();
        }
        return fallback;
    }
}
