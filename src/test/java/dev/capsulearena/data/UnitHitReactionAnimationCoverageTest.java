package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whole-registry proof that hit reactions use each unit's own source clips. */
class UnitHitReactionAnimationCoverageTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path UNIT_ROOT = ROOT.resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units"));
    private static final Path ANIMATION_ROOT = ROOT.resolve(
            ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations"));
    private static final List<String> REQUIRED = List.of(
            "hurt_melee", "hurt_special", "knockdown", "knockdown_splash");
    private static final Set<String> SOURCE_WITHOUT_KNOCKDOWN_BACK = Set.of(
            "10021", "10028", "10043", "10087");

    @Test
    void everyPackagedUnitBindsItsOwnRequiredHitReactionClips() throws IOException {
        List<Path> units;
        try (var paths = Files.list(UNIT_ROOT)) {
            units = paths.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted().toList();
        }
        assertEquals(1111, units.size());

        List<String> missingBack = new ArrayList<>();
        for (Path unit : units) {
            String unitId = unit.getFileName().toString().replace(".json", "");
            JsonObject json = JsonParser.parseString(Files.readString(unit)).getAsJsonObject();
            for (String slot : REQUIRED) {
                String animationId = animationId(json, slot);
                assertTrue(animationId != null,
                        () -> unitId + " source OBS omitted required slot " + slot);
                assertTrue(Files.isRegularFile(ANIMATION_ROOT.resolve(animationId + ".ani")),
                        () -> unitId + " slot " + slot + " points to missing ANI " + animationId);
            }
            String back = animationId(json, "knockdown_back");
            if (back == null) {
                missingBack.add(unitId);
            } else {
                assertTrue(Files.isRegularFile(ANIMATION_ROOT.resolve(back + ".ani")),
                        () -> unitId + " knockdown_back points to missing ANI " + back);
            }
        }
        assertEquals(SOURCE_WITHOUT_KNOCKDOWN_BACK, Set.copyOf(missingBack),
                "source-absent optional back clips must remain explicit and stable");
    }

    private static String animationId(JsonObject json, String slot) {
        JsonObject animations = json.getAsJsonObject("animations");
        return animations != null && animations.has(slot)
                ? animations.get(slot).getAsString() : null;
    }
}
