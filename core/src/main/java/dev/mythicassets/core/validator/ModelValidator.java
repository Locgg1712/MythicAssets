package dev.mythicassets.core.validator;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ValidationIssue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Validates model JSON syntax, detects parent inheritance cycles with exact chain reporting,
 * and checks non-vanilla texture references.
 */
public final class ModelValidator {

    private static final int UNVISITED = 0;
    private static final int VISITING = 1;
    private static final int DONE = 2;

    private ModelValidator() {
    }

    public static List<ValidationIssue> validate(
        Map<String, byte[]> entries,
        Map<String, String> entrySources,
        Set<String> availableTextureKeys
    ) {
        List<ValidationIssue> issues = new ArrayList<>();
        Map<String, String> parentGraph = new TreeMap<>();
        Map<String, String> modelSources = new HashMap<>();

        for (Map.Entry<String, byte[]> entry : new TreeMap<>(entries).entrySet()) {
            String path = entry.getKey();
            if (!isModelJson(path)) {
                continue;
            }
            String source = entrySources.getOrDefault(path, path);
            String modelKey = toResourceKey(path, "models/", ".json");
            if (modelKey == null) {
                continue;
            }
            modelSources.put(modelKey, source);

            String text = new String(entry.getValue(), StandardCharsets.UTF_8);
            JsonObject obj;
            try {
                JsonElement parsed = JsonParser.parseString(text);
                if (!parsed.isJsonObject()) {
                    issues.add(ValidationIssue.error(
                        ErrorCodes.E_MODEL_JSON_INVALID, source, path,
                        "Model JSON phải là một JSON object."
                    ));
                    continue;
                }
                obj = parsed.getAsJsonObject();
            } catch (JsonSyntaxException | IllegalStateException ex) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_MODEL_JSON_INVALID, source, path,
                    "Model JSON không hợp lệ: " + ex.getMessage()
                ));
                continue;
            }

            if (obj.has("parent") && obj.get("parent").isJsonPrimitive()) {
                String parent = normalizeKey(obj.get("parent").getAsString());
                if (!parent.startsWith("minecraft:")) {
                    parentGraph.put(modelKey, parent);
                }
            }

            if (obj.has("textures") && obj.get("textures").isJsonObject()) {
                JsonObject textures = obj.getAsJsonObject("textures");
                java.util.Set<String> atlasBuckets = new java.util.TreeSet<>();
                for (Map.Entry<String, JsonElement> tex : textures.entrySet()) {
                    if (!tex.getValue().isJsonPrimitive()) {
                        continue;
                    }
                    String ref = tex.getValue().getAsString();
                    if (ref.startsWith("#")) {
                        continue;
                    }
                    String texKey = normalizeKey(ref);
                    atlasBuckets.add(classifyAtlasBucket(texKey));
                    if (texKey.startsWith("minecraft:")) {
                        continue;
                    }
                    if (!availableTextureKeys.contains(texKey)) {
                        issues.add(ValidationIssue.error(
                            ErrorCodes.E_TEXTURE_MISSING, source, path + ".textures." + tex.getKey(),
                            "Model " + modelKey + " tham chiếu texture không tồn tại: " + texKey
                        ));
                    }
                }
                if (atlasBuckets.size() > 1) {
                    issues.add(ValidationIssue.warning(
                        ErrorCodes.W_MULTIPLE_ATLASES, source, path + ".textures",
                        "Model " + modelKey + " trộn nhiều atlas texture " + atlasBuckets
                            + " (có thể lỗi hiển thị trên Minecraft 1.21.11+ / 26.x)."
                    ));
                }
            }
        }

        // Cycle detection via DFS color marking
        Map<String, Integer> state = new HashMap<>();
        List<String> stack = new ArrayList<>();
        for (String modelKey : parentGraph.keySet()) {
            if (state.getOrDefault(modelKey, UNVISITED) == UNVISITED) {
                dfsDetectCycle(modelKey, parentGraph, modelSources, state, stack, issues);
            }
        }

        return issues;
    }

    private static String classifyAtlasBucket(String texKey) {
        int colon = texKey.indexOf(':');
        String rel = colon >= 0 ? texKey.substring(colon + 1) : texKey;
        if (rel.startsWith("gui/")) {
            return "gui";
        }
        if (rel.startsWith("entity/")) {
            return "entity";
        }
        if (rel.startsWith("painting/")) {
            return "paintings";
        }
        if (rel.startsWith("particle/")) {
            return "particles";
        }
        return "blocks_items";
    }

    private static void dfsDetectCycle(
        String node,
        Map<String, String> graph,
        Map<String, String> sources,
        Map<String, Integer> state,
        List<String> stack,
        List<ValidationIssue> issues
    ) {
        state.put(node, VISITING);
        stack.add(node);

        String next = graph.get(node);
        if (next != null) {
            int nextState = state.getOrDefault(next, UNVISITED);
            if (nextState == VISITING) {
                int idx = stack.indexOf(next);
                List<String> chain = new ArrayList<>(stack.subList(idx, stack.size()));
                chain.add(next);
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_MODEL_CYCLE,
                    sources.getOrDefault(node, node),
                    "parent",
                    "Phát hiện vòng lặp model cha: " + String.join(" -> ", chain)
                ));
            } else if (nextState == UNVISITED && graph.containsKey(next)) {
                dfsDetectCycle(next, graph, sources, state, stack, issues);
            }
        }

        stack.remove(stack.size() - 1);
        state.put(node, DONE);
    }

    public static boolean isModelJson(String path) {
        return path.startsWith("assets/") && path.contains("/models/") && path.endsWith(".json");
    }

    public static String toResourceKey(String zipPath, String segment, String suffix) {
        if (!zipPath.startsWith("assets/") || !zipPath.endsWith(suffix)) {
            return null;
        }
        String rest = zipPath.substring("assets/".length());
        int slash = rest.indexOf('/');
        if (slash <= 0) {
            return null;
        }
        String ns = rest.substring(0, slash);
        String afterNs = rest.substring(slash + 1);
        if (!afterNs.startsWith(segment)) {
            return null;
        }
        String rel = afterNs.substring(segment.length(), afterNs.length() - suffix.length());
        return ns + ":" + rel;
    }

    private static String normalizeKey(String raw) {
        String trimmed = raw.trim();
        return trimmed.contains(":") ? trimmed : "minecraft:" + trimmed;
    }
}
