package dev.capsulearena.combat;

import java.math.BigInteger;

/** Exact integer adapters for counters advanced by the original 60 Hz update loop. */
public final class ArenaTimebase {
    public static final int SOURCE_UPDATES_PER_SECOND = 60;
    public static final int MINECRAFT_TICKS_PER_SECOND = 20;

    private ArenaTimebase() {}

    /** Convert a source update counter to Minecraft ticks without releasing early. */
    public static int sourceTicksToMinecraftTicks(int sourceTicks) {
        if (sourceTicks <= 0) return 0;
        return (sourceTicks * MINECRAFT_TICKS_PER_SECOND
                + SOURCE_UPDATES_PER_SECOND - 1) / SOURCE_UPDATES_PER_SECOND;
    }

    /**
     * Convert an inclusive 30 fps ANI frame domain using the exact positive
     * float32 playback rate. Integer rational arithmetic matches the generator's
     * ceil-never-early contract and avoids decimal rounding at tick boundaries.
     */
    public static int inclusiveAnimationFramesToMinecraftTicks(
            int inclusiveFrameCount, float playbackRate) {
        if (inclusiveFrameCount <= 0) return 0;
        if (!Float.isFinite(playbackRate) || playbackRate <= 0.0f) {
            throw new IllegalArgumentException("playbackRate must be finite and positive");
        }
        int elapsedFrames = Math.max(0, inclusiveFrameCount - 1);
        return Math.max(1, ceilFrameRatio(elapsedFrames, playbackRate, MINECRAFT_TICKS_PER_SECOND));
    }

    /** Convert a zero-based OBS event frame with the same exact playback clock. */
    public static int animationEventFrameToMinecraftTicks(
            int eventFrame, float playbackRate) {
        if (eventFrame < 0) return 0;
        if (!Float.isFinite(playbackRate) || playbackRate <= 0.0f) {
            throw new IllegalArgumentException("playbackRate must be finite and positive");
        }
        return Math.max(1, ceilFrameRatio(eventFrame, playbackRate, MINECRAFT_TICKS_PER_SECOND));
    }

    /**
     * Schedule an OBS event inside the 60 Hz simulation, before any MC tick
     * quantization. Rounding a frame to MC ticks and multiplying back by three
     * delays events by up to two source updates and distorts multi-shot cadence.
     */
    public static int animationEventFrameToSourceUpdates(int eventFrame, float playbackRate) {
        if (eventFrame < 0) return 0;
        if (!Float.isFinite(playbackRate) || playbackRate <= 0.0f) {
            throw new IllegalArgumentException("playbackRate must be finite and positive");
        }
        return Math.max(1, ceilFrameRatio(eventFrame, playbackRate, SOURCE_UPDATES_PER_SECOND));
    }

    private static int ceilFrameRatio(int sourceFrames, float playbackRate, int updatesPerSecond) {
        if (sourceFrames <= 0) return 0;
        int bits = Float.floatToRawIntBits(playbackRate);
        int exponentBits = (bits >>> 23) & 0xFF;
        int mantissa = bits & 0x7FFFFF;
        int significand;
        int binaryExponent;
        if (exponentBits == 0) {
            significand = mantissa;
            binaryExponent = -149;
        } else {
            significand = mantissa | 0x800000;
            binaryExponent = exponentBits - 150;
        }
        BigInteger numerator = BigInteger.valueOf(
                (long) sourceFrames * updatesPerSecond);
        BigInteger denominator = BigInteger.valueOf(
                (long) SOURCE_UPDATES_PER_SECOND / 2L * significand);
        if (binaryExponent < 0) {
            numerator = numerator.shiftLeft(-binaryExponent);
        } else {
            denominator = denominator.shiftLeft(binaryExponent);
        }
        BigInteger[] quotient = numerator.divideAndRemainder(denominator);
        BigInteger ceil = quotient[1].signum() == 0
                ? quotient[0] : quotient[0].add(BigInteger.ONE);
        return ceil.intValueExact();
    }
}
