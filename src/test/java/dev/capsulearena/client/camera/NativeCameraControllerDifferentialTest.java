package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import dev.capsulearena.test.NativeCameraControllerOracle;
import static org.junit.jupiter.api.Assertions.*;

class NativeCameraControllerDifferentialTest {
    @Test void nativeProfileOrbitBoostAndScaleWindowsMatch() throws Exception {
        var result=NativeCameraControllerOracle.verify(Path.of(""));
        assertEquals(2784,result.poses());assertEquals(348,result.references());
    }
    @Test void lockCameraFollowsUnitAnglesAndKeepsTheSourceReleaseWindow() {
        var follow = new SourceOrbitCamera.LockFollow(new SourceOrbitCamera.Angles(0, 0));
        var command = new SourceOrbitCamera.Angles(1, -.4f);
        float yaw = 0;
        float pitch = 0;
        for (int i = 0; i < 6; i++) {
            var actual = follow.update(command, true);
            yaw += (1 - yaw) * .1f;
            pitch += (-.4f - pitch) * .1f;
            assertEquals(yaw, actual.yaw(), 1e-6f);
            assertEquals(pitch, actual.pitch(), 1e-6f);
        }
        var released = new SourceOrbitCamera.Angles(-.2f, .2f);
        for (int i = 0; i < 29; i++) {
            follow.update(released, false);
            assertTrue(follow.filtering());
        }
        assertEquals(released, follow.update(released, false));
        assertFalse(follow.filtering());
    }

    @Test void lockedYawFollowsTheShortArcAcrossTheHeadingBoundary() {
        var start = new SourceOrbitCamera.Angles((float)Math.toRadians(359), 0);
        var command = new SourceOrbitCamera.Angles((float)Math.toRadians(1), 0);
        var follow = new SourceOrbitCamera.LockFollow(start);
        var actual = follow.update(command, true);
        assertEquals(359.2, Math.toDegrees(actual.yaw()), 1e-4);
    }

    @Test void collisionReturnRetainsTheNativeStrictFourUnitDeadband() {
        var camera=new SourceOrbitCamera(new SourceOrbitCamera.Profile(230,-230,115),1);
        camera.updateObstruction(13);camera.updateObstruction(0);assertEquals(9,camera.snapshot().push());
        camera.updateObstruction(0);camera.updateObstruction(0);camera.updateObstruction(0);
        assertEquals(1,camera.snapshot().push());
    }
}
