package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Original6DB630/6D9A70 ->6DB7C0/6D8FE0 ->6DBA20/6D9910.
 * Tests real MovementFSM, supplied deterministic ANI header/rate inputs only.
 * Not original-client execution or complete retained-model ownership. */
class SourceSideThrustDispatchTest {
    private MovementFSM owner(List<String> animations) {
        var owner=new MovementFSM();
        owner.setQuickStepSpeed(.4f);owner.setBoostDashSpeed(.9f);
        owner.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public int movementAnimationTerminalFrame(String action){return 4;}
            @Override public float movementAnimationPlaybackRate(String action){return action.endsWith("_03")?6:1;}
            @Override public void playMovementAnimation(String action,boolean looping){animations.add(action);}
        });
        // Public explicit entries still require an observed admission gauge.
        owner.tick(InputState.NEUTRAL,100);
        return owner;
    }
    @Test void quickStepCommandQueuesNativeSixInsteadOfEnteringSyntheticTwenty(){
        var actions=new ArrayList<String>();var owner=owner(actions);
        var edge=InputState.fromSourceDirection(4,false,false,true,false,false);
        owner.beginMinecraftTick(edge,InputState.NEUTRAL,100);
        try {
            owner.advanceSourceStep(0);
            assertEquals(MovementState.WAIT,owner.getCurrentState(),"command4 queues; entry belongs to next Move");
            assertTrue(owner.isEffectiveState(MovementState.THRUST_START),"pending-first native descriptor+84");
            assertTrue(actions.isEmpty(),"request cannot play the new animation early");
            owner.advanceSourceStep(1);
            assertEquals(MovementState.THRUST_START,owner.getCurrentState());
            assertEquals(List.of("boost_left_01"),actions);
            assertEquals(Vec3.ZERO,owner.getVelocity(),"6DB630/6D9A70 do not fabricate an initial impulse");
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void sustainUsesQuickStepRecurrenceAndQueuesEndAfterExactlyTwentyUpdates(){
        var owner=owner(new ArrayList<>());owner.thrustInit(4);owner.thrustDashInit();
        owner.setVelocity(new Vec3(.03,.2,.02));
        double x=.03,z=.02;
        int steps=0;
        for(int tick=0;tick<7;tick++){
            owner.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
            try{for(int step=0;step<3;step++){
                owner.advanceSourceStep(step);steps++;
                if(steps<=20){
                    x=x*.6+.4f;z*=.6;
                    assertEquals(MovementState.THRUST_DASH,owner.getCurrentState(),"timer queues end; it does not enter it early");
                    assertEquals(x,owner.getVelocity().x,1e-12);assertEquals(z,owner.getVelocity().z,1e-12);
                    if(steps==20)assertTrue(owner.isEffectiveState(MovementState.THRUST_END));
                }else{
                    assertEquals(MovementState.THRUST_END,owner.getCurrentState());
                    assertNull(owner.getPendingSourceState(),"new end ANI has not advanced before its own entry");
                }
            }owner.endMinecraftTick();}finally{owner.abortMinecraftTick();}
        }
    }
    @Test void p2SiteRunsBeforeTheNewAniAndDoesNotInjectMotion(){
        var owner=new MovementFSM();var events=new ArrayList<String>();
        owner.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public void sideThrustEntryGauge(int sourceStep){
                assertEquals(2,sourceStep);assertEquals(MovementState.THRUST_START,owner.getCurrentState());
                assertTrue(events.isEmpty());assertEquals(Vec3.ZERO,owner.getVelocity());events.add("P2");
            }
            @Override public void playMovementAnimation(String action,boolean loop){events.add(action);}
        });
        owner.tick(InputState.fromSourceDirection(4,false,false,true,false,false),InputState.NEUTRAL,100);
        assertEquals(List.of("P2","boost_left_01"),events);
    }
    @Test void recoveryUsesActualAniCompletionNotFiveMinecraftTicks(){
        var owner=owner(new ArrayList<>());owner.thrustInit(3);owner.thrustEndInit();
        owner.tick(InputState.NEUTRAL,100);
        assertEquals(MovementState.WAIT,owner.getCurrentState(),"4-frame source ANI at rate6 completes, then pending WAIT enters");
    }
    @Test void newerHitAndStopReplaceTheSamePendingSlotRatherThanQueuingBehindIt(){
        var actions=new ArrayList<String>();var owner=owner(actions);
        var edge=InputState.fromSourceDirection(4,false,false,true,false,false);
        owner.beginMinecraftTick(edge,InputState.NEUTRAL,100);
        try{
            owner.advanceSourceStep(0);assertEquals(MovementState.THRUST_START,owner.getPendingSourceState());
            assertFalse(owner.hasPendingReaction());
            owner.requestHitReaction(new Vec3(1,0,0),0,false);
            assertTrue(owner.hasPendingReaction());owner.advanceSourceStep(1);
            assertEquals(MovementState.HURT,owner.getCurrentState());assertFalse(actions.contains("boost_left_01"));
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
        owner=owner(new ArrayList<>());owner.dashInit(3);owner.setSourceActionStop(true);
        assertNull(owner.getPendingSourceState());owner.tick(InputState.NEUTRAL,100);
        assertEquals(MovementState.TRANSFORM_RECOVERY,owner.getCurrentState());
    }
    @Test void missingInputKnowledgeRejectsBothRequestAndPendingInstallWithoutPartialEntry(){
        var owner=new MovementFSM();boolean[] known={false};var actions=new ArrayList<String>();
        owner.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public boolean sideThrustInputsObserved(){return known[0];}
            @Override public void playMovementAnimation(String action,boolean loop){actions.add(action);}
        });
        var edge=InputState.fromSourceDirection(4,false,false,true,false,false);
        owner.tick(edge,100);assertEquals(MovementState.WAIT,owner.getCurrentState());assertNull(owner.getPendingSourceState());
        known[0]=true;owner.beginMinecraftTick(edge,InputState.NEUTRAL,100);
        try{
            owner.advanceSourceStep(0);assertEquals(MovementState.THRUST_START,owner.getPendingSourceState());
            known[0]=false;owner.advanceSourceStep(1);owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
        assertEquals(MovementState.WAIT,owner.getCurrentState());assertNull(owner.getPendingSourceState());assertTrue(actions.isEmpty());
    }
    @Test void exitRedirectIsRereadAndPreflightedBeforeAnySideStateInstall(){
        var owner=new MovementFSM();boolean[] known={true};var played=new ArrayList<String>();
        owner.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public boolean sideThrustInputsObserved(){return known[0];}
            @Override public void sideThrustEntryGauge(int step){fail("unobserved exit redirect must not reach P2");}
            @Override public void playMovementAnimation(String action,boolean loop){played.add(action);}
            @Override public void commitTransformTarget(){
                owner.dashInit(4);known[0]=false;
            }
        });
        owner.tick(InputState.NEUTRAL,100);owner.transformInit(true,30,false);played.clear();
        owner.requestHitReaction(new Vec3(1,0,0),0,false);
        owner.tick(InputState.NEUTRAL,100);
        assertEquals(MovementState.TRANSFORM,owner.getCurrentState());assertNull(owner.getPendingSourceState());
        assertTrue(played.isEmpty(),"no redirected side ANI may play after its knowledge was lost");
    }
}
