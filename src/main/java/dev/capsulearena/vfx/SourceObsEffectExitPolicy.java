package dev.capsulearena.vfx;

/** C59700 resource-active mask, parent/ownership checks and C5A454 jump table. */
public final class SourceObsEffectExitPolicy {
    public enum Exit { RETAIN, DETACH, FORCED_END, SET_FORCED_END }
    private SourceObsEffectExitPolicy() { }
    public static Exit select(boolean global, boolean incomingReference, boolean attached,
                              boolean sourceResourceOwned, int option) {
        if (global || incomingReference || !attached || !sourceResourceOwned) return Exit.RETAIN;
        return switch (option) {
            case 0 -> Exit.DETACH;
            case 1, 3 -> Exit.FORCED_END;
            case 2 -> Exit.SET_FORCED_END;
            default -> Exit.RETAIN;
        };
    }
}
