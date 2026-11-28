package dev.capsulearena.client.animation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelFrameClockTest {
    private final Object world=new Object();
    private SourceModelFrameClock.Frame frame(long serial,float ticks){return new SourceModelFrameClock.Frame(world,serial,ticks,false,false);}
    @Test void firstDrawRetainsFrameZeroThenExactHostDeltaIsIndependentOfActorAge(){
        var cursor=new SourceModelFrameClock.Cursor();var frame=frame(1,.34f);var step=cursor.consume(frame);
        assertSame(frame,step.frame());assertTrue(step.scheduled());assertEquals(0,step.deltaTicks());
        assertEquals(SourceModelFrameClock.Status.SCHEDULED_BASELINE,step.status());
        var next=cursor.consume(frame(2,.34f));assertEquals(.34f,next.deltaTicks());assertEquals(.34f/20,next.seconds());
        float partial=.34f;assertEquals((float)(1<<24),(1<<24)+partial,"old age-derived producer discards sub-ticks");
    }
    @Test void pausedAndFrozenAreSkippedButActiveZeroIsAScheduledUpdate(){
        var cursor=new SourceModelFrameClock.Cursor();
        var paused=cursor.consume(new SourceModelFrameClock.Frame(world,1,19,true,false));
        assertEquals(SourceModelFrameClock.Status.SKIPPED_PAUSED,paused.status());assertEquals(0,paused.deltaTicks());assertEquals(0,paused.modelUpdateSerial());
        var frozen=cursor.consume(new SourceModelFrameClock.Frame(world,2,19,false,true));
        assertEquals(SourceModelFrameClock.Status.SKIPPED_FROZEN,frozen.status());assertEquals(0,frozen.modelUpdateSerial());
        var zero=cursor.consume(frame(3,0));assertTrue(zero.scheduled());assertEquals(1,zero.modelUpdateSerial());
        assertEquals(.25f,cursor.consume(frame(4,.25f)).deltaTicks(),"resume cannot accumulate pause/freeze time");
    }
    @Test void sameActualFrameCannotAdvanceTheFreeClockTwice(){
        var cursor=new SourceModelFrameClock.Cursor();var frame=frame(1,.34f);var first=cursor.consume(frame);var duplicate=cursor.consume(frame);
        assertEquals(SourceModelFrameClock.Status.DUPLICATE,duplicate.status());assertFalse(duplicate.scheduled());assertEquals(0,duplicate.deltaTicks());
        assertEquals(1,duplicate.modelUpdateSerial());assertSame(first,cursor.lastReceipt());assertEquals(1,cursor.duplicateDraws());
    }
    @Test void nativePlayerVehicleFreezeExemptionDoesNotStopItsClock(){
        var vehicle=new SourceModelFrameClock.Cursor();var ordinary=new SourceModelFrameClock.Cursor();
        vehicle.consume(frame(1,.3f));ordinary.consume(frame(1,.3f));
        var frozen=new SourceModelFrameClock.Frame(world,2,.34f,false,true);
        var exempt=vehicle.consume(frozen,false);assertTrue(exempt.scheduled());assertEquals(.34f,exempt.deltaTicks());assertFalse(exempt.entityFrozen());
        var stopped=ordinary.consume(frozen,true);assertFalse(stopped.scheduled());assertEquals(0,stopped.deltaTicks());assertTrue(stopped.entityFrozen());
    }
    @Test void parkedModelConsumesOnlyTheActualReentryFrameNotTheGap(){
        var active=new SourceModelFrameClock.Cursor();var parked=new SourceModelFrameClock.Cursor();
        active.consume(frame(1,.34f));parked.consume(frame(1,.34f));
        for(int serial=2;serial<120;serial++)active.consume(frame(serial,.34f));
        var returned=parked.consume(frame(120,.2f));assertEquals(.2f,returned.deltaTicks());assertEquals(2,returned.modelUpdateSerial());
    }
    @Test void independentFormsAndAssetReloadsHaveIndependentCursors(){
        var banks=new dev.capsulearena.client.render.SourceModelAppearanceBank();var asset=new Object();
        var a=banks.resolve("a",asset,java.util.List::of);var b=banks.resolve("b",asset,java.util.List::of);var frame=frame(1,.34f);
        assertTrue(a.frameClock().consume(frame).scheduled());assertTrue(b.frameClock().consume(frame).scheduled());
        assertSame(a,banks.resolve("a",asset,java.util.List::of));
        var fresh=banks.resolve("a",new Object(),java.util.List::of);assertNotSame(a.frameClock(),fresh.frameClock());assertTrue(fresh.frameClock().consume(frame).scheduled());
    }
    @Test void wrongWorldReorderedOrConflictingReceiptsCannotMutateHistory(){
        var cursor=new SourceModelFrameClock.Cursor();var accepted=cursor.consume(frame(2,.34f));
        assertThrows(IllegalStateException.class,()->cursor.consume(frame(1,.2f)));
        assertThrows(IllegalStateException.class,()->cursor.consume(frame(2,.2f)));
        assertThrows(IllegalStateException.class,()->cursor.consume(new SourceModelFrameClock.Frame(new Object(),3,.2f,false,false)));
        assertSame(accepted,cursor.lastReceipt());assertEquals(2,cursor.consume(frame(3,.2f)).modelUpdateSerial());
    }
    @Test void invalidHostInputsAreRejectedWithoutInventingAClamp(){
        assertThrows(IllegalArgumentException.class,()->frame(0,1));assertThrows(IllegalArgumentException.class,()->frame(1,-1));
        assertThrows(IllegalArgumentException.class,()->frame(1,Float.NaN));assertThrows(IllegalArgumentException.class,()->frame(1,Float.POSITIVE_INFINITY));
        var cursor=new SourceModelFrameClock.Cursor();cursor.consume(frame(1,1));
        assertEquals(27,cursor.consume(frame(2,27)).deltaTicks(),"a stalled frame retains its actual host time");
    }
    @Test void certifiedWholeModelWaitsOnCurrentAdmissionAndUsesExactLogicalNotRenderDelta(){
        var logical=new SourceWorldLogicalClock(world);var cursor=new SourceModelFrameClock.Cursor();
        var no=logical.begin(world,1,0,false);
        assertEquals(SourceModelFrameClock.Status.SKIPPED_LOGICAL,cursor.consumeLogical(frame(1,0),false,no).status());
        assertEquals(0,cursor.lastReceipt().modelUpdateSerial());
        var first=logical.begin(world,2,1,false);var baseline=cursor.consumeLogical(frame(2,1),false,first);
        assertEquals(SourceModelFrameClock.Status.SCHEDULED_BASELINE,baseline.status());assertEquals(0,baseline.deltaTicks());
        var next=logical.begin(world,3,1,false);var draw=frame(3,7);
        var scheduled=cursor.consumeLogical(draw,false,next);
        assertEquals(SourceModelFrameClock.Status.SCHEDULED,scheduled.status());
        assertSame(next,scheduled.logicalFrame());assertEquals(next.logicalSeconds()*20f,scheduled.deltaTicks());
        assertNotEquals(draw.gameDeltaTicks(),scheduled.deltaTicks());
        assertEquals(SourceModelFrameClock.Status.DUPLICATE,cursor.consumeLogical(draw,false,next).status());
    }
    @Test void staleMissingAndAnotherLogicalWorldCannotInstallAnOpportunity(){
        var logical=new SourceWorldLogicalClock(world);var cursor=new SourceModelFrameClock.Cursor();
        var first=logical.begin(world,1,1,false);cursor.consumeLogical(frame(1,1),false,first);
        assertEquals(SourceModelFrameClock.Status.SKIPPED_LOGICAL,cursor.consumeLogical(frame(2,1),false,first).status());
        assertEquals(SourceModelFrameClock.Status.SKIPPED_LOGICAL,cursor.consumeLogical(frame(3,1),false,null).status());
        var otherWorld=new Object();var other=new SourceWorldLogicalClock(otherWorld);var foreign=other.begin(otherWorld,4,1,false);
        assertThrows(IllegalStateException.class,()->cursor.consumeLogical(frame(4,1),false,foreign));
        assertEquals(1,cursor.lastReceipt().modelUpdateSerial());
    }
}
