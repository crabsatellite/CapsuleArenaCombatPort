package dev.capsulearena.client.camera;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceCameraOrientationTest {
    @Test void smallAndNoncardinalAnglesPreserveForwardWithoutFloatHalfAngleCancellation() {
        for(double yaw:new double[]{0,1e-6,0.022666668,0.4,1.7,3.0,-0.022666668,-2.9})
            for(double pitch:new double[]{-1.4,-0.0089,0,0.0089,1.4}) {
                double x=-Math.sin(yaw)*Math.cos(pitch),y=-Math.sin(pitch),z=Math.cos(yaw)*Math.cos(pitch);
                var q=SourceCameraOrientation.fromForward(x,y,z);
                double qx=q.x(),qy=q.y(),qz=q.z(),qw=q.w();
                assertEquals(x,-2*(qx*qz+qw*qy),3e-7);
                assertEquals(y,-2*(qy*qz-qw*qx),3e-7);
                assertEquals(z,-(1-2*(qx*qx+qy*qy)),3e-7);
            }
    }
}
