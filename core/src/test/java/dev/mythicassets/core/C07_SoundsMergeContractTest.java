package dev.mythicassets.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mythicassets.core.model.ErrorCodes;
import dev.mythicassets.core.model.ValidationIssue;
import dev.mythicassets.core.zip.SoundsJsonMerger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("contract")
class C07_SoundsMergeContractTest {

    @Test
    void preservesUnderscoreEventIdsAndDetectsConflicts() {
        SoundsJsonMerger merger = new SoundsJsonMerger();
        List<ValidationIssue> issues = new ArrayList<>();

        byte[] s1 = "{\"shadow_burst_cast\":{\"sounds\":[{\"name\":\"shadowmancer:cast1\"}]}}".getBytes(StandardCharsets.UTF_8);
        byte[] s1Same = "{\"shadow_burst_cast\":{\"sounds\":[{\"name\":\"shadowmancer:cast1\"}]}}".getBytes(StandardCharsets.UTF_8);
        byte[] s2Conflict = "{\"shadow_burst_cast\":{\"sounds\":[{\"name\":\"shadowmancer:cast_other\"}]}}".getBytes(StandardCharsets.UTF_8);

        merger.merge("shadowmancer", s1, "packs/shadowmancer", issues);
        merger.merge("shadowmancer", s1Same, "imports/bm.zip", issues);
        assertTrue(issues.isEmpty());

        Map<String, byte[]> out = merger.emitFiles();
        String jsonStr = new String(out.get("assets/shadowmancer/sounds.json"), StandardCharsets.UTF_8);
        JsonObject parsed = JsonParser.parseString(jsonStr).getAsJsonObject();
        assertTrue(parsed.has("shadow_burst_cast"));
        assertEquals("shadowmancer:cast1", parsed.getAsJsonObject("shadow_burst_cast")
            .getAsJsonArray("sounds").get(0).getAsJsonObject().get("name").getAsString());

        merger.merge("shadowmancer", s2Conflict, "imports/other.zip", issues);
        assertEquals(1, issues.size());
        assertEquals(ErrorCodes.E_SOUND_CONFLICT, issues.get(0).code());
        assertTrue(issues.get(0).message().contains("shadowmancer:shadow_burst_cast"));
    }
}
