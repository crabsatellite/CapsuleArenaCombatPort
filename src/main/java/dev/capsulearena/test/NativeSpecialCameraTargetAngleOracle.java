package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceSpecialCameraTargetAngleKernel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Real 0x0068EDF0 target-angle producer versus Java algebra. */
public final class NativeSpecialCameraTargetAngleOracle {
    private NativeSpecialCameraTargetAngleOracle() {}
    public record Result(int cases,int nativeRows,double maximumError) {}
    private record Input(SourceSpecialCameraTargetAngleKernel.Vector assailant,
                         SourceSpecialCameraTargetAngleKernel.Vector target,
                         SourceSpecialCameraTargetAngleKernel.Vector right,
                         SourceSpecialCameraTargetAngleKernel.Vector forward) {}
    public static Result verify(Path root)throws Exception{
        String text;try(var input=new GZIPInputStream(Files.newInputStream(root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/special-camera-target-angle.csv.gz"))))){text=new String(input.readAllBytes(),StandardCharsets.UTF_8);}
        Map<String,float[]> nativeValues=new LinkedHashMap<>();int rows=0;
        for(String line:text.split("\\R")){String[] r=line.split(",");if(r[0].equals("angle")){rows++;if(r[1].equals("027F"))nativeValues.put(r[2],new float[]{bits(r[3]),bits(r[4])});}}
        Map<String,Input> cases=new LinkedHashMap<>();var origin=v(0,0,0);var right=v(1,0,0);var forward=v(0,0,1);
        cases.put("forward",new Input(origin,v(0,0,100),right,forward));cases.put("right",new Input(origin,v(100,0,0),right,forward));cases.put("left",new Input(origin,v(-100,0,0),right,forward));cases.put("back",new Input(origin,v(0,0,-100),right,forward));cases.put("above_forward",new Input(origin,v(0,100,100),right,forward));cases.put("below_forward",new Input(origin,v(0,-100,100),right,forward));
        cases.put("yaw90_forward",new Input(v(10,20,30),v(110,20,30),v(0,0,-1),v(1,0,0)));cases.put("yaw90_right",new Input(v(10,20,30),v(10,20,-70),v(0,0,-1),v(1,0,0)));
        cases.put("offset_diagonal",new Input(v(25,-10,40),v(-25,40,90),v(.70710677f,0,.70710677f),v(-.70710677f,0,.70710677f)));
        double maximum=0;for(var entry:cases.entrySet()){Input input=entry.getValue();var actual=SourceSpecialCameraTargetAngleKernel.compute(input.assailant(),input.target(),input.right(),input.forward(),true);float[] expected=nativeValues.get(entry.getKey());require(expected!=null,"missing case "+entry.getKey());maximum=Math.max(maximum,Math.abs(actual.signedHorizontal()-expected[0]));maximum=Math.max(maximum,Math.abs(actual.sourceSecond()-expected[1]));}
        require(rows==18&&nativeValues.size()==9&&maximum<=2e-6,"target-angle differential drift maximum="+maximum);return new Result(9,rows,maximum);
    }
    private static SourceSpecialCameraTargetAngleKernel.Vector v(float x,float y,float z){return new SourceSpecialCameraTargetAngleKernel.Vector(x,y,z);}
    private static float bits(String value){return Float.intBitsToFloat(Integer.parseUnsignedInt(value,16));}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException("native special camera target angle: "+message);}
}
