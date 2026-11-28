package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.vfx.ArenaEmitter;
import dev.capsulearena.vfx.ArenaLiveParticle;
import dev.capsulearena.vfx.ZfxParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Original particle ages are supplied inputs, not claims of matching the full simulation clock. */
public final class NativeParticlePropertyOracle {
    private NativeParticlePropertyOracle() {}
    public static Result verify(Path root) throws Exception {
        var file = root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0020.zfx"));
        var definition = ZfxParser.parse(Files.newInputStream(file), "0020.zfx");
        ArenaEmitter[] emitters = new ArenaEmitter[2];
        ArenaLiveParticle[] particles = new ArenaLiveParticle[2];
        for (int i=0; i<2; i++) {
            emitters[i] = new ArenaEmitter(definition.emitters.get(i), new dev.capsulearena.vfx.SourceCrtRandom(7));
            emitters[i].tick(.1f, 1, 0, 0, 0, null);
            particles[i] = Arrays.stream(emitters[i].getParticles()).filter(p -> p.alive).findFirst().orElseThrow();
        }
        int count=0, maxChannelError=0;
        for (String line : Files.readAllLines(root.resolve("build/native/0020.effect-lifecycle.stdout.csv"))) {
            if (!line.startsWith("sample,")) continue;
            String[] row=line.split(",");int index=Integer.parseInt(row[2]);
            var particle=particles[index];
            if (particle.velX != f(row[7]) || particle.velY != f(row[8]) || particle.velZ != f(row[9]))
                throw new IllegalStateException("native particle velocity mismatch at " + row[1]);
            if (Math.abs(particle.colorScaleR-f(row[13]))>1e-6 || Math.abs(particle.colorScaleG-f(row[14]))>1e-6
                    || Math.abs(particle.colorScaleB-f(row[15]))>1e-6)
                throw new IllegalStateException("native particle color-multiplier mismatch");
            particle.age=f(row[17])-0.00001f;
            emitters[index].tick(0.00001f,1,0,0,0,null);
            int expected=(int)Long.parseLong(row[16],16);
            int[] actual={channel(particle.colorB),channel(particle.colorG),channel(particle.colorR),channel(particle.colorA)};
            for (int c=0;c<4;c++) {
                int error=Math.abs(actual[c]-(expected>>>(c*8)&255));
                maxChannelError=Math.max(maxChannelError,error);
                if (error>1) throw new IllegalStateException("native particle appearance mismatch tick="+row[1]+" emitter="+index
                        +" channel="+c+" actual="+actual[c]+" expected="+(expected>>>(c*8)&255));
            }
            count++;
        }
        if(count!=384)throw new IllegalStateException("incomplete native particle sample replay");
        return new Result(count,maxChannelError);
    }
    private static int channel(float value) {return Math.clamp(Math.round(value*255),0,255);}
    private static float f(String value) {return Float.intBitsToFloat((int)Long.parseLong(value,16));}
    public record Result(int samples,int maximumChannelError) {}
}
