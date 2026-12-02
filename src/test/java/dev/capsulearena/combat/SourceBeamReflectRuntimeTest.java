package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.capsulearena.combat.SourceBeamReflectRuntime.Vec3;
import org.junit.jupiter.api.Test;

final class SourceBeamReflectRuntimeTest {
    @Test
    void reflectsOnlyAliveNonSpecialNonMeleeBeamEnergyHits() {
        assertEquals(38, SourceBeamReflectRuntime.FEATURE_BEAM_REFLECT);
        assertTrue(SourceBeamReflectRuntime.reflectsIncomingHit(
                true, true, 1, 2, WeaponHitType.BEAM_ENERGY));
        assertTrue(SourceBeamReflectRuntime.reflectsIncomingHit(
                true, true, 1, 3, WeaponHitType.BEAM_ENERGY));

        assertFalse(SourceBeamReflectRuntime.reflectsIncomingHit(
                false, true, 1, 2, WeaponHitType.BEAM_ENERGY));
        assertFalse(SourceBeamReflectRuntime.reflectsIncomingHit(
                true, false, 1, 2, WeaponHitType.BEAM_ENERGY));
        assertFalse(SourceBeamReflectRuntime.reflectsIncomingHit(
                true, true, 2, 2, WeaponHitType.BEAM_ENERGY));
        assertFalse(SourceBeamReflectRuntime.reflectsIncomingHit(
                true, true, 1, 1, WeaponHitType.BEAM_ENERGY));
        assertFalse(SourceBeamReflectRuntime.reflectsIncomingHit(
                true, true, 1, 2, WeaponHitType.PROJECTILE_PHYSICAL));
        assertFalse(SourceBeamReflectRuntime.reflectsIncomingHit(
                true, true, 1, 2, WeaponHitType.MELEE_PHYSICAL));
    }

    @Test
    void directOneInNineAndScatterEightInNineEndpointsPreserveLength() {
        Vec3 defender = new Vec3(0.0, 1.0, 0.0);
        Vec3 attacker = new Vec3(0.0, 1.0, 10.0);

        Vec3 direct = SourceBeamReflectRuntime.computeReflectedEndpoint(
                defender, attacker, 9, 0.5, -0.5, 0.25);
        assertEquals(0.0, direct.x(), 1.0E-5);
        assertEquals(1.0, direct.y(), 1.0E-5);
        assertEquals(SourceBeamReflectRuntime.VISUAL_REFLECT_LENGTH_BLOCKS, direct.z(), 1.0E-4);

        Vec3 scattered = SourceBeamReflectRuntime.computeReflectedEndpoint(
                defender, attacker, 1, 1.0, 0.0, 1.0);
        assertTrue(Math.abs(scattered.x()) > 1.0);
        assertEquals(SourceBeamReflectRuntime.VISUAL_REFLECT_LENGTH_BLOCKS,
                scattered.subtract(defender).length(), 1.0E-3);
    }
}
