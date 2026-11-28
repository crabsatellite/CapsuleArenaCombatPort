package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RushRuntimeTest {
    @Test
    void tracksAcquireApproachImpactRecoveryWithoutImplicitTarget() {
        assertEquals("current-client-rush-paired-actions-source-bound",
                RushRuntime.SOURCE_MOTION_STATUS);
        RushRuntime runtime = new RushRuntime();
        runtime.begin(46032, 10, 1.0, 2.0, 3.0);
        assertEquals(RushRuntime.Phase.ACQUIRE, runtime.getPhase());
        assertEquals(-1, runtime.getTargetId());
        assertFalse(runtime.isDamageApplied());
        runtime.lockTarget(22);
        assertEquals(RushRuntime.Phase.APPROACH, runtime.getPhase());
        runtime.impact(18);
        assertEquals(RushRuntime.Phase.IMPACT, runtime.getPhase());
        assertTrue(runtime.isDamageApplied());
        runtime.recover();
        assertEquals(RushRuntime.Phase.RECOVERY, runtime.getPhase());
        runtime.clear();
        assertEquals(RushRuntime.Phase.IDLE, runtime.getPhase());
    }

    @Test
    void exactClientAssignmentsUseLiteralFourteenByTwoHundredOneTemplate() {
        assertTrue(RushRuntime.hasAuthenticatedClientMotion(15018, 46042));
        assertTrue(RushRuntime.hasAuthenticatedClientMotion(17029, 46032));
        assertTrue(RushRuntime.hasAuthenticatedClientMotion(25011, 61113));
        assertFalse(RushRuntime.hasAuthenticatedClientMotion(17029, 46042));
        assertTrue(RushRuntime.hasAuthenticatedClientMotion(22055, 46054));
        assertEquals(0.0, RushRuntime.sourceForwardBlocks(-1, 3), 0.0);
        assertEquals(14.0 / 40.0,
                RushRuntime.sourceForwardBlocks(3, 4), 0.0);
        assertEquals(201.0 * 14.0 / 40.0,
                RushRuntime.sourceForwardBlocks(3, 204), 1.0E-12);
        assertEquals(0.0, RushRuntime.sourceForwardBlocks(204, 240), 0.0);
        assertEquals(70.35, RushRuntime.SOURCE_FORWARD_TOTAL_BLOCKS, 1.0E-12);
    }

    @Test
    void authoritativeTwentyTpsClockConsumesThirtyFpsForwardEventsOnce() {
        RushRuntime runtime = new RushRuntime();
        runtime.begin(46042, 10, 0.0, 0.0, 0.0);
        runtime.beginSourceMotion(20);
        double travelled = 0.0;
        for (int tick = 20; tick <= 200; tick++) {
            travelled += runtime.advanceSourceMotion(tick);
        }
        assertEquals(204, runtime.getSourceMotionFrame());
        assertEquals(70.35, travelled, 1.0E-12);
        assertEquals(0.0, runtime.advanceSourceMotion(201), 0.0);
    }

    @Test
    void sourceForwardHeadingIsLatchedOnceInsteadOfHomingEveryTick() {
        RushRuntime runtime = new RushRuntime();
        runtime.begin(46042, 10, 0.0, 0.0, 0.0);
        assertFalse(runtime.latchSourceHeading(0.0, 0.0));
        assertTrue(runtime.latchSourceHeading(3.0, 4.0));
        assertEquals(0.6, runtime.getSourceHeadingX(), 1.0E-12);
        assertEquals(0.8, runtime.getSourceHeadingZ(), 1.0E-12);
        // A moving target does not mutate the local-forward action heading.
        assertEquals(0.6, runtime.getSourceHeadingX(), 1.0E-12);
        assertEquals(0.8, runtime.getSourceHeadingZ(), 1.0E-12);
    }
}
