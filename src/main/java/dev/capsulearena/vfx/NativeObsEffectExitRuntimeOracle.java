package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Numerical given-state CEffect consumers, not CModel/scene scheduling or original pixels. */
public final class NativeObsEffectExitRuntimeOracle {
    private static final int[] SEEDS = {0,1,7};
    private static final float[][] LIFE = {{.2f,.2f},{.1f,.4f},{2,2}};
    private NativeObsEffectExitRuntimeOracle() { }
    public static Result verify(Path root) throws Exception {
        int samples=0; float maximum=0;
        for (String cw : List.of("027f","037f")) {
            ArenaEffect effect=null; SourceCrtRandom random=null;
            for (String line : Files.readAllLines(root.resolve(("build/native/"+ContentIdentity.researchPrefix()+"obs-effect-exit-")+cw+".stdout.csv"))) {
                if (!line.startsWith("exit,")) continue;
                String[] r=line.split(","); if (r.length!=37) throw new IllegalStateException("exit native row width");
                int seed=i(r,1),flags=i(r,2),rootFlags=i(r,3),profile=i(r,5),step=i(r,6),event=i(r,7);
                if (step==0) {
                    random=new SourceCrtRandom(SEEDS[seed]);
                    effect=new ArenaEffect(1,1,definition(flags,rootFlags,profile),Vec3.ZERO,random);
                    // Native exit probe starts after Reset with both native init flags latched.
                    effect.restoreNativeInitializedOracleFixture();
                    effect.setSourceModelResourceOwned(true);
                }
                if (effect==null || random==null) throw new IllegalStateException("exit fixture absent");
                if (event==1) effect.setForcedEndSourceController();
                if (event==2) effect.forcedEndSourceController();
                if (event==3) effect.forcedRestoreSourceController();
                effect.advanceSourceLogicalLifetime(.1f);
                require(effect.isSourceLogicalActive()==(i(r,8)!=0),r,"logical Update");
                effect.tick(.1f);
                var emitter=effect.getEmitters().getFirst(); var control=emitter.sourceControl();
                require(effect.isSourceAutoDestroy()==(i(r,9)!=0) && effect.isSourceAutoReset()==(i(r,10)!=0),r,"root flags");
                require(control.autoDestroy()==(i(r,11)!=0) && control.autoReset()==(i(r,12)!=0)
                        && control.respawn()==(i(r,13)!=0) && control.timeDecay()==(i(r,14)!=0),r,"emitter flags");
                maximum=Math.max(maximum,compare(control.minimum(),f(r[15]),r,"minimum"));
                maximum=Math.max(maximum,compare(control.maximum(),f(r[16]),r,"maximum"));
                require(emitter.getNextParticleIndex()==i(r,17) && emitter.getHighWaterMark()==i(r,18)
                        && emitter.getSourceBirthCounter()==i(r,19),r,"ring counters");
                maximum=Math.max(maximum,compare(emitter.getSpawnAccumulator(),f(r[20]),r,"accumulator"));
                require(emitter.isSourceInactive()==(i(r,21)!=0) && emitter.isSourceHidden()==(i(r,22)!=0)
                        && emitter.isSourceWarmupComplete()==(i(r,23)!=0),r,"inactive/hidden/warmup");
                // Reset only retires the native high-water range. Bytes beyond
                // it are stale/unobservable and must not become a new obligation.
                for (int slot=0; slot<emitter.getHighWaterMark(); slot++) {
                    var p=emitter.getParticles()[slot]; int at=24+slot*3;
                    maximum=Math.max(maximum,compare(p.age,f(r[at]),r,"age slot="+slot));
                    maximum=Math.max(maximum,compare(p.lifetime,f(r[at+1]),r,"lifetime slot="+slot));
                    require(p.alive==((Integer.parseUnsignedInt(r[at+2],16)&1)!=0),r,"live slot="+slot);
                }
                require(random.state()==Integer.parseUnsignedInt(r[36],16),r,"shared CRT state");
                samples++;
            }
        }
        require(samples==13824,new String[]{"total"},"complete grid");
        return new Result(samples,maximum);
    }
    private static int i(String[] r,int at) { return Integer.parseInt(r[at]); }
    private static float f(String bits) { return Float.intBitsToFloat(Integer.parseUnsignedInt(bits,16)); }
    private static float compare(float actual,float expected,String[] row,String field) {
        float error=Math.abs(actual-expected);
        require(Float.isFinite(error)&&error<=2e-4,row,field+" actual="+actual+" expected="+expected);
        return error;
    }
    private static void require(boolean ok,String[] row,String field) {
        if (!ok) throw new IllegalStateException("native effect exit "+field+" row="+String.join(",",row));
    }
    private static ArenaEffectDef definition(int flags,int root,int profile) {
        var emitter=ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.SPRITE).maxParticles(4)
                .coordinateSystem(ArenaEmitterDef.CoordinateSystem.RELATIVE).startLocationShape(ArenaEmitterDef.LocationShape.BOX)
                .startLocationOffset(Vec3.ZERO).colorRangeE4(new float[]{0,0,0,0,0,0}).colorMultiplierRange(new float[]{1,1,1,1,1,1})
                .startVelocityRange(0,0,0,0,0,0).lifetimeMin(LIFE[profile][0]).lifetimeMax(LIFE[profile][1])
                .initialTimeMin(0).initialTimeMax(0).opacity(1,1).startSizeRange(1,1,1,1,1,1)
                .unknownRange228(0,0).unknownRange240(0,0).startSpinRange(0,0,0,0,0,0).spinsPerSecRange(0,0,0,0,0,0)
                .spinCcwOrCw(new float[]{0,0,0}).velocityLossRange(new float[]{0,0,0,0,0,0})
                .initialDelayMin(0).initialDelayMax(0).autoResetTime(.1f,.1f)
                .autoDestroy((flags&1)!=0).autoReset((flags&2)!=0).respawnDeadParticles((flags&4)!=0)
                .automaticInitialSpawning(false).initialParticlesPerSecond(40).particlesPerSecond(0)
                .textureUSubdivisions(1).textureVSubdivisions(1).build();
        return ArenaEffectDef.builder().effectFlag0C((root&1)!=0).effectFlag0D((root&2)!=0).addEmitter(emitter).build();
    }
    public record Result(int samples,float maximumError) { }
}
