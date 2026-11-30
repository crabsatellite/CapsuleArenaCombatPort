package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceWave0147RegressionTest {
    @Test
    void meleeCapLockConeAndSweptSphereClipMatchBinaryContracts() {
        assertEquals(12, SourceMeleeTrackingRuntime.MAX_TARGETS_PER_PULSE);
        assertEquals(-100.0, SourceMeleeTrackingRuntime.SOURCE_LOCK_INITIAL_MIN_DOT, 1.0E-6);

        var center = new SourceRangedAimRuntime.Vec3(0.0, 2.0, 10.0);
        var miss = SourceRangedAimRuntime.clipSweptCrossSectionAgainstSphere(
                new SourceRangedAimRuntime.Vec3(4.0, 2.0, 6.0),
                new SourceRangedAimRuntime.Vec3(4.0, 2.0, 14.0),
                new SourceRangedAimRuntime.Vec3(0.0, 0.0, 8.0),
                0.1, 0.1, center, 2.7);
        assertNull(miss);

        var edgeHit = SourceRangedAimRuntime.clipSweptCrossSectionAgainstSphere(
                new SourceRangedAimRuntime.Vec3(1.8, 2.0, 6.0),
                new SourceRangedAimRuntime.Vec3(1.8, 2.0, 14.0),
                new SourceRangedAimRuntime.Vec3(0.0, 0.0, 8.0),
                0.1, 0.1, center, 2.7);
        assertNotNull(edgeHit);
        assertTrue(edgeHit.z() > 7.0 && edgeHit.z() < 10.0);

        var insideHit = SourceRangedAimRuntime.clipSweptCrossSectionAgainstSphere(
                new SourceRangedAimRuntime.Vec3(1.0, 2.0, 10.0),
                new SourceRangedAimRuntime.Vec3(1.0, 2.0, 14.0),
                new SourceRangedAimRuntime.Vec3(0.0, 0.0, 4.0),
                0.1, 0.1, center, 2.7);
        assertNotNull(insideHit);
        assertEquals(10.0, insideHit.z(), 1.0E-4);
    }
}
