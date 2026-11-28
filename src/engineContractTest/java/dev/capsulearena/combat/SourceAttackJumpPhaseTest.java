package dev.capsulearena.combat;

import java.util.*;
import dev.capsulearena.movement.SourceJumpActionRuntime;
import net.minecraft.world.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Integrated production AttackFSM hooks, not three isolated Jump calls. */
class SourceAttackJumpPhaseTest {
    private static final UUID PILOT=new UUID(0,1);
    private static SourceActionTiming.Profile start(){return new SourceActionTiming.Profile("0209","jump_01","0622",List.of());}
    private static WeaponSlot weapon(){return new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,20,10,30,1,Map.of("range_fire","2925"));}
    private static AttackFSM attack(){var slot=weapon();return new AttackFSM(null,slot,weapon(),weapon(),weapon(),100,1,1,1,0);}

    @Test void naturalTerminalAtEachSubstepIsQueriedBeforeNextJumpDispatcher(){
        for(int terminalStep=4;terminalStep<=6;terminalStep++){
            var jump=new SourceJumpActionRuntime();jump.admit("10001",PILOT,start(),terminalStep,2);
            var fsm=attack();var observations=new ArrayList<SourceJumpActionRuntime.Snapshot>();
            int inputStep=terminalStep+1;
            fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
                @Override public boolean sourceStepScheduling(){return true;}
                @Override public void beforeAttackSourceUpdate(LivingEntity owner,int tick,int substep){
                    jump.beginSourceUpdate();if(jump.snapshot().sourceStep()==inputStep)fsm.tryAttack(1);
                }
                @Override public AttackFSM.SourceActionContext resolveSourceActionContext(LivingEntity owner,WeaponSlot slot,AttackState state,int index,String token){
                    if(state!=AttackState.RANGE_ATTACK)return null;
                    observations.add(jump.snapshot());jump.replaceRawAction("2925",false);
                    var p=new SourceActionTiming.Profile("0209","atk02_stay","2925",List.of(new SourceActionTiming.Control(10,0,12,1)));
                    return new AttackFSM.SourceActionContext("0209","atk02_stay","2925",16,-1,p);
                }
                @Override public void afterAttackSourceUpdate(LivingEntity owner,int tick,int substep){jump.finishAfterAttack(false,false);}
            });
            for(int tick=1;tick<=3;tick++)fsm.tick(tick);
            assertEquals(1,observations.size());var atAttack=observations.getFirst();
            assertEquals(2,atAttack.current());assertEquals(3,atAttack.pending());
            assertEquals(terminalStep,atAttack.firstTerminalSourceStep());
            assertEquals(inputStep,atAttack.sourceStep());
        }
    }
    @Test void attackReplacementCannotArriveAtJumpUntilTheNextSourceUpdate(){
        var jump=new SourceJumpActionRuntime();jump.admit("10001",PILOT,start(),16,1);
        var fsm=attack();var attackStates=new ArrayList<Integer>();
        fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
            @Override public boolean sourceStepScheduling(){return true;}
            @Override public void beforeAttackSourceUpdate(LivingEntity owner,int tick,int substep){
                jump.beginSourceUpdate();attackStates.add(jump.snapshot().effectiveState());
                if(jump.snapshot().sourceStep()==2)fsm.tryAttack(1);
            }
            @Override public AttackFSM.SourceActionContext resolveSourceActionContext(LivingEntity owner,WeaponSlot slot,AttackState state,int index,String token){
                if(state==AttackState.RANGE_ATTACK)jump.replaceRawAction("2925",false);return null;
            }
            @Override public void afterAttackSourceUpdate(LivingEntity owner,int tick,int substep){jump.finishAfterAttack(false,false);}
        });
        fsm.tick(1);fsm.tick(2);
        assertEquals(List.of(2,2,2,3,3,3),attackStates);
        assertEquals(3,jump.snapshot().firstTerminalSourceStep());
        assertEquals(3,jump.snapshot().current());
    }
}
