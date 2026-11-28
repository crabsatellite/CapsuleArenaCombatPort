package dev.capsulearena.vfx;

import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeParticleWarmupOracle;

import java.nio.file.Path;
import java.util.Arrays;

/** Actual emitter controller against complete current-EXE reset/warmup/normal-update rows. */
public final class NativeParticleWarmupRuntimeOracle {
    private NativeParticleWarmupRuntimeOracle(){}
    private static final int[] SEEDS={0,1,7,0x7fff,0x12345678,0x80000000,0xdeadbeef,0xffffffff};
    private static final float[][] PROFILES={{0,0,2,2},{.1f,1,2,2},{.5f,1,1,1},{.5f,.5f,.8f,.8f},{10,0,30,40},{.5f,2,1,1}};
    private static final float[][] DELAYS={{0,0},{.15f,0},{.05f,.05f}},AUTO={{0,0},{5,10}};

    public static Result verify(Path root)throws Exception{
        int samples=0,errors=0,deltaErrors=0,stateErrors=0;float maximum=0;
        ArenaEmitter emitter=null;SourceCrtRandom random=null;int lastCase=-1;
        for(String[] row:NativeParticleWarmupOracle.rows(root)){
            if(row.length!=42)throw new IllegalStateException("native warmup row width");
            int seedIndex=Integer.parseInt(row[1]),profile=Integer.parseInt(row[2]),delay=Integer.parseInt(row[3]),auto=Integer.parseInt(row[4]),step=Integer.parseInt(row[5]);
            int caseId=(((seedIndex*6+profile)*3+delay)*2+auto);
            if(step==0){
                if(caseId==0)lastCase=-1; // next authenticated x87 fixture
                if(caseId<=lastCase)throw new IllegalStateException("native warmup case ordering");lastCase=caseId;
                random=new SourceCrtRandom(SEEDS[seedIndex]);emitter=new ArenaEmitter(def(profile,delay,auto),random);
                // Native warmup probe sets +1A0=1 and calls Reset before row0.
                emitter.initializeSourceControllerIfNeeded();
                maximum=max(maximum,emitter.getSourceInitialDelay(),NativeParticleWarmupOracle.f(row[7]));
                maximum=max(maximum,emitter.getSourceAutoResetTime(),NativeParticleWarmupOracle.f(row[8]));
                if(maximum>2e-4)throw new IllegalStateException("native warmup reset sampling mismatch case="+caseId+" max="+maximum);
            }
            if(emitter==null||random==null)throw new IllegalStateException("native warmup fixture missing");
            float beforeDelay=emitter.getSourceInitialDelay();boolean beforeWarm=emitter.isSourceWarmupComplete();
            float dt=NativeParticleWarmupOracle.f(row[9]);emitter.tick(dt,1,0,0,0,null);
            float error=Math.abs(beforeDelay-NativeParticleWarmupOracle.f(row[10]));maximum=Math.max(maximum,error);if(error>2e-4)stateErrors++;
            if((beforeWarm?1:0)!=Integer.parseInt(row[12])||(emitter.isSourceWarmupComplete()?1:0)!=Integer.parseInt(row[13]))stateErrors++;
            error=Math.abs(emitter.getSourceInitialDelay()-NativeParticleWarmupOracle.f(row[11]));maximum=Math.max(maximum,error);if(error>2e-4)stateErrors++;
            int calls=Integer.parseInt(row[14]);if(emitter.getSourceUpdateDeltaCount()!=calls)deltaErrors++;
            for(int i=0;i<calls;i++){error=Math.abs(emitter.getSourceUpdateDelta(i)-NativeParticleWarmupOracle.f(row[15+i]));maximum=Math.max(maximum,error);if(error>2e-6)deltaErrors++;}
            if(emitter.getNextParticleIndex()!=Integer.parseInt(row[20])||emitter.getHighWaterMark()!=Integer.parseInt(row[21])||emitter.getSourceBirthCounter()!=Integer.parseInt(row[22]))stateErrors++;
            for(int slot=0;slot<2;slot++){
                ArenaLiveParticle particle=emitter.getParticles()[slot];int base=23+slot*9;
                float[] actual;
                if(particle.sourceSpatial==null)actual=new float[8];
                else actual=new float[]{particle.sourceSpatial.position.x(),particle.sourceSpatial.position.y(),particle.sourceSpatial.position.z(),particle.sourceSpatial.velocity.x(),particle.sourceSpatial.velocity.y(),particle.sourceSpatial.velocity.z(),particle.age,particle.lifetime};
                for(int i=0;i<8;i++){error=Math.abs(actual[i]-NativeParticleWarmupOracle.f(row[base+i]));maximum=Math.max(maximum,error);if(!Float.isFinite(error)||error>2e-4)stateErrors++;}
                int flags=(int)Long.parseLong(row[base+8],16);if(particle.alive!=((flags&1)!=0))stateErrors++;
            }
            if(random.state()!=(int)Long.parseLong(row[41],16))stateErrors++;
            errors=deltaErrors+stateErrors;
            if(errors!=0)throw new IllegalStateException("native warmup mismatch case="+String.join(":",Arrays.copyOfRange(row,1,6))+" errors="+errors+" delta="+deltaErrors+" state="+stateErrors+" max="+maximum+" seed="+Integer.toHexString(random.state())+"/"+row[41]);
            samples++;
        }
        return new Result(samples,maximum,deltaErrors,stateErrors);
    }

    private static ArenaEmitterDef def(int profile,int delay,int auto){float[] p=PROFILES[profile],d=DELAYS[delay],a=AUTO[auto];
        return ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.SPRITE).maxParticles(8)
                .coordinateSystem(ArenaEmitterDef.CoordinateSystem.RELATIVE).startLocationShape(ArenaEmitterDef.LocationShape.BOX)
                .startLocationOffset(Vec3.ZERO).colorRangeE4(new float[]{0,0,0,0,0,0}).colorMultiplierRange(new float[]{1,1,1,1,1,1})
                .startVelocityRange(1,1,0,0,0,0).lifetimeMin(p[2]).lifetimeMax(p[3]).initialTimeMin(0).initialTimeMax(0).opacity(1,1)
                .startSizeRange(1,1,1,1,1,1).unknownRange228(0,0).unknownRange240(0,0).startSpinRange(0,0,0,0,0,0)
                .spinsPerSecRange(0,0,0,0,0,0).spinCcwOrCw(new float[]{0,0,0}).velocityLossRange(new float[]{0,0,0,0,0,0})
                .initialDelayMin(d[0]).initialDelayMax(d[1]).autoResetTime(a[0],a[1]).relativeWarmupTime(p[0]).warmupTicksPerSecond(p[1])
                .automaticInitialSpawning(false).initialParticlesPerSecond(4).particlesPerSecond(4).textureUSubdivisions(1).textureVSubdivisions(1).build();
    }
    private static float max(float current,float actual,float expected){return Math.max(current,Math.abs(actual-expected));}
    public record Result(int samples,float maximumError,int deltaErrors,int stateErrors){}
}
