package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArenaDamageFormulaTest {
    private static final float EPSILON = 0.0001f;

    @Test
    void appliesAttackDefenseDeltaFromDamagePacketFormula() {
        assertEquals(1300.0f, ArenaDamageFormula.compute(1000.0f, 130, 100, 1.0f), EPSILON);
        assertEquals(700.0f, ArenaDamageFormula.compute(1000.0f, 80, 110, 1.0f), EPSILON);
    }

    @Test
    void appliesTypeAffinityAfterStatScale() {
        assertEquals(1170.0f, ArenaDamageFormula.compute(1000.0f, 130, 100, 0.9f), EPSILON);
    }

    @Test
    void perComboDamageFeedsPacketDamageFormula() {
        WeaponSlot slot = new WeaponSlot(WeaponType.MELEE, WeaponRank.B,
                100.0f, 4.0f, 0, 10, 3, Map.of(),
                new float[]{1000.0f, 1100.0f, 1200.0f}, null, null, 0);

        float packetDamage = slot.getDamageForCombo(2);
        assertEquals(1560.0f, ArenaDamageFormula.compute(packetDamage, 130, 100, 1.0f), EPSILON);
    }

    @Test
    void clampsNegativeStatScaleToZeroDamage() {
        assertEquals(0.0f, ArenaDamageFormula.compute(1000.0f, 0, 250, 1.0f), EPSILON);
    }
}
