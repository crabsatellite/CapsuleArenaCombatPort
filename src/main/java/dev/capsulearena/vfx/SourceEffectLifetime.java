package dev.capsulearena.vfx;

/** Current BFD450 logical Update return, consumed by CEffectObject 649A10.
 * Root auto-destroy is independent of emitter-local auto-destroy/particle counts. */
public final class SourceEffectLifetime {
    // original client E3FEC8 is a double containing the promoted source float literal.
    private static final double NATIVE_LIFETIME_MULTIPLIER = 1.2000000476837158;
    private SourceEffectLifetime() { }
    public static boolean expired(boolean autoDestroy,boolean autoReset,float logicalSeconds,float maximumLifetime) {
        // Native FCOMIP/JBE regards unordered as deadline-reached as well.
        return autoDestroy && !autoReset
                && !(logicalSeconds < maximumLifetime * NATIVE_LIFETIME_MULTIPLIER);
    }
    /** C57C40..C57C5A: resource lifetime is not the CEffect::Update return. */
    public static boolean requiresForcedRestore(int detachOption, boolean logicalActive) {
        return detachOption != 3 || !logicalActive;
    }
}
