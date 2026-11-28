package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.vfx.*;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
import com.google.gson.JsonParser;
import java.nio.file.Files;import java.nio.file.Path;import java.security.MessageDigest;import java.util.*;import java.util.zip.GZIPInputStream;import java.io.*;import java.nio.charset.StandardCharsets;
/** Current-EXE birth/update/final-draw space oracle. */
public final class NativeParticleSpaceOracle {
    private NativeParticleSpaceOracle(){}
    public static List<Path> fixtures(Path root)throws Exception{
        var report=JsonParser.parseString(Files.readString(root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"particle-space-oracle.json")))).getAsJsonObject();List<Path> paths=new ArrayList<>();
        for(var value:report.getAsJsonArray("spaceFixtures")){var item=value.getAsJsonObject();Path path=root.resolve(item.get("path").getAsString());
            if(!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))).equals(item.get("sha256").getAsString()))throw new IllegalStateException("particle-space fixture hash drift");paths.add(path);}
        if(paths.size()!=2)throw new IllegalStateException("both particle-space precision fixtures required");return paths;
    }
    public static BufferedReader reader(Path path)throws Exception{return new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(path)),StandardCharsets.UTF_8));}
    public static List<String[]> rows(Path root)throws Exception{List<String[]> result=new ArrayList<>();for(Path p:fixtures(root))try(var reader=reader(p)){for(String line;(line=reader.readLine())!=null;)if(line.startsWith("space,"))result.add(line.split(","));}if(result.size()!=27648)throw new IllegalStateException("incomplete particle-space grid");return result;}
    public static float f(String x){return Float.intBitsToFloat((int)Long.parseLong(x,16));}
    public static float[] originalWorld(int profile){float[] w=SourceSpriteGeometry.identity();if(profile==1||profile==2){w[0]=0;w[2]=-1;w[8]=1;w[10]=0;}if(profile==2)for(int i=0;i<3;i++){w[i]*=2;w[4+i]*=3;w[8+i]*=4;}if(profile==3)w[0]=w[5]=w[10]=0;w[12]=10;w[13]=20;w[14]=30;return w;}
    public static float[] liveWorld(int profile){float[] w=originalWorld(profile);for(int r=0;r<3;r++)for(int c=0;c<3;c++)w[r*4+c]*=1.5f;w[12]+=7;w[13]-=11;w[14]+=13;return w;}
    public static SourceParticleSpatialState expected(String[] r){int kind=Integer.parseInt(r[1]),coord=Integer.parseInt(r[2]),mode=Integer.parseInt(r[3]),profile=Integer.parseInt(r[4]),owner=Integer.parseInt(r[5]),motion=Integer.parseInt(r[6]),flags=Integer.parseInt(r[7]),time=Integer.parseInt(r[8]),direction=Integer.parseInt(r[9]);
        Vector o=owner==0?Vector.ZERO:new Vector(4,-2,7),m=motion==0?Vector.ZERO:new Vector(.5f,-1,2),emitter=new Vector(.25f,.5f,-.75f),extra=new Vector(-.5f,.75f,-1.25f);
        var frame=new SourceParticleSpatialState.Frame(mode,o,m,emitter,originalWorld(profile),1f/40);
        var state=SourceParticleSpatialState.birth(kind,coord,frame,new Vector(3,4,5),new Vector(.5f,-.25f,.75f),new Vector(7,-11,13),new Vector(3,5,-7),direction,17,new float[]{0,.0001f,.125f}[time],flags,extra);
        state.advance(new Vector(3,5,-7),.05f);state.constrainVelocity(new Vector(5,7,11));state.applyLoss(new Vector(.25f,.5f,.75f),.05f);return state;
    }
    public static Result verify(Path root)throws Exception{
        int count=0,points=0;float maximum=0;String worst="";int matrixErrors=0,uvErrors=0,colourErrors=0;
        for(String[] r:rows(root)){var state=expected(r);Vector[] values={state.position,state.previous,state.velocity};
            int[] ats={22,25,28};for(int n=0;n<3;n++){float e=Math.max(Math.abs(values[n].x()-f(r[ats[n]])),Math.max(Math.abs(values[n].y()-f(r[ats[n]+1])),Math.abs(values[n].z()-f(r[ats[n]+2]))));if(e>maximum){maximum=e;worst=String.join(":",java.util.Arrays.copyOfRange(r,1,10))+":state"+n;}}
            int kind=Integer.parseInt(r[1]),mode=Integer.parseInt(r[3]),profile=Integer.parseInt(r[4]),ownerIndex=Integer.parseInt(r[5]);float[] world=liveWorld(profile);Vector owner=ownerIndex==0?Vector.ZERO:new Vector(4,-2,7);
            float[] expectedMatrix=new float[16];for(int i=0;i<16;i++)expectedMatrix[i]=f(r[31+i]);float[] actualMatrix;
            if(kind==1)actualMatrix=mode==2?SourceSpriteGeometry.identity():SourceParticleSpatialDraw.spriteMatrix(new SourceSpriteGeometry.V(owner.x(),owner.y(),owner.z()),world);
            else actualMatrix=SourceMeshParticleTransform.matrix(false,new float[3],new float[3],.175f,new float[]{state.position.x(),state.position.y(),state.position.z()},new float[]{2,3,5},mode==2?null:world);
            for(int i=0;i<16;i++)if(Math.abs(actualMatrix[i]-expectedMatrix[i])>2e-4)matrixErrors++;
            if(kind==1){float[] view=SourceSpriteGeometry.identity();view[12]=7;view[13]=-11;view[14]=-13;
                var input=new SourceSpriteGeometry.Input(Integer.parseInt(r[2]),mode,0,world,view,new SourceSpriteGeometry.V(state.position.x(),state.position.y(),state.position.z()),new SourceSpriteGeometry.V(state.previous.x(),state.previous.y(),state.previous.z()),new SourceSpriteGeometry.V(2,3,5),new SourceSpriteGeometry.V(owner.x(),owner.y(),owner.z()),SourceSpriteGeometry.V.ZERO,false,0,0,.175f,10,0,1,1,0,0,false,new float[0],false,(int)Long.parseLong(r[50],16));
                var vertices=SourceSpriteGeometry.build(input).vertices();float[] draw=mode==2?SourceSpriteGeometry.identity():SourceParticleSpatialDraw.spriteMatrix(input.owner(),world);
                for(int n=0;n<4;n++){var p=SourceSpriteGeometry.transformPoint(vertices[n].position(),draw);int at=47+n*6;var target=SourceSpriteGeometry.transformPoint(new SourceSpriteGeometry.V(f(r[at]),f(r[at+1]),f(r[at+2])),expectedMatrix);float e=Math.max(Math.abs(p.x()-target.x()),Math.max(Math.abs(p.y()-target.y()),Math.abs(p.z()-target.z())));if(e>maximum){maximum=e;worst=String.join(":",java.util.Arrays.copyOfRange(r,1,10))+":vertex"+n;}if(vertices[n].argb()!=(int)Long.parseLong(r[at+3],16))colourErrors++;if(vertices[n].u()!=f(r[at+4])||vertices[n].v()!=f(r[at+5]))uvErrors++;points++;}
            }
            count++;
        }
        if(count!=27648||!Float.isFinite(maximum)||maximum>2e-4||matrixErrors!=0||uvErrors!=0||colourErrors!=0)throw new IllegalStateException("native particle-space mismatch samples="+count+" points="+points+" max="+maximum+" worst="+worst+" matrices="+matrixErrors+" uv="+uvErrors+" colour="+colourErrors);
        return new Result(count,points,maximum);
    }
    public record Result(int samples,int spritePoints,float maximumRawError){}
}
