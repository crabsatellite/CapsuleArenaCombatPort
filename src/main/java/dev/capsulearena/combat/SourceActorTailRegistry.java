package dev.capsulearena.combat;

import com.google.gson.JsonParser;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.PrivateContentStreams;
import dev.capsulearena.data.SourceSwordLightProfile;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Actor-record tail ribbon profiles resolved per projectile actor record ID. */
public final class SourceActorTailRegistry {
    private static volatile Map<Integer, SourceSwordLightProfile> byActorRecord;

    private SourceActorTailRegistry() {}

    private static String resourcePath() {
        return "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/runtime/actor_tails.json";
    }

    public static SourceSwordLightProfile forActorRecord(int actorRecordId) {
        if (actorRecordId <= 0) return SourceSwordLightProfile.NONE;
        return profiles().getOrDefault(actorRecordId, SourceSwordLightProfile.NONE);
    }

    public static Map<Integer, SourceSwordLightProfile> all() {
        return profiles();
    }

    static Map<Integer, SourceSwordLightProfile> parse(String json) {
        var root = JsonParser.parseString(json).getAsJsonObject();
        if (root.get("schemaVersion").getAsInt() != 1) {
            throw new IllegalStateException("unsupported actor tail corpus schema");
        }
        var parsed = new HashMap<Integer, SourceSwordLightProfile>();
        var entries = root.getAsJsonObject("profiles");
        if (entries != null) {
            for (var entry : entries.entrySet()) {
                var row = entry.getValue().getAsJsonObject();
                int actorRecordId = row.get("actorRecordId").getAsInt();
                if (actorRecordId != Integer.parseInt(entry.getKey())) {
                    throw new IllegalStateException("actor tail record id mismatch: " + entry.getKey());
                }
                var profile = new SourceSwordLightProfile(
                        row.get("widthRaw").getAsFloat(),
                        row.get("interpolationDistanceRaw").getAsFloat(),
                        (int) row.get("centerColorArgb").getAsLong(),
                        (int) row.get("edgeColorArgb").getAsLong(),
                        row.get("texturePath").getAsString(),
                        row.get("alphaDecayPerRender").getAsFloat(),
                        row.get("blendModeRaw").getAsInt());
                if (parsed.putIfAbsent(actorRecordId, profile) != null) {
                    throw new IllegalStateException("duplicate actor tail record: " + actorRecordId);
                }
            }
        }
        return Map.copyOf(parsed);
    }

    private static Map<Integer, SourceSwordLightProfile> profiles() {
        Map<Integer, SourceSwordLightProfile> loaded = byActorRecord;
        if (loaded != null) return loaded;
        synchronized (SourceActorTailRegistry.class) {
            loaded = byActorRecord;
            if (loaded != null) return loaded;
            String resource = resourcePath();
            try (var stream = PrivateContentStreams.open(resource)) {
                loaded = stream == null
                        ? Map.of()
                        : parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (Exception error) {
                throw new IllegalStateException("actor tail corpus unavailable: " + resource, error);
            }
            byActorRecord = loaded;
            return loaded;
        }
    }
}
