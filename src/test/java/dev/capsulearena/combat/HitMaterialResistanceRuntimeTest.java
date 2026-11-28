package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HitMaterialResistanceRuntimeTest {
    private static final SourceUnitSkillModifier.Resolved RESISTANCE =
            new SourceUnitSkillModifier.Resolved(
                    0.5f, 0.75f, 0.8f, 0.7f, 0.6f, 0.9f, 1.0f);

    @Test
    void hitMaterialGlobalAndRangeFamilyMultiplyInSourceOrder() {
        assertEquals(0.5f * 0.9f * 0.7f,
                HitMaterialResistanceRuntime.resolveMultiplier(
                        RESISTANCE, WeaponHitType.BEAM_ENERGY, WeaponType.RANGE, 0),
                0.00001f);
        assertEquals(0.75f * 0.9f * 0.8f,
                HitMaterialResistanceRuntime.resolveMultiplier(
                        RESISTANCE, WeaponHitType.PROJECTILE_PHYSICAL,
                        WeaponType.MELEE, 0),
                0.00001f);
    }

    @Test
    void beamPierceLinearlyRestoresIgnoredResistance() {
        assertEquals(0.75f * 0.9f * 0.7f,
                HitMaterialResistanceRuntime.resolveMultiplier(
                        RESISTANCE, WeaponHitType.BEAM_ENERGY, WeaponType.RANGE, 50),
                0.00001f);
    }
}
