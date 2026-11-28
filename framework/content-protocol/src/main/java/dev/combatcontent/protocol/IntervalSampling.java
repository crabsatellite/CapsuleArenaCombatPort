package dev.combatcontent.protocol;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/** Ordered inclusive intervals, held values and gap interpolation. No playback clock or hierarchy. */
public final class IntervalSampling {
    public enum Interpolation { LINEAR32, SPHERICAL_RAW32 }
    public record Access<T>(ToIntFunction<T> start, ToIntFunction<T> end, Function<T, float[]> values) {
        public Access { Objects.requireNonNull(start); Objects.requireNonNull(end); Objects.requireNonNull(values); }
    }
    private IntervalSampling() { }

    /** First containing record owns shared/overlapping endpoints. Beyond final end, use the final record.
     * Callers own validation and supply a read-only data view; returned arrays never alias input values. */
    public static <T> float[] sample(List<T> keys, Access<T> access, float at, int width,
                                     float[] empty, Interpolation interpolation) {
        if (keys.isEmpty()) return empty.clone();
        var last = keys.getLast();
        if (at > access.end.applyAsInt(last)) return access.values.apply(last).clone();
        T previous = null;
        for (var current : keys) {
            if (at <= access.end.applyAsInt(current)) {
                if (previous != null && at < access.start.applyAsInt(current)
                        && access.start.applyAsInt(current) > access.end.applyAsInt(previous)) {
                    float amount = (at - access.end.applyAsInt(previous))
                            / (access.start.applyAsInt(current) - access.end.applyAsInt(previous));
                    float[] result = new float[width];
                    if (interpolation == Interpolation.SPHERICAL_RAW32)
                        Float32PoseMath.sphericalRaw(access.values.apply(previous), access.values.apply(current), amount, result);
                    else Float32PoseMath.linear(access.values.apply(previous), access.values.apply(current), amount, result);
                    return result;
                }
                return access.values.apply(current).clone();
            }
            previous = current;
        }
        return access.values.apply(last).clone();
    }
}
