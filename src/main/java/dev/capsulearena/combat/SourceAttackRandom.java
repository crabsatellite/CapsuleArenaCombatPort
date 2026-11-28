package dev.capsulearena.combat;

/**
 * Visual C runtime random sequence used by current {@code original client} attacks.
 *
 * <p>{@code 0x00C7C09D} updates the calling thread's 32-bit state with
 * {@code seed = seed * 214013 + 2531011}, then returns
 * {@code (seed >>> 16) & 0x7FFF}. {@code 0x00693F00} converts that result to the
 * ordinary packet scalar with a float32 intermediate. The hash-pinned image has
 * 12 direct {@code srand} sites (six {@code timeGetTime}, two system-time, one
 * {@code GetTickCount}, and three caller-derived) and 194 direct {@code rand}
 * sites. The cross-system live call schedule therefore remains an oracle-owned
 * input rather than an invented Minecraft constant.</p>
 */
public final class SourceAttackRandom {
    public static final int DEFAULT_CRT_SEED = 1;
    public static final int RAND_MAX = 0x7FFF;
    private int seed;

    public SourceAttackRandom() {
        this(DEFAULT_CRT_SEED);
    }

    public SourceAttackRandom(int seed) {
        this.seed = seed;
    }

    public int seed() {
        return seed;
    }

    public void seed(int value) {
        seed = value;
    }

    public Roll nextAttackScalar() {
        int before = seed;
        seed = seed * 214_013 + 2_531_011;
        int raw = (seed >>> 16) & RAND_MAX;
        float scalar = scalarFromRaw(raw);
        return new Roll(before, seed, raw, scalar);
    }

    public static float scalarFromRaw(int rawValue) {
        if (rawValue < 0 || rawValue > RAND_MAX) {
            throw new IllegalArgumentException("raw VC rand value must be in [0,32767]");
        }
        // CRT callers divide by the double constant 32767, then spill to float.
        float ratio = (float) (rawValue / 32_767.0d);
        return (float) ((double) ratio * 0.25d + 0.8999999761581421d);
    }

    public static int truncatePacketDamage(int sourceBaseDamage, float scalar) {
        if (sourceBaseDamage < 0 || !Float.isFinite(scalar) || scalar < 0.0f) {
            throw new IllegalArgumentException("invalid source packet scalar input");
        }
        double product = (double) sourceBaseDamage * (double) scalar;
        if (product >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return (int) product;
    }

    public record Roll(int seedBefore, int seedAfter, int rawValue, float scalar) {}
}
