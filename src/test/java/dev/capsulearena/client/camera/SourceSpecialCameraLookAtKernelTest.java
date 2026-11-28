package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceSpecialCameraLookAtKernelTest {
    private static SourceSpecialCameraLookAtKernel.Vector v(double x,double y,double z){
        return new SourceSpecialCameraLookAtKernel.Vector(x,y,z);
    }
    @Test void smoothBranchAppliesLiteralPointOneOfRemainingVector() {
        var step=SourceSpecialCameraLookAtKernel.advanceAssailantLookAt(
                v(2,4,6),v(12,-6,26),true);
        assertEquals(2.02,step.value().x(),1e-6);assertEquals(3.98,step.value().y(),1e-6);
        assertEquals(6.04,step.value().z(),1e-6);assertTrue(step.active());
    }
    @Test void unsmoothedBranchReachesTargetInOneUpdate() {
        var target=v(-3,7,11);var step=SourceSpecialCameraLookAtKernel.advanceAssailantLookAt(
                v(0,0,0),target,false);assertEquals(target,step.value());assertTrue(step.active());
    }
    @Test void exactZeroDeltaClearsTheSourceLatch() {
        var value=v(1,2,3);var step=SourceSpecialCameraLookAtKernel.advanceAssailantLookAt(
                value,value,true);assertEquals(value,step.value());assertFalse(step.active());
    }
    @Test void ninetyDegreeSourceYawMatchesNativeTargetOffset() {
        var target=SourceSpecialCameraLookAtKernel.targetOffset(
                Float.intBitsToFloat(0x3FC90FDB));
        assertEquals(-400,target.x(),1e-4);assertEquals(100,target.y(),0);
        assertEquals(0,target.z(),4e-5);
    }
}
