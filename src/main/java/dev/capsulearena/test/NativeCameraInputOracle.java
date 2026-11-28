package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceCameraInputKernel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.zip.GZIPInputStream;
import java.io.IOException;

/** Shared plain-JVM/NeoForge proof of the isolated numerical core, not a mouse/render test. */
public final class NativeCameraInputOracle {
    private NativeCameraInputOracle() {}
    public record Result(int inputSamples, int pitchSamples) {}

    public static Result verify(Path root) throws IOException {
        int inputCount=0, pitchCount=0, blockedGuard=0, exemptGuard=0;
        for (String mode : new String[]{"027f","037f"}) {
            var states=new HashMap<Integer,SourceCameraInputKernel.State>();
            var pitches=new HashMap<Integer,Float>();
            Path path=root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/input-")+mode+".csv.gz");
            try (var in=new GZIPInputStream(Files.newInputStream(path))) {
                String data=new String(in.readAllBytes(),StandardCharsets.UTF_8);
                require(data.contains("integrity,functionBodiesUnchanged=1"),"native body-integrity marker");
                require(data.contains("environment,x87ControlWord="+mode.toUpperCase()),"native x87 context");
                for (String line : data.split("\n")) {
                    String[] r=line.split(",");
                    if (r[0].equals("input")) {
                        int id=i(r,1); boolean bound=i(r,20)!=0;
                        var previous=states.getOrDefault(id,SourceCameraInputKernel.State.ZERO);
                        bits(r[15],previous.yawRate(),line+" previous yaw");
                        bits(r[16],previous.pitchRate(),line+" previous pitch");
                        var input=new SourceCameraInputKernel.Input(i(r,3),i(r,4),i(r,5),i(r,6),i(r,7),i(r,21),i(r,22),
                                bound?6:0,bound?8:0,bound?5:0,bound?7:0,f(r[8]),i(r,9),i(r,10)!=0,i(r,11)!=0,
                                i(r,12)!=0,i(r,13)!=0,i(r,14),i(r,23)!=0,0);
                        var actual=SourceCameraInputKernel.update(previous,input);
                        bits(r[17],actual.state().yawRate(),line+" yaw");
                        bits(r[18],actual.state().pitchRate(),line+" pitch");
                        require((i(r,19)!=0)==actual.advancesController(),line+" controller gate");
                        states.put(id,actual.state()); inputCount++;
                        if(i(r,14)==1 && i(r,13)==0) {
                            if(i(r,23)!=0)exemptGuard++;else blockedGuard++;
                        }
                    } else if (r[0].equals("pitch")) {
                        int id=i(r,1); float previous=pitches.getOrDefault(id,f(r[3]));
                        bits(r[3],previous,line+" previous pitch");
                        float actual=SourceCameraInputKernel.applyPitch(previous,f(r[4]),i(r,6)!=0);
                        bits(r[5],actual,line); pitches.put(id,actual); pitchCount++;
                    }
                }
            }
        }
        require(inputCount==3072 && pitchCount==1024,"complete native camera scope");
        require(blockedGuard==16 && exemptGuard==16,"both real DEB guard branches must be exercised after DC0->DDC copy");
        return new Result(inputCount,pitchCount);
    }

    private static int i(String[] r,int column) { return Integer.parseInt(r[column]); }
    private static float f(String bits) { return Float.intBitsToFloat(Integer.parseUnsignedInt(bits,16)); }
    private static void bits(String expected,float actual,String message) {
        require(Integer.parseUnsignedInt(expected,16)==Float.floatToRawIntBits(actual),message+" actual="+Integer.toHexString(Float.floatToRawIntBits(actual)));
    }
    private static void require(boolean valid,String message) {
        if (!valid) throw new IllegalStateException("native camera differential: "+message);
    }
}
