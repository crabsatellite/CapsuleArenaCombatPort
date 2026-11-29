package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SourceShieldHitResolverTest {

    @Test
    void sourceDirectionClassifierReturnsAllFourRawClasses() {
        SourceShieldHitResolver.Vector3 targetFacing = vector(0.0, 0.0, 1.0);
        SourceShieldHitResolver.Vector3 targetPosition = SourceShieldHitResolver.Vector3.ZERO;

        assertEquals(SourceShieldHitResolver.CLASS_1,
                SourceShieldHitResolver.classify(
                        targetFacing, vector(0.0, 0.0, -1.0),
                        targetPosition, vector(0.0, 0.0, 10.0)));
        assertEquals(SourceShieldHitResolver.CLASS_2,
                SourceShieldHitResolver.classify(
                        targetFacing, vector(0.0, 0.0, 1.0),
                        targetPosition, vector(0.0, 0.0, -10.0)));
        assertEquals(SourceShieldHitResolver.CLASS_3,
                SourceShieldHitResolver.classify(
                        targetFacing, vector(-1.0, 0.0, 0.0),
                        targetPosition, vector(10.0, 0.0, 0.0)));
        assertEquals(SourceShieldHitResolver.CLASS_4,
                SourceShieldHitResolver.classify(
                        targetFacing, vector(1.0, 0.0, 0.0),
                        targetPosition, vector(-10.0, 0.0, 0.0)));
    }

    @Test
    void directionModesMatchTheOriginalJumpTable() {
        assertAccepts(0);
        assertAccepts(1, 4);
        assertAccepts(2, 3);
        assertAccepts(3, 3, 4);
        assertAccepts(4, 2);
        assertAccepts(5, 1, 2, 3, 4);
        assertAccepts(6, 1);
        assertAccepts(7, 1, 3, 4);
        assertAccepts(8, 2, 3, 4);
        assertAccepts(50);
    }

    @Test
    void perWeaponModeStartsAtTheSecondRetainedDirectionByte() {
        SourceGuardProfile profile = profile(0, List.of(0, 1, 4, 6, 8, 5));

        assertEquals(1, profile.directionModeForWeaponSlot(0));
        assertEquals(4, profile.directionModeForWeaponSlot(1));
        assertEquals(6, profile.directionModeForWeaponSlot(2));
        assertEquals(8, profile.directionModeForWeaponSlot(3));
        assertEquals(5, profile.directionModeForWeaponSlot(4));
        assertEquals(0, profile.directionModeForWeaponSlot(5));
    }

    @Test
    void shieldTypeZeroIsWildcardAndTypeThreeAcceptsOnlyBeam() {
        SourceGuardProfile wildcard = profile(0, List.of(0, 5, 5, 5, 5, 5));
        SourceGuardProfile beamOnly = profile(3, List.of(0, 5, 5, 5, 5, 5));

        assertTrue(SourceShieldHitResolver.passiveShieldAccepts(
                wildcard, 0, 2, WeaponHitType.PROJECTILE_PHYSICAL));
        assertTrue(SourceShieldHitResolver.passiveShieldAccepts(
                beamOnly, 0, 2, WeaponHitType.BEAM_ENERGY));
        assertFalse(SourceShieldHitResolver.passiveShieldAccepts(
                beamOnly, 0, 2, WeaponHitType.PROJECTILE_PHYSICAL));
        assertTrue(SourceShieldHitResolver.activeGuardAccepts(
                beamOnly, 1, WeaponHitType.BEAM_ENERGY));
        assertFalse(SourceShieldHitResolver.activeGuardAccepts(
                beamOnly, 2, WeaponHitType.BEAM_ENERGY));
    }

    @Test
    void depletedPassiveShieldStopsAcceptingHitsWhileActiveGuardStaysIndependent() {
        SourceGuardProfile beamOnly = profile(3, List.of(0, 5, 5, 5, 5, 5));
        GuardSystem guard = new GuardSystem(beamOnly);
        assertTrue(guard.acceptsSourceShieldHit(0, 1, WeaponHitType.BEAM_ENERGY));
        assertTrue(guard.restoreCapacity(0.0f));
        assertTrue(guard.isShieldDepleted());
        assertFalse(guard.acceptsSourceShieldHit(0, 1, WeaponHitType.BEAM_ENERGY),
                "depleted passive shield must not accept subsequent passive shield hits");
        assertFalse(guard.evaluateSourceShieldHit(0, 1, WeaponHitType.BEAM_ENERGY));
        guard.startGuard(1);
        guard.activateGuard();
        assertTrue(guard.acceptsSourceShieldHit(0, 1, WeaponHitType.BEAM_ENERGY),
                "explicit Guard stance uses activeGuardAccepts independently of shield capacity");
        guard.endGuard();
        assertTrue(guard.restoreCapacity(20.0f));
        assertTrue(guard.acceptsSourceShieldHit(0, 1, WeaponHitType.BEAM_ENERGY));
    }

    private static void assertAccepts(int mode, int... acceptedClasses) {
        for (int directionClass = 1; directionClass <= 4; directionClass++) {
            int rawClass = directionClass;
            boolean expected = java.util.Arrays.stream(acceptedClasses)
                    .anyMatch(value -> value == rawClass);
            assertEquals(expected,
                    SourceShieldHitResolver.directionModeAccepts(mode, directionClass),
                    "mode=" + mode + " directionClass=" + directionClass);
        }
    }

    private static SourceGuardProfile profile(int shieldType, List<Integer> directions) {
        return new SourceGuardProfile(
                1000, 40.0f, shieldType, 50, directions, "SLD",
                "versioned-server-percent-split-consumed-no-client-break-reaction",
                "source-client-raw-classifier-consumed",
                "source-runtime-no-capacity-gate",
                "none-observed-client-packet-authoritative",
                "source-capacity-routing-consumed-differential-open");
    }

    private static SourceShieldHitResolver.Vector3 vector(double x, double y, double z) {
        return new SourceShieldHitResolver.Vector3(x, y, z);
    }
}
