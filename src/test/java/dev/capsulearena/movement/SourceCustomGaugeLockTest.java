package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceCustomGaugeLockTest {
    @Test void persistenceKnowledgeDoesNotPretendUnknownHistoryIsColdZero(){
        var lock=new SourceCustomGaugeLock();lock.rebuild(1000);lock.start(40);
        var restored=new SourceCustomGaugeLock();restored.rebuild(0);restored.restoreState(lock.latch(),lock.deadline());
        assertEquals(1,restored.latch());assertEquals(1040,restored.deadline());
        restored.rebuild(0);assertEquals(1,restored.latch());
        restored.restoreState(null,null);assertNull(restored.latch());assertNull(restored.deadline());
        assertThrows(IllegalArgumentException.class,()->restored.restoreState(256,0));
    }
    @Test void coldStateAndExplicitStartRetainEquality() {
        var lock=new SourceCustomGaugeLock();assertEquals(0,lock.latch());assertEquals(0,lock.deadline());
        lock.rebuild(1000);assertEquals(0,lock.latch());lock.start(42);
        assertEquals(1042,lock.deadline());lock.expire(1042);assertEquals(1,lock.latch());
        lock.expire(1043);assertEquals(0,lock.latch());
    }
    @Test void rebuildAndZeroDurationStartDoNotCancelOrRefreshRunningLatch() {
        var lock=new SourceCustomGaugeLock();lock.rebuild(500);lock.start(100);
        lock.rebuild(0);lock.start(200);assertEquals(1,lock.latch());assertEquals(600,lock.deadline());
        lock.rebuild(250);lock.start(500);assertEquals(750,lock.deadline());
    }
    @Test void preservesNativeUnsignedOrderEvenWhenDeadlineWraps() {
        var lock=new SourceCustomGaugeLock();lock.rebuild(1000);lock.start(-500);
        assertEquals(500,lock.deadline());lock.expire(-500);assertEquals(0,lock.latch());
        lock.start(-1500);assertEquals(-500,lock.deadline());lock.expire(0);
        assertEquals(1,lock.latch()); // not a wrap-corrected subtraction rewrite
    }
    @Test void unknownDurationDoesNotFabricateKnownLatchOnStart() {
        var lock=new SourceCustomGaugeLock();lock.rebuild(null);assertEquals(0,lock.latch());
        lock.start(100);assertNull(lock.latch());assertNull(lock.deadline());lock.expire(10000);assertNull(lock.latch());
        lock.rebuild(1000);lock.start(20);assertEquals(1,lock.latch());assertEquals(1020,lock.deadline());
    }
}
