package dev.capsulearena.combat;

import com.google.gson.JsonParser;
import dev.capsulearena.content.ContentIdentity;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Literal CSkill+0x46B visual mode types loaded from skill_materials.json for server and client consumers. */
public final class SourceSkillVisualTypes {
    private static final Map<Integer, Integer> TYPES = load();

    private SourceSkillVisualTypes() {}

    public static int visualTypeRaw(int skillId) {
        return TYPES.getOrDefault(skillId, -1);
    }

    private static Map<Integer, Integer> load() {
        String path = ("assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root()
                + "/runtime/skill_materials.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing source skill material carrier");
            var root = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 1
                    || !dev.capsulearena.content.RuntimeTableIdentity.wellFormed(root.get("sourceExeSha256").getAsString()))
                throw new IllegalStateException("skill material source identity differs");
            var types = new HashMap<Integer, Integer>();
            for (var e : root.getAsJsonObject("profiles").entrySet()) {
                var p = e.getValue().getAsJsonObject();
                int id = Integer.parseInt(e.getKey());
                if (p.get("skillId").getAsInt() != id) throw new IllegalStateException("skill material id differs");
                types.put(id, p.get("visualTypeRaw").getAsInt());
            }
            return Map.copyOf(types);
        } catch (Exception e) {
            throw new IllegalStateException("source skill materials unavailable", e);
        }
    }
}
