package dev.capsulearena.vfx;
import dev.capsulearena.test.NativeEffectRenderClockOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;
class SourceEffectRenderClockTest {
    @Test void currentExeClockCallbacksMatchBitwise() throws Exception{
        var result=NativeEffectRenderClockOracle.verify(Path.of(""));assertEquals(768,result.directCases());assertEquals(4096,result.mainLoopFrames());
    }
    @Test void exactBoundaryIncludesZeroRemainderAndHonorsEarlyFinish(){
        var steps=new ArrayList<Float>();SourceEffectRenderClock.advance(.4f,1,x->{steps.add(x);return true;});
        assertEquals(java.util.List.of(.2f,.2f,0f),steps);
        assertEquals(1,SourceEffectRenderClock.advance(.4f,1,x->false));assertEquals(0,SourceEffectRenderClock.advance(.4f,0,x->true));
    }
}
