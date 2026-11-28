package dev.combatcontent.runtime;

import org.junit.jupiter.api.Test;

import static dev.combatcontent.runtime.ScriptActorAttackProbe.Kind.MELEE;
import static dev.combatcontent.runtime.ScriptActorAttackProbe.Kind.RANGED;
import static dev.combatcontent.runtime.ScriptActorAttackProbe.Observation.BLOCKED;
import static dev.combatcontent.runtime.ScriptActorAttackProbe.Observation.CLEAR;
import static dev.combatcontent.runtime.ScriptActorAttackProbe.Observation.TARGET_MISSING;
import static org.junit.jupiter.api.Assertions.*;

class ScriptActorAttackProbeTest {
    @Test void keepsSeparateProbeClocksWithOneResult() {
        var probe=new ScriptActorAttackProbe();
        assertTrue(probe.check(RANGED,10,500,false,()->CLEAR));
        assertTrue(probe.check(MELEE,10,1000,false,()->CLEAR));
        assertTrue(probe.check(RANGED,11,2499,false,()->fail("positive result is shared across target IDs")));
        assertTrue(probe.check(RANGED,11,2500,false,()->CLEAR));
        assertFalse(probe.check(MELEE,10,3000,false,()->BLOCKED));
        assertTrue(probe.check(RANGED,10,3000,false,()->CLEAR));
    }

    @Test void preservesTheBusyLatchAndChecksTimingAcrossClockWrap() {
        var probe=new ScriptActorAttackProbe();
        assertTrue(probe.check(RANGED,10,-1000,false,()->CLEAR));
        assertTrue(probe.check(RANGED,10,999,false,()->fail("clock wrapped but window is still open")));
        assertTrue(probe.check(RANGED,10,1000,true,()->fail("attack owns the state")));
        assertFalse(probe.check(RANGED,0,1000,true,()->fail("zero target must clear immediately")));
        assertFalse(probe.check(MELEE,10,7500,true,()->fail("busy latch does not re-probe")));
    }

    @Test void missingTargetDoesNotStartAnotherProbeWindow() {
        var probe=new ScriptActorAttackProbe();
        assertTrue(probe.check(RANGED,10,50,false,()->CLEAR));
        assertFalse(probe.check(RANGED,11,2050,false,()->TARGET_MISSING));
        assertTrue(probe.check(MELEE,10,2500,false,()->CLEAR));
        assertFalse(probe.check(RANGED,10,2500,false,()->BLOCKED));
    }
}
