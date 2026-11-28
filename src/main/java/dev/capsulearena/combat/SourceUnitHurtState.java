package dev.capsulearena.combat;

/**
 * Literal unit-hurt state carried by the original combat event/network path.
 *
 * <p>The current client dispatch at {@code SyncUnitHurtState 0x006D84B0}
 * consumes these values independently from HP and Shield. Raw zero returns
 * without a state transition; NORMAL restores the independent status/opacity
 * channel, while the per-hit HurtInit has its own producer. KNOCKDOWN queues
 * KnockdownInit. The remaining values stay explicit so later reverse
 * engineering cannot silently collapse them into a damage threshold.</p>
 */
public enum SourceUnitHurtState {
    NO_REACTION(0),
    NORMAL(1),
    KNOCKDOWN(2),
    SPECIAL(3),
    SPECIAL_HURT(4),
    RESPAWN(6),
    HIDE(7),
    UNKNOWN(-1);

    private final int sourceRaw;

    SourceUnitHurtState(int sourceRaw) {
        this.sourceRaw = sourceRaw;
    }

    public int getSourceRaw() {
        return sourceRaw;
    }

    public boolean isKnockdown() {
        return this == KNOCKDOWN;
    }

    /** 6D84B0 returns before every write for incoming raw0. Keep the raw hit
     * record for telemetry, but never install NO_REACTION as a live status. */
    public boolean synchronizesUnitStatus() {
        return this != NO_REACTION && this != UNKNOWN;
    }

    public static SourceUnitHurtState fromSourceRaw(int raw) {
        for (SourceUnitHurtState state : values()) {
            if (state.sourceRaw == raw) return state;
        }
        return UNKNOWN;
    }
}
