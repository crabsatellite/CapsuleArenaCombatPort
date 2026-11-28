package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.vfx.SourceSpriteGeometry;
import dev.capsulearena.vfx.SourceMeshParticleTransform;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Complete, hash-authenticated native mesh matrix consumer grid. */
public final class NativeMeshMatrixOracle {
    private NativeMeshMatrixOracle() {}
    private static final float[][] STARTS={{101,103,107},{.99f,0,0},{0,1.01f,0},{0,0,-1.99f},{1.75f,-2.25f,3.5f},{4096.5f,8192.25f,-16384.5f},{-4096.5f,32767.5f,65535},{-.99f,.99f,-.25f}};
    private static final float[][] RATES={{101,103,107},{0,0,0},{0,0,0},{0,0,0},{.5f,-1.5f,2.25f},{8192.25f,-16384.5f,32767.5f},{-8192.25f,16384.5f,-65535},{.5f,-.5f,1.5f}};
    public record Input(int mode,boolean spin,boolean alive,float[] starts,float[] rates,float age,float[] size,float[] position,float[] world) {}
    public static List<Path> fixtures(Path root)throws Exception{
        var report=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"mesh-matrix-oracle.json")))).getAsJsonObject();
        List<Path> paths=new ArrayList<>();
        for(var value:report.getAsJsonArray("fixtures")){
            var item=value.getAsJsonObject();Path path=root.resolve(item.get("path").getAsString());
            if(!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))).equals(item.get("sha256").getAsString()))throw new IllegalStateException("mesh fixture hash drift");
            paths.add(path);
        }
        if(paths.size()!=2)throw new IllegalStateException("both mesh x87 fixtures required");return paths;
    }
    public static Input input(String[] r){
        int mode=Integer.parseInt(r[1]),world=Integer.parseInt(r[2]),spin=Integer.parseInt(r[3]),age=Integer.parseInt(r[4]),size=Integer.parseInt(r[5]),position=Integer.parseInt(r[6]);
        float[] w=SourceSpriteGeometry.identity();
        if(world==1||world==2){w[0]=0;w[2]=-1;w[8]=1;w[10]=0;}
        if(world==2)for(int i=0;i<3;i++){w[i]*=2;w[4+i]*=3;w[8+i]*=4;}
        if(world==3)w[0]=w[5]=w[10]=0;
        if(world==4){w[0]=-2;w[4]=.25f;w[5]=3;w[8]=.5f;w[10]=0;}
        if(world!=0){w[12]=10;w[13]=20;w[14]=30;}
        return new Input(mode,spin!=0,r[7].equals("1"),STARTS[spin],RATES[spin],new float[]{0,.05f,.3f,1,2.25f}[age],
                new float[][]{{1,1,1},{2,3,5},{0,3,-2},{.01f,.5f,2}}[size],new float[][]{{0,0,0},{1,2,3},{-5,7,11}}[position],w);
    }
    public static float[] expected(String[] r){float[] m=new float[16];for(int i=0;i<16;i++)m[i]=NativeSpriteVertexOracle.f(r[8+i]);return m;}
    public static Result verify(Path root)throws Exception{
        int samples=0,live=0;float maximum=0;String worst="";
        for(Path path:fixtures(root))try(var reader=NativeSpriteVertexOracle.reader(path)){
            for(String line;(line=reader.readLine())!=null;)if(line.startsWith("mesh,")){
                String[] r=line.split(",");var in=input(r);samples++;
                if(!in.alive()){for(int i=8;i<24;i++)if(!r[i].equals("CDCDCDCD"))throw new IllegalStateException("dead native mesh was written");continue;}
                var m=SourceMeshParticleTransform.matrix(in.spin(),in.starts(),in.rates(),in.age(),in.position(),in.size(),in.mode()<2?in.world():null);var expected=expected(r);
                for(int i=0;i<16;i++){float e=Math.abs(m[i]-expected[i]);if(!Float.isFinite(e))throw new IllegalStateException("nonfinite mesh matrix");if(e>maximum){maximum=e;worst=line.substring(0,line.indexOf(',',line.indexOf(',')+1))+":"+i;}}
                live++;
            }
        }
        if(samples!=38400||live!=19200||maximum>2e-4)throw new IllegalStateException("native mesh matrix mismatch samples="+samples+" live="+live+" max="+maximum+" worst="+worst);
        return new Result(samples,live,maximum);
    }
    public record Result(int samples,int liveMatrices,float maximumError){}
}
