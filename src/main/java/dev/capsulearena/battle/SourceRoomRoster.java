package dev.capsulearena.battle;

import java.util.*;

/** Minecraft lobby authority, not a reconstruction of the native room protocol.
 * Native mode kernels remain independent. Revisions bind every mutating intent. */
public final class SourceRoomRoster {
    /** Explicit practice-room allowlist, not the native factory's default branch. */
    public static List<Integer> supportedModes() { return List.of(1, 3, 6, 7, 9, 11); }
    public static boolean deckMode(int mode) { return mode==6 || mode==7; }
    public enum Phase { LOBBY, STARTING, RUNNING, RESULTS, CLOSED }
    public record Seat(UUID pilot, int unitId, int team, boolean ready, List<Integer> banks, int shipId) {
        public Seat { banks=List.copyOf(banks); }
        public Seat(UUID pilot,int unitId,int team,boolean ready) {this(pilot,unitId,team,ready,List.of(unitId),0);}
    }
    private final UUID id;
    private final int mode, duration, roomType;
    private UUID host, round;
    private long revision;
    private int aiDifficulty = 1;
    private Phase phase = Phase.LOBBY;
    private final Map<UUID, Seat> seats = new LinkedHashMap<>();

    public SourceRoomRoster(UUID id, UUID host, int mode, int duration, int unit, int team) {
        if (id == null || host == null || !supportedModes().contains(mode) || duration <= 0
                || duration > 3600 || unit <= 0 || (team==0 ? mode!=1 : team<1 || team>2)
                || mode==11 && team!=1)
            throw new IllegalArgumentException("explicit MC room including raw11 cooperative practice adapter");
        this.id=id; this.host=host; this.mode=mode; this.duration=duration;roomType=team==0?1:2;
        seats.put(host,new Seat(host,unit,team,false));
    }
    private boolean current(long expected) { return revision == expected && phase != Phase.CLOSED; }
    public boolean join(UUID pilot, int unit, int team, long expected) {
        if (!current(expected) || phase != Phase.LOBBY || pilot == null || unit <= 0 || (personal()?team!=0:team<1 || team>2)
                || mode==11 && team!=1 || seats.size() >= (mode==11?6:12) || seats.containsKey(pilot)) return false;
        seats.put(pilot,new Seat(pilot,unit,team,false)); revision++; return true;
    }
    public boolean select(UUID pilot, int unit, long expected) {
        var seat=seats.get(pilot);
        if (!current(expected) || phase != Phase.LOBBY || seat == null || unit <= 0) return false;
        var banks=new ArrayList<>(seat.banks);banks.set(0,unit);
        seats.put(pilot,new Seat(pilot,unit,seat.team,false,banks,seat.shipId)); revision++; return true;
    }
    /** Ordered, contiguous native sortie indices. Duplicate roots stay distinct.
     * Unit/form/ship provenance is validated by the service before mutation. */
    public boolean selectBank(UUID pilot,int slot,int unit,long expected) {
        var s=seats.get(pilot);
        if(!current(expected) || phase!=Phase.LOBBY || !deckMode(mode) || s==null || unit<=0
                || slot<0 || slot>3 || slot>s.banks.size())return false;
        var banks=new ArrayList<>(s.banks);if(slot==banks.size())banks.add(unit);else banks.set(slot,unit);
        seats.put(pilot,new Seat(pilot,banks.getFirst(),s.team,false,banks,s.shipId));revision++;return true;
    }
    public boolean removeLastBank(UUID pilot,long expected) {
        var s=seats.get(pilot);
        if(!current(expected) || phase!=Phase.LOBBY || !deckMode(mode) || s==null || s.banks.size()<=1)return false;
        seats.put(pilot,new Seat(pilot,s.unitId,s.team,false,s.banks.subList(0,s.banks.size()-1),s.shipId));revision++;return true;
    }
    public boolean selectShip(UUID pilot,int ship,long expected) {
        var s=seats.get(pilot);
        if(!current(expected) || phase!=Phase.LOBBY || !deckMode(mode) || s==null || ship<=0)return false;
        seats.put(pilot,new Seat(pilot,s.unitId,s.team,false,s.banks,ship));revision++;return true;
    }
    public boolean team(UUID pilot, int team, long expected) {
        var seat=seats.get(pilot);
        if (!current(expected) || phase != Phase.LOBBY || personal() || mode==11 || seat == null || team < 1 || team > 2) return false;
        seats.put(pilot,new Seat(pilot,seat.unitId,team,false,seat.banks,seat.shipId)); revision++; return true;
    }
    public boolean ready(UUID pilot, boolean ready, long expected) {
        var seat=seats.get(pilot);
        if (!current(expected) || phase != Phase.LOBBY || seat == null) return false;
        if(ready && deckMode(mode) && seat.shipId==0)return false;
        seats.put(pilot,new Seat(pilot,seat.unitId,seat.team,ready,seat.banks,seat.shipId)); revision++; return true;
    }
    public boolean canStart() {
        return phase==Phase.LOBBY && seats.size()>=(mode==11?1:2) && (mode==11 || personal() || seats.values().stream().anyMatch(s -> s.team==1)
                && seats.values().stream().anyMatch(s -> s.team==2))
                && seats.values().stream().allMatch(s -> (!deckMode(mode) || s.shipId>0) && (s.pilot.equals(host) || s.ready));
    }
    public boolean selectAiDifficulty(UUID actor, int difficulty, long expected) {
        if (!current(expected) || phase != Phase.LOBBY || mode != 11 || !host.equals(actor)
                || difficulty < 0 || difficulty > 2) return false;
        aiDifficulty = difficulty; clearReady(); revision++; return true;
    }
    public int aiDifficulty() { return aiDifficulty; }
    public boolean beginStart(UUID actor, long expected) {
        if (!current(expected) || !host.equals(actor) || !canStart()) return false;
        phase=Phase.STARTING; revision++; return true;
    }
    public boolean started(UUID authority) {
        if (phase!=Phase.STARTING || authority==null) return false;
        round=authority; phase=Phase.RUNNING; revision++; return true;
    }
    public void abortStart() { if (phase==Phase.STARTING) { phase=Phase.LOBBY; clearReady(); revision++; } }
    public boolean results(UUID authority) {
        if (phase!=Phase.RUNNING || !Objects.equals(round,authority)) return false;
        phase=Phase.RESULTS; revision++; return true;
    }
    public boolean replay(UUID actor,long expected) {
        if (!current(expected) || phase!=Phase.RESULTS || !host.equals(actor)) return false;
        phase=Phase.LOBBY; round=null; clearReady(); revision++; return true;
    }
    /** Disconnect/leave during a battle cancels; no fabricated forfeit/winner. */
    public boolean leave(UUID pilot,long expected) {
        if (!current(expected) || !seats.containsKey(pilot)) return false;
        seats.remove(pilot);
        if (phase!=Phase.LOBBY || seats.isEmpty()) phase=Phase.CLOSED;
        else if (host.equals(pilot)) { host=seats.keySet().iterator().next(); clearReady(); }
        revision++; return true;
    }
    private void clearReady() { seats.replaceAll((p,s) -> new Seat(p,s.unitId,s.team,false,s.banks,s.shipId)); }
    public void close() { if (phase!=Phase.CLOSED) { phase=Phase.CLOSED; revision++; } }
    public UUID id() { return id; }
    public UUID host() { return host; }
    public UUID round() { return round; }
    public long revision() { return revision; }
    public Phase phase() { return phase; }
    public int mode() { return mode; }
    public int roomType() { return roomType; }
    public boolean personal() { return roomType==1; }
    public int duration() { return duration; }
    public Seat seat(UUID pilot) { return seats.get(pilot); }
    public List<Seat> seats() { return List.copyOf(seats.values()); }
}
