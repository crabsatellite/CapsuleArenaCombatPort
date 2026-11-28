package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.camera.SourceInputClock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.zip.GZIPInputStream;
import java.io.IOException;

/** Shared JVM/GameTest verifier for native sampling prerequisites, not live mouse parity. */
public final class NativeInputClockOracle {
    private NativeInputClockOracle() {}
    public record Result(int configSamples,int cacheSamples,int clockSamples) {}
    public static Result verify(Path root) throws IOException {
        int configs=0,caches=0,clocks=0;
        for(String mode:new String[]{"027f","037f"}) {
            var states=new HashMap<Integer,SourceInputClock.State>();
            try(var input=new GZIPInputStream(Files.newInputStream(root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/clock-")+mode+".csv.gz")))) {
                String text=new String(input.readAllBytes(),StandardCharsets.UTF_8);
                require(text.contains("environment,x87ControlWord="+mode.toUpperCase()),"x87 identity");
                require(text.contains("integrity,configClockReaderUnchanged=1"),"native body identity");
                for(String line:text.split("\n")) {
                    String[] r=line.split(",");
                    if(r[0].equals("clock")) {
                        int id=Integer.parseInt(r[1]);
                        var actual=SourceInputClock.advance(states.getOrDefault(id,SourceInputClock.State.initial()),f(r[3]));
                        require(actual.accepted()==r[4].equals("1"),line+" deadline acceptance");
                        float[] fields=actual.state().fields();
                        for(int i=0;i<9;i++) require(Float.floatToRawIntBits(fields[i])==Integer.parseUnsignedInt(r[i+5],16),
                                line+" field="+i+" actual="+Integer.toHexString(Float.floatToRawIntBits(fields[i])));
                        states.put(id,actual.state());clocks++;
                    } else if(r[0].equals("config")) {
                        require(Integer.parseInt(r[4])==SourceInputClock.FORCED_UPDATE_HZ,"forced rate");configs++;
                    } else if(r[0].equals("cache")) {
                        int id=Integer.parseInt(r[1]);
                        require(Integer.parseInt(r[3])==id*31-200 && Integer.parseInt(r[4])==id*17-90
                                && Integer.parseInt(r[5])==id%3-1,"cached read does not consume axes");caches++;
                    }
                }
            }
        }
        require(configs==40 && caches==96 && clocks==5120,"complete sampling prerequisite corpus");
        return new Result(configs,caches,clocks);
    }
    private static float f(String bits) {return Float.intBitsToFloat(Integer.parseUnsignedInt(bits,16));}
    private static void require(boolean ok,String message) {if(!ok)throw new IllegalStateException("native input clock: "+message);}
}
