package dev.combatcontent.runtime;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ScriptActorAttackCadenceTest {
    @Test void switchingOffSuccessionSpendsExactlyTheReloadedPause() {
        var cadence=new ScriptActorAttackCadence(60,30);
        cadence.setSuccession(true);
        assertTrue(cadence.advance(true,false,()->fail("held attack does not roll")));
        assertTrue(cadence.advance(true,false,()->fail("held attack does not roll")));
        cadence.setSuccession(false);
        for (int update=0;update<60;update++)
            assertFalse(cadence.advance(true,false,()->fail("pause does not roll")));
        var draws=new AtomicInteger();
        assertTrue(cadence.advance(true,false,()->{draws.incrementAndGet();return 127;}));
        for (int update=0;update<37;update++)
            assertFalse(cadence.advance(true,false,()->fail("pulse pause includes seven jitter updates")));
        assertTrue(cadence.advance(true,false,draws::incrementAndGet));
        assertEquals(2,draws.get());
    }

    @Test void movementOwnershipFreezesThePauseAndReleaseClearsOnlyTheInput() {
        var cadence=new ScriptActorAttackCadence(1,2);
        assertTrue(cadence.advance(true,false,()->0));
        assertTrue(cadence.advance(true,true,()->fail("movement holds the prior output")));
        cadence.release();
        assertFalse(cadence.advance(true,true,()->fail("movement holds the released output")));
        assertFalse(cadence.advance(true,false,()->fail("first remaining update")));
        assertFalse(cadence.advance(false,false,()->fail("no request")));
        assertFalse(cadence.advance(true,false,()->fail("second remaining update")));
        assertTrue(cadence.advance(true,false,()->0));
    }
}
