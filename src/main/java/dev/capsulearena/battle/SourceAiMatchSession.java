package dev.capsulearena.battle;

import java.util.UUID;

/** Raw11 only: native time-only end, signed team-star winner and full sorties.
 * This kernel does not authenticate NPC decisions, maps, modified HP or rewards. */
public final class SourceAiMatchSession extends SourceTeamStarMatchSession {
    public SourceAiMatchSession(UUID authority, int duration, int joinedIncludingBots) {
        super(authority, 11, duration, joinedIncludingBots);
    }
}
