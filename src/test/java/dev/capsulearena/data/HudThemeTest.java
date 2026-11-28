package dev.capsulearena.data;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class HudThemeTest {
    @Test void aPictureForTheSourceOriginComesBeforeTheIdsOwn() {
        var theme = new UnitDefinition.HudTheme("90201", 576, 304, Map.of(
                "weapon-1-source-fill", new int[]{0, 0}, "weapon-1-source-fill@310,292", new int[]{130, 240}));
        assertArrayEquals(new int[]{130, 240}, theme.origin("weapon-1-source-fill", 310, 292));
        assertArrayEquals(new int[]{0, 0}, theme.origin("weapon-1-source-fill", 10, 292));
        assertNull(theme.origin("weapon-2-source-fill", 310, 292));
    }

    @Test void fishThemesTheAmmoFillsOfItsRifleAndFunnelsInEveryState() throws Exception {
        var elements = JsonParser.parseString(Files.readString(Path.of("builtin/units/fish/unit-spec.json")))
                .getAsJsonObject().getAsJsonObject("hudTheme").getAsJsonObject("elements");
        for (int weapon : new int[]{2, 3})
            for (String origin : new String[]{"10,292", "310,292", "147,292"})
                assertTrue(elements.has("weapon-" + weapon + "-source-fill@" + origin), weapon + "@" + origin);
        assertFalse(elements.keySet().stream().anyMatch(k -> k.startsWith("weapon-1-") || k.startsWith("weapon-4-")),
                "the saber and the special keep the SD fill");
    }
}
