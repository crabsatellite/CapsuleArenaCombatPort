package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WeaponTypeRankTest {

    @Test
    void weaponTypeParsesGeneratedStringAliases() {
        assertEquals(WeaponType.MELEE, WeaponType.fromId("melee"));
        assertEquals(WeaponType.MELEE, WeaponType.fromId("beam_saber"));
        assertEquals(WeaponType.RANGE, WeaponType.fromId("beam_rifle"));
        assertEquals(WeaponType.RANGE, WeaponType.fromId("ranged"));
        assertEquals(WeaponType.SNIPER, WeaponType.fromId("sniper"));
        assertEquals(WeaponType.FUNNEL, WeaponType.fromId("remote"));
        assertEquals(WeaponType.RUSH, WeaponType.fromId("rush"));
    }

    @Test
    void weaponRankParsesGeneratedStringRanks() {
        assertEquals(WeaponRank.C, WeaponRank.fromId("C"));
        assertEquals(WeaponRank.B, WeaponRank.fromId("b"));
        assertEquals(WeaponRank.A, WeaponRank.fromId("a"));
        assertEquals(WeaponRank.C, WeaponRank.fromId("unknown"));
    }
}
