package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.vfx.SourceSpriteGeometry;
import dev.capsulearena.vfx.SourceSpriteGeometry.V;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Hash-authenticated complete current EXE sprite vertex fixture replay. */
public final class NativeSpriteVertexOracle {
    private NativeSpriteVertexOracle(){}
    public static List<Path> fixtures(Path root)throws Exception{
        var report=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"sprite-vertex-oracle.json")))).getAsJsonObject();
        List<Path> files=new ArrayList<>();
        for(var value:report.getAsJsonArray("fixtures")){
            var item=value.getAsJsonObject();Path path=root.resolve(item.get("path").getAsString());
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
            if(!hash.equals(item.get("sha256").getAsString()))throw new IllegalStateException("sprite fixture hash drift");files.add(path);
        }
        if(files.size()!=2)throw new IllegalStateException("both native x87 sprite fixtures required");return files;
    }
    public static BufferedReader reader(Path path)throws Exception{return new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)),StandardCharsets.UTF_8));}
    public static Result verify(Path root)throws Exception{
        int samples=0;float maxPosition=0,maxUv=0;int colourErrors=0;String worst="";
        for(Path path:fixtures(root))try(var reader=reader(path)){
            for(String line;(line=reader.readLine())!=null;)if(line.startsWith("sprite,")){
                String[] r=line.split(",");var input=input(r);var actual=SourceSpriteGeometry.build(input).vertices();
                for(int n=0;n<4;n++){
                    int at=10+n*6;float error=Math.max(Math.abs(actual[n].position().x()-f(r[at])),Math.max(Math.abs(actual[n].position().y()-f(r[at+1])),Math.abs(actual[n].position().z()-f(r[at+2]))));
                    if(error>maxPosition){maxPosition=error;worst=String.join(":",java.util.Arrays.copyOfRange(r,1,9))+":"+n;}
                    maxUv=Math.max(maxUv,Math.max(Math.abs(actual[n].u()-f(r[at+4])),Math.abs(actual[n].v()-f(r[at+5]))));
                    if(actual[n].argb()!=(int)Long.parseLong(r[at+3],16))colourErrors++;
                }
                samples++;
            }
        }
        if(samples!=85554||!Float.isFinite(maxPosition)||maxPosition>1e-4||maxUv>1e-6||colourErrors!=0)
            throw new IllegalStateException("native sprite vertex mismatch samples="+samples+" pos="+maxPosition+" UV="+maxUv+" colours="+colourErrors+" worst="+worst);
        return new Result(samples,maxPosition,maxUv);
    }
    public static SourceSpriteGeometry.Input input(String[] r){
        int coord=Integer.parseInt(r[1]),mode=Integer.parseInt(r[2]),facing=Integer.parseInt(r[3]),world=Integer.parseInt(r[4]),view=Integer.parseInt(r[5]),motion=Integer.parseInt(r[6]),spin=Integer.parseInt(r[7]),uv=Integer.parseInt(r[8]);
        float[] w=SourceSpriteGeometry.identity(),v=SourceSpriteGeometry.identity();
        if(world==1||world==2){w[0]=0;w[2]=-1;w[8]=1;w[10]=0;}
        if(world==2)for(int i=0;i<3;i++){w[i]*=2;w[4+i]*=3;w[8+i]*=4;}
        if(world==3)w[0]=w[5]=w[10]=0;
        if(world==4){w[0]=2;w[5]=3;w[10]=0;}
        if(world!=0){w[12]=10;w[13]=20;w[14]=30;}
        if(view==1){v[0]=0;v[2]=1;v[8]=-1;v[10]=0;}
        if(view==2){v[0]=0;v[1]=1;v[4]=-1;v[5]=0;}
        v[12]=7;v[13]=-11;v[14]=-13;
        V position=new V(1,2,3),delta=switch(motion){case 0->V.ZERO;case 2->new V(0,1,0);case 3->new V(1,0,0);case 4->new V(-1,0,0);case 5->new V(.25f,.5f,.75f);default->new V(.5f,-1,2);};
        return new SourceSpriteGeometry.Input(coord,mode,facing,w,v,position,position.subtract(delta),new V(2,3,5),new V(4,-2,7),motion==6?V.ZERO:new V(.25f,.5f,.75f),
                spin!=0,spin==2?-8192.25f:8192.25f,4096.5f,.3f,1,uv==0?0:uv==1?5:-1,uv==0?1:2,uv==0?1:4,uv==3?2:0,uv==3?7:0,
                uv==4,uv==4?new float[]{0,.2f,.5f,.8f,1}:new float[0],uv==2||uv==4,0xc17f33ef);
    }
    public static float f(String s){return Float.intBitsToFloat((int)Long.parseLong(s,16));}
    public record Result(int samples,float maximumPositionError,float maximumUvError){}
}
