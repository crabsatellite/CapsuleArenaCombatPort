package dev.capsulearena.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.combat.SourceCombatItemRegistry;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AmmoResetTest {
    private static JsonObject root(String reset) {
        return JsonParser.parseString("{\"ammoReset\":" + reset + "}").getAsJsonObject();
    }

    @Test void aResetNamesAReloadSupplyFeatureAndAPositiveCount() {
        assertEquals(new UnitDefinition.AmmoReset(28, 1),
                UnitDefinition.AmmoReset.parse(root("{\"featureRaw\":28,\"perSortie\":1}")));
        assertNull(UnitDefinition.AmmoReset.parse(new JsonObject()), "no reset (every original unit)");
        for (String bad : new String[]{"{\"featureRaw\":25,\"perSortie\":1}", "{\"featureRaw\":29,\"perSortie\":1}",
                "{\"featureRaw\":28,\"perSortie\":0}"})
            assertThrows(IllegalArgumentException.class, () -> UnitDefinition.AmmoReset.parse(root(bad)), bad);
    }

    @Test void theReloadSupplyFeaturesRefillTheSlotsOfTheirItems() {
        // 0064.gdt: Feature 26 is "(2)" (weapon 2 = slot 1), 27 "(3)" (slot 2), 28 "(all)" (slots 1 and 2).
        int[][] slots = {{26, 1, 1}, {27, 2, 2}, {28, 1, 2}};
        for (int[] s : slots) {
            assertEquals(s[1], SourceCombatItemRegistry.firstReloadSupplySlot(s[0]), "first of " + s[0]);
            assertEquals(s[2], SourceCombatItemRegistry.lastReloadSupplySlot(s[0]), "last of " + s[0]);
        }
    }

    @Test void resetDragonsResetRefillsEveryAmmoWeaponOnceASortie() throws Exception {
        var definition = JsonParser.parseString(Files.readString(Path.of("builtin/units/reset_dragon/unit-spec.json")))
                .getAsJsonObject().getAsJsonObject("definition");
        var reset = UnitDefinition.AmmoReset.parse(definition);
        assertEquals(new UnitDefinition.AmmoReset(28, 1), reset);
        var weapons = definition.getAsJsonObject("combat").getAsJsonObject("weaponSlots");
        for (int slot = 0; slot < 3; slot++) {
            boolean ammo = weapons.getAsJsonObject(Integer.toString(slot)).get("ammo").getAsInt() > 0;
            boolean refilled = slot >= SourceCombatItemRegistry.firstReloadSupplySlot(reset.featureRaw())
                    && slot <= SourceCombatItemRegistry.lastReloadSupplySlot(reset.featureRaw());
            assertEquals(ammo, refilled, "slot " + slot);
        }
        for (String unit : new String[]{"fish", "corona", "kurohane"})
            assertFalse(JsonParser.parseString(Files.readString(Path.of("builtin/units/" + unit + "/unit-spec.json")))
                    .getAsJsonObject().getAsJsonObject("definition").has("ammoReset"), unit);
    }
}
