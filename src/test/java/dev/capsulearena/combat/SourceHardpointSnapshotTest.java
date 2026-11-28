package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceHardpointSnapshotTest {
    @Test void directionIsBoundToTheSameIdentityAndRejectsMalformedVectors() {
        var sample=new SourceHardpointSnapshot(24,"14008",2,-1,1,2,3,true,0,1,0);
        assertTrue(sample.matches(24,"14008",2,-1));
        assertFalse(sample.matches(24,"14009",2,-1));
        for(double x:new double[]{Double.NaN,Double.POSITIVE_INFINITY,2})
            assertFalse(new SourceHardpointSnapshot(24,"14008",2,-1,1,2,3,true,x,1,0).matches(24,"14008",2,-1));
        assertTrue(new SourceHardpointSnapshot(24,"14008",2,-1,1,2,3,true,0,0,0).matches(24,"14008",2,-1));
    }
    @Test
    void exactEntityFormSlotAndFunnelAmmoCannotBeRetaggedAtSendOrUse() {
        var node6 = new SourceHardpointSnapshot(24, "14004", 2, 6, 1, 2, 3);
        assertTrue(node6.matches(24, "14004", 2, 6));
        assertFalse(node6.matches(25, "14004", 2, 6));
        assertFalse(node6.matches(24, "14005", 2, 6));
        assertFalse(node6.matches(24, "14004", 1, 6));
        assertFalse(node6.matches(24, "14004", 2, 5));
        assertFalse(node6.matches(24, "14004", 2, -1));
        var rifle = new SourceHardpointSnapshot(24, "10001", 1, -1, 1, 2, 3);
        assertTrue(rifle.matches(24, "10001", 1, SourceHardpointSnapshot.AMMO_INDEPENDENT));
    }

    @Test
    void malformedCoordinatesAndTickWrapCannotBecomeFreshValidSamples() {
        for (double x : new double[]{Double.NaN, Double.POSITIVE_INFINITY, 16.01})
            assertFalse(new SourceHardpointSnapshot(24, "14004", 2, 6, x, 0, 0)
                    .matches(24, "14004", 2, 6));
        assertFalse(new SourceHardpointSnapshot(24, null, 2, 6, 0, 0, 0)
                .matches(24, "14004", 2, 6));
        assertTrue(SourceHardpointSnapshot.fresh(108, 100, 8));
        assertFalse(SourceHardpointSnapshot.fresh(109, 100, 8));
        assertFalse(SourceHardpointSnapshot.fresh(99, 100, 8));
        assertFalse(SourceHardpointSnapshot.fresh(Integer.MIN_VALUE, Integer.MAX_VALUE, 8));
    }
}
