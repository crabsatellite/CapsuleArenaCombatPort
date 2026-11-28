package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonParser;
import dev.capsulearena.vfx.SourceEffectParentState;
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

/** Complete native effect update with supplied ancestor matrix/type boundaries. */
public final class NativeEffectParentOracle {
    private NativeEffectParentOracle(){}
    public static List<String[]> rows(Path root)throws Exception{
        var meta=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"effect-parent-oracle.json")))).getAsJsonObject();
        List<String[]> rows=new ArrayList<>();
        for(var item:meta.getAsJsonArray("fixtures")){
            var entry=item.getAsJsonObject();Path path=root.resolve(entry.get("path").getAsString());
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
            if(!hash.equals(entry.get("sha256").getAsString()))throw new IllegalStateException("parent fixture hash drift");
            try(var reader=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)),StandardCharsets.UTF_8))){
                for(String line;(line=reader.readLine())!=null;)if(line.startsWith("parent,"))rows.add(line.split(","));
            }
        }
        if(rows.size()!=864)throw new IllegalStateException("native parent grid incomplete");return rows;
    }
    public static Result verify(Path root)throws Exception{
        SourceEffectParentState state=null;float[] world=null;float alpha=.73f,maximum=0;int count=0;
        for(String[] r:rows(root)){
            int mode=Integer.parseInt(r[1]),chain=Integer.parseInt(r[2]),step=Integer.parseInt(r[6]);
            if(step==0){state=new SourceEffectParentState();alpha=.73f;}
            if(r[4].equals("1")&&step==3)state.clearWorldMatrixLatch();
            if(state.refreshWorldMatrix(mode))world=candidateWorld(chain,step);
            for(int i=0;i<16;i++)maximum=Math.max(maximum,Math.abs(world[i]-f(r[19+i])));
            if(state.isLocked()!=r[8].equals("1"))throw new IllegalStateException("native world latch mismatch");
            float[] owner=mode==2?new float[]{world[12],world[13],world[14]}:new float[]{1+step,2-step,3+step*2};
            for(int i=0;i<3;i++)maximum=Math.max(maximum,Math.abs(owner[i]-f(r[11+i])));
            alpha=SourceEffectParentState.inheritedOpacity(chain>0&&r[3].equals("1"),alpha,.6f,rootAlpha(step),.5f);
            maximum=Math.max(maximum,Math.abs(alpha-f(r[17])));
            if(!Float.isFinite(maximum)||maximum>1e-6f)throw new IllegalStateException("native parent kernel mismatch: "+maximum);
            count++;
        }
        return new Result(count,maximum);
    }
    public static float[] candidateWorld(int chain,int step){
        float[] local=identity();local[12]=1+step;local[13]=2-step;local[14]=3+step*2;
        if(chain==0)return local;
        float[] parent=identity();
        if(step%2==1){parent[0]=0;parent[2]=-2;parent[8]=2;parent[10]=0;parent[5]=3;}
        parent[12]=10+step*3;parent[13]=20-step*5;parent[14]=30+step*7;
        return SourceEffectParentState.multiply(local,parent);
    }
    public static float[] identity(){return new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};}
    public static float rootAlpha(int step){return step==2?0:step==3?.25f:step==4?1.25f:.8f;}
    public static float f(String value){return NativeParticleVelocityOracle.f(value);}
    public record Result(int samples,float maximumErrorRaw){}
}
