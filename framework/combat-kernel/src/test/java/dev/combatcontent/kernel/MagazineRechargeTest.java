package dev.combatcontent.kernel;

import org.junit.jupiter.api.Test;
import static dev.combatcontent.kernel.MagazineRecharge.*;
import static org.junit.jupiter.api.Assertions.*;

class MagazineRechargeTest {
    @Test void perUpdateDiscardAndEmptyMagazineHaveDistinctLiteralBehavior() {
        var round=new Policy(Mode.PER_ROUND,5,3,Overflow.DISCARD,Full.KEEP);
        assertEquals(new State(1,4),advance(round,0,10,0,4));assertEquals(new State(3,0),advance(round,0,10,0,100));
        var magazine=new Policy(Mode.EMPTY_MAGAZINE,5,3,Overflow.DISCARD,Full.KEEP);
        assertEquals(new State(10,0),advance(magazine,0,10,0,4));assertEquals(new State(5,3),advance(magazine,5,10,3,4));
        assertEquals(new State(10,3),advance(round,10,10,3,1));
    }
    @Test void carryAndFullResetDoNotLoseOrDoubleApplyRemainders() {
        var policy=new Policy(Mode.PER_ROUND,5,1,Overflow.CARRY,Full.CLEAR);
        assertEquals(new State(2,3),advance(policy,0,10,0,13));assertEquals(new State(10,0),advance(policy,9,10,4,13));
        assertEquals(new State(10,0),advance(policy,10,10,3,1));
        assertEquals(new State(1,0),advance(new Policy(Mode.PER_ROUND,0,1,Overflow.DISCARD,Full.KEEP),0,2,0,0));
        assertThrows(IllegalArgumentException.class,()->advance(policy,0,10,0,Float.NaN));
        assertThrows(IllegalArgumentException.class,()->new Policy(Mode.PER_ROUND,0,1,Overflow.CARRY,Full.CLEAR));
        assertThrows(IllegalArgumentException.class,()->advance(policy,-1,10,0,1));
    }
}
