package dev.capsulearena.movement;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.content.ContentIdentity;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The environment table {@code runtime/unit_environment.json}: each unit's environment level
 * deltas and splash scale, how deep water must be to count as deep, the splashes and sound of
 * entering and leaving water, which terrain-cell bits select ground, space and stopped terrain,
 * and the effect a unit shows on stopped terrain. {@link SourceEnvironmentState} applies them.
 */
public final class SourceUnitEnvironment {
    public record Profile(int typeRaw, int spaceLevelDelta, int groundLevelDelta,
                          int shallowWaterLevelDelta, int deepWaterLevelDelta, int skyLevelDeltaRaw,
                          float splashScaleRaw) {}

    /** Water presentation: splashes at the water surface, scaled by the unit's splash scale. */
    public record Water(double deepDepthRaw, String shallowSplash, String deepSplash, double deepSplashScale,
                        double deepLeaveSplashScale, String deepSound, double soundMinimumRange,
                        double soundMaximumRange) {}

    /** Terrain-cell bits: ground and space add their deltas, stopped terrain zeroes move and dash
     * and shows {@code stopEffect} at the unit model's root node, at {@code stopEffectScale}. */
    public record Terrain(int groundMask, int spaceMask, int stopMask, String stopEffect, double stopEffectScale) {}

    public record Table(Map<Integer, Profile> profiles, Water water, Terrain terrain) {
        /** The unit's profile, or null for a unit without an original unit record. */
        public @Nullable Profile profile(int unitId) {
            return profiles.get(unitId);
        }
    }

    private static Table table;

    private SourceUnitEnvironment() {}

    public static synchronized Table get() {
        if (table != null) return table;
        String path = "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/runtime/unit_environment.json";
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing unit environment table");
            table = parse(JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
            return table;
        } catch (Exception error) {
            throw new IllegalStateException("cannot load unit environment table", error);
        }
    }

    static Table parse(JsonObject root) {
        if (root.get("schemaVersion").getAsInt() != 3) throw new IllegalStateException("unit environment schema differs");
        Map<Integer, Profile> parsed = new HashMap<>();
        for (var entry : root.getAsJsonObject("profiles").entrySet()) {
            var row = entry.getValue().getAsJsonObject();
            parsed.put(Integer.parseInt(entry.getKey()), new Profile(
                    row.get("typeRaw").getAsInt(), row.get("spaceLevelDelta").getAsInt(),
                    row.get("groundLevelDelta").getAsInt(), row.get("shallowWaterLevelDelta").getAsInt(),
                    row.get("deepWaterLevelDelta").getAsInt(), row.get("skyLevelDeltaRaw").getAsInt(),
                    row.get("splashScaleRaw").getAsFloat()));
        }
        if (parsed.size() != root.get("profileCount").getAsInt())
            throw new IllegalStateException("unit environment profile count differs");
        var water = root.getAsJsonObject("water");
        var range = water.getAsJsonArray("deepSoundRange");
        var terrain = root.getAsJsonObject("terrain");
        return new Table(Map.copyOf(parsed),
                new Water(water.get("deepDepthRaw").getAsDouble(), water.get("shallowSplash").getAsString(),
                        water.get("deepSplash").getAsString(), water.get("deepSplashScale").getAsDouble(),
                        water.get("deepLeaveSplashScale").getAsDouble(), water.get("deepSound").getAsString(),
                        range.get(0).getAsDouble(), range.get(1).getAsDouble()),
                new Terrain(terrain.get("groundMask").getAsInt(), terrain.get("spaceMask").getAsInt(),
                        terrain.get("stopMask").getAsInt(), terrain.get("stopEffect").getAsString(),
                        terrain.get("stopEffectScale").getAsDouble()));
    }
}
