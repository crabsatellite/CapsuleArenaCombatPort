package dev.combatcontent.kernel;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModelPoseHistoryTest {
    private static float[] matrix(float x) { float[] m=new float[16];m[0]=m[5]=m[10]=m[15]=1;m[12]=x;return m; }
    @Test void orderedParentsUsePreviousOrCurrentStateWithoutSortingOrMutatingInputs() {
        float[][] previous={matrix(-10),matrix(-20),matrix(-30)};
        float[][] locals={matrix(1),matrix(2),matrix(3)};
        var next=OrderedModelTransforms.evaluate(new int[]{1,-1,1},locals,previous);
        assertEquals(-19,next[0][12]);assertEquals(2,next[1][12]);assertEquals(5,next[2][12]);
        assertEquals(-20,previous[1][12]);assertEquals(1,locals[0][12]);
        var following=OrderedModelTransforms.evaluate(new int[]{1,-1,1},locals,next);
        assertEquals(3,following[0][12]);assertEquals(5,following[2][12]);
        assertThrows(IllegalArgumentException.class,()->OrderedModelTransforms.evaluate(new int[]{3,-1,1},locals,previous));
        assertThrows(IllegalArgumentException.class,()->OrderedModelTransforms.evaluate(new int[]{1,-1,1},new float[][]{matrix(1)},previous));
    }
    @Test void storagePreservesOpaqueBitsSlotIdentityAndAtomicRejection() {
        var state=new ModelPoseHistory();Object a=new Object(),b=new Object();
        float[][] world={matrix(-0f)},sqt={{1,1,1,0,0,0,1,-0f,0,Float.intBitsToFloat(0x7fc01234)}};
        state.seed(world,sqt);assertNull(state.snapshotForPlay(a,false,null));
        assertEquals(0x80000000,Float.floatToRawIntBits(state.copyWorld()[0][12]));
        assertEquals(0x7fc01234,Float.floatToRawIntBits(state.copySqt()[0][9]));
        state.capture(world,sqt,a);assertNull(state.snapshotForPlay(b,false,null));assertNull(state.snapshotForPlay(b,true,b));assertNotNull(state.snapshotForPlay(b,true,a));
        state.copySqt()[0][7]=99;assertEquals(0x80000000,Float.floatToRawIntBits(state.copySqt()[0][7]));
        assertThrows(IllegalArgumentException.class,()->state.capture(world,new float[][]{new float[9]},b));assertEquals(2,state.revisions());
        assertThrows(IllegalStateException.class,()->state.seed(world,sqt));
        state.captureWorld(world);assertNull(state.copySqt());assertNull(state.snapshotForPlay(a,false));
    }
}
