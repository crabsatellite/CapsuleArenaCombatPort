package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WeaponHitTypeTest {
    @Test
    void mapsAllSourceHitFamiliesWithoutFallback() {
        assertEquals(WeaponHitType.SPECIAL_OR_STATUS, WeaponHitType.fromSourceRaw(0));
        assertEquals(WeaponHitType.MELEE_PHYSICAL, WeaponHitType.fromSourceRaw(1));
        assertEquals(WeaponHitType.PROJECTILE_PHYSICAL, WeaponHitType.fromSourceRaw(2));
        assertEquals(WeaponHitType.BEAM_ENERGY, WeaponHitType.fromSourceRaw(3));
        assertEquals(WeaponHitType.UNKNOWN, WeaponHitType.fromSourceRaw(99));
    }

    @Test
    void parsesGeneratedIdsCaseInsensitively() {
        assertEquals(WeaponHitType.BEAM_ENERGY, WeaponHitType.fromId("BEAM_ENERGY"));
        assertEquals(WeaponHitType.UNKNOWN, WeaponHitType.fromId("unresolved"));
    }
}
