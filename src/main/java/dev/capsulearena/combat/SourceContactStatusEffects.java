package dev.capsulearena.combat;

import com.google.gson.JsonParser;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.PrivateContentStreams;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Optional source-side scales for the two one-shot victim attachments in 006CD800. */
public final class SourceContactStatusEffects {
    public record Scales(float applied, float impact) {
        public Scales {
            if (!Float.isFinite(applied) || applied < 0 || !Float.isFinite(impact) || impact < 0)
                throw new IllegalArgumentException("invalid contact effect scale");
        }
    }

    private static final class Registry {
        private static final Map<Integer, Scales> VALUES = load();
    }

    private SourceContactStatusEffects() {}

    public static Scales find(int statusId) {
        return Registry.VALUES.get(statusId);
    }

    private static Map<Integer, Scales> load() {
        try (var stream = PrivateContentStreams.open(ContentIdentity.mediaAsset("presentation/weapon-status.json"))) {
            if (stream == null) return Map.of();
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            if (json.get("schemaVersion").getAsInt() != 1)
                throw new IllegalArgumentException("unsupported contact effect table version");
            var scales = new HashMap<Integer, Scales>();
            for (var entry : json.getAsJsonObject("statuses").entrySet()) {
                int id = Integer.parseInt(entry.getKey());
                var profile = SourceCombatItemRegistry.getStatusProfile(id);
                if (profile == null || profile.useTargetRaw() != 3)
                    throw new IllegalArgumentException("contact effect lacks a victim status " + id);
                var values = entry.getValue().getAsJsonObject();
                var data = new Scales(values.get("appliedScaleRaw").getAsFloat(), values.get("impactScaleRaw").getAsFloat());
                if (profile.appliedEffectPath().isBlank() != (data.applied() == 0)
                        || profile.impactEffectPath().isBlank() != (data.impact() == 0))
                    throw new IllegalArgumentException("contact effect scale and resource differ for status " + id);
                scales.put(id, data);
            }
            return Map.copyOf(scales);
        } catch (Exception error) {
            throw new IllegalStateException("cannot load victim status effect presentation", error);
        }
    }
}
