package dev.capsulearena.vfx;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeEffectRenderClockOracle;
import java.nio.file.Path;

/** Actual effect/emitter composed with callback sequences sampled from the current EXE. */
public final class NativeEffectRenderClockRuntimeOracle {
    private NativeEffectRenderClockRuntimeOracle(){}
    public static Result verify(Path root) throws Exception{
        ArenaEffect actual=null,reference=null;int frames=0,renders=0;float maximum=0;
        var emitter=ArenaEmitterDef.builder().maxParticles(1).automaticInitialSpawning(false)
                .initialParticlesPerSecond(1000).particlesPerSecond(0).lifetimeMin(100).lifetimeMax(100)
                .autoReset(false).autoDestroy(false).respawnDeadParticles(false)
                .acceleration(new Vec3(3,5,-7)).startVelocityRange(7,7,-11,-11,13,13)
                .colorRangeE4(new float[6]).build();
        var definition=ArenaEffectDef.builder().sourcePath("supplied-native-render-clock").addEmitter(emitter).build();
        for(String[] r:NativeEffectRenderClockOracle.rows(root))if(r[0].equals("frame")){
            if(r[3].equals("0")){actual=new ArenaEffect(1,-1,definition,Vec3.ZERO);reference=new ArenaEffect(1,-1,definition,Vec3.ZERO);}
            if(!r[6].equals("0")){
                actual.advanceRenderFrame(NativeEffectRenderClockOracle.f(r[12]));
                int count=Integer.parseInt(r[13]);
                for(int i=0;i<count;i++)reference.tick(NativeEffectRenderClockOracle.f(r[14+i]));
                renders++;
            }
            var a=actual.getEmitters().getFirst().getParticles()[0];var b=reference.getEmitters().getFirst().getParticles()[0];
            float[] av={a.posX,a.posY,a.posZ,a.velX,a.velY,a.velZ,a.age},bv={b.posX,b.posY,b.posZ,b.velX,b.velY,b.velZ,b.age};
            for(int i=0;i<av.length;i++)maximum=Math.max(maximum,Math.abs(av[i]-bv[i]));
            if(a.alive!=b.alive||!Float.isFinite(maximum)||maximum>1e-6f)
                throw new IllegalStateException("actual effect render-clock mismatch pattern="+r[1]+" restriction="+r[2]+" frame="+r[3]+" error="+maximum);
            frames++;
        }
        return new Result(frames,renders,maximum);
    }
    public record Result(int frames,int renderDispatches,float maximumStateError){}
}
