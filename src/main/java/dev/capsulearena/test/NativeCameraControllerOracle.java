package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceOrbitCamera;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.zip.GZIPInputStream;
import java.io.IOException;

public final class NativeCameraControllerOracle {
    private NativeCameraControllerOracle() {}
    public record Result(int poses,int references,double maxPositionError,double maxDirectionError) {}
    public static Result verify(Path root) throws IOException {
        var controllers=new HashMap<Integer,SourceOrbitCamera>();int count=0,refs=0;
        double maxPosition=0,maxDirection=0;
        String data;
        try(var in=new GZIPInputStream(Files.newInputStream(root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/controller.csv.gz"))))) {
            data=new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }
        if (!data.contains("integrity,controllerBodyUnchanged=1")) throw new IllegalStateException("native controller integrity missing");
        for (String line:data.split("\n")) {
            String[] r=line.split(",");
            if (r[0].equals("pose")) {
                int id=Integer.parseInt(r[1]),step=Integer.parseInt(r[2]);
                var p=new SourceOrbitCamera.Profile(Float.parseFloat(r[3]),Float.parseFloat(r[4]),Float.parseFloat(r[5]));
                float scale=f(r[6]);
                var controller=controllers.computeIfAbsent(id,k->new SourceOrbitCamera(p,scale));
                if(step==48)controller.setProfile(p,scale);
                controller.update(Integer.parseInt(r[9])==4&&Integer.parseInt(r[10])==1);controller.updateObstruction(0);
                var s=controller.snapshot();
                var actual=SourceOrbitCamera.pose(s,f(r[7]),f(r[8]),new SourceOrbitCamera.Vector(100+step*2,20,300+step));
                float[] values={actual.position().x(),actual.position().y(),actual.position().z(),
                        actual.direction().x(),actual.direction().y(),actual.direction().z(),
                        actual.focus().x(),actual.focus().y(),actual.focus().z(),s.height(),s.orbitZ(),s.radius(),s.push(),SourceOrbitCamera.DEFAULT_FOV};
                for(int i=0;i<values.length;i++) {
                    double error=Math.abs(f(r[11+i])-values[i]);
                    if(i>=3&&i<=5)maxDirection=Math.max(maxDirection,error);else maxPosition=Math.max(maxPosition,error);
                    require(error<=(i>=3&&i<=5?1e-6:2e-4),line+" column="+i+" error="+error);
                }
                require(Integer.parseInt(r[25])==s.boostPhase(),line+" phase");count++;
            } else if(r[0].equals("reference")) {
                var profile=new SourceOrbitCamera.Profile(Float.parseFloat(r[4]),Float.parseFloat(r[5]),Float.parseFloat(r[6]));
                var controller=new SourceOrbitCamera(profile,1);controller.update(false);
                var p=SourceOrbitCamera.pose(controller.snapshot(),f(r[7]),f(r[8]),new SourceOrbitCamera.Vector(100,20,300));
                float[] values={p.position().x(),p.position().y(),p.position().z(),p.direction().x(),p.direction().y(),p.direction().z()};
                for(int i=0;i<6;i++)require(Math.abs(f(r[9+i])-values[i])<=(i<3?2e-4:1e-6),line+" reference column="+i);
                refs++;
            }
        }
        require(count==2784&&refs==348&&controllers.size()==29,"native controller window incomplete");
        return new Result(count,refs,maxPosition,maxDirection);
    }
    private static float f(String bits){return Float.intBitsToFloat(Integer.parseUnsignedInt(bits,16));}
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException("native camera controller: "+message);}
}
