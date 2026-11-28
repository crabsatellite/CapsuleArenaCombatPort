package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpecialAttackFamilyTest {
    @Test
    void parsesAllSourceVisibleFamiliesAndFailsClosed() {
        assertEquals(SpecialAttackFamily.SPECIAL_MELEE,
                SpecialAttackFamily.fromId("special_melee"));
        assertEquals(SpecialAttackFamily.SPECIAL_RANGED,
                SpecialAttackFamily.fromId("SPECIAL_RANGED"));
        assertEquals(SpecialAttackFamily.SPECIAL_MAP_WEAPON,
                SpecialAttackFamily.fromId("special_map_weapon"));
        assertEquals(SpecialAttackFamily.SPECIAL_RUSH,
                SpecialAttackFamily.fromDeliveryKind(WeaponDeliveryKind.RUSH));
        assertEquals(SpecialAttackFamily.UNRESOLVED,
                SpecialAttackFamily.fromId("invented-family"));
    }
}
