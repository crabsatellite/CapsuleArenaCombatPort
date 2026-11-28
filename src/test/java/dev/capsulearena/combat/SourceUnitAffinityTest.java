package dev.capsulearena.combat;

import java.util.List;
import dev.capsulearena.movement.SourceCustomMovementSkillRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitAffinityTest {
    @Test void coversEveryCurrentlySelectableCsAndKeepsFirstEntryOnly() {
        for (int skill : SourceCustomMovementSkillRegistry.getSkillIds())
            assertTrue(SourceUnitAffinity.runtimeTypeForActiveLoadout(List.of(skill)) >= 1);
        assertEquals(0, SourceUnitAffinity.runtimeTypeForActiveLoadout(List.of()));
        assertEquals(2, SourceUnitAffinity.runtimeTypeForActiveLoadout(List.of(30468, 30484)));
        assertEquals(3, SourceUnitAffinity.runtimeTypeForActiveLoadout(List.of(30484, 30468)));
        assertEquals(1, SourceUnitAffinity.runtimeTypeForActiveLoadout(List.of(30299, 30500)));
        assertEquals(6, SourceUnitAffinity.runtimeTypeForActiveLoadout(List.of(30449, 30500)));
        assertThrows(IllegalArgumentException.class, () -> SourceUnitAffinity.runtimeTypeForActiveLoadout(List.of(1)));
    }

    @Test void orderedNativePairsHaveNoGuessedAdvantageOrDisadvantage() {
        for (int attacker = 0; attacker <= 6; attacker++) {
            for (int defender = 0; defender <= 6; defender++) {
                float expected = List.of("2:4", "4:3", "3:2").contains(attacker + ":" + defender) ? .9f : 1f;
                assertEquals(expected, SourceUnitAffinity.damageMultiplier(attacker, defender));
            }
        }
        assertEquals(1f, SourceUnitAffinity.damageMultiplier(-1, 4));
        assertEquals(1f, SourceUnitAffinity.damageMultiplier(2, 99));
    }
}
