package dev.capsulearena.client.animation;

import dev.capsulearena.client.camera.SourceInputClock;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Source-shaped kernel/application publication, explicit MC game-time adapter.
 * No original clock equivalence, model/effect scheduler or client-render claim. */
class SourceWorldLogicalClockTest {
    @Test void firstZeroHasNoLogicalReceiptButDoesPublishTheRenderAccumulator(){
        var world=new Object();var clock=new SourceWorldLogicalClock(world);var frame=clock.begin(world,1,0,false);
        assertEquals(SourceWorldLogicalClock.Status.NOT_ADMITTED,frame.status());assertNull(frame.logicalBits());
        assertEquals(0,frame.renderPublicationBits());assertThrows(IllegalStateException.class,frame::logicalSeconds);
        assertEquals(Float.floatToRawIntBits(1f/60),Float.floatToRawIntBits(frame.before().interval()));
        assertSame(frame,clock.current());assertTrue(clock.ownsCurrent(frame));
    }
    @Test void oneImmutableReceiptIsReusableAndNotASubstituteForRenderSeconds(){
        var world=new Object();var clock=new SourceWorldLogicalClock(world);var frame=clock.begin(world,1,1,false);
        assertEquals(SourceWorldLogicalClock.Status.ADMITTED,frame.status());assertEquals(.05f,frame.logicalSeconds());
        // deadline remains positive; native +20 is not published in this call.
        assertNull(frame.renderPublicationBits());assertEquals(.05f,frame.afterKernel().totalElapsed());
        for(int i=0;i<10;i++)assertEquals(Float.floatToRawIntBits(.05f),frame.logicalBits());
        assertSame(frame,clock.current());assertEquals(frame.afterRenderPublication(),clock.state());
    }
    @Test void pauseSkipsTheKernelRatherThanCallingItWithZero(){
        var world=new Object();var clock=new SourceWorldLogicalClock(world);var first=clock.begin(world,1,1,false);
        var paused=clock.begin(world,2,20,true);
        assertEquals(SourceWorldLogicalClock.Status.SKIPPED_PAUSED,paused.status());assertNull(paused.logicalBits());
        assertNull(paused.renderPublicationBits());assertEquals(first.afterRenderPublication(),clock.state());
        assertSame(paused.before(),paused.afterKernel());assertSame(paused.afterKernel(),paused.afterRenderPublication());
        assertFalse(clock.ownsCurrent(first));
        var resumed=clock.begin(world,3,0,false);
        assertEquals(SourceWorldLogicalClock.Status.ADMITTED,resumed.status(),"native retained positive deadline can admit zero");
        assertEquals(0,resumed.logicalBits());
    }
    @Test void limiterAndGreaterThanOneResetRemainTheNativeBranchesNotGenericClamp(){
        var world=new Object();var clock=new SourceWorldLogicalClock(world);var limited=clock.begin(world,1,10,false);
        assertEquals(Float.floatToRawIntBits(SourceInputClock.MAX_STEP_SECONDS),limited.logicalBits());
        assertEquals(.5f-SourceInputClock.MAX_STEP_SECONDS,limited.afterKernel().carry());
        var large=new SourceWorldLogicalClock(world).begin(world,1,40,false);
        assertEquals(Float.floatToRawIntBits(2),large.logicalBits());assertEquals(0,large.afterKernel().carry());
    }
    @Test void renderPublicationMovesAccumulatedPlus1CToPlus20OnlyAtItsOwnGate(){
        var world=new Object();var clock=new SourceWorldLogicalClock(world);
        var first=clock.begin(world,1,.1f,false);
        assertEquals(Float.floatToRawIntBits(.1f/20f),first.logicalBits());
        assertEquals(first.logicalBits(),first.renderPublicationBits());
        assertEquals(0,first.afterRenderPublication().totalElapsed());
        assertEquals(Float.intBitsToFloat(first.renderPublicationBits()),first.afterRenderPublication().reserved());
        var next=clock.begin(world,2,.1f,false);
        assertEquals(SourceWorldLogicalClock.Status.NOT_ADMITTED,next.status());assertNull(next.logicalBits());
        assertEquals(Float.floatToRawIntBits(.1f/20f),next.renderPublicationBits());
    }
    @Test void duplicateWorldFrameForeignWorldAndBadDeltaNeverAdvanceTheProducer(){
        var world=new Object();var clock=new SourceWorldLogicalClock(world);var first=clock.begin(world,1,.1f,false);
        var before=clock.state();
        assertThrows(IllegalStateException.class,()->clock.begin(world,1,1,false));
        assertThrows(IllegalStateException.class,()->clock.begin(new Object(),2,1,false));
        for(float bad:new float[]{Float.NaN,Float.POSITIVE_INFINITY,-1})
            assertThrows(IllegalArgumentException.class,()->clock.begin(world,2,bad,false));
        assertSame(first,clock.current());assertEquals(before,clock.state());
        var replacement=new SourceWorldLogicalClock(world).begin(world,1,.1f,false);
        assertNotEquals(first.scope(),replacement.scope());assertFalse(clock.ownsCurrent(replacement));
    }
}
