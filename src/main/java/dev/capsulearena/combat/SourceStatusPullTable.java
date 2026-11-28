package dev.capsulearena.combat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.content.ContentIdentity;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Presentation of a {@link SourceStatusPull} drag, read from the {@code runtime/status_pull.json}
 * table: the effect and sound played when the drag starts, and for each weapon that can start
 * a drag the model that grips the dragged unit and its scale (source units).
 */
public final class SourceStatusPullTable {
    public record Grip(String modelPath, float scaleRaw) {}
    public record Table(String startEffect, String startSound, Map<Integer, Grip> grips) {
        /** The grip of a drag started by this weapon, or null when it draws none. */
        public @Nullable Grip grip(int weaponId) {
            return grips.get(weaponId);
        }
    }

    private static Table table;

    private SourceStatusPullTable() {}

    public static synchronized Table get() {
        if (table != null) return table;
        String path = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/runtime/status_pull.json";
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing status pull table");
            table = parse(JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
            return table;
        } catch (Exception error) {
            throw new IllegalStateException("cannot load status pull table", error);
        }
    }

    static Table parse(JsonObject root) {
        if (root.get("schemaVersion").getAsInt() != 1) throw new IllegalStateException("status pull schema differs");
        Map<Integer, Grip> grips = new HashMap<>();
        for (var entry : root.getAsJsonObject("grips").entrySet()) {
            var row = entry.getValue().getAsJsonObject();
            String model = row.get("model").getAsString();
            float scale = row.get("scale").getAsFloat();
            if (model.isBlank() || !Float.isFinite(scale)) throw new IllegalStateException("status pull grip " + entry.getKey());
            grips.put(Integer.parseInt(entry.getKey()), new Grip(model, scale));
        }
        if (grips.size() != root.get("gripCount").getAsInt()) throw new IllegalStateException("status pull grip count differs");
        return new Table(root.get("startEffect").getAsString(), root.get("startSound").getAsString(), Map.copyOf(grips));
    }
}
