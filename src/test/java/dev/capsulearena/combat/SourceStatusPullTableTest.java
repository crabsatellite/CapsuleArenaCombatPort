package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class SourceStatusPullTableTest {
    private static final String TABLE = """
            {"schemaVersion": 1, "startEffect": "effect.zfx", "startSound": "start.zsd", "gripCount": 2,
             "grips": {"100": {"model": "a/grip.mod", "scale": 9.0}, "200": {"model": "a/claw.mod", "scale": 12.0}}}
            """;

    @Test
    void gripsAreLookedUpByTheStrikingWeapon() {
        var table = SourceStatusPullTable.parse(JsonParser.parseString(TABLE).getAsJsonObject());
        assertEquals("effect.zfx", table.startEffect());
        assertEquals("start.zsd", table.startSound());
        assertEquals(new SourceStatusPullTable.Grip("a/grip.mod", 9.0f), table.grip(100));
        assertEquals(12.0f, table.grip(200).scaleRaw());
        assertNull(table.grip(300), "a weapon without a grip model draws none");
    }

    @Test
    void anEmptyGripModelOrAWrongCountIsRejected() {
        assertThrows(IllegalStateException.class, () -> SourceStatusPullTable.parse(JsonParser.parseString(
                TABLE.replace("a/grip.mod", "")).getAsJsonObject()));
        assertThrows(IllegalStateException.class, () -> SourceStatusPullTable.parse(JsonParser.parseString(
                TABLE.replace("\"gripCount\": 2", "\"gripCount\": 3")).getAsJsonObject()));
    }
}
