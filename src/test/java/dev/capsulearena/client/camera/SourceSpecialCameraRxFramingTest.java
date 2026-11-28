package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceSpecialCameraRxFramingTest {
    @Test void rxScriptKeepsSourceUnitOriginInsideItsCinematicFrustum() {
        double minimumMargin=Double.POSITIVE_INFINITY,maximumAngle=0;int calls=0;
        for(float yaw:new float[]{0,(float)(Math.PI*.5),Float.intBitsToFloat(0x40490FDB)}) {
            var session=new SourceSpecialCameraScriptSession(43001,"ranged",
                    SourceCameraProfiles.requireSpecial("10001",1),true,false);
            var kernel=new SourceSpecialCameraViewKernel(yaw,Float.intBitsToFloat(0xBEC90FDB),session.snapshot());
            for(int update=0;update<180;update++) {
                session.invokeSourceScript((id,size)->0,0);session.advanceCameraSourceUpdate();
                var view=kernel.advance(session.snapshot(),SourceSpecialCameraViewKernel.Frame.fromYaw(yaw));
                var towardOrigin=SourceSpecialCameraViewKernel.Vector.ZERO.subtract(view.eye()).normalize();
                double dot=Math.max(-1,Math.min(1,(double)towardOrigin.x()*view.direction().x()
                        +(double)towardOrigin.y()*view.direction().y()+(double)towardOrigin.z()*view.direction().z()));
                double angle=Math.acos(dot);maximumAngle=Math.max(maximumAngle,angle);
                minimumMargin=Math.min(minimumMargin,view.fov()*.5-angle);
            }
            calls+=session.executedCameraPcs().size();
        }
        assertTrue(calls>0,"RX script never selected a camera block");
        assertTrue(minimumMargin>0,"RX origin left cinematic frustum maxAngle="+maximumAngle+" margin="+minimumMargin);
    }
}
