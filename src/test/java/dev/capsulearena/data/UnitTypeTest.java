package dev.capsulearena.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class UnitTypeTest {
    @Test
    void acceptsSourceRoleAliases() {
        assertEquals(UnitType.ROCK, UnitType.fromId("melee"));
        assertEquals(UnitType.PAPER, UnitType.fromId("ranged"));
        assertEquals(UnitType.PAPER, UnitType.fromId("sniper"));
        assertEquals(UnitType.SCISSORS, UnitType.fromId("balanced"));
        assertEquals(UnitType.UNKNOWN, UnitType.fromId("unresolved"));
    }
}
