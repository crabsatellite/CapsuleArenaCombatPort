package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The built-in units' match-room rows (scripts/builtin_units/room_rows.py) against the imported original units. */
class BuiltinRoomRowsTest {
    private static final Path ORIGINAL_RUNTIME = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));

    private static JsonObject json(Path path) throws Exception {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

    @Test void everyBuiltInUnitHasARoomCatalogEntryAndTheBankOfItsOriginalClass() throws Exception {
        var banks = json(ORIGINAL_RUNTIME.resolve("room-adapter.json")).getAsJsonObject("banks");
        Set<Integer> enabled = new HashSet<>();
        for (var e : json(ORIGINAL_RUNTIME.resolve("catalog-ui.json")).getAsJsonArray("entries"))
            if (e.getAsJsonObject().get("catalogEnabledByte5").getAsInt() != 0) enabled.add(e.getAsJsonObject().get("unitId").getAsInt());
        Set<Double> factors = new HashSet<>();
        record Original(String rank, String type, boolean enabled, JsonObject bank) {}
        List<Original> originals = new java.util.ArrayList<>();
        try (var files = Files.list(ORIGINAL_RUNTIME.resolve("units"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String id = file.getFileName().toString().replace(".json", "");
                if (!banks.has(id)) continue;
                var unit = json(file);
                var bank = banks.getAsJsonObject(id);
                factors.add(bank.get("baseHpRaw").getAsDouble() / unit.getAsJsonObject("stats").get("hp").getAsDouble());
                originals.add(new Original(unit.has("rank") ? unit.get("rank").getAsString() : "",
                        unit.has("type") ? unit.get("type").getAsString() : "", enabled.contains(Integer.parseInt(id)), bank));
            }
        }
        assertEquals(1, factors.size(), "every original room bank holds its unit's HP times one factor: " + factors);
        double factor = factors.iterator().next();
        for (String unit : List.of("fish", "reset_dragon", "corona", "kurohane")) {
            var spec = json(Path.of("builtin/units", unit, "unit-spec.json"));
            var definition = spec.getAsJsonObject("definition");
            JsonObject world = null, catalog = null, bank = null;
            for (var item : spec.getAsJsonArray("tableRows")) {
                var row = item.getAsJsonObject();
                switch (row.get("table").getAsString()) {
                    case "world-catalog.json" -> world = row.getAsJsonObject("value");
                    case "catalog-ui.json" -> { assertNull(catalog, unit + " one room catalog entry"); catalog = row.getAsJsonObject("value"); }
                    case "room-adapter.json" -> {
                        assertNull(bank, unit + " one room bank");
                        assertEquals("$unit", row.get("key").getAsString(), unit);
                        assertEquals("[\"banks\"]", row.get("path").toString(), unit);
                        bank = row.getAsJsonObject("value");
                    }
                    default -> { }
                }
            }
            assertNotNull(world, unit);
            assertNotNull(catalog, unit + " room catalog entry");
            assertNotNull(bank, unit + " room bank");
            var expected = world.deepCopy();
            expected.remove("worldAssemblyEnabled");
            assertEquals(expected, catalog, unit + ": the room catalog entry is its world catalog entry");
            assertEquals(definition.getAsJsonObject("stats").get("hp").getAsDouble() * factor, bank.get("baseHpRaw").getAsDouble(), unit);
            String type = definition.get("type").getAsString();
            for (String field : List.of("gradeByteRaw", "costWordRaw", "starByteRaw")) {
                Set<Integer> values = new HashSet<>();
                for (var original : originals)
                    if (original.rank().equals("s") && original.type().equals(type) && original.enabled())
                        values.add(original.bank().get(field).getAsInt());
                assertEquals(Set.of(bank.get(field).getAsInt()), values, unit + " " + field + " of the original S-rank " + type + " class");
            }
        }
    }
}
