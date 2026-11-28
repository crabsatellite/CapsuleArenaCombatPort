package dev.capsulearena.combat;

/** The eight hash-pinned delegate objects installed at CFunnelFSM+0xF04..+0xF90. */
public enum SourceFunnelState {
    INITIAL(0),
    SHOOTING(1),
    MOVING(2),
    MISSION_COMPLETE(3),
    READY(4),
    RANDOM_WAIT(5),
    RANGED_SHOOTING(6),
    DELAYED_MOVE(7);

    private final int sourceIndex;

    SourceFunnelState(int sourceIndex) {
        this.sourceIndex = sourceIndex;
    }

    public int sourceIndex() {
        return sourceIndex;
    }

    public static SourceFunnelState fromSourceIndex(int sourceIndex) {
        for (SourceFunnelState state : values()) {
            if (state.sourceIndex == sourceIndex) return state;
        }
        return INITIAL;
    }
}
