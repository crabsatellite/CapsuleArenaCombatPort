package dev.capsulearena.vfx;
import dev.capsulearena.test.NativeEffectParentOracle;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class SourceEffectParentStateTest {
    @Test void currentExeParentMatrixAndAlphaGridMatches()throws Exception{assertEquals(864,NativeEffectParentOracle.verify(Path.of("")).samples());}
    @Test void actualEffectParticleOwnerUsesWorldTranslationOnlyForModeTwo()throws Exception {
        int count=0;
        for(var row:NativeEffectParentOracle.rows(Path.of(""))) {
            int mode=Integer.parseInt(row[1]),step=Integer.parseInt(row[6]);
            var local=new SourceParticleVelocityDirection.Vector(1+step,2-step,3+step*2);
            float[] world=new float[16];for(int i=0;i<16;i++)world[i]=NativeEffectParentOracle.f(row[19+i]);
            var owner=SourceEffectParentState.particleOwner(mode,local,world);
            assertEquals(NativeEffectParentOracle.f(row[11]),owner.x());
            assertEquals(NativeEffectParentOracle.f(row[12]),owner.y());
            assertEquals(NativeEffectParentOracle.f(row[13]),owner.z());count++;
        }
        assertEquals(864,count);
    }
    @Test void latchSurvivesModeChangeUntilExplicitRestore(){
        var state=new SourceEffectParentState();assertTrue(state.refreshWorldMatrix(1));assertFalse(state.refreshWorldMatrix(0));
        state.clearWorldMatrixLatch();assertTrue(state.refreshWorldMatrix(0));assertFalse(state.isLocked());
    }
    @Test void eligibilityDoesNotLatchUntilACompleteWorldSampleCommits(){
        var state=new SourceEffectParentState();assertTrue(state.shouldSampleWorld(1));
        assertFalse(state.isLocked());assertTrue(state.shouldSampleWorld(1));
        state.commitWorldSample(1);assertTrue(state.isLocked());assertFalse(state.shouldSampleWorld(1));
        state.clearWorldMatrixLatch();assertFalse(state.isLocked());assertTrue(state.shouldSampleWorld(1));
    }
}
