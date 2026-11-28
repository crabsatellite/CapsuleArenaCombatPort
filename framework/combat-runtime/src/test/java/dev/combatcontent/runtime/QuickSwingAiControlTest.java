package dev.combatcontent.runtime;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static dev.combatcontent.runtime.QuickSwingAiControl.*;
import static org.junit.jupiter.api.Assertions.*;

class QuickSwingAiControlTest {
    @Test void trackingEntryOwnsOneRollAndTheActualSwingRequestPreservesItsCueUntilAcknowledged(){
        var control=new QuickSwingAiControl(new Rules(80,35,16,120));var entry=new Entry(1,1,2,UUID.randomUUID());
        assertTrue(control.needsRoll(entry));assertEquals(35,control.entry(entry,0,true,true,true));
        assertFalse(control.needsRoll(entry));assertEquals(0,control.entry(entry,1,true,true,false));
        assertEquals(Directive.HOLD,control.update(entry,15,true,Pending.NONE));
        assertEquals(Directive.REQUEST_SWING,control.update(entry,16,true,Pending.NONE));
        assertEquals(Directive.HOLD,control.update(entry,17,true,Pending.SWING));
        control.cancel();assertEquals(-35,control.consumeRestoration());assertEquals(0,control.consumeRestoration());
    }
    @Test void protectionTargetLifeAndPendingOwnershipAbortWithoutASecondRoll(){
        var control=new QuickSwingAiControl(new Rules(80,35,16,120));var entry=new Entry(1,1,2,UUID.randomUUID());
        control.entry(entry,0,true,true,false);
        assertEquals(Directive.ORDINARY,control.update(entry,16,false,Pending.NONE));assertEquals(35,control.consumeRestoration());
        assertFalse(control.needsRoll(entry));
        var next=new Entry(1,2,2,UUID.randomUUID());control.entry(next,100,true,true,true);
        assertEquals(Directive.ORDINARY,control.update(next,110,true,Pending.OTHER));
        assertEquals(-35,control.consumeRestoration());
    }
}
