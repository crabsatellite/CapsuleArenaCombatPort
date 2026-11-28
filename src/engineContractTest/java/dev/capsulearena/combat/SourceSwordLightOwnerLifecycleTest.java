package dev.capsulearena.combat;

import dev.capsulearena.data.SourceSwordLightProfile;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** Real MC-typed AttackFSM methods, no world/GL. Constructor fixture is
 * explicitly synthetic; this lane cannot certify network or pixels. */
class SourceSwordLightOwnerLifecycleTest {
    private static SourceSwordLightSlots owner() {
        var slots=new SourceSwordLightSlots();
        slots.reconstruct("A","model","a".repeat(64),new SourceSwordLightProfile(45,10,-1,-1,"",.85f,0),
                List.of("saber"),n->true,true);return slots;
    }
    private static WeaponSlot slot(WeaponType type){return new WeaponSlot(type,WeaponRank.C,1,20,10,30,5,
            Map.of("range_fire","2925","melee_stay_1","7357","melee_stay_2","7357"));}
    private static AttackFSM fsm(SourceSwordLightSlots owner){
        var bank=new SourceWeaponBank("A",false,slot(WeaponType.MELEE),slot(WeaponType.RANGE),slot(WeaponType.RANGE),slot(WeaponType.MELEE));
        return new AttackFSM(null,bank,SourceGuardProfile.provisional(100),0,0,0,1,owner);
    }
    private static SourceSwordLightPlayback.Snapshot controls(SourceSwordLightSlots owner){return owner.snapshot().slots().get(0).controls();}
    private static void enter(AttackFSM fsm,AttackState state,int tick){
        try{var method=AttackFSM.class.getDeclaredMethod("forceEnterState",AttackState.class,int.class);
            method.setAccessible(true);method.invoke(fsm,state,tick);
        }catch(ReflectiveOperationException error){throw new AssertionError("actual state-entry invocation failed",error);}
    }
    @Test void actualOrdinaryAdmissionPlaysAndReleaseStopsBeforeNextState(){
        var owner=owner();var fsm=fsm(owner);fsm.tryAttack(0);fsm.tick(1);
        assertEquals(AttackState.MELEE_ATTACK,fsm.getCurrentState());
        assertEquals(new SourceSwordLightPlayback.Snapshot(1,1,true),controls(owner));
        enter(fsm,AttackState.RANGE_ATTACK,2);
        assertEquals(new SourceSwordLightPlayback.Snapshot(2,1,false),controls(owner));
        enter(fsm,AttackState.IDLE,3);assertEquals(2,controls(owner).commandSerial());
    }
    @Test void specialStateNamesDoNotPlayAndTerminalPlaySurvivesControllerReplacement(){
        var owner=owner();var fsm=fsm(owner);enter(fsm,AttackState.SPECIAL_MELEE_ATTACK,1);
        assertFalse(fsm.isSourceSwordLightPlaying());assertEquals(0,controls(owner).commandSerial());
        owner.control(true,3);enter(fsm,AttackState.SPECIAL_MELEE_COMBO,2);
        enter(fsm,AttackState.IDLE,3);assertTrue(fsm.isSourceSwordLightPlaying());
        fsm.retireForReplacement();var next=fsm(owner);
        assertEquals(new SourceSwordLightPlayback.Snapshot(1,1,true),controls(owner));
        assertTrue(next.isSourceSwordLightPlaying(),"a new Java FSM is not a new native light");
    }
    @Test void productionInPlaceMeleeContinuationDoesNotReleaseOrPlayAgain()throws Exception{
        var owner=owner();var fsm=fsm(owner);fsm.tryAttack(0);fsm.tick(1);
        var method=AttackFSM.class.getDeclaredMethod("startMeleeContinuation",int.class);method.setAccessible(true);
        method.invoke(fsm,2);assertEquals(AttackState.MELEE_ATTACK,fsm.getCurrentState());
        assertEquals(new SourceSwordLightPlayback.Snapshot(1,1,true),controls(owner));
        enter(fsm,AttackState.IDLE,3);assertEquals(new SourceSwordLightPlayback.Snapshot(2,1,false),controls(owner));
    }
}
