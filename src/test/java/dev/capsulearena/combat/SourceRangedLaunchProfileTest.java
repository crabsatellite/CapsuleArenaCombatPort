package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceRangedLaunchProfileTest {
    @Test void flagIsLiteralRatherThanInferringItFromHomingType() {
        assertEquals(81,SourceRangedLaunchProfile.size());
        assertTrue(SourceRangedLaunchProfile.usesNodeDirection(41133));
        assertFalse(SourceRangedLaunchProfile.usesNodeDirection(40137));
        assertFalse(SourceRangedLaunchProfile.usesNodeDirection(28982));
    }
    @Test void nativeSecondRowIsNormalizedAndUsesTheRenderCoordinateAdapter() {
        float[] tm={1,0,0,0,0,0,-2,0,0,1,0,0,100,200,300,1};
        var forward=SourceRangedAimRuntime.namedNodeDirection(tm,0);
        assertEquals(0,forward.x(),1e-8);assertEquals(0,forward.y(),1e-8);assertEquals(1,forward.z(),1e-8);
        var left=SourceRangedAimRuntime.namedNodeDirection(tm,90);
        assertEquals(-1,left.x(),1e-8);assertEquals(0,left.z(),1e-8);
        tm[6]=0; assertEquals(SourceRangedAimRuntime.Vec3.ZERO,SourceRangedAimRuntime.namedNodeDirection(tm,0));
    }
}
