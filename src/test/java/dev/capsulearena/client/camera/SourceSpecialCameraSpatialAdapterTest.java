package dev.capsulearena.client.camera;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SourceSpecialCameraSpatialAdapterTest {
    @Test
    void minecraftYawZeroForwardIsSourceForwardNotRight() {
        var angles=SourceSpecialCameraTargetAngleKernel.fromMinecraft(
                0,0,0,0,0,0,4);
        assertEquals(0.0f,angles.signedHorizontal(),1.0e-6f);
    }

    @Test
    void targetCameraFixtureRetainsSmallNonzeroSignedAngle() {
        var angles=SourceSpecialCameraTargetAngleKernel.fromMinecraft(
                -0.5,0,-4,0,0,0,0);
        assertEquals((float)-Math.atan2(0.5,4.0),angles.signedHorizontal(),1.0e-6f);
    }

    @Test
    void minecraftYawNinetyFacesNegativeXAfterSingleReflection() {
        var angles=SourceSpecialCameraTargetAngleKernel.fromMinecraft(
                0,0,0,90,-4,0,0);
        assertEquals(0.0f,angles.signedHorizontal(),1.0e-6f);
    }
}
