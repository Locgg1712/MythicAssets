package dev.mythicassets.core.zip;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ValidationIssue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Merges {@code assets/<namespace>/sounds.json} per event key, preserving exact event IDs
 * (including underscores such as {@code shadowmancer:shadow_burst_cast}).
 */
public final class SoundsJsonMerger {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Map<String, Map<String, JsonElement>> byNamespace = new TreeMap<>();
    private final Map<String, Map<String, String>> sourcesByNamespace = new TreeMap<>();

    public void merge(String namespace, byte[] soundsJsonBytes, String source, List<ValidationIssue> issues) {
        JsonObject obj;
        try {
            JsonElement parsed = JsonParser.parseString(new String(soundsJsonBytes, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                issues.add(ValidationIssue.error(ErrorCodes.E_SOUND_CONFLICT, source, "sounds.json", "sounds.json phải là JSON object."));
                return;
            }
            obj = parsed.getAsJsonObject();
        } catch (Exception ex) {
            issues.add(ValidationIssue.error(ErrorCodes.E_SOUND_CONFLICT, source, "sounds.json", "Lỗi parse sounds.json: " + ex.getMessage()));
            return;
        }
        merge(namespace, obj, source, issues);
    }

    public void merge(String namespace, JsonObject obj, String source, List<ValidationIssue> issues) {
        Map<String, JsonElement> events = byNamespace.computeIfAbsent(namespace, k -> new TreeMap<>());
        Map<String, String> sources = sourcesByNamespace.computeIfAbsent(namespace, k -> new TreeMap<>());

        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            String eventName = entry.getKey();
            JsonElement value = entry.getValue();
            if (!events.containsKey(eventName)) {
                events.put(eventName, value.deepCopy());
                sources.put(eventName, source);
                continue;
            }
            JsonElement existing = events.get(eventName);
            if (!existing.equals(value)) {
                issues.add(ValidationIssue.error(
                    ErrorCodes.E_SOUND_CONFLICT,
                    source,
                    "sounds.json." + namespace + ":" + eventName,
                    "Xung đột định nghĩa âm thanh '" + namespace + ":" + eventName + "' giữa "
                        + sources.get(eventName) + " và " + source
                ));
            }
        }
    }

    public Map<String, byte[]> emitFiles() {
        Map<String, byte[]> files = new TreeMap<>();
        for (Map.Entry<String, Map<String, JsonElement>> nsEntry : byNamespace.entrySet()) {
            String ns = nsEntry.getKey();
            JsonObject root = new JsonObject();
            for (Map.Entry<String, JsonElement> ev : nsEntry.getValue().entrySet()) {
                root.add(ev.getKey(), ev.getValue());
            }
            files.put("assets/" + ns + "/sounds.json", GSON.toJson(root).getBytes(StandardCharsets.UTF_8));
        }
        return files;
    }
}
