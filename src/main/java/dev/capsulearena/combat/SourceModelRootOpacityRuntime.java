package dev.capsulearena.combat;

/**
 * Current-client {@code CModel+0x368} hurt/respawn opacity channel.
 *
 * <p>{@code CUnitMoveFSM::UpdateCombatState} ({@code 0x006D8220}) advances a
 * signed 32-bit counter once per 60 Hz source update while UnitHurtState is 2
 * or 6.  The low three bits and the parity of {@code counter / 8} form a
 * sixteen-update triangle wave.  KnockdownInit ({@code 0x006DC0E0}) resets
 * the counter to zero; normal/special state synchronization and transform
 * release restore this model factor to one.  The channel is independent from
 * the {@code CModel+0x388} stealth fade.</p>
 */
public final class SourceModelRootOpacityRuntime {
    public static final int INITIAL_COUNTER = 1;
    public static final float OPAQUE = 1.0f;

    private SourceModelRootOpacityRuntime() {}

    public static boolean usesTriangleWave(SourceUnitHurtState status) {
        return status == SourceUnitHurtState.KNOCKDOWN
                || status == SourceUnitHurtState.RESPAWN;
    }

    /**
     * Replays all elapsed source updates and returns the final value visible to
     * the Minecraft render boundary.  Integer addition intentionally retains
     * native two's-complement wraparound.
     */
    public static Sample advance(
            Sample previous,
            SourceUnitHurtState status,
            long elapsedSourceUpdates) {
        Sample current = previous == null ? initial() : previous;
        SourceUnitHurtState nextStatus = status == null
                ? SourceUnitHurtState.UNKNOWN : status;
        int counter = current.counter();
        if (nextStatus == SourceUnitHurtState.KNOCKDOWN
                && current.status() != SourceUnitHurtState.KNOCKDOWN) {
            counter = 0;
        }
        if (!usesTriangleWave(nextStatus)) {
            return new Sample(counter, OPAQUE, nextStatus);
        }
        if (elapsedSourceUpdates > 0L) {
            counter += (int) elapsedSourceUpdates;
        }
        return new Sample(counter, factorForCounter(counter), nextStatus);
    }

    public static Sample initial() {
        return new Sample(INITIAL_COUNTER, OPAQUE, SourceUnitHurtState.UNKNOWN);
    }

    /** Literal signed remainder form emitted by the current x86 client. */
    public static float factorForCounter(int counter) {
        int remainder = counter % 8;
        int blockParity = (counter / 8) % 2;
        int numerator = blockParity == 0 ? 8 - remainder : remainder;
        return numerator * 0.125f;
    }

    public record Sample(int counter, float factor368, SourceUnitHurtState status) {
        public Sample {
            if (!Float.isFinite(factor368) || status == null) {
                throw new IllegalArgumentException("finite model opacity and source status required");
            }
        }
    }
}
