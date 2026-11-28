package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** original client 6A9380/6A90C0/699960; request ID and model-node index are different. */
public final class SourceFunnelDeployment {
    public record Key(String form, int slot, int index) {}
    private record Profile(int defaultSlot, Map<Integer, List<String>> nodes) {}
    private static final Map<String, Profile> PROFILES = load();
    private SourceFunnelDeployment() {}
    public static int requestIndex(int maximum, int current) {
        return maximum > 0 && current > 0 && current <= maximum ? maximum - current : -1;
    }
    public static List<String> nodes(String unitId, int slot) {
        var profile = PROFILES.get(unitId);
        return profile != null ? profile.nodes().getOrDefault(slot, List.of()) : List.of();
    }
    public static String node(String unitId, int slot, int currentAmmo) {
        var names = nodes(unitId, slot);
        return currentAmmo > 0 && currentAmmo <= names.size() ? names.get(currentAmmo - 1) : "";
    }
    public static List<String> hiddenNodes(String unitId, int slot, int currentAmmo, int maximum) {
        var names = nodes(unitId, slot);
        int end = Math.min(Math.max(0, maximum), names.size());
        return names.subList(Math.clamp(currentAmmo, 0, end), end);
    }
    public static int defaultSlot(String unitId) {
        var profile = PROFILES.get(unitId);
        return profile != null ? profile.defaultSlot() : -1;
    }
    public static int formCount() { return PROFILES.size(); }
    private static Map<String, Profile> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/funnel_deployment.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, Profile> profiles = new HashMap<>();
            for (var entry : root.getAsJsonObject("profiles").entrySet()) {
                var value = entry.getValue().getAsJsonObject();
                Map<Integer, List<String>> nodes = new HashMap<>();
                for (var slot : value.getAsJsonObject("nodes").entrySet())
                    nodes.put(Integer.parseInt(slot.getKey()), slot.getValue().getAsJsonArray()
                            .asList().stream().map(e -> e.getAsString()).toList());
                profiles.put(entry.getKey(), new Profile(value.get("defaultSlot").getAsInt(), Map.copyOf(nodes)));
            }
            return Map.copyOf(profiles);
        } catch (Exception error) {
            throw new IllegalStateException("source funnel deployment unavailable", error);
        }
    }
}
