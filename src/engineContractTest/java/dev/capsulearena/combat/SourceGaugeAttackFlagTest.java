package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.Map;
import net.minecraft.world.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercise actual entry/release code with explicit synthetic descriptor
 * transitions. Not native special admission or a whole-client observation. */
class SourceGaugeAttackFlagTest {
    private static AttackFSM controller(){
        var slot=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,20,10,30,1,
                Map.of("sp_rush_combo","2925"));
        return new AttackFSM(null,slot,slot,slot,slot,100,0,0,0,0);
    }
    private static void enter(AttackFSM fsm,AttackState state) throws Exception {
        var entry=AttackFSM.class.getDeclaredMethod("doEnterState",AttackState.class,int.class);
        entry.setAccessible(true);entry.invoke(fsm,state,0);
    }
    @Test void bc8IsWrittenAtRushComboEntryAndReleaseNotForAnySpecial(){
        assertDoesNotThrow(()->{
            var fsm=controller();var jump=new ArrayList<Integer>();
            fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
                @Override public boolean sourceStepScheduling(){return true;}
                @Override public void afterAttackSourceUpdate(LivingEntity owner,int tick,int step){jump.add(fsm.sourceBc8());}
            });
            assertEquals(0,fsm.sourceBc8());
            for(var state:new AttackState[]{AttackState.SPECIAL_RUSH_ATTACK,AttackState.SPECIAL_MELEE_COMBO,
                    AttackState.SPECIAL_RANGED_COMBO,AttackState.SPECIAL_MAP_WEAPON_COMBO}){
                enter(fsm,state);assertEquals(0,fsm.sourceBc8(),state.name());
            }
            enter(fsm,AttackState.SPECIAL_RUSH_COMBO);assertEquals(1,fsm.sourceBc8());
            fsm.tick(1);assertEquals(java.util.List.of(1,1,1),jump,"later Jump phases read the stored raw byte");
            fsm.applyExternalStun(4);assertEquals(0,fsm.sourceBc8());
        });
    }
    @Test void sameDescriptorReentryRunsReleaseBeforeTheNextEntryWriter() throws Exception {
        var fsm=controller();var beforeEntry=new ArrayList<Integer>();
        fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
            @Override public void onAttackStateTransition(LivingEntity owner,AttackState previous,AttackState next){
                if(previous==AttackState.SPECIAL_RUSH_COMBO)beforeEntry.add(fsm.sourceBc8());
            }
        });
        enter(fsm,AttackState.SPECIAL_RUSH_COMBO);enter(fsm,AttackState.SPECIAL_RUSH_COMBO);
        assertEquals(java.util.List.of(0),beforeEntry);assertEquals(1,fsm.sourceBc8());
        enter(fsm,AttackState.IDLE);assertEquals(java.util.List.of(0,0),beforeEntry);assertEquals(0,fsm.sourceBc8());
    }
}
