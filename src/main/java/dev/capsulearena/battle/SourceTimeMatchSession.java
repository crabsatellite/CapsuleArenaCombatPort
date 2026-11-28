package dev.capsulearena.battle;

import java.util.UUID;

/** Explicit team raw1/13 factory. Item/personal/AI/ship/mission cannot fall back here. */
public final class SourceTimeMatchSession extends SourceTeamStarMatchSession {
    public SourceTimeMatchSession(UUID authority, int mode, int duration, int joined) {
        super(authority, requireTimeMode(mode), duration, joined);
    }
    private static int requireTimeMode(int mode) {
        if (mode != 1 && mode != 13) throw new IllegalArgumentException("team raw1/13 only");
        return mode;
    }
}
