package dev.capsulearena.battle;

import java.util.*;

/** Explicit room mode1/type1 only. Full sorties and personal creator credit,
 * never opposing-team score, deathmatch reserve or a guessed other-mode alias. */
public final class SourcePersonalMatchSession implements SourceBattleSession {
    public enum EndReason { TIME_EXPIRED, CANCELLED }
    public record Result(UUID authorityId, EndReason reason, List<SourcePersonalRankRuntime.Placement> placements) {
        public Result { placements = List.copyOf(placements); }
    }
    private final UUID authorityId;
    private final int duration, joinedCount;
    private final Map<UUID, Participant> participants = new LinkedHashMap<>();
    private final Map<UUID, SourcePersonalRankRuntime.Score> scores = new LinkedHashMap<>();
    private Phase phase = Phase.PREPARING;
    private long deadlineTick = -1, lastTick = -1;
    private Result result;
    public SourcePersonalMatchSession(UUID authority, int durationSeconds, int joined) {
        if (authority == null || durationSeconds <= 0 || joined < 2 || joined > 12)
            throw new IllegalArgumentException("personal authority/duration/occupied seats");
        authorityId = authority; duration = durationSeconds; joinedCount = joined;
    }
    private static SourceBattleLifeRuntime.Allocation full(SourceBattleLifeRuntime.UnitCarrier unit) {
        return new SourceBattleLifeRuntime.Allocation(0, 0, unit.fullHpRaw());
    }
    @Override public boolean acceptsUnit(SourceBattleLifeRuntime.UnitCarrier unit) { return unit != null; }
    @Override public boolean join(UUID pilot, int team, SourceBattleLifeRuntime.UnitCarrier unit) {
        if (phase != Phase.PREPARING || pilot == null || team != 0 || unit == null
                || participants.containsKey(pilot) || participants.size() >= joinedCount) return false;
        participants.put(pilot, new Participant(pilot, 0, unit, full(unit), 0, false));
        scores.put(pilot, new SourcePersonalRankRuntime.Score(0, 0, 0)); return true;
    }
    @Override public boolean start(long gameTick) {
        if (phase != Phase.PREPARING || gameTick < 0 || participants.size() != joinedCount) return false;
        deadlineTick = Math.multiplyExact(Math.addExact(Math.floorDiv(gameTick, 20), duration), 20);
        lastTick = gameTick; phase = Phase.RUNNING; return true;
    }
    @Override public boolean enemies(UUID a, UUID b) {
        return a != null && b != null && !a.equals(b) && participants.containsKey(a) && participants.containsKey(b);
    }
    @Override public boolean updateActiveUnit(UUID authority, UUID pilot, SourceBattleLifeRuntime.UnitCarrier unit) {
        var p = participants.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || p.destroyed() || unit == null) return false;
        participants.put(pilot, new Participant(pilot, 0, unit, p.life(), p.deathSequence(), false)); return true;
    }
    @Override public boolean death(UUID authority, UUID victim, int sequence) { return death(authority, victim, sequence, null); }
    public boolean death(UUID authority, UUID victim, int sequence, UUID creator) {
        var p = participants.get(victim);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || p.destroyed()
                || sequence != p.deathSequence() + 1 || creator != null && !enemies(creator, victim)) return false;
        // 4ACC16 native uint32 death++; 47C202/47C218 creator stars/kills++.
        // Environment has NULL creator; never reuses an old last-hit weapon/id.
        scores.put(victim, scores.get(victim).died());
        if (creator != null) scores.put(creator, scores.get(creator).credited(p.unit().starByteRaw()));
        participants.put(victim, new Participant(victim, 0, p.unit(), p.life(), sequence, true)); return true;
    }
    @Override public SourceBattleLifeRuntime.Allocation admitRespawn(UUID authority, UUID pilot, int sequence) {
        var p = participants.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || !p.destroyed()
                || sequence != p.deathSequence()) return null;
        var life = full(p.unit()); participants.put(pilot, new Participant(pilot, 0, p.unit(), life, sequence, false)); return life;
    }
    @Override public void tick(long tick) {
        if (phase != Phase.RUNNING) return;
        if (tick < lastTick) throw new IllegalArgumentException("personal clock moved backwards");
        lastTick = tick;
        if (Math.floorDiv(tick, 20) > Math.floorDiv(deadlineTick, 20)) finish(EndReason.TIME_EXPIRED);
    }
    private void finish(EndReason reason) {
        phase = Phase.RESULTS;
        result = new Result(authorityId, reason, reason == EndReason.CANCELLED ? List.of() : standings());
    }
    public List<SourcePersonalRankRuntime.Placement> standings() {
        return SourcePersonalRankRuntime.rank(scores.entrySet().stream().map(e -> new SourcePersonalRankRuntime.Entry(e.getKey(), e.getValue())).toList());
    }
    public SourcePersonalRankRuntime.Score score(UUID pilot) { return scores.get(pilot); }
    public Result result() { return result; }
    @Override public int roomTypeRaw() { return 1; }
    @Override public int roomModeRaw() { return 1; }
    @Override public UUID authorityId() { return authorityId; }
    @Override public Phase phase() { return phase; }
    @Override public long deadlineTick() { return deadlineTick; }
    @Override public Participant participant(UUID pilot) { return participants.get(pilot); }
    @Override public void close() { if (phase != Phase.CLOSED) { if (result == null) finish(EndReason.CANCELLED); phase = Phase.CLOSED; } }
}
