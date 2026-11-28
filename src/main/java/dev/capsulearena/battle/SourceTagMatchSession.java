package dev.capsulearena.battle;

import java.util.*;

/** Explicit TEAM raw7 four-bank kernel. These banks are sorties, NOT R forms or
 * weapon banks. Current-server 004D6F94 loads at most four ordered 0x99 records;
 * 004D7144 sums their stars into a BYTE; 004B73A1 sums that byte per team.
 * 004871FF retains the requested living bank or scans index0..3 for a living
 * one. Destroyed banks are never refilled. Grid/raw6 is deliberately separate:
 * its 00487317 branch and 0047D265 death path have different semantics.
 *
 * No public native tag controls, ship/carrier, equipment tag timer, inventory,
 * modified-HP producer, sparse loadout or all-mode parity is implied. */
public final class SourceTagMatchSession implements SourceBattleSession {
    public enum EndReason { STARS_EXHAUSTED, TIME_EXPIRED, CANCELLED }
    public record Result(UUID authorityId, int winningTeamRaw, EndReason reason,
                         int team1RemainingStars, int team2RemainingStars,
                         int team1CreditedStars, int team2CreditedStars) {}
    public record Bank(SourceBattleLifeRuntime.UnitCarrier unit, long hpRaw) {}
    public record Stock(List<Bank> banks, int activeBankRaw, int preferredBankRaw,
                        int remainingCountByteRaw, int remainingStarsByteRaw) {
        public Stock { banks = List.copyOf(banks); }
    }
    private record Loadout(List<SourceBattleLifeRuntime.UnitCarrier> banks, int active, int preferred) {
        private Loadout { banks = List.copyOf(banks); }
    }
    private final UUID authorityId;
    private final int duration, joinedCount;
    private final Map<UUID, Loadout> preparing = new LinkedHashMap<>();
    private final Map<UUID, Participant> participants = new LinkedHashMap<>();
    private final Map<UUID, Stock> stocks = new LinkedHashMap<>();
    private final Map<UUID, SourceTagSwitchRuntime.State> tagStates = new LinkedHashMap<>();
    private final int[] remaining = new int[3], credited = new int[3];
    private Phase phase = Phase.PREPARING;
    private long deadlineTick = -1, lastTick = -1;
    private Result result;

    public SourceTagMatchSession(UUID authorityId, int durationSeconds, int joinedCountRaw) {
        if (authorityId == null || durationSeconds <= 0 || joinedCountRaw < 2 || joinedCountRaw > 12)
            throw new IllegalArgumentException("explicit TEAM raw7 duration and occupied count required");
        this.authorityId = authorityId; duration = durationSeconds; joinedCount = joinedCountRaw;
    }
    /** Explicit contiguous MC loadout adapter, preserving order and duplicates.
     * Native holes are not silently compacted into different source indices. */
    public boolean prepareBanks(UUID pilot, List<SourceBattleLifeRuntime.UnitCarrier> banks,
                                int activeBankRaw, int preferredBankRaw) {
        if (phase != Phase.PREPARING || pilot == null || participants.containsKey(pilot)
                || preparing.containsKey(pilot) || banks == null || banks.isEmpty() || banks.size() > 4
                || banks.stream().anyMatch(Objects::isNull) || activeBankRaw < 0 || activeBankRaw >= banks.size()
                || preferredBankRaw < 0 || preferredBankRaw >= banks.size()) return false;
        preparing.put(pilot, new Loadout(banks, activeBankRaw, preferredBankRaw)); return true;
    }
    public void abandonPreparation(UUID pilot) { if (phase == Phase.PREPARING && !participants.containsKey(pilot)) preparing.remove(pilot); }
    /** Optional authenticated ship/equipment carrier. Without it voluntary
     * swap is refused; the already verified death-sortie lane is unchanged. */
    public boolean prepareTagCarrier(UUID pilot, SourceTagSwitchRuntime.Carrier carrier) {
        if (phase != Phase.PREPARING || pilot == null || carrier == null
                || !participants.containsKey(pilot) || tagStates.containsKey(pilot)) return false;
        tagStates.put(pilot, SourceTagSwitchRuntime.initial(carrier)); return true;
    }
    private static SourceBattleLifeRuntime.Allocation allocation(Bank bank) {
        // No native 1000 reserve in this ruleset. HP is the selected bank's
        // retained HP, NOT a refill from the outgoing or base unit.
        return new SourceBattleLifeRuntime.Allocation(0, 0, bank.hpRaw());
    }
    @Override public boolean acceptsUnit(SourceBattleLifeRuntime.UnitCarrier unit) { return unit != null; }
    @Override public boolean join(UUID pilot, int team, SourceBattleLifeRuntime.UnitCarrier unit) {
        var loadout = preparing.get(pilot);
        if (phase != Phase.PREPARING || pilot == null || team < 1 || team > 2 || unit == null
                || participants.containsKey(pilot) || participants.size() >= joinedCount || loadout == null
                || !unit.equals(loadout.banks().get(loadout.active()))) return false;
        var banks = loadout.banks().stream().map(u -> new Bank(u, u.fullHpRaw())).toList();
        int starsByte = 0;
        for (var bank : banks) starsByte = (starsByte + bank.unit().starByteRaw()) & 255;
        stocks.put(pilot, new Stock(banks, loadout.active(), loadout.preferred(), banks.size(), starsByte));
        participants.put(pilot, new Participant(pilot, team, unit, allocation(banks.get(loadout.active())), 0, false));
        preparing.remove(pilot); return true;
    }
    @Override public boolean start(long gameTick) {
        if (phase != Phase.PREPARING || gameTick < 0 || participants.size() != joinedCount || !preparing.isEmpty()
                || participants.values().stream().noneMatch(p -> p.teamRaw() == 1)
                || participants.values().stream().noneMatch(p -> p.teamRaw() == 2)) return false;
        for (var p : participants.values()) remaining[p.teamRaw()] += stocks.get(p.pilotId()).remainingStarsByteRaw();
        deadlineTick = Math.multiplyExact(Math.addExact(Math.floorDiv(gameTick, 20), duration), 20);
        lastTick = gameTick; phase = Phase.RUNNING; return true;
    }
    @Override public boolean enemies(UUID first, UUID second) {
        var a = participants.get(first); var b = participants.get(second);
        return a != null && b != null && a.teamRaw() != b.teamRaw();
    }
    @Override public boolean updateActiveUnit(UUID authority, UUID pilot, SourceBattleLifeRuntime.UnitCarrier unit) {
        var p = participants.get(pilot); var stock = stocks.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || p.destroyed() || unit == null) return false;
        // A form lives inside its sortie bank. Updating the current form does
        // NOT recalculate initial team stock or convert R into a tag switch.
        var banks = new ArrayList<>(stock.banks()); var old = banks.get(stock.activeBankRaw());
        banks.set(stock.activeBankRaw(), new Bank(unit, Math.min(old.hpRaw(), unit.fullHpRaw())));
        stocks.put(pilot, new Stock(banks, stock.activeBankRaw(), stock.preferredBankRaw(),
                stock.remainingCountByteRaw(), stock.remainingStarsByteRaw()));
        participants.put(pilot, new Participant(pilot, p.teamRaw(), unit, p.life(), p.deathSequence(), false)); return true;
    }
    @Override public boolean death(UUID authority, UUID pilot, int sequence) {
        var p = participants.get(pilot); var stock = stocks.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || p.destroyed()
                || sequence != p.deathSequence() + 1) return false;
        int stars = p.unit().starByteRaw();
        credited[3 - p.teamRaw()] += stars;
        // 0047C132/0047C1BE has a signed lower clamp, unlike deathmatch cost.
        remaining[p.teamRaw()] = Math.max(0, remaining[p.teamRaw()] - stars);
        var banks = new ArrayList<>(stock.banks()); banks.set(stock.activeBankRaw(), new Bank(p.unit(), 0));
        stocks.put(pilot, new Stock(banks, stock.activeBankRaw(), stock.preferredBankRaw(),
                (stock.remainingCountByteRaw() - 1) & 255, (stock.remainingStarsByteRaw() - stars) & 255));
        participants.put(pilot, new Participant(pilot, p.teamRaw(), p.unit(), p.life(), sequence, true)); return true;
    }
    /** Scene observation of this round's actual active HP; inactive banks remain
     * untouched. Native bank+34 is uint32. No packet can grant a refill here. */
    public boolean observeActiveHp(UUID authority, UUID pilot, long hpRaw) {
        var p = participants.get(pilot); var stock = stocks.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || p.destroyed()
                || hpRaw < 0 || hpRaw > p.unit().fullHpRaw()) return false;
        var banks = new ArrayList<>(stock.banks()); banks.set(stock.activeBankRaw(), new Bank(p.unit(), hpRaw));
        stocks.put(pilot, new Stock(banks, stock.activeBankRaw(), stock.preferredBankRaw(),
                stock.remainingCountByteRaw(), stock.remainingStarsByteRaw())); return true;
    }
    /** Server-owned request path. Caller resolves both NORMAL root carriers
     * from this pilot's declared per-sortie maps, not a form-id union. Source
     * 00666470 normalizes an outgoing alternate form before parking its deck.
     * Death/count/stars are untouched by a voluntary change. */
    public boolean tag(UUID authority, UUID pilot, int targetBank, long gameTick,
                       SourceBattleLifeRuntime.UnitCarrier outgoingRoot,
                       SourceBattleLifeRuntime.UnitCarrier incomingRoot) {
        var p = participants.get(pilot); var stock = stocks.get(pilot); var state = tagStates.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || p.destroyed()
                || state == null || outgoingRoot == null || incomingRoot == null || gameTick < lastTick
                || Math.floorDiv(gameTick,20) > Math.floorDiv(deadlineTick,20)
                || targetBank < 0 || targetBank >= stock.banks().size() || targetBank == stock.activeBankRaw()
                || stock.banks().get(stock.activeBankRaw()).hpRaw() <= 0 || stock.banks().get(targetBank).hpRaw() <= 0) return false;
        state = SourceTagSwitchRuntime.tick(state, Math.floorDiv(gameTick,20));
        var consumed = SourceTagSwitchRuntime.consume(state, Math.floorDiv(gameTick,20));
        if (consumed == null) return false;
        var banks = new ArrayList<>(stock.banks());
        long parkedHp = SourceTagSwitchRuntime.repairedHp(banks.get(stock.activeBankRaw()).hpRaw(), outgoingRoot.fullHpRaw(), state.carrier());
        banks.set(stock.activeBankRaw(), new Bank(outgoingRoot, parkedHp));
        var incoming = new Bank(incomingRoot, Math.min(banks.get(targetBank).hpRaw(), incomingRoot.fullHpRaw()));
        banks.set(targetBank, incoming);
        stocks.put(pilot, new Stock(banks,targetBank,stock.preferredBankRaw(),stock.remainingCountByteRaw(),stock.remainingStarsByteRaw()));
        participants.put(pilot,new Participant(pilot,p.teamRaw(),incomingRoot,allocation(incoming),p.deathSequence(),false));
        tagStates.put(pilot,consumed); return true;
    }
    public SourceTagSwitchRuntime.State tagState(UUID pilot) { return tagStates.get(pilot); }
    @Override public SourceBattleLifeRuntime.Allocation admitRespawn(UUID authority, UUID pilot, int sequence) {
        var p = participants.get(pilot); var stock = stocks.get(pilot);
        if (phase != Phase.RUNNING || !authorityId.equals(authority) || p == null || !p.destroyed()
                || sequence != p.deathSequence() || stock.remainingCountByteRaw() == 0) return null;
        int next = stock.preferredBankRaw();
        if (stock.banks().get(next).hpRaw() == 0) {
            next = -1;
            for (int i = 0; i < stock.banks().size(); i++) if (stock.banks().get(i).hpRaw() > 0) { next = i; break; }
        }
        if (next < 0) return null; // corrupt/no living bank cannot produce a fake life
        var bank = stock.banks().get(next); var life = allocation(bank);
        stocks.put(pilot, new Stock(stock.banks(), next, stock.preferredBankRaw(),
                stock.remainingCountByteRaw(), stock.remainingStarsByteRaw()));
        tagStates.computeIfPresent(pilot,(ignored,state)->SourceTagSwitchRuntime.respawn(state));
        participants.put(pilot, new Participant(pilot, p.teamRaw(), bank.unit(), life, sequence, false)); return life;
    }
    @Override public void tick(long gameTick) {
        if (phase != Phase.RUNNING) return;
        if (gameTick < lastTick) throw new IllegalArgumentException("match clock moved backwards");
        lastTick = gameTick;
        tagStates.replaceAll((pilot,state) -> SourceTagSwitchRuntime.tick(state,Math.floorDiv(gameTick,20)));
        if (Math.floorDiv(gameTick, 20) > Math.floorDiv(deadlineTick, 20)) finish(EndReason.TIME_EXPIRED);
        else if (remaining[1] <= 0 || remaining[2] <= 0) finish(EndReason.STARS_EXHAUSTED);
    }
    private void finish(EndReason reason) {
        phase = Phase.RESULTS;
        int winner = reason == EndReason.CANCELLED ? 0 : remaining[1] > remaining[2] ? 1 : remaining[1] < remaining[2] ? 2 : 0;
        result = new Result(authorityId, winner, reason, remaining[1], remaining[2], credited[1], credited[2]);
    }
    @Override public void close() { if (phase != Phase.CLOSED) { if (result == null) finish(EndReason.CANCELLED); preparing.clear(); phase = Phase.CLOSED; } }
    @Override public UUID authorityId() { return authorityId; }
    @Override public int roomModeRaw() { return 7; }
    @Override public Phase phase() { return phase; }
    @Override public long deadlineTick() { return deadlineTick; }
    @Override public Participant participant(UUID pilot) { return participants.get(pilot); }
    public Stock stock(UUID pilot) { return stocks.get(pilot); }
    public Result result() { return result; }
    public int teamRemainingStars(int team) { if (team < 1 || team > 2) throw new IllegalArgumentException("team"); return remaining[team]; }
    public int teamCreditedStars(int team) { if (team < 1 || team > 2) throw new IllegalArgumentException("team"); return credited[team]; }
}
