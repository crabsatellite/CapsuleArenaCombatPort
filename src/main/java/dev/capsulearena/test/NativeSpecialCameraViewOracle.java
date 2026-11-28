package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceSpecialCameraStateMachine;
import dev.capsulearena.client.camera.SourceSpecialCameraViewKernel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** View/eye differential for the real CPlayerCamera Update sequence. */
public final class NativeSpecialCameraViewOracle {
    private NativeSpecialCameraViewOracle() {}
    public record Result(int states,double maximumEyeError,double maximumDirectionError,
                         double maximumInternalError) {}
    public static Result verify(Path root) throws Exception {
        String text;try(var input=new GZIPInputStream(Files.newInputStream(root.resolve(
                (ContentIdentity.researchPrefix()+"map/native-camera/special-camera.csv.gz"))))){text=new String(input.readAllBytes(),StandardCharsets.UTF_8);}
        List<String[]> rows=new ArrayList<>();for(String line:text.split("\\R")){String[] r=line.split(",");if(r.length>=64&&r[0].equals("state")&&r[1].equals("027F"))rows.add(r);}
        require(rows.size()==14,"expanded native view rows missing");
        var camera=new SourceSpecialCameraStateMachine(new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1));
        var viewKernel=new SourceSpecialCameraViewKernel(0,Float.intBitsToFloat(0xBEC90FDB),camera.snapshot());
        var view=viewKernel.advance(camera.snapshot(),SourceSpecialCameraViewKernel.Frame.identity());
        int index=0;double eye=0,direction=0,internal=0;
        camera.setCameraPos(v(10,20,30));double[] errors=compare(view,rows.get(index++));eye=Math.max(eye,errors[0]);direction=Math.max(direction,errors[1]);internal=Math.max(internal,errors[2]);
        camera.setDestOffsetPos(v(40,50,60));errors=compare(view,rows.get(index++));eye=Math.max(eye,errors[0]);direction=Math.max(direction,errors[1]);internal=Math.max(internal,errors[2]);
        camera.setCameraPosEx(v(110,220,330),.25f);errors=compare(view,rows.get(index++));eye=Math.max(eye,errors[0]);direction=Math.max(direction,errors[1]);internal=Math.max(internal,errors[2]);
        for(int step=0;step<4;step++){camera.advanceSourceUpdate();view=viewKernel.advance(camera.snapshot(),SourceSpecialCameraViewKernel.Frame.identity());errors=compare(view,rows.get(index++));eye=Math.max(eye,errors[0]);direction=Math.max(direction,errors[1]);internal=Math.max(internal,errors[2]);}
        camera.setCameraRotate(90,.05f);errors=compare(view,rows.get(index++));eye=Math.max(eye,errors[0]);direction=Math.max(direction,errors[1]);internal=Math.max(internal,errors[2]);
        camera.setAssailantLookAtRotate(1.5707963705f);errors=compare(view,rows.get(index++));eye=Math.max(eye,errors[0]);direction=Math.max(direction,errors[1]);internal=Math.max(internal,errors[2]);
        for(int step=0;step<4;step++){camera.advanceSourceUpdate();view=viewKernel.advance(camera.snapshot(),SourceSpecialCameraViewKernel.Frame.identity());errors=compare(view,rows.get(index++));eye=Math.max(eye,errors[0]);direction=Math.max(direction,errors[1]);internal=Math.max(internal,errors[2]);}
        camera.setCameraNormal(45);var resetDestination=camera.snapshot().destination();
        var resetView=new SourceSpecialCameraViewKernel.View(view.eye(),view.target(),view.direction(),0,
                Float.intBitsToFloat(0xBEC90FDB),view.fov(),
                new SourceSpecialCameraViewKernel.Vector(resetDestination.x(),resetDestination.y(),resetDestination.z()));
        errors=compare(resetView,rows.get(index++));eye=Math.max(eye,errors[0]);direction=Math.max(direction,errors[1]);internal=Math.max(internal,errors[2]);
        require(eye<3e-4&&direction<3e-6&&internal<3e-6,"view error eye="+eye+" direction="+direction+" internal="+internal);
        return new Result(index,eye,direction,internal);
    }
    private static double[] compare(SourceSpecialCameraViewKernel.View view,String[] row){
        float[] actualEye={view.eye().x(),view.eye().y(),view.eye().z()};float[] actualDirection={view.direction().x(),view.direction().y(),view.direction().z()};
        int[] eyeColumns={34,35,36},directionColumns={27,28,29};double eye=0,direction=0;
        for(int i=0;i<3;i++){eye=Math.max(eye,Math.abs(actualEye[i]-bits(row[eyeColumns[i]])));direction=Math.max(direction,Math.abs(actualDirection[i]-bits(row[directionColumns[i]])));}
        float[] actualInternal={view.fov(),view.pitch(),view.yaw(),view.target().x(),view.target().y(),view.target().z(),view.smoothedDestination().x(),view.smoothedDestination().y(),view.smoothedDestination().z()};
        int[] internalColumns={53,56,57,58,59,60,61,62,63};double internal=0;for(int i=0;i<actualInternal.length;i++)internal=Math.max(internal,Math.abs(actualInternal[i]-bits(row[internalColumns[i]])));
        return new double[]{eye,direction,internal};
    }
    private static float bits(String value){return Float.intBitsToFloat(Integer.parseUnsignedInt(value,16));}
    private static SourceSpecialCameraStateMachine.Vector v(float x,float y,float z){return new SourceSpecialCameraStateMachine.Vector(x,y,z);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException("native special camera view: "+message);}
}
