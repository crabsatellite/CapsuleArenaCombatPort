package dev.capsulearena.battle;

import java.util.*;
import java.util.function.IntSupplier;

/** Independent team raw9: 3s opening marks, 1s successor scheduling, fivefold
 * stars when victim OR killer owns a mark, full six-second sorties, time-only
 * victory. Not a normal/deathmatch alias, nor complete native leader UI/packets. */
public final class SourceLeaderMatchSession implements SourceBattleSession {
    public enum EndReason { TIME_EXPIRED, CANCELLED }
    public record Result(UUID authorityId, int winningTeamRaw, EndReason reason, int team1Stars, int team2Stars) {}
    public record MarkChange(int team, SourceLeaderSelectionRuntime.Choice choice) {}
    private final UUID authority;
    private final int duration, occupied;
    private final IntSupplier random;
    private final Map<UUID, Participant> pilots = new LinkedHashMap<>();
    private final Map<UUID, Long> hp = new LinkedHashMap<>();
    private final List<MarkChange> changes = new ArrayList<>();
    private final UUID[] leaders = new UUID[3];
    private final long[] selectionSeconds = new long[3];
    private final int[] stars = new int[3];
    private Phase phase = Phase.PREPARING;
    private long deadline = -1, lastTick = -1;
    private Result result;

    public SourceLeaderMatchSession(UUID authority, int duration, int occupied, IntSupplier random) {
        if (authority == null || duration <= 0 || occupied < 2 || occupied > 12 || random == null)
            throw new IllegalArgumentException("explicit raw9 duration/occupied/source-rand required");
        this.authority = authority; this.duration = duration; this.occupied = occupied; this.random = random;
    }
    private static SourceBattleLifeRuntime.Allocation full(SourceBattleLifeRuntime.UnitCarrier u) {
        return new SourceBattleLifeRuntime.Allocation(0, 0, u.fullHpRaw());
    }
    @Override public boolean join(UUID pilot, int team, SourceBattleLifeRuntime.UnitCarrier unit) {
        if (phase != Phase.PREPARING || pilot == null || team < 1 || team > 2 || unit == null
                || pilots.containsKey(pilot) || pilots.size() >= occupied) return false;
        pilots.put(pilot, new Participant(pilot, team, unit, full(unit), 0, false)); hp.put(pilot, unit.fullHpRaw()); return true;
    }
    @Override public boolean start(long tick) {
        if (phase != Phase.PREPARING || tick < 0 || pilots.size() != occupied
                || pilots.values().stream().noneMatch(p -> p.teamRaw() == 1)
                || pilots.values().stream().noneMatch(p -> p.teamRaw() == 2)) return false;
        long second = Math.floorDiv(tick, 20);
        deadline = Math.multiplyExact(Math.addExact(second, duration), 20);
        selectionSeconds[1] = selectionSeconds[2] = second + 3;
        lastTick = tick; phase = Phase.RUNNING; return true;
    }
    @Override public boolean enemies(UUID a, UUID b) {
        var first = pilots.get(a); var second = pilots.get(b);
        return first != null && second != null && first.teamRaw() != second.teamRaw();
    }
    @Override public boolean updateActiveUnit(UUID owner, UUID pilot, SourceBattleLifeRuntime.UnitCarrier unit) {
        var p = pilots.get(pilot);
        if (phase != Phase.RUNNING || !authority.equals(owner) || p == null || p.destroyed() || unit == null) return false;
        pilots.put(pilot, new Participant(pilot, p.teamRaw(), unit, p.life(), p.deathSequence(), false)); return true;
    }
    public boolean observeHp(UUID owner, UUID pilot, long raw) {
        var p = pilots.get(pilot);
        if (phase != Phase.RUNNING || !authority.equals(owner) || p == null || p.destroyed()
                || raw < 0 || raw > 0xffff_ffffL) return false;
        hp.put(pilot, raw); return true;
    }
    @Override public boolean death(UUID owner, UUID victim, int sequence) {
        return death(owner, victim, sequence, null, lastTick);
    }
    public boolean death(UUID owner, UUID victim, int sequence, UUID killer, long tick) {
        var p = pilots.get(victim);
        if (phase != Phase.RUNNING || !authority.equals(owner) || p == null || p.destroyed()
                || sequence != p.deathSequence() + 1 || tick < lastTick || tick < 0
                || killer != null && !enemies(killer, victim)) return false;
        int team = p.teamRaw(), credit = 3 - team;
        // Both marked gives five, not twenty-five. Environment has no killer,
        // but a marked victim still enters the native OR branch.
        boolean marked = victim.equals(leaders[team]) || killer != null && killer.equals(leaders[credit]);
        stars[credit] += p.unit().starByteRaw() * (marked ? 5 : 1);
        if (victim.equals(leaders[team])) selectionSeconds[team] = Math.floorDiv(tick, 20) + 1;
        pilots.put(victim, new Participant(victim, team, p.unit(), p.life(), sequence, true)); hp.put(victim, 0L); return true;
    }
    @Override public SourceBattleLifeRuntime.Allocation admitRespawn(UUID owner, UUID pilot, int sequence) {
        var p = pilots.get(pilot);
        if (phase != Phase.RUNNING || !authority.equals(owner) || p == null || !p.destroyed() || sequence != p.deathSequence()) return null;
        var life = full(p.unit()); hp.put(pilot, p.unit().fullHpRaw());
        pilots.put(pilot, new Participant(pilot, p.teamRaw(), p.unit(), life, sequence, false)); return life;
    }
    @Override public void tick(long tick) {
        if (phase != Phase.RUNNING) return;
        if (tick < lastTick) throw new IllegalArgumentException("leader clock moved backwards");
        lastTick = tick;
        if (Math.floorDiv(tick, 20) > Math.floorDiv(deadline, 20)) { finish(EndReason.TIME_EXPIRED); return; }
        // Native 32104/deadline3210C are TEAM2, not TEAM1. Preserve native
        // call order because both selections consume the same server CRT stream.
        for (int team : new int[]{2, 1}) if (selectionSeconds[team] > 0 && selectionSeconds[team] <= Math.floorDiv(tick, 20)) {
            selectionSeconds[team] = 0;
            var rows = new ArrayList<SourceLeaderSelectionRuntime.Candidate>(); int slot = 0;
            for (var p : pilots.values()) rows.add(new SourceLeaderSelectionRuntime.Candidate(slot++, p.pilotId(),
                    p.teamRaw(), 0, 1000, hp.get(p.pilotId()), p.unit().fullHpRaw()));
            // Ordinary room initializer uses floor(actual occupied / 2) for BOTH
            // bytes. Uneven rosters are not silently normalized to actual team size.
            var choice = SourceLeaderSelectionRuntime.select(rows, team, occupied / 2, leaders[team], random);
            if (choice != null) { leaders[team] = choice.pilot(); hp.put(choice.pilot(), choice.hp()); changes.add(new MarkChange(team, choice)); }
            // Native zero/single count branch returns from the whole procedure;
            // the second team's pending clock is processed on the next update.
            if (occupied / 2 <= 1) break;
        }
    }
    public List<MarkChange> drainMarkChanges() { var copy = List.copyOf(changes); changes.clear(); return copy; }
    /** 4DE330 same-team item transfer clears that mark's pending clock. A
     * consumed-but-ineligible item must not fall back to a sandbox role write. */
    public boolean takeMark(UUID owner, UUID pilot) {
        var p = pilots.get(pilot);
        if (phase != Phase.RUNNING || !authority.equals(owner) || p == null || p.destroyed()) return false;
        UUID old = leaders[p.teamRaw()]; var previous = pilots.get(old);
        if (old == null || old.equals(pilot) || previous == null || previous.destroyed()) return false;
        long recovered = Math.min(p.unit().fullHpRaw(), (hp.get(pilot) + p.unit().fullHpRaw() / 2) & 0xffff_ffffL);
        leaders[p.teamRaw()] = pilot; selectionSeconds[p.teamRaw()] = 0; hp.put(pilot, recovered);
        changes.add(new MarkChange(p.teamRaw(), new SourceLeaderSelectionRuntime.Choice(pilot, recovered, true, false))); return true;
    }
    private void finish(EndReason reason) {
        phase = Phase.RESULTS;
        int winner = reason == EndReason.CANCELLED ? 0 : stars[1] > stars[2] ? 1 : stars[1] < stars[2] ? 2 : 0;
        result = new Result(authority, winner, reason, stars[1], stars[2]);
    }
    @Override public void close() { if (phase != Phase.CLOSED) { if (result == null) finish(EndReason.CANCELLED); phase = Phase.CLOSED; changes.clear(); } }
    @Override public UUID authorityId() { return authority; }
    @Override public int roomModeRaw() { return 9; }
    @Override public Phase phase() { return phase; }
    @Override public long deadlineTick() { return deadline; }
    @Override public Participant participant(UUID pilot) { return pilots.get(pilot); }
    @Override public boolean acceptsUnit(SourceBattleLifeRuntime.UnitCarrier unit) { return unit != null; }
    public List<UUID> pilotIds() { return List.copyOf(pilots.keySet()); }
    public UUID leader(int team) { requireTeam(team); return leaders[team]; }
    public int teamStars(int team) { requireTeam(team); return stars[team]; }
    public Result result() { return result; }
    private static void requireTeam(int team) { if (team < 1 || team > 2) throw new IllegalArgumentException("team"); }
}
