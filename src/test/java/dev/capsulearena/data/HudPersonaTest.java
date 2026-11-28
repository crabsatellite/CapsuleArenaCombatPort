package dev.capsulearena.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class HudPersonaTest {
    private static final Map<String, String> PACKS = Map.of("fish", "fish", "reset_dragon", "reset-dragon",
            "corona", "corona", "kurohane", "kurohane");

    /** A unit definition's persona as the unit builder writes it: the spec block, the atlas size from its texture. */
    private static JsonObject definition(String unit) throws Exception {
        var spec = JsonParser.parseString(Files.readString(Path.of("builtin/units", unit, "unit-spec.json"))).getAsJsonObject();
        var persona = spec.getAsJsonObject("hudPersona").deepCopy();
        persona.remove("texture");
        byte[] ctex = Files.readAllBytes(Path.of("framework/content-protocol/examples", PACKS.get(unit) + "-original", "hud/persona.ctex"));
        var header = ByteBuffer.wrap(ctex, 4, 12).order(ByteOrder.LITTLE_ENDIAN);
        header.getInt();
        persona.addProperty("width", header.getInt());
        persona.addProperty("height", header.getInt());
        var root = new JsonObject();
        root.add("hudPersona", persona);
        return root;
    }

    @Test void aUnitWithoutAPersonaHasNone() {
        assertNull(HudPersona.parse(new JsonObject()));
    }

    @Test void everyBuiltInPersonaParsesAgainstItsBakedAtlas() throws Exception {
        for (String unit : PACKS.keySet()) {
            var persona = HudPersona.parse(definition(unit));
            assertNotNull(persona, unit);
            assertFalse(persona.rules().isEmpty(), unit);
            assertTrue(persona.rules().stream().anyMatch(r -> r.on().equals("kill")), unit + " kill notice");
        }
        var corona = HudPersona.parse(definition("corona"));
        assertEquals(List.of("ban"), corona.rules().stream().filter(r -> r.show().equals("stamp")).findFirst().orElseThrow().lines().getFirst());
        assertEquals(3, HudPersona.parse(definition("kurohane")).stages().sprites().size());
    }

    private static void refused(String unit, java.util.function.Consumer<JsonObject> change, String message) throws Exception {
        var root = definition(unit);
        change.accept(root.getAsJsonObject("hudPersona"));
        var error = assertThrows(IllegalArgumentException.class, () -> HudPersona.parse(root));
        assertTrue(error.getMessage().contains(message), error.getMessage());
    }

    @Test void malformedPersonasAreRefused() throws Exception {
        refused("fish", p -> p.getAsJsonArray("rules").get(0).getAsJsonObject().addProperty("on", "teleport"), "rule event");
        refused("fish", p -> p.getAsJsonArray("rules").get(0).getAsJsonObject().addProperty("show", "skywriting"), "rule place");
        refused("fish", p -> p.getAsJsonObject("places").getAsJsonObject("popup").addProperty("anchor", "LEFT_EDGE"), "anchor");
        refused("fish", p -> p.getAsJsonObject("sprites").getAsJsonArray("gulu").set(0, new com.google.gson.JsonPrimitive(5000)), "outside atlas");
        refused("fish", p -> p.getAsJsonArray("rules").get(0).getAsJsonObject().getAsJsonArray("lines").get(0).getAsJsonArray()
                .set(0, new com.google.gson.JsonPrimitive("nonexistent")), "sprite absent");
        refused("fish", p -> p.remove("places"), "needs a position");
        refused("reset_dragon", p -> p.getAsJsonArray("elements").get(0).getAsJsonObject().addProperty("slot", "banner"), "ticker rule");
        refused("reset_dragon", p -> p.remove("digits"), "digit sprite");
        refused("corona", p -> p.getAsJsonArray("rules").get(0).getAsJsonObject().addProperty("show", "stamp"), "stamps");
        refused("corona", p -> p.getAsJsonArray("counters").get(0).getAsJsonObject().addProperty("source", "mood"), "counter source");
        refused("kurohane", p -> p.getAsJsonObject("stages").getAsJsonArray("thresholds").set(1, new com.google.gson.JsonPrimitive(0)), "ascend");
        refused("kurohane", p -> p.addProperty("atlas", "persona"), "numeric persona atlas");
        refused("fish", p -> p.getAsJsonArray("results").get(0).getAsJsonObject().addProperty("sprite", "nonexistent"), "sprite absent");
    }

    @Test void fishCarriesItsResultsBadgeAndTheOtherUnitsNone() throws Exception {
        // 结算界面角标 "训练成本 $6M" (BUILTIN_UNITS_DESIGN.md), on the corner of the room dialog's unit frame.
        assertEquals(List.of(new HudPersona.Badge(107, -6, true, "cost")), HudPersona.parse(definition("fish")).results());
        for (String unit : List.of("reset_dragon", "corona", "kurohane"))
            assertEquals(List.of(), HudPersona.parse(definition(unit)).results(), unit);
    }
}
