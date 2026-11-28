package dev.capsulearena.vfx;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceEffectFirstInitializationTest {
    @Test void firstRangesUseZThenYThenXThenCountdownAndAdmissionDoesNotReplay(){
        var random=new SourceCrtRandom(7);var reference=new SourceCrtRandom(7);
        float z=reference.range(3,-3),y=reference.range(2,-2),x=reference.range(1,-1),time=reference.range(.2f,.8f);
        var state=new SourceEffectFirstInitialization();var value=state.begin(random,new float[]{1,-1,2,-2,3,-3},new float[]{.2f,.8f});
        assertEquals(x,value.offset().x());assertEquals(y,value.offset().y());assertEquals(z,value.offset().z());assertEquals(time,value.countdown());assertEquals(7,value.randomBefore());assertEquals(reference.state(),value.randomAfterRanges());
        int after=random.state();assertNull(state.begin(random,new float[6],new float[2]));assertEquals(after,random.state());assertSame(value,state.admitted());
    }
    @Test void constantRangesDoNotAdvanceRandomAndFirstUpdateIsLiteralNativeMillisecond(){
        var random=new SourceCrtRandom(7);var value=new SourceEffectFirstInitialization().begin(random,new float[]{1,1,2,2,3,3},new float[]{5,5});
        assertEquals(7,random.state());assertEquals(5,value.countdown());assertEquals(0x3A83126F,Float.floatToIntBits(SourceEffectFirstInitialization.FIRST_TRUTH_UPDATE_SECONDS));
    }
    @Test void productionDoesNotSampleEmitterTimersInConstructorAndExecutesLazyResetPerSibling()throws Exception{
        String emitter=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEmitter.java"));
        String ctor=emitter.substring(emitter.indexOf("public ArenaEmitter("),emitter.indexOf("public void tick("));
        assertFalse(ctor.contains("randRange("));assertTrue(ctor.contains("this.initialDelay = this.autoResetTime = 0f"));
        String effect=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        int loop=effect.indexOf("for (ArenaEmitter em : emitters)");
        assertTrue(effect.indexOf("em.initializeSourceControllerIfNeeded()",loop)<effect.indexOf("em.tick(deltaSeconds",loop));
        assertTrue(effect.contains("truthUpdate(SourceEffectFirstInitialization.FIRST_TRUTH_UPDATE_SECONDS)"));
    }
    @Test void legacyHostAdapterKeepsLogicalAndRenderCallsSeparate()throws Exception{
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        int frame=source.indexOf("public void advanceRenderFrame(float deltaSeconds)");
        int logical=source.indexOf("updateSourceLogical(deltaSeconds)",frame);
        int render=source.indexOf("advanceRenderQueue(deltaSeconds);",frame);
        int hidden=source.indexOf("if(!sourceChildRenderAdmitted)return;",frame);
        int queue=source.indexOf("SourceEffectRenderClock.advance",frame);
        assertTrue(frame>=0&&logical>frame&&logical<render&&render<hidden&&hidden<queue,
                "static wiring guard only; supplied actual GameTest proves the effect/latch behavior");
        assertTrue(source.contains("return wasSourceParentPushAdmitted()&&sourceChildRenderAdmitted&&sourceOpacityState.queueEntered()"));
        assertTrue(source.contains("renderEnabled && wasSourceRenderQueueEntered()"));
    }
}
