package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceSpecialCameraScriptSession;
import dev.capsulearena.client.camera.SourceSpecialCameraStateMachine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** Independent official Lua 5.0.3 trace versus the Java bytecode/session adapter. */
public final class OfficialLua50BallCameraOracle {
    private OfficialLua50BallCameraOracle() {}
    public record Result(int traces, int sourcePrograms, double maximumError) {}
    public static Result verify(Path root) throws Exception {
        String text;
        try(var input=new GZIPInputStream(Files.newInputStream(root.resolve(
                (ContentIdentity.researchPrefix()+"map/native-camera/lua50-ball-camera.csv.gz"))))) {
            text=new String(input.readAllBytes(),StandardCharsets.UTF_8);
        }
        List<String[]> traces=new ArrayList<>();
        for(String line:text.split("\\R"))if(line.startsWith("trace,"))traces.add(line.split(","));
        require(traces.size()==6&&text.contains("complete,traces=6"),"official trace incomplete");
        double maximum=0;int cursor=0;
        for(boolean targetLocal:new boolean[]{false,true}) {
            String mode=targetLocal?"target":"local";
            var session=new SourceSpecialCameraScriptSession(43028,"ranged",
                    new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1),
                    !targetLocal,targetLocal);
            var result=session.invokeSourceScript((id,size)->size-1,0);
            require(result.returned()&&result.cameraCallPcs().equals(targetLocal
                    ?List.of(83,90,96):List.of(43,50,58)),mode+" PC path drift");
            var snapshot=session.snapshot();
            String[] pos=traces.get(cursor++),dest=traces.get(cursor++),rotate=traces.get(cursor++);
            require(pos[1].equals(mode)&&pos[3].equals("SetCameraPos"),mode+" position trace order");
            require(dest[1].equals(mode)&&dest[3].equals("SetDestOffsetPos"),mode+" destination trace order");
            require(rotate[1].equals(mode)&&rotate[3].equals("SetCameraRotate"),mode+" rotation trace order");
            float[] actual={snapshot.position().x(),snapshot.position().y(),snapshot.position().z(),
                    snapshot.destination().x(),snapshot.destination().y(),snapshot.destination().z(),
                    snapshot.rotationRadians(),snapshot.rotationRate()};
            float[] expected={f(pos[4]),f(pos[5]),f(pos[6]),f(dest[4]),f(dest[5]),f(dest[6]),
                    (float)Math.toRadians(f(rotate[7])),f(rotate[8])};
            for(int i=0;i<actual.length;i++) {
                double error=Math.abs((double)actual[i]-expected[i]);maximum=Math.max(maximum,error);
                require(error<=2e-7,mode+" field="+i+" error="+error);
            }
            require(session.customState()==1,mode+" custom state drift");
        }
        return new Result(cursor,2,maximum);
    }
    private static float f(String value){return Float.parseFloat(value);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException("official Lua Ball camera: "+message);}
}
