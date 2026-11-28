package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.client.camera.SourceCameraInputKernel;
import dev.capsulearena.client.camera.SourceOrbitCamera;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.zip.GZIPInputStream;
import java.io.IOException;

public final class NativeMouseRotationOracle {
    private NativeMouseRotationOracle() {}
    public record Result(int rotations,int references,double maximumCameraError) {}
    public static Result verify(Path root) throws IOException {
        int rotations=0,references=0;double maxError=0;
        for(String mode:new String[]{"027f","037f"}) {
            var inputs=new HashMap<Integer,SourceCameraInputKernel.State>();
            var yaws=new HashMap<Integer,Float>();var pitches=new HashMap<Integer,Float>();
            var orbit=new SourceOrbitCamera(new SourceOrbitCamera.Profile(230,-230,115),1);
            try(var stream=new GZIPInputStream(Files.newInputStream(root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/rotation-")+mode+".csv.gz")))) {
                String text=new String(stream.readAllBytes(),StandardCharsets.UTF_8);
                require(text.contains("integrity,rotationAndWrapUnchanged=1"),"native body integrity");
                for(String line:text.split("\n")) {
                    String[] r=line.split(",");
                    if(r[0].equals("rotation")) {
                        float yaw=SourceCameraInputKernel.applyYaw(f(r[5]),f(r[7]),r[4].equals("1"));
                        float pitch=SourceCameraInputKernel.applyPitch(f(r[6]),f(r[8]),r[4].equals("1"));
                        bits(r[9],yaw,line);bits(r[10],pitch,line);
                        boolean body=r[4].equals("1") && f(r[7])!=0 && !r[1].equals("1");
                        // BF50C0's this points to an orientation record, not a 4x4
                        // matrix: header, 3x3 basis, then quaternion xyzw.
                        float[] expected=new float[16];for(int i:new int[]{1,5,9,13})expected[i]=1;
                        if(body) {
                            float c=(float)Math.cos(yaw),s=(float)Math.sin(yaw);
                            expected[1]=c;expected[3]=-s;expected[7]=s;expected[9]=c;
                            expected[11]=(float)Math.sin(yaw*0.5f);expected[13]=(float)Math.cos(yaw*0.5f);
                        }
                        for(int i=0;i<16;i++)require(Math.abs(f(r[11+i])-expected[i])<2e-6,line+" body axis="+i);
                        rotations++;
                    } else if(r[0].equals("mouseReference")) {
                        int id=Integer.parseInt(r[1]);
                        var old=inputs.getOrDefault(id,SourceCameraInputKernel.State.ZERO);
                        var next=SourceCameraInputKernel.update(old,new SourceCameraInputKernel.Input(Integer.parseInt(r[3]),Integer.parseInt(r[4]),10,50,
                                0,0,0,0,0,0,0,f(r[5]),0,r[6].equals("1"),false,true,false,Integer.parseInt(r[7]),id==4,0));
                        float yaw=SourceCameraInputKernel.applyYaw(yaws.getOrDefault(id,0f),next.state().yawRate(),true);
                        float pitch=SourceCameraInputKernel.applyPitch(pitches.getOrDefault(id,SourceOrbitCamera.DEFAULT_PITCH),next.state().pitchRate(),true);
                        bits(r[8],next.state().yawRate(),line);bits(r[9],next.state().pitchRate(),line);bits(r[10],yaw,line);bits(r[11],pitch,line);
                        var pose=SourceOrbitCamera.pose(orbit.snapshot(),yaw,pitch,new SourceOrbitCamera.Vector(0,0,0));
                        float[] position={pose.position().x(),pose.position().y(),pose.position().z()};
                        float[] direction={pose.direction().x(),pose.direction().y(),pose.direction().z()};
                        for(int i=0;i<3;i++) {
                            double error=Math.abs(f(r[12+i])-position[i]);maxError=Math.max(maxError,error);
                            require(error<2e-4,line+" orbit position="+i);
                            require(Math.abs(f(r[15+i])-direction[i])<1e-6,line+" orbit direction="+i);
                        }
                        inputs.put(id,next.state());yaws.put(id,yaw);pitches.put(id,pitch);references++;
                    }
                }
            }
        }
        require(rotations==1920 && references==640,"full native rotation/reference corpus");
        return new Result(rotations,references,maxError);
    }
    private static float f(String value) {return Float.intBitsToFloat(Integer.parseUnsignedInt(value,16));}
    private static void bits(String expected,float actual,String where) {require(Integer.parseUnsignedInt(expected,16)==Float.floatToRawIntBits(actual),where+" actual="+Integer.toHexString(Float.floatToRawIntBits(actual)));}
    private static void require(boolean ok,String message) {if(!ok)throw new IllegalStateException("native mouse rotation: "+message);}
}
