package dev.combatcontent.runtime;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScriptActorClockTest {
    @Test void eventCallsAndSceneClockHaveDistinctStrictThresholds() {
        var actor=new ScriptActorClock();
        assertEquals(12,actor.changeStep(12));
        assertEquals(13,actor.changeStep(0));
        assertEquals(13,actor.step());
        for(int i=0;i<=60;i++)assertFalse(actor.checkEventTime(1));
        assertTrue(actor.checkEventTime(1));
        actor.resetEventTime();
        assertFalse(actor.checkEventTime(1));

        actor.initializeTimeCount(1000);
        assertFalse(actor.checkTimeCount(1,1060));
        assertFalse(actor.checkTimeCount(1,1061));
        assertTrue(actor.checkTimeCount(1,1061));
    }
    @Test void sampledSceneCounterKeepsTheUnsignedWrapBehavior() {
        var actor=new ScriptActorClock();
        actor.initializeTimeCount(65535);
        assertFalse(actor.checkTimeCount(1,65536));
        assertTrue(actor.checkTimeCount(1,65536));
    }
}
