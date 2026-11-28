package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Existing original493F30/495490 numeric evidence, Unit10001's literal triple.
 * No original/native process is executed by this bounded attribution test. */
class SourceBoostCameraAttributionTest {
    @Test void forwardBoostAloneExplainsTheCapturedHeightChange(){
        var camera=new SourceOrbitCamera(new SourceOrbitCamera.Profile(260,-260,135),1);
        var base=SourceOrbitCamera.pose(camera.snapshot(),0,SourceOrbitCamera.DEFAULT_PITCH,new SourceOrbitCamera.Vector(0,0,0));
        assertEquals(Float.floatToRawIntBits(132.05899047851562f),Float.floatToRawIntBits(base.position().y()));
        for(int n=0;n<64;n++)camera.update(true);
        assertEquals(2,camera.snapshot().boostPhase());
        var cap=SourceOrbitCamera.pose(camera.snapshot(),0,SourceOrbitCamera.DEFAULT_PITCH,new SourceOrbitCamera.Vector(0,0,0));
        // The native fixture stores GLOBAL Y at originY20. Subtracting20
        // after that f32 store loses one bit of the zero-origin offset; it is
        // not a bit-exact native oracle for a different translation origin.
        var nativeOrigin=SourceOrbitCamera.pose(camera.snapshot(),0,SourceOrbitCamera.DEFAULT_PITCH,new SourceOrbitCamera.Vector(0,20,0));
        assertEquals(Float.floatToRawIntBits(40.433822631835938f),Float.floatToRawIntBits(nativeOrigin.position().y()));
        assertEquals(3.3014748096466064,base.position().y()/40f);
        assertEquals(.5108456015586853,cap.position().y()/40f);
    }
    @Test void horizontalYawDoesNotEnterTheNativeOrbitYExpression(){
        var camera=new SourceOrbitCamera(new SourceOrbitCamera.Profile(260,-260,135),1);
        for(int n=0;n<64;n++)camera.update(true);
        Integer bits=null;
        for(float yaw:new float[]{0,.051518f,1.2f,4.7f}){
            var pose=SourceOrbitCamera.pose(camera.snapshot(),yaw,SourceOrbitCamera.DEFAULT_PITCH,new SourceOrbitCamera.Vector(0,0,0));
            int current=Float.floatToRawIntBits(pose.position().y());
            if(bits!=null)assertEquals(bits.intValue(),current);bits=current;
        }
    }
}
