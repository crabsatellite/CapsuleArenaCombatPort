package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SourceMapWeaponVolumeTest {
    @Test void sourceFullDimensionsUseFortyWorldUnitsPerBlock() {
        var box = SourceMapWeaponVolume.create(Vec3.ZERO, new Vec3(0,0,57.5), 80, 120);
        assertEquals(1, box.halfWidth());
        assertEquals(1.5, box.halfHeight());
        assertEquals(28.75, box.halfLength());
        assertEquals(1, box.right().x());
        assertEquals(0, box.right().y(), 1e-12);
        assertEquals(0, box.right().z(), 1e-12);
        assertEquals(0, box.up().x(), 1e-12);
        assertEquals(1, box.up().y(), 1e-12);
        assertEquals(0, box.up().z(), 1e-12);
        assertEquals(150, SourceMapWeaponVolume.CAMERA_FAR_BLOCKS);
        assertTrue(box.intersectsSphere(new Vec3(1.5,0,10), 0.5));
        assertFalse(box.intersectsSphere(new Vec3(1.50001,0,10), 0.5));
        assertTrue(box.intersectsSphere(new Vec3(0,0,57.75), 0.25));
        assertFalse(box.intersectsSphere(new Vec3(0,0,57.751), 0.25));
        assertFalse(box.intersectsSphere(new Vec3(0,0,-1), 0.5));
    }

    @Test void inverseSphereQueryMustNotNormalizePitchedSourceAxes() {
        var box = SourceMapWeaponVolume.create(Vec3.ZERO, new Vec3(0,6,8), 80, 80);
        assertEquals(0.8, box.right().length(), 1e-12);
        assertEquals(0.8, box.up().length(), 1e-12);
        // BF9640 takes x/0.8 and keeps radius .5: maximum world x is 1.2, not 1.5.
        assertTrue(box.intersectsSphere(box.center().add(new Vec3(1.199,0,0)), 0.5));
        assertFalse(box.intersectsSphere(box.center().add(new Vec3(1.201,0,0)), 0.5));
        assertEquals(0.8, box.extent().x(), 1e-12);
    }

    @Test void yawedBoxHitsAlongItsWholeLengthWithoutFirstVictimAndRejectsCornerMisses() {
        var box = SourceMapWeaponVolume.create(Vec3.ZERO, new Vec3(10,0,10), 80,80);
        assertTrue(box.intersectsBox(new Vec3(1,-0.5,1), new Vec3(2,0.5,2)));
        assertTrue(box.intersectsBox(new Vec3(8,-0.5,8), new Vec3(9,0.5,9)));
        assertFalse(box.intersectsBox(new Vec3(1,-0.5,7), new Vec3(2,0.5,8)));
        assertFalse(box.intersectsBox(new Vec3(-2,-0.5,-2), new Vec3(-1,0.5,-1)));
        assertFalse(box.intersectsBox(new Vec3(12,-0.5,12), new Vec3(13,0.5,13)));
    }

    @Test void pitchedBoxRetainsTheNativeSatFaceAndCrossAxisRules() {
        var box = SourceMapWeaponVolume.create(new Vec3(2,3,4), new Vec3(8,11,14),80,120);
        Vec3 c = box.center();
        assertTrue(box.intersectsBox(c.subtract(new Vec3(.25,.25,.25)),c.add(new Vec3(.25,.25,.25))));
        // A broad AABB candidate at an empty corner is not a volume hit.
        Vec3 e = box.extent();
        Vec3 miss = c.add(new Vec3(e.x(), -e.y(), e.z()));
        assertFalse(box.intersectsBox(miss.subtract(new Vec3(.1,.1,.1)),miss.add(new Vec3(.1,.1,.1))));
    }

    @Test void verticalAndEmptyNativeInverseCasesAreExplicitlyUnresolvedNotFabricated() {
        var vertical = SourceMapWeaponVolume.create(Vec3.ZERO,new Vec3(0,10,0),80,80);
        assertFalse(vertical.invertible());
        assertFalse(vertical.intersectsSphere(new Vec3(0,5,0),1));
        assertFalse(vertical.intersectsBox(new Vec3(-1,4,-1),new Vec3(1,6,1)));
        assertFalse(SourceMapWeaponVolume.create(Vec3.ZERO,Vec3.ZERO,80,80).invertible());
        assertThrows(IllegalArgumentException.class,
                () -> SourceMapWeaponVolume.create(Vec3.ZERO,new Vec3(0,0,10),-1,80));
    }
}
