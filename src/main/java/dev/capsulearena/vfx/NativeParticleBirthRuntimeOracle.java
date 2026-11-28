package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeParticleBirthOracle;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import static dev.capsulearena.test.NativeParticleBirthOracle.*;

/** Full actual parser/effect/emitter update traces compared with original UpdateParticles. */
public final class NativeParticleBirthRuntimeOracle {
    private NativeParticleBirthRuntimeOracle(){}
    public static Result verify(Path root) throws Exception{
        byte[] source=Files.readAllBytes(root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0020.zfx")));
        ArenaEffect effect=null;int frames=0,particles=0;float maximum=0;
        for(String[] r:NativeParticleBirthOracle.rows(root))if(r[0].equals("timeline")){
            int mode=Integer.parseInt(r[2]),profile=Integer.parseInt(r[3]),scenario=Integer.parseInt(r[4]),step=Integer.parseInt(r[5]);
            if(step==0){
                byte[] bytes=source.clone();var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);int e=113;
                b.put(e+0x3c,(byte)1);b.put(e+0x3e,(byte)0);b.put(e+0x3f,(byte)0);b.put(e+0x40,(byte)0);b.put(e+0x36,(byte)0);
                b.putInt(e+0x42,3);b.putFloat(e+0x6a,scenario==3?1000:120);b.putFloat(e+0x6e,scenario==3?1000:scenario==0?0:7.5f);
                b.put(e+0x29,(byte)0);b.put(e+0x2a,(byte)0); // autoDestroy/autoReset off for supplied timeline
                b.put(e+0x2c,(byte)(scenario==1?1:0));
                b.putFloat(e+0xd6,0);b.putFloat(e+0xda,0);
                b.putFloat(e+0xde,scenario==2?.125f:0);b.putFloat(e+0xe2,scenario==2?.125f:0);
                b.putFloat(e+0xe6,scenario==1?.125f:2);b.putFloat(e+0xea,scenario==1?.125f:2);
                for(int axis=0;axis<3;axis++){
                    b.putFloat(e+0x9a+axis*4,3+axis);
                    b.putFloat(e+0x8e+axis*4,profile==0?0:new float[]{3,5,-7}[axis]);
                    b.putFloat(e+0x146+axis*8,0);b.putFloat(e+0x14a+axis*8,0);
                    float velocity=new float[]{7,-11,13}[axis];b.putFloat(e+0x1d6+axis*8,velocity);b.putFloat(e+0x1da+axis*8,velocity);
                    b.putFloat(e+0x1ee+axis*8,0);b.putFloat(e+0x1f2+axis*8,0);
                }
                bytes[bytes.length-1]=(byte)mode;
                var definition=ZfxParser.parse(new ByteArrayInputStream(bytes),"supplied-native-birth-timeline");
                effect=new ArenaEffect(frames,-1,definition,Vec3.ZERO);effect.setScale(1f/40);
                // The native timeline calls initialized emitter UpdateParticles
                // directly; it does not enter CEffect's first TruthUpdate.
                effect.restoreNativeInitializedOracleFixture();
                float[] m=matrix(profile);effect.setWorldBasis(new Vec3(m[0],m[1],-m[2]),new Vec3(m[4],m[5],-m[6]),new Vec3(m[8],m[9],-m[10]));
            }
            effect.tick(f(r[6]));var emitter=effect.getEmitters().getFirst();
            if(emitter.getNextParticleIndex()!=Integer.parseInt(r[8])||emitter.getHighWaterMark()!=Integer.parseInt(r[9])
                    ||emitter.getActiveCount()!=Integer.parseInt(r[10])||Math.abs(emitter.getSpawnAccumulator()-f(r[7]))>1e-5f)
                throw new IllegalStateException("native birth timeline ring/accumulator mismatch scenario="+scenario+" step="+step);
            for(int slot=0;slot<3;slot++){
                int n=11+slot*9;var particle=emitter.getParticles()[slot];boolean alive=(Integer.parseInt(r[n+8],16)&1)!=0;
                if(particle.alive!=alive)throw new IllegalStateException("native birth timeline alive mismatch scenario="+scenario+" step="+step+" slot="+slot);
                Vector position=vector(r,n),velocity=vector(r,n+3);
                if(mode==2){position=new Vector(position.x(),position.y(),-position.z());velocity=SourceParticleVelocityDirection.transform(velocity,matrix(profile));velocity=new Vector(velocity.x(),velocity.y(),-velocity.z());}
                position=position.scale(1f/40);velocity=velocity.scale(1f/40);
                float error=Math.max(distance(position,new Vector(particle.posX,particle.posY,particle.posZ)),distance(velocity,new Vector(particle.velX,particle.velY,particle.velZ)));
                error=Math.max(error,Math.max(Math.abs(particle.age-f(r[n+6])),Math.abs(particle.lifetime-f(r[n+7]))));
                maximum=Math.max(maximum,error);
                if(!Float.isFinite(error)||error>2e-5f)throw new IllegalStateException("native birth timeline state mismatch mode="+mode+" profile="+profile+" scenario="+scenario+" step="+step+" slot="+slot+" expectedAge="+f(r[n+6])+" actualAge="+particle.age+" error="+error);
                particles++;
            }
            frames++;
        }
        return new Result(frames,particles,maximum);
    }
    public record Result(int frames,int particles,float maximumErrorBlocksOrSeconds){}
}
