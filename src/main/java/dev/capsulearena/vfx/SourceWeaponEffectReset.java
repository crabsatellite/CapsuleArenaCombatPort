package dev.capsulearena.vfx;

/**
 * 6B9600: accepted selection resets only type-5 children directly attached to
 * the first exact "beam sword" model node. Not all sword-light resources.
 */
public final class SourceWeaponEffectReset {
    public static final String NODE = "beam sword";
    private long observed = -1;
    private int absorbed;

    public static boolean matches(String attachedNode) { return NODE.equals(attachedNode); }

    /**
     * A replicated counter retains multiple accepted changes in one network
     * update, including a round trip to the original slot. A newly constructed
     * model does not replay changes which preceded its resource creation.
     */
    public void consume(long sequence, Runnable reset) {
        if (sequence < 0 || observed > sequence)
            throw new IllegalArgumentException("weapon selection sequence moved backwards");
        if (observed < 0) { observed = sequence; absorbed = 0; return; }
        while (observed < sequence) {
            if (absorbed > 0) absorbed--;
            else reset.run();
            observed++;
        }
        absorbed = 0;
    }

    /**
     * Replicated changes this client had already made through a call only its cinematic role ran:
     * on this client they were same-slot calls, which reset nothing. Counted against the next
     * consumed changes; this client's own accepted change resets through {@code reset} directly.
     */
    public void absorb(int changes) {
        if (changes < 0) throw new IllegalArgumentException("absorbed selection changes");
        absorbed += changes;
    }
}
