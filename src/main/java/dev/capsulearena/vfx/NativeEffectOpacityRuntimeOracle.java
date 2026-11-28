package dev.capsulearena.vfx;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeEffectOpacityOracle;
import dev.capsulearena.test.NativeSpriteVertexOracle;
import java.nio.file.Path;

/** Runs actual effect/emitter state and renderer-shared colour packing against native output. */
public final class NativeEffectOpacityRuntimeOracle {
    private NativeEffectOpacityRuntimeOracle(){}
    public static Result verify(Path root)throws Exception{
        ArenaEffect effect=null;ArenaLiveParticle p=null;SourceEffectOpacityState.Root ancestor=null;
        int frames=0,paused=0,colourErrors=0;float maximum=0;
        for(String[] r:NativeEffectOpacityOracle.rows(root)){
            int frame=Integer.parseInt(r[7]);
            if(frame==0){
                var def=ArenaEmitterDef.builder().maxParticles(1).automaticInitialSpawning(false).initialParticlesPerSecond(0).particlesPerSecond(0)
                        .autoDestroy(false).autoReset(false).drawStyle(ArenaEmitterDef.DrawStyle.fromInt(Integer.parseInt(r[5]))).lifetimeMin(100).lifetimeMax(100).build();
                effect=new ArenaEffect(frames,-1,ArenaEffectDef.builder().trailerFlag39(Integer.parseInt(r[1])).addEmitter(def).build(),Vec3.ZERO);
                // Native fixture explicitly supplies +12D/+1A0=1 BEFORE its live particle.
                effect.restoreNativeInitializedOracleFixture();
                effect.setSourceOpacity(.73f);ancestor=new SourceEffectOpacityState.Root(r[3].equals("1"));if(!r[2].equals("0"))effect.bindSourceOpacityRoot(ancestor);
                var emitter=effect.getEmitters().getFirst();emitter.setNativeLiveFixtureHighWater(1);p=emitter.getParticles()[0];p.reset();p.alive=true;p.age=.25f;p.lifetime=100;
                p.colorScaleR=1;p.colorScaleG=.5f;p.colorScaleB=.25f;
                p.sourceSpatial=new SourceParticleSpatialState(false,SourceParticleVelocityDirection.Vector.ZERO,SourceParticleVelocityDirection.Vector.ZERO,SourceParticleVelocityDirection.Vector.ZERO,SourceSpriteGeometry.identity());
                p.colorA=193/255f;p.colorR=127/255f;p.colorG=51/255f;p.colorB=239/255f;
            }
            ancestor.set(.6f,.8f,NativeEffectOpacityOracle.ALPHA[frame]);
            if(r[8].equals("1"))effect.refreshSourceOpacityFromRoot();
            effect.advanceRenderFrame(NativeEffectOpacityOracle.DELTA[Integer.parseInt(r[6])]);
            float error=Math.abs(p.age-NativeSpriteVertexOracle.f(r[12]));maximum=Math.max(maximum,error);
            int actualColour=SourceSpriteRenderAdapter.packColour(p);if(actualColour!=(int)Long.parseLong(r[13],16))colourErrors++;
            boolean queued=r[14].equals("1");if(!queued)paused++;
            if(error>1e-5||!Float.isFinite(error)||effect.getSourceOpacity()!=NativeSpriteVertexOracle.f(r[11])||effect.wasSourceRenderQueueEntered()!=queued||colourErrors!=0)
                throw new IllegalStateException("native effect opacity mismatch case="+String.join(":",java.util.Arrays.copyOfRange(r,1,8))+" ageError="+error+" opacity="+effect.getSourceOpacity()+" expectedOpacity="+NativeSpriteVertexOracle.f(r[11])+" argb="+Integer.toHexString(actualColour)+" expectedArgb="+r[13]);
            frames++;
        }
        return new Result(frames,paused,maximum,colourErrors);
    }
    public record Result(int frames,int pausedFrames,float maximumAgeError,int colourErrors){}
}
