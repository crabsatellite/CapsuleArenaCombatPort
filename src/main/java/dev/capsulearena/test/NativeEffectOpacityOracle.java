package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.vfx.SourceEffectOpacityState;
import dev.capsulearena.vfx.SourceEffectRenderClock;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Hash-authenticated joined logical/queue/particle oracle from the current EXE. */
public final class NativeEffectOpacityOracle {
    private NativeEffectOpacityOracle(){}
    public static final float[] ALPHA={1,.8f,.1f,0,0,.8f,1,1.25f,-.25f,1};
    public static final float[] DELTA={0,1f/60,.2f,.45f};
    public static List<String[]> rows(Path root)throws Exception{
        var report=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"effect-opacity-oracle.json")))).getAsJsonObject();
        List<String[]> rows=new ArrayList<>();int files=0;
        for(var value:report.getAsJsonArray("fixtures")){
            var item=value.getAsJsonObject();Path path=root.resolve(item.get("path").getAsString());
            if(!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))).equals(item.get("sha256").getAsString()))throw new IllegalStateException("opacity fixture hash drift");
            try(var reader=NativeSpriteVertexOracle.reader(path)){for(String line;(line=reader.readLine())!=null;)if(line.startsWith("opacity,"))rows.add(line.split(","));}files++;
        }
        if(files!=2||rows.size()!=30240)throw new IllegalStateException("incomplete opacity native fixtures");return rows;
    }
    public static Result verify(Path root)throws Exception{
        SourceEffectOpacityState state=null;SourceEffectOpacityState.Root ancestor=null;
        float[] age={.25f};int[] colour={0xc17f33ef};int frames=0,paused=0;float max=0;
        for(String[] r:rows(root)){
            int frame=Integer.parseInt(r[7]);
            if(frame==0){state=new SourceEffectOpacityState();state.setOpacity(.73f);ancestor=new SourceEffectOpacityState.Root(r[3].equals("1"));if(!r[2].equals("0"))state.bind(ancestor);age[0]=.25f;colour[0]=0xc17f33ef;}
            ancestor.set(.6f,.8f,ALPHA[frame]);
            if(r[8].equals("1"))state.refresh();
            boolean entered=state.enterQueue();if(!entered)paused++;
            var current=state;
            SourceEffectRenderClock.advance(DELTA[Integer.parseInt(r[6])],state.opacity(),seconds->{
                age[0]+=seconds;float a=current.opacity();colour[0]=SourceEffectOpacityState.pack(a,.5f*a,.25f*a,a);current.refresh();return true;
            });
            float error=Math.abs(age[0]-NativeSpriteVertexOracle.f(r[12]));max=Math.max(max,error);
            if(error>1e-5||state.opacity()!=NativeSpriteVertexOracle.f(r[11])||entered!=r[14].equals("1")||colour[0]!=(int)Long.parseLong(r[13],16))
                throw new IllegalStateException("native opacity kernel mismatch frame="+frame+" key="+String.join(":",java.util.Arrays.copyOfRange(r,1,8))+" colour="+Integer.toHexString(colour[0])+" expected="+r[13]+" ageError="+error);
            frames++;
        }
        return new Result(frames,paused,max);
    }
    public record Result(int frames,int pausedFrames,float maximumAgeError){}
}
