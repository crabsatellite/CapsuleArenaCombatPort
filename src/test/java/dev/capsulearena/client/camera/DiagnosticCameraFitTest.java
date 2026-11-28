package dev.capsulearena.client.camera;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiagnosticCameraFitTest {
    @Test void sourceFovIsAlreadyRadiansAndNeverConvertedAgain() {
        assertEquals(4/Math.sin(Math.PI/8)+2.5,
                DiagnosticCameraFit.sphereDistance(4,SourceOrbitCamera.DEFAULT_FOV,2.5),1e-6);
    }
    @Test void declaredSphereFitsTheActualHalfFovExactly() {
        for(double radius:new double[]{.1,4,17,80})for(double fov:new double[]{Math.PI/6,Math.PI/4,Math.PI/2}) {
            double distance=DiagnosticCameraFit.sphereDistance(radius,fov,2.5)-2.5;
            assertEquals(fov*.5,Math.asin(radius/distance),1e-12);
        }
    }
    @Test void degreeOrDegenerateInputsFailClosed() {
        for(double fov:new double[]{0,45,Double.NaN})
            assertThrows(IllegalArgumentException.class,()->DiagnosticCameraFit.sphereDistance(4,fov,2.5));
    }
}
