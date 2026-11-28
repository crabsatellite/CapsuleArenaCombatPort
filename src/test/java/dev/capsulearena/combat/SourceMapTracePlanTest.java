package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class SourceMapTracePlanTest {
    @Test void mapHasLiteralFiveFiveAndLengthOverNinetyNotOrdinaryTraceScale() {
        var p=SourceMapTracePlan.compile("Fxrs\\0335.zfx",Vec3.ZERO,new Vec3(0,0,57.5));
        assertTrue(p.active());assertEquals(5,p.scale().x());assertEquals(5,p.scale().y());
        assertEquals(2300.0/90,p.scale().z(),1e-12);
        assertEquals(-1,p.right().x(),1e-12);assertEquals(0,p.right().y(),1e-12);assertEquals(0,p.right().z(),1e-12);
        assertEquals(-1,p.right().dot(p.up().cross(p.forward())),1e-12,
                "a reflected source free-effect basis is not an invented MC right-handed basis");
    }
    @Test void pitchedUpStaysLiteralButSetterNormalizesRightAndTracksNewMuzzle() {
        var p=SourceMapTracePlan.compile("Fxrs\\0335.zfx",new Vec3(2,3,4),new Vec3(2,9,12));
        assertEquals(1,p.right().length(),1e-12);assertEquals(.8,p.up().length(),1e-12);
        assertEquals(-1,p.right().x(),1e-12,"BF51D0 normalizes only rebuilt right;it preserves supplied up");
        assertEquals(400.0/90,p.scale().z(),1e-12);
        assertEquals(new Vec3(2,3,4),p.start());
    }
    @Test void emptyBlankAndSingularSourceBasesDoNotInventAVisibleBeam() {
        assertFalse(SourceMapTracePlan.compile("",Vec3.ZERO,new Vec3(0,0,5)).active());
        assertFalse(SourceMapTracePlan.compile("a.zfx",Vec3.ZERO,Vec3.ZERO).active());
        assertFalse(SourceMapTracePlan.compile("a.zfx",Vec3.ZERO,new Vec3(0,5,0)).active());
    }
}
