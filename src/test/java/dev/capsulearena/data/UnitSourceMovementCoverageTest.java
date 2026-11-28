package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitSourceMovementCoverageTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path UNITS = ROOT.resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));

    @Test
    void everyPlayableUnitCarriesTheCurrentClientMovementJoin() throws IOException {
        List<Path> paths;
        try (var stream = Files.list(UNITS)) {
            paths = stream.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted().toList();
        }
        assertEquals(1111, paths.size());
        for (Path path : paths) {
            String unit = Files.readString(path);
            assertTrue(unit.contains("\"sourceProfile\""),
                    "missing source movement profile: " + path);
            for (String level : List.of(
                    "moveLevelRaw", "dashLevelRaw", "quickStepLevelRaw", "motivePowerRaw")) {
                int value = intField(unit, level);
                assertTrue(value >= 1 && value <= 100,
                        level + " outside 0013.gdt domain: " + path);
            }
            int boostMaximumRaw = intField(unit, "boostGaugeMaximumRaw");
            assertTrue(boostMaximumRaw > 0, "non-positive literal boost maximum: " + path);
            assertEquals(boostMaximumRaw, floatField(unit, "boostGaugeMaximum"),
                    0.0001f, path.toString());
            assertEquals(intField(unit, "boosterIncreaseRaw"),
                    floatField(unit, "boostIncreasePerSecond"), 0.0001f, path.toString());
            assertEquals(intField(unit, "boosterDecreaseRaw"),
                    floatField(unit, "boostDecreasePerSecond"), 0.0001f, path.toString());
            assertTrue(unit.contains(
                            "source-world-60hz-to-minecraft-20tps-play-scale-v2"),
                    "missing explicit spatial adapter: " + path);
        }
    }

    @Test
    void distinctUnitsAndTransformFormsDoNotCollapseToOneTemplate() throws IOException {
        String unit10001 = unit("10001");
        String unit10043 = unit("10043");
        assertEquals(269, intField(unit10001, "runCoefficientRaw"));
        assertEquals(303, intField(unit10043, "runCoefficientRaw"));
        assertTrue(floatField(unit10043, "runSpeedBlocksPerTick")
                > floatField(unit10001, "runSpeedBlocksPerTick"));
        assertTrue(floatField(unit10043, "quickStepSpeedBlocksPerTick")
                < floatField(unit10001, "quickStepSpeedBlocksPerTick"));

        String unit10082Ms = unit("10082");
        String unit10083Ma = unit("10083");
        assertEquals(69, intField(unit10082Ms, "dashLevelRaw"));
        assertEquals(75, intField(unit10083Ma, "dashLevelRaw"));
        assertTrue(floatField(unit10083Ma, "boostSpeedBlocksPerTick")
                > floatField(unit10082Ms, "boostSpeedBlocksPerTick"));
        assertEquals(22, intField(unit10082Ms, "boosterDecreaseRaw"));
        assertEquals(17, intField(unit10083Ma, "boosterDecreaseRaw"));
    }

    private static String unit(String id) throws IOException {
        return Files.readString(UNITS.resolve(id + ".json"));
    }

    private static int intField(String json, String name) {
        return Math.round(floatField(json, name));
    }

    private static float floatField(String json, String name) {
        Matcher matcher = Pattern.compile(
                "\\\"" + Pattern.quote(name) + "\\\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)")
                .matcher(json);
        assertTrue(matcher.find(), "missing numeric field " + name);
        return Float.parseFloat(matcher.group(1));
    }
}
