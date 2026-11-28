package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.vfx.SourceParticleBirthTiming;
import dev.capsulearena.vfx.SourceParticleVelocityDirection;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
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

/** Hash-pinned full original functions, not a locally generated expected trace. */
public final class NativeParticleBirthOracle {
    private NativeParticleBirthOracle() {}
    public static List<String[]> rows(Path root) throws Exception {
        var meta=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"particle-birth-oracle.json")))).getAsJsonObject();
        Path path=root.resolve(meta.get("fixturePath").getAsString());
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
        if(!hash.equals(meta.get("fixtureSha256").getAsString()))throw new IllegalStateException("birth fixture hash drift");
        List<String[]> rows=new ArrayList<>();
        try(var reader=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)),StandardCharsets.UTF_8))){
            for(String line;(line=reader.readLine())!=null;)if(line.startsWith("birth,")||line.startsWith("schedule,")||line.startsWith("timeline,"))rows.add(line.split(","));
        }
        if(rows.size()!=6976)throw new IllegalStateException("incomplete native birth grid");
        return rows;
    }
    public static Result verify(Path root) throws Exception {
        int births=0,schedules=0;float maximum=0;
        for(String[] r:rows(root)){
            if(r[0].equals("birth")){
                int coordinate=Integer.parseInt(r[2]),effectMode=Integer.parseInt(r[3]),profile=Integer.parseInt(r[4]),direction=Integer.parseInt(r[5]);
                float age=f(r[8]),life=f(r[9]),birth=f(r[10]);
                if(life<=0){if((Integer.parseInt(r[19],16)&1)!=0)throw new IllegalStateException("native nonpositive lifetime unexpectedly alive");births++;continue;}
                int flags=5;
                if(SourceParticleBirthTiming.requiresBirthRecycling(age+birth,life,birth)){
                    birth=SourceParticleBirthTiming.recycleBirthTime(birth,life);flags=1;
                }
                float[] matrix=matrix(profile);
                Vector position=SourceParticleVelocityDirection.preparePosition(coordinate,new Vector(3,4,5),Vector.ZERO,effectMode==2,matrix);
                Vector acceleration=profile==0?Vector.ZERO:new Vector(3,5,-7);
                Vector delta=acceleration.scale(birth);
                if(effectMode==2)delta=SourceParticleVelocityDirection.transform(delta,matrix);
                Vector velocity=new Vector(7,-11,13).add(delta);
                velocity=SourceParticleVelocityDirection.resolve(direction,coordinate,position,Vector.ZERO,velocity,17,effectMode==2,matrix);
                Vector movement=velocity.scale(birth);
                if(effectMode==2)movement=SourceParticleVelocityDirection.transform(movement,matrix);
                position=position.add(movement);
                maximum=Math.max(maximum,Math.max(distance(position,vector(r,11)),Math.max(distance(velocity,vector(r,14)),Math.abs(age+birth-f(r[17])))));
                if(!Float.isFinite(maximum)||maximum>2e-5f||flags!=Integer.parseInt(r[19],16))throw new IllegalStateException("native birth kernel mismatch "+String.join(":",java.util.Arrays.copyOfRange(r,1,8))+" error="+maximum);
                births++;
            }else if(r[0].equals("schedule")){
                var plan=SourceParticleBirthTiming.schedule(f(r[5]),f(r[6]),f(r[7]),3);
                if(plan.count()!=Integer.parseInt(r[10])||plan.count()%3!=Integer.parseInt(r[9]))throw new IllegalStateException("native birth scheduler count/head mismatch");
                maximum=Math.max(maximum,Math.abs(plan.remaining()-f(r[8])));
                for(int slot=0;slot<plan.count();slot++)maximum=Math.max(maximum,Math.abs(plan.birthAge(slot)-f(r[11+slot*9+6])));
                if(!Float.isFinite(maximum)||maximum>2e-5f)throw new IllegalStateException("native birth scheduler numeric mismatch "+maximum);
                schedules++;
            }
        }
        return new Result(births,schedules,maximum);
    }
    public static float[] matrix(int profile){return profile==0?new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1}:new float[]{0,0,-1,0,0,1,0,0,1,0,0,0,0,0,0,1};}
    public static float f(String x){return NativeParticleVelocityOracle.f(x);}
    public static Vector vector(String[] r,int n){return NativeParticleVelocityOracle.vector(r,n);}
    public static float distance(Vector a,Vector b){return NativeParticleVelocityOracle.distance(a,b);}
    public record Result(int births,int schedules,float maximumErrorRaw){}
}
