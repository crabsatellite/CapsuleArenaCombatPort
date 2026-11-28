package dev.capsulearena.movement;

/** 6D6490's ordinary non-attack held/released branch selection. The caller
 * supplies actual B6/B7/gauge lifecycle; this is not their constructor/reset
 * producer, nor the special terrain&1500 admission policy. */
public final class SourceJumpPressGate {
    private SourceJumpPressGate() {}

    /** Ordinary input producer 0x672E40, before the Jump FSM reads +DCC.
     * A fresh press needs 10, a continuing press preserves a latched 1 below
     * 10, and a held poll at zero or below clears it. Rush has its own producer. */
    public static boolean sampleOrdinarySpace(boolean physicalHeld, boolean freshPress,
                                               boolean previous, float gauge) {
        if (!physicalHeld) return false;
        if (gauge >= 10.0f) return true;
        return previous && (freshPress || gauge > 0.0f);
    }
    public enum Decision { HELD_CURVE, SECOND_ADMISSION, RELEASED_GRAVITY }
    public static Decision decide(boolean held, boolean released, boolean secondUsed,
                                  boolean enoughGauge) {
        return decide(held, released, secondUsed, enoughGauge, false);
    }

    /** @param attackBlocksSecond Attack is in a state whose 6D6490 branch keeps only the
     *  held curve (+0x70, +0x84, +0x110, +0x124): a released key there falls. */
    public static Decision decide(boolean held, boolean released, boolean secondUsed,
                                  boolean enoughGauge, boolean attackBlocksSecond) {
        if (!held) return Decision.RELEASED_GRAVITY;
        if (!released) return Decision.HELD_CURVE;
        return !secondUsed && enoughGauge && !attackBlocksSecond ? Decision.SECOND_ADMISSION
                : Decision.RELEASED_GRAVITY;
    }
}
