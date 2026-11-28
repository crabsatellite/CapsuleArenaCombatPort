package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.client.camera.SourceCameraInputState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.zip.GZIPInputStream;
import java.io.IOException;
public final class NativeInputLatchOracle {
    private NativeInputLatchOracle() {}
    public static int verify(Path root) throws IOException {
        int count=0;var states=new HashMap<Integer,SourceCameraInputState>();
        try(var in=new GZIPInputStream(Files.newInputStream(root.resolve((ContentIdentity.researchPrefix()+"map/native-camera/input-latch.csv.gz"))))) {
            String text=new String(in.readAllBytes(),StandardCharsets.UTF_8);
            if(!text.contains("integrity,setterBodiesUnchanged=1"))throw new IllegalStateException("native latch integrity missing");
            for(String line:text.split("\n")) {
                String[] r=line.split(",");if(!r[0].equals("latch"))continue;
                int id=Integer.parseInt(r[1]),op=Integer.parseInt(r[3]);
                var state=states.get(id);
                if(state==null) {state=new SourceCameraInputState();if(r[4].equals("0"))state.disable();state.setScale(f(r[5]));states.put(id,state);}
                check(state.enabled()==r[4].equals("1") && Float.floatToRawIntBits(state.scale())==bits(r[5]),"before "+line);
                int before=state.disableSequence();
                if(op==0)state.enable();else if(op==1)state.disable();else state.setScale(op==2?18:1);
                check(state.enabled()==r[8].equals("1") && Float.floatToRawIntBits(state.scale())==bits(r[9]),"after "+line);
                boolean cleared=state.disableSequence()!=before;
                check(bits(r[10])==(cleared?0:bits(r[6])) && bits(r[11])==(cleared?0:bits(r[7])),"rate retention/clear "+line);
                count++;
            }
        }
        check(count==96,"latch corpus count");return count;
    }
    private static int bits(String value){return Integer.parseUnsignedInt(value,16);}
    private static float f(String value){return Float.intBitsToFloat(bits(value));}
    private static void check(boolean valid,String message){if(!valid)throw new IllegalStateException(message);}
}
