package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorldMechRulesTest {
    @Test void healsTenPercentOfMaximumNotMissingHealthAndClamps() {
        assertEquals(60f,WorldMechRules.repairedHealth(50f,100f));
        assertEquals(100f,WorldMechRules.repairedHealth(99f,100f));
    }
    @Test void neverRevivesDeadOrSpendsOnFullHealth() {
        assertEquals(0f,WorldMechRules.repairedHealth(0f,100f));
        assertEquals(100f,WorldMechRules.repairedHealth(100f,100f));
        assertEquals(-1f,WorldMechRules.repairedHealth(-1f,100f));
        assertTrue(Float.isNaN(WorldMechRules.repairedHealth(Float.NaN,100f)));
    }
}
