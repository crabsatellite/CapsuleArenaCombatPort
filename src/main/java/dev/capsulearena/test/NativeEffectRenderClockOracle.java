package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonParser;
import dev.capsulearena.vfx.SourceEffectRenderClock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.GZIPInputStream;

/** Current EXE clock callers with explicitly supplied downstream simulation responses. */
public final class NativeEffectRenderClockOracle {
    private NativeEffectRenderClockOracle(){}
    public static List<String[]> rows(Path root) throws Exception{
        var report=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"effect-render-clock-oracle.json")))).getAsJsonObject();
        List<String[]> result=new ArrayList<>();
        for(var element:report.getAsJsonArray("fixtures")){
            var entry=element.getAsJsonObject();Path path=root.resolve(entry.get("path").getAsString());
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
            if(!hash.equals(entry.get("sha256").getAsString()))throw new IllegalStateException("render clock fixture hash drift");
            try(var reader=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)),StandardCharsets.UTF_8))){
                for(String line;(line=reader.readLine())!=null;)if(line.startsWith("direct,")||line.startsWith("frame,"))result.add(line.split(","));
            }
        }
        if(result.size()!=4864)throw new IllegalStateException("native render clock grid incomplete");return result;
    }
    public static Result verify(Path root) throws Exception{
        int direct=0,frames=0,steps=0;
        for(String[] row:rows(root)){
            boolean isDirect=row[0].equals("direct");int countIndex=isDirect?9:13;
            List<Float> actual=new ArrayList<>();
            int failAfter=isDirect?Integer.parseInt(row[8]):0;
            if(isDirect||Integer.parseInt(row[6])!=0){
                float seconds=f(row[isDirect?5:12]),opacity=isDirect?f(row[6]):1;
                SourceEffectRenderClock.advance(seconds,opacity,dt->{actual.add(dt);return failAfter==0||actual.size()<failAfter;});
            }
            if(actual.size()!=Integer.parseInt(row[countIndex]))throw new IllegalStateException("render clock callback count mismatch");
            for(int i=0;i<actual.size();i++)if(Float.floatToRawIntBits(actual.get(i))!=Float.floatToRawIntBits(f(row[countIndex+1+i])))
                throw new IllegalStateException("render clock callback bits mismatch");
            steps+=actual.size();if(isDirect)direct++;else frames++;
        }
        return new Result(direct,frames,steps);
    }
    public static float f(String bits){return NativeParticleVelocityOracle.f(bits);}
    public record Result(int directCases,int mainLoopFrames,int callbacks){}
}
