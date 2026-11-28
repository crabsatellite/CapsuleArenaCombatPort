package dev.capsulearena.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class SourceUnitEnvironmentTest {
    static final String TABLE = """
            {"schemaVersion": 3, "profileCount": 2,
             "water": {"deepDepthRaw": 60.0, "shallowSplash": "shallow.zfx", "deepSplash": "deep.zfx",
                       "deepSplashScale": 1.7, "deepLeaveSplashScale": 1.7, "deepSound": "deep.zsd",
                       "deepSoundRange": [500.0, 2000.0]},
             "terrain": {"groundMask": 175, "spaceMask": 1344, "stopMask": 6144, "stopEffect": "stop.zfx", "stopEffectScale": 0.1},
             "profiles": {
              "100": {"typeRaw": 3, "spaceLevelDelta": -1, "groundLevelDelta": 0,
                      "shallowWaterLevelDelta": 5, "deepWaterLevelDelta": 6, "skyLevelDeltaRaw": 0, "splashScaleRaw": 0.5},
              "200": {"typeRaw": 1, "spaceLevelDelta": 3, "groundLevelDelta": -1,
                      "shallowWaterLevelDelta": -8, "deepWaterLevelDelta": -3, "skyLevelDeltaRaw": 0, "splashScaleRaw": 0.0}}}
            """;

    static SourceUnitEnvironment.Table table() {
        return SourceUnitEnvironment.parse(JsonParser.parseString(TABLE).getAsJsonObject());
    }

    @Test
    void profilesWaterAndTerrainAreRead() {
        var table = table();
        assertEquals(5, table.profile(100).shallowWaterLevelDelta());
        assertEquals(0.5f, table.profile(100).splashScaleRaw());
        assertEquals(-1, table.profile(200).groundLevelDelta());
        assertNull(table.profile(300), "a unit without an original record has no profile");
        assertEquals(60.0, table.water().deepDepthRaw());
        assertEquals(2000.0, table.water().soundMaximumRange());
        assertEquals(0x540, table.terrain().spaceMask());
        assertEquals("stop.zfx", table.terrain().stopEffect());
        assertEquals(0.1, table.terrain().stopEffectScale());
    }

    @Test
    void aProfileCountOrSchemaThatDiffersIsRejected() {
        assertThrows(IllegalStateException.class, () -> SourceUnitEnvironment.parse(JsonParser.parseString(
                TABLE.replace("\"profileCount\": 2", "\"profileCount\": 3")).getAsJsonObject()));
        assertThrows(IllegalStateException.class, () -> SourceUnitEnvironment.parse(JsonParser.parseString(
                TABLE.replace("\"schemaVersion\": 3", "\"schemaVersion\": 2")).getAsJsonObject()));
    }
}
