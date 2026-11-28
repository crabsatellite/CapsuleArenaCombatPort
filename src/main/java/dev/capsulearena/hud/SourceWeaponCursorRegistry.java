package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Literal current 0238 cursor selectors, shared by normal and transformed weapon IDs. */
public final class SourceWeaponCursorRegistry {
    public record Profile(int type, boolean auxiliaryLabel) {}
    private static final Map<Integer, Profile> PROFILES = load();
    private SourceWeaponCursorRegistry() {}
    /** Missing IDs stay absent, never silently get another weapon's cursor. */
    public static Profile find(int weaponId) { return PROFILES.get(weaponId); }
    public static int size() { return PROFILES.size(); }

    private static Map<Integer, Profile> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/weapon_cursor.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var json = JsonParser.parseReader(new InputStreamReader(stream,
                    StandardCharsets.UTF_8)).getAsJsonObject();
            Map<Integer, Profile> result = new HashMap<>();
            for (var entry : json.getAsJsonObject("profiles").entrySet()) {
                var row = entry.getValue().getAsJsonObject();
                result.put(Integer.parseInt(entry.getKey()), new Profile(
                        row.get("type").getAsInt(), row.get("auxiliaryLabel").getAsBoolean()));
            }
            return Map.copyOf(result);
        } catch (Exception e) {
            throw new IllegalStateException("source weapon cursors unavailable", e);
        }
    }
}
