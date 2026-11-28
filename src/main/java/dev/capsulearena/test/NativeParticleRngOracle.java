package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.vfx.*;import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
import java.nio.file.*;import java.util.*;
/** Raw current-EXE variable-range/shape rows; fixture authentication is added by its generator. */
public final class NativeParticleRngOracle {
    private NativeParticleRngOracle(){}
    public static List<String[]> rows(Path root)throws Exception{List<String[]> rows=new ArrayList<>();for(String cw:List.of("027f","037f"))for(String line:Files.readAllLines(root.resolve(("build/native/"+ContentIdentity.researchPrefix()+"particle-rng-")+cw+".stdout.csv")))if(line.startsWith("rng,"))rows.add(line.split(","));if(rows.size()!=18432)throw new IllegalStateException("incomplete native RNG grid");return rows;}
    public static float f(String x){return Float.intBitsToFloat((int)Long.parseLong(x,16));}
    public static Result verify(Path root)throws Exception{int count=0,errors=0;float maximum=0;
        float[] box={-3,5,-7,11,-13,17},polar={-90,90,10,170,2,8},colour={.2f,1.2f,.3f,1.3f,.4f,1.4f},velocity={-7,13,-11,17,-19,23},sizes={.5f,4,1,5,2,6},starts={-1,1,-2,2,-3,3},rates={-2,3,-4,5,-6,7};
        for(String[] r:rows(root)){int shape=Integer.parseInt(r[1]),seedIndex=Integer.parseInt(r[2]),kind=Integer.parseInt(r[3]),mode=Integer.parseInt(r[4]),direction=Integer.parseInt(r[5]),texture=Integer.parseInt(r[6]),seed=(int)Long.parseLong(r[7],16),flags=Integer.parseInt(r[8]);
            var random=new SourceCrtRandom(seed);Vector offset=new Vector(1,2,3),location=SourceParticleLocationKernel.sample(shape,offset,box,polar,2,8,random);Vector color=random.vector(colour),vel=random.vector(velocity);
            float life=random.range(.5f,2),age=random.range(.1f,.4f),opacity=random.range(.6f,1);opacity=opacity==0?0:1f/opacity;Vector size=random.vector(sizes);if(seedIndex%2!=0)size=new Vector(size.x(),size.x(),size.x());float range228=random.range(2,9);
            Vector sampled=location.subtract(offset);if(shape==2)sampled=sampled.add(offset);var frame=new SourceParticleSpatialState.Frame(mode,new Vector(4,-2,7),new Vector(.5f,-1,2),new Vector(.25f,.5f,-.75f),SourceSpriteGeometry.identity(),1f/40);
            var state=SourceParticleSpatialState.birth(kind,seedIndex%3,frame,offset,sampled,vel,new Vector(.25f,.5f,.75f),direction,direction==3?random.range(-5,11):0,0,flags,new Vector(-.5f,.75f,-1.25f));
            Vector start=random.vector(starts),rate=random.vector(rates);float rx=rate.x(),ry=rate.y(),rz=rate.z();if(random.unit()<.25f)rx=-rx;if(random.unit()<.5f)ry=-ry;if(random.unit()<.75f)rz=-rz;
            int frameIndex=texture==0?-1:(int)(random.unit()*5+2);float[] actual={state.position.x(),state.position.y(),state.position.z(),state.previous.x(),state.previous.y(),state.previous.z(),state.velocity.x(),state.velocity.y(),state.velocity.z(),size.x(),size.y(),size.z(),rx*65535,ry*65535,rz*65535,start.x()*65535,start.y()*65535,start.z()*65535,size.x(),size.y(),size.z(),color.x(),color.y(),color.z(),age,life,opacity};
            StringBuilder detail=new StringBuilder();for(int i=0;i<actual.length;i++){float e=Math.abs(actual[i]-f(r[9+i]));maximum=Math.max(maximum,e);if(!Float.isFinite(e)||e>2e-4){errors++;detail.append(i).append(':').append(actual[i]).append('/').append(f(r[9+i])).append(' ');}}
            if(frameIndex!=(int)Long.parseLong(r[36],16)||range228!=f(r[37])||random.state()!=(int)Long.parseLong(r[38],16))errors++;
            if(errors!=0)throw new IllegalStateException("native RNG kernel mismatch case="+String.join(":",Arrays.copyOfRange(r,1,9))+" errors="+errors+" max="+maximum+" detail="+detail+" finalSeed="+Integer.toHexString(random.state())+" expected="+r[38]);count++;
        }return new Result(count,maximum,errors);}
    public record Result(int samples,float maximumError,int errors){}
}
