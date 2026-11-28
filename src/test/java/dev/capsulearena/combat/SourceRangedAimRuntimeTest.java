package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceRangedAimRuntimeTest {
    @Test void convergesOffsetMuzzleToCameraPointRatherThanTranslatingParallelRay() {
        Vec3 muzzle = new Vec3(-3, 1, 0);
        Vec3 point = new Vec3(0, 2, 10);
        Vec3 direction = SourceRangedAimRuntime.muzzleDirection(muzzle, point);
        assertEquals(1, direction.length(), 1e-12);
        assertEquals(0, point.distanceTo(muzzle.add(direction.scale(point.distanceTo(muzzle)))), 1e-12);
        assertTrue(direction.x() > 0.0);
    }

    @Test void sourceForwardGatesRejectBehindMuzzleAndReversedCamera() {
        Vec3 forward = new Vec3(0, 0, 1);
        assertTrue(SourceRangedAimRuntime.acceptsPoint(forward, forward, Vec3.ZERO, new Vec3(1, 0, 4)));
        assertFalse(SourceRangedAimRuntime.acceptsPoint(forward, forward, Vec3.ZERO, new Vec3(0, 0, -1)));
        assertFalse(SourceRangedAimRuntime.acceptsPoint(forward, forward.scale(-1), Vec3.ZERO, forward));
        assertFalse(SourceRangedAimRuntime.acceptsPoint(forward, forward, Vec3.ZERO, Vec3.ZERO));
    }

    @Test void transportRejectsNonFiniteUnboundedAndNonUnitSnapshots() {
        Vec3 forward = new Vec3(0, 0, 1);
        assertTrue(SourceRangedAimRuntime.validSnapshot(new Vec3(0, 5, -4), forward, 512));
        assertFalse(SourceRangedAimRuntime.validSnapshot(new Vec3(Double.NaN, 0, 0), forward, 512));
        assertFalse(SourceRangedAimRuntime.validSnapshot(new Vec3(65, 0, 0), forward, 512));
        assertFalse(SourceRangedAimRuntime.validSnapshot(Vec3.ZERO, Vec3.ZERO, 512));
        assertFalse(SourceRangedAimRuntime.validSnapshot(Vec3.ZERO, forward, Float.POSITIVE_INFINITY));
        assertFalse(SourceRangedAimRuntime.validSnapshot(Vec3.ZERO, forward, 4097));
    }

    @Test void coincidentMuzzleAndPointCannotInventAForwardDirection() {
        assertThrows(IllegalArgumentException.class,
                () -> SourceRangedAimRuntime.muzzleDirection(Vec3.ZERO, Vec3.ZERO));
    }

    @Test void insideVolumeReturnsForwardExitNotZeroOrMiss() {
        Vec3 min = new Vec3(-1, -1, -1), max = new Vec3(1, 1, 1), forward = new Vec3(0, 0, 1);
        assertEquals(1, SourceRangedAimRuntime.boxHitDistance(Vec3.ZERO, forward, min, max));
        assertEquals(3, SourceRangedAimRuntime.boxHitDistance(new Vec3(0, 0, -4), forward, min, max));
        assertEquals(2, SourceRangedAimRuntime.boxHitDistance(new Vec3(0, 0, -1), forward, min, max));
        assertTrue(Double.isNaN(SourceRangedAimRuntime.boxHitDistance(new Vec3(2, 0, 0), forward, min, max)));
        assertTrue(Double.isNaN(SourceRangedAimRuntime.boxHitDistance(new Vec3(0, 0, 4), forward, min, max)));
    }

    @Test void sourceSphereChoosesExitRootInsideAndEntryOutside() {
        Vec3 forward = new Vec3(0, 0, 1);
        assertEquals(2, SourceRangedAimRuntime.sphereHitDistance(Vec3.ZERO, forward, Vec3.ZERO, 2));
        assertEquals(4, SourceRangedAimRuntime.sphereHitDistance(new Vec3(0,0,-2), forward, Vec3.ZERO, 2));
        assertEquals(2, SourceRangedAimRuntime.sphereHitDistance(new Vec3(0,0,-4), forward, Vec3.ZERO, 2));
        assertTrue(Double.isNaN(SourceRangedAimRuntime.sphereHitDistance(new Vec3(0,0,4), forward, Vec3.ZERO, 2)));
    }
}
