package dev.capsulearena.vfx;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
/** Current EXE C39B00/C39BE0/C39CB0/C39D80 rejection samplers. */
public final class SourceParticleLocationSampler {
    private SourceParticleLocationSampler(){}
    public static Vector sample(ArenaEmitterDef def,SourceCrtRandom random){
        return SourceParticleLocationKernel.sample(def.startLocationShape.value,new Vector((float)def.startLocationOffset.x,(float)def.startLocationOffset.y,(float)def.startLocationOffset.z),def.colorRangeE4,def.colorRangeCc,def.fadeOutFactorMin,def.fadeOutFactorMax,random);
    }
}
