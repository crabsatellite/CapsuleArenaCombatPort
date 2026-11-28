package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.movement.InputState;
import dev.capsulearena.movement.MovementFSM;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real AttackFSM/model cursor/Move dispatcher; supplied source program, not
 * original-client or framebuffer evidence. */
class SourceAttackMovePhaseTest {
    private static WeaponSlot weapon(){return new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,20,10,30,1,Map.of("range_fire","2925"));}
    private static AttackFSM attack(){return new AttackFSM(null,weapon(),weapon(),weapon(),weapon(),100,1,1,1,0);}
    private static final class Probe implements AttackFSM.RuntimeBridge {
        final List<String> events=new ArrayList<>();
        int moved,modelUpdates,messages,aborts;
        @Override public boolean sourceStepScheduling(){return true;}
        @Override public AttackFSM.SourceActionContext resolveSourceActionContext(LivingEntity owner,WeaponSlot slot,AttackState state,int index,String token){
            if(state!=AttackState.RANGE_ATTACK)return null;
            var profile=new SourceActionTiming.Profile("0209","atk02_stay","2925",List.of(new SourceActionTiming.Control(2,0,12,1)));
            return new AttackFSM.SourceActionContext("0209","atk02_stay","2925",1000,-1,profile);
        }
        @Override public void applyOwnerAxisMotion(LivingEntity owner,WeaponSlot slot,AttackState state,List<SourceActionTiming.Motion> motions,int target,int tick){modelUpdates++;events.add("RAW");}
        @Override public void afterAttackModelSourceUpdate(LivingEntity owner,int tick,int step){events.add("MODEL"+step);}
        @Override public void beforeAttackControllerSourceUpdate(LivingEntity owner,int tick,int step){events.add("ATTACK"+step);}
        @Override public void sourceAttackMessage(LivingEntity owner,WeaponSlot slot,AttackState state,int index,SourceActionTiming.Message message,int tick){
            assertTrue(moved>0,"Move must precede the matching ranged message");messages++;events.add("MESSAGE");
        }
        @Override public void afterAttackSourceUpdate(LivingEntity owner,int tick,int step){events.add("JUMP"+step);}
        @Override public void abortAttackSourceUpdate(LivingEntity owner,int tick,int step){aborts++;events.add("ABORT"+step);}
        void clear(){events.clear();moved=modelUpdates=messages=aborts=0;}
    }
    private static AttackFSM admitted(Probe probe){
        var fsm=attack();fsm.setRuntimeBridge(probe);fsm.tryAttack(1);fsm.tick(10);
        assertEquals(AttackState.RANGE_ATTACK,fsm.getCurrentState());probe.clear();return fsm;
    }
    @Test void eachRawUpdateThenMoveThenAttackConsumesItsMessageBeforeJump(){
        var probe=new Probe();var fsm=admitted(probe);var move=new MovementFSM();
        move.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
        try{
            fsm.tick(11,step->{assertEquals(step,probe.moved);move.advanceSourceStep(step);probe.moved++;probe.events.add("MOVE"+step);});
            move.endMinecraftTick();
        }finally{move.abortMinecraftTick();}
        assertEquals(3,probe.modelUpdates);assertEquals(3,probe.moved);assertEquals(1,probe.messages);
        assertEquals(List.of("RAW","MODEL0","MOVE0","ATTACK0","JUMP0",
                "RAW","MODEL1","MOVE1","ATTACK1","MESSAGE","JUMP1",
                "RAW","MODEL2","MOVE2","ATTACK2","JUMP2"),probe.events);
    }
    @Test void moveReplacingAnAttackCannotConsumeTheOutgoingReceiptOrAmmo(){
        var probe=new Probe();var fsm=admitted(probe);int ammo=fsm.getWeaponSlot(1).getAmmoCurrent();
        fsm.tick(11,step->{probe.moved++;if(step==1)fsm.applyExternalStun(4);});
        assertEquals(0,probe.messages);assertEquals(ammo,fsm.getWeaponSlot(1).getAmmoCurrent());
        assertEquals(AttackState.STUNNED,fsm.getCurrentState());assertEquals(3,probe.moved);
    }
    @Test void noRawClockStillDispatchesOneMoveAtEachSourceBoundary(){
        var probe=new Probe();var fsm=attack();fsm.setRuntimeBridge(probe);
        fsm.tick(1,step->{probe.moved++;probe.events.add("MOVE"+step);});
        assertEquals(0,probe.modelUpdates);assertEquals(3,probe.moved);
        assertEquals(List.of("MODEL0","MOVE0","ATTACK0","JUMP0","MODEL1","MOVE1","ATTACK1","JUMP1",
                "MODEL2","MOVE2","ATTACK2","JUMP2"),probe.events);
    }
    @Test void failedMoveDoesNotPublishACompletedJumpAndCannotResumePartialHistory(){
        var probe=new Probe();var fsm=admitted(probe);var move=new MovementFSM();float friction=move.getTerrainFriction();
        move.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
        try{
            assertThrows(IllegalStateException.class,()->fsm.tick(11,step->{move.advanceSourceStep(step);throw new IllegalStateException("move failed");}));
        }finally{move.abortMinecraftTick();}
        assertEquals(List.of("RAW","MODEL0","ABORT0"),probe.events);assertEquals(1,probe.aborts);
        assertEquals(friction,move.getTerrainFriction());
        assertThrows(IllegalStateException.class,()->fsm.tick(12));
    }
    @Test void recursiveDispatchAndMissingDispatcherAreRejected(){
        var probe=new Probe();var fsm=admitted(probe);
        assertThrows(NullPointerException.class,()->fsm.tick(11,null));
        assertThrows(IllegalStateException.class,()->fsm.tick(11,step->fsm.tick(11)));
        assertEquals(1,probe.aborts);assertThrows(IllegalStateException.class,()->fsm.tick(12));
    }
    @Test void terminalMeleeContactCannotOverwriteAnInterruptCreatedByItsDamageCallback(){
        var slot=new WeaponSlot(WeaponType.MELEE,WeaponRank.C,1,20,0,30,1,Map.of("stay1","0644"));
        var fsm=new AttackFSM(null,slot,slot,slot,slot,100,1,1,1,0);int[] hits={0};
        fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
            @Override public boolean sourceStepScheduling(){return true;}
            @Override public AttackFSM.SourceActionContext resolveSourceActionContext(LivingEntity owner,WeaponSlot weapon,AttackState state,int index,String token){
                if(state!=AttackState.MELEE_ATTACK)return null;
                var profile=new SourceActionTiming.Profile("0209","atk01_stay01","0644",List.of(new SourceActionTiming.Control(2,0,12,1)));
                return new AttackFSM.SourceActionContext("0209","atk01_stay01","0644",3,-1,profile);
            }
            @Override public boolean runMeleeHitScan(LivingEntity owner,WeaponSlot weapon,int combo,float damage,float range,int count,int target){
                hits[0]++;fsm.applyExternalStun(4);return true;
            }
        });
        fsm.tryAttack(1);fsm.tick(10);assertEquals(AttackState.MELEE_ATTACK,fsm.getCurrentState());
        fsm.tick(11,step->{});
        assertEquals(1,hits[0]);
        assertEquals(AttackState.STUNNED,fsm.getCurrentState(),"outgoing terminal decision must not overwrite the new interrupted state");
    }
    @Test void explicitSourceStepsMatchTheLegacyThreeStepWrapper(){
        var a=new Probe();var b=new Probe();var left=admitted(a);var right=admitted(b);
        left.tick(11,step->{a.moved++;a.events.add("MOVE"+step);});
        for(int step=0;step<3;step++)assertEquals(AttackFSM.SourceStepOutcome.COMPLETED,
                right.advanceSourceStep(11,step,index->{b.moved++;b.events.add("MOVE"+index);}));
        assertEquals(a.events,b.events);assertEquals(left.getOwnerAxisActionSourceUpdate(),right.getOwnerAxisActionSourceUpdate());
        assertEquals(left.getRawPlaybackFrame(),right.getRawPlaybackFrame());
    }
    @Test void moveReplacementRetiresTheOldOwnerAtEverySourceStepWithoutAdvancingTheNewModel(){
        for(int replacementStep=0;replacementStep<3;replacementStep++){
            var before=new Probe();var after=new Probe();var old=admitted(before);var fresh=attack();fresh.setRuntimeBridge(after);
            for(int step=0;step<replacementStep;step++)old.advanceSourceStep(11,step,index->before.moved++);
            int at=replacementStep;
            assertEquals(AttackFSM.SourceStepOutcome.RETIRED_AFTER_MOVE,
                    old.advanceSourceStep(11,at,index->{before.moved++;old.retireForReplacement();}));
            assertTrue(old.isSourceControllerRetired());
            assertFalse(before.events.contains("ATTACK"+at));assertFalse(before.events.contains("JUMP"+at));
            assertEquals(AttackFSM.SourceStepOutcome.COMPLETED,fresh.advanceReplacementAfterMove(11,at));
            assertEquals(List.of("ATTACK"+at,"JUMP"+at),after.events);
            for(int step=at+1;step<3;step++)fresh.advanceSourceStep(11,step,index->after.moved++);
            assertThrows(IllegalStateException.class,()->old.tick(12));
            fresh.tick(12,index->after.moved++);
        }
    }
    @Test void replacementAfterAttackDoesNotReenterAnIdleAttackUpdateInTheSameStep(){
        var probe=new Probe();var fresh=attack();fresh.setRuntimeBridge(probe);fresh.tryAttack(1);
        fresh.completeReplacementAfterAttack(20,1);
        assertEquals(List.of("JUMP1"),probe.events);assertEquals(AttackState.IDLE,fresh.getCurrentState());
        fresh.advanceSourceStep(20,2,index->probe.moved++);
        assertEquals(AttackState.RANGE_ATTACK,fresh.getCurrentState());
    }
    @Test void stableOwnersRejectDuplicateSkippedAndFalseReplacementBoundaries(){
        var fsm=attack();assertThrows(IllegalStateException.class,()->fsm.advanceSourceStep(1,1,step->{}));
        fsm.advanceSourceStep(1,0,step->{});
        assertThrows(IllegalStateException.class,()->fsm.advanceSourceStep(1,0,step->{}));
        assertThrows(IllegalStateException.class,()->fsm.advanceSourceStep(2,0,step->{}));
        assertThrows(IllegalStateException.class,()->fsm.advanceReplacementAfterMove(1,1));
        fsm.advanceSourceStep(1,1,step->{});fsm.advanceSourceStep(1,2,step->{});
        fsm.tick(2);
    }
    @Test void aThrowingSuccessHookAlsoAbortsAndCannotResumeThePartialJumpHistory(){
        var fsm=attack();int[] aborts={0};
        fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
            @Override public void afterAttackSourceUpdate(LivingEntity owner,int tick,int step){throw new IllegalStateException("tail failed");}
            @Override public void abortAttackSourceUpdate(LivingEntity owner,int tick,int step){aborts[0]++;}
        });
        assertThrows(IllegalStateException.class,()->fsm.tick(1));assertEquals(1,aborts[0]);
        assertThrows(IllegalStateException.class,()->fsm.tick(2));
    }
}
