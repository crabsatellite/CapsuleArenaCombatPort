package dev.capsulearena.combat;

import dev.combatcontent.kernel.SampledActionClock;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceActionKernelAdapterTest {
    @Test void exactlyOneDeclaredBackendOwnsLivePlanOrRetainedState()throws Exception{
        var profile=new SourceActionTiming.Profile("fixture","action","clip",List.of(new SourceActionTiming.Control(1,0,12,1)));
        var field=SourceOwnerAxisMotionCursor.class.getDeclaredField("liveClock");field.setAccessible(true);
        var live=new SourceOwnerAxisMotionCursor(profile,5,1);
        assertInstanceOf(SampledActionClock.class,field.get(live));assertEquals(.5f,live.advanceSourceUpdateReceipt().frame());
        assertEquals(1,((SampledActionClock<?>)field.get(live)).snapshot().step());
        var plan=SourceActionTiming.resolveSampled(profile,5,1);var playback=new SourceOwnerAxisMotionCursor(plan);
        assertNull(field.get(playback));assertEquals(1,playback.advanceSourceUpdateReceipt().sourceUpdate());
        final int[] consumed={0};final boolean[] cancelled={false};
        var retained=new SourceOwnerAxisMotionCursor.RawClock(){
            public SourceOwnerAxisMotionCursor.Receipt consumeModelReceipt(){consumed[0]++;return new SourceOwnerAxisMotionCursor.Receipt(consumed[0],0,.5f,1,List.of(),List.of(),false);}
            public SourceOwnerAxisMotionCursor.Snapshot snapshot(){return new SourceOwnerAxisMotionCursor.Snapshot(consumed[0],.5f,1,1,0,0,0);}
            public void writeExternalRate(float rate){}public void cancel(){cancelled[0]=true;}public boolean finished(){return false;}
        };
        var adopted=new SourceOwnerAxisMotionCursor(profile,5,1,retained);
        assertNull(field.get(adopted),"retained MODEL must not allocate even an unused second action clock");
        assertEquals(1,adopted.advanceSourceUpdateReceipt().sourceUpdate());assertEquals(1,consumed[0]);
        adopted.cancel();assertTrue(cancelled[0]);assertEquals(1,consumed[0]);
    }
}
