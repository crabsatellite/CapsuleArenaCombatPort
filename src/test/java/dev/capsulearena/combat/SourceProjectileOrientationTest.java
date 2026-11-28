package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceProjectileOrientationTest {
    @Test void ordinaryCameraPlaneTracksYawAndAimInsteadOfInventedWorldUp() {
        assertEquals(new Vec3(0,1,0),SourceProjectileOrientation.cameraSecondary(new Vec3(0,0,1),0));
        var up=SourceProjectileOrientation.cameraSecondary(new Vec3(-1,1,0).normalize(),90);
        assertEquals(Math.sqrt(.5),up.x(),1e-8);assertEquals(Math.sqrt(.5),up.y(),1e-8);
    }
    @Test void secondaryRollSurvivesAndExtraPiIsLocalBeforeWorldBasis() {
        float[] tm=SourceProjectileOrientation.ordinaryModelMatrix(new Vec3(0,0,1),new Vec3(1,0,0),.25f);
        // The ordinary emitted local Y belongs to secondary X, NOT world Y.
        assertEquals(.25f,tm[4],1e-8);assertEquals(0,tm[5],1e-8);
        assertEquals(-.25f,tm[1],1e-7);assertEquals(.25f,tm[10],1e-7);
        assertEquals(0x40490FDB,Float.floatToRawIntBits(SourceProjectileOrientation.MODEL_Y_ROTATION));
    }
    @Test void literalSecondaryIsNotGramSchmidtOrNormalizedAgain() {
        Vec3 secondary=new Vec3(0,.8,.6);
        float[] tm=SourceProjectileOrientation.ordinaryModelMatrix(new Vec3(0,0,1),secondary,1);
        assertEquals(.8f,tm[5],1e-8);assertEquals(.6f,tm[6],1e-8);
        assertEquals(1,tm[0],1e-6);
    }
    @Test void exactNodeThirdRowUsesSamePoseAndCoordinateBoundary() {
        float[] tm={1,0,0,0,0,0,-2,0,0,3,0,0,0,0,0,1};
        assertEquals(new Vec3(0,1,0),SourceRangedAimRuntime.namedNodeSecondary(tm,0));
        var snapshot=new SourceHardpointSnapshot(4,"14008",2,-1,0,1,0,true,0,0,1,true,0,1,0);
        assertTrue(snapshot.matches(4,"14008",2,-1));
        assertFalse(new SourceHardpointSnapshot(4,"14008",2,-1,0,1,0,true,0,0,1,true,0,2,0).matches(4,"14008",2,-1));
    }
    @Test void freeEffectConsumesSceneRowsWithoutTheModelsMeshReflectionOrPi() {
        var axes=SourceProjectileOrientation.freeEffectBasis(new Vec3(0,0,1),new Vec3(0,1,0));
        assertEquals(-1,axes[0].x(),1e-8);assertEquals(1,axes[1].y(),1e-8);assertEquals(1,axes[2].z(),1e-8);
    }
}
