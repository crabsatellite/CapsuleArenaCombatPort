package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Supplied live-particle clocks/base sizes, real ArenaEffect -> emitter update path. */
public final class NativeParticleSizeRuntimeOracle {
    private NativeParticleSizeRuntimeOracle() {}
    public record Result(int rows, int authoredProfiles, int syntheticProfiles,
                         float maximumKernelError, float maximumEmitterError) {}

    public static Result verify(Path root) throws Exception {
        Map<String, ArenaEffectDef> sources = new HashMap<>();
        int authored = 0;
        for (var file : DeclaredEffectSources.files(root)) {
            ArenaEffectDef effect;
            try (var input = Files.newInputStream(file)) {
                effect = ZfxParser.parse(input, file.getFileName().toString());
            }
            sources.put(file.getFileName().toString().replace(".zfx", ""), effect);
            authored += effect.emitters.size();
        }
        if (sources.size() != 2382 || authored != 5286) throw new IllegalStateException("native size source coverage changed");
        int rows = 0;
        float kernelError = 0, emitterError = 0;
        for (var control : List.of("027f", "037f")) {
            String previous = "";
            ArenaEmitter emitter = null;
            SourceParticleSizeState kernel = null;
            SourceParticleSizeState.Size current = null;
            try (var input = Files.newBufferedReader(root.resolve(("build/native/"+ContentIdentity.researchPrefix()+"particle-size-") + control + ".stdout.csv"))) {
                String line;
                while ((line = input.readLine()) != null) {
                    if (!line.startsWith("size,")) continue;
                    String[] r = line.split(",");
                    if (r.length != 11) throw new IllegalStateException("native size row width changed");
                    int index = Integer.parseInt(r[2]), phase = Integer.parseInt(r[5]);
                    String key = r[1] + ":" + index;
                    if (!key.equals(previous)) {
                        ArenaEffectDef source = r[1].equals("synthetic") ? synthetic(index) : sources.get(r[1]);
                        ArenaEmitterDef original = r[1].equals("synthetic") ? source.emitters.getFirst() : source.emitters.get(index);
                        var definition = suppliedController(original, source);
                        // Constructor is the production binding: a direct kernel-only pass
                        // cannot substitute for the parent effect-common connection.
                        emitter = new ArenaEffect(-1, -1, definition, Vec3.ZERO).getEmitters().getFirst();
                        emitter.initializeSourceControllerIfNeeded();
                        kernel = SourceParticleSizeState.from(original, source);
                        previous = key;
                    }
                    if (emitter == null || kernel == null) throw new IllegalStateException("native size fixture absent");
                    ArenaLiveParticle particle = emitter.getParticles()[0];
                    float age = floating(r[6]), life = floating(r[7]);
                    if (phase == 0) {
                        current = new SourceParticleSizeState.Size(11, 13, 17);
                        particle.reset();
                        particle.alive = true;
                        particle.freshBirth = false;
                        particle.age = age;
                        particle.lifetime = life;
                        particle.sourceSpawnSizeX = 100;
                        particle.sourceSpawnSizeY = 80;
                        particle.sourceSpawnSizeZ = 60;
                        particle.sourceSizeX = 11;
                        particle.sourceSizeY = 13;
                        particle.sourceSizeZ = 17;
                        var zero = SourceParticleVelocityDirection.Vector.ZERO;
                        particle.sourceSpatial = new SourceParticleSpatialState(false, zero, zero, zero, SourceSpriteGeometry.identity());
                        emitter.setNativeLiveFixtureHighWater(1);
                    }
                    if (current == null) throw new IllegalStateException("native recurrent size phase before arrange");
                    current = kernel.update(new SourceParticleSizeState.Size(100, 80, 60), current, age, life);
                    emitter.tick(0, 1, 0, 0, 0, null);
                    float[] actual = {particle.sourceSizeX, particle.sourceSizeY, particle.sourceSizeZ};
                    float[] pure = {current.x(), current.y(), current.z()};
                    float[] display = {particle.sizeX, particle.sizeY, particle.sizeZ};
                    if (!particle.alive || particle.age != age || particle.lifetime != life) throw new IllegalStateException("size fixture changed clock/liveness");
                    for (int axis = 0; axis < 3; axis++) {
                        float expected = floating(r[8 + axis]);
                        float ke = Math.abs(pure[axis] - expected), re = Math.abs(actual[axis] - expected);
                        kernelError = Math.max(kernelError, ke); emitterError = Math.max(emitterError, re);
                        float limit = Math.max(2e-5f, Math.abs(expected) * 1e-6f);
                        if (!Float.isFinite(ke) || !Float.isFinite(re) || ke > limit || re > limit || display[axis] != actual[axis])
                            throw new IllegalStateException("native size mismatch " + key + " time=" + r[4] + " phase=" + phase + " axis=" + axis + " expected=" + expected + " kernel=" + pure[axis] + " emitter=" + actual[axis]);
                    }
                    rows++;
                }
            }
        }
        if (rows != 254304) throw new IllegalStateException("native size recurrent grid incomplete: " + rows);
        return new Result(rows, authored, 12, kernelError, emitterError);
    }

    private static ArenaEffectDef suppliedController(ArenaEmitterDef source, ArenaEffectDef parent) {
        var emitter = ArenaEmitterDef.builder().maxParticles(1).coordinateSystem(ArenaEmitterDef.CoordinateSystem.RELATIVE)
                .initialDelayMin(0).initialDelayMax(0).autoResetTime(0, 0).lifetimeMin(10).lifetimeMax(10)
                .initialParticlesPerSecond(0).particlesPerSecond(0).useSizeScale(source.useSizeScale)
                .useRegularSizeScale(source.useRegularSizeScale).sizeScaleRepeats(source.sizeScaleRepeats).globalScale(source.globalScale);
        for (var k : source.sizeScaleKeyframes) emitter.addSizeKeyframe(k.time(), k.scale());
        for (var k : source.extraKeyframes) emitter.addExtraKeyframe(k.x(), k.y(), k.z(), k.scalar());
        var effect = ArenaEffectDef.builder().effectFlag0F(parent.effectFlag0F).effectFlag10(parent.effectFlag10)
                .effectUint14(parent.effectUint14).addEmitter(emitter.build());
        for (var k : parent.effectSizeKeyframes) effect.addEffectSizeKeyframe(k[0], k[1]);
        return effect.build();
    }

    private static ArenaEffectDef synthetic(int i) {
        var b = ArenaEmitterDef.builder().useSizeScale(i != 0 && i != 10).useRegularSizeScale(i == 2)
                .sizeScaleRepeats(i == 8 ? 2 : i == 9 ? -2 : 0).globalScale(i == 4 || i == 5 || i == 6);
        if (i == 7) { b.addSizeKeyframe(0, 3).addSizeKeyframe(.5f, 5); }
        else if (i == 5) { b.addSizeKeyframe(0, 10).addSizeKeyframe(1, 20); }
        else if (i == 1 || i == 3 || i >= 7) { b.addSizeKeyframe(.25f, 2).addSizeKeyframe(.75f, .5f); }
        if (i == 6) b.addExtraKeyframe(2, 3, 4, .25f).addExtraKeyframe(.5f, 1, 2, .5f);
        else b.addExtraKeyframe(.2f, .3f, .4f, 0).addExtraKeyframe(1.5f, 1, 2, .2f).addExtraKeyframe(.2f, 2, .2f, 1);
        return ArenaEffectDef.builder().effectFlag0F(i == 10 || i == 11).effectFlag10(i == 11)
                .addEffectSizeKeyframe(.25f, 2).addEffectSizeKeyframe(.75f, .5f).addEmitter(b.build()).build();
    }
    private static float floating(String value) { return Float.intBitsToFloat((int) Long.parseLong(value, 16)); }
}
