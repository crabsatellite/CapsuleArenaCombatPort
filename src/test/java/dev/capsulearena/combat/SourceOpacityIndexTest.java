package dev.capsulearena.combat;

import dev.capsulearena.client.render.SourceModelFadeState;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The existing MC 20->60 opacity adapter, not original timer admission. */
class SourceOpacityIndexTest {
    @Test void largeAgesRetainAllThreeSubtickIndicesInLong(){
        assertEquals(50331648L,SourceStealthVisualRuntime.sourceUpdateIndex(1<<24,0));
        assertEquals(50331649L,SourceStealthVisualRuntime.sourceUpdateIndex(1<<24,.34f));
        assertEquals(50331650L,SourceStealthVisualRuntime.sourceUpdateIndex(1<<24,.67f));
        assertEquals(50331651L,SourceStealthVisualRuntime.sourceUpdateIndex(1<<24,1));
        assertEquals(6442450941L,SourceStealthVisualRuntime.sourceUpdateIndex(Integer.MAX_VALUE,0));
        assertEquals(6442450943L,SourceStealthVisualRuntime.sourceUpdateIndex(Integer.MAX_VALUE,.99f));
        assertEquals(6442450944L,SourceStealthVisualRuntime.sourceUpdateIndex(Integer.MAX_VALUE,1));
    }
    @Test void fractionalThirdBoundariesDoNotDependOnIntegerAge(){
        float a=1f/3,b=2f/3;
        for(int age:new int[]{0,1,1024,1<<23,1<<24,Integer.MAX_VALUE}){
            long base=3L*age;
            assertEquals(base,SourceStealthVisualRuntime.sourceUpdateIndex(age,Math.nextDown(a)));
            assertEquals(base+1,SourceStealthVisualRuntime.sourceUpdateIndex(age,a));
            assertEquals(base+1,SourceStealthVisualRuntime.sourceUpdateIndex(age,Math.nextDown(b)));
            assertEquals(base+2,SourceStealthVisualRuntime.sourceUpdateIndex(age,b));
        }
    }
    @Test void ordinarySafeSamplesKeepThePreviousAdapterResult(){
        for(int age:new int[]{0,1,20,1024,100000})for(float partial:new float[]{0,.1f,.32f,.34f,.66f,.67f,.99f,1}){
            float oldCombined=age+partial;
            long old=(long)Math.floor(oldCombined*3);
            assertEquals(old,SourceStealthVisualRuntime.sourceUpdateIndex(age,partial));
        }
    }
    @Test void tickBoundaryIsContinuousWithoutInventingAnOverflowEpoch(){
        for(int age:new int[]{0,1024,1<<23,1<<24,Integer.MAX_VALUE-1})
            assertEquals(SourceStealthVisualRuntime.sourceUpdateIndex(age,1),SourceStealthVisualRuntime.sourceUpdateIndex(age+1,0));
        assertEquals(0,SourceStealthVisualRuntime.sourceUpdateIndex(-1,.99f));
        assertEquals(0,SourceStealthVisualRuntime.sourceUpdateIndex(Integer.MIN_VALUE,0));
    }
    @Test void invalidPartialIntervalsAreNotSilentlyConvertedIntoTime(){
        for(float partial:new float[]{-.01f,Math.nextUp(1f),Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY})
            assertThrows(IllegalArgumentException.class,()->SourceStealthVisualRuntime.sourceUpdateIndex(20,partial));
    }
    @Test void agedElapsedStepsReachTheUnchangedFadeAndTriangleConsumers(){
        var fade=new SourceModelFadeState();fade.program(0,1,.02f);
        var root=SourceModelRootOpacityRuntime.advance(SourceModelRootOpacityRuntime.initial(),SourceUnitHurtState.RESPAWN,0);
        long previous=SourceStealthVisualRuntime.sourceUpdateIndex(1<<24,0);
        for(float partial:new float[]{.34f,.67f,1}){
            long current=SourceStealthVisualRuntime.sourceUpdateIndex(1<<24,partial);
            long elapsed=Math.max(0,current-previous);assertEquals(1,elapsed);previous=current;
            fade.advance(elapsed);root=SourceModelRootOpacityRuntime.advance(root,SourceUnitHurtState.RESPAWN,elapsed);
        }
        assertEquals(.06f,fade.current(),1e-7f);assertEquals(3,fade.snapshot().updates());
        assertEquals(4,root.counter());assertEquals(.5f,root.factor368());
    }
}
