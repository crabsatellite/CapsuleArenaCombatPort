package dev.capsulearena.combat;

/** Exact ordinary 6B41A0 message gate. The MC caller supplies its accepted
 * source feature masks and source-capacity adapter; no guessed skill labels. */
public final class SourceAmmoConsumption {
    private SourceAmmoConsumption() { }
    public static long featureBit(int feature) { return feature > 0 && feature <= 64 ? 1L << (feature - 1) : 0; }
    public static boolean inhibited(long e90, long ea0, int slot) {
        long bits = e90 | ea0;
        return (bits & featureBit(4)) != 0 || slot >= 0 && slot <= 2 && (bits & featureBit(9 + slot)) != 0;
    }
    public static boolean messageConsumes(int message) { return message == 1 || message == 8; }
    public static int afterMessage(int current, int sourceCapacity, int message, boolean inhibited) {
        if (!messageConsumes(message) || inhibited) return current;
        // The original stored counter is a signed short and is clamped AFTER
        // decrement. Zero does not make an already-admitted burst throw.
        int decremented = (short) (current - 1);
        if (decremented < 0) return 0;
        return Math.min((short) sourceCapacity, decremented);
    }
}
