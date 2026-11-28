package dev.capsulearena.battle;

import java.util.UUID;

/** Shared round lifecycle, NOT a default ruleset for unidentified source modes. */
public interface SourceBattleSession {
    enum Phase { PREPARING, RUNNING, RESULTS, CLOSED }
    record Participant(UUID pilotId, int teamRaw, SourceBattleLifeRuntime.UnitCarrier unit,
                       SourceBattleLifeRuntime.Allocation life, int deathSequence, boolean destroyed) {}
    UUID authorityId();
    int roomModeRaw();
    /** Separate native namespace: personal type1 is NOT another raw mode id. */
    default int roomTypeRaw() { return 2; }
    Phase phase();
    long deadlineTick();
    Participant participant(UUID pilot);
    boolean acceptsUnit(SourceBattleLifeRuntime.UnitCarrier unit);
    boolean join(UUID pilot, int team, SourceBattleLifeRuntime.UnitCarrier unit);
    boolean start(long gameTick);
    boolean enemies(UUID first, UUID second);
    boolean updateActiveUnit(UUID authority, UUID pilot, SourceBattleLifeRuntime.UnitCarrier unit);
    boolean death(UUID authority, UUID pilot, int sequence);
    void tick(long gameTick);
    SourceBattleLifeRuntime.Allocation admitRespawn(UUID authority, UUID pilot, int sequence);
    void close();
}
