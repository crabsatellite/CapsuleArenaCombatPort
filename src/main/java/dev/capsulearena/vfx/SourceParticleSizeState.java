package dev.capsulearena.vfx;

import java.util.List;

/** Literal size writers in unchanged current EXE C3B060; source units only. */
public final class SourceParticleSizeState {
    public record Size(float x, float y, float z) {
        Size multiply(float factor) { return new Size(x * factor, y * factor, z * factor); }
        Size multiply(Size factor) { return new Size(x * factor.x, y * factor.y, z * factor.z); }
    }
    public record ScalarKey(float value, float time) {}
    public record VectorKey(Size value, float time) {}
    public record Scalar(boolean enabled, boolean inverseAge, float repeats, List<ScalarKey> keys) {
        public Scalar { keys = List.copyOf(keys); }
        public static final Scalar NONE = new Scalar(false, false, 0, List.of());
    }
    private final Scalar emitter;
    private final boolean vectorEnabled;
    private final List<VectorKey> vectors;
    private final Scalar effect;

    public SourceParticleSizeState(Scalar emitter, boolean vectorEnabled,
                                   List<VectorKey> vectors, Scalar effect) {
        this.emitter = emitter;
        this.vectorEnabled = vectorEnabled;
        this.vectors = List.copyOf(vectors);
        this.effect = effect;
    }

    public static SourceParticleSizeState from(ArenaEmitterDef def, ArenaEffectDef effect) {
        var scalar = new Scalar(def.useSizeScale, def.useRegularSizeScale, def.sizeScaleRepeats,
                def.sizeScaleKeyframes.stream().map(k -> new ScalarKey(k.scale(), k.time())).toList());
        var vectors = def.extraKeyframes.stream().map(k ->
                new VectorKey(new Size(k.x(), k.y(), k.z()), k.scalar())).toList();
        var parent = effect == null ? Scalar.NONE : new Scalar(effect.effectFlag0F, effect.effectFlag10,
                Float.intBitsToFloat(effect.effectUint14), effect.effectSizeKeyframes.stream()
                .map(k -> new ScalarKey(k[1], k[0])).toList());
        return new SourceParticleSizeState(scalar, def.globalScale, vectors, parent);
    }

    public Size update(Size base, Size current, float age, float lifetime) {
        float normalized = lifetime == 0 ? 0 : Math.clamp(age / lifetime, 0, 1);
        Size value = current;
        if (emitter.enabled()) value = base.multiply(factor(emitter, age, lifetime, normalized));
        if (vectorEnabled) {
            Size factor = new Size(0, 0, 0); // literal no-key/end-of-window/zero-life default
            if (lifetime != 0) {
                float time = fractional(emitter.repeats(), normalized);
                Size previous = new Size(1, 1, 1);
                float previousTime = 0;
                for (var next : vectors) {
                    if (time <= next.time()) {
                        float ratio = next.time() == 0 ? 1 : (time - previousTime) / (next.time() - previousTime);
                        factor = new Size(lerp(previous.x(), next.value().x(), ratio),
                                lerp(previous.y(), next.value().y(), ratio),
                                lerp(previous.z(), next.value().z(), ratio));
                        break;
                    }
                    previous = next.value();
                    previousTime = next.time();
                }
            }
            value = base.multiply(factor); // native overwrites scalar; it does not compound it
        }
        if (effect.enabled()) value = value.multiply(factor(effect, age, lifetime, normalized));
        return value;
    }

    private static float factor(Scalar profile, float age, float lifetime, float normalized) {
        if (profile.inverseAge()) return (float) (1.0 / (1.0 + (double) age));
        if (lifetime == 0) return 1;
        float time = fractional(profile.repeats(), normalized);
        float previous = 1, previousTime = 0;
        for (var next : profile.keys()) {
            if (time <= next.time()) {
                float ratio = next.time() == 0 ? 1 : (time - previousTime) / (next.time() - previousTime);
                return lerp(previous, next.value(), ratio);
            }
            previous = next.value();
            previousTime = next.time();
        }
        return 1; // not hold-last-key
    }

    private static float fractional(float repeats, float normalized) {
        float value = (repeats + 1) * normalized;
        return value - (float) Math.floor(value);
    }
    private static float lerp(float before, float after, float ratio) {
        return (float) ((double) before + (double) ratio * ((double) after - before));
    }
}
