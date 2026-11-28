package dev.capsulearena.battle;

import java.util.*;

/** Shared, authenticated team-star/time arithmetic; NOT a room factory.
 * Raw11's independent result consumer 004923A6 calls the same 00484D40 winner.
 * Current server 004D1FCD takes the victim bank+A
 * star BYTE, 0047C0F2/0047C17E credits the opposing team, 00484D40 compares signed
 * stars, and 00487554 restores full bank+4 HP without consuming reserve. */
public abstract class SourceTeamStarMatchSession implements SourceBattleSession {
    public enum EndReason { TIME_EXPIRED, CANCELLED }
    public record Result(UUID authorityId, int winningTeamRaw, EndReason reason, int team1Stars, int team2Stars) {}
    private final UUID authorityId;
    private final int mode, duration, joinedCount;
    private final Map<UUID, Participant> participants = new LinkedHashMap<>();
    private final int[] stars = new int[3];
    private Phase phase = Phase.PREPARING;
    private long deadlineTick = -1, lastTick = -1;
    private Result result;

    protected SourceTeamStarMatchSession(UUID authorityId, int mode, int durationSeconds, int joinedCountRaw) {
        if (authorityId == null || (mode != 1 && mode != 11 && mode != 13) || durationSeconds <= 0
                || joinedCountRaw < 2 || joinedCountRaw > 12)
            throw new IllegalArgumentException("authenticated team-star mode, duration, joined count required");
        this.authorityId = authorityId; this.mode = mode; duration = durationSeconds; joinedCount = joinedCountRaw;
    }
    private static SourceBattleLifeRuntime.Allocation full(SourceBattleLifeRuntime.UnitCarrier unit) {
        // Reserve/cost fields are NOT native time-match consumers. No fake 1000 budget.
        return new SourceBattleLifeRuntime.Allocation(0, 0, unit.fullHpRaw());
    }
    @Override public boolean acceptsUnit(SourceBattleLifeRuntime.UnitCarrier unit) { return unit != null; }
    @Override public boolean join(UUID pilot, int team, SourceBattleLifeRuntime.UnitCarrier unit) {
        if (phase != Phase.PREPARING || pilot == null || team < 1 || team > 2 || unit == null
                || participants.containsKey(pilot) || participants.size() >= joinedCount) return false;
        participants.put(pilot, new Participant(pilot, team, unit, full(unit), 0, false)); return true;
    }
    @Override public boolean start(long gameTick) {
        if (phase != Phase.PREPARING || gameTick < 0 || participants.size() != joinedCount
                || participants.values().stream().noneMatch(p -> p.teamRaw() == 1)
                || participants.values().stream().noneMatch(p -> p.teamRaw() == 2)) return false;
        deadlineTick = Math.multiplyExact(Math.addExact(Math.floorDiv(gameTick, 20), duration), 20);
        lastTick = gameTick; phase = Phase.RUNNING; return true;
    }
    @Override public boolean enemies(UUID first, UUID second) {
        var a = participants.get(first); var b = participants.get(second);
        return a != null && b != null && a.teamRaw() != b.teamRaw();
    }
    @Override public boolean updateActiveUnit(UUID authority, UUID pilot, SourceBattleLifeRuntime.UnitCarrier unit) {
        var p = participants.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || p.destroyed() || unit == null) return false;
        participants.put(pilot, new Participant(pilot, p.teamRaw(), unit, p.life(), p.deathSequence(), false)); return true;
    }
    @Override public boolean death(UUID authority, UUID pilot, int sequence) {
        var p = participants.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || p.destroyed()
                || sequence != p.deathSequence() + 1) return false;
        stars[3 - p.teamRaw()] += p.unit().starByteRaw(); // signed int32 ADD/wrap, no clamp
        participants.put(pilot, new Participant(pilot, p.teamRaw(), p.unit(), p.life(), sequence, true)); return true;
    }
    @Override public SourceBattleLifeRuntime.Allocation admitRespawn(UUID authority, UUID pilot, int sequence) {
        var p = participants.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || !p.destroyed()
                || sequence != p.deathSequence()) return null;
        var life = full(p.unit());
        participants.put(pilot, new Participant(pilot, p.teamRaw(), p.unit(), life, sequence, false)); return life;
    }
    @Override public void tick(long gameTick) {
        if (phase != Phase.RUNNING) return;
        if (gameTick < lastTick) throw new IllegalArgumentException("match clock moved backwards");
        lastTick = gameTick;
        // Unlike death/grid, no budget-exhaustion early finish, even after many kills.
        if (Math.floorDiv(gameTick, 20) > Math.floorDiv(deadlineTick, 20)) finish(EndReason.TIME_EXPIRED);
    }
    private void finish(EndReason reason) {
        phase = Phase.RESULTS;
        int winner = reason == EndReason.CANCELLED ? 0 : stars[1] > stars[2] ? 1 : stars[1] < stars[2] ? 2 : 0;
        result = new Result(authorityId, winner, reason, stars[1], stars[2]);
    }
    @Override public void close() { if (phase != Phase.CLOSED) { if (result == null) finish(EndReason.CANCELLED); phase = Phase.CLOSED; } }
    @Override public UUID authorityId() { return authorityId; }
    @Override public int roomModeRaw() { return mode; }
    @Override public Phase phase() { return phase; }
    @Override public long deadlineTick() { return deadlineTick; }
    @Override public Participant participant(UUID pilot) { return participants.get(pilot); }
    public Result result() { return result; }
    public int teamStars(int team) { if (team < 1 || team > 2) throw new IllegalArgumentException("team"); return stars[team]; }
}
