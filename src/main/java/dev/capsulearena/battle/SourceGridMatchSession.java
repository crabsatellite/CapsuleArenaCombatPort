package dev.capsulearena.battle;

import java.util.*;

/** Raw6 automatic-cycle spine. Source identity: <research>grid-match-runtime.json.
 * This is not Tag's finite living-sortie lookup and not an invented capture
 * point mode. Dead-selection is separate from automatic-cycle admission. */
public final class SourceGridMatchSession implements SourceBattleSession {
    public enum DeathOrigin { SOURCE_CONTACT, ENVIRONMENT }
    public enum EndReason { STOCK_EXHAUSTED, TIME_EXPIRED, CANCELLED }
    public record Result(UUID authorityId, int winningTeamRaw, EndReason reason,
                         int team1Remaining, int team2Remaining, int team1Credited, int team2Credited) {}
    public record Bank(SourceBattleLifeRuntime.UnitCarrier root, long hpRaw) {}
    public record Stock(List<Bank> banks, int activeBankRaw, int countByteRaw, int starsByteRaw, boolean resetFlag) {
        public Stock { banks=List.copyOf(banks); }
    }
    private record Loadout(List<SourceBattleLifeRuntime.UnitCarrier> banks, int active) {
        private Loadout { banks=List.copyOf(banks); }
    }
    private static final int[] HALF_COUNT_BUDGETS={80,80,60,80,120,160};
    public static int initialTeamStock(int occupiedCount) {
        if(occupiedCount<2 || occupiedCount>12)throw new IllegalArgumentException("actual occupied count2..12 required");
        return HALF_COUNT_BUDGETS[(occupiedCount>>>1)-1];
    }
    private final UUID authority;
    private final int duration, joinedCount;
    private final Map<UUID,Loadout> preparing=new LinkedHashMap<>();
    private final Map<UUID,Participant> participants=new LinkedHashMap<>();
    private final Map<UUID,Stock> stocks=new LinkedHashMap<>();
    private final Map<UUID,SourceGridSelectionRuntime.Carrier> selectionCarriers=new LinkedHashMap<>();
    private final Map<UUID,Long> deathSeconds=new LinkedHashMap<>();
    private final int[] remaining=new int[3], credited=new int[3];
    private Phase phase=Phase.PREPARING;
    private long deadline=-1,lastTick=-1;
    private Result result;
    public SourceGridMatchSession(UUID authority,int durationSeconds,int occupiedCount) {
        if(authority==null || durationSeconds<=0)throw new IllegalArgumentException("explicit Grid round/duration required");
        initialTeamStock(occupiedCount);
        this.authority=authority;duration=durationSeconds;joinedCount=occupiedCount;
    }
    public boolean prepareBanks(UUID pilot,List<SourceBattleLifeRuntime.UnitCarrier> banks,int active) {
        if(phase!=Phase.PREPARING || pilot==null || participants.containsKey(pilot) || preparing.containsKey(pilot)
                || banks==null || banks.isEmpty() || banks.size()>4 || banks.stream().anyMatch(Objects::isNull)
                || active<0 || active>=banks.size())return false;
        preparing.put(pilot,new Loadout(banks,active));return true;
    }
    public void abandonPreparation(UUID pilot) {if(phase==Phase.PREPARING && !participants.containsKey(pilot))preparing.remove(pilot);}
    public boolean prepareSelectionCarrier(UUID pilot,SourceGridSelectionRuntime.Carrier carrier) {
        if(phase!=Phase.PREPARING || pilot==null || carrier==null || !participants.containsKey(pilot)
                || selectionCarriers.containsKey(pilot))return false;
        selectionCarriers.put(pilot,carrier);return true;
    }
    public SourceGridSelectionRuntime.Carrier selectionCarrier(UUID pilot){return selectionCarriers.get(pilot);}
    public long selectionWaitSeconds(UUID pilot,long nowSecond) {
        var carrier=selectionCarriers.get(pilot);var death=deathSeconds.get(pilot);
        return carrier==null || death==null?0:Math.max(0,SourceGridSelectionRuntime.requiredElapsedSeconds(carrier)-(nowSecond-death));
    }
    private static SourceBattleLifeRuntime.Allocation allocation(Bank bank) {
        return new SourceBattleLifeRuntime.Allocation(0,0,bank.hpRaw());
    }
    @Override public boolean acceptsUnit(SourceBattleLifeRuntime.UnitCarrier unit) {return unit!=null;}
    @Override public boolean join(UUID pilot,int team,SourceBattleLifeRuntime.UnitCarrier unit) {
        var loadout=preparing.get(pilot);
        if(phase!=Phase.PREPARING || pilot==null || team<1 || team>2 || unit==null || loadout==null
                || participants.containsKey(pilot) || participants.size()>=joinedCount || !unit.equals(loadout.banks().get(loadout.active())))return false;
        var banks=loadout.banks().stream().map(u->new Bank(u,u.fullHpRaw())).toList();
        int sum=0;for(var bank:banks)sum=(sum+bank.root().starByteRaw())&255;
        stocks.put(pilot,new Stock(banks,loadout.active(),banks.size(),sum,true));
        participants.put(pilot,new Participant(pilot,team,unit,allocation(banks.get(loadout.active())),0,false));
        preparing.remove(pilot);return true;
    }
    @Override public boolean start(long tick) {
        if(phase!=Phase.PREPARING || tick<0 || participants.size()!=joinedCount || !preparing.isEmpty()
                || participants.values().stream().noneMatch(p->p.teamRaw()==1)
                || participants.values().stream().noneMatch(p->p.teamRaw()==2))return false;
        remaining[1]=remaining[2]=initialTeamStock(joinedCount);
        deadline=Math.multiplyExact(Math.addExact(Math.floorDiv(tick,20),duration),20);
        lastTick=tick;phase=Phase.RUNNING;return true;
    }
    @Override public boolean enemies(UUID a,UUID b) {
        var one=participants.get(a);var two=participants.get(b);
        return one!=null && two!=null && one.teamRaw()!=two.teamRaw();
    }
    @Override public boolean updateActiveUnit(UUID round,UUID pilot,SourceBattleLifeRuntime.UnitCarrier unit) {
        var p=participants.get(pilot);
        if(phase!=Phase.RUNNING || !authority.equals(round) || p==null || p.destroyed() || unit==null)return false;
        // R is inside this sortie; do not rewrite the normal bank's refill HP.
        participants.put(pilot,new Participant(pilot,p.teamRaw(),unit,p.life(),p.deathSequence(),false));return true;
    }
    public boolean observeActiveHp(UUID round,UUID pilot,long hp) {
        var p=participants.get(pilot);var s=stocks.get(pilot);
        if(phase!=Phase.RUNNING || !authority.equals(round) || p==null || p.destroyed() || hp<0
                || hp>s.banks().get(s.activeBankRaw()).root().fullHpRaw())return false;
        var banks=new ArrayList<>(s.banks());var old=banks.get(s.activeBankRaw());
        banks.set(s.activeBankRaw(),new Bank(old.root(),hp));
        stocks.put(pilot,new Stock(banks,s.activeBankRaw(),s.countByteRaw(),s.starsByteRaw(),s.resetFlag()));return true;
    }
    /** Default is the environment path. Only a causal real source-contact
     * callback may opt into the distinct47D265 branch. Stale hit ids cannot. */
    @Override public boolean death(UUID round,UUID pilot,int sequence) {return death(round,pilot,sequence,DeathOrigin.ENVIRONMENT);}
    public boolean death(UUID round,UUID pilot,int sequence,DeathOrigin origin) {
        return death(round,pilot,sequence,origin,lastTick);
    }
    public boolean death(UUID round,UUID pilot,int sequence,DeathOrigin origin,long tick) {
        var p=participants.get(pilot);var s=stocks.get(pilot);
        if(phase!=Phase.RUNNING || !authority.equals(round) || p==null || p.destroyed() || origin==null
                || sequence!=p.deathSequence()+1 || tick<lastTick)return false;
        int stars=p.unit().starByteRaw();credited[3-p.teamRaw()]+=stars;
        remaining[p.teamRaw()]=Math.max(0,remaining[p.teamRaw()]-stars);
        var banks=new ArrayList<>(s.banks());var old=banks.get(s.activeBankRaw());
        banks.set(s.activeBankRaw(),new Bank(old.root(),0));
        boolean environment=origin==DeathOrigin.ENVIRONMENT;
        stocks.put(pilot,new Stock(banks,s.activeBankRaw(),environment?(s.countByteRaw()-1)&255:s.countByteRaw(),
                environment?(s.starsByteRaw()-stars)&255:s.starsByteRaw(),environment?s.resetFlag():false));
        deathSeconds.put(pilot,Math.floorDiv(tick,20));
        participants.put(pilot,new Participant(pilot,p.teamRaw(),p.unit(),p.life(),sequence,true));return true;
    }
    /** MC authority/sequence fences are additional to the signed native rejects.
     * No charge decrement or Tag cooldown is invented here. */
    public int selectionRejection(UUID round,UUID pilot,int sequence,int expectedActive,int target,long tick) {
        var p=participants.get(pilot);var s=stocks.get(pilot);var c=selectionCarriers.get(pilot);
        if(phase!=Phase.RUNNING || !authority.equals(round) || p==null || s==null || c==null
                || !p.destroyed() || sequence!=p.deathSequence() || expectedActive!=s.activeBankRaw()
                || tick<lastTick || Math.floorDiv(tick,20)>Math.floorDiv(deadline,20))return -1;
        return SourceGridSelectionRuntime.reject(c,s.resetFlag(),s.banks().get(s.activeBankRaw()).hpRaw(),
                s.countByteRaw(),s.activeBankRaw(),target,deathSeconds.get(pilot),Math.floorDiv(tick,20));
    }
    public SourceBattleLifeRuntime.Allocation selectDeadBank(UUID round,UUID pilot,int sequence,int expectedActive,int target,long tick) {
        if(selectionRejection(round,pilot,sequence,expectedActive,target,tick)!=0)return null;
        return revive(pilot,target,true);
    }
    @Override public SourceBattleLifeRuntime.Allocation admitRespawn(UUID round,UUID pilot,int sequence) {
        var p=participants.get(pilot);var s=stocks.get(pilot);
        if(phase!=Phase.RUNNING || !authority.equals(round) || p==null || !p.destroyed()
                || sequence!=p.deathSequence() || s.countByteRaw()==0)return null;
        int next=s.resetFlag() || s.activeBankRaw()>=s.countByteRaw()-1?0:s.activeBankRaw()+1;
        return revive(pilot,next,s.resetFlag());
    }
    private SourceBattleLifeRuntime.Allocation revive(UUID pilot,int next,boolean flag) {
        var p=participants.get(pilot);var s=stocks.get(pilot);
        // Literal source restores OUTGOING HP, not every bank or selected HP.
        var banks=new ArrayList<>(s.banks());var outgoing=banks.get(s.activeBankRaw());
        banks.set(s.activeBankRaw(),new Bank(outgoing.root(),outgoing.root().fullHpRaw()));
        var chosen=banks.get(next);var life=allocation(chosen);
        stocks.put(pilot,new Stock(banks,next,s.countByteRaw(),s.starsByteRaw(),flag));
        deathSeconds.remove(pilot);
        participants.put(pilot,new Participant(pilot,p.teamRaw(),chosen.root(),life,p.deathSequence(),false));return life;
    }
    @Override public void tick(long tick) {
        if(phase!=Phase.RUNNING)return;
        if(tick<lastTick)throw new IllegalArgumentException("match clock moved backwards");lastTick=tick;
        if(Math.floorDiv(tick,20)>Math.floorDiv(deadline,20))finish(EndReason.TIME_EXPIRED);
        else if(remaining[1]<=0 || remaining[2]<=0)finish(EndReason.STOCK_EXHAUSTED);
    }
    private void finish(EndReason reason) {
        phase=Phase.RESULTS;
        int winner=reason==EndReason.CANCELLED?0:Integer.compare(remaining[1],remaining[2])>0?1:remaining[1]<remaining[2]?2:0;
        result=new Result(authority,winner,reason,remaining[1],remaining[2],credited[1],credited[2]);
    }
    @Override public void close() {if(phase!=Phase.CLOSED){if(result==null)finish(EndReason.CANCELLED);preparing.clear();phase=Phase.CLOSED;}}
    @Override public UUID authorityId() {return authority;}
    @Override public int roomModeRaw() {return 6;}
    @Override public Phase phase() {return phase;}
    @Override public long deadlineTick() {return deadline;}
    @Override public Participant participant(UUID pilot) {return participants.get(pilot);}
    public Stock stock(UUID pilot) {return stocks.get(pilot);}
    public Result result() {return result;}
    public int teamRemainingStock(int team) {if(team<1 || team>2)throw new IllegalArgumentException("team");return remaining[team];}
    public int teamCreditedStars(int team) {if(team<1 || team>2)throw new IllegalArgumentException("team");return credited[team];}
}
