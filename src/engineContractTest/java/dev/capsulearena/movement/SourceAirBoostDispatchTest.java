package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import dev.capsulearena.combat.SourceActionTiming;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual Move dispatcher plus the existing exact derived Jump clock. This
 * fixture does not observe raw native handles, contact, or a Minecraft world. */
class SourceAirBoostDispatchTest {
    private static final InputState BOOST=InputState.fromSourceDirection(1,true,true,false,false,false);
    private static SourceGaugeRuntime.Truth membership(SourceJumpActionRuntime jump){
        try{return (SourceGaugeRuntime.Truth)SourceJumpActionRuntime.class.getMethod("jump48MembershipBeforeMove").invoke(jump);}
        catch(ReflectiveOperationException absent){return SourceGaugeRuntime.Truth.UNKNOWN;}
    }
    private static final class Probe implements MovementFSM.RuntimeBridge {
        final SourceJumpActionRuntime jump=new SourceJumpActionRuntime();
        final List<String> actions=new ArrayList<>(),phases=new ArrayList<>();
        final List<SourceGaugeRuntime.Truth> queried=new ArrayList<>();
        MovementFSM move;int endUpdates;double endFrame=-1;
        @Override public int movementAnimationTerminalFrame(String action){return 1;}
        @Override public float movementAnimationPlaybackRate(String action){return 2;}
        @Override public void playMovementAnimation(String action,boolean loop){actions.add(action);}
        @Override public void sourceBoostAnimationRequest(MovementState state,int step){jump.loseStartMembershipProvenance("unmodeled-Move:"+state);}
        // Deliberately compiles before hooks exist: RED is missing scheduling,
        // not an unresolvable symbol or a forced production state API.
        public void beforeSourceUpdate(int step){if(jump.snapshot().available())jump.beginSourceUpdate();phases.add("MODEL:"+step);}
        @Override public void afterSourceUpdate(int step,MovementState state){
            phases.add("MOVE:"+step);
            if(state==MovementState.BOOST_END){endUpdates++;endFrame=move.getBoostAnimationFrame();
                if(!queried.isEmpty()&&queried.getLast()==SourceGaugeRuntime.Truth.YES)
                    assertEquals(MovementState.WAIT,move.getPendingSourceState());}
            if(jump.sourceUpdateOpen()){
                jump.finishAfterAttack(true,true);
                jump.finishOrdinaryContact(jump.snapshot().epoch(),jump.snapshot().sourceStep(),false); // explicit synthetic control
            }
            phases.add("JUMP:"+step);
        }
        public SourceGaugeRuntime.Truth boostEndJump48Membership(int step){
            var result=membership(jump);
            queried.add(result);return result;
        }
    }
    private Probe dash(){
        var p=new Probe();p.move=new MovementFSM();p.move.setRuntimeBridge(p);
        p.move.tick(InputState.NEUTRAL,100);p.move.boostInit(1);p.move.tick(BOOST,100);
        assertEquals(MovementState.BOOST_DASH,p.move.getCurrentState());p.actions.clear();p.phases.clear();return p;
    }
    @Test void sourceModelMoveJumpHooksAreInterleavedRatherThanThreeMoveThenThreeJump(){
        var p=dash();p.move.tick(BOOST,100);
        assertEquals(List.of("MODEL:1","MOVE:1","JUMP:1","MODEL:2","MOVE:2","JUMP:2","MODEL:3","MOVE:3","JUMP:3"),p.phases);
    }
    @Test void terminalInJumpNIsVisibleToEndEntryInMoveNPlusOneWithinTheSameMinecraftTick(){
        var p=dash();var profile=new SourceActionTiming.Profile("0209","jump_01","0622",List.of());
        p.jump.admit("10001",new UUID(0,1),profile,4,2);p.move.tick(BOOST,100);
        p.actions.clear();p.phases.clear();p.move.tick(InputState.NEUTRAL,100);
        assertEquals(List.of(SourceGaugeRuntime.Truth.YES),p.queried,"Move step2 sees Jump step1's matching terminal");
        assertFalse(p.actions.contains("boost_forward_03"));assertEquals(1,p.endUpdates);
        assertEquals(1,p.endFrame,"early branch retains old Move completion carrier");
        assertEquals(MovementState.WAIT,p.move.getCurrentState());
    }
    @Test void unknownJumpDoesNotSilentlyBecomeAKnownNormalBranch(){
        var p=dash();p.move.tick(InputState.NEUTRAL,100);
        assertEquals(List.of(SourceGaugeRuntime.Truth.UNKNOWN),p.queried);
        assertTrue(p.actions.contains("boost_forward_03"),"old compatibility remains explicit, not a fabricated idle Jump");
    }
    @Test void exactStartSelectsNormalEntryThenItsUnmodeledWriteLosesKnowledge(){
        var p=dash();p.jump.admit("10001",new UUID(0,1),new SourceActionTiming.Profile("0209","jump_01","0622",List.of()),16,1);
        p.move.tick(InputState.NEUTRAL,100);
        assertEquals(List.of(SourceGaugeRuntime.Truth.NO),p.queried);assertTrue(p.actions.contains("boost_forward_03"));
        assertEquals(SourceGaugeRuntime.Truth.UNKNOWN,p.jump.jump48MembershipBeforeMove());
    }
}
