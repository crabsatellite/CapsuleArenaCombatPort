package dev.capsulearena.animation.obs;

/** Ordinary original client C5CFC0 query on the three floats in BEFE50's receipt.
 * A loop wrap is NOT expanded into two intervals. Global_Script uses C5CE40
 * instead. Bound by 504 calls to the complete unmodified native consumers. */
public final class SourceObsFrameQuery {
    private SourceObsFrameQuery() { }

    public static boolean includes(int key, float previous, float current, float terminal) {
        if (!Float.isFinite(previous) || !Float.isFinite(current) || !Float.isFinite(terminal))
            throw new IllegalArgumentException("finite original OBS receipt required");
        if (previous < 0.0f || key < 0) return false;
        // The key-zero lookup precedes the integer interval check, including
        // zero-delta/paused updates and current < previous near zero.
        if (key == 0) return previous < 0.001f;
        return key > (int) previous && key <= Math.min(current, terminal);
    }
}
