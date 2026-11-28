package dev.capsulearena.battle;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-authoritative raw mode 3/14 kernel. Arena/entry/team packet producers
 * remain separate adapters; this class does not claim every original mode exists.
 * Every round has a new authority, so queued old deaths/spawns cannot affect it.
 */
public final class SourceDeathMatchSession implements SourceBattleSession {
    public enum EndReason { BUDGET_EXHAUSTED, TIME_EXPIRED, CANCELLED }
    public record Result(UUID authorityId, int winningTeamRaw, EndReason reason,
                         int team1BudgetRaw, int team2BudgetRaw, int team1Stars, int team2Stars) {}

    private final UUID authorityId;
    private final int roomModeRaw;
    private final int durationSeconds;
    private final int roomSlotsDwordRaw;
    private final Map<UUID, Participant> participants = new LinkedHashMap<>();
    private final int[] budgets = new int[3];
    private final int[] stars = new int[3];
    private Phase phase = Phase.PREPARING;
    private long deadlineTick = -1;
    private long lastTick = -1;
    private Result result;

    public SourceDeathMatchSession(UUID authorityId, int roomModeRaw, int durationSeconds, int roomSlotsDwordRaw) {
        if (authorityId == null || (roomModeRaw != 3 && roomModeRaw != 14) || durationSeconds <= 0
                || roomSlotsDwordRaw < 2 || roomSlotsDwordRaw > 12) {
            throw new IllegalArgumentException("only explicit source death-match mode 3/14 and room duration");
        }
        this.authorityId = authorityId;
        this.roomModeRaw = roomModeRaw;
        this.durationSeconds = durationSeconds;
        this.roomSlotsDwordRaw = roomSlotsDwordRaw;
    }

    public boolean join(UUID pilotId, int teamRaw, SourceBattleLifeRuntime.UnitCarrier unit) {
        if (phase != Phase.PREPARING || pilotId == null || unit == null || teamRaw < 1 || teamRaw > 2
                || participants.containsKey(pilotId) || participants.size() >= roomSlotsDwordRaw) return false;
        // Native initial word underflow is retained in the resolver, but is not
        // silently turned into thousands of extra lives by the MC adapter.
        if (unit.costWordRaw() > SourceBattleLifeRuntime.INITIAL_BUDGET) return false;
        var life = SourceBattleLifeRuntime.initial(unit);
        participants.put(pilotId, new Participant(pilotId, teamRaw, unit, life, 0, false));
        return true;
    }

    @Override public boolean acceptsUnit(SourceBattleLifeRuntime.UnitCarrier unit) {
        return unit != null && unit.costWordRaw() <= SourceBattleLifeRuntime.INITIAL_BUDGET;
    }

    public boolean start(long gameTick) {
        if (phase != Phase.PREPARING || gameTick < 0 || participants.size() != roomSlotsDwordRaw
                || participants.values().stream().noneMatch(p -> p.teamRaw() == 1)
                || participants.values().stream().noneMatch(p -> p.teamRaw() == 2)) return false;
        // 004B7688..004B76C8 reads literal WaitRoom+71 for BOTH 3 and 14.
        // It is not inferred from team membership or a cached lobby capacity.
        budgets[1] = budgets[2] = (roomSlotsDwordRaw >>> 1) * SourceBattleLifeRuntime.INITIAL_BUDGET;
        // 00481CC4 ends only when NOW > deadline. The MC bridge uses whole seconds.
        deadlineTick = Math.multiplyExact(Math.addExact(Math.floorDiv(gameTick, 20), durationSeconds), 20);
        lastTick = gameTick;
        phase = Phase.RUNNING;
        return true;
    }

    public boolean death(UUID roundAuthority, UUID pilotId, int sequence) {
        var pilot = participants.get(pilotId);
        if (phase != Phase.RUNNING || !authorityId.equals(roundAuthority) || pilot == null
                || pilot.destroyed() || sequence != pilot.deathSequence() + 1) return false;
        int cost = pilot.life().currentLifeCostWordRaw();
        budgets[pilot.teamRaw()] -= cost; // signed team budget, no invented clamp
        stars[3 - pilot.teamRaw()] += SourceBattleLifeRuntime.deathStars(pilot.unit(), cost);
        participants.put(pilotId, new Participant(pilotId, pilot.teamRaw(), pilot.unit(),
                pilot.life(), sequence, true));
        return true;
    }

    /** Called AFTER this world tick's deaths have been collected, preserving simultaneous draws. */
    public void tick(long gameTick) {
        if (phase != Phase.RUNNING) return;
        if (gameTick < lastTick) throw new IllegalArgumentException("match clock moved backwards");
        lastTick = gameTick;
        if (Math.floorDiv(gameTick, 20) > Math.floorDiv(deadlineTick, 20)) finish(EndReason.TIME_EXPIRED);
        else if (budgets[1] <= 0 || budgets[2] <= 0) finish(EndReason.BUDGET_EXHAUSTED);
    }

    public SourceBattleLifeRuntime.Allocation admitRespawn(UUID roundAuthority, UUID pilotId, int sequence) {
        var pilot = participants.get(pilotId);
        if (phase != Phase.RUNNING || !authorityId.equals(roundAuthority) || pilot == null
                || !pilot.destroyed() || sequence != pilot.deathSequence()
                || pilot.life().remainingBudgetWordRaw() == 0) return null;
        var life = SourceBattleLifeRuntime.respawn(pilot.unit(), pilot.life().remainingBudgetWordRaw());
        if (life.hpRaw() == 0) return null; // no fake living MC unit with zero native HP
        participants.put(pilotId, new Participant(pilotId, pilot.teamRaw(), pilot.unit(), life, sequence, false));
        return life;
    }

    public boolean enemies(UUID first, UUID second) {
        var a = participants.get(first);
        var b = participants.get(second);
        return a != null && b != null && a.teamRaw() != b.teamRaw();
    }

    /** Form-bank consumers receive an explicit source carrier, never a rank-based synthesis. */
    public boolean updateActiveUnit(UUID roundAuthority, UUID pilotId, SourceBattleLifeRuntime.UnitCarrier unit) {
        var pilot = participants.get(pilotId);
        if (phase != Phase.RUNNING || !authorityId.equals(roundAuthority) || pilot == null
                || pilot.destroyed() || unit == null || unit.costWordRaw() > SourceBattleLifeRuntime.INITIAL_BUDGET) return false;
        participants.put(pilotId, new Participant(pilotId, pilot.teamRaw(), unit,
                pilot.life(), pilot.deathSequence(), false));
        return true;
    }

    public void close() {
        if (phase == Phase.CLOSED) return;
        if (result == null) finish(EndReason.CANCELLED);
        phase = Phase.CLOSED;
    }

    private void finish(EndReason reason) {
        phase = Phase.RESULTS;
        result = new Result(authorityId, reason == EndReason.CANCELLED ? 0
                : SourceBattleLifeRuntime.victoryTeam(budgets[1], budgets[2]),
                reason, budgets[1], budgets[2], stars[1], stars[2]);
    }

    public UUID authorityId() { return authorityId; }
    public int roomModeRaw() { return roomModeRaw; }
    public Phase phase() { return phase; }
    public long deadlineTick() { return deadlineTick; }
    public Result result() { return result; }
    public Participant participant(UUID id) { return participants.get(id); }
    public List<Participant> participants() { return List.copyOf(participants.values()); }
    public int teamBudget(int raw) { return budgets[raw]; }
}
