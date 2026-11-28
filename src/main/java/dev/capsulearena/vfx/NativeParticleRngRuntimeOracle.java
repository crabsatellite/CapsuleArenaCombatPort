package dev.capsulearena.vfx;
import net.minecraft.world.phys.Vec3;import dev.capsulearena.test.NativeParticleRngOracle;import java.nio.file.Path;import java.util.*;
/** Actual emitter against variable native CRT/shape/range output. */
public final class NativeParticleRngRuntimeOracle {
    private NativeParticleRngRuntimeOracle(){}
    public static Result verify(Path root)throws Exception{
        int count=0,stateErrors=0;float maximum=0;
        for(String[] r:NativeParticleRngOracle.rows(root)){
            int shape=Integer.parseInt(r[1]),seedIndex=Integer.parseInt(r[2]),kind=Integer.parseInt(r[3]),mode=Integer.parseInt(r[4]),direction=Integer.parseInt(r[5]),texture=Integer.parseInt(r[6]);int seed=(int)Long.parseLong(r[7],16),flags=Integer.parseInt(r[8]);
            var def=ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.fromInt(kind)).startLocationShape(ArenaEmitterDef.LocationShape.fromInt(shape)).maxParticles(1)
                    .lifetimeMin(.5f).lifetimeMax(2).initialTimeMin(.1f).initialTimeMax(.4f).opacity(.6f,1)
                    .startLocationOffset(new Vec3(1,2,3)).colorRangeE4(new float[]{-3,5,-7,11,-13,17}).colorRangeCc(new float[]{-90,90,10,170,2,8}).fadeOutFactor(2,8)
                    .colorMultiplierRange(new float[]{.2f,1.2f,.3f,1.3f,.4f,1.4f}).startVelocityRange(-7,13,-11,17,-19,23)
                    .startSizeRange(.5f,4,1,5,2,6).uniformSize(seedIndex%2!=0).unknownRange228(2,9).unknownRange240(-5,11)
                    .startSpinRange(-1,1,-2,2,-3,3).spinsPerSecRange(-2,3,-4,5,-6,7).spinCcwOrCw(new float[]{.25f,.5f,.75f}).spinParticles(true)
                    .acceleration(new Vec3(.25,.5,.75)).coordinateSystem(ArenaEmitterDef.CoordinateSystem.fromInt(seedIndex%3)).getVelocityDirectionFrom(ArenaEmitterDef.VelocityDirection.fromInt(direction))
                    .useRandomSubdivision(texture!=0).subdivisionStart(2).subdivisionEnd(7).textureUSubdivisions(8).textureVSubdivisions(1).build();
            var random=new SourceCrtRandom(seed);var emitter=new ArenaEmitter(def,random);var frame=new SourceParticleSpatialState.Frame(mode,new SourceParticleVelocityDirection.Vector(4,-2,7),new SourceParticleVelocityDirection.Vector(.5f,-1,2),new SourceParticleVelocityDirection.Vector(.25f,.5f,-.75f),SourceSpriteGeometry.identity(),1f/40);
            var p=emitter.runNativeSpatialFixture(frame,0,flags,new SourceParticleVelocityDirection.Vector(-.5f,.75f,-1.25f),0);
            float[] actual={p.sourceSpatial.position.x(),p.sourceSpatial.position.y(),p.sourceSpatial.position.z(),p.sourceSpatial.previous.x(),p.sourceSpatial.previous.y(),p.sourceSpatial.previous.z(),p.sourceSpatial.velocity.x(),p.sourceSpatial.velocity.y(),p.sourceSpatial.velocity.z(),p.sourceSizeX,p.sourceSizeY,p.sourceSizeZ,p.sourceSpinRateX,p.sourceSpinRateY,p.sourceSpinRateZ,p.sourceSpinStartX,p.sourceSpinStartY,p.sourceSpinStartZ,p.sourceSizeX,p.sourceSizeY,p.sourceSizeZ,p.colorScaleR,p.colorScaleG,p.colorScaleB,p.age,p.lifetime,p.sourceInverseFactor78};
            for(int i=0;i<actual.length;i++){float e=Math.abs(actual[i]-NativeParticleRngOracle.f(r[9+i]));maximum=Math.max(maximum,e);if(!Float.isFinite(e)||e>2e-4)stateErrors++;}
            if(p.textureFrame!=(int)Long.parseLong(r[36],16)||p.sourceRange228Sample!=NativeParticleRngOracle.f(r[37])||random.state()!=(int)Long.parseLong(r[38],16))stateErrors++;
            if(stateErrors!=0)throw new IllegalStateException("native RNG mismatch case="+String.join(":",Arrays.copyOfRange(r,1,9))+" errors="+stateErrors+" max="+maximum+" texture="+p.textureFrame+" expected="+r[36]+" seed="+Integer.toHexString(random.state())+" expectedSeed="+r[38]);
            count++;
        }
        return new Result(count,maximum,stateErrors);
    }
    public record Result(int samples,float maximumError,int errors){}
}
