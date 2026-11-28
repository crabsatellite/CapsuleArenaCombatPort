package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeParticleVelocityOracle;
import dev.capsulearena.test.NativeParticleRotationOracle;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/** Exercises the actual parser, effect and emitter with the native supplied-input velocity grid. */
public final class NativeParticleVelocityRuntimeOracle {
    private NativeParticleVelocityRuntimeOracle() {}
    public static Result verify(Path root) throws Exception {
        return verifySamples(root,NativeParticleVelocityOracle.rows(root).values().stream()
                .map(row -> new NativeParticleRotationOracle.Sample(row,0)).toList());
    }
    public static Result verifyRotation(Path root) throws Exception {
        return verifySamples(root,NativeParticleRotationOracle.samples(root).values());
    }
    private static Result verifySamples(Path root,Iterable<NativeParticleRotationOracle.Sample> samples) throws Exception {
        byte[] source=Files.readAllBytes(root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0020.zfx")));
        int count=0;float maximum=0;
        for(var sample:samples) {
            String[] row=sample.velocityRow();
            byte[] bytes=source.clone();ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);int emitter=113;
            b.put(emitter+0x27,(byte)Integer.parseInt(row[4]));
            b.put(emitter+0x3c,(byte)Integer.parseInt(row[2]));
            b.put(emitter+0x3e,(byte)0);b.put(emitter+0x3f,(byte)sample.rotationSource());
            b.put(emitter+0x40,(byte)Integer.parseInt(row[6]));
            b.putInt(emitter+0x42,1);b.put(emitter+0x36,(byte)0);
            b.putFloat(emitter+0x6a,10);b.putFloat(emitter+0x6e,0);
            b.putFloat(emitter+0xe6,10);b.putFloat(emitter+0xea,10);
            b.putFloat(emitter+0xf6,NativeParticleVelocityOracle.f(row[16]));
            b.putFloat(emitter+0xfa,NativeParticleVelocityOracle.f(row[16]));
            for(int axis=0;axis<3;axis++) {
                b.putFloat(emitter+0x9a+axis*4,NativeParticleVelocityOracle.f(row[10+axis]));
                b.putFloat(emitter+0x146+axis*8,0);b.putFloat(emitter+0x14a+axis*8,0);
                float v=NativeParticleVelocityOracle.f(row[13+axis]);
                b.putFloat(emitter+0x1d6+axis*8,v);b.putFloat(emitter+0x1da+axis*8,v);
            }
            bytes[bytes.length-1]=(byte)Integer.parseInt(row[3]);
            var definition=ZfxParser.parse(new ByteArrayInputStream(bytes),"supplied-native-velocity-grid");
            if(definition.emitters.getFirst().useRotationFrom.value!=sample.rotationSource())
                throw new IllegalStateException("rotation source was silently normalized: expected="+sample.rotationSource()
                        +" actual="+definition.emitters.getFirst().useRotationFrom.value);
            Vector owner=NativeParticleVelocityOracle.vector(row,7);
            var effect=new ArenaEffect(count,-1,definition,new Vec3(owner.x()/40.0,owner.y()/40.0,-owner.z()/40.0));
            float[] matrix=NativeParticleVelocityOracle.matrix(row);
            effect.setWorldBasis(new Vec3(matrix[0],matrix[1],-matrix[2]),
                    new Vec3(matrix[4],matrix[5],-matrix[6]),new Vec3(matrix[8],matrix[9],-matrix[10]));
            effect.setScale(1.0f/40.0f);effect.tick(.1f);
            var particle=java.util.Arrays.stream(effect.getEmitters().get(0).getParticles()).filter(p -> p.alive).findFirst().orElseThrow();
            Vector expected=NativeParticleVelocityOracle.vector(row,36);
            if(row[3].equals("2")) {
                expected=SourceParticleVelocityDirection.transform(expected,matrix);
                expected=new Vector(expected.x(),expected.y(),-expected.z());
            }
            expected=expected.scale(1.0f/40.0f);
            float error=NativeParticleVelocityOracle.distance(expected,new Vector(particle.velX,particle.velY,particle.velZ));
            maximum=Math.max(maximum,error);
            if(error>1e-6f)throw new IllegalStateException("actual emitter native velocity mismatch "+NativeParticleVelocityOracle.key(row,Integer.parseInt(row[6]))
                    +" expected="+expected+" actual="+particle.velX+","+particle.velY+","+particle.velZ+" error="+error);
            count++;
        }
        return new Result(count,maximum);
    }
    public record Result(int samples,float maximumErrorBlocks) {}
}
