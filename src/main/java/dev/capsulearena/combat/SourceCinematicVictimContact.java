package dev.capsulearena.combat;

import java.util.Objects;
import java.util.UUID;

/** Captured/same-attacker branch of CUnit event0C (6855CD).
 * Zero HP/stun, deferred vertical/attack reset, optional movement HurtInit.
 * This does not stand in for the distinct NORMAL victim branch or native
 * object-manager cadence. The MC driver supplies its explicit source clock. */
public final class SourceCinematicVictimContact {
    private SourceCinematicVictimContact(){}
    public record Input(int spawnState,boolean attackProtected,int unitStatus,
                        int captorId,int senderId,int movementStateRaw){}
    public record Decision(String disposition,boolean queueVerticalWait,
                           boolean queueAttackReady,boolean enterMovementHurt,
                           int hpDelta,int stunDelta,String action,int retainSameControl,
                           float initialRate,float blendSeconds){
        public Decision(String disposition,boolean vertical,boolean attack,boolean hurt){
            this(disposition,vertical,attack,hurt,0,0,hurt?"hurt_special":"",0,1,.1f);
        }
    }
    public static Decision decide(Input input){
        Objects.requireNonNull(input);
        if(input.spawnState()==0)return reject("source-EC4-zero");
        if(input.attackProtected())return reject("source-Attack9B0-protected");
        if(input.unitStatus()==1)return reject("source-normal-victim-branch-open");
        if(input.unitStatus()!=4)return reject("source-status-not-captured4");
        if(input.captorId()!=input.senderId())return reject("source-other-captor");
        boolean blocked=input.movementStateRaw()==12||input.movementStateRaw()==13;
        return new Decision(blocked?"native-captured0C-existing-down-owner":
                "native-captured0C-HurtInit-control0",true,true,!blocked);
    }
    private static Decision reject(String reason){return new Decision(reason,false,false,false);}
    public record Key(UUID caster,long epoch,int objectId,UUID victim,int sourceUpdate){
        public Key {
            Objects.requireNonNull(caster);Objects.requireNonNull(victim);
            if(epoch<=0||sourceUpdate<0)throw new IllegalArgumentException("invalid captured0C source identity");
        }
    }
    public record Sample(long generation,double sourceUpdates,float frame,float rate){}
    /** Same ANI is deliberately NOT identity: BE38A0 exits/enters a pending
     * state even when its pointer equals the current state. Only re-delivery
     * of the same source object/contact is suppressed by the MC transport. */
    public static final class Cursor {
        private Key key;
        private SourceActionTiming.Plan plan;
        private long generation;
        private double updates;
        public boolean admit(Key next,SourceActionTiming.Plan nextPlan){
            Objects.requireNonNull(next);Objects.requireNonNull(nextPlan);
            if(next.equals(key))return false;
            if(key!=null&&next.caster().equals(key.caster())&&next.epoch()==key.epoch()
                    &&next.sourceUpdate()<key.sourceUpdate())return false;
            key=next;plan=nextPlan;updates=0;generation++;
            return true;
        }
        public Sample sample(int observedOwnerUpdate,float partialTick){
            if(key==null||plan==null)throw new IllegalStateException("captured0C action not admitted");
            if(observedOwnerUpdate<0||!Float.isFinite(partialTick)||partialTick<0||partialTick>1)
                throw new IllegalArgumentException("invalid captured0C draw partial");
            double age=Math.max(0,observedOwnerUpdate-key.sourceUpdate())+(double)partialTick*3;
            updates=Math.max(updates,Math.min(plan.terminalSourceUpdate(),age));
            // Hurt type3 intentionally does not return to WAIT on ANI end
            // (6D9D50). Hold the last frame until another contact/owner exit.
            return new Sample(generation,updates,plan.delayedFrameAtSourceUpdates(updates),
                    plan.delayedRateAtSourceUpdates(updates));
        }
        public long generation(){return generation;}
    }
}
